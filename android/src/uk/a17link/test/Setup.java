package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import link.Wire;

/** What was set up on the page: the projects on keys 1 to 9, the saved replies and Claude. Kept only on this phone. */
final class Setup {
    /** The pictures in the Nokia app, in the order it has them. */
    static final String[] PICTURES = {"Phone", "Sun", "Robot", "Gear", "House", "Dumbbell", "Food", "Travel", "Money",
        "Games", "Folder", "Camera"};
    static final String[] MODELS = {"claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5"};
    static final String[] MODEL_NAMES = {"Opus 5.6 (best)", "Sonnet 5.6 (about half the price)", "Haiku 5.5 (cheapest)"};
    /** Dollars for a million tokens: read, read again from the cache, written. */
    private static final double[][] PRICES = {{4, 0.20, 20}, {2, 0.10, 10}, {0.10, 0.01, 0.50}};
    static final String REPLIES = "OK\nYes\nNo\nOn my way\nCall you later\nCan't talk now";

    private Setup() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("setup", 0); }

    static String name(Context c, int key) { return prefs(c).getString("name" + key, ""); }

    static int picture(Context c, int key) { return prefs(c).getInt("picture" + key, 10); }

    static String about(Context c, int key) { return prefs(c).getString("about" + key, ""); }

    static void project(Context c, int key, String name, int picture, String about) {
        prefs(c).edit().putString("name" + key, name.trim()).putInt("picture" + key, picture)
            .putString("about" + key, about.trim()).apply();
    }

    static String replies(Context c) { return prefs(c).getString("replies", REPLIES); }

    static void replies(Context c, String all) { prefs(c).edit().putString("replies", all.trim()).apply(); }

    static String claudeKey(Context c) { return prefs(c).getString("claude", ""); }

    static void claudeKey(Context c, String key) { prefs(c).edit().putString("claude", key.trim()).apply(); }

    static int model(Context c) { return prefs(c).getInt("model", 0); }

    static void model(Context c, int n) { prefs(c).edit().putInt("model", n).apply(); }

    static float spent(Context c) { return prefs(c).getFloat("spent", 0); }

    static synchronized void spend(Context c, int model, long read, long cached, long written, long kept) {
        double[] p = PRICES[model];
        // Putting something in the cache costs a quarter more than reading it.
        double dollars = (read * p[0] + kept * p[0] * 1.25 + cached * p[1] + written * p[2]) / 1e6;
        prefs(c).edit().putFloat("spent", spent(c) + (float) dollars).apply();
    }

    /** What the Nokia needs to know. */
    static String forNokia(Context c) {
        String[] replies = replies(c).split("\n");
        String[] all = new String[18 + replies.length];
        for (int i = 0; i < 9; i++) {
            all[i * 2] = plain(name(c, i + 1));
            all[i * 2 + 1] = "" + picture(c, i + 1);
        }
        for (int i = 0; i < replies.length; i++) all[18 + i] = plain(replies[i]);
        return Wire.fields(all);
    }

    /** Leaves out what the Nokia has no letters for, such as emoji. */
    static String plain(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char x = s.charAt(i);
            boolean odd = Character.isSurrogate(x) || x >= 0x200b && x <= 0x200f || x >= 0x202a && x <= 0x202e
                || x >= 0x2060 && x <= 0x206f || x >= 0xfe00 && x <= 0xfe0f || x == 0xfeff;
            if (!odd) out.append(x == 0xa0 || x == 0x202f ? ' ' : x);
        }
        return out.toString().replaceAll("[ \\t]*\n[ \\t]*", "\n").trim();
    }
}
