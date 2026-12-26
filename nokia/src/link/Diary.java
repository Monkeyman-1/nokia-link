package link;

import java.util.Calendar;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.pim.Event;
import javax.microedition.pim.EventList;
import javax.microedition.pim.PIM;
import javax.microedition.pim.PIMItem;

/**
 * Copies the A17's events into the Nokia's own calendar.
 *
 * It keeps a list of what it wrote. Only something on that list, that still has the same id, name and start,
 * is ever removed. Everything else in the Nokia's calendar belongs to its owner. Nothing is ever changed in place.
 */
final class Diary {
    interface Memory {
        String load();

        void save(String s);
    }

    /** In what Wire.CALENDAR carries: three fields, then this many for each event. */
    static final int FIRST = 3, EACH = 7, MOST = 20;
    private static final String MARK = "From A17 Link";
    // What is remembered about each event it wrote
    private static final int KEY = 0, BEGIN = 1, START = 2, NAME = 3, ID = 4, PARTS = 5;

    private Diary() { }

    /** Writes this event, or all of them for -1, and takes out what was cancelled. Says what happened in a few words. */
    static String copy(String[] c, int which, Memory memory) {
        Vector written = remembered(memory.load()), gone = new Vector(), missing = new Vector();
        int n = (c.length - FIRST) / EACH;
        String now = c[1] + c[2].substring(0, 2) + c[2].substring(3);
        String horizon = n < MOST ? "9" : c[FIRST + (n - 1) * EACH + 5]; // Beyond it, events may just not have been sent.
        for (int i = written.size() - 1; i >= 0; i--) {
            String[] w = (String[]) written.elementAt(i);
            boolean wanted = false;
            for (int j = 0; j < n && !wanted; j++) wanted = key(c, j).equals(w[KEY]);
            if (wanted || w[BEGIN].compareTo(now) > 0 && w[BEGIN].compareTo(horizon) >= 0) continue;
            if (w[BEGIN].compareTo(now) > 0) gone.addElement(w);
            else written.removeElementAt(i); // It has been and gone, so it stays in the Nokia's calendar as history.
        }
        for (int j = 0; j < n; j++) {
            boolean there = which >= 0 && j != which;
            for (int i = 0; i < written.size() && !there; i++) there = ((String[]) written.elementAt(i))[KEY].equals(key(c, j));
            for (int i = 0; i < j && !there; i++) there = key(c, i).equals(key(c, j)); // The same event in two calendars
            if (!there) missing.addElement(new Integer(j));
        }
        if (gone.size() == 0 && missing.size() == 0) return which < 0 ? "The Nokia's calendar is up to date." : "Already in the Nokia's calendar.";
        int added = 0, removed = 0;
        EventList list = null;
        try {
            // Reading asks for permission again, so only read when there is something to take out.
            list = (EventList) PIM.getInstance().openPIMList(PIM.EVENT_LIST, gone.size() > 0 ? PIM.READ_WRITE : PIM.WRITE_ONLY);
            if (gone.size() > 0) {
                Vector old = new Vector();
                for (Enumeration e = list.items(); e.hasMoreElements(); ) {
                    Event event = (Event) e.nextElement();
                    if (ours(list, event, gone)) old.addElement(event);
                }
                for (int i = 0; i < old.size(); i++, removed++) list.removeEvent((Event) old.elementAt(i));
                for (int i = 0; i < gone.size(); i++) written.removeElement(gone.elementAt(i));
                memory.save(all(written));
            }
            for (int i = 0; i < missing.size(); i++, added++) {
                written.addElement(write(list, c, ((Integer) missing.elementAt(i)).intValue()));
                memory.save(all(written)); // Each time, because the app can be closed half way.
            }
        } catch (SecurityException e) {
            return done(added, removed, "The Nokia didn't allow it.");
        } catch (Throwable e) {
            String s = e.toString();
            return done(added, removed, "Failed: " + s.substring(s.lastIndexOf('.') + 1));
        } finally {
            try {
                if (list != null) list.close();
            } catch (Throwable e) {
                // Every event was already saved by itself.
            }
        }
        return done(added, removed, "");
    }

    private static String done(int added, int removed, String trouble) {
        String s = added + " added" + (removed == 0 ? "" : ", " + removed + " removed");
        return trouble.length() == 0 ? "Nokia calendar: " + s : added + removed == 0 ? trouble : s + ". " + trouble;
    }

    private static String[] write(EventList list, String[] c, int j) throws Exception {
        int at = FIRST + j * EACH;
        String name = c[at + 3], where = c[at + 4], note = MARK;
        if (name.length() > 100) name = name.substring(0, 100);
        Event e = list.createEvent();
        long start = time(c[at + 5]), end = time(c[at + 6]);
        e.addString(Event.SUMMARY, PIMItem.ATTR_NONE, name);
        e.addDate(Event.START, PIMItem.ATTR_NONE, start);
        if (end > start && list.isSupportedField(Event.END)) e.addDate(Event.END, PIMItem.ATTR_NONE, end);
        if (where.length() > 0) {
            if (list.isSupportedField(Event.LOCATION)) e.addString(Event.LOCATION, PIMItem.ATTR_NONE, where);
            else note = where + "\n" + MARK;
        }
        if (list.isSupportedField(Event.NOTE)) e.addString(Event.NOTE, PIMItem.ATTR_NONE, note);
        e.commit();
        // Remember it as the Nokia kept it, which can be shorter.
        String id = "";
        try {
            if (list.isSupportedField(Event.UID) && e.countValues(Event.UID) > 0) id = e.getString(Event.UID, 0);
            name = e.getString(Event.SUMMARY, 0);
            start = e.getDate(Event.START, 0);
        } catch (RuntimeException x) {
            // Then it may not be found again, and stays.
        }
        return new String[] {key(c, j), c[at + 5], "" + start, name, id == null ? "" : id};
    }

    /** Whether this is one we wrote and no longer want. In any doubt it isn't. */
    private static boolean ours(EventList list, Event e, Vector gone) {
        try {
            if (e.countValues(Event.SUMMARY) == 0 || e.countValues(Event.START) == 0) return false;
            String name = e.getString(Event.SUMMARY, 0), start = "" + e.getDate(Event.START, 0);
            String id = list.isSupportedField(Event.UID) && e.countValues(Event.UID) > 0 ? e.getString(Event.UID, 0) : "";
            boolean marked = list.isSupportedField(Event.NOTE) && e.countValues(Event.NOTE) > 0 && e.getString(Event.NOTE, 0).endsWith(MARK);
            for (int i = 0; i < gone.size(); i++) {
                String[] w = (String[]) gone.elementAt(i);
                if (w[NAME].equals(name) && w[START].equals(start) && (w[ID].length() > 0 ? w[ID].equals(id) : marked)) return true;
            }
        } catch (RuntimeException x) {
            // One it can't read is not ours to remove.
        }
        return false;
    }

    private static String key(String[] c, int j) {
        int at = FIRST + j * EACH;
        return c[at + 5] + c[at + 6] + c[at + 3] + "\n" + c[at + 4];
    }

    /** From a time like 202612261830, on the Nokia's own clock. */
    private static long time(String s) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1); // Or the 31st could push a shorter month on.
        c.set(Calendar.YEAR, Integer.parseInt(s.substring(0, 4)));
        c.set(Calendar.MONTH, Integer.parseInt(s.substring(4, 6)) - 1);
        c.set(Calendar.DAY_OF_MONTH, Integer.parseInt(s.substring(6, 8)));
        c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(s.substring(8, 10)));
        c.set(Calendar.MINUTE, Integer.parseInt(s.substring(10, 12)));
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTime().getTime();
    }

    private static Vector remembered(String s) {
        Vector v = new Vector();
        if (s == null || s.length() == 0) return v;
        String[] f = Wire.split(s, 0);
        for (int i = 0; i + PARTS <= f.length; i += PARTS) {
            String[] w = new String[PARTS];
            System.arraycopy(f, i, w, 0, PARTS);
            v.addElement(w);
        }
        return v;
    }

    private static String all(Vector v) {
        String[] f = new String[v.size() * PARTS];
        for (int i = 0; i < v.size(); i++) System.arraycopy(v.elementAt(i), 0, f, i * PARTS, PARTS);
        return Wire.fields(f);
    }
}
