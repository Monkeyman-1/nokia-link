package uk.a17link.test;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.companion.AssociationRequest;
import android.companion.BluetoothDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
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
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** One page: set everything up, see how the link is doing, run the tests. */
public class MainActivity extends Activity {
    private static final int DARK = 0xff020b24, PANEL = 0xff0d2350, INK = 0xffffffff,
        SOFT = 0xffc3dcf7, PALE = 0xffbfe0fb, INKDARK = 0xff04142f;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout page;
    private TextView state, longest, log;
    /** What the Nokia opens with keys 1 to 5 while they have no project. */
    private static final String[] SPARE = {"Weather", "Calendar", "Gym timer", "Camera", "Day plan"};
    private final Button[] keys = new Button[9];
    private Button claude, model, town, calendar;
    private TextView spent, photoText;
    private ImageView photo;
    private Bitmap shown;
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

        text("A17 Link", 26, INK, true);
        state = text("", 18, SOFT, false);
        longest = text("", 16, SOFT, false);

        update = button("Check for an update", v -> checkForUpdate(true));
        update.setVisibility(Update.possible(this) ? View.VISIBLE : View.GONE);

        heading("Set up");
        allow = button("1. Allow Bluetooth, sound and notifications", v -> askPermissions());
        companion = button("2. Choose the Nokia", v -> chooseNokia());
        access = button("3. Allow it to see messages and calls", v -> open(new Intent(
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        battery = button("4. Keep the link awake", v -> open(new Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        sendApp = button("5. Send the Nokia app by Bluetooth", v -> sendNokiaApp());

        heading("Claude");
        claude = button("Add your Claude key", v -> askClaudeKey());
        model = button("", v -> chooseModel());
        spent = text("", 15, SOFT, false);

        heading("Keys 1 to 9");
        for (int i = 1; i <= 9; i++) {
            int key = i;
            keys[i - 1] = button("", v -> editProject(key));
        }

        heading("Messages");
        button("Change the saved replies", v -> editReplies());
        button("Choose which apps reach the Nokia", v -> chooseApps());

        heading("Weather and calendar");
        town = button("", v -> askTown());
        calendar = button("Allow it to read the calendar", v -> {
            if (!Agenda.allowed(this)) requestPermissions(new String[] {Manifest.permission.READ_CALENDAR}, 3);
        });
        button("Send events to the Nokia's own calendar", v -> chooseEvents());
        TextView credit = text(Weather.CREDIT, 13, SOFT, false);
        credit.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))));

        heading("Day plan");
        text("Your usual week. The Nokia shows it hour by hour, together with your calendar.", 15, SOFT, false);
        button("Change the weekly timetable", v -> chooseDay());

        heading("Nokia camera");
        photoText = text("Open More, then Camera on the Nokia. Photos appear here and in the gallery.", 15, SOFT, false);
        photo = new ImageView(this);
        photo.setAdjustViewBounds(true);
        photo.setVisibility(View.GONE);
        photo.setContentDescription("The last picture from the Nokia");
        page.addView(photo, room(8));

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
        main.postDelayed(this::tick, shown == null ? 1000 : 300);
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
        String place = Weather.town(this);
        town.setText(place.isEmpty() ? "Choose your town" : "Town: " + place);
        done(calendar, Agenda.allowed(this));
        done(claude, !Setup.claudeKey(this).isEmpty());
        model.setText("Model: " + Setup.MODEL_NAMES[Setup.model(this)]);
        spent.setText(String.format(java.util.Locale.UK, "Spent from here so far: about $%.2f", Setup.spent(this)));
        for (int i = 1; i <= 9; i++) {
            String name = Setup.name(this, i);
            keys[i - 1].setText(i + ". " + (!name.isEmpty() ? name : i <= SPARE.length ? SPARE[i - 1] + " (no project)" : "Empty"));
            keys[i - 1].setTextColor(name.isEmpty() ? SOFT : INKDARK);
            keys[i - 1].setBackground(panel(name.isEmpty() ? PANEL : PALE));
        }
        if (shown != Photos.last) {
            shown = Photos.last;
            photo.setImageBitmap(shown);
            photo.setVisibility(View.VISIBLE);
            photoText.setText(Photos.about);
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
        if (code == 3 && LinkService.live != null) LinkService.live.tellNews();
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
        Results.log(this, "Opened sharing to send the Nokia app");
        sendFile(NokiaFile.URI, NokiaFile.TYPE);
    }

    private void sendFile(Uri file, String type) {
        Intent send = new Intent(Intent.ACTION_SEND).setType(type)
            .putExtra(Intent.EXTRA_STREAM, file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri(file.getLastPathSegment(), file));
        // Straight to the A17's own Bluetooth screen, which saves a tap where it is allowed.
        try {
            startActivity(new Intent(send).setPackage("com.android.bluetooth"));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            open(Intent.createChooser(send, "Choose Bluetooth, then the Nokia"));
        }
    }

    // ---- Claude, keys and messages ----

    private EditText field(LinearLayout to, String label, String value, int type) {
        TextView t = new TextView(this);
        t.setText(label);
        to.addView(t);
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setText(value);
        t.setLabelFor(e.getId());
        e.setContentDescription(label);
        to.addView(e);
        return e;
    }

    private LinearLayout form() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(24), dp(12), dp(24), 0);
        return f;
    }

    private AlertDialog.Builder dialog(String title, View form, Runnable save) {
        ScrollView s = new ScrollView(this);
        s.addView(form);
        return new AlertDialog.Builder(this).setTitle(title).setView(s).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> {
                save.run();
                if (LinkService.live != null) LinkService.live.tellSetup();
                refresh();
            });
    }

    private void askClaudeKey() {
        LinearLayout f = form();
        // Never shows a key that is already there.
        EditText e = field(f, "Paste a key from platform.claude.com, under API keys. It stays on this phone.", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        AlertDialog.Builder d = dialog("Claude key", f, () -> {
            String k = e.getText().toString().trim();
            if (k.isEmpty()) return;
            if (!k.startsWith("sk-ant-")) toast("Claude keys start with sk-ant-. Please check it");
            else Setup.claudeKey(this, k);
        });
        if (!Setup.claudeKey(this).isEmpty()) d.setNeutralButton("Remove the key", (x, w) -> {
            Setup.claudeKey(this, "");
            refresh();
        });
        d.show();
    }

    private void chooseModel() {
        new AlertDialog.Builder(this).setTitle("Model").setSingleChoiceItems(Setup.MODEL_NAMES, Setup.model(this), (d, n) -> {
            Setup.model(this, n);
            d.dismiss();
            refresh();
        }).show();
    }

    private void editProject(int key) {
        LinearLayout f = form();
        int words = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        EditText name = field(f, "Name on the Nokia", Setup.name(this, key), words);
        int[] picture = {Setup.picture(this, key)};
        Button pick = new Button(this);
        pick.setAllCaps(false);
        pick.setText("Picture: " + Setup.PICTURES[picture[0]]);
        pick.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Picture")
            .setSingleChoiceItems(Setup.PICTURES, picture[0], (d, n) -> {
                picture[0] = n;
                pick.setText("Picture: " + Setup.PICTURES[n]);
                d.dismiss();
            }).show());
        f.addView(pick);
        EditText about = field(f, "What Claude should know about it. You can paste your project's instructions here.",
            Setup.about(this, key), words | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        dialog("Key " + key, f, () -> Setup.project(this, key, name.getText().toString(), picture[0],
            about.getText().toString())).show();
    }

    private void askTown() {
        LinearLayout f = form();
        EditText e = field(f, "Town or postcode. Only this is sent to the weather service.", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this).setTitle("Your town").setView(f).setNegativeButton("Cancel", null)
            .setPositiveButton("Search", (d, w) -> {
                String name = e.getText().toString().trim();
                if (!name.isEmpty()) findTown(name);
            }).show();
    }

    private void findTown(String name) {
        new Thread(() -> {
            List<Weather.Town> found = null;
            try {
                found = Weather.search(name);
            } catch (IOException e) {
                Results.log(this, "Looking for a town failed: " + e.getMessage());
            }
            List<Weather.Town> all = found;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (all == null || all.isEmpty()) {
                    toast(all == null ? "Couldn't reach the weather service. Is the A17 online?" : "No town with that name");
                    return;
                }
                String[] names = new String[all.size()];
                for (int i = 0; i < names.length; i++) names[i] = all.get(i).name + "\n" + all.get(i).where;
                new AlertDialog.Builder(this).setTitle("Which one?").setItems(names, (d, n) -> {
                    Weather.town(this, all.get(n));
                    if (LinkService.live != null) LinkService.live.tellNews();
                    refresh();
                }).show();
            });
        }).start();
    }

    private void chooseEvents() {
        if (!Agenda.allowed(this)) {
            toast("Allow it to read the calendar first");
            return;
        }
        List<String[]> all = EventFile.next(this);
        if (all.isEmpty()) {
            toast("Nothing in your calendar for the next two weeks");
            return;
        }
        String[] names = new String[all.size()];
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            String[] e = all.get(i);
            boolean sent = EventFile.sent(this, e);
            on[i] = !sent;
            names[i] = e[3] + "\n" + e[1] + ", " + e[2] + (sent ? ", sent before" : "");
        }
        new AlertDialog.Builder(this).setTitle("Events to send").setMultiChoiceItems(names, on, (d, i, now) -> on[i] = now)
            .setNegativeButton("Cancel", null).setPositiveButton("Send", (d, w) -> {
                List<String[]> chosen = new ArrayList<>();
                for (int i = 0; i < on.length; i++) if (on[i]) chosen.add(all.get(i));
                if (chosen.isEmpty()) {
                    toast("Nothing chosen");
                    return;
                }
                try {
                    EventFile.write(this, chosen);
                } catch (IOException e) {
                    toast("Couldn't write the file");
                    return;
                }
                EventFile.sent(this, chosen, all);
                Results.log(this, "Opened sharing to send " + chosen.size() + " events");
                sendFile(NokiaFile.EVENTS, NokiaFile.EVENTS_TYPE);
            }).show();
    }

    private void chooseDay() {
        String[] names = new String[7];
        for (int i = 0; i < 7; i++) {
            int n = Plan.parts(Plan.day(this, i + 1)).size();
            names[i] = Plan.DAYS[i] + (n == 0 ? "" : " (" + n + ")");
        }
        new AlertDialog.Builder(this).setTitle("Weekly timetable").setItems(names, (d, n) -> editDay(n + 1))
            .setNegativeButton("Close", null).show();
    }

    private void editDay(int day) {
        LinearLayout f = form();
        EditText e = field(f, "One on each line, starting with the time. For example:\n07:00 Breakfast\n09:00-12:30 Work\n18:00-19:00 Gym",
            Plan.day(this, day), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        ScrollView s = new ScrollView(this);
        s.addView(f);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(Plan.DAYS[day - 1]).setView(s).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> saveDays(e.getText().toString(), day, day));
        if (day <= 5) b.setNeutralButton("Save Mon to Fri", (d, w) -> saveDays(e.getText().toString(), 1, 5));
        b.show();
    }

    private void saveDays(String all, int from, int to) {
        for (int i = from; i <= to; i++) Plan.day(this, i, all);
        int lost = Plan.lines(all) - Plan.parts(all).size();
        toast(lost == 0 ? "Saved" : lost + (lost == 1 ? " line has" : " lines have") + " no clear time, so the Nokia won't show " + (lost == 1 ? "it" : "them"));
        if (LinkService.live != null) LinkService.live.tellNews();
        chooseDay();
    }

    private void editReplies() {
        LinearLayout f = form();
        EditText e = field(f, "One on each line. The first nine are on keys 1 to 9.", Setup.replies(this),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        dialog("Saved replies", f, () -> Setup.replies(this, e.getText().toString())).show();
    }

    private void chooseApps() {
        java.util.Map<String, String> apps = Notes.apps(this);
        if (apps.isEmpty()) {
            toast("Apps appear here after their first notification");
            return;
        }
        String[] names = apps.keySet().toArray(new String[0]);
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) on[i] = Notes.on(this, apps.get(names[i]));
        new AlertDialog.Builder(this).setTitle("Apps that reach the Nokia")
            .setMultiChoiceItems(names, on, (d, n, yes) -> Notes.on(this, apps.get(names[n]), yes))
            .setPositiveButton("Done", null).show();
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
            toast("Working on it. The words appear on the Nokia");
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
