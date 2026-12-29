package uk.a17link.test;

import static org.junit.Assert.*;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.view.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppTest {
    private static ViewGroup page(MainActivity a) {
        return (ViewGroup) ((ViewGroup) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
    }
    private static View tagged(View v, String tag) {
        if (tag.equals(v.getTag()) || tag.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) { View f = tagged(g.getChildAt(i), tag); if (f != null) return f; }
        return null;
    }
    private static String words(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof android.widget.TextView t) return t.getText() + "|";
        String s = "";
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) s += words(g.getChildAt(i));
        return s;
    }
    private static void set(Object o, String field, Object to) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(field); f.setAccessible(true); f.set(o, to);
    }
    private static void settle() {
        for (int i = 0; i < 12; i++) { try { Thread.sleep(40); } catch (InterruptedException e) { } Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); }
    }
    private static void draw(MainActivity a, String name) throws Exception {
        View scroll = (View) page(a).getParent();
        page(a).measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), 0);
        int h = Math.max(1664, page(a).getMeasuredHeight());
        scroll.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        scroll.layout(0, 0, 768, h);
        Bitmap b = Bitmap.createBitmap(768, h, Bitmap.Config.ARGB_8888);
        scroll.draw(new Canvas(b));
        new java.io.File("/tmp/a17").mkdirs();
        try (java.io.FileOutputStream f = new java.io.FileOutputStream("/tmp/a17/" + name + ".png")) { b.compress(Bitmap.CompressFormat.PNG, 100, f); }
    }
    private static final String[] TOOLS = {"Weather", "Day plan", "Calendar", "Checklists", "Notes", "News", "Messages", "Photos", "Reminder"};

    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") public void pagesDraw() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        draw(Robolectric.buildActivity(MainActivity.class).setup().get(), "00-new");
        Pages.put(c, Pages.LISTS, -1, "Shopping", "Milk\nBread\nEggs"); Pages.put(c, Pages.LISTS, -1, "Gym bag", "Towel");
        Pages.put(c, Pages.NOTES, -1, "Wi-Fi at the cafe", "Ask at the counter\nIt changes every week");
        for (int d = 1; d <= 7; d++) Plan.day(c, d, "00:00 Sleep\n07:00 Breakfast\n09:00-17:00 Work\n18:00-19:00 Gym\n23:00 Sleep");
        java.util.List<String> w = new java.util.ArrayList<>(java.util.Arrays.asList("York", "20261226", "10:35", "8", "2", "Some cloud, rain from 14:00"));
        for (int i = 0; i < 6; i++) w.addAll(java.util.Arrays.asList("2026122" + i, "Sun " + (27 + i) + " Dec", "" + i, "9", "1", "" + i * 15));
        c.getSharedPreferences("weather", 0).edit().putString("town", "York").putString("last", link.Wire.fields(w.toArray(new String[0]))).putLong("at", System.currentTimeMillis()).commit();
        Notes.on(c, "com.whatsapp", true); Notes.on(c, "com.google.android.gm", false);
        Bitmap k = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888); k.eraseColor(0xff6a9a55);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        settle();
        String home = words(page(a));
        for (String s : new String[] {"8\u00b0, York", "2 lists", "1 note", "1 topic", "6 replies", "Add one", "Now|", "Finish setting up"}) assertTrue(s + " in " + home, home.contains(s));
        draw(a, "01-home");
        LinkService link = Robolectric.buildService(LinkService.class).get();
        set(link, "linkedAt", 1L); set(link, "nokiaBattery", 64); LinkService.live = link;
        for (int i = 0; i < 4; i++) { Bitmap one = k.copy(k.getConfig(), true); one.eraseColor(new int[] {0xff6a9a55, 0xfff3b267, 0xff5b6f8c, 0xff9a5578}[i]);
            a.photos.add(new Photos.Kept(android.net.Uri.parse("content://media/" + i), "Nokia " + i, one)); }
        a.show(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); draw(a, "01-linked");
        assertTrue(words(page(a)), words(page(a)).contains("64%|Linked|Find my Nokia|") && words(page(a)).contains("4 photos") && words(page(a)).contains("Latest from the Nokia"));
        tagged(page(a), "Photos").performClick(); draw(a, "13-photos"); tagged(page(a), "Back").performClick();
        LinkService.live = null;
        int n = 2;
        for (String t : TOOLS) {
            tagged(page(a), t).performClick(); settle();
            assertTrue(t, words(page(a)).startsWith("\u2039|" + t));
            draw(a, "0" + n++ + "-" + t);
            tagged(page(a), "Back").performClick();
            assertTrue(words(page(a)).startsWith("A17 Link"));
        }
        tagged(page(a), "Settings").performClick(); settle(); draw(a, "11-settings");
        for (String t : new String[] {"What it may use", "Tests", "Results"}) {
            tagged(page(a), t).performClick(); settle(); draw(a, "12-" + t);
            a.onBackPressed();
            assertTrue(words(page(a)).contains("Settings"));
        }
        a.onBackPressed();
        assertTrue(words(page(a)).startsWith("A17 Link"));
    }

    /** Everything can be pressed without crashing, before anything is set up. */
    @Test public void nothingCrashesWhenPressed() {
        java.util.List<String> all = new java.util.ArrayList<>(java.util.Arrays.asList(TOOLS));
        all.addAll(java.util.Arrays.asList("Settings", "What it may use", "Tests", "Results"));
        for (String t : all) {
            int count = 1;
            for (int i = 0; i < count; i++) {
                MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
                if (t.startsWith("What") || t.startsWith("Test") || t.startsWith("Result")) tagged(page(a), "Settings").performClick();
                tagged(page(a), t).performClick();
                java.util.List<View> can = new java.util.ArrayList<>();
                pressable(page(a), can);
                count = can.size();
                if (!words(can.get(i)).startsWith("Stop")) can.get(i).performClick();
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                a.finish();
            }
        }
    }
    private static void pressable(View v, java.util.List<View> to) {
        if (v.hasOnClickListeners() || v instanceof android.widget.Switch) to.add(v);
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) pressable(g.getChildAt(i), to);
    }

    @Test public void saysNowAndInAnHour() {
        String[] p = {"1", "20261226", "0900", "1230", "Work", "", "", "20261226", "1230", "1300", "Dentist", "High Street 4", "1", "20261226", "2200", "2400", "Read", "", "",
            "20261227", "0000", "0700", "Sleep", "", "", "20261226", "", "", "Birthday", "", "1"};
        assertEquals("Work until 12:30", today(p, 11, 45, 0)); assertEquals("Dentist 12:30, High Street 4", today(p, 11, 45, 60));
        assertEquals("Free until 22:00", today(p, 15, 0, 0)); assertEquals("Read until midnight", today(p, 23, 30, 0)); assertEquals("Sleep 00:00", today(p, 23, 30, 60));
        assertEquals("Free Press to plan", today(new String[] {"0", "why"}, 9, 0, 0));
    }
    private static String today(String[] p, int h, int m, int on) {
        java.util.Calendar c = java.util.Calendar.getInstance(); c.clear(); c.set(2026, 11, 26, h, m);
        return String.join(" ", Today.at(p, c, on));
    }

    @Test public void savesAReminderFromThePage() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        tagged(page(a), "Reminder").performClick();
        ((android.widget.EditText) tagged(page(a), "What and when")).setText("Dentist tomorrow at 3pm");
        assertTrue(words(page(a)), words(page(a)).contains("Dentist\n") && words(page(a)).contains("15:00"));
    }
    private PendingIntent pi(String s) { return PendingIntent.getBroadcast(RuntimeEnvironment.getApplication(), s.hashCode(), new Intent(s), PendingIntent.FLAG_IMMUTABLE); }

    @Test public void offersToReplaceTheNokiaApp() {
        Context c = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT);
        Results.nokiaVersion(c, "1.0");
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        tagged(page(a), "Settings").performClick();
        tagged(page(a), "Update the app on the Nokia").performClick();
        AlertDialog d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Replace it", d.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        for (int i = 0; i < 100 && NokiaApp.busy; i++) android.os.SystemClock.sleep(50);
        for (int i = 0; i < 100 && !Results.report(c, 0).contains("No Nokia is paired"); i++) try { Thread.sleep(50); } catch (InterruptedException e) { }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("Send a new copy", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        assertFalse(NokiaApp.busy);
    }
    private static String remind(String words) {
        java.util.Calendar now = java.util.Calendar.getInstance(); now.clear(); now.set(2026, 11, 26, 10, 20); // a Saturday
        Reminder r = Reminder.read(words, now);
        return r.number().substring(4) + " " + r.what;
    }
    @Test public void understandsReminders() {
        String[][] all = {{"Dentist tomorrow at 3pm", "12271500 Dentist"}, {"remind me to call Mum at half past seven tonight", "12261930 Call Mum"},
            {"Remind me to call the dentist tomorrow at 3 p.m.", "12271500 Call the dentist"}, {"put the bins out on Monday at 7 a.m.", "12280700 Put the bins out"},
            {"in 20 minutes take the pizza out", "12261040 Take the pizza out"}, {"check the oven in half an hour", "12261050 Check the oven"},
            {"Buy milk in two hours", "12261220 Buy milk"}, {"Train 15:42", "12261542 Train"}, {"Train at 8", "12262000 Train"}, {"gym at 9:15", "12262115 Gym"},
            {"Pay rent on the 1st", "01010900 Pay rent"}, {"Birthday 5th of January", "01050900 Birthday"}, {"Car service January 12th at noon", "01121200 Car service"},
            {"MOT 14/2 at 10am", "02141000 MOT"}, {"meeting next Friday 2 to 3", "01010900 Meeting 2 to 3"}, {"Friday the 5th of February dinner at 7 in the evening", "02051900 Dinner"},
            {"quarter to nine tomorrow morning school run", "12270845 School run"}, {"tomorrow evening water the plants", "12271800 Water the plants"},
            {"take the tablets", "12261100 Take the tablets"}, {"return this book tomorrow", "12270900 Return this book"}, {"meet Sam in the evening", "12261800 Meet Sam"},
            {"Lunch at 12", "12261200 Lunch"}, {"call Jo at five o'clock", "12261700 Call Jo"}, {"day after tomorrow at 07:30 flight", "12280730 Flight"},
            {"buy 2 lamps for number 12 today at 4", "12261600 Buy 2 lamps for number 12"}, {"tomorrow", "12270900 Reminder"}, {"31/2 odd date", "12261100 31/2 odd date"},
            {"set a reminder for midnight tonight call", "12270000 Call"}, {"flight at 25:99", "12261100 Flight"}};
        StringBuilder wrong = new StringBuilder();
        for (String[] x : all) if (!remind(x[0]).equals(x[1])) wrong.append("\n").append(x[0]).append(" -> ").append(remind(x[0])).append(", not ").append(x[1]);
        assertEquals("", wrong.toString());
        assertNull(Reminder.read("  ", java.util.Calendar.getInstance()));
    }
    @Test public void savesNothingWithoutPermission() {
        assertTrue(Reminder.save(RuntimeEnvironment.getApplication(), "x", "202612271500").startsWith("Not saved. Allow"));
    }
    @Test public void keepsNotesAndLists() {
        Context c = RuntimeEnvironment.getApplication();
        assertEquals("0", link.Wire.split(Pages.forNokia(c, Pages.LISTS), 1)[0]);
        Pages.put(c, Pages.LISTS, -1, "Home", "Keys\n\n Wallet \nKeys");
        Pages.put(c, Pages.LISTS, -1, "Home", "Lights");
        Pages.put(c, Pages.LISTS, -1, "", "Socks\nShoes");
        Pages.put(c, Pages.LISTS, -1, " ", "");
        assertArrayEquals(new String[] {"1", "Home", "2", "Keys", "Wallet", "Home 2", "1", "Lights", "Socks", "2", "Socks", "Shoes"}, link.Wire.split(Pages.forNokia(c, Pages.LISTS), 1));
        Pages.put(c, Pages.LISTS, 0, "Home", "Keys");
        Pages.delete(c, Pages.LISTS, 1);
        assertArrayEquals(new String[] {"1", "Home", "1", "Keys", "Socks", "2", "Socks", "Shoes"}, link.Wire.split(Pages.forNokia(c, Pages.LISTS), 1));
        Pages.put(c, Pages.NOTES, -1, "Hotel", "AB12\nYork");
        assertArrayEquals(new String[] {"1", "Hotel", "AB12\nYork"}, link.Wire.split(Pages.forNokia(c, Pages.NOTES), 1));
    }
    @Test public void readsNewsFeeds() throws Exception {
        String rss = "<?xml version='1.0' encoding='UTF-8'?><rss xmlns:media='http://m/' version='2.0'><channel><title><![CDATA[BBC News]]></title><image><title>Logo</title></image>"
            + "<item><title><![CDATA[Snow & ice]]></title><description><![CDATA[Roads <b>closed</b>&nbsp;today]]></description><media:title>No</media:title><pubDate>Sat, 26 Dec 2026 09:30:00 GMT</pubDate></item>"
            + "<item><title>Second &amp; last</title><pubDate>odd</pubDate></item><item><title></title></item></channel></rss>";
        java.util.List<News.Item> a = News.read(rss.getBytes("UTF-8"), "BBC UK"), b = News.read(rss.replace("Second", "Other").getBytes("UTF-8"), "");
        assertEquals(2, a.size());
        assertEquals("Snow & ice", a.get(0).title); assertEquals("Roads closed today", a.get(0).text); assertEquals(1798277400000L, a.get(0).at);
        assertEquals("Second & last", a.get(1).title); assertEquals("", a.get(1).text); assertEquals("BBC News", b.get(0).from);
        java.util.List<News.Item> m = News.mix(java.util.Arrays.asList(a, b));
        assertEquals(3, m.size());
        String[] f = link.Wire.split(News.fields(m, new java.util.Date(1798277400000L)), 1);
        assertEquals(3 + 3 * 4, f.length); assertEquals("BBC UK", f[3]); assertEquals("Snow & ice", f[5]);
        try { News.read("<html><p>Not found".getBytes(), "x"); } catch (org.xmlpull.v1.XmlPullParserException | java.io.IOException e) { }
    }
    @Test public void cameraScreenOpensAndCloses() {
        Lens l = Robolectric.buildActivity(Lens.class).create().get();
        assertFalse(l.isFinishing());
        Bitmap b = Bitmap.createBitmap(186, 248, Bitmap.Config.ARGB_8888);
        byte[] up = Lens.small(b, 0, false), side = Lens.small(b, 90, false), png = Lens.small(b, 270, true);
        Bitmap x = BitmapFactory.decodeByteArray(up, 0, up.length), y = BitmapFactory.decodeByteArray(side, 0, side.length);
        assertEquals(248, x.getHeight()); assertTrue(y.getWidth() <= 240 && y.getWidth() > 235 && y.getHeight() < 185);
        assertEquals((byte) 0x89, png[0]);
        android.util.Size s = Lens.best(new android.util.Size[] {new android.util.Size(1920, 1080), new android.util.Size(4000, 3000), new android.util.Size(640, 480), new android.util.Size(1280, 960)}, 1280);
        assertEquals(1280, s.getWidth());
        Context c = RuntimeEnvironment.getApplication();
        for (String w : new String[] {"on", "next", "photo", "flip", "off", "odd"}) Lens.ask(c, w);
    }
    @Test public void findsCallStyleButtons() {
        Context c = RuntimeEnvironment.getApplication();
        PendingIntent yes = pi("yes"), no = pi("no");
        Notification n = new Notification.Builder(c, "x").setSmallIcon(android.R.drawable.ic_menu_call)
            .setStyle(Notification.CallStyle.forIncomingCall(new Person.Builder().setName("Sam").build(), no, yes)).build();
        assertArrayEquals(new Object[] {yes, no, null}, Calls.buttons(n));
    }
    @Test public void findsPlainButtons() {
        Context c = RuntimeEnvironment.getApplication();
        PendingIntent yes = pi("yes"), no = pi("no");
        Notification n = new Notification.Builder(c, "x").addAction(new Notification.Action.Builder((Icon) null, "Decline", no).build())
            .addAction(new Notification.Action.Builder((Icon) null, "Answer", yes).build()).build();
        assertArrayEquals(new Object[] {yes, no, null}, Calls.buttons(n));
        n = new Notification.Builder(c, "x").addAction(new Notification.Action.Builder((Icon) null, "Hang up", no).build()).build();
        assertNull(Calls.buttons(n)[0]);
    }
    @Test public void pressesTheButton() throws Exception {
        assertEquals("No WhatsApp call to answer", Calls.answer(RuntimeEnvironment.getApplication()));
    }
    @Test public void doublesTheSampleRate() {
        byte[] in = new byte[1600];
        for (int i = 0; i < 800; i++) { int s = i * 20 - 8000; in[2 * i] = (byte) s; in[2 * i + 1] = (byte) (s >> 8); }
        byte[] out = Speech.resample(in, 8000, 1);
        assertEquals(3200, out.length);
        for (int i = 0; i < 1590; i++) assertEquals(i * 10 - 8000, (out[2 * i] & 255) | out[2 * i + 1] << 8, 1);
    }
    @Test public void addsMissingAmrHeader() {
        assertEquals('#', Speech.withHeader(new byte[] {0x3c, 1, 2, 3, 4, 5, 6})[0]);
        byte[] ok = "#!AMR\n<abc".getBytes();
        assertSame(ok, Speech.withHeader(ok));
    }
    private static final String SUM = "aa".repeat(32);
    @Test public void seesOnlyNewerVersions() throws Exception {
        String j = "{\"code\": 4, \"name\": \"0.4.0\", \"file\": \"A17LinkTest.apk\", \"sha256\": \"" + SUM + "\", \"shell\": 1, \"sig\": \"x\"}";
        assertEquals("https://x/A17LinkTest.apk", Update.newer(j, "https://x/", 3).url);
        assertNull(Update.newer(j, "https://x/", 4));
        assertNull(Update.newer(j, "https://x/", 5));
    }
    @Test public void refusesOddNotices() {
        for (String j : new String[] {"", "[]", "{\"code\": 4}",
            "{\"code\": 4, \"name\": \"x\", \"file\": \"../../evil.apk\", \"sha256\": \"" + SUM + "\", \"shell\": 1, \"sig\": \"x\"}",
            "{\"code\": 4, \"name\": \"x\", \"file\": \"a.apk\", \"sha256\": \"no\"}"}) {
            assertThrows(j, java.io.IOException.class, () -> Update.newer(j, "https://x/", 3));
        }
    }
    @Test public void checksum() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Update.sum("abc".getBytes()));
    }
    @Test public void makesQuietSpeechLouder() {
        byte[] quiet = new byte[12800];
        for (int i = 0; i < 6400; i++) quiet[2 * i] = 100;
        assertEquals(100, Speech.level(quiet));
        assertEquals(800, Speech.peak(Speech.louder(quiet, 100)));
        quiet[1] = 100; // one loud pop must not keep the rest quiet, or wrap round
        byte[] out = Speech.louder(quiet, Speech.level(quiet));
        assertEquals(800, Speech.level(out));
        assertTrue(Speech.peak(out) > 30000 && out[1] > 0);
    }
    @Test public void keepsTheFullerAnswer() {
        assertEquals("a b c", Speech.fuller("a b c", "b c"));
        assertEquals("b c", Speech.fuller("No words were heard", "b c"));
        assertEquals("a b", Speech.fuller("a b", "x y"));
    }

    /** Recognisers in this test read the recording and report words, after the given number of them failed with error 11. */
    private String hear(int failures) throws Exception {
        android.app.Application c = RuntimeEnvironment.getApplication();
        ComponentName n = new ComponentName("some.recogniser", "some.recogniser.Service");
        android.content.pm.ResolveInfo r = new android.content.pm.ResolveInfo();
        r.serviceInfo = new android.content.pm.ServiceInfo();
        r.serviceInfo.packageName = n.getPackageName();
        r.serviceInfo.name = n.getClassName();
        Shadows.shadowOf(c.getPackageManager()).addResolveInfoForIntent(
            new Intent(android.speech.RecognitionService.SERVICE_INTERFACE), r);
        String[] said = {null};
        byte[] wav = tone();
        // The decoder needs a real phone, so start after it.
        java.lang.reflect.Method ways = Speech.class.getDeclaredMethod("ways");
        java.lang.reflect.Method next = Speech.class.getDeclaredMethod("next", java.util.List.class, int.class, byte[].class,
            java.util.function.Consumer.class, java.util.function.BiConsumer.class);
        ways.setAccessible(true);
        next.setAccessible(true);
        Speech s = new Speech(c);
        java.util.List<?> all = (java.util.List<?>) ways.invoke(s);
        assertFalse(all.isEmpty());
        next.invoke(s, all, 0, wav, (java.util.function.Consumer<String>) x -> { }, (java.util.function.BiConsumer<String, String>) (x, y) -> said[0] = x == null ? y : x);
        for (int i = 0; i < all.size() && said[0] == null; i++) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            org.robolectric.shadows.ShadowSpeechRecognizer ear =
                Shadows.shadowOf(org.robolectric.shadows.ShadowSpeechRecognizer.getLatestSpeechRecognizer());
            android.os.ParcelFileDescriptor p = ear.getLastRecognizerIntent().getParcelableExtra("android.speech.extra.AUDIO_SOURCE");
            if (i < failures) {
                ear.triggerOnError(11);
            } else {
                // The simulator's pipe is a file, which looks finished until everything is written.
                for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("speech")) t.join(5000);
                java.io.InputStream in = new java.io.FileInputStream(p.getFileDescriptor());
                assertArrayEquals(wav, in.readAllBytes());
                if (ear.getLastRecognizerIntent().hasExtra("android.speech.extra.SEGMENTED_SESSION")) {
                    ear.triggerOnSegmentResults(words("that did not work"));
                    ear.triggerOnPartialResults(words("I am on"));
                    ear.triggerOnSegmentResults(words("I am on version three"));
                    ear.triggerOnEndOfSegmentedSession();
                } else {
                    ear.triggerOnResults(words("hello"));
                }
            }
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        }
        System.out.println(Results.report(c, 0));
        return said[0];
    }
    private static android.os.Bundle words(String s) {
        android.os.Bundle b = new android.os.Bundle();
        b.putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION, new java.util.ArrayList<>(java.util.List.of(s)));
        return b;
    }
    @Test public void measuresOverload() {
        byte[] b = new byte[6400];
        assertEquals(0, Speech.tooLoud(b));
        for (int i = 0; i < 100; i++) b[2 * i + 1] = 127;
        assertEquals(50, Speech.tooLoud(b));
    }
    private static byte[] tone() {
        byte[] b = new byte[200000];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (i * 3);
        return b;
    }
    @Test public void hearsPastPauses() throws Exception { assertEquals("that did not work I am on version three", hear(0)); }
    @Test public void triesTheNextRecogniser() throws Exception { assertEquals("hello", hear(2)); }
    @Test public void saysSoWhenNoneWork() throws Exception {
        assertEquals("None of the A17's recognisers understood it", hear(99));
    }
    /** The pipe in this simulator never fills up, so only the rule itself is checked here. */
    @Test public void noticesAnUnreadRecording() {
        assertFalse(Speech.wasRead(65536, 65536));
        assertFalse(Speech.wasRead(4096, 4096));
        assertTrue(Speech.wasRead(60000, 4096));
    }
    /** Ringing, answered, hung up: each step uses a new notification, as real calls may. */
    @Test public void followsACallToTheEnd() {
        Context c = RuntimeEnvironment.getApplication();
        PendingIntent yes = pi("yes"), no = pi("no"), end = pi("end");
        Person sam = new Person.Builder().setName("Sam").build();
        Calls.posted(c, "a", new Notification.Builder(c, "x").setSmallIcon(android.R.drawable.ic_menu_call)
            .setCategory(Notification.CATEGORY_CALL).setStyle(Notification.CallStyle.forIncomingCall(sam, no, yes)).build());
        assertEquals("Answer was pressed. Talk on the A17", Calls.answer(c));
        Calls.removed("a");
        Calls.posted(c, "b", new Notification.Builder(c, "x").setSmallIcon(android.R.drawable.ic_menu_call)
            .setCategory(Notification.CATEGORY_CALL).setStyle(Notification.CallStyle.forOngoingCall(sam, end)).build());
        assertEquals("Hang up was pressed", Calls.hangUp(c));
        assertEquals("No WhatsApp call to answer", Calls.answer(c));
        Calls.removed("b");
        assertTrue(Calls.hangUp(c).startsWith("WhatsApp gave no hang up button"));
        System.out.println(Results.report(c, 0));
    }
    /** What the A17 really said when its app tried to update itself. */
    @Test public void switchesToTheBrowserWhenRefused() {
        Context c = RuntimeEnvironment.getApplication();
        Intent i = new Intent().putExtra("android.content.pm.extra.STATUS", 3);
        new Update.Result().onReceive(c, new Intent(i).putExtra("android.content.pm.extra.STATUS_MESSAGE",
            "INSTALL_FAILED_ABORTED: User rejected permissions"));
        assertFalse(Update.byBrowser(c));
        new Update.Result().onReceive(c, new Intent(i).putExtra("android.content.pm.extra.STATUS_MESSAGE",
            "INSTALL_FAILED_ABORTED: Self update is blocked by unknown source package"));
        assertTrue(Update.byBrowser(c));
    }
    /** Spoken by a computer voice, with telephone sound and a hissing background: "That did not work." (pause) "I am on version three." */
    @Test public void splitsAtThePause() throws Exception {
        java.nio.file.Path dir = java.nio.file.Paths.get("src/test/sound");
        for (String name : new String[] {"clean", "noisy"}) {
            byte[] pcm = java.nio.file.Files.readAllBytes(dir.resolve(name + ".pcm"));
            java.util.List<java.util.List<int[]>> parts = Speech.parts(pcm);
            StringBuilder s = new StringBuilder(name);
            for (java.util.List<int[]> p : parts) s.append(" ").append(p.get(0)[0] / 16).append("-").append(p.get(p.size() - 1)[1] / 16);
            System.out.println("PARTS " + s);
            assertEquals(2, parts.size());
        }
        assertEquals(0, Speech.parts(new byte[32000]).size());
    }
    private static String read(String f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(f)), "UTF-8");
    }
    /** The notice and app file that build.sh just made, checked the way the A17 will. */
    @Test public void trustsOnlyOurOwnNotices() throws Exception {
        org.json.JSONObject o = new org.json.JSONObject(read("../../out/update.json"));
        String signed = read("../../build/signed.txt");
        byte[] cert = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("../../build/cert.der"));
        assertTrue(Update.genuine(signed, o.getString("sig"), cert));
        assertFalse(Update.genuine(signed.replace("A17LinkTest", "Other"), o.getString("sig"), cert));
        assertFalse(Update.genuine(signed, "", cert));
        assertEquals(o.getString("sha256"), Update.sum(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("../../out/A17LinkTest.apk"))));
        java.net.URLClassLoader app = new java.net.URLClassLoader(new java.net.URL[] {new java.io.File("../../out/A17LinkTest.apk").toURI().toURL()}, null);
        assertEquals(o.getInt("code"), Shell.code(app));
    }
    @Test public void picksTheNewestVersionThatWorks() throws Exception {
        java.io.File d = java.nio.file.Files.createTempDirectory("v").toFile();
        assertNull(Shell.pick(d, 8));
        for (int c : new int[] {7, 9, 10}) assertTrue(Shell.file(d, c).createNewFile());
        for (int i = 0; i < 3; i++) assertEquals("10.apk", Shell.pick(d, 8).getName());
        assertEquals("9.apk", Shell.pick(d, 8).getName()); // 10 never settled
        assertTrue(Shell.bad(d, 10).exists());
        assertFalse(Shell.file(d, 7).exists());
        assertNull(Shell.pick(d, 9));
    }


    // ---- A whole link, with the Nokia's side played by this test ----

    private static final class Nokia implements AutoCloseable {
        final java.io.PipedOutputStream toA17 = new java.io.PipedOutputStream();
        final java.io.PipedInputStream fromA17 = new java.io.PipedInputStream(1 << 20);
        final java.io.DataOutputStream out = new java.io.DataOutputStream(toA17);
        final java.util.List<link.Wire> got = new java.util.concurrent.CopyOnWriteArrayList<>();
        Nokia(LinkService s) throws Exception {
            java.io.PipedInputStream in = new java.io.PipedInputStream(toA17, 1 << 20);
            java.io.PipedOutputStream back = new java.io.PipedOutputStream(fromA17);
            Thread t = new Thread(new link.Session(in, back, () -> { in.close(); back.close(); }, s)::run);
            t.setDaemon(true);
            t.start();
            Thread r = new Thread(() -> {
                java.io.DataInputStream d = new java.io.DataInputStream(fromA17);
                try { while (true) got.add(link.Wire.read(d)); } catch (java.io.IOException e) { }
            });
            r.setDaemon(true);
            r.start();
            say(link.Wire.HELLO, "test phone; version 1.0.0");
        }
        void say(int type, String text) throws Exception { link.Wire.write(out, type, link.Wire.text(text)); }
        /** Waits for a message of this type and takes it. */
        String next(int type) throws Exception {
            for (int i = 0; i < 100; i++) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                for (link.Wire w : got) if (w.type == type) { got.remove(w); return w.text(); }
                Thread.sleep(30);
            }
            throw new AssertionError("nothing of type " + (char) type);
        }
        boolean has(int type) throws Exception {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(200);
            for (link.Wire w : got) if (w.type == type) return true;
            return false;
        }
        public void close() throws Exception { toA17.close(); }
    }
    private LinkService service() {
        Shadows.shadowOf((Application) RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT);
        running = Robolectric.buildService(LinkService.class).create().startCommand(0, 1);
        return running.get();
    }
    private org.robolectric.android.controller.ServiceController<LinkService> running;
    @org.junit.After public void stopService() throws Exception {
        if (running == null) return;
        running.destroy();
        // Its threads move the simulated clock along, which would hurry the next test.
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("listen") || t.getName().equals("call")) t.join(3000);
    }
    private Notification message(Context c, PendingIntent reply, String... texts) {
        Person sam = new Person.Builder().setName("Sam").build();
        Notification.MessagingStyle st = new Notification.MessagingStyle(new Person.Builder().setName("Me").build());
        for (String t : texts) st.addMessage(t.substring(1), 1000, t.startsWith("<") ? sam : null);
        return new Notification.Builder(c, "x").setSmallIcon(android.R.drawable.ic_menu_call).setContentTitle("Sam").setStyle(st)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .addAction(new Notification.Action.Builder((Icon) null, "Reply", reply).addRemoteInput(new RemoteInput.Builder("words").build()).build()).build();
    }
    private static String[] f(String s) { return link.Wire.split(s, 7); }

    @Test public void passesMessagesOnAndSendsAnswers() throws Exception {
        Application c = RuntimeEnvironment.getApplication();
        String[] answered = {null};
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) { answered[0] = RemoteInput.getResultsFromIntent(i).getString("words"); }
        }, new IntentFilter("reply"), Context.RECEIVER_NOT_EXPORTED);
        PendingIntent reply = PendingIntent.getBroadcast(c, 5, new Intent("reply").setPackage(c.getPackageName()), PendingIntent.FLAG_MUTABLE);
        LinkService s = service();
        Notes.posted(c, "k1", "com.whatsapp", 1000, message(c, reply, "<Hello \ud83d\ude00"), false);
        try (Nokia n = new Nokia(s)) {
            assertTrue(n.next(link.Wire.CONFIG).contains("On my way"));
            n.next(link.Wire.STATUS);
            String[] first = f(n.next(link.Wire.NOTE));
            assertEquals("Sam", first[1]);
            assertEquals("WhatsApp", first[2]);
            assertEquals("Hello", first[4]);
            assertEquals("1", first[5]);
            assertEquals("0", first[6]); // It was there already, so no beep.
            Notes.posted(c, "k1", "com.whatsapp", 2000, message(c, reply, "<Hello \ud83d\ude00", "<Are you there?"), true);
            String[] second = f(n.next(link.Wire.NOTE));
            assertEquals(first[0], second[0]);
            assertEquals("Hello\nAre you there?", second[4]);
            assertEquals("1", second[6]);
            n.say(link.Wire.REPLY_TO, link.Wire.fields(new String[] {first[0], "On my way"}));
            assertEquals("Sent to Sam", n.next(link.Wire.REPLY));
            assertEquals("On my way", answered[0]);
            // WhatsApp now shows the answer in the same notification. That isn't news.
            Notes.posted(c, "k1", "com.whatsapp", 3000, message(c, reply, "<Hello \ud83d\ude00", "<Are you there?", ">On my way"), true);
            assertFalse(n.has(link.Wire.NOTE));
            // Other kinds stay on the A17 until they are switched on.
            Notification other = new Notification.Builder(c, "x").setContentTitle("Sale").setContentText("Buy now").build();
            Notes.posted(c, "k2", "com.shop.app", 1000, other, true);
            assertFalse(n.has(link.Wire.NOTE));
            assertEquals("com.shop.app", Notes.apps(c).get("App"));
            Notes.on(c, "com.shop.app", true);
            Notes.posted(c, "k2", "com.shop.app", 1000, other, true);
            assertEquals("0", f(n.next(link.Wire.NOTE))[5]);
            Notes.removed("k2");
            n.next(link.Wire.NOTE_GONE);
            n.say(link.Wire.CLEAR, "");
            n.say(link.Wire.REPLY_TO, link.Wire.fields(new String[] {"999", "x"}));
            assertTrue(n.next(link.Wire.REPLY).startsWith("Not sent"));
        }
        try (Nokia n = new Nokia(s)) {
            n.next(link.Wire.CONFIG);
            assertFalse(n.has(link.Wire.NOTE)); // Cleared ones don't come back.
        }
        assertFalse(Results.report(c, 0).contains("On my way"));
        Notes.removed("k1");
    }
    @Test public void showsNokiaPhotos() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        java.io.ByteArrayOutputStream jpg = new java.io.ByteArrayOutputStream();
        Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, jpg);
        try (Nokia n = new Nokia(service())) {
            for (int i = 0; i < 2; i++) link.Wire.write(n.out, link.Wire.PHOTO,
                link.Wire.pair(link.Wire.fields(new String[] {"live", "test"}), jpg.toByteArray()));
            for (int i = 0; i < 50 && !Results.report(c, 0).contains("one picture every"); i++) Thread.sleep(50);
            assertTrue(Results.report(c, 0), Results.report(c, 0).contains("one picture every"));
            assertEquals(160, Photos.last.getWidth());
        }
    }
    @Test public void knowsWhenTheQuickWayHeardEnough() {
        java.util.List<int[]> five = java.util.List.of(new int[] {0, 5 * Speech.RATE});
        assertTrue(Speech.enough("this is a test of the voice", five));
        assertFalse(Speech.enough("this is", five));
        assertFalse(Speech.enough("No words were heard", five));
    }

    // ---- Weather and calendar ----

    private static org.json.JSONObject forecast(int code, String wetHours) throws Exception {
        StringBuilder t = new StringBuilder(), r = new StringBuilder();
        for (int h = 0; h < 24; h++) {
            t.append(h == 0 ? "" : ",").append(String.format("\"2026-12-26T%02d:00\"", h));
            r.append(h == 0 ? "" : ",").append((" " + wetHours + " ").contains(" " + h + " ") ? "0.6" : "0.0");
        }
        return new org.json.JSONObject("{\"current\":{\"time\":\"2026-12-26T10:30\",\"temperature_2m\":-0.4,\"weather_code\":" + code + ",\"is_day\":1},"
            + "\"hourly\":{\"time\":[" + t + "],\"precipitation\":[" + r + "]},\"daily\":{\"time\":[\"2026-12-26\",\"2026-12-27\"],\"weather_code\":[61,73],"
            + "\"temperature_2m_max\":[8.4,2.5],\"temperature_2m_min\":[1.2,-3.6],\"precipitation_probability_max\":[80,null]}}");
    }
    private static String words(int code, String wet) throws Exception {
        return link.Wire.split(Weather.read(forecast(code, wet), "York", new java.util.Date()), 6)[5];
    }
    @Test public void readsTheForecast() throws Exception {
        String[] f = link.Wire.split(Weather.read(forecast(3, ""), "York", new java.util.Date()), 6);
        assertEquals("York", f[0]);
        assertEquals("0", f[3]);
        assertEquals("3", f[4]);
        assertArrayEquals(new String[] {"20261226", "Sat 26 Dec", "5", "8", "1", "80", "20261227", "Sun 27 Dec", "6", "3", "-4", ""},
            java.util.Arrays.copyOfRange(f, 6, f.length));
        assertEquals("Cloudy", words(3, ""));
        assertEquals("Cloudy, rain from 14:00", words(3, "15 16"));
        assertEquals("Rain until 12:00", words(61, "10 11 12"));
        assertEquals("Drizzle", words(51, "11 12 13 14 15 16 17 18 19 20 21 22 23"));
        assertEquals("Snow until 13:00", words(73, "11 12 13"));
    }
    @Test public void fetchesTheWeatherOnce() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        assertTrue(Weather.forNokia(c).contains("Choose your town"));
        int[] calls = {0};
        com.sun.net.httpserver.HttpServer s = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            calls[0]++;
            String a;
            try {
                a = x.getRequestURI().getPath().equals("/towns") ? "{\"results\":[{\"name\":\"York\",\"latitude\":53.9,\"longitude\":-1.08,\"country\":\"United Kingdom\",\"admin1\":\"England\"}]}"
                    : forecast(3, "").toString();
            } catch (Exception e) { throw new java.io.IOException(e); }
            byte[] b = a.getBytes("UTF-8");
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        s.start();
        String at = "http://127.0.0.1:" + s.getAddress().getPort();
        Weather.towns = at + "/towns";
        Weather.forecast = at + "/forecast";
        try {
            Weather.Town t = Weather.search("york").get(0);
            assertEquals("England, United Kingdom", t.where);
            Weather.town(c, t);
            String one = Weather.forNokia(c);
            assertTrue(one, one.startsWith("York"));
            assertEquals(one, Weather.forNokia(c));
            assertEquals(2, calls[0]);
        } finally { s.stop(0); }
        c.getSharedPreferences("weather", 0).edit().putLong("at", 0).apply();
        assertTrue(Weather.forNokia(c).startsWith("York")); // Offline, the last one is better than nothing.
    }

    /** Stands in for the A17's calendar. Hands out these rows whatever is asked. */
    public static class Events extends ContentProvider {
        static Object[][] rows = {};
        @Override public boolean onCreate() { return true; }
        @Override public android.database.Cursor query(android.net.Uri u, String[] want, String where, String[] args, String order) {
            android.database.MatrixCursor m = new android.database.MatrixCursor(want);
            for (Object[] r : rows) m.addRow(r);
            return m;
        }
        @Override public String getType(android.net.Uri u) { return null; }
        @Override public android.net.Uri insert(android.net.Uri u, ContentValues v) { return null; }
        @Override public int delete(android.net.Uri u, String w, String[] a) { return 0; }
        @Override public int update(android.net.Uri u, ContentValues v, String w, String[] a) { return 0; }
    }
    @Test public void readsTheCalendar() throws Exception {
        Application c = RuntimeEnvironment.getApplication();
        assertTrue(Agenda.forNokia(c).contains("Allow the calendar"));
        Shadows.shadowOf(c).grantPermissions(android.Manifest.permission.READ_CALENDAR);
        Robolectric.setupContentProvider(Events.class, "com.android.calendar");
        java.time.ZoneId z = java.time.ZoneId.systemDefault();
        java.time.LocalDate today = java.time.LocalDate.now();
        long hour = 3600000, now = System.currentTimeMillis();
        long midnight = today.atStartOfDay(z).toInstant().toEpochMilli(), utc = today.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
        long next = today.plusDays(2).atTime(9, 5).atZone(z).toInstant().toEpochMilli();
        Events.rows = new Object[][] {
            {utc - 24 * hour, utc, 1, "Yesterday", null, 0},
            {utc, utc + 24 * hour, 1, "Mum's birthday \ud83c\udf82", null, 0},
            {midnight - 5 * hour, midnight - hour, 0, "Over", null, 0},
            {midnight - 5 * hour, now + hour, 0, "Night shift", null, 0},
            {next, next + hour, 0, "Declined", null, 2},
            {next, next + hour, 0, "Dentist", "High Street 4\nYork", 1}};
        String[] f = link.Wire.split(Agenda.forNokia(c), 3);
        assertEquals("1", f[0]);
        assertEquals(3 + 3 * 7, f.length);
        assertEquals("All day Mum's birthday", f[5] + " " + f[6]);
        assertEquals(f[1] + "0000 " + f[1] + "2359", f[8] + " " + f[9]);
        assertTrue(f[12].startsWith("Until"));
        assertEquals(f[1], f[10]); // Something that began yesterday counts as today, but keeps its real start.
        assertEquals(today.minusDays(1).toString().replace("-", "") + "1900", f[15]);
        assertEquals("09:05 Dentist High Street 4 York", f[19] + " " + f[20] + " " + f[21]);
        String day = today.plusDays(2).toString().replace("-", "");
        assertEquals(day + " " + day + "0905 " + day + "1005", f[17] + " " + f[22] + " " + f[23]);
    }

    // ---- Day plan ----

    private static String told(String typed) {
        StringBuilder b = new StringBuilder();
        for (String[] p : Plan.parts(typed)) b.append(p[0]).append('-').append(p[1]).append(' ').append(p[2]).append('|');
        return b.toString();
    }
    @Test public void readsATimetable() {
        assertEquals("0700-0900 Breakfast|0900-1230 Work|1800- Gym|", told("9-12.30 Work\n07:00 Breakfast\n\n6pm Gym"));
        assertEquals("0000-0100 Late|1200-1300 Lunch 2 go|2200-0600 Sleep|", told("12am to 1am Late\n12pm\u20131pm Lunch 2 go\n22:00 - 06:00 Sleep"));
        assertEquals("", told("Work\n25:00 Never\n9:75 Never\n13pm Never\n10:00"));
        assertEquals(2, Plan.lines("Work\n\n9 Run\n"));
    }
    @Test public void joinsTheTimetableAndTheCalendar() {
        Application c = RuntimeEnvironment.getApplication();
        assertTrue(Plan.forNokia(c).contains("Type your timetable"));
        Shadows.shadowOf(c).grantPermissions(android.Manifest.permission.READ_CALENDAR);
        Robolectric.setupContentProvider(Events.class, "com.android.calendar");
        java.time.ZoneId z = java.time.ZoneId.systemDefault();
        java.time.LocalDate today = java.time.LocalDate.now();
        long minute = 60000, hour = 60 * minute, midnight = today.atStartOfDay(z).toInstant().toEpochMilli();
        long utc = today.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
        Events.rows = new Object[][] {
            {midnight - hour, midnight, 0, "Until midnight", null, 0},
            {midnight, midnight + minute, 0, "Early", null, 0},
            {utc, utc + 24 * hour, 1, "Birthday", null, 0},
            {midnight + 23 * hour, midnight + 25 * hour, 0, "Party", "Town", 0}};
        for (int i = 1; i <= 7; i++) Plan.day(c, i, "22:00-06:00 Sleep\n09:00 Work\n17:00 Rest");
        String[] f = link.Wire.split(Plan.forNokia(c), 1);
        StringBuilder b = new StringBuilder();
        String day = today.toString().replace("-", ""), then = today.plusDays(1).toString().replace("-", "");
        for (int i = 1; i < f.length; i += 6) if (f[i].equals(day)) b.append(f[i + 1] + "-" + f[i + 2] + " " + f[i + 3] + f[i + 5] + "|");
        assertEquals("- Birthday1|0000-0600 Sleep|0000-0001 Early1|0900-1700 Work|1700-2200 Rest|2200-2400 Sleep|2300-2400 Party1|", b.toString());
        b.setLength(0);
        for (int i = 1; i < f.length; i += 6) if (f[i].equals(then)) b.append(f[i + 1] + "-" + f[i + 2] + " " + f[i + 3] + "|");
        assertTrue(b.toString(), b.toString().startsWith("0000-0600 Sleep|0000-0100 Party|0900"));
    }

    @Test public void writesEventsForTheNokia() throws Exception {
        Application c = RuntimeEnvironment.getApplication();
        String[] gym = {"20261227", "Sun 27 Dec", "18:00", "Gym", "", "202612271800", "202612271930"};
        String[] party = {"20261228", "Mon 28 Dec", "All day", "Caf\u00e9; a=b", "Town", "202612280000", "202612282359"};
        String t = EventFile.text(java.util.Arrays.asList(gym, party));
        assertTrue(t, t.contains("CATEGORIES:MEETING\r\nSUMMARY;ENCODING=QUOTED-PRINTABLE;CHARSET=UTF-8:Gym\r\nDTSTART:20261227T180000\r\nDTEND:20261227T193000\r\nEND:VEVENT"));
        assertTrue(t, t.replace("=\r\n", "").contains("Caf=C3=A9=3B a=3Db\r\nLOCATION;"));
        assertEquals(3, t.split("BEGIN:VEVENT").length);
        gym[3] = "A long name that goes on, and on, and on, and on, and on, until it no longer fits on one line";
        t = EventFile.text(java.util.Arrays.<String[]>asList(gym));
        for (String l : t.split("\r\n")) assertTrue(l, l.length() < 77);
        assertTrue(t.replace("=\r\n", "").contains(gym[3]));
        assertFalse(EventFile.sent(c, gym));
        EventFile.sent(c, java.util.Arrays.<String[]>asList(gym), java.util.Arrays.asList(gym, party));
        assertTrue(EventFile.sent(c, gym));
        assertFalse(EventFile.sent(c, party));
        EventFile.write(c, java.util.Arrays.<String[]>asList(party));
        assertEquals("text/x-vcalendar", new NokiaFile().getType(NokiaFile.EVENTS));
        assertTrue(NokiaFile.events(c).length() > 100);
    }

    @Test public void forgetsWhatClaudeNeeded() throws Exception {
        Application c = RuntimeEnvironment.getApplication();
        Setup.replies(c, "Yes\nNo");
        c.getSharedPreferences("setup", 0).edit().putString("claude", "a key").putString("name1", "Garden").putInt("model", 1).commit();
        java.io.File talk = new java.io.File(c.getFilesDir(), "talk-1.json"), other = new java.io.File(c.getFilesDir(), "other");
        assertTrue(talk.createNewFile() && other.createNewFile());
        Setup.forgetClaude(c);
        assertEquals("[replies]", c.getSharedPreferences("setup", 0).getAll().keySet().toString());
        assertFalse(talk.exists());
        assertTrue(other.exists());
        String[] f = link.Wire.split(Setup.forNokia(c), 20);
        assertEquals("Yes", f[18]);
        assertEquals("", f[0]);
    }

    @Test public void setsTheFakeCall() throws Exception {
        LinkService s = Robolectric.buildService(LinkService.class).get();
        LinkService.live = s;
        s.timer(300);
        assertTrue(LinkService.timerLeft() > 295 && LinkService.timerLeft() <= 300);
        assertFalse(LinkService.timerKept());
        ((link.Session.Host) s).timer("290");
        assertTrue(LinkService.timerKept());
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        java.lang.reflect.Method go = MainActivity.class.getDeclaredMethod("go", String.class);
        go.setAccessible(true);
        go.invoke(a, "Fake call");
        settle();
        draw(a, "fake-running");
        assertTrue(words(page(a)), words(page(a)).contains("Fake call in 4:"));
        s.timer(0);
        assertEquals(-1, LinkService.timerLeft());
        settle();
        draw(a, "fake-page");
        assertTrue(words(page(a)), words(page(a)).contains("Who is calling"));
        LinkService.live = null;
        android.content.SharedPreferences p = a.getSharedPreferences("nokia", 0);
        p.edit().putString("version", "1.7.0").commit();
        set(s, "timerTold", true);
        ((link.Session.Host) s).timer("5");
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(8));
        assertEquals(-1, LinkService.timerLeft());
        assertTrue(LinkService.knowsTimer(a) && !LinkService.knowsCallAgain(a));
        p.edit().putString("version", "1.7.1").commit();
        assertTrue(LinkService.knowsCallAgain(a));
        p.edit().putString("version", "1.5.1").commit();
        assertFalse(LinkService.knowsTimer(a));
        Setup.callsAgain(a, true);
        MainActivity h = Robolectric.buildActivity(MainActivity.class).setup().get();
        settle();
        draw(h, "fake-home");
        assertTrue(words(page(h)), words(page(h)).startsWith("A17 Link|Fake call in|"));
        Setup.callsAgain(a, false);
    }

    @Test public void cutsASoundToSize() throws Exception {
        byte[] b = new byte[600000];
        b[0] = 'I'; b[1] = 'D'; b[2] = '3'; b[8] = 2; // A label of 256 bytes
        b[266] = (byte) 255; b[267] = (byte) 251;
        Sound s = Sound.read(new java.io.ByteArrayInputStream(b));
        assertEquals("audio/mpeg", s.kind);
        assertEquals(Sound.MOST, s.file.length);
        assertEquals((byte) 251, s.file[1]);
        assertNull(Sound.read(new java.io.ByteArrayInputStream("not a sound at all".getBytes())));
    }
}
