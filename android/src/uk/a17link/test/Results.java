package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** What the test has measured so far. Kept on the phone until "Start again" is pressed. */
final class Results {
    private static final int KEEP = 6000;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("results", 0); }

    static synchronized void log(Context c, String line) {
        SharedPreferences p = prefs(c);
        String all = p.getString("log", "")
            + new SimpleDateFormat("HH:mm:ss", Locale.UK).format(new Date()) + "  " + line + "\n";
        if (all.length() > KEEP) all = all.substring(all.indexOf('\n', all.length() - KEEP) + 1);
        p.edit().putString("log", all).apply();
    }

    static synchronized void linkLasted(Context c, long ms) {
        SharedPreferences p = prefs(c);
        p.edit().putInt("links", p.getInt("links", 0) + 1)
            .putLong("longest", Math.max(ms, p.getLong("longest", 0))).apply();
        log(c, "Link ended after " + time(ms));
    }

    static void clear(Context c) { prefs(c).edit().clear().apply(); }

    static long longest(Context c) { return prefs(c).getLong("longest", 0); }

    static int ended(Context c) { return prefs(c).getInt("links", 0); }

    /** Kept apart from the results, so that clearing them doesn't forget it. */
    static void nokiaVersion(Context c, String v) {
        c.getSharedPreferences("nokia", 0).edit().putString("version", v).apply();
    }

    static String nokiaVersion(Context c) { return c.getSharedPreferences("nokia", 0).getString("version", ""); }

    static String report(Context c, long current) {
        return "A17 Link test " + Update.version(c) + " on " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n"
            + "Longest link: " + time(Math.max(current, longest(c)))
            + ". Times it ended: " + ended(c) + "\n\n" + prefs(c).getString("log", "");
    }

    static String time(long ms) {
        long s = ms / 1000;
        return s < 60 ? s + " s" : s / 60 + " min " + s % 60 + " s";
    }
}
