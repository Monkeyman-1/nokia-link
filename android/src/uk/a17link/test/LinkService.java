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
    private static final String CHANNEL = "link";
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
    private Claude claude;
    private Aloud aloud;
    private int battery = -1;
    private volatile int turn; // goes up with every question and every cancel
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
            claude = new Claude(this);
            aloud = new Aloud(this);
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
        if (claude != null) claude.cancel();
        if (aloud != null) aloud.close();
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
            if (!running || isLinked()) continue;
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
            quietly(Wire.WEATHER, Weather.forNokia(this));
        }, "news").start();
    }

    @Override public void report(String s) { Results.log(this, "Nokia: " + s); }

    @Override public void refresh(String what) { tellNews(); }

    /** Sends the projects and saved replies, after a change or for a new link. */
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
                main.post(() -> find(false));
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

    @Override public void voice(String kind, byte[] sound) {
        long arrived = SystemClock.elapsedRealtime();
        Results.log(this, "Recording arrived: " + sound.length / 1024 + " KB, " + kind);
        hear(sound, arrived);
    }

    /** Turns a recording into words. Null means the last one again. */
    void hear(byte[] sound, long since) {
        main.post(() -> speech.listen(sound, this::tell, heard -> {
            Results.log(this, "Answer after " + (SystemClock.elapsedRealtime() - since) / 100 / 10.0 + " s");
            reply(heard);
        }));
    }

    /** Like reply, but not worth a line in the results. */
    private void tell(String text) {
        quietly(Wire.REPLY, text);
    }

    // ---- Talking to Claude ----

    @Override public void talk(int key, String kind, byte[] sound) {
        int mine = ++turn;
        claude.cancel();
        long arrived = SystemClock.elapsedRealtime();
        Results.log(this, "Question on key " + key + ": " + (sound.length / 1024 + 1) + " KB, " + kind);
        main.post(() -> speech.listen(sound, x -> { }, heard -> {
            if (mine != turn) return;
            Results.log(this, "Words after " + seconds(arrived));
            if (Speech.failed(heard)) say(Wire.TROUBLE, key, heard + ".");
            else think(key, heard, mine);
        }));
    }

    @Override public void ask(int key, String question) { think(key, question, ++turn); }

    private void think(int key, String question, int mine) {
        say(Wire.HEARD, key, question);
        long began = SystemClock.elapsedRealtime();
        new Thread(() -> {
            try {
                String answer = claude.ask(key, question);
                if (answer == null || mine != turn) return;
                Results.log(this, "Claude answered after " + seconds(began));
                say(Wire.SAID, key, answer);
            } catch (Claude.Trouble e) {
                if (mine != turn) return;
                Results.log(this, "No answer after " + seconds(began));
                say(Wire.TROUBLE, key, e.getMessage());
            }
        }, "claude").start();
    }

    private void say(int type, int key, String text) {
        quietly(type, Wire.fields(new String[] {"" + key, Setup.plain(text)}));
    }

    private static String seconds(long since) { return (SystemClock.elapsedRealtime() - since) / 100 / 10.0 + " s"; }

    @Override public void newTalk(int key) {
        turn++;
        claude.forget(key);
    }

    @Override public void stopTalk() {
        turn++;
        claude.cancel();
    }

    @Override public void readAloud(int key) {
        String text = Setup.plain(claude.last(key));
        if (text.isEmpty()) return;
        long began = SystemClock.elapsedRealtime();
        main.post(() -> aloud.say(text, (sound, trouble) -> {
            Results.log(this, sound == null ? "Reading aloud failed: " + trouble
                : "Read aloud: " + (sound.length / 1024 + 1) + " KB after " + seconds(began));
            if (sound == null) post(s -> s.message("Reading aloud", trouble));
            else post(s -> s.sound("audio/amr", sound));
        }));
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

    private Notification note() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Link to the Nokia",
            NotificationManager.IMPORTANCE_LOW));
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
