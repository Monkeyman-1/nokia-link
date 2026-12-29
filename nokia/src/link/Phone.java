package link;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Vector;
import javax.bluetooth.BluetoothStateException;
import javax.bluetooth.DataElement;
import javax.bluetooth.DeviceClass;
import javax.bluetooth.DiscoveryAgent;
import javax.bluetooth.DiscoveryListener;
import javax.bluetooth.LocalDevice;
import javax.bluetooth.RemoteDevice;
import javax.bluetooth.ServiceRecord;
import javax.bluetooth.UUID;
import javax.microedition.io.Connector;
import javax.microedition.io.StreamConnection;
import javax.microedition.io.StreamConnectionNotifier;
import javax.microedition.lcdui.Display;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.control.RecordControl;
import javax.microedition.media.control.VideoControl;
import javax.microedition.rms.RecordStore;

/** Keeps the link to the A17 alive and passes things between it and the screen. */
final class Phone implements Runnable, DiscoveryListener {
    private static final int PING_MS = 5000;
    private static final int DEAD_MS = 20000;

    final App app;
    final Screen screen;
    private final Display display;

    private volatile boolean running;
    private volatile StreamConnection link;
    private volatile DataInputStream in;
    private volatile DataOutputStream out;
    private volatile long lastHeard;

    // What the test is measuring
    volatile long linkedAt;
    volatile long longest;
    volatile int drops;
    volatile int links;
    volatile String status = "Starting";

    // Service search results, filled in by the Bluetooth callbacks
    private String found;
    private boolean searching;

    private String address;
    private Player ringer;

    Phone(App app) {
        this.app = app;
        display = Display.getDisplay(app);
        screen = new Screen(this, display);
    }

    void start() {
        running = true;
        save(GOODBYE, "without a goodbye"); // Stays there if the phone just stops the app.
        new Thread(this).start();
        new Thread(new Runnable() {
            public void run() { heartbeat(); }
        }).start();
        // The time is kept, so closing the app by accident doesn't lose the timer.
        String t = load(TIMER);
        if (t != null && t.length() > 0) try {
            String[] f = Wire.split(t, 4);
            long end = Long.parseLong(f[0]);
            if (System.currentTimeMillis() - end < 10 * 60000L) timer(end, f[1], f[2].equals("1"), f[3].equals("1"));
        } catch (NumberFormatException e) { }
    }

    // ---- The timer that is set on the A17. The countdown is here, so it needs no link ----

    private static final String TIMER = "timer", SOUND = "sound";
    private static final int RING_MS = 120000;
    private volatile long timerEnd;

    /** Seconds until it rings, or -1 without a timer. */
    int timerLeft() {
        long end = timerEnd;
        return end == 0 ? -1 : (int) Math.max(0, (end - System.currentTimeMillis() + 999) / 1000);
    }

    private void timer(final long end, final String who, final boolean again, final boolean simple) {
        simpleTones = simple;
        timerEnd = end;
        save(TIMER, end == 0 ? "" : Wire.fields(new String[] {"" + end, who, again ? "1" : "", simple ? "1" : ""}));
        screen.repaint();
        if (end == 0) return;
        new Thread(new Runnable() {
            public void run() {
                while (running && timerEnd == end) {
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) {
                        if (screen.timeUp(who, again)) break; // Otherwise there is a call or a recording, and it waits for that.
                        left = 1000;
                    }
                    pause((int) Math.min(left, 1000));
                    screen.repaint();
                }
                if (!running || timerEnd != end) return;
                timerEnd = 0;
                save(TIMER, "");
                if (screen.timeIsUp()) ring();
                sendLater(Wire.TIMER_SAYS, "rang");
                for (int i = 0; i < RING_MS / 500 && running && screen.timeIsUp(); i++) pause(500);
                if (screen.timeIsUp()) silence(); // It rang long enough. The screen stays, to show that it did.
            }
        }).start();
    }

    /** The same caller, once more. */
    void callAgain(String who) {
        timer(System.currentTimeMillis() + 5000, who, false, simpleTones);
        sendLater(Wire.TIMER_SAYS, "5");
    }

    /** Keeps the A17's sound for the timer, or goes back to the usual one. */
    private void sound(String kind, byte[] b) {
        try {
            try { RecordStore.deleteRecordStore(SOUND); } catch (Exception e) { }
            if (b.length > 0) {
                RecordStore store = RecordStore.openRecordStore(SOUND, true);
                try {
                    byte[] k = Wire.text(kind);
                    store.addRecord(k, 0, k.length);
                    store.addRecord(b, 0, b.length);
                } finally {
                    store.closeRecordStore();
                }
            }
            sendLater(Wire.TIMER_SAYS, "sound");
        } catch (Throwable e) {
            sendLater(Wire.TIMER_SAYS, "The Nokia couldn't keep that sound: " + message(e));
        }
    }

    // ---- The pretend call in single tones, as in the gym timer. For when the phone doesn't play the sound files ----

    /** The start of the tune in tune.py: a note, and for how many sixteenths. */
    private static final byte[] TUNE = {74, 1, 75, 1, 78, 2, 78, 1, 79, 1, 78, 1, 75, 1, 74, 2, 75, 1, 74, 1, 72, 2, 74, 2, 81, 2, 82, 1, 81, 1, 79, 1, 78, 1, 79, 2, 78, 1, 75, 1, 78, 1, 75, 1, 74, 4, 74, 1, 75, 1, 78, 2, 78, 1, 79, 1, 78, 1, 75, 1, 74, 2, 75, 1, 74, 1, 72, 2, 74, 2, 81, 1, 79, 1, 78, 1, 75, 1, 78, 1, 75, 1, 74, 1, 72, 1, 74, 6, 0, 2};
    private volatile boolean simpleTones;
    private int toning; // Counts up to stop the tones that play now

    private synchronized boolean tones(int me) { return running && toning == me; }

    private synchronized void tones(final boolean talk) {
        final int me = ++toning;
        new Thread(new Runnable() {
            public void run() {
                java.util.Random r = new java.util.Random();
                boolean told = false;
                for (int i = 0; tones(me); i = (i + 2) % TUNE.length) {
                    int note, ms, gap;
                    if (talk) { // Quick jumps, with a breath now and then
                        note = 62 + Math.abs(r.nextInt() % 20);
                        ms = 50 + Math.abs(r.nextInt() % 70);
                        gap = r.nextInt() % 9 == 0 ? 450 : 25;
                    } else {
                        note = TUNE[i];
                        ms = TUNE[i + 1] * 119 - 20;
                        gap = 20;
                    }
                    try {
                        if (note > 0) Manager.playTone(note, ms, 100);
                    } catch (Throwable e) {
                        if (!told) sendLater(Wire.REPORT, "tones: " + message(e));
                        told = true;
                    }
                    pause(ms + gap);
                }
            }
        }).start();
    }

    /** Goes over to tones if the phone says that a sound plays, but its clock stands still. */
    private void check(final Player p, final boolean talk) {
        new Thread(new Runnable() {
            public void run() {
                pause(1500);
                String why;
                try {
                    if (p.getState() == Player.CLOSED) return;
                    long at = p.getMediaTime();
                    if (p.getState() == Player.STARTED && at != 0) {
                        sendLater(Wire.REPORT, (talk ? "babble" : "tune") + " plays, at " + at / 1000 + " ms");
                        return;
                    }
                    why = "state " + p.getState() + ", at " + at;
                } catch (Throwable e) {
                    why = message(e);
                }
                synchronized (Phone.this) {
                    if (ringer != p) return;
                    silence();
                    if (talk || screen.timeIsUp()) tones(talk);
                }
                sendLater(Wire.REPORT, (talk ? "babble" : "tune") + " stands still: " + why);
            }
        }).start();
    }

    /** Made-up talking, over and over until it hangs up. */
    synchronized void babble() {
        silence();
        if (simpleTones) {
            tones(true);
            return;
        }
        Player p = null;
        try {
            p = Manager.createPlayer(getClass().getResourceAsStream("/babble.wav"), "audio/x-wav");
            p.realize();
            p.prefetch();
            loud(p);
            p.setLoopCount(-1);
            p.start();
            ringer = p;
            check(p, true);
        } catch (Throwable e) {
            if (p != null) p.close();
            tones(true);
            sendLater(Wire.REPORT, "babble: " + message(e));
        }
    }

    private static void loud(Player p) {
        try {
            ((javax.microedition.media.control.VolumeControl) p.getControl("VolumeControl")).setLevel(100);
        } catch (Throwable e) { } // It plays as loud as the phone is set.
    }

    /** The timer's tune: the one from the A17, or else the one in the app. Null if the phone can't play either. */
    private Player tune() {
        byte[] b = null;
        String kind = "";
        try {
            RecordStore store = RecordStore.openRecordStore(SOUND, false);
            try {
                kind = string(store.getRecord(1));
                b = store.getRecord(2);
            } finally {
                store.closeRecordStore();
            }
        } catch (Throwable e) {
            b = null; // There is none.
        }
        for (int i = b == null ? 1 : 0; i < 2; i++) {
            Player p = null;
            try {
                p = Manager.createPlayer(i == 0 ? new java.io.ByteArrayInputStream(b) : getClass().getResourceAsStream("/alarm.mid"), i == 0 ? kind : "audio/midi");
                p.realize();
                p.prefetch();
                loud(p);
                p.setLoopCount(-1);
                p.start();
                return p;
            } catch (Throwable e) {
                if (p != null) p.close();
                sendLater(Wire.REPORT, "timer sound " + (i == 0 ? kind : "midi") + ": " + message(e));
            }
        }
        return null;
    }

    void stop() {
        running = false;
        closeCamera();
        silence();
        close();
    }

    boolean linked() { return linkedAt != 0; }

    /** A drop shorter than this is not worth mentioning, because the phones find each other again. */
    private static final int SHORT_DROP = 12000;
    private volatile long lostAt = System.currentTimeMillis();
    private volatile boolean linkedYet;

    boolean away() { return !linked() && System.currentTimeMillis() - lostAt > SHORT_DROP; }

    String sinceAway() {
        if (!linkedYet) return "A17 not linked";
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(new java.util.Date(lostAt));
        int m = c.get(java.util.Calendar.MINUTE);
        return "A17 away since " + c.get(java.util.Calendar.HOUR_OF_DAY) + (m < 10 ? ":0" : ":") + m;
    }

    /** What came last of each kind. After a short drop the A17 sends everything again, and most is the same. */
    private final java.util.Hashtable last = new java.util.Hashtable();

    private boolean same(Wire w) {
        switch (w.type) {
            case Wire.CONFIG: case Wire.WEATHER: case Wire.CALENDAR: case Wire.PLAN: case Wire.LISTS: case Wire.NOTES: case Wire.NEWS:
                String now = w.text();
                return now.equals(last.put(new Integer(w.type), now));
            default:
                return false;
        }
    }

    // ---- Link ----

    private boolean busy;

    /** Only one link at a time: the first one to open is kept. */
    private synchronized boolean claim(StreamConnection c) {
        if (busy) return false;
        busy = true;
        link = c;
        lastHeard = System.currentTimeMillis();
        return true;
    }

    private synchronized boolean busy() { return busy; }

    /** Calls the A17 again and again until there is a link. */
    public void run() {
        address = load(ADDRESS);
        int fails = 0;
        boolean answering = false;
        boolean secure = true;
        while (running) {
            if (busy()) {
                pause(1000);
                continue;
            }
            try {
                if (address == null) address = search(fails);
                if (busy()) continue; // The A17 called while this side was still looking.
                say("Calling the A17");
                String url = address + (secure ? ";authenticate=true;encrypt=true;master=false"
                    : ";authenticate=false;encrypt=false;master=false");
                if (!talk((StreamConnection) Connector.open(url))) {
                    // After a restart of the A17 app, something else may have its old channel, and that hangs up.
                    address = null;
                    throw new IOException("cut off");
                }
                fails = 0;
            } catch (SecurityException e) {
                say("Bluetooth was not allowed");
                detail = "Close this app, open it again and say yes.";
                fails++;
            } catch (Throwable e) {
                if (!busy()) {
                    say(address == null ? message(e) : "The A17 did not answer");
                    if (address != null) detail = "Call failed: " + message(e);
                }
                fails++;
                secure = !secure;
                // The A17 may give its app a new channel after a restart, so look it up again.
                if (fails % 2 == 0) address = null;
            }
            if (fails > 0 && !answering) {
                // Kept until now so that the Nokia never asks two permission questions at once.
                answering = true;
                new Thread(new Runnable() {
                    public void run() { answer(); }
                }).start();
            }
            pause(fails == 0 ? 1000 : 4000);
        }
    }

    /** The other way round: waits for the A17 to call. */
    private void answer() {
        while (running) {
            StreamConnectionNotifier door = null;
            try {
                door = (StreamConnectionNotifier) Connector.open("btspp://localhost:" + Wire.UUID_NOKIA
                    + ";name=" + Wire.NAME + ";authenticate=false;encrypt=false");
                doorOpen = "yes";
                while (running) talk(door.acceptAndOpen());
            } catch (Throwable e) {
                doorOpen = message(e);
            } finally {
                if (door != null) try { door.close(); } catch (IOException e) { }
            }
            pause(5000);
        }
    }

    private volatile String doorOpen = "not yet";

    /** False if the other end never said anything, so that it may not be our app. */
    private boolean talk(StreamConnection c) {
        if (!claim(c)) {
            try { c.close(); } catch (IOException e) { }
            return true;
        }
        boolean linked = false;
        try {
            DataInputStream i = c.openDataInputStream();
            in = i;
            DataOutputStream o = c.openDataOutputStream();
            Wire.write(o, Wire.HELLO, Wire.text(about()));
            out = o;
            Wire first = Wire.read(i);
            linkedAt = System.currentTimeMillis();
            linkedYet = linked = true;
            links++;
            if (address != null) save(ADDRESS, address);
            say("Linked to the A17");
            screen.linked();
            batterySent = -1;
            int left = timerLeft();
            if (left >= 0) send(Wire.TIMER_SAYS, Wire.text("" + left));
            handle(first);
            while (running) handle(Wire.read(i));
        } catch (IOException e) {
            detail = "Link ended: " + message(e);
        } finally {
            close();
            ended();
            synchronized (this) { busy = false; }
        }
        return linked;
    }

    private static String message(Throwable e) {
        String s = e.getMessage();
        if (s != null && s.length() > 0) return s;
        s = e.getClass().getName();
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private void handle(Wire w) throws IOException {
        lastHeard = System.currentTimeMillis();
        if (same(w)) return;
        switch (w.type) {
            case Wire.MESSAGE:
                screen.notice(w.first(), string(w.rest()));
                break;
            case Wire.CONFIG:
                save(CONFIG, w.text());
                screen.config(w.text());
                break;
            case Wire.STATUS:
                screen.battery(Wire.number(w.text(), -1));
                break;
            case Wire.NOTE:
                screen.note(Wire.split(w.text(), 7));
                break;
            case Wire.NOTE_GONE:
                screen.noteGone(w.text());
                break;
            case Wire.WEATHER:
                if (screen.weather(w.text())) save(WEATHER, w.text());
                break;
            case Wire.CALENDAR:
                if (screen.calendar(w.text())) save(CALENDAR, w.text());
                break;
            case Wire.PLAN:
                screen.plan(w.text());
                save(PLAN, w.text());
                break;
            case Wire.LISTS:
                screen.lists(w.text());
                save(LISTS, w.text());
                break;
            case Wire.NOTES:
                screen.pages(w.text());
                save(NOTES, w.text());
                break;
            case Wire.NEWS:
                screen.news(w.text());
                save(NEWS, w.text());
                break;
            case Wire.HEARD:
                screen.heard(w.text());
                break;
            case Wire.RING:
                if (w.text().equals("off")) screen.found();
                else if (screen.rung()) ring();
                else sendLater(Wire.FOUND);
                break;
            case Wire.TIMER: {
                String[] f = Wire.split(w.text(), 4);
                int seconds = Wire.number(f[0], 0);
                if (seconds <= 0) screen.found();
                timer(seconds <= 0 ? 0 : System.currentTimeMillis() + seconds * 1000L, f[1], f[2].equals("1"), f[3].equals("1"));
                sendLater(Wire.TIMER_SAYS, seconds <= 0 ? "off" : "" + seconds);
                break;
            }
            case Wire.SOUND:
                sound(w.first(), w.rest());
                break;
            case Wire.CONTROLS:
                screen.controls(Wire.split(w.text(), 1));
                break;
            case Wire.REMIND_CHECK:
                screen.check(Wire.split(w.text(), 3));
                break;
            case Wire.FRAME:
                screen.frame(w.body);
                break;
            case Wire.LENS_SAYS:
                screen.lensSays(w.text());
                break;
            case Wire.CALL:
                screen.call(w.text());
                ring();
                break;
            case Wire.IN_CALL:
                silence();
                screen.inCall(w.text());
                break;
            case Wire.CALL_END:
                silence();
                screen.callEnded();
                break;
            case Wire.REPLY:
                screen.reply(w.text());
                break;
            default:
                break;
        }
    }

    private static String string(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return new String(b);
        }
    }

    private void ended() {
        long since = linkedAt;
        linkedAt = 0;
        if (since != 0) {
            lostAt = System.currentTimeMillis();
            longest = Math.max(longest, System.currentTimeMillis() - since);
            if (running) drops++;
            silence();
            screen.linkEnded();
        }
        screen.repaint();
    }

    private void close() {
        // The radio link only ends once both streams are closed as well.
        DataInputStream i = in;
        DataOutputStream o = out;
        StreamConnection c = link;
        in = null;
        out = null;
        link = null;
        if (i != null) try { i.close(); } catch (IOException e) { }
        if (o != null) try { o.close(); } catch (IOException e) { }
        if (c != null) try { c.close(); } catch (IOException e) { }
    }

    /** Checks every few seconds that the A17 still answers. */
    private void heartbeat() {
        int n = 0;
        while (running) {
            pause(PING_MS);
            if (busy() && !linked() && System.currentTimeMillis() - lastHeard > DEAD_MS) {
                close(); // It opened but nobody spoke.
            } else if (linked()) {
                if (System.currentTimeMillis() - lastHeard > DEAD_MS) {
                    close();
                } else {
                    send(Wire.PING, Wire.text(String.valueOf(++n)));
                    int now = battery();
                    if (now >= 0 && now != batterySent && send(Wire.NOKIA_BATTERY, Wire.text("" + now))) batterySent = now;
                }
            }
            screen.repaint();
        }
    }

    boolean send(int type, byte[] body) {
        DataOutputStream o = out;
        if (o == null) return false;
        try {
            Wire.write(o, type, body);
            return true;
        } catch (IOException e) {
            close();
            return false;
        }
    }

    /** Sends from its own thread, so that a key press never freezes the screen. */
    void sendLater(int type) { sendLater(type, ""); }

    void sendLater(final int type, final String text) {
        new Thread(new Runnable() {
            public void run() { send(type, Wire.text(text)); }
        }).start();
    }

    /** Ends the call while the app is closing. Waits a moment, because closing cuts the link. */
    void hangUpNow() {
        final int what = screen.ringing() ? Wire.DECLINE : Wire.HANG_UP;
        if (!linked() || !(screen.ringing() || screen.talking())) return;
        Thread t = new Thread(new Runnable() {
            public void run() {
                send(what, new byte[0]);
                pause(400);
            }
        });
        t.start();
        for (int i = 0; i < 15 && t.isAlive(); i++) pause(100);
    }

    // ---- Finding the A17 ----

    /** What the last search saw, for the screen. */
    volatile String detail = "";
    private Vector near;
    private int endCode;

    private String search(int attempt) throws IOException {
        DiscoveryAgent agent = LocalDevice.getLocalDevice().getDiscoveryAgent();
        Vector phones = new Vector();
        add(phones, agent.retrieveDevices(DiscoveryAgent.PREKNOWN));
        int paired = phones.size();
        add(phones, agent.retrieveDevices(DiscoveryAgent.CACHED));
        // Some Nokias keep their paired list to themselves, so look around as well.
        if (phones.size() == 0 || attempt % 4 == 3) {
            say("Looking for phones nearby");
            add(phones, inquire(agent));
        }
        detail = "Paired: " + paired + ". Seen: " + phones.size() + ". Open to calls: " + doorOpen + ".";
        if (phones.size() == 0) throw new IOException("No phones found");
        for (int i = 0; i < phones.size() && running && !busy(); i++) {
            RemoteDevice d = (RemoteDevice) phones.elementAt(i);
            String name = d.getBluetoothAddress();
            try {
                name = d.getFriendlyName(false);
            } catch (IOException e) {
                // The address will do.
            }
            say("Asking " + name);
            // First ask for our app by its number, then go through everything the phone offers.
            String url = ask(agent, d, new UUID(Wire.UUID, false));
            int code = endCode;
            if (url == null) url = ask(agent, d, new UUID(0x0003));
            if (url != null) return url;
            detail += " " + name + ": " + code + "/" + endCode + ".";
        }
        throw new IOException("A17 app not found");
    }

    private static void add(Vector to, RemoteDevice[] more) {
        for (int i = 0; more != null && i < more.length; i++) {
            if (!to.contains(more[i])) to.addElement(more[i]);
        }
    }

    private synchronized RemoteDevice[] inquire(DiscoveryAgent agent) throws IOException {
        near = new Vector();
        searching = true;
        agent.startInquiry(DiscoveryAgent.GIAC, this);
        if (!waitForSearch()) agent.cancelInquiry(this);
        RemoteDevice[] all = new RemoteDevice[near.size()];
        near.copyInto(all);
        return all;
    }

    private synchronized String ask(DiscoveryAgent agent, RemoteDevice d, UUID id) {
        found = null;
        searching = true;
        endCode = 0;
        try {
            int search = agent.searchServices(new int[] {0x0100}, new UUID[] {id}, d, this);
            if (!waitForSearch()) agent.cancelServiceSearch(search);
        } catch (BluetoothStateException e) {
            searching = false;
            endCode = -1;
        }
        return found;
    }

    /** Returns false if it took too long. */
    private boolean waitForSearch() {
        long until = System.currentTimeMillis() + 30000;
        while (searching && running && System.currentTimeMillis() < until) {
            try {
                wait(1000);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return !searching;
    }

    public synchronized void servicesDiscovered(int id, ServiceRecord[] records) {
        for (int i = 0; i < records.length && found == null; i++) {
            DataElement name = records[i].getAttributeValue(0x0100);
            Object value = name != null && name.getDataType() == DataElement.STRING ? name.getValue() : null;
            if (value == null || !value.toString().startsWith(Wire.NAME)) continue;
            String url = records[i].getConnectionURL(ServiceRecord.NOAUTHENTICATE_NOENCRYPT, false);
            int extras = url == null ? -1 : url.indexOf(';');
            found = extras < 0 ? url : url.substring(0, extras);
        }
    }

    public synchronized void serviceSearchCompleted(int id, int code) {
        endCode = code;
        searching = false;
        notifyAll();
    }

    public synchronized void deviceDiscovered(RemoteDevice device, DeviceClass kind) {
        if (near != null && kind.getMajorDeviceClass() == 0x0200) near.addElement(device); // phones only
    }

    public synchronized void inquiryCompleted(int code) {
        searching = false;
        notifyAll();
    }

    // ---- Sound, light and buzz ----

    void alert(int ms) {
        display.vibrate(ms);
        display.flashBacklight(ms * 2);
        try {
            Manager.playTone(84, 200, 100);
        } catch (Exception e) {
            // The phone may be on silent.
        }
    }

    /** A short high note, for counting down. */
    void beep() {
        display.flashBacklight(400);
        try {
            Manager.playTone(91, 80, 100);
        } catch (Exception e) {
            // The phone may be on silent.
        }
    }

    private synchronized void ring() {
        if (ringer != null) return;
        if (screen.timeIsUp()) {
            ringer = simpleTones ? null : tune();
            if (ringer == null) tones(false);
            else check(ringer, false);
        } else try {
            // Two notes, long enough to be noticed, played over and over.
            byte[] tune = {-2, 1, -3, 30, 84, 8, 79, 8, 84, 8, 79, 8, -1, 16};
            ringer = Manager.createPlayer(Manager.TONE_DEVICE_LOCATOR);
            ringer.realize();
            ((javax.microedition.media.control.ToneControl)
                    ringer.getControl("ToneControl")).setSequence(tune);
            ringer.setLoopCount(-1);
            ringer.start();
        } catch (Throwable e) {
            ringer = null;
        }
        new Thread(new Runnable() {
            public void run() {
                while (running && screen.loud()) {
                    display.vibrate(700);
                    display.flashBacklight(1200);
                    pause(1500);
                }
            }
        }).start();
    }

    synchronized void silence() {
        toning++;
        if (ringer != null) {
            ringer.close();
            ringer = null;
        }
        display.vibrate(0);
    }

    // ---- Recording an answer or a reminder ----

    static final int RECORD_MS = 30000;
    private static final String[] SOUNDS = {"capture://audio?encoding=audio/amr", "capture://audio?encoding=amr",
        "capture://audio", "capture://audio?encoding=pcm&rate=8000&bits=16&channels=1"};
    private volatile boolean enough, dropped, recording;

    void finishRecording() { enough = true; }

    void dropRecording() {
        dropped = true;
        enough = true;
    }

    /** Records and sends it to the A17. False if the last one is still finishing. */
    synchronized boolean record(final boolean answer) {
        if (recording) return false;
        recording = true;
        enough = false;
        dropped = false;
        new Thread(new Runnable() {
            public void run() {
                try {
                    String trouble = recordNow(answer);
                    if (!dropped) screen.recorded(trouble);
                } finally {
                    recording = false;
                }
            }
        }).start();
        return true;
    }

    /** Returns what went wrong, or null. */
    private String recordNow(boolean answer) {
        String why = "";
        for (int i = 0; i < SOUNDS.length; i++) {
            Player p = null;
            try {
                p = Manager.createPlayer(SOUNDS[i]);
                p.realize();
                RecordControl rc = (RecordControl) p.getControl("RecordControl");
                if (rc == null) throw new IOException("no recorder");
                ByteArrayOutputStream sound = new ByteArrayOutputStream();
                rc.setRecordStream(sound);
                rc.startRecord();
                p.start();
                long began = System.currentTimeMillis();
                screen.recording(began);
                while (running && !enough && System.currentTimeMillis() - began < RECORD_MS) pause(100);
                rc.commit();
                String kind = rc.getContentType();
                p.close();
                p = null;
                if (dropped) return null;
                byte[] data = sound.toByteArray();
                if (data.length == 0) throw new IOException("empty recording");
                return send(Wire.VOICE, Wire.pair(Wire.fields(new String[] {kind, answer ? "reply" : "remind"}), data)) ? null : "The link dropped before it was sent.";
            } catch (SecurityException e) {
                return "Recording was not allowed.";
            } catch (Throwable e) {
                why = message(e);
            } finally {
                if (p != null) p.close();
            }
        }
        return "The Nokia can't record: " + why;
    }

    // ---- Camera ----

    private volatile Player camera;
    private volatile VideoControl lens;
    private volatile boolean live;
    private volatile boolean snapping;
    private String cameraWay = "";

    /** Opens the viewfinder on the Nokia's own screen. */
    void openCamera(final int x, final int y, final int w, final int h) {
        new Thread(new Runnable() {
            public void run() { openCameraNow(x, y, w, h); }
        }).start();
    }

    private synchronized void openCameraNow(int x, int y, int w, int h) {
        closeCamera();
        String[] ways = {"capture://image", "capture://video", "capture://devcam0"};
        String why = "";
        for (int i = 0; i < ways.length; i++) {
            Player p = null;
            try {
                p = Manager.createPlayer(ways[i]);
                p.realize();
                VideoControl v = (VideoControl) p.getControl("VideoControl");
                if (v == null) throw new IOException("no picture");
                v.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, screen);
                try {
                    v.setDisplayLocation(x, y);
                    v.setDisplaySize(w, h);
                } catch (Throwable e) {
                    // It shows the size it likes.
                }
                v.setVisible(true);
                p.start();
                camera = p;
                lens = v;
                cameraWay = ways[i];
                screen.camera("");
                if (!screen.inCamera()) closeCamera();
                return;
            } catch (SecurityException e) {
                if (p != null) p.close();
                screen.camera("The camera was not allowed.");
                return;
            } catch (Throwable e) {
                why += ways[i].substring(10) + ": " + message(e) + ". ";
                if (p != null) p.close();
            }
        }
        screen.camera("This phone won't open its camera for an app. " + why);
    }

    void closeCamera() {
        live = false;
        Player p = camera;
        camera = null;
        lens = null;
        if (p != null) p.close();
    }

    boolean live() { return live; }

    void stopLive() { live = false; }

    /** Takes one photo, or small ones over and over. */
    void snap(final boolean many) {
        if (snapping || lens == null) return;
        snapping = true;
        live = many;
        new Thread(new Runnable() {
            public void run() {
                try {
                    snapNow(many);
                } finally {
                    live = false;
                    snapping = false;
                }
            }
        }).start();
    }

    private static final String[] PHOTO = {"encoding=jpeg&width=640&height=480", "encoding=jpeg&width=480&height=640",
        "encoding=jpeg&width=320&height=240", "encoding=jpeg", null};
    private static final String[] TINY = {"encoding=jpeg&width=160&height=120", "encoding=jpeg&width=120&height=160",
        "encoding=jpeg&width=320&height=240", "encoding=jpeg", null};

    private void snapNow(boolean many) {
        String[] ways = many ? TINY : PHOTO;
        int at = 0;
        String why = "";
        screen.camera(many ? "Starting" : "Taking the photo");
        for (int n = 1; at < ways.length; ) {
            VideoControl v = lens;
            if (v == null || (many && !live)) return;
            try {
                long began = System.currentTimeMillis();
                byte[] picture = v.getSnapshot(ways[at]);
                if (picture == null || picture.length == 0) throw new IOException("empty picture");
                long took = System.currentTimeMillis() - began;
                if (picture.length > Wire.MAX - 1000) throw new IOException("picture too big");
                if (!many) screen.camera("Sending " + (picture.length / 1024 + 1) + " KB");
                String how = cameraWay + " " + ways[at] + ", " + took + " ms, offers "
                    + System.getProperty("video.snapshot.encodings");
                if (!send(Wire.PHOTO, Wire.pair(Wire.fields(new String[] {many ? "live" : "photo", how}), picture))) {
                    screen.camera("Not linked to your A17.");
                    return;
                }
                if (!many) {
                    screen.camera("Sent to your A17.");
                    return;
                }
                screen.camera("Live, picture " + n++);
            } catch (SecurityException e) {
                screen.camera("The photo was not allowed.");
                return;
            } catch (Throwable e) {
                why = message(e);
                at++;
            }
        }
        screen.camera("No photo: " + why);
    }

    // ---- Small things ----

    private volatile int batterySent = -1;

    /** In percent, or -1 if this phone doesn't tell. */
    static int battery() {
        String s = System.getProperty("com.nokia.mid.batterylevel");
        if (s == null) return -1;
        int n = 0, digits = 0;
        for (int i = 0; i < s.length() && digits < 3; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                n = n * 10 + c - '0';
                digits++;
            } else if (digits > 0) {
                break;
            }
        }
        return digits == 0 || n > 100 ? -1 : n;
    }

    private String about() {
        return System.getProperty("microedition.platform")
            + "; records " + System.getProperty("audio.encodings")
            + "; battery " + System.getProperty("com.nokia.mid.batterylevel")
            + "; memory " + Runtime.getRuntime().totalMemory() / 1024 + " KB"
            + "; version " + app.getAppProperty("MIDlet-Version")
            + "; last closed " + lastClose
            + "; drops " + drops + "; longest " + longest / 1000 + " s";
    }

    String version() { return app.getAppProperty("MIDlet-Version"); }

    private void say(String s) {
        status = s;
        screen.repaint();
    }

    static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            // Carry on.
        }
    }

    private static final String ADDRESS = "a17v2", GOODBYE = "bye", CONFIG = "config", CHOICES = "choices",
        WEATHER = "weather", CALENDAR = "calendar", GYM = "gym", DIARY = "diary", PLAN = "plan",
        LISTS = "lists", TICKS = "ticks", NOTES = "notes", NEWS = "news";

    String config() { return load(CONFIG); }

    String weather() { return load(WEATHER); }

    String calendar() { return load(CALENDAR); }

    String plan() { return load(PLAN); }

    /** Copies one of the A17's events into the Nokia's own calendar. The Nokia asks permission. */
    String copyToDiary(String[] events, int which) {
        try {
            return Diary.copy(events, which, new Diary.Memory() {
                public String load() { return Phone.load(DIARY); }

                public void save(String s) { Phone.save(DIARY, s); }
            });
        } catch (Throwable e) {
            return "This phone won't let apps use its calendar."; // The calendar classes are missing.
        }
    }

    String gym() { return load(GYM); }

    void gym(String s) { save(GYM, s); }

    String lists() { return load(LISTS); }

    String pages() { return load(NOTES); }

    String news() { return load(NEWS); }

    String ticks() { return load(TICKS); }

    void ticks(String s) { save(TICKS, s); }

    String choices() { return load(CHOICES); }

    void choices(String s) { save(CHOICES, s); }

    /** How the app last closed, to be read out by the A17. */
    private final String lastClose = String.valueOf(load(GOODBYE));

    void closing(String how) { save(GOODBYE, how); }

    private static String load(String name) {
        try {
            RecordStore store = RecordStore.openRecordStore(name, false);
            try {
                return string(store.getRecord(1));
            } finally {
                store.closeRecordStore();
            }
        } catch (Throwable e) {
            return null;
        }
    }

    private static void save(String name, String s) {
        if (s.equals(load(name))) return;
        try {
            byte[] b = Wire.text(s);
            RecordStore store = RecordStore.openRecordStore(name, true);
            try {
                if (store.getNumRecords() == 0) store.addRecord(b, 0, b.length);
                else store.setRecord(1, b, 0, b.length);
            } finally {
                store.closeRecordStore();
            }
        } catch (Exception e) {
            // It will search again next time.
        }
    }
}
