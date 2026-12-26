package link;

import java.util.*;
import javax.microedition.pim.*;

/** Checks copying into the Nokia's calendar, above all that its owner's own entries are never touched. */
public class DiaryCheck {
    static String memory;
    static int which = -1;
    static String copy(String now, String... events) {
        List<String> f = new ArrayList<>(Arrays.asList("1", now.substring(0, 8), now.substring(8, 10) + ":" + now.substring(10)));
        for (String e : events) {
            String[] p = e.split("\\|");
            f.addAll(Arrays.asList(p[0].substring(0, 8), "", "", p[1], p.length > 2 ? p[2] : "", p[0], p[0].substring(0, 8) + "2359"));
        }
        return Diary.copy(f.toArray(new String[0]), which, new Diary.Memory() {
            public String load() { return memory; }
            public void save(String s) { memory = s; }
        });
    }
    static void is(Object want, Object got) { if (!want.equals(got)) throw new AssertionError("wanted " + want + ", got " + got); }
    static void own(String at, String name) throws Exception {
        PIM.Item i = new PIM.Item();
        i.addString(Event.SUMMARY, 0, name);
        i.addDate(Event.START, 0, new java.text.SimpleDateFormat("yyyyMMddHHmm").parse(at).getTime());
        i.commit();
    }
    static void fresh() { PIM.saved.clear(); PIM.missing.clear(); PIM.reads = 0; PIM.allowed = 999; PIM.shortest = 999; memory = null; }

    public static void main(String[] a) throws Exception {
        String now = "202612261200", dentist = "202612281230|Dentist|High Street", gym = "202612271800|Gym", early = "202612260900|Early";
        for (int round = 0; round < 3; round++) {
            fresh();
            if (round == 1) PIM.missing.add(Event.UID);
            if (round == 2) { PIM.missing.addAll(Arrays.asList(Event.LOCATION, Event.END)); PIM.shortest = 4; }
            boolean cut = round == 2;
            own("202612281230", "Dentist"); // The owner wrote the very same thing.
            own("202612290800", "Mine");
            is("Nokia calendar: 3 added", copy(now, early, gym, dentist, dentist));
            is(5, PIM.saved.size());
            is(0, PIM.reads);
            is("The Nokia's calendar is up to date.", copy(now, early, gym, dentist));
            is("Nokia calendar: 1 added, 1 removed", copy("202612261300", gym, dentist.replace("1230", "1430"))); // Moved; Early is over.
            is("[202612281230 " + (cut ? "Dent" : "Dentist") + ", 202612290800 Mine, 202612260900 " + (cut ? "Earl" : "Early") + ", 202612271800 Gym, 202612281430 "
                + (cut ? "Dent" : "Dentist") + "]", PIM.saved.toString());
            is("Nokia calendar: 0 added, 2 removed", copy("202612261300"));
            is(3, PIM.saved.size());
        }
        fresh(); // No ids and no notes: nothing could be told apart, so nothing goes.
        PIM.missing.addAll(Arrays.asList(Event.UID, Event.NOTE));
        copy(now, gym);
        copy(now);
        is(1, PIM.saved.size());
        fresh(); // Refused half way: what was written is remembered.
        PIM.allowed = 1;
        is("1 added. The Nokia didn't allow it.", copy(now, gym, dentist));
        PIM.allowed = 9;
        is("Nokia calendar: 1 added", copy(now, gym, dentist));
        fresh(); // Only the chosen one.
        which = 1;
        is("Nokia calendar: 1 added", copy(now, gym, dentist));
        is("[202612281230 Dentist]", PIM.saved.toString());
        is("Already in the Nokia's calendar.", copy(now, gym, dentist));
        which = -1;
        fresh(); // A full list says nothing about what comes after it.
        copy(now, "202701051000|Later");
        String[] many = new String[20];
        for (int i = 0; i < 20; i++) many[i] = "20261227" + (10 + i % 10) + (i < 10 ? "00" : "30") + "|E" + i;
        Arrays.sort(many);
        is("Nokia calendar: 20 added", copy(now, many));
        System.out.println("Nokia calendar OK");
    }
}
