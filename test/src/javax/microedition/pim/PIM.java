package javax.microedition.pim;

import java.util.*;

/** A pretend Nokia calendar that behaves by the documentation: items() needs reading, and ids come with the first commit. */
public class PIM {
    public static final int EVENT_LIST = 2, WRITE_ONLY = 2, READ_WRITE = 3;
    public static final List<Item> saved = new ArrayList<>();
    public static final Set<Integer> missing = new HashSet<>();
    public static int reads, allowed = 999, shortest = 999;
    private static int ids;

    public static PIM getInstance() { return new PIM(); }

    public PIMList openPIMList(int type, int mode) { return new Book(mode); }

    public static class Item implements Event {
        final Map<Integer, Object> v = new HashMap<>();
        public int countValues(int f) { return v.containsKey(f) ? 1 : 0; }
        public void addString(int f, int a, String s) { put(f, s.length() > shortest ? s.substring(0, shortest) : s); }
        public void addDate(int f, int a, long d) { put(f, d); }
        private void put(int f, Object o) {
            if (missing.contains(f)) throw new IllegalArgumentException("field " + f);
            v.put(f, o);
        }
        public String getString(int f, int i) { return (String) v.get(f); }
        public long getDate(int f, int i) { return (Long) v.get(f); }
        public void commit() {
            if (allowed-- <= 0) throw new SecurityException();
            if (!missing.contains(UID)) v.put(UID, "id" + ++ids);
            saved.add(this);
        }
        public String toString() { return new java.text.SimpleDateFormat("yyyyMMddHHmm").format(new Date(getDate(START, 0))) + " " + getString(SUMMARY, 0); }
    }

    static class Book implements EventList {
        final int mode;
        Book(int mode) { this.mode = mode; }
        public Enumeration items() {
            if (mode == WRITE_ONLY) throw new SecurityException("not open for reading");
            reads++;
            return Collections.enumeration(new ArrayList<>(saved));
        }
        public boolean isSupportedField(int f) { return !missing.contains(f); }
        public void close() { }
        public Event createEvent() { return new Item(); }
        public void removeEvent(Event e) { saved.remove(e); }
    }
}
