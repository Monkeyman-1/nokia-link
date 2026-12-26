package uk.a17link.test;

import android.Manifest;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Reminders;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Works out what and when from ordinary words, and puts it in the A17's calendar once the Nokia has said yes. */
final class Reminder {
    final String what;
    final Calendar start;

    private Reminder(String what, Calendar start) {
        this.what = what;
        this.start = start;
    }

    private static final List<String> NUMBERS = Arrays.asList("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve");
    private static final List<String> DAYS = Arrays.asList("sun", "mon", "tue", "wed", "thu", "fri", "sat");
    private static final List<String> MONTHS = Arrays.asList("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");
    private static final String N = "(\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)";
    private static final String MONTH = "(january|february|march|april|may|june|july|august|september|october|november|december"
        + "|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)";

    private static Pattern p(String s) { return Pattern.compile("(?<![\\w:/.])" + s + "(?![\\w:/])", Pattern.CASE_INSENSITIVE); }

    private static final Pattern
        AFTER = p("in (?:(half an)|(an?)|(\\d{1,3}|" + N.substring(1) + ") (minutes?|mins?|hours?|hrs?|days?|weeks?)"),
        NEAR = p("(day after tomorrow|today|tonight|tomorrow|this(?= (?:morning|afternoon|evening|night)))(?: (morning|afternoon|evening|night))?"),
        WEEKDAY = p("(?:on |next |this )?(sunday|monday|tuesday|wednesday|thursday|friday|saturday|mon|tues?|wed|thu(?:rs)?|fri)(?: (morning|afternoon|evening|night))?"),
        DATE = p("(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: of)? " + MONTH),
        DATE_US = p("(?:on )?" + MONTH + " (?:the )?(\\d{1,2})(?:st|nd|rd|th)?"),
        DATE_SHORT = p("(?:on )?(\\d{1,2})/(\\d{1,2})"),
        DATE_ONLY = p("(?:on )?the (\\d{1,2})(?:st|nd|rd|th)"),
        PART = p("in the (morning|afternoon|evening)"),
        HALF = p("(?:at |by )?(?:(half|quarter|5|10|20|25|five|ten|twenty)(?: minutes)? (past|to)) " + N + "(?: ?([ap])\\.?m\\.?)?"),
        CLOCK = p("(?:at |by |@ ?)?" + N + "(?:[:.](\\d{2}))? ?([ap])\\.?m\\.?"),
        DIGITS = p("(?:at |by |@ ?)?(\\d{1,2})[:.](\\d{2})(?: hours)?"),
        OCLOCK = p("(?:at |by )?" + N + " o'?clock"),
        AT = p("(?:at|by|@) ?" + N),
        NOON = p("(?:at |by )?(noon|midday|midnight)");

    /** Null if there is nothing in it. */
    static Reminder read(String words, Calendar now) {
        String[] s = {Setup.plain(words).replace('\n', ' ').replace('\u2019', '\'').trim()};
        if (s[0].isEmpty()) return null;
        Calendar at = (Calendar) now.clone();
        at.set(Calendar.SECOND, 0);
        at.set(Calendar.MILLISECOND, 0);
        String[] m;
        if ((m = take(s, AFTER)) != null) {
            String unit = m[4].toLowerCase(Locale.ROOT);
            int n = m[1] != null ? 30 : m[2] != null ? 1 : number(m[3]);
            if (m[1] != null) at.add(unit.startsWith("h") ? Calendar.MINUTE : Calendar.HOUR, unit.startsWith("h") ? 30 : 12);
            else at.add(unit.startsWith("m") ? Calendar.MINUTE : unit.startsWith("h") ? Calendar.HOUR : Calendar.DATE, unit.startsWith("w") ? 7 * n : n);
            if (!unit.startsWith("d") && !unit.startsWith("w")) return new Reminder(title(s[0]), at);
        }
        boolean dated = m != null;
        String part = null;
        if (!dated && (m = take(s, NEAR)) != null) {
            String day = m[1].toLowerCase(Locale.ROOT);
            part = m[2];
            if (day.equals("tonight")) part = "night";
            dated = true;
            at.add(Calendar.DATE, day.equals("tomorrow") ? 1 : day.startsWith("day") ? 2 : 0);
        }
        String before = s[0];
        if (!dated && (m = take(s, DATE)) != null) dated = date(at, now, number(m[1]), month(m[2]));
        if (!dated && (m = take(s, DATE_US)) != null) dated = date(at, now, number(m[2]), month(m[1]));
        if (!dated && (m = take(s, DATE_SHORT)) != null) dated = date(at, now, number(m[1]), number(m[2]) - 1);
        if (!dated) s[0] = before; // Something like 31/2, which is no date.
        if (!dated && (m = take(s, DATE_ONLY)) != null) {
            int d = number(m[1]);
            Calendar c = (Calendar) at.clone();
            if (d < c.get(Calendar.DATE)) {
                c.set(Calendar.DATE, 1);
                c.add(Calendar.MONTH, 1);
            }
            if (d >= 1 && d <= c.getActualMaximum(Calendar.DATE)) {
                c.set(Calendar.DATE, d);
                at = c;
                dated = true;
            }
        }
        // A weekday next to a date only repeats it, as in "Friday the 5th of June".
        if ((m = take(s, WEEKDAY)) != null) {
            if (m[2] != null) part = m[2];
            if (!dated) {
                int ahead = (DAYS.indexOf(m[1].substring(0, 3).toLowerCase(Locale.ROOT)) + 1 - at.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                at.add(Calendar.DATE, ahead == 0 ? 7 : ahead);
                dated = true;
            }
        }
        if ((m = take(s, PART)) != null) part = m[1];
        if (part != null) part = part.toLowerCase(Locale.ROOT);

        int h = -1, min = 0;
        String half = null;
        boolean exact = false; // such as 07:30 or 15:00, which needs no guess
        if ((m = take(s, HALF)) != null) {
            String by = m[1].toLowerCase(Locale.ROOT);
            int n = by.equals("half") ? 30 : by.equals("quarter") ? 15 : by.equals("twenty") ? 20 : number(by);
            h = number(m[3]);
            min = n;
            if (m[2].equalsIgnoreCase("to")) {
                h = h == 1 ? 12 : h - 1;
                min = 60 - n;
            }
            half = m[4];
        } else if ((m = take(s, CLOCK)) != null) {
            h = number(m[1]);
            min = m[2] == null ? 0 : Integer.parseInt(m[2]);
            half = m[3];
        } else if ((m = take(s, DIGITS)) != null) {
            h = number(m[1]);
            min = Integer.parseInt(m[2]);
            exact = m[1].startsWith("0") || h > 12;
        } else if ((m = take(s, OCLOCK)) != null || (m = take(s, AT)) != null) {
            h = number(m[1]);
        } else if ((m = take(s, NOON)) != null) {
            h = m[1].equalsIgnoreCase("midnight") ? 0 : 12;
            exact = true;
            if (h == 0 && dated) at.add(Calendar.DATE, 1); // Midnight tonight is the end of today.
        }
        if (h > 23 || h < 0 || min > 59 || min < 0) h = -1;
        if (h < 0) {
            if (part == null && !dated) {
                at.add(Calendar.HOUR_OF_DAY, 1);
                at.set(Calendar.MINUTE, 0);
                return new Reminder(title(s[0]), at);
            }
            h = part == null || part.equals("morning") ? 9 : part.equals("afternoon") ? 14 : part.equals("evening") ? 18 : 20;
            min = 0;
        } else if (half != null) {
            if (h <= 12) h = h % 12 + (half.equalsIgnoreCase("p") ? 12 : 0);
        } else if (!exact) {
            boolean late = part != null && !part.equals("morning");
            if (h < 12 && (late || part == null && h >= 1 && h <= 6)) h += 12;
        }
        at.set(Calendar.HOUR_OF_DAY, h);
        at.set(Calendar.MINUTE, min);
        if (!dated && !at.after(now)) {
            // Said at ten, "at 8" means this evening.
            if (half == null && !exact && part == null && h < 12) at.add(Calendar.HOUR_OF_DAY, 12);
            if (!at.after(now)) at.add(Calendar.DATE, 1);
        }
        return new Reminder(title(s[0]), at);
    }

    /** Takes the first match out of the text, and returns its groups. */
    private static String[] take(String[] s, Pattern p) {
        Matcher m = p.matcher(s[0]);
        if (!m.find()) return null;
        String[] g = new String[m.groupCount() + 1];
        for (int i = 0; i < g.length; i++) g[i] = m.group(i);
        s[0] = s[0].substring(0, m.start()) + " " + s[0].substring(m.end());
        return g;
    }

    private static int number(String s) {
        int n = NUMBERS.indexOf(s.toLowerCase(Locale.ROOT));
        return n >= 0 ? n : Integer.parseInt(s);
    }

    private static int month(String s) { return MONTHS.indexOf(s.substring(0, 3).toLowerCase(Locale.ROOT)); }

    /** Moves to this date, next year if it has been. False if there is no such date. */
    private static boolean date(Calendar at, Calendar now, int day, int month) {
        if (month < 0 || month > 11 || day < 1) return false;
        Calendar c = (Calendar) at.clone();
        c.set(Calendar.DATE, 1);
        c.set(Calendar.MONTH, month);
        if (month < now.get(Calendar.MONTH) || month == now.get(Calendar.MONTH) && day < now.get(Calendar.DATE)) c.add(Calendar.YEAR, 1);
        if (day > c.getActualMaximum(Calendar.DATE)) return false;
        c.set(Calendar.DATE, day);
        at.setTimeInMillis(c.getTimeInMillis());
        return true;
    }

    private static String title(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        s = s.replaceFirst("(?i)^(please )?(can you )?(remind me|set (me )?a reminder|reminder|don't forget)\\b[,:]?\\s*(to |that |about |for )?", "");
        s = s.replaceAll("\\s+([,.;:!?])", "$1").replaceAll("^[\\s,.;:-]+|[\\s,.;:-]+$", "");
        s = s.replaceFirst("(?i)(^|\\s)(at|on|by|for)$", "").trim();
        if (s.isEmpty()) return "Reminder";
        if (s.length() > 200) s = s.substring(0, 200);
        return s.substring(0, 1).toUpperCase(Locale.UK) + s.substring(1);
    }

    private static SimpleDateFormat format() { return new SimpleDateFormat("yyyyMMddHHmm", Locale.UK); }

    String number() { return format().format(start.getTime()); }

    // ---- The calendar ----

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Adds it to the A17's main calendar, with a reminder when it begins. Returns what to tell the Nokia. */
    static String save(Context c, String what, String when) {
        if (!allowed(c) || !Agenda.allowed(c)) return "Not saved. Allow the calendar in the A17 app first.";
        long start;
        try {
            start = format().parse(when).getTime();
        } catch (ParseException e) {
            return "Not saved. The time wasn't clear.";
        }
        try {
            long calendar = calendar(c);
            if (calendar < 0) return "Not saved. The A17 has no calendar that can be written in.";
            ContentValues v = new ContentValues();
            v.put(Events.CALENDAR_ID, calendar);
            v.put(Events.TITLE, what);
            v.put(Events.DTSTART, start);
            v.put(Events.DTEND, start + 30 * 60000L);
            v.put(Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
            Uri event = c.getContentResolver().insert(Events.CONTENT_URI, v);
            if (event == null) return "Not saved. The A17's calendar didn't take it.";
            v = new ContentValues();
            v.put(Reminders.EVENT_ID, ContentUris.parseId(event));
            v.put(Reminders.MINUTES, 0);
            v.put(Reminders.METHOD, Reminders.METHOD_ALERT);
            boolean rings = c.getContentResolver().insert(Reminders.CONTENT_URI, v) != null;
            return "Saved in your A17's calendar.\n\n" + what + "\n" + new SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK).format(start)
                + (rings ? "" : "\n\nIt won't ring, because the A17 didn't take the alert.");
        } catch (RuntimeException e) {
            Results.log(c, "Reminder: " + e.getClass().getSimpleName());
            return "Not saved. The A17 couldn't write in its calendar.";
        }
    }

    /** The main one that can be written in, or any other, or -1. */
    private static long calendar(Context c) {
        long any = -1;
        try (Cursor r = c.getContentResolver().query(Calendars.CONTENT_URI, new String[] {Calendars._ID, Calendars.IS_PRIMARY},
            Calendars.VISIBLE + "=1 AND " + Calendars.CALENDAR_ACCESS_LEVEL + ">=" + Calendars.CAL_ACCESS_CONTRIBUTOR, null, null)) {
            while (r != null && r.moveToNext()) {
                if (r.getInt(1) == 1) return r.getLong(0);
                if (any < 0) any = r.getLong(0);
            }
        }
        return any;
    }
}
