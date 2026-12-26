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
import javax.microedition.rms.RecordStore;

/** Keeps the link to the A17 alive and passes things between it and the screen. */
final class Phone implements Runnable, DiscoveryListener {
    static final int RECORD_MS = 10000;
    private static final int PING_MS = 5000;
    private static final int DEAD_MS = 20000;

    final LinkTest app;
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

    Phone(LinkTest app) {
        this.app = app;
        display = Display.getDisplay(app);
        screen = new Screen(this);
    }

    void start() {
        running = true;
        save(GOODBYE, "without a goodbye"); // Stays there if the phone just stops the app.
        new Thread(this).start();
        new Thread(new Runnable() {
            public void run() { heartbeat(); }
        }).start();
    }

    void stop() {
        running = false;
        silence();
        close();
    }

    boolean linked() { return linkedAt != 0; }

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
                talk((StreamConnection) Connector.open(url));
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

    private void talk(StreamConnection c) {
        if (!claim(c)) {
            try { c.close(); } catch (IOException e) { }
            return;
        }
        try {
            DataInputStream i = c.openDataInputStream();
            in = i;
            DataOutputStream o = c.openDataOutputStream();
            Wire.write(o, Wire.HELLO, Wire.text(about()));
            out = o;
            Wire first = Wire.read(i);
            linkedAt = System.currentTimeMillis();
            links++;
            if (address != null) save(ADDRESS, address);
            say("Linked to the A17");
            handle(first);
            while (running) handle(Wire.read(i));
        } catch (IOException e) {
            detail = "Link ended: " + message(e);
        } finally {
            close();
            ended();
            synchronized (this) { busy = false; }
        }
    }

    private static String message(Throwable e) {
        String s = e.getMessage();
        if (s != null && s.length() > 0) return s;
        s = e.getClass().getName();
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private void handle(Wire w) throws IOException {
        lastHeard = System.currentTimeMillis();
        switch (w.type) {
            case Wire.MESSAGE:
                alert(600);
                screen.message(w.first(), string(w.rest()));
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
            longest = Math.max(longest, System.currentTimeMillis() - since);
            if (running) drops++;
            silence();
            screen.callEnded();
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
    void sendLater(final int type) {
        new Thread(new Runnable() {
            public void run() { send(type, new byte[0]); }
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

    private void alert(int ms) {
        display.vibrate(ms);
        display.flashBacklight(ms * 2);
        try {
            Manager.playTone(84, 200, 100);
        } catch (Exception e) {
            // The phone may be on silent.
        }
    }

    private synchronized void ring() {
        if (ringer != null) return;
        try {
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
                while (running && screen.ringing()) {
                    display.vibrate(700);
                    display.flashBacklight(1200);
                    pause(1500);
                }
            }
        }).start();
    }

    synchronized void silence() {
        if (ringer != null) {
            ringer.close();
            ringer = null;
        }
        display.vibrate(0);
    }

    // ---- Recording ----

    private volatile boolean cutShort;

    void finishRecording() { cutShort = true; }

    /** Clear means WAV: bigger and slower to send than AMR, but nothing is squeezed out of it. */
    void record(final boolean clear) {
        cutShort = false;
        new Thread(new Runnable() {
            public void run() { recordNow(clear ? CLEAR : SMALL); }
        }).start();
    }

    private static final String[] SMALL = {"capture://audio?encoding=audio/amr", "capture://audio?encoding=amr",
        "capture://audio", "capture://audio?encoding=pcm&rate=8000&bits=16&channels=1"};
    private static final String[] CLEAR = {"capture://audio?encoding=audio/wav&rate=16000&bits=16&channels=1",
        "capture://audio?encoding=audio/wav&rate=8000&bits=16&channels=1", "capture://audio?encoding=audio/wav"};

    private void recordNow(String[] ways) {
        String why = "";
        for (int i = 0; i < ways.length; i++) {
            Player p = null;
            try {
                p = Manager.createPlayer(ways[i]);
                p.realize();
                RecordControl rc = (RecordControl) p.getControl("RecordControl");
                if (rc == null) throw new IOException("no recorder");
                ByteArrayOutputStream sound = new ByteArrayOutputStream();
                rc.setRecordStream(sound);
                rc.startRecord();
                p.start();
                long began = System.currentTimeMillis();
                screen.recording(began);
                while (running && !cutShort && System.currentTimeMillis() - began < RECORD_MS) {
                    pause(100);
                }
                rc.commit();
                String kind = rc.getContentType();
                p.close();
                p = null;
                byte[] data = sound.toByteArray();
                if (data.length == 0) throw new IOException("empty recording");
                screen.reply("Sending " + (data.length / 1024 + 1) + " KB");
                boolean sent = send(Wire.VOICE, Wire.pair(kind + "|" + ways[i], data));
                screen.reply(sent ? "Sent. Waiting for the A17" : "The link dropped before it was sent");
                return;
            } catch (SecurityException e) {
                screen.reply("Recording was not allowed");
                return;
            } catch (Throwable e) {
                why = e.toString();
            } finally {
                if (p != null) p.close();
            }
        }
        screen.reply("Can't record: " + why);
    }

    // ---- Small things ----

    private String about() {
        return System.getProperty("microedition.platform")
            + "; records " + System.getProperty("audio.encodings")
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

    private static final String ADDRESS = "a17v2", GOODBYE = "bye";

    /** How the app last closed, to be read out by the A17. */
    private final String lastClose = String.valueOf(load(GOODBYE));

    void closing(String how) { save(GOODBYE, how); }

    private static String load(String name) {
        try {
            RecordStore store = RecordStore.openRecordStore(name, false);
            try {
                return new String(store.getRecord(1));
            } finally {
                store.closeRecordStore();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static void save(String name, String s) {
        if (s.equals(load(name))) return;
        try {
            byte[] b = s.getBytes();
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
