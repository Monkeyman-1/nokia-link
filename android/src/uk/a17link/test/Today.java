package uk.a17link.test;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** What the day plan has for a moment. Works on the fields of Wire.PLAN. */
final class Today {
    private Today() { }

    /** What it is, and the line below it. */
    static String[] at(String[] plan, Calendar now, int minutesOn) {
        if (!plan[0].equals("1")) return new String[] {"Free", minutesOn == 0 ? "Press to plan" : ""};
        Calendar c = (Calendar) now.clone();
        c.add(Calendar.MINUTE, minutesOn);
        String day = new SimpleDateFormat("yyyyMMdd", Locale.UK).format(c.getTime()), time = new SimpleDateFormat("HHmm", Locale.UK).format(c.getTime());
        int best = -1;
        String next = null;
        for (int i = 1; i + 5 < plan.length; i += 6) {
            String from = plan[i + 1], to = plan[i + 2];
            if (!plan[i].equals(day) || from.isEmpty()) continue;
            if (from.compareTo(time) > 0) {
                if (next == null || from.compareTo(next) < 0) next = from;
            } else if (to.isEmpty() || to.compareTo(time) > 0) {
                best = i; // They are in order, and the Nokia takes the last one too.
            }
        }
        if (best < 0) return new String[] {"Free", next == null ? "" : "until " + clock(next)};
        String to = plan[best + 2], place = plan[best + 4], from = clock(plan[best + 1]);
        return new String[] {plan[best + 3], minutesOn > 0 ? from + (place.isEmpty() ? "" : ", " + place)
            : to.isEmpty() ? "since " + from : "until " + clock(to)};
    }

    private static String clock(String t) { return t.equals("2400") ? "midnight" : t.substring(0, 2) + ":" + t.substring(2); }
}
