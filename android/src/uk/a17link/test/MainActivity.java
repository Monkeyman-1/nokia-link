package uk.a17link.test;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.companion.AssociationRequest;
import android.companion.BluetoothDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** One page: set up the permissions, run the tests, share the results. */
public class MainActivity extends Activity {
    private static final int DARK = 0xff020b24, PANEL = 0xff0d2350, INK = 0xffffffff,
        SOFT = 0xffc3dcf7, PALE = 0xffbfe0fb, INKDARK = 0xff04142f;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout page;
    private TextView state, longest, log;
    private Button allow, access, companion, battery, update, sendApp;
    private Update waiting;
    private boolean looking;
    private volatile boolean ready;
    private MediaPlayer player;
    private static long lastLook;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(DARK);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars()
                | android.view.WindowInsets.Type.displayCutout());
            page.setPadding(dp(16) + i.left, dp(16) + i.top, dp(16) + i.right, dp(24) + i.bottom);
            return in;
        });
        page.setPadding(dp(16), dp(16), dp(16), dp(24));

        text("A17 Link test", 26, INK, true);
        state = text("", 18, SOFT, false);
        longest = text("", 16, SOFT, false);

        update = button("Check for an update", v -> checkForUpdate(true));
        update.setVisibility(Update.possible(this) ? View.VISIBLE : View.GONE);

        heading("Set up");
        allow = button("1. Allow Bluetooth, sound and notifications", v -> askPermissions());
        companion = button("2. Choose the Nokia", v -> chooseNokia());
        access = button("3. Allow it to see WhatsApp calls", v -> open(new Intent(
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        battery = button("4. Keep the link awake", v -> open(new Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        sendApp = button("5. Send the Nokia app by Bluetooth", v -> sendNokiaApp());

        heading("Tests");
        button("Send a message to the Nokia", v -> with(s -> s.message("Test message", "Hello from the A17")));
        button("Pretend someone is calling", v -> with(LinkService::pretendCall));
        button("End the pretend call", v -> with(LinkService::callEnded));
        button("Play the last Nokia recording", v -> play());
        button("Turn the last recording into words", v -> hearAgain());
        button("Share the last recording", v -> shareRecording());

        heading("Results");
        button("Share the results", v -> share());
        button("Clear the results", v -> {
            Results.clear(this);
            refresh();
        });
        button("Stop the link", v -> stopService(new Intent(this, LinkService.class)));
        log = text("", 14, SOFT, false);
        log.setTextIsSelectable(true);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        if (granted(Manifest.permission.BLUETOOTH_CONNECT)) startLink();
        tick();
        if (System.currentTimeMillis() - lastLook > 60 * 60 * 1000) checkForUpdate(false);
    }

    @Override protected void onPause() {
        main.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (player != null) player.release();
        super.onDestroy();
    }

    private void tick() {
        refresh();
        main.postDelayed(this::tick, 1000);
    }

    private void refresh() {
        LinkService s = LinkService.live;
        state.setText(s != null ? s.state()
            : granted(Manifest.permission.BLUETOOTH_CONNECT) ? "The link is stopped" : "Press button 1 to start");
        long now = s == null ? 0 : s.linkedMs();
        longest.setText("Longest link: " + Results.time(Math.max(now, Results.longest(this)))
            + "\nTimes it ended: " + Results.ended(this));
        done(allow, permissionsMissing().isEmpty());
        done(companion, !getSystemService(CompanionDeviceManager.class).getAssociations().isEmpty());
        done(access, getSystemService(android.app.NotificationManager.class)
            .isNotificationListenerAccessGranted(new ComponentName(this, Calls.class)));
        done(battery, getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()));
        String nokia = Results.nokiaVersion(this);
        done(sendApp, nokia.equals(Update.nokiaVersion(this)));
        if (!nokia.isEmpty() && !nokia.equals(Update.nokiaVersion(this))) {
            sendApp.setText("5. The Nokia has version " + nokia + ". Send it " + Update.nokiaVersion(this));
        }
        String report = Results.report(this, now);
        if (!report.contentEquals(log.getText()) && !log.hasSelection()) log.setText(report);
    }

    // ---- Set up ----

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private List<String> permissionsMissing() {
        List<String> need = new ArrayList<>();
        for (String p : new String[] {Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.RECORD_AUDIO}) {
            if (!granted(p)) need.add(p);
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return need;
    }

    private void askPermissions() {
        List<String> need = permissionsMissing();
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (granted(Manifest.permission.BLUETOOTH_CONNECT)) startLink();
        refresh();
    }

    private void startLink() { startForegroundService(new Intent(this, LinkService.class)); }

    /** Telling Android that the Nokia belongs to this app is what lets a key on it open a call screen. */
    private void chooseNokia() {
        if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            toast("Do step 1 first");
            return;
        }
        BluetoothDevice nokia = LinkService.nokia(this);
        if (nokia == null) {
            toast("Pair the Nokia in the A17's Bluetooth settings first");
            open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        AssociationRequest ask = new AssociationRequest.Builder()
            .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(nokia.getAddress()).build())
            .setSingleDevice(true).build();
        getSystemService(CompanionDeviceManager.class).associate(ask, new CompanionDeviceManager.Callback() {
            @Override public void onDeviceFound(IntentSender chooser) {
                try {
                    startIntentSenderForResult(chooser, 2, null, 0, 0, 0);
                } catch (IntentSender.SendIntentException e) {
                    toast("Couldn't open the chooser");
                }
            }
            @Override public void onFailure(CharSequence why) {
                toast("Not chosen: " + why);
                Results.log(MainActivity.this, "Choosing the Nokia failed: " + why);
            }
        }, main);
    }

    private void sendNokiaApp() {
        try {
            NokiaFile.unpack(this);
        } catch (IOException e) {
            toast("The Nokia app is missing from this app");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType(NokiaFile.TYPE)
            .putExtra(Intent.EXTRA_STREAM, NokiaFile.URI)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri(NokiaFile.NAME, NokiaFile.URI));
        Results.log(this, "Opened sharing to send the Nokia app");
        // Straight to the A17's own Bluetooth screen, which saves a tap where it is allowed.
        try {
            startActivity(new Intent(send).setPackage("com.android.bluetooth"));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            open(Intent.createChooser(send, "Choose Bluetooth, then the Nokia"));
        }
    }

    // ---- Updates ----

    private void checkForUpdate(boolean asked) {
        if (!Update.possible(this) || looking) return;
        if (ready && asked) {
            Update.restart(this);
            return;
        }
        if (waiting != null && asked && Update.byBrowser(this)) {
            toast("Open the file when it has downloaded");
            open(new Intent(Intent.ACTION_VIEW, Uri.parse(waiting.url)));
            return;
        }
        if (waiting != null && asked && !getPackageManager().canRequestPackageInstalls()) {
            toast("Allow this app to install updates, then press the button again");
            open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        looking = true;
        lastLook = System.currentTimeMillis();
        new Thread(() -> {
            String[] end = {"Check for an update"};
            try {
                if (waiting != null && asked) {
                    waiting.install(getApplicationContext(), s -> runOnUiThread(() -> update.setText(s)));
                    end[0] = "Finishing the update";
                } else {
                    waiting = Update.check(getApplicationContext());
                    if (waiting != null && waiting.quiet(this)) {
                        runOnUiThread(() -> update.setText("Downloading " + waiting.name));
                        try {
                            waiting.fetch(getApplicationContext());
                            ready = true;
                            Results.log(this, "Downloaded " + waiting.name);
                        } catch (IOException e) {
                            // The browser is still a way to get it.
                            Results.log(this, "Update: " + e.getMessage());
                        }
                    }
                    end[0] = ready ? "Restart to use " + waiting.name : waiting != null ? (Update.byBrowser(this) ? "Download " + waiting.name + " in the browser"
                            : "Update to " + waiting.name)
                        : "Version " + Update.version(this) + " is the newest";
                }
            } catch (IOException | RuntimeException e) {
                Results.log(this, "Update: " + e.getMessage());
                if (asked) end[0] = "Couldn't update. Press to try again";
            }
            runOnUiThread(() -> {
                looking = false;
                update.setText(end[0]);
            });
        }).start();
    }

    // ---- Tests ----

    private void with(java.util.function.Consumer<LinkService> what) {
        LinkService s = LinkService.live;
        if (s == null || !s.isLinked()) toast("Open the app on the Nokia first");
        else what.accept(s);
    }

    private boolean recorded() {
        if (Speech.file(this).exists()) return true;
        toast("No recording yet. Press 1 on the Nokia");
        return false;
    }

    private void hearAgain() {
        LinkService s = LinkService.live;
        if (s == null) toast("Press button 1 first");
        else if (recorded()) {
            toast("Working on it. The answer appears under Results");
            s.hear(null, android.os.SystemClock.elapsedRealtime());
        }
    }

    private void shareRecording() {
        if (!recorded()) return;
        Intent send = new Intent(Intent.ACTION_SEND).setType("audio/amr")
            .putExtra(Intent.EXTRA_STREAM, NokiaFile.RECORDING).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri("recording", NokiaFile.RECORDING));
        open(Intent.createChooser(send, "Share the recording"));
    }

    private void play() {
        if (!recorded()) return;
        if (player != null) player.release();
        player = new MediaPlayer();
        try {
            player.setDataSource(Speech.file(this).getPath());
            player.prepare();
            player.start();
        } catch (IOException e) {
            toast("The A17 can't play this recording");
        }
    }

    private void share() {
        LinkService s = LinkService.live;
        open(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, Results.report(this, s == null ? 0 : s.linkedMs())), "Share the results"));
    }

    // ---- Drawing ----

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (android.content.ActivityNotFoundException e) {
            toast("The A17 has no screen for that");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(t, room(4));
        return t;
    }

    private void heading(String s) {
        TextView t = text(s, 20, INK, true);
        ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(24);
        t.setAccessibilityHeading(true);
    }

    private Button button(String s, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setTag(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(INKDARK);
        b.setMinHeight(dp(52));
        b.setBackground(panel(PALE));
        b.setOnClickListener(click);
        page.addView(b, room(8));
        return b;
    }

    private void done(Button b, boolean done) {
        b.setText(done ? b.getTag() + " (done)" : (String) b.getTag());
        b.setTextColor(done ? SOFT : INKDARK);
        b.setBackground(panel(done ? PANEL : PALE));
    }

    private GradientDrawable panel(int colour) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(dp(10));
        return d;
    }

    private LinearLayout.LayoutParams room(int above) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(above);
        return p;
    }
}
