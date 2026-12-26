package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import link.Wire;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The forecast for one town, from Open-Meteo. It needs no account, and learns nothing but the town. */
final class Weather {
    static final String CREDIT = "Weather data by Open-Meteo.com (CC BY 4.0)";
    /** Only the tests change these. */
    static String forecast = "https://api.open-meteo.com/v1/forecast", towns = "https://geocoding-api.open-meteo.com/v1/search";

    private static final int FRESH_MS = 10 * 60 * 1000, DAYS = 6;
    // The Nokia's pictures, in the order it has them
    private static final int SUN = 0, MOON = 1, SUN_AND_CLOUD = 2, CLOUD = 3, FOG = 4, RAIN = 5, SNOW = 6, STORM = 7;

    static final class Town {
        final String name, where;
        final double north, east;

        Town(String name, String where, double north, double east) {
            this.name = name;
            this.where = where;
            this.north = north;
            this.east = east;
        }
    }

    private Weather() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("weather", 0); }

    static String town(Context c) { return prefs(c).getString("town", ""); }

    static void town(Context c, Town t) {
        prefs(c).edit().clear().putString("town", t.name).putString("north", "" + t.north).putString("east", "" + t.east).apply();
    }

    /** Places with this name. Not for the main thread. */
    static List<Town> search(String name) throws IOException {
        List<Town> found = new ArrayList<>();
        try {
            JSONArray all = get(towns + "?count=8&language=en&format=json&name=" + URLEncoder.encode(name, "UTF-8")).optJSONArray("results");
            for (int i = 0; all != null && i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                String area = o.optString("admin1"), country = o.optString("country");
                found.add(new Town(o.getString("name"), area + (area.isEmpty() || country.isEmpty() ? "" : ", ") + country,
                    o.getDouble("latitude"), o.getDouble("longitude")));
            }
        } catch (JSONException e) {
            throw new IOException("odd answer");
        }
        return found;
    }

    /** What to tell the Nokia. Asks the internet at most every ten minutes. Not for the main thread. */
    static synchronized String forNokia(Context c) {
        SharedPreferences p = prefs(c);
        String town = town(c), last = p.getString("last", "");
        if (town.isEmpty()) return trouble("Choose your town in the A17 app.");
        long age = System.currentTimeMillis() - p.getLong("at", 0);
        if (!last.isEmpty() && age >= 0 && age < FRESH_MS) return last;
        try {
            JSONObject o = get(forecast + "?latitude=" + p.getString("north", "") + "&longitude=" + p.getString("east", "")
                + "&current=temperature_2m,weather_code,is_day&hourly=precipitation"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=" + DAYS);
            String now = read(o, town, new Date());
            p.edit().putString("last", now).putLong("at", System.currentTimeMillis()).apply();
            return now;
        } catch (IOException | JSONException e) {
            Results.log(c, "Weather: " + (e instanceof JSONException ? "odd answer" : e.getMessage()));
            return last.isEmpty() ? trouble("The A17 couldn't fetch the weather. Is it online?") : last;
        }
    }

    private static String trouble(String why) { return Wire.fields(new String[] {"", why}); }

    /** Turns the forecast into what the Nokia shows. */
    static String read(JSONObject o, String town, Date now) throws JSONException {
        JSONObject current = o.getJSONObject("current"), daily = o.getJSONObject("daily");
        int code = current.getInt("weather_code");
        List<String> f = new ArrayList<>();
        f.add(Setup.plain(town));
        f.add(new SimpleDateFormat("yyyyMMdd", Locale.UK).format(now));
        f.add(new SimpleDateFormat("HH:mm", Locale.UK).format(now));
        f.add(degrees(current.getDouble("temperature_2m")));
        f.add("" + sky(code, current.optInt("is_day", 1) == 1));
        f.add(words(code, current.getString("time"), o.optJSONObject("hourly")));
        JSONArray days = daily.getJSONArray("time");
        for (int i = 0; i < days.length(); i++) {
            String day = days.getString(i);
            f.add(day.replace("-", ""));
            f.add(name(day));
            f.add("" + sky(daily.getJSONArray("weather_code").optInt(i, 3), true));
            f.add(degrees(daily.getJSONArray("temperature_2m_max").getDouble(i)));
            f.add(degrees(daily.getJSONArray("temperature_2m_min").getDouble(i)));
            JSONArray rain = daily.optJSONArray("precipitation_probability_max");
            f.add(rain == null || rain.isNull(i) ? "" : "" + rain.getInt(i));
        }
        return Wire.fields(f.toArray(new String[0]));
    }

    private static String degrees(double d) { return "" + Math.round(d); }

    private static String name(String day) {
        try {
            return new SimpleDateFormat("EEE d MMM", Locale.UK).format(new SimpleDateFormat("yyyy-MM-dd", Locale.UK).parse(day));
        } catch (java.text.ParseException e) {
            return day;
        }
    }

    /** The numbers are the World Meteorological Organization's. */
    private static int sky(int code, boolean day) {
        if (code <= 1) return day ? SUN : MOON;
        if (code == 2) return SUN_AND_CLOUD;
        if (code == 3) return CLOUD;
        if (code <= 48) return FOG;
        if (code >= 95) return STORM;
        return code >= 71 && code <= 77 || code == 85 || code == 86 ? SNOW : RAIN;
    }

    private static final String[] WORDS = {"Clear", "Clear", "Some cloud", "Cloudy", "Foggy", "Rain", "Snow", "Thunderstorm"};

    /** For example "Cloudy, rain from 14:00" or "Rain until 16:00", looking twelve hours ahead. */
    private static String words(int code, String time, JSONObject hourly) {
        int kind = sky(code, true);
        String now = code >= 51 && code <= 57 ? "Drizzle" : WORDS[kind];
        JSONArray at = hourly == null ? null : hourly.optJSONArray("time"), wet = hourly == null ? null : hourly.optJSONArray("precipitation");
        if (at == null || wet == null || kind == FOG) return now;
        boolean raining = kind >= RAIN;
        int seen = 0;
        // Each hour's figure is for the hour before it, so rain "at" 15:00 starts from 14:00.
        for (int i = 1; i < at.length() && seen < 12; i++) {
            if (at.optString(i).compareTo(time) <= 0) continue;
            boolean isWet = wet.optDouble(i, 0) >= 0.1;
            String from = at.optString(i - 1), hour = from.substring(Math.min(from.length(), 11));
            if (seen > 0 && isWet != raining) return now + (raining ? " until " + hour : ", rain from " + hour);
            seen++;
        }
        return now;
    }

    private static JSONObject get(String url) throws IOException, JSONException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("the weather service said " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
                return new JSONObject(all.toString("UTF-8"));
            }
        } catch (java.net.UnknownHostException e) {
            throw new IOException("no internet"); // The message would hold the address, with the town in it.
        } finally {
            h.disconnect();
        }
    }
}
