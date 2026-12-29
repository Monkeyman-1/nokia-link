package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import link.Wire;

/** The saved replies, set up on the page and kept only on this phone. */
final class Setup {
    static final String REPLIES = "OK\nYes\nNo\nOn my way\nCall you later\nCan't talk now";

    private Setup() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("setup", 0); }

    static String replies(Context c) { return prefs(c).getString("replies", REPLIES); }

    static void replies(Context c, String all) { prefs(c).edit().putString("replies", all.trim()).apply(); }

    /** How many of them the Nokia has a key for. */
    static int count(Context c) {
        int n = 0;
        for (String r : replies(c).split("\n")) if (!r.trim().isEmpty()) n++;
        return Math.min(9, n);
    }

    /** Who the pretend call is from. */
    static String caller(Context c) { return c.getSharedPreferences("nokia", 0).getString("caller", "Mum"); }

    /** Whether the pretend call comes once more after it is hung up. */
    static boolean callsAgain(Context c) { return c.getSharedPreferences("nokia", 0).getBoolean("again", false); }

    static void callsAgain(Context c, boolean yes) { c.getSharedPreferences("nokia", 0).edit().putBoolean("again", yes).apply(); }

    /** Single tones for the pretend call. On at first, because the sound files were silent on the real Nokia. */
    static boolean simpleTones(Context c) { return c.getSharedPreferences("nokia", 0).getBoolean("simple", true); }

    static void simpleTones(Context c, boolean yes) { c.getSharedPreferences("nokia", 0).edit().putBoolean("simple", yes).apply(); }

    static void caller(Context c, String who) { c.getSharedPreferences("nokia", 0).edit().putString("caller", who.trim()).apply(); }

    static boolean lowAlert(Context c) { return c.getSharedPreferences("nokia", 0).getBoolean("low", true); }

    static void lowAlert(Context c, boolean on) { c.getSharedPreferences("nokia", 0).edit().putBoolean("low", on).apply(); }

    /** Removes what versions before 1.3 kept for talking to Claude: its key, the projects and the conversations. */
    static void forgetClaude(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String k : prefs(c).getAll().keySet()) if (!k.equals("replies")) e.remove(k);
        e.apply();
        java.io.File[] all = c.getFilesDir().listFiles((folder, name) -> name.startsWith("talk-"));
        if (all != null) for (java.io.File f : all) f.delete();
    }

    /** What the Nokia needs to know. */
    static String forNokia(Context c) {
        String[] replies = replies(c).split("\n");
        String[] all = new String[18 + replies.length];
        java.util.Arrays.fill(all, 0, 18, "");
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
