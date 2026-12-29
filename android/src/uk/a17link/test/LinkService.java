package uk.a17link.test;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.UUID;
import link.Session;
import link.Wire;

/** Waits for the Nokia and stays connected to it while the app is in the background. */
public class LinkService extends Service implements Session.Host {
    static final String STOP = "stop";
    private static final UUID ID = UUID.fromString("a17c0de0-6303-4c1a-9b7e-2010b1ee6303");
    private static final UUID NOKIA_ID = UUID.fromString("a17c0de1-6303-4c1a-9b7e-2010b1ee6303");
    static final String CHANNEL = "link";
    private static final int NOKIA_QUIET_MS = 25000;

    /** The running service, or null. Only used inside this app. */
    static volatile LinkService live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile BluetoothServerSocket server;
    private volatile Session session;
    private volatile long linkedAt;
    private volatile String problem = "";
    private MediaPlayer finder;
    private int volumeBefore = -1;
    private Speech speech;
    private int battery = -1;
    /** Everything for the Nokia goes through here, so that it arrives in the right order. */
    private final java.util.concurrent.ExecutorService post = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (!running) {
            running = true;
            live = this;
            speech = new Speech(this);
            Setup.forgetClaude(this);
            new Thread(this::listen, "listen").start();
            new Thread(this::call, "call").start();
            main.postDelayed(this::watch, 5000);
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        live = null;
        main.removeCallbacksAndMessages(null);
        find(false);
        closeQuietly(server);
        Session s = session;
        if (s != null) s.close();
        post.shutdown();
        super.onDestroy();
    }

    // ---- Link ----

    private void listen() {
        while (running) {
            BluetoothAdapter radio = getSystemService(BluetoothManager.class).getAdapter();
            if (radio == null || !radio.isEnabled()) {
                problem = "Bluetooth is off";
                SystemClock.sleep(3000);
                continue;
            }
            try (BluetoothServerSocket s = radio.listenUsingRfcommWithServiceRecord(Wire.NAME, ID)) {
                server = s;
                problem = "";
                Results.log(this, "Listening for the Nokia");
                while (running) {
                    BluetoothSocket c = s.accept();
                    Results.log(this, "The Nokia called");
                    new Thread(() -> talk(c), "session").start();
                }
            } catch (IOException | SecurityException e) {
                if (running) {
                    problem = "Bluetooth said: " + e.getMessage();
                    SystemClock.sleep(2000);
                }
            }
        }
    }

    /** The second route: this phone calls the Nokia, in case the Nokia can't find this one. */
    private void call() {
        String last = "";
        while (running) {
            SystemClock.sleep(9000);
            if (!running || isLinked() || NokiaApp.busy) continue;
            String how;
            BluetoothSocket c = null;
            try {
                BluetoothDevice nokia = nokia(this);
                if (nokia == null) {
                    how = "No Nokia is paired with this A17";
                } else {
                    c = nokia.createInsecureRfcommSocketToServiceRecord(NOKIA_ID);
                    c.connect();
                    how = "Called the Nokia and it answered";
                    BluetoothSocket open = c;
                    new Thread(() -> talk(open), "session").start();
                }
            } catch (IOException | SecurityException e) {
                how = "Calling the Nokia failed: " + e.getMessage();
                closeQuietly(c);
            }
            if (!how.equals(last)) Results.log(this, how);
            last = how;
        }
    }

    /** The paired phone that looks most like the Nokia, or null. */
    static BluetoothDevice nokia(Context c) {
        BluetoothAdapter radio = c.getSystemService(BluetoothManager.class).getAdapter();
        if (radio == null) return null;
        BluetoothDevice phone = null;
        for (BluetoothDevice d : radio.getBondedDevices()) {
            String name = d.getName() == null ? "" : d.getName().toLowerCase(java.util.Locale.ROOT);
            if (name.contains("nokia") || name.contains("6303")) return d;
            BluetoothClass k = d.getBluetoothClass();
            if (k != null && k.getMajorDeviceClass() == BluetoothClass.Device.Major.PHONE) phone = d;
        }
        return phone;
    }

    private void talk(BluetoothSocket c) {
        try {
            new Session(c.getInputStream(), c.getOutputStream(), c, this).run();
        } catch (IOException e) {
            closeQuietly(c);
            Results.log(this, "The link failed to open: " + e.getMessage());
        }
    }

    /** Ends a link that has gone silent, so that the Nokia can come back. */
    private void watch() {
        Session s = session;
        if (s != null && s.quietMs() > NOKIA_QUIET_MS) s.close();
        getSystemService(NotificationManager.class).notify(1, note());
        tellBattery(false);
        if (isLinked() && SystemClock.elapsedRealtime() - newsAt > NEWS_MS) tellNews();
        main.postDelayed(this::watch, 5000);
    }

    private void tellBattery(boolean anyway) {
        int now = getSystemService(android.os.BatteryManager.class)
            .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (!anyway && now == battery || !isLinked()) return;
        battery = now;
        quietly(Wire.STATUS, "" + now);
    }

    private static final int NEWS_MS = 30 * 60 * 1000;
    private volatile long newsAt;

    /** Sends the weather and the next events. Fetching takes a moment, so not on the main thread. */
    void tellNews() {
        newsAt = SystemClock.elapsedRealtime();
        new Thread(() -> {
            quietly(Wire.CALENDAR, Agenda.forNokia(this));
            quietly(Wire.PLAN, Plan.forNokia(this));
            quietly(Wire.LISTS, Pages.forNokia(this, Pages.LISTS));
            quietly(Wire.NOTES, Pages.forNokia(this, Pages.NOTES));
            quietly(Wire.WEATHER, Weather.forNokia(this));
            quietly(Wire.NEWS, News.forNokia(this));
        }, "news").start();
    }

    @Override public void report(String s) { Results.log(this, "Nokia: " + s); }

    @Override public void refresh(String what) { tellNews(); }

    /** Sends the saved replies, after a change or for a new link. */
    void tellSetup() { quietly(Wire.CONFIG, Setup.forNokia(this)); }

    /** Sends without a line in the results. */
    void quietly(int type, String text) {
        if (!isLinked()) return;
        post(s -> s.send(type, text));
    }

    private void post(java.util.function.Consumer<Session> what) {
        try {
            post.execute(() -> {
                Session s = session;
                if (s != null) what.accept(s);
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // The link is being stopped.
        }
    }

    boolean isLinked() { return linkedAt != 0; }

    long linkedMs() { return linkedAt == 0 ? 0 : SystemClock.elapsedRealtime() - linkedAt; }

    String state() {
        if (isLinked()) return "Linked to the Nokia for " + Results.time(linkedMs());
        return problem.isEmpty() ? "Waiting for the Nokia" : problem;
    }

    /** Sends in the background. Bluetooth must not hold up the screen. */
    private void send(java.util.function.Function<Session, Boolean> what, String log) {
        if (!isLinked()) Results.log(this, log + " (not linked, so not sent)");
        else post(s -> Results.log(this, log + (what.apply(s) ? "" : " (not sent)")));
    }

    void message(String who, String text) { send(s -> s.message(who, text), "Test message sent"); }

    void call(String who) { send(s -> s.send(Wire.CALL, who), "Call shown on the Nokia"); }

    void inCall(String who) { send(s -> s.send(Wire.IN_CALL, who), "The Nokia shows the call is under way"); }

    void callEnded() {
        pretending = false;
        send(s -> s.send(Wire.CALL_END, ""), "Call ended");
    }

    private volatile boolean pretending;

    void pretendCall() {
        pretending = true;
        call("Test caller");
    }

    void reply(String text) { send(s -> s.send(Wire.REPLY, text), "Told the Nokia: " + text); }

    // ---- Asked for by the Nokia ----

    @Override public void linked(Session s, String about) {
        Session old;
        synchronized (this) {
            old = session;
            session = s;
            linkedAt = SystemClock.elapsedRealtime();
        }
        // The Nokia only introduces itself when its last link is gone, so the newest one wins.
        if (old != null) old.close();
        java.util.regex.Matcher v = java.util.regex.Pattern.compile("version ([0-9.]+)").matcher(about);
        if (v.find()) Results.nokiaVersion(this, v.group(1));
        Results.log(this, "Linked. Nokia: " + about);
        main.post(() -> {
            tellSetup();
            tellBattery(true);
            tellTimer();
            if (timerLeft() == 0) ringOld.run();
            tellNews();
            Notes.again();
            Calls.again();
        });
    }

    @Override public void ended(Session s, long ms) {
        synchronized (this) {
            if (session == s) {
                session = null;
                linkedAt = 0;
                nokiaBattery = -1;
                nokiaRings = false;
                main.post(() -> {
                    find(false);
                    Lens.ask(this, "off");
                });
            }
        }
        Results.linkLasted(this, ms);
    }

    @Override public void answer() { main.post(() -> press("Answer", Calls::answer)); }

    @Override public void decline() { main.post(() -> press("Decline", Calls::decline)); }

    @Override public void hangUp() { main.post(() -> press("Hang up", Calls::hangUp)); }

    private void press(String button, java.util.function.Function<Context, String> calls) {
        boolean locked = getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
        String how = pretending ? button + " worked on the pretend call" : calls.apply(this);
        Results.log(this, button + " pressed, A17 " + (locked ? "locked" : "unlocked") + ": " + how);
        reply(how);
        if (!pretending) return;
        if (button.equals("Answer")) inCall("Test caller");
        else callEnded();
    }

    @Override public void find(boolean ring) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> find(ring));
            return;
        }
        AudioManager audio = getSystemService(AudioManager.class);
        if (!ring) {
            if (finder != null) finder.release();
            finder = null;
            if (volumeBefore >= 0) audio.setStreamVolume(AudioManager.STREAM_ALARM, volumeBefore, 0);
            volumeBefore = -1;
            return;
        }
        if (finder != null) return;
        try {
            volumeBefore = audio.getStreamVolume(AudioManager.STREAM_ALARM);
            audio.setStreamVolume(AudioManager.STREAM_ALARM,
                audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            Uri tone = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE);
            if (tone == null) tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            finder = new MediaPlayer();
            finder.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM).build());
            finder.setDataSource(this, tone);
            finder.setLooping(true);
            finder.prepare();
            finder.start();
            Results.log(this, "Find my A17: ringing");
        } catch (IOException | RuntimeException e) {
            find(false);
            Results.log(this, "Find my A17 failed: " + e);
            reply("The A17 couldn't ring");
        }
    }

    @Override public void voice(String kind, boolean answer, byte[] sound) {
        long arrived = SystemClock.elapsedRealtime();
        Results.log(this, "Recording arrived: " + sound.length / 1024 + " KB, " + kind);
        main.post(() -> speech.listen(sound, x -> { }, heard -> {
            Results.log(this, "Words after " + (SystemClock.elapsedRealtime() - arrived) / 100 / 10.0 + " s");
            if (Speech.failed(heard)) tell(heard);
            else if (answer) quietly(Wire.HEARD, heard);
            else remind(heard);
        }));
    }

    // ---- Reminders and the camera ----

    @Override public void remind(String words) {
        Reminder r = Reminder.read(words, java.util.Calendar.getInstance());
        if (r == null) tell("There was nothing in it.");
        else quietly(Wire.REMIND_CHECK, Wire.fields(new String[] {words, r.what, r.number()}));
    }

    @Override public void saveReminder(String what, String start) {
        String how = Reminder.save(this, what, start);
        Results.log(this, "Reminder: " + (how.startsWith("Saved") ? "saved" : how));
        tell(how);
        if (how.startsWith("Saved")) tellNews();
    }

    private static final int LOW = 15, NOT_LOW = 25, LOW_NOTE = 8;
    private volatile int nokiaBattery = -1;
    private boolean toldLow;
    private volatile boolean nokiaRings;

    /** In percent, or -1 while it isn't known. */
    int nokiaBattery() { return isLinked() ? nokiaBattery : -1; }

    @Override public void nokiaBattery(int percent) {
        nokiaBattery = percent;
        if (percent > NOT_LOW) toldLow = false;
        if (percent < 0 || percent > LOW || toldLow || !Setup.lowAlert(this)) return;
        toldLow = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("battery", "Nokia's battery is low", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(LOW_NOTE, new Notification.Builder(this, "battery").setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setContentTitle("Charge the Nokia").setContentText("Its battery is at " + percent + "%").setAutoCancel(true).build());
    }

    // ---- The timer that rings the Nokia ----

    /** When it rings, by elapsedRealtime. It outlives the service, which Android may restart. */
    private static volatile long timerEnd;
    private static volatile boolean timerTold = true, timerKept;
    static volatile String soundSays = "";

    static int timerLeft() {
        long end = timerEnd;
        return end == 0 ? -1 : (int) Math.max(0, (end - SystemClock.elapsedRealtime() + 999) / 1000);
    }

    /** Whether the Nokia counts by itself, so that the link may drop. */
    static boolean timerKept() { return timerKept; }

    /** Versions before 1.7 of the Nokia app know no timer, so this phone has to ring them. */
    static boolean knowsTimer(Context c) { return nokiaHas(c, 10700); }

    static boolean knowsCallAgain(Context c) { return nokiaHas(c, 10701); }

    private static boolean nokiaHas(Context c, int least) {
        String[] v = Results.nokiaVersion(c).split("\\.");
        int n = 0;
        for (int i = 0; i < 3; i++) n = n * 100 + (i < v.length ? Wire.number(v[i], 0) : 0);
        return n >= least;
    }

    void timer(int seconds) {
        timerEnd = seconds <= 0 ? 0 : SystemClock.elapsedRealtime() + seconds * 1000L;
        timerKept = false;
        timerTold = false;
        tellTimer();
        main.removeCallbacks(ringOld);
        if (seconds > 0) main.postDelayed(ringOld, seconds * 1000L);
        else if (nokiaRings) ringNokia(false);
    }

    /** Also after a new link, for a timer that was set without one. */
    private void tellTimer() {
        if (timerTold || !isLinked() || !knowsTimer(this)) return;
        timerTold = true;
        int left = timerLeft();
        quietly(Wire.TIMER, Wire.fields(new String[] {"" + (left < 0 ? 0 : Math.max(1, left)), Setup.plain(Setup.caller(this)), Setup.callsAgain(this) ? "1" : "", Setup.simpleTones(this) ? "1" : ""}));
    }

    private final Runnable ringOld = () -> {
        if (timerEnd == 0) return;
        if (knowsTimer(this) && timerTold) {
            timerEnd = 0;
            return;
        }
        if (!isLinked()) {
            Results.log(this, "Timer: it ended without a link");
            return; // It rings as soon as there is one again.
        }
        timerEnd = 0;
        timerTold = true;
        ringNokia(true);
    };

    @Override public void timer(String how) {
        int left = Wire.number(how, -1);
        if (left >= 0) {
            timerEnd = SystemClock.elapsedRealtime() + left * 1000L;
            timerKept = true;
            // Clears it here even if the Nokia's word that it rang gets lost.
            main.removeCallbacks(ringOld);
            main.postDelayed(ringOld, left * 1000L + 2000);
        } else if (how.equals("rang")) {
            timerEnd = 0;
            Results.log(this, "Timer: the Nokia rang");
        } else if (!how.equals("off")) {
            soundSays = how.equals("sound") ? "The Nokia has it" : how;
            if (!how.equals("sound")) Results.log(this, "Timer: " + how);
        }
    }

    void sound(String kind, byte[] file) {
        soundSays = "Sending it to the Nokia";
        post(s -> s.send(Wire.SOUND, Wire.pair(kind, file)));
    }

    boolean nokiaRings() { return isLinked() && nokiaRings; }

    void ringNokia(boolean on) {
        nokiaRings = on;
        quietly(Wire.RING, on ? "on" : "off");
    }

    @Override public void found() { nokiaRings = false; }

    @Override public void lens(String what) { main.post(() -> Lens.ask(this, what)); }

    void frame(byte[] picture) { post(s -> s.send(Wire.FRAME, picture)); }

    /** Like reply, but not worth a line in the results. */
    private void tell(String text) {
        quietly(Wire.REPLY, text);
    }

    // ---- Messages and photos ----

    @Override public void replyTo(int message, String text) {
        main.post(() -> {
            String how = Notes.answer(this, message, text);
            Results.log(this, "Answer to a message: " + (how.startsWith("Sent") ? "sent" : "not sent"));
            tell(how);
        });
    }

    @Override public void clearMessages() { main.post(Notes::cleared); }

    @Override public void photo(boolean live, String how, byte[] picture) { Photos.arrived(this, live, how, picture); }

    // ---- The notification that keeps the link alive ----

    static void noteChannel(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Link to the Nokia", NotificationManager.IMPORTANCE_LOW));
    }

    static boolean noteHidden(Context c) {
        NotificationChannel n = c.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
        return n != null && n.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    private Notification note() {
        noteChannel(this);
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("A17 Link")
            .setContentText(isLinked() ? "Linked to the Nokia" : state())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .build();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) try { c.close(); } catch (IOException e) { /* Already closed. */ }
    }
}
