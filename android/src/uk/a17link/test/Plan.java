package uk.a17link.test;

import android.content.Context;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import link.Wire;

/** The day plan: a usual week typed in on the page, joined with the A17's calendar. */
final class Plan {
    static final String[] DAYS = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
    /** So the Nokia still has a plan when it hasn't met the A17 for a while. */
    private static final int AHEAD = 14, MOST_EVENTS = 100;
    private static final String TIME = "(\\d{1,2})(?:[:.](\\d{2}))?\\s*([ap]m)?";
    private static final Pattern LINE = Pattern.compile("\\s*" + TIME + "(?:\\s*(?:-|\u2013|to)\\s*" + TIME + ")?\\s+(\\S.*)", Pattern.CASE_INSENSITIVE);

    private Plan() { }

    /** What was typed for a day, with Monday as 1. */
    static String day(Context c, int day) { return c.getSharedPreferences("plan", 0).getString("day" + day, ""); }

    static void day(Context c, int day, String all) { c.getSharedPreferences("plan", 0).edit().putString("day" + day, all.trim()).apply(); }

    static int lines(String all) {
        int n = 0;
        for (String l : all.split("\n")) if (!l.trim().isEmpty()) n++;
        return n;
    }

    /** Start, end and what for each line that begins with a time, in order. One without an end lasts until the next. */
    static List<String[]> parts(String all) {
        List<String[]> parts = new ArrayList<>();
        for (String l : all.split("\n")) {
            Matcher m = LINE.matcher(l);
            if (!m.matches()) continue;
            String from = time(m.group(1), m.group(2), m.group(3)), to = m.group(4) == null ? "" : time(m.group(4), m.group(5), m.group(6));
            String what = Setup.plain(m.group(7)).trim();
            if (from != null && to != null && !what.isEmpty() && !from.equals("2400")) parts.add(new String[] {from, to, what});
        }
        parts.sort((a, b) -> a[0].compareTo(b[0]));
        for (int i = 0; i + 1 < parts.size(); i++) if (parts.get(i)[1].isEmpty()) parts.get(i)[1] = parts.get(i + 1)[0];
        return parts;
    }

    /** Such as 0930, or null if there is no such time. */
    private static String time(String hour, String minute, String half) {
        int h = Integer.parseInt(hour), m = minute == null ? 0 : Integer.parseInt(minute);
        if (half != null) {
            if (h < 1 || h > 12) return null;
            h = h % 12 + (half.equalsIgnoreCase("pm") ? 12 : 0);
        }
        return h > 24 || m > 59 || h == 24 && m > 0 ? null : String.format(Locale.UK, "%02d%02d", h, m);
    }

    static String forNokia(Context c) {
        SimpleDateFormat number = new SimpleDateFormat("yyyyMMdd", Locale.UK);
        String[] events = Wire.split(Agenda.read(c, MOST_EVENTS, true), 3);
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 12); // Noon exists on every day, also when the clocks change.
        day.add(Calendar.DATE, -1);
        List<String[]> late = night(parts(day(c, weekday(day)))), all = new ArrayList<>();
        for (int i = 0; i < AHEAD; i++) {
            day.add(Calendar.DATE, 1);
            String today = number.format(day.getTime());
            List<String[]> rows = new ArrayList<>();
            for (String[] p : late) rows.add(new String[] {today, p[0], p[1], p[2], "", ""});
            List<String[]> usual = parts(day(c, weekday(day)));
            for (String[] p : usual) rows.add(new String[] {today, p[0], past(p) ? "2400" : p[1], p[2], "", ""});
            late = night(usual);
            for (int e = 3; events[0].equals("1") && e + 7 <= events.length; e += 7) {
                String from = events[e + 5], to = events[e + 6];
                if (from.substring(0, 8).compareTo(today) > 0 || to.compareTo(today + "0000") < 0) continue;
                boolean before = from.compareTo(today + "0000") < 0, after = to.compareTo(today + "2359") > 0;
                if (before && to.equals(today + "0000")) continue; // It ended at midnight.
                boolean whole = events[e + 2].equals("All day") || before && after;
                rows.add(new String[] {today, whole ? "" : before ? "0000" : from.substring(8), whole ? "" : after ? "2400"
                    : from.equals(to) ? "" : to.substring(8), events[e + 3], events[e + 4], "1"});
            }
            rows.sort((a, b) -> a[1].compareTo(b[1]));
            all.addAll(rows);
        }
        if (all.isEmpty()) return Wire.fields(new String[] {"0", "Type your timetable in the A17 app, under Day plan."});
        List<String> f = new ArrayList<>();
        f.add("1");
        for (String[] r : all) f.addAll(java.util.Arrays.asList(r));
        return Wire.fields(f.toArray(new String[0]));
    }

    private static int weekday(Calendar c) { return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1; }

    /** Whether it goes on past midnight, such as 22:00 to 06:00. */
    private static boolean past(String[] p) { return !p[1].isEmpty() && p[1].compareTo(p[0]) <= 0; }

    /** What is left of a day's parts after midnight. */
    private static List<String[]> night(List<String[]> parts) {
        List<String[]> n = new ArrayList<>();
        for (String[] p : parts) if (past(p) && !p[1].equals("0000")) n.add(new String[] {"0000", p[1], p[2]});
        return n;
    }
}
