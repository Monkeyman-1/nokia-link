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
                if (l.equals("news")) {
                    java.text.SimpleDateFormat d = new java.text.SimpleDateFormat("yyyyMMdd"), nm = new java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.UK);
                    java.util.List<String> w = new java.util.ArrayList<>(), c = new java.util.ArrayList<>(); long day = 24 * 3600000L, now = System.currentTimeMillis();
                    String t = d.format(new java.util.Date(now));
                    w.addAll(java.util.Arrays.asList("York", t, "10:35", "-8", "2", "Some cloud, rain from 14:00"));
                    int[] k = {5, 3, 0, 6, 7, 4};
                    for (int i = 0; i < 6; i++) { java.util.Date x = new java.util.Date(now + i * day); w.addAll(java.util.Arrays.asList(d.format(x), nm.format(x), "" + k[i], "" + (9 - i), "" + (1 - i), "" + i * 15)); }
                    c.addAll(java.util.Arrays.asList("1", t, "10:35"));
                    String[][] e = {{"0", "12:30", "Dentist", "High Street 4"}, {"0", "18:00", "Gym", ""}, {"1", "All day", "Mum's birthday", ""}, {"4", "09:00", "Train to London", "Platform 3"}};
                    for (String[] x : e) { java.util.Date y = new java.util.Date(now + Integer.parseInt(x[0]) * day); String b = d.format(y), t0 = x[1].startsWith("All") ? "0000" : x[1].replace(":", ""); c.addAll(java.util.Arrays.asList(b, nm.format(y), x[1], x[2], x[3], b + t0, b + (t0.equals("0000") ? "2359" : t0))); }
                    s.send(Wire.WEATHER, Wire.fields(w.toArray(new String[0]))); java.util.List<String> p = new java.util.ArrayList<>(java.util.Arrays.asList("1"));
                    String[][] q = {{"0", "", "", "Bin day", "", "1"}, {"0", "0000", "0700", "Sleep", "", ""}, {"0", "0700", "0900", "Breakfast", "", ""}, {"0", "0900", "1230", "Work on the garden shed", "Home", ""},
                        {"0", "1230", "1300", "Dentist", "High Street 4", "1"}, {"0", "1300", "1800", "Work", "", ""}, {"0", "1800", "1930", "Gym", "", "1"}, {"0", "2230", "", "Bed", "", ""}, {"1", "1000", "1100", "Shopping", "", ""}};
                    for (String[] x : q) { x[0] = d.format(new java.util.Date(now + Integer.parseInt(x[0]) * day)); p.addAll(java.util.Arrays.asList(x)); }
                    s.send(Wire.PLAN, Wire.fields(p.toArray(new String[0]))); s.send(Wire.CALENDAR, Wire.fields(c.toArray(new String[0])));
                }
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
            public void report(String s) { log("REPORT " + s); }
            public void refresh(String what) { log("REFRESH " + what); }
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
