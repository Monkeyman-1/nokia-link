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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import link.Wire;

/** The app's screens: a home screen, a page for each tool, and the settings. */
public class MainActivity extends Activity {
    private static final String HOME = "A17 Link", SETTINGS = "Settings", ALLOW = "What it may use", TESTS = "Tests", RESULTS = "Results",
        WEATHER = "Weather", PLAN = "Day plan", CALENDAR = "Calendar", LISTS = "Checklists", NOTES = "Notes", NEWS = "News",
        MESSAGES = "Messages", PHOTOS = "Photos", REMINDER = "Reminder", TIMER = "Fake call";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    /** The open pages, the one on screen last. */
    private final ArrayList<String> pages = new ArrayList<>();
    /** Keep the page on screen up to date. */
    private final List<Runnable> live = new ArrayList<>();
    private android.window.OnBackInvokedCallback back;
    private Look look;
    private LinearLayout page;

    // What the pages show, read away from the main thread
    private String[] weather = {"", ""}, agenda = {"0", "", ""}, plan = {"0", ""};
    List<Photos.Kept> photos = new ArrayList<>();
    private long read;
    private String typed = "";

    private Update waiting;
    private boolean looking;
    private volatile boolean ready;
    private String updateSays = "Check for an update";
    private static long lastLook;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        look = new Look(this);
        String[] open = b == null ? null : b.getStringArray("pages");
        if (open == null) pages.add(HOME);
        else pages.addAll(Arrays.asList(open));
        if (b != null) typed = b.getString("typed", "");
        show();
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putStringArray("pages", pages.toArray(new String[0]));
        b.putString("typed", typed);
    }

    @Override protected void onResume() {
        super.onResume();
        if (granted(Manifest.permission.BLUETOOTH_CONNECT)) startLink();
        read = 0;
        tick();
        if (System.currentTimeMillis() - lastLook > 60 * 60 * 1000) checkForUpdate(false);
    }

    @Override protected void onPause() {
        main.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override protected void onDestroy() {
        reader.shutdown();
        super.onDestroy();
    }

    private void tick() {
        refresh();
        if (SystemClock.elapsedRealtime() - read > 60000 || read == 0) read();
        main.postDelayed(this::tick, on(PHOTOS) && Photos.watching() ? 300 : 1000);
    }

    private void refresh() { for (Runnable r : live) r.run(); }

    /** Gets the weather, events, plan and photos again. */
    private void read() {
        read = SystemClock.elapsedRealtime();
        if (reader.isShutdown()) return;
        reader.execute(() -> {
            String[] e = Wire.split(Agenda.forNokia(this), 3), p = Wire.split(Plan.forNokia(this), 2);
            List<Photos.Kept> k = Photos.kept(this);
            main.post(() -> {
                agenda = e;
                plan = p;
                boolean more = !Photos.same(photos, k);
                photos = k;
                if (more && (on(HOME) || on(PHOTOS)) || on(CALENDAR)) show();
                else refresh();
            });
            // The internet may take a while, so the rest doesn't wait for it.
            String[] w = Wire.split(Weather.forNokia(this), 6);
            main.post(() -> {
                weather = w;
                if (on(WEATHER)) show();
                else refresh();
            });
        });
    }

    // ---- Pages ----

    private boolean on(String name) { return pages.get(pages.size() - 1).equals(name); }

    private void go(String name) {
        pages.add(name);
        scrolled = 0;
        show();
    }

    private void back() {
        if (pages.size() > 1) pages.remove(pages.size() - 1);
        scrolled = 0;
        show();
    }

    private int scrolled;

    /** Draws the page that is on top. */
    void show() {
        String name = pages.get(pages.size() - 1);
        View before = findViewById(android.R.id.content);
        if (before instanceof ViewGroup && ((ViewGroup) before).getChildAt(0) instanceof ScrollView && name.equals(before.getTag())) {
            scrolled = ((ViewGroup) before).getChildAt(0).getScrollY();
        }
        live.clear();
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(look.back());
        scroll.setFillViewport(true);
        page = look.column();
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return in;
        });
        page.setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(24));
        page.addView(look.top(name, name.equals(HOME) ? null : v -> back(), name.equals(HOME) ? v -> go(SETTINGS) : null));
        switch (name) {
            case SETTINGS: settings(); break;
            case ALLOW: allow(); break;
            case TESTS: tests(); break;
            case RESULTS: results(); break;
            case WEATHER: weather(); break;
            case PLAN: plan(); break;
            case CALENDAR: calendar(); break;
            case LISTS: pages(Pages.LISTS); break;
            case NOTES: pages(Pages.NOTES); break;
            case NEWS: news(); break;
            case MESSAGES: messages(); break;
            case PHOTOS: photos(); break;
            case REMINDER: reminder(); break;
            case TIMER: timer(); break;
            default: home(); break;
        }
        refresh();
        setContentView(scroll);
        before = findViewById(android.R.id.content);
        if (before != null) before.setTag(name);
        int to = scrolled;
        if (to > 0) scroll.post(() -> scroll.scrollTo(0, to));
        // The back gesture leaves the app from the home screen, and goes up a page anywhere else.
        if (Build.VERSION.SDK_INT >= 33) {
            if (pages.size() > 1 && back == null) {
                back = this::back;
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, back);
            } else if (pages.size() == 1 && back != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
                back = null;
            }
        }
    }

    @SuppressWarnings("deprecation") // For Android 12, which has no other way.
    @Override public void onBackPressed() {
        if (pages.size() > 1) back();
        else super.onBackPressed();
    }

    /** A line that opens or does something. */
    private Look.Row row(LinearLayout card, String title, String below, Runnable press) {
        Look.Row r = look.row(card, title, below, v -> press.run());
        r.view.setTag(title);
        return r;
    }

    private void home() {
        timerCard(true);
        LinearLayout todo = look.card(page);
        Look.Row first = row(todo, "", "", this::firstThing);
        live.add(() -> {
            String[] s = firstSays();
            todo.setVisibility(s == null ? View.GONE : View.VISIBLE);
            if (s != null) first.say(s[0], s[1]);
        });

        // The Nokia
        LinearLayout nokia = look.pale(page);
        nokia.addView(look.picture("nokia", 62, 126));
        LinearLayout side = look.column();
        look.beside(nokia, side, 18);
        look.text(side, "Nokia 6303i", 16, Look.DARK, false);
        LinearLayout line = look.line();
        side.addView(line);
        TextView charge = look.text(line, "", 32, Look.DARK, true);
        Look.Battery battery = look.battery(line);
        TextView state = look.text(side, "", 16, Look.DARK, false);
        Button find = look.button(side, "Find my Nokia", v -> with(s -> {
            s.ringNokia(!s.nokiaRings());
            refresh();
        }));
        live.add(() -> {
            LinkService s = LinkService.live;
            int now = s == null ? -1 : s.nokiaBattery();
            charge.setText(now < 0 ? "Nokia" : now + "%");
            line.setVisibility(now < 0 ? View.GONE : View.VISIBLE);
            battery.level(now);
            state.setText(s == null ? "The link is stopped" : s.isLinked() ? "Linked" : "Not linked. Open A17 Link on the Nokia");
            find.setText(s != null && s.nokiaRings() ? "Stop the ringing" : "Find my Nokia");
        });

        // Now and in an hour
        LinearLayout day = look.card(page);
        day.setOrientation(LinearLayout.HORIZONTAL);
        look.press(day, v -> go(PLAN));
        TextView[][] two = new TextView[2][];
        for (int i = 0; i < 2; i++) {
            LinearLayout c = look.column();
            look.beside(day, c, i * 14);
            look.text(c, i == 0 ? "Now" : "In an hour", 16, Look.BLUE, false);
            two[i] = new TextView[] {look.oneLine(look.text(c, "", 23, Look.INK, true)), look.oneLine(look.text(c, "", 15, Look.SOFT, false))};
        }
        live.add(() -> {
            for (int i = 0; i < 2; i++) {
                String[] s = Today.at(plan, Calendar.getInstance(), i * 60);
                two[i][0].setText(s[0]);
                two[i][1].setText(s[1]);
            }
        });

        LinearLayout r = null;
        String[] names = {WEATHER, PLAN, CALENDAR, LISTS, NOTES, NEWS, MESSAGES, PHOTOS, REMINDER},
            icons = {"weather", "plan", "calendar", "lists", "notes", "news", "messages", "photos", "reminder"};
        for (int i = 0; i < names.length; i++) {
            if (i % 3 == 0) {
                r = look.line();
                page.addView(r, look.room(i == 0 ? 12 : 8));
            }
            String name = names[i];
            TextView below = look.tile(r, icons[i], name, i % 3 != 0, v -> go(name));
            live.add(() -> below.setText(below(name)));
        }

        if (photos.isEmpty()) return;
        LinearLayout last = look.card(page);
        look.press(last, v -> go(PHOTOS));
        LinearLayout top = look.line();
        last.addView(top);
        TextView title = look.text(top, "Latest from the Nokia", 18, Look.INK, true);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).weight = 1;
        look.text(top, "All photos", 16, Look.BLUE, false);
        LinearLayout shots = look.line();
        last.addView(shots, look.room(12));
        for (int i = 0; i < 3; i++) shots.addView(look.thumb(i < photos.size() ? photos.get(i).small : null), look.third(i > 0, 64));
    }

    /** The line under a tile. */
    private String below(String name) {
        int n;
        switch (name) {
            case WEATHER: return weather[0].isEmpty() ? Weather.town(this).isEmpty() ? "Choose a town" : "" : weather[3] + "\u00b0, " + weather[0];
            case PLAN: return "Your week";
            case CALENDAR:
                if (!Agenda.allowed(this)) return "Allow it";
                n = 0;
                for (int i = 3; i + 6 < agenda.length; i += 7) if (agenda[i].equals(agenda[1])) n++;
                return agenda[1].isEmpty() ? "" : n == 0 ? "Free today" : n + " today";
            case LISTS: return many(Pages.all(this, Pages.LISTS).size(), "list");
            case NOTES: return many(Pages.all(this, Pages.NOTES).size(), "note");
            case NEWS:
                n = News.own(this).isEmpty() ? 0 : 1;
                for (int i = 0; i < News.FEEDS.length; i++) if (News.on(this, i)) n++;
                return many(n, "topic");
            case MESSAGES: return many(Setup.count(this), "reply").replace("replys", "replies");
            case PHOTOS: return many(photos.size(), "photo");
            default: return "Add one";
        }
    }

    private static String many(int n, String what) { return (n == 0 ? "No" : "" + n) + " " + what + (n == 1 ? "" : "s"); }

    /** What needs doing before everything works, or null. */
    private String[] firstSays() {
        int left = missing();
        if (left > 0) return new String[] {"Finish setting up", many(left, "step") + " left"};
        if (ready || waiting != null) return new String[] {updateSays, "Version " + Update.version(this) + " is running now"};
        if (NokiaApp.busy) return new String[] {"Replacing the app on the Nokia", "This can take a few minutes"};
        if (oldNokia()) return new String[] {"Update the app on the Nokia", "It has version " + Results.nokiaVersion(this) + ", and "
            + Update.nokiaVersion(this) + " is ready"};
        return null;
    }

    private void firstThing() {
        if (missing() > 0) go(ALLOW);
        else if (ready || waiting != null) checkForUpdate(true);
        else if (oldNokia()) updateNokia();
    }

    private boolean oldNokia() {
        String n = Results.nokiaVersion(this);
        return !n.isEmpty() && !n.equals(Update.nokiaVersion(this));
    }

    private int missing() { return (permissionsMissing().isEmpty() ? 0 : 1) + (chosen() ? 0 : 1) + (listens() ? 0 : 1) + (awake() ? 0 : 1); }

    private boolean chosen() { return !getSystemService(CompanionDeviceManager.class).getAssociations().isEmpty(); }

    private boolean listens() {
        return getSystemService(android.app.NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(this, Calls.class));
    }

    private boolean awake() { return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()); }

    private void settings() {
        look.heading(page, "Nokia app");
        LinearLayout c = look.card(page);
        Look.Row on = row(c, "Update the app on the Nokia", "", this::updateNokia);
        live.add(() -> {
            String n = Results.nokiaVersion(this);
            on.say(on.view.getTag().toString(), NokiaApp.busy ? "Replacing it now. This can take a few minutes" : n.isEmpty() ? "Send it by Bluetooth"
                : oldNokia() ? "It has " + n + ", and " + Update.nokiaVersion(this) + " is ready" : "Version " + n + " is up to date");
        });
        look.heading(page, "This app");
        c = look.card(page);
        if (Update.possible(this)) {
            Look.Row update = row(c, updateSays, "", () -> checkForUpdate(true));
            live.add(() -> update.say(updateSays, "Version " + Update.version(this) + " is running now"));
        }
        Look.Row may = row(c, ALLOW, "", () -> go(ALLOW));
        live.add(() -> may.say(ALLOW, missing() > 0 ? many(missing(), "step") + " left" : "Bluetooth, messages, calendar, camera"));
        Look.Row low = row(c, "Low battery alert", "", () -> {
            Setup.lowAlert(this, !Setup.lowAlert(this));
            refresh();
        });
        live.add(() -> low.say("Low battery alert", Setup.lowAlert(this) ? "On, when the Nokia is at 15%" : "Off"));
        look.heading(page, "Help with problems");
        c = look.card(page);
        row(c, TESTS, "Pretend call, test message", () -> go(TESTS));
        row(c, RESULTS, "Share or clear them", () -> go(RESULTS));
        Look.Row stop = row(c, "Stop the link", "", () -> {
            if (LinkService.live != null) stopService(new Intent(this, LinkService.class));
            else if (granted(Manifest.permission.BLUETOOTH_CONNECT)) startLink();
        });
        live.add(() -> {
            if (LinkService.live != null) stop.say("Stop the link", "Until you open the app again");
            else stop.say("Start the link", "It is stopped");
        });
    }

    private void allow() {
        look.about(page, "The first four make the link work. The rest are for single tools.");
        LinearLayout c = look.card(page);
        step(c, "1. Bluetooth, sound and notifications", () -> permissionsMissing().isEmpty(), this::askPermissions);
        step(c, "2. Choose the Nokia", this::chosen, this::chooseNokia);
        step(c, "3. See messages and calls", this::listens, () -> open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        step(c, "4. Keep the link awake", this::awake, () -> open(new Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        c = look.card(page);
        step(c, "Calendar and reminders", () -> Agenda.allowed(this) && Reminder.allowed(this), this::askCalendar);
        step(c, "Camera, for the Nokia to use", () -> granted(Manifest.permission.CAMERA),
            () -> requestPermissions(new String[] {Manifest.permission.CAMERA}, 4));
        step(c, "Hide the permanent notification", () -> LinkService.noteHidden(this), this::hideNote);
    }

    private void step(LinearLayout card, String title, java.util.function.BooleanSupplier done, Runnable press) {
        Look.Row r = row(card, title, "", press);
        live.add(() -> r.say(title, done.getAsBoolean() ? "\u2713 Done" : "Not done yet"));
    }

    private void askCalendar() { requestPermissions(new String[] {Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, 3); }

    private void tests() {
        look.about(page, "Open the app on the Nokia first.");
        LinearLayout c = look.card(page);
        row(c, "Send a message to the Nokia", "", () -> with(s -> s.message("Test message", "Hello from the A17")));
        row(c, "Pretend someone is calling", "", () -> with(LinkService::pretendCall));
        row(c, "End the pretend call", "", () -> with(LinkService::callEnded));
    }

    private void results() {
        LinearLayout c = look.card(page);
        row(c, "Share the results", "Without your messages", this::share);
        row(c, "Clear the results", "", () -> {
            Results.clear(this);
            refresh();
        });
        TextView log = look.text(look.card(page), "", 14, Look.SOFT, false);
        log.setTextIsSelectable(true);
        live.add(() -> {
            LinkService s = LinkService.live;
            String report = Results.report(this, s == null ? 0 : s.linkedMs());
            if (!report.contentEquals(log.getText()) && !log.hasSelection()) log.setText(report);
        });
    }

    private void weather() {
        LinearLayout c = look.card(page);
        if (weather[0].isEmpty()) {
            look.text(c, Weather.town(this).isEmpty() ? "Choose your town first." : weather[1], 17, Look.INK, false);
        } else {
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(android.view.Gravity.CENTER_VERTICAL);
            c.addView(look.picture("sky" + weather[4], 72, 72));
            LinearLayout side = look.column();
            look.beside(c, side, 16);
            look.text(side, weather[3] + "\u00b0", 36, Look.INK, true);
            look.text(side, weather[5], 17, Look.SOFT, false);
            c = look.card(page);
            for (int i = 6; i + 5 < weather.length; i += 6) {
                LinearLayout day = look.line();
                day.setMinimumHeight(look.dp(48));
                c.addView(day);
                day.addView(look.picture("sky" + weather[i + 2], 32, 32));
                TextView name = look.text(day, i == 6 ? "Today" : weather[i + 1], 17, Look.INK, false);
                LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) name.getLayoutParams();
                p.weight = 1;
                p.leftMargin = look.dp(12);
                if (!weather[i + 5].isEmpty()) look.text(day, "Rain " + weather[i + 5] + "%   ", 15, Look.SOFT, false);
                look.text(day, weather[i + 3] + "\u00b0 / " + weather[i + 4] + "\u00b0", 17, Look.INK, true);
            }
        }
        String place = Weather.town(this);
        row(look.card(page), place.isEmpty() ? "Choose your town" : "Change the town", place, this::askTown);
        TextView credit = look.text(page, Weather.CREDIT, 13, Look.SOFT, false);
        credit.setMinHeight(look.dp(48));
        credit.setGravity(android.view.Gravity.CENTER_VERTICAL);
        credit.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))));
    }

    private void plan() {
        look.about(page, "Your usual week. The Nokia shows it hour by hour, together with your calendar.");
        LinearLayout c = look.card(page);
        for (int i = 1; i <= 7; i++) {
            int day = i;
            Look.Row r = row(c, Plan.DAYS[i - 1], "", () -> editDay(day));
            live.add(() -> {
                StringBuilder s = new StringBuilder();
                for (String[] p : Plan.parts(Plan.day(this, day))) {
                    s.append(s.length() == 0 ? "" : ", ").append(p[0].substring(0, 2)).append(':').append(p[0].substring(2)).append(' ').append(p[2]);
                }
                r.say(Plan.DAYS[day - 1], s.length() == 0 ? "Nothing yet" : s.toString());
            });
        }
    }

    private void calendar() {
        if (!Agenda.allowed(this) || !Reminder.allowed(this)) {
            row(look.card(page), "Allow the calendar", "To show your events on the Nokia, and add reminders", this::askCalendar);
        }
        if (agenda[0].equals("1")) {
            LinearLayout c = look.card(page);
            if (agenda.length < 10) look.text(c, "Nothing in the next two weeks.", 17, Look.INK, false);
            for (int i = 3; i + 6 < agenda.length; i += 7) {
                look.row(c, agenda[i + 3], (agenda[i].equals(agenda[1]) ? "Today" : agenda[i + 1]) + ", " + agenda[i + 2]
                    + (agenda[i + 4].isEmpty() ? "" : ", " + agenda[i + 4]), null);
            }
        }
        LinearLayout c = look.card(page);
        row(c, "Add a reminder", "", () -> go(REMINDER));
        row(c, "Send to the Nokia's own calendar", "Choose the events", this::chooseEvents);
    }

    private void pages(String kind) {
        boolean notes = kind.equals(Pages.NOTES);
        look.about(page, notes ? "They stay on the Nokia, so you can read them there without this phone."
            : "Tick them off on the Nokia, also without this phone.");
        List<String[]> all = Pages.all(this, kind);
        if (!all.isEmpty()) {
            LinearLayout c = look.card(page);
            for (int i = 0; i < all.size(); i++) {
                int at = i;
                String text = all.get(i)[1];
                row(c, all.get(i)[0], notes ? text.replace('\n', ' ') : many(Pages.lines(text).size(), "thing"), () -> editPage(kind, at));
            }
        }
        if (all.size() < Pages.MOST) look.button(page, notes ? "New note" : "New checklist", v -> editPage(kind, -1));
    }

    private void news() {
        look.about(page, "Press the ones you want on the Nokia.");
        LinearLayout c = look.card(page);
        for (int i = 0; i < News.FEEDS.length; i++) {
            int n = i;
            look.toggle(c, News.FEEDS[i][0], News.on(this, i), yes -> {
                News.on(this, n, yes);
                changed();
            });
        }
        String own = News.own(this);
        row(look.card(page), "Another feed", own.isEmpty() ? "Any RSS address" : own, this::ownNews);
    }

    private void messages() {
        LinearLayout c = look.card(page);
        Look.Row r = row(c, "Saved replies", "", this::editReplies);
        live.add(() -> r.say("Saved replies", Setup.replies(this).replace("\n", ", ")));
        look.heading(page, "Apps that reach the Nokia");
        java.util.Map<String, String> apps = Notes.apps(this);
        if (!listens()) {
            row(look.card(page), "Allow it to see messages and calls", "", () -> open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        } else if (apps.isEmpty()) {
            look.about(page, "Apps appear here after their first notification.");
        }
        if (apps.isEmpty()) return;
        c = look.card(page);
        for (java.util.Map.Entry<String, String> a : apps.entrySet()) {
            look.toggle(c, a.getKey(), Notes.on(this, a.getValue()), yes -> Notes.on(this, a.getValue(), yes));
        }
    }

    private void photos() {
        ImageView now = look.wide(page);
        TextView about = look.text(page, "", 15, Look.SOFT, false);
        live.add(() -> {
            boolean on = Photos.watching();
            now.setVisibility(on ? View.VISIBLE : View.GONE);
            about.setVisibility(now.getVisibility());
            if (!on) return;
            now.setImageBitmap(Photos.last);
            about.setText(Photos.about);
        });
        if (photos.isEmpty()) look.text(page, "Press 4 on the Nokia and take a photo. It appears here and in the gallery.", 17, Look.INK, false);
        LinearLayout r = null;
        for (int i = 0; i < photos.size(); i++) {
            if (i % 3 == 0) {
                r = look.line();
                page.addView(r, look.room(8));
            }
            Photos.Kept k = photos.get(i);
            ImageView v = look.thumb(k.small);
            v.setContentDescription(k.name);
            v.setOnClickListener(x -> open(new Intent(Intent.ACTION_VIEW).setDataAndType(k.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
            r.addView(v, look.third(i % 3 != 0, 84));
        }
        // Keeps the last ones as wide as the others.
        for (int i = photos.size(); i % 3 != 0; i++) r.addView(new View(this), look.third(true, 84));
    }

    /** Sets the timer, or shows it while it runs. */
    private void timerCard(boolean home) {
        LinearLayout c = look.card(page);
        TextView title = look.text(c, "", 18, Look.INK, true), below = look.text(c, "", 15, Look.SOFT, false);
        LinearLayout set = look.line();
        c.addView(set, look.room(0));
        int[] minutes = home ? new int[] {5, 10} : new int[] {5, 7, 10};
        for (int i = 0; i < minutes.length; i++) {
            int m = minutes[i];
            LinearLayout one = look.column();
            look.beside(set, one, i == 0 ? 0 : 8);
            look.button(one, m + " min", v -> startTimer(m * 60));
        }
        LinearLayout last = look.column();
        look.beside(set, last, 8);
        look.button(last, home ? "More" : "Other", v -> {
            if (home) go(TIMER);
            else askMinutes();
        });
        LinearLayout more = look.column();
        c.addView(more, look.room(0));
        look.toggle(more, "If I hang up, call again after 5 s", Setup.callsAgain(this), yes -> {
            Setup.callsAgain(this, yes);
            refresh();
        });
        TextView old = look.text(more, "This needs the new app on the Nokia. Press the gear, then Update the app on the Nokia", 15, Look.SOFT, false);
        Button stop = look.button(c, "Cancel the call", v -> {
            LinkService s = LinkService.live;
            if (s != null) s.timer(0);
            refresh();
        });
        live.add(() -> {
            int left = LinkService.timerLeft();
            LinkService s = LinkService.live;
            boolean linked = s != null && s.isLinked(), knows = LinkService.knowsTimer(this);
            title.setText(left < 0 ? "Fake call in" : "Fake call in " + left / 60 + ":" + (left % 60 < 10 ? "0" : "") + left % 60);
            below.setText(left < 0 ? linked ? "" : "Open A17 Link on the Nokia first"
                : knows ? LinkService.timerKept() ? "The Nokia is counting. It rings without this phone too" : linked ? "Telling the Nokia" : "Not on the Nokia yet. Open A17 Link there"
                : linked ? "Keep the two phones near each other" : "Not linked, so it can't ring yet");
            below.setVisibility(below.getText().length() == 0 ? View.GONE : View.VISIBLE);
            set.setVisibility(left < 0 ? View.VISIBLE : View.GONE);
            more.setVisibility(left < 0 ? View.VISIBLE : View.GONE);
            old.setVisibility(Setup.callsAgain(this) && !LinkService.knowsCallAgain(this) ? View.VISIBLE : View.GONE);
            stop.setVisibility(left < 0 ? View.GONE : View.VISIBLE);
        });
    }

    private void startTimer(int seconds) {
        LinkService s = LinkService.live;
        if (s == null) toast("Allow Bluetooth first, under the gear");
        else s.timer(seconds);
        refresh();
    }

    private void askMinutes() {
        LinearLayout f = form();
        EditText e = field(f, "Minutes", "", InputType.TYPE_CLASS_NUMBER);
        new AlertDialog.Builder(this).setTitle("Fake call in").setView(f).setNegativeButton("Cancel", null)
            .setPositiveButton("Start", (d, w) -> {
                int n = Wire.number(e.getText().toString().trim(), 0);
                if (n < 1 || n > 600) toast("Choose from 1 to 600 minutes");
                else startTimer(n * 60);
            }).show();
    }

    private void askCaller() {
        LinearLayout f = form();
        EditText e = field(f, "The name on the Nokia. Leave it empty for an unknown number.", Setup.caller(this),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        dialog("Who is calling", f, () -> Setup.caller(this, e.getText().toString())).show();
    }

    private void timer() {
        timerCard(false);
        look.about(page, "A17 Link has to stay open on the Nokia. If you answer, someone babbles until you hang up.");
        LinearLayout c = look.card(page);
        row(c, "Try it", "Rings in 5 seconds", () -> with(s -> startTimer(5)));
        Look.Row who = row(c, "Who is calling", "", this::askCaller);
        live.add(() -> who.say("Who is calling", Setup.caller(this).isEmpty() ? "Unknown number" : Setup.caller(this)));
        if (!LinkService.knowsTimer(this)) {
            look.about(page, "The app on the Nokia is older, so it only rings. Update it for the call, the babble and the Arabic-style tune.");
            return;
        }
        LinearLayout tones = look.card(page);
        look.toggle(tones, "Simple tones", Setup.simpleTones(this), yes -> Setup.simpleTones(this, yes));
        look.text(tones, "The same kind as the gym timer's beeps. Turn it off to try the full tune, the voice or your own sound", 15, Look.SOFT, false);
        Look.Row own = row(c, "Use your own sound", "", () -> with(s -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 5);
            } catch (android.content.ActivityNotFoundException e) {
                toast("The A17 has no screen for that");
            }
        }));
        live.add(() -> own.say("Use your own sound", LinkService.soundSays.isEmpty() ? "An MP3 from this phone. The Nokia plays its first seconds" : LinkService.soundSays));
        row(c, "Use the Arabic-style tune", "The one in the app", () -> with(s -> {
            Setup.simpleTones(this, false);
            s.sound("", new byte[0]);
            show();
        }));
    }

    @Override protected void onActivityResult(int code, int result, Intent i) {
        super.onActivityResult(code, result, i);
        if (code != 5 || result != RESULT_OK || i == null || i.getData() == null) return;
        Uri file = i.getData();
        new Thread(() -> {
            String trouble = null;
            Sound sound = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(file)) {
                sound = Sound.read(in);
                if (sound == null) trouble = "The Nokia can't play that kind. Choose an MP3";
            } catch (IOException | RuntimeException e) {
                trouble = "Couldn't read that file";
            }
            String t = trouble;
            Sound s = sound;
            runOnUiThread(() -> {
                if (t != null) toast(t);
                else with(l -> {
                    Setup.simpleTones(this, false);
                    l.sound(s.kind, s.file);
                    show();
                });
            });
        }).start();
    }

    private void reminder() {
        if (!Agenda.allowed(this) || !Reminder.allowed(this)) {
            row(look.card(page), "Allow the calendar", "Reminders are kept there", this::askCalendar);
        }
        look.about(page, "What and when. For example: Dentist tomorrow at 3pm");
        EditText e = look.type(page, typed, "What and when");
        TextView means = look.text(look.card(page), "", 18, Look.INK, false);
        Runnable say = () -> {
            typed = e.getText().toString();
            Reminder r = Reminder.read(typed, Calendar.getInstance());
            means.setText(r == null ? "Nothing typed yet" : r.what + "\n" + new java.text.SimpleDateFormat("EEEE d MMMM, HH:mm", java.util.Locale.UK).format(r.start.getTime()));
        };
        live.add(say);
        e.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { say.run(); }
        });
        look.button(page, "Save", v -> {
            Reminder r = Reminder.read(e.getText().toString(), Calendar.getInstance());
            if (r == null) {
                toast("Type what and when first");
                return;
            }
            String how = Reminder.save(this, r.what, r.number());
            toast(how.startsWith("Saved") ? "Saved in your calendar" : how);
            if (!how.startsWith("Saved")) return;
            typed = "";
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(e.getWindowToken(), 0);
            changed();
            back();
        });
    }

    /** Something the Nokia should know about has changed. */
    private void changed() {
        if (LinkService.live != null) LinkService.live.tellNews();
        read();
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
        if (code == 3) changed();
        show();
    }

    /** Only the owner of the phone can switch this off, so this opens the right switch. The link runs on without it. */
    private void hideNote() {
        LinkService.noteChannel(this);
        toast("Turn off the switch at the top. The link keeps working");
        open(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
            .putExtra(Settings.EXTRA_CHANNEL_ID, LinkService.CHANNEL));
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

    /** A Nokia that has the app gets it replaced. Sending it again would leave two copies there. */
    private void updateNokia() {
        if (NokiaApp.busy) return;
        if (Results.nokiaVersion(this).isEmpty() || !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            sendNokiaApp();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Update the Nokia app")
            .setMessage("Close A17 Link on the Nokia with its red key first. Say yes if the Nokia asks to connect.\n\n"
                + "\"Replace it\" puts the new app in place of the old one and deletes any other copies of A17 Link. "
                + "Nothing else on the Nokia is touched, and the old app stays until the new one is safely there.")
            .setPositiveButton("Replace it", (d, w) -> replaceNokiaApp())
            .setNeutralButton("Send a new copy", (d, w) -> sendNokiaApp())
            .setNegativeButton("Cancel", null).show();
    }

    private void replaceNokiaApp() {
        LinkService s = LinkService.live;
        if (s != null && s.isLinked()) {
            toast("A17 Link is still open on the Nokia. Close it with the red key, then try again");
            return;
        }
        NokiaApp.replace(getApplicationContext(), (replaced, said) -> {
            if (isFinishing() || isDestroyed()) return;
            refresh();
            AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(replaced ? "Replaced" : "Not replaced")
                .setMessage(replaced ? "Open A17 Link on the Nokia to use the new version." : said
                    + ".\n\nYou can send a new copy instead, and delete the old one on the Nokia.");
            if (!replaced) b.setNeutralButton("Send a new copy", (d, w) -> sendNokiaApp());
            b.setPositiveButton("OK", null).show();
        });
        refresh();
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

    // ---- Messages, weather and the day plan ----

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
        f.setPadding(look.dp(24), look.dp(12), look.dp(24), 0);
        return f;
    }

    private AlertDialog.Builder dialog(String title, View form, Runnable save) {
        ScrollView s = new ScrollView(this);
        s.addView(form);
        return new AlertDialog.Builder(this).setTitle(title).setView(s).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> {
                save.run();
                if (LinkService.live != null) LinkService.live.tellSetup();
                show();
            });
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
                    weather = new String[] {"", "Fetching the weather"};
                    changed();
                    show();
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
        changed();
        refresh();
    }

    private void ownNews() {
        LinearLayout f = form();
        EditText e = field(f, "The web address of an RSS feed. Leave it empty for none.", News.own(this),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        dialog("Another news feed", f, () -> {
            String s = e.getText().toString().trim();
            if (s.startsWith("http://")) s = "https" + s.substring(4);
            if (!s.isEmpty() && !s.startsWith("https://")) s = "https://" + s;
            News.own(this, s);
            changed();
        }).show();
    }

    private void editPage(String kind, int at) {
        boolean notes = kind.equals(Pages.NOTES);
        String[] now = at < 0 ? new String[] {"", ""} : Pages.all(this, kind).get(at);
        LinearLayout f = form();
        EditText name = field(f, "Name", now[0], InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText text = field(f, notes ? "Note" : "One thing on each line", now[1],
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        text.setMinLines(4);
        ScrollView s = new ScrollView(this);
        s.addView(f);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(notes ? "Note" : "Checklist").setView(s).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> {
                Pages.put(this, kind, at, name.getText().toString(), text.getText().toString());
                pagesChanged(kind);
            });
        if (at >= 0) b.setNeutralButton("Delete", (d, w) -> new AlertDialog.Builder(this).setTitle("Delete " + now[0] + "?")
            .setMessage("It goes from the Nokia too.").setNegativeButton("Keep", null).setPositiveButton("Delete", (x, y) -> {
                Pages.delete(this, kind, at);
                pagesChanged(kind);
            }).show());
        b.show();
    }

    private void pagesChanged(String kind) {
        changed();
        show();
    }

    private void editReplies() {
        LinearLayout f = form();
        EditText e = field(f, "One on each line. The first nine are on keys 1 to 9.", Setup.replies(this),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        dialog("Saved replies", f, () -> Setup.replies(this, e.getText().toString())).show();
    }

    // ---- Updates ----

    private void updateSays(String s) {
        updateSays = s;
        refresh();
    }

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
                    waiting.install(getApplicationContext(), s -> runOnUiThread(() -> updateSays(s)));
                    end[0] = "Finishing the update";
                } else {
                    waiting = Update.check(getApplicationContext());
                    if (waiting != null && waiting.quiet(this)) {
                        runOnUiThread(() -> updateSays("Downloading " + waiting.name));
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
                updateSays(end[0]);
            });
        }).start();
    }

    // ---- Tests ----

    private void with(java.util.function.Consumer<LinkService> what) {
        LinkService s = LinkService.live;
        if (s == null || !s.isLinked()) toast("Open the app on the Nokia first");
        else what.accept(s);
    }

    private void share() {
        LinkService s = LinkService.live;
        open(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, Results.report(this, s == null ? 0 : s.linkedMs())), "Share the results"));
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (android.content.ActivityNotFoundException e) {
            toast("The A17 has no screen for that");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
