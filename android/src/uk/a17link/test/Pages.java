package uk.a17link.test;

import android.content.Context;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import link.Wire;

/** Notes and checklists for the Nokia. Each has a name and a text, and a checklist has one thing on each line. */
final class Pages {
    static final String NOTES = "notes", LISTS = "lists";
    static final int MOST = 40, LONGEST = 4000;
    private static final int LINES = 100;

    private Pages() { }

    static List<String[]> all(Context c, String kind) {
        List<String[]> all = new ArrayList<>();
        String s = c.getSharedPreferences("pages", 0).getString(kind, "");
        if (s.isEmpty()) return all;
        String[] f = Wire.split(s, 2);
        for (int i = 0; i + 1 < f.length; i += 2) all.add(new String[] {f[i], f[i + 1]});
        return all;
    }

    /** Changes one, or adds it if "at" is -1. One without a name is called after its first line. */
    static void put(Context c, String kind, int at, String name, String text) {
        List<String[]> all = all(c, kind);
        name = Setup.plain(name).replace('\n', ' ').trim();
        text = Setup.plain(text).trim();
        if (text.length() > LONGEST) text = text.substring(0, LONGEST);
        if (name.isEmpty()) name = text.split("\n", 2)[0];
        if (name.length() > 40) name = name.substring(0, 40).trim();
        if (name.isEmpty()) return;
        String[] page = {name, text};
        // The Nokia remembers ticks by name.
        for (int n = 2; taken(all, at, page[0]); n++) page[0] = name + " " + n;
        if (at < 0) all.add(page);
        else all.set(at, page);
        save(c, kind, all);
    }

    private static boolean taken(List<String[]> all, int not, String name) {
        for (int i = 0; i < all.size(); i++) if (i != not && all.get(i)[0].equals(name)) return true;
        return false;
    }

    static void delete(Context c, String kind, int at) {
        List<String[]> all = all(c, kind);
        all.remove(at);
        save(c, kind, all);
    }

    private static void save(Context c, String kind, List<String[]> all) {
        List<String> f = new ArrayList<>();
        for (String[] p : all) f.addAll(java.util.Arrays.asList(p));
        c.getSharedPreferences("pages", 0).edit().putString(kind, Wire.fields(f.toArray(new String[0]))).apply();
    }

    /** The fields of Wire.NOTES or Wire.LISTS. */
    static String forNokia(Context c, String kind) {
        boolean notes = kind.equals(NOTES);
        List<String> f = new ArrayList<>();
        f.add("1");
        for (String[] p : all(c, kind)) {
            f.add(p[0]);
            if (notes) {
                f.add(p[1]);
                continue;
            }
            Set<String> lines = lines(p[1]);
            f.add("" + lines.size());
            f.addAll(lines);
        }
        if (f.size() == 1) return Wire.fields(new String[] {"0", notes ? "Write your notes in the A17 app. They stay here when the A17 is away."
            : "Write your checklists in the A17 app. You tick them off here."});
        return Wire.fields(f.toArray(new String[0]));
    }

    /** The same line twice would be ticked together, so it is sent once. */
    static Set<String> lines(String text) {
        Set<String> lines = new LinkedHashSet<>();
        for (String l : text.split("\n")) if (!l.trim().isEmpty() && lines.size() < LINES) lines.add(l.trim());
        return lines;
    }
}
