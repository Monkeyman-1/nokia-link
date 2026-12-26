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
        assertArrayEquals(new Object[] {yes, no}, Calls.buttons(n));
    }
    @Test public void findsPlainButtons() {
        Context c = RuntimeEnvironment.getApplication();
        PendingIntent yes = pi("yes"), no = pi("no");
        Notification n = new Notification.Builder(c, "x").addAction(new Notification.Action.Builder((Icon) null, "Decline", no).build())
            .addAction(new Notification.Action.Builder((Icon) null, "Answer", yes).build()).build();
        assertArrayEquals(new Object[] {yes, no}, Calls.buttons(n));
        n = new Notification.Builder(c, "x").addAction(new Notification.Action.Builder((Icon) null, "Hang up", no).build()).build();
        assertNull(Calls.buttons(n)[0]);
    }
    @Test public void pressesTheButton() throws Exception {
        assertEquals("No WhatsApp call to answer", Calls.press(RuntimeEnvironment.getApplication(), true));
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
        String j = "{\"code\": 4, \"name\": \"0.4.0\", \"file\": \"A17LinkTest.apk\", \"sha256\": \"" + SUM + "\"}";
        assertEquals("https://x/A17LinkTest.apk", Update.newer(j, "https://x/", 3).url);
        assertNull(Update.newer(j, "https://x/", 4));
        assertNull(Update.newer(j, "https://x/", 5));
    }
    @Test public void refusesOddNotices() {
        for (String j : new String[] {"", "[]", "{\"code\": 4}",
            "{\"code\": 4, \"name\": \"x\", \"file\": \"../../evil.apk\", \"sha256\": \"" + SUM + "\"}",
            "{\"code\": 4, \"name\": \"x\", \"file\": \"a.apk\", \"sha256\": \"no\"}"}) {
            assertThrows(j, java.io.IOException.class, () -> Update.newer(j, "https://x/", 3));
        }
    }
    @Test public void checksum() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Update.sum("abc".getBytes()));
    }
}
