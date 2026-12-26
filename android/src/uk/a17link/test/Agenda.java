package uk.a17link.test;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Attendees;
import android.provider.CalendarContract.Instances;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import link.Wire;

/** The next events in the A17's own calendar. It only reads them. */
final class Agenda {
    private static final int DAYS = 14, MOST = 20;

    private Agenda() { }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    private static String trouble(String why) { return Wire.fields(new String[] {"0", why}); }

    static String forNokia(Context c) { return read(c, MOST, false); }

    /** The fields of Wire.CALENDAR. With "over", also what has already finished today. */
    static String read(Context c, int most, boolean over) {
        if (!allowed(c)) return trouble("Allow the calendar in the A17 app.");
        long now = System.currentTimeMillis();
        Calendar start = Calendar.getInstance();
        for (int f : new int[] {Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND}) start.set(f, 0);
        long today = start.getTimeInMillis();
        // All-day events are kept in world time, so look a little wider and sort it out below.
        Uri.Builder u = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, today - 24 * 3600000L);
        ContentUris.appendId(u, today + DAYS * 24 * 3600000L);
        List<String> f = new ArrayList<>();
        f.add("1");
        f.add(number(today, TimeZone.getDefault()));
        f.add(format("HH:mm", now, TimeZone.getDefault()));
        String first = f.get(1);
        try (Cursor r = c.getContentResolver().query(u.build(), new String[] {Instances.BEGIN, Instances.END, Instances.ALL_DAY,
            Instances.TITLE, Instances.EVENT_LOCATION, Instances.SELF_ATTENDEE_STATUS},
            Instances.VISIBLE + "=1", null, Instances.BEGIN + " ASC")) {
            if (r == null) return trouble("The A17 has no calendar.");
            while (r.moveToNext() && f.size() < 3 + most * 7) {
                boolean allDay = r.getInt(2) == 1;
                long from = r.getLong(0), to = r.getLong(1);
                TimeZone zone = allDay ? TimeZone.getTimeZone("UTC") : TimeZone.getDefault();
                String day = number(from, zone), last = number(Math.max(from, to - 1), zone);
                if (last.compareTo(first) < 0 || !over && !allDay && to < now && to > from) continue; // over
                if (r.getInt(5) == Attendees.ATTENDEE_STATUS_DECLINED) continue;
                boolean before = day.compareTo(first) < 0; // began earlier and is still going
                f.add(before ? first : day);
                f.add(before ? format("EEE d MMM", now, TimeZone.getDefault()) : format("EEE d MMM", from, zone));
                f.add(allDay ? "All day" : before ? "Until " + format("HH:mm", to, zone) : format("HH:mm", from, zone));
                String title = r.getString(3), place = r.getString(4);
                f.add(title == null || Setup.plain(title).isEmpty() ? "No title" : Setup.plain(title));
                f.add(place == null ? "" : Setup.plain(place).replace('\n', ' '));
                f.add(format("yyyyMMddHHmm", from, zone));
                f.add(format("yyyyMMddHHmm", allDay ? Math.max(from, to - 60000) : to, zone)); // An all-day one ends at 23:59.
            }
        } catch (RuntimeException e) {
            Results.log(c, "Calendar: " + e.getClass().getSimpleName());
            return trouble("The A17 couldn't read its calendar.");
        }
        return Wire.fields(f.toArray(new String[0]));
    }

    private static String number(long at, TimeZone zone) { return format("yyyyMMdd", at, zone); }

    private static String format(String how, long at, TimeZone zone) {
        SimpleDateFormat f = new SimpleDateFormat(how, Locale.UK);
        f.setTimeZone(zone);
        return f.format(new Date(at));
    }
}
