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
                if (l.equals("setup")) { String[] x = new String[24]; java.util.Arrays.fill(x, "");
                    String[] names = {"Garden", "0", "Bücher", "1", "Workshop", "2", "Recipes", "6"}; System.arraycopy(names, 0, x, 0, names.length);
                    String[] r = {"OK", "Yes", "No", "On my way", "Call you later", "Can't talk now"}; System.arraycopy(r, 0, x, 18, 6);
                    s.send(Wire.CONFIG, Wire.fields(x)); s.send(Wire.STATUS, "82"); }
                if (l.startsWith("note ")) { String[] x = l.substring(5).split("\\|"); s.send(Wire.NOTE, Wire.fields(x)); }
                if (l.startsWith("gone ")) s.send(Wire.NOTE_GONE, l.substring(5));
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
            String f(String... x) { return Wire.fields(x); }
            public void talk(int k, String kind, byte[] b) { voiceCheck(k, kind, b);
                s.send(Wire.HEARD, f("" + k, "What's a quick dinner with eggs and spinach?"));
                try { Thread.sleep(1500); } catch (InterruptedException e) { }
                s.send(Wire.SAID, f("" + k, "Try a spinach omelette. Soften a handful of spinach in butter for a minute, pour in three beaten eggs, and fold it when the edges set. It takes about five minutes. Add feta if you have some. Would you like it for two people? Then use six eggs and a bigger pan, and keep the heat low so the bottom doesn't burn. A little grated cheese on top is good too, and toast or a tomato salad goes well with it. If you have no butter, use a spoon of oil. This is the last line.")); }
            void voiceCheck(int k, String kind, byte[] b) { int bad = 0; for (int j = 0; j < b.length; j++) if (b[j] != (byte) (j * 7)) bad++;
                log("TALK " + k + " " + kind + " " + b.length + " bytes, wrong " + bad); }
            public void ask(int k, String q) { log("ASK " + k + " " + q); s.send(Wire.TROUBLE, f("" + k, "Add your Claude key in the A17 app first.")); }
            public void newTalk(int k) { log("NEW " + k); }
            public void stopTalk() { log("STOP TALK"); }
            public void readAloud(int k) { log("READ " + k); s.sound("audio/amr", new byte[2000]); }
            public void replyTo(int n, String t) { log("REPLY TO " + n + " " + t); s.send(Wire.REPLY, "Sent to Sam"); }
            public void clearMessages() { log("CLEAR"); }
            public void photo(boolean l, String how, byte[] b) { log("PHOTO " + (l ? "live " : "") + b.length + " " + how); }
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
