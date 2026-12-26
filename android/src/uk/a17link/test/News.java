package uk.a17link.test;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Html;
import android.util.Xml;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import link.Wire;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/** Headlines from public news feeds (RSS), chosen on the page. */
final class News {
    /** Name and address. The first is on until something else is chosen. */
    static final String[][] FEEDS = {{"BBC Top stories", "news"}, {"BBC UK", "news/uk"}, {"BBC World", "news/world"}, {"BBC England", "news/england"},
        {"BBC Scotland", "news/scotland"}, {"BBC Wales", "news/wales"}, {"BBC Northern Ireland", "news/northern_ireland"}, {"BBC Politics", "news/politics"},
        {"BBC Business", "news/business"}, {"BBC Technology", "news/technology"}, {"BBC Science", "news/science_and_environment"}, {"BBC Health", "news/health"},
        {"BBC Entertainment", "news/entertainment_and_arts"}, {"BBC Sport", "sport"}, {"BBC Football", "sport/football"}};
    private static final int MOST = 30, FRESH_MS = 10 * 60 * 1000, LARGEST = 3000000;

    /** One headline. */
    static final class Item {
        final String from, title, text;
        final long at;
        Item(String from, String title, String text, long at) {
            this.from = from;
            this.title = title;
            this.text = text;
            this.at = at;
        }
    }

    private News() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("news", 0); }

    static boolean on(Context c, int feed) { return prefs(c).getBoolean("feed" + feed, feed == 0); }

    static void on(Context c, int feed, boolean yes) { prefs(c).edit().putBoolean("feed" + feed, yes).remove("at").apply(); }

    /** The person's own feed address, or empty. */
    static String own(Context c) { return prefs(c).getString("own", ""); }

    static void own(Context c, String address) { prefs(c).edit().putString("own", address).remove("at").apply(); }

    /** What to tell the Nokia. Asks the internet at most every ten minutes. Not for the main thread. */
    static synchronized String forNokia(Context c) {
        SharedPreferences p = prefs(c);
        String last = p.getString("last", "");
        long age = System.currentTimeMillis() - p.getLong("at", 0);
        if (!last.isEmpty() && age >= 0 && age < FRESH_MS) return last;
        List<List<Item>> all = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i <= FEEDS.length; i++) {
            boolean mine = i == FEEDS.length;
            if (mine ? own(c).isEmpty() : !on(c, i)) continue;
            any = true;
            try {
                all.add(read(get(mine ? own(c) : "https://feeds.bbci.co.uk/" + FEEDS[i][1] + "/rss.xml"), mine ? "" : FEEDS[i][0]));
            } catch (IOException | XmlPullParserException | RuntimeException e) {
                Results.log(c, "News, " + (mine ? "your own feed" : FEEDS[i][0]) + ": " + (e instanceof XmlPullParserException ? "not a news feed" : e.getMessage()));
            }
        }
        if (!any) return Wire.fields(new String[] {"0", "Choose your news in the A17 app."});
        List<Item> news = mix(all);
        if (news.isEmpty()) return last.isEmpty() ? Wire.fields(new String[] {"0", "The A17 couldn't fetch the news. Is it online?"}) : last;
        String now = fields(news, new Date());
        p.edit().putString("last", now).putLong("at", System.currentTimeMillis()).apply();
        return now;
    }

    static String fields(List<Item> news, Date now) {
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.UK), clock = new SimpleDateFormat("HH:mm", Locale.UK),
            date = new SimpleDateFormat("d MMM", Locale.UK);
        List<String> f = new ArrayList<>();
        f.add("1");
        f.add(day.format(now));
        f.add(clock.format(now));
        for (Item i : news) {
            f.add(i.from);
            f.add(i.at == 0 ? "" : day.format(i.at).equals(f.get(1)) ? clock.format(i.at) : date.format(i.at));
            f.add(i.title);
            f.add(i.text);
        }
        return Wire.fields(f.toArray(new String[0]));
    }

    /** One from each feed in turn, in the order the editors chose, without the same headline twice. */
    static List<Item> mix(List<List<Item>> feeds) {
        List<Item> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean more = true;
        for (int i = 0; more && all.size() < MOST; i++) {
            more = false;
            for (List<Item> f : feeds) {
                if (i >= f.size()) continue;
                more = true;
                if (all.size() < MOST && seen.add(f.get(i).title)) all.add(f.get(i));
            }
        }
        return all;
    }

    /** Reads RSS and Atom. Without a name, the feed's own title is used. */
    static List<Item> read(byte[] xml, String name) throws IOException, XmlPullParserException {
        XmlPullParser p = Xml.newPullParser();
        p.setInput(new ByteArrayInputStream(xml), null);
        List<Item> all = new ArrayList<>();
        String feed = name, title = "", text = "", date = "";
        boolean inside = false;
        for (int e = p.getEventType(); e != XmlPullParser.END_DOCUMENT; e = p.next()) {
            String tag = p.getName();
            if (e == XmlPullParser.START_TAG) {
                if (p.getPrefix() != null) continue; // such as media:title
                if (tag.equals("item") || tag.equals("entry")) {
                    inside = true;
                    title = text = date = "";
                } else if (tag.equals("title")) {
                    String t = words(p);
                    if (inside) title = t;
                    else if (feed.isEmpty()) feed = t;
                } else if (inside && (tag.equals("description") || tag.equals("summary"))) {
                    text = words(p);
                } else if (inside && (tag.equals("pubDate") || tag.equals("updated") || tag.equals("published"))) {
                    date = words(p);
                }
            } else if (e == XmlPullParser.END_TAG && (tag.equals("item") || tag.equals("entry"))) {
                inside = false;
                if (!title.isEmpty() && all.size() < MOST) all.add(new Item(feed.isEmpty() ? "News" : feed, cut(title, 200), cut(text, 900), time(date)));
            }
        }
        return all;
    }

    /** The text of the tag just opened, without any markup in it. */
    private static String words(XmlPullParser p) throws IOException, XmlPullParserException {
        StringBuilder s = new StringBuilder();
        for (int deep = 1; deep > 0; ) {
            int e = p.next();
            if (e == XmlPullParser.TEXT) s.append(p.getText());
            else if (e == XmlPullParser.START_TAG) deep++;
            else if (e == XmlPullParser.END_TAG) deep--;
            else if (e == XmlPullParser.END_DOCUMENT) break;
        }
        String t = s.toString();
        if (t.indexOf('<') >= 0 || t.indexOf('&') >= 0) t = Html.fromHtml(t, Html.FROM_HTML_MODE_COMPACT).toString().replace('\ufffc', ' ');
        return Setup.plain(t).replaceAll("\\s+", " ").trim();
    }

    private static String cut(String s, int most) {
        if (s.length() <= most) return s;
        int space = s.lastIndexOf(' ', most);
        return s.substring(0, space > most / 2 ? space : most) + "...";
    }

    private static long time(String s) {
        for (String how : new String[] {"EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "yyyy-MM-dd'T'HH:mm:ssXXX"}) {
            try {
                return new SimpleDateFormat(how, Locale.UK).parse(s).getTime();
            } catch (ParseException e) {
                // Try the next one.
            }
        }
        return 0;
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("the feed said " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0; ) {
                    all.write(b, 0, n);
                    if (all.size() > LARGEST) throw new IOException("the feed is too long");
                }
                return all.toByteArray();
            }
        } catch (java.net.UnknownHostException e) {
            throw new IOException("no internet");
        } finally {
            h.disconnect();
        }
    }
}
