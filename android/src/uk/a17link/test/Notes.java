package uk.a17link.test;

import android.app.Notification;
import android.app.Person;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcelable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import link.Wire;

/** The A17's notifications, as the Nokia shows them. Everything here is only touched on the main thread. */
final class Notes {
    private static final int MOST = 20, LONGEST = 1500;

    private static final class Note {
        int number;
        String who, app, time, text;
        Notification.Action reply;
        boolean cleared; // on the Nokia

        String fields(boolean fresh) {
            return Wire.fields(new String[] {"" + number, who, app, time, text, reply == null ? "0" : "1", fresh ? "1" : "0"});
        }
    }

    private static final Map<String, Note> all = new LinkedHashMap<>(); // oldest first
    private static int count;

    private Notes() { }

    /** "live" is false for notifications that were already there when this app started. */
    static void posted(Context c, String key, String app, long when, Notification n, boolean live) {
        if (!wanted(c, app, n)) return;
        Note old = all.get(key);
        Note now = new Note();
        now.who = Setup.plain(string(n.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE),
            string(n.extras.getCharSequence(Notification.EXTRA_TITLE), label(c, app, n))));
        now.text = Setup.plain(words(n));
        if (now.text.length() > LONGEST) now.text = now.text.substring(0, LONGEST) + "...";
        now.app = label(c, app, n);
        now.time = new SimpleDateFormat("HH:mm", Locale.UK).format(new Date(when));
        now.reply = reply(n);
        if (now.text.isEmpty()) return;
        // Apps often post the same thing again, for instance after an answer.
        boolean same = old != null && old.text.equals(now.text) && old.who.equals(now.who);
        now.number = old == null ? ++count : old.number;
        now.cleared = same && old.cleared;
        if (same) {
            all.put(key, now); // The new answer button is the one that works.
            return;
        }
        all.remove(key);
        all.put(key, now);
        while (all.size() > MOST) all.remove(all.keySet().iterator().next());
        LinkService link = LinkService.live;
        if (link != null) link.quietly(Wire.NOTE, now.fields(live));
    }

    static void removed(String key) {
        Note n = all.remove(key);
        LinkService link = LinkService.live;
        if (n != null && !n.cleared && link != null) link.quietly(Wire.NOTE_GONE, "" + n.number);
    }

    /** Everything again, for a Nokia that has just linked. */
    static void again() {
        LinkService link = LinkService.live;
        if (link == null) return;
        for (Note n : all.values()) if (!n.cleared) link.quietly(Wire.NOTE, n.fields(false));
    }

    static void cleared() {
        for (Note n : all.values()) n.cleared = true;
    }

    /** Presses the notification's own answer button. Says how it went. */
    static String answer(Context c, int number, String text) {
        for (Note n : all.values()) {
            if (n.number != number) continue;
            if (n.reply == null) return n.app + " doesn't take answers from here";
            Bundle words = new Bundle();
            for (RemoteInput r : n.reply.getRemoteInputs()) words.putCharSequence(r.getResultKey(), text);
            Intent i = new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            RemoteInput.addResultsToIntent(n.reply.getRemoteInputs(), i, words);
            try {
                n.reply.actionIntent.send(c, 0, i);
                return "Sent to " + n.who;
            } catch (PendingIntent.CanceledException e) {
                return "Not sent. " + n.app + " has closed that message";
            }
        }
        return "Not sent. That message is no longer on the A17";
    }

    private static Notification.Action reply(Notification n) {
        if (n.actions != null) for (Notification.Action a : n.actions) {
            if (a.getRemoteInputs() == null || a.actionIntent == null) continue;
            for (RemoteInput r : a.getRemoteInputs()) if (r.getAllowFreeFormInput()) return a;
        }
        return null;
    }

    // ---- Which ones ----

    private static boolean wanted(Context c, String app, Notification n) {
        int hidden = Notification.FLAG_ONGOING_EVENT | Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_FOREGROUND_SERVICE;
        if (app.equals(c.getPackageName()) || (n.flags & hidden) != 0) return false;
        for (String s : new String[] {Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM}) if (s.equals(n.category)) return false;
        boolean message = Notification.CATEGORY_MESSAGE.equals(n.category) || reply(n) != null
            || n.extras.getParcelableArray(Notification.EXTRA_MESSAGES) != null;
        SharedPreferences p = prefs(c);
        if (!p.contains(app)) p.edit().putBoolean(app, message).putString("label " + app, label(c, app, n)).apply();
        return p.getBoolean(app, message);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("apps", 0); }

    /** Every app that has shown a notification so far, by name. */
    static Map<String, String> apps(Context c) {
        Map<String, String> found = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (!(e.getValue() instanceof Boolean)) continue;
            String name = prefs(c).getString("label " + e.getKey(), e.getKey());
            found.put(found.containsKey(name) ? name + " (" + e.getKey() + ")" : name, e.getKey());
        }
        return found;
    }

    static boolean on(Context c, String app) { return prefs(c).getBoolean(app, false); }

    static void on(Context c, String app, boolean on) { prefs(c).edit().putBoolean(app, on).apply(); }

    // ---- What they say ----

    private static String words(Notification n) {
        Parcelable[] messages = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages != null) {
            boolean group = n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION);
            List<String> lines = new ArrayList<>();
            for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(messages)) {
                Person from = m.getSenderPerson();
                if (from == null || m.getText() == null) continue; // written on the A17 itself
                lines.add(group && from.getName() != null ? from.getName() + ": " + m.getText() : m.getText().toString());
            }
            int first = Math.max(0, lines.size() - 5);
            if (!lines.isEmpty()) return String.join("\n", lines.subList(first, lines.size()));
        }
        return string(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            string(n.extras.getCharSequence(Notification.EXTRA_TEXT), ""));
    }

    private static String string(CharSequence s, String other) { return s == null || s.length() == 0 ? other : s.toString(); }

    private static final Map<String, String> KNOWN = new HashMap<>();
    static {
        String[] k = {"com.whatsapp", "WhatsApp", "com.whatsapp.w4b", "WhatsApp Business", "com.google.android.apps.messaging", "Messages",
            "com.samsung.android.messaging", "Messages", "com.google.android.gm", "Gmail", "org.telegram.messenger", "Telegram",
            "com.instagram.android", "Instagram", "com.facebook.orca", "Messenger", "org.thoughtcrime.securesms", "Signal",
            "com.discord", "Discord", "com.microsoft.office.outlook", "Outlook", "com.snapchat.android", "Snapchat",
            "com.google.android.calendar", "Calendar", "com.samsung.android.calendar", "Calendar"};
        for (int i = 0; i < k.length; i += 2) KNOWN.put(k[i], k[i + 1]);
    }

    /** Android doesn't let every app look up the names of others, so there are a few ways. */
    private static String label(Context c, String app, Notification n) {
        String known = KNOWN.get(app);
        if (known != null) return known;
        PackageManager pm = c.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            ApplicationInfo i = n.extras.getParcelable("android.appInfo");
            if (i != null && i.nonLocalizedLabel != null) return i.nonLocalizedLabel.toString();
            String s = app.substring(app.lastIndexOf('.') + 1);
            if (s.equals("android") && app.length() > 8) s = app.split("\\.")[app.split("\\.").length - 2];
            return s.isEmpty() ? app : Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }
}
