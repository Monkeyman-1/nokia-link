package link;

import java.util.Vector;

/** Which lines of the checklists are ticked. Has no screen in it, so it can be tested. */
final class Ticks {
    private final Vector done = new Vector(); // each is the list's name, a line break and the line

    private static String key(String list, String line) { return list + "\n" + line; }

    synchronized boolean on(String list, String line) { return done.contains(key(list, line)); }

    synchronized void flip(String list, String line) {
        String k = key(list, line);
        if (!done.removeElement(k)) done.addElement(k);
    }

    synchronized int count(String list, String[] lines) {
        int n = 0;
        for (int i = 0; i < lines.length; i++) if (done.contains(key(list, lines[i]))) n++;
        return n;
    }

    synchronized void clear(String list) {
        for (int i = done.size() - 1; i >= 0; i--) {
            if (((String) done.elementAt(i)).startsWith(list + "\n")) done.removeElementAt(i);
        }
    }

    /** Forgets ticks on lines that are gone from the lists. */
    synchronized void keep(String[][] lists) {
        for (int i = done.size() - 1; i >= 0; i--) {
            boolean there = false;
            for (int l = 0; l < lists.length && !there; l++) {
                for (int n = 1; n < lists[l].length && !there; n++) there = done.elementAt(i).equals(key(lists[l][0], lists[l][n]));
            }
            if (!there) done.removeElementAt(i);
        }
    }

    synchronized String save() {
        String[] all = new String[done.size()];
        done.copyInto(all);
        return Wire.fields(all);
    }

    synchronized void load(String s) {
        done.removeAllElements();
        String[] all = Wire.split(s, 1);
        for (int i = 0; i < all.length; i++) if (all[i].length() > 0) done.addElement(all[i]);
    }

    /** The lists in a Wire.LISTS message, each as its name and then its lines. */
    static String[][] lists(String[] f) {
        Vector all = new Vector();
        for (int i = 1; i + 1 < f.length; ) {
            int n = Math.max(0, Math.min(Wire.number(f[i + 1], 0), f.length - i - 2));
            String[] one = new String[n + 1];
            one[0] = f[i];
            System.arraycopy(f, i + 2, one, 1, n);
            all.addElement(one);
            i += 2 + n;
        }
        String[][] lists = new String[all.size()][];
        all.copyInto(lists);
        return lists;
    }
}
