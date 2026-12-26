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
    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") public void pageDraws() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        View v = a.getWindow().getDecorView();
        View page = ((ViewGroup) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
        page.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), 0);
        page.layout(0, 0, 768, page.getMeasuredHeight());
        Bitmap b = Bitmap.createBitmap(768, page.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b); c.drawColor(0xff020b24); page.draw(c);
        try (java.io.FileOutputStream f = new java.io.FileOutputStream("/tmp/a17.png")) { b.compress(Bitmap.CompressFormat.PNG, 100, f); }
        // Every button can be pressed without crashing, before anything is set up.
        press((ViewGroup) page);
    }
    private void press(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i) instanceof android.widget.Button b
            && !b.getText().toString().startsWith("Stop")) { System.out.println("press " + b.getText()); b.performClick(); }
    }
    private PendingIntent pi(String s) { return PendingIntent.getBroadcast(RuntimeEnvironment.getApplication(), s.hashCode(), new Intent(s), PendingIntent.FLAG_IMMUTABLE); }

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
}
