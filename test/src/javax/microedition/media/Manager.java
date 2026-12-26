package javax.microedition.media;

import java.io.*;
import java.lang.reflect.*;

/** Stand-in for the phone's sound system. "Records" bytes that the other side can check. */
public final class Manager {
    public static final String TONE_DEVICE_LOCATOR = "device://tone";
    static OutputStream to;
    public static void playTone(int n, int d, int v) { System.out.println("NOKIA beeps"); }
    public static Player createPlayer(final String where) throws MediaException {
        System.out.println("NOKIA player " + where);
        if (where.equals("capture://audio?encoding=amr")) throw new MediaException("not this way");
        final InvocationHandler control = new InvocationHandler() {
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                if (m.getName().equals("setRecordStream")) to = (OutputStream) a[0];
                if (m.getName().equals("commit")) { byte[] b = new byte[16000]; for (int i = 0; i < b.length; i++) b[i] = (byte) (i * 7); to.write(b); }
                if (m.getName().equals("getContentType")) return "audio/amr";
                return null;
            }
        };
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[] {Player.class}, new InvocationHandler() {
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                if (m.getName().equals("getControl")) {
                    Class c = Class.forName("javax.microedition.media.control." + a[0]);
                    return Proxy.newProxyInstance(c.getClassLoader(), new Class[] {c}, control);
                }
                System.out.println("NOKIA player." + m.getName());
                return null;
            }
        });
    }
}
