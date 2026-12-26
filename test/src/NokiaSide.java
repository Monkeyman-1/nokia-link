import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import javax.microedition.lcdui.*;

/** Runs the finished Nokia jar in an emulator. Commands: key N, shot NAME, wait MS. */
public class NokiaSide {
    public static void main(String[] a) throws Exception {
        // Pretend the two phones were paired in their Bluetooth settings.
        Class help = Class.forName("com.intel.bluetooth.RemoteDeviceHelper");
        for (Method m : help.getDeclaredMethods()) if (m.getName().equals("createRemoteDevice") && m.getParameterTypes().length == 4) {
            m.setAccessible(true);
            javax.bluetooth.LocalDevice.getLocalDevice();
            Method stack = Class.forName("com.intel.bluetooth.BlueCoveImpl").getMethod("getBluetoothStack");
            stack.setAccessible(true);
            Object impl = Class.forName("com.intel.bluetooth.BlueCoveImpl").getMethod("instance").invoke(null);
            m.invoke(null, stack.invoke(impl), 0x0B1000000000L, "A17", true);
        }
        org.microemu.app.Main.main(new String[] {"--resizableDevice", "240", "320", "link.App"});
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        for (String l; (l = in.readLine()) != null; ) {
            String[] p = l.split(" ");
            if (p[0].equals("wait")) { Thread.sleep(Long.parseLong(p[1])); continue; }
            if (p[0].equals("quit")) System.exit(0);
            Displayable d = null;
            for (int i = 0; i < 50 && d == null; i++) {
                javax.microedition.midlet.MIDlet m = org.microemu.MIDletBridge.getCurrentMIDlet();
                if (m != null) d = Display.getDisplay(m).getCurrent();
                if (d == null) Thread.sleep(200);
            }
            System.out.println("NOKIA: " + l + " on " + (d == null ? "nothing" : d.getClass().getName()));
            if (d == null) continue;
            if (p[0].equals("red")) { // What the phone does with the app when the red key is pressed.
                Object m = org.microemu.MIDletBridge.getCurrentMIDlet();
                call(m, "destroyApp", new Class[] {boolean.class}, true);
                continue;
            }
            if (p[0].equals("type")) { // Fills in the phone's own text screen and presses Send.
                ((TextBox) d).setString(l.substring(5));
                Object m = org.microemu.MIDletBridge.getCurrentMIDlet();
                Object screen = field(field(m, "phone"), "screen");
                call(screen, "commandAction", new Class[] {Command.class, Displayable.class}, field(screen, "send"), d);
                continue;
            }
            if (p[0].equals("key")) call(d, "keyPressed", new Class[] {int.class}, Integer.parseInt(p[1]));
            if (p[0].equals("shot")) {
                Image im = Image.createImage(240, 320);
                call(d, "paint", new Class[] {Graphics.class}, im.getGraphics());
                int[] rgb = new int[240 * 320];
                im.getRGB(rgb, 0, 240, 0, 0, 240, 320);
                BufferedImage b = new BufferedImage(240, 320, BufferedImage.TYPE_INT_RGB);
                b.setRGB(0, 0, 240, 320, rgb, 0, 240);
                javax.imageio.ImageIO.write(b, "png", new File("test/out/" + p[1] + ".png"));
            }
        }
    }
    static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }
    static void call(Object o, String name, Class[] t, Object... v) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name, t);
        m.setAccessible(true);
        m.invoke(o, v);
    }
}
