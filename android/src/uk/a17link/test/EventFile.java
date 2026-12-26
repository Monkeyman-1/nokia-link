package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import link.Wire;

/** Calendar events as a file in the old vCalendar 1.0 form, which Nokias of this age save into their calendar. */
final class EventFile {
    private static final int MOST = 50;

    private EventFile() { }

    /** The next two weeks: day, its name, time, what, where, start and end for each event. */
    static List<String[]> next(Context c) {
        String[] f = Wire.split(Agenda.read(c, MOST, false), 3);
        List<String[]> all = new ArrayList<>();
        for (int i = 3; f[0].equals("1") && i + 7 <= f.length; i += 7) all.add(java.util.Arrays.copyOfRange(f, i, i + 7));
        return all;
    }

    private static String key(String[] e) { return e[5] + e[6] + e[3] + "|" + e[4]; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("events", 0); }

    static boolean sent(Context c, String[] e) { return prefs(c).getStringSet("sent", new HashSet<>()).contains(key(e)); }

    /** Remembers these, so they aren't offered twice. Forgets the ones that are over. */
    static void sent(Context c, List<String[]> now, List<String[]> all) {
        Set<String> keep = new HashSet<>();
        for (String[] e : all) if (sent(c, e)) keep.add(key(e));
        for (String[] e : now) keep.add(key(e));
        prefs(c).edit().putStringSet("sent", keep).apply();
    }

    static void write(Context c, List<String[]> events) throws IOException {
        java.nio.file.Files.write(NokiaFile.events(c).toPath(), text(events).getBytes(StandardCharsets.US_ASCII));
    }

    static String text(List<String[]> events) {
        StringBuilder b = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:1.0\r\n");
        for (String[] e : events) {
            b.append("BEGIN:VEVENT\r\nCATEGORIES:").append(e[2].equals("All day") ? "MISCELLANEOUS" : "MEETING").append("\r\n");
            line(b, "SUMMARY", e[3]);
            if (!e[4].isEmpty()) line(b, "LOCATION", e[4]);
            // No zone, so they are times on the Nokia's own clock.
            b.append("DTSTART:").append(time(e[5])).append("\r\nDTEND:").append(time(e[6])).append("\r\nEND:VEVENT\r\n");
        }
        return b.append("END:VCALENDAR\r\n").toString();
    }

    private static String time(String s) { return s.substring(0, 8) + "T" + s.substring(8) + "00"; }

    private static void line(StringBuilder b, String name, String value) {
        b.append(name).append(";ENCODING=QUOTED-PRINTABLE;CHARSET=UTF-8:");
        int width = 60;
        for (byte x : value.getBytes(StandardCharsets.UTF_8)) {
            int n = x & 255;
            String s = n >= 32 && n < 127 && n != '=' && n != ';' ? "" + (char) n : String.format("=%02X", n);
            if (width + s.length() > 74) {
                b.append("=\r\n");
                width = 0;
            }
            b.append(s);
            width += s.length();
        }
        b.append("\r\n");
    }
}
