import java.io.*;
import javax.bluetooth.*;
import javax.microedition.io.*;
import link.*;

/** Plays the A17 on this computer: the real Session code over an emulated Bluetooth radio. */
public class A17Side {
    static volatile Session s;
    static void log(String x) { System.out.println(System.currentTimeMillis() / 1000 % 1000 + " A17: " + x); }
    public static void main(String[] a) throws Exception {
        LocalDevice.getLocalDevice().setDiscoverable(DiscoveryAgent.GIAC);
        log("address " + LocalDevice.getLocalDevice().getBluetoothAddress());
        StreamConnectionNotifier n = (StreamConnectionNotifier) Connector.open("btspp://localhost:" + Wire.UUID + ";name=A17 Link test");
        new Thread(() -> {
            BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
            try { for (String l; (l = in.readLine()) != null; ) {
                if (l.equals("msg")) s.message("Jürgen", "Can you pick up some milk on the way home please? Käse too.");
                if (l.equals("call")) s.send(Wire.CALL, "Sam");
                if (l.equals("incall")) s.send(Wire.IN_CALL, "Sam");
                if (l.equals("callend")) s.send(Wire.CALL_END, "");
                if (l.equals("drop")) s.close();
                if (l.equals("mute")) out2.muted = true;
                if (l.equals("quit")) System.exit(0);
            } } catch (Exception e) { e.printStackTrace(); }
        }).start();
        if (a.length > 0) { // Second route: this side calls the Nokia, and never answers it.
            n.close();
            while (s == null) {
                Thread.sleep(3000);
                try { open((StreamConnection) Connector.open("btspp://0B1000000001:1")); break; }
                catch (IOException e) { log("call failed " + e.getMessage()); }
            }
            return;
        }
        while (true) open(n.acceptAndOpen());
    }
    static void open(StreamConnection c) throws IOException {
        InputStream i = c.openInputStream();
        Muted o = new Muted(c.openOutputStream());
        Closeable all = () -> { i.close(); o.close(); c.close(); };
        new Thread(new Session(i, o, all, new Session.Host() {
            public void linked(Session n, String t) { Session old = s; s = n; out2 = o; if (old != null) old.close(); log("linked " + t); }
            public void answer() { log("ANSWER"); s.send(Wire.REPLY, "Answer was pressed. Talk on the A17"); }
            public void decline() { log("DECLINE"); }
            public void hangUp() { log("HANG UP"); s.send(Wire.CALL_END, ""); }
            public void find(boolean r) { log("FIND " + r); }
            public void voice(String k, byte[] b) {
                int bad = 0; for (int j = 0; j < b.length; j++) if (b[j] != (byte) (j * 7)) bad++;
                log("VOICE " + k + " " + b.length + " bytes, wrong " + bad); s.send(Wire.REPLY, "What can I cook with eggs"); }
            public void ended(Session n, long ms) { log("ended after " + ms / 1000 + "s"); }
        })::run).start();
    }
    static volatile Muted out2;
    /** A link that looks open but carries nothing back, as happens at the edge of range. */
    static class Muted extends FilterOutputStream {
        volatile boolean muted;
        Muted(OutputStream o) { super(o); }
        public void write(int b) throws IOException { if (!muted) out.write(b); }
    }
}
