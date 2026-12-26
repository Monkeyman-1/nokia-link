package link;

import java.io.*;
import java.net.*;
import java.util.*;

/** Swaps the Nokia app on a pretend phone that behaves in each way a real one might. */
public class SwapCheck {
    enum Way { OVERWRITES, RENAMES, REFUSES, IGNORES, HIDDEN, DAMAGES }

    /** A phone: folder path to files. */
    static class Phone extends Thread {
        final Map<String, Map<String, byte[]>> disk = new TreeMap<>();
        final Way way;
        final Socket s;
        String at = "";
        String putting;
        ByteArrayOutputStream coming;
        byte[] going;

        Phone(Way way, Socket s) { this.way = way; this.s = s; }

        static int u(byte[] b, int i) { return (b[i] & 255) << 8 | b[i + 1] & 255; }

        @Override public void run() {
            try (DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream out = s.getOutputStream()) {
                while (true) {
                    int op = in.read();
                    if (op < 0) return;
                    byte[] b = new byte[in.readUnsignedShort() - 3];
                    in.readFully(b);
                    check(b.length + 3 <= 600 || op == 0x80, "packet over the phone's limit: " + b.length);
                    if (op == 0x80) {
                        reply(out, 0xA0, new byte[] {0x10, 0, 600 >> 8, (byte) 600, (byte) 0xCB, 0, 0, 0, 7});
                        continue;
                    }
                    Map<Integer, byte[]> h = new HashMap<>();
                    int i = op == 0x85 ? 2 : 0;
                    check((b[i] & 255) == 0xCB, "connection id must come first");
                    while (i < b.length) {
                        int id = b[i] & 255, n = id < 0x80 ? u(b, i + 1) : 5, from = id < 0x80 ? i + 3 : i + 1;
                        h.put(id, Arrays.copyOfRange(b, from, i + n));
                        i += n;
                    }
                    String name = h.containsKey(1) ? new String(h.get(1), "UTF-16BE").replace("\0", "") : null;
                    if (op == 0x85) {
                        String to = name.isEmpty() ? "" : at + "/" + name;
                        if (disk.containsKey(to)) { at = to; reply(out, 0xA0); } else reply(out, 0xC4);
                    } else if (op == 0x83) {
                        if (h.containsKey(0x42)) going = listing().getBytes("UTF-8");
                        else if (name != null) going = disk.get(at).get(name);
                        if (going == null) { reply(out, 0xC4); continue; }
                        int n = Math.min(500, going.length);
                        boolean last = n == going.length;
                        ByteArrayOutputStream o = new ByteArrayOutputStream();
                        o.write(last ? 0x49 : 0x48); o.write((n + 3) >> 8); o.write(n + 3); o.write(going, 0, n);
                        going = last ? null : Arrays.copyOfRange(going, n, going.length);
                        reply(out, last ? 0xA0 : 0x90, o.toByteArray());
                    } else {
                        if (name != null) { putting = name; coming = new ByteArrayOutputStream(); }
                        boolean body = h.containsKey(0x48) || h.containsKey(0x49);
                        if (body) coming.write(h.getOrDefault(0x48, h.get(0x49)));
                        if (op == 0x02) { reply(out, way == Way.REFUSES ? 0xC3 : 0x90); continue; }
                        Map<String, byte[]> dir = disk.get(at);
                        if (!body) { check(putting.startsWith("A17LinkTest"), "deleted " + putting); dir.remove(putting); }
                        else if (way == Way.OVERWRITES || way == Way.HIDDEN) dir.put(putting, coming.toByteArray());
                        else if (way == Way.RENAMES) dir.put("A17LinkTest(9).jar", coming.toByteArray());
                        else if (way == Way.DAMAGES) dir.put("A17LinkTest(9).jar", new byte[10]);
                        reply(out, 0xA0);
                    }
                }
            } catch (IOException e) {
                // The other side has gone.
            }
        }

        String listing() {
            StringBuilder x = new StringBuilder("<?xml version=\"1.0\"?><folder-listing version=\"1.0\"><parent-folder/>");
            for (String d : disk.keySet()) {
                if (!d.equals(at) && d.startsWith(at + "/") && d.indexOf('/', at.length() + 1) < 0) {
                    x.append("<folder name=\"").append(d.substring(at.length() + 1).replace("&", "&amp;")).append("\"/>");
                }
            }
            for (String f : disk.get(at).keySet()) if (way != Way.HIDDEN) x.append("<file size=\"1\" name=\"").append(f).append("\" />");
            return x + "</folder-listing>";
        }

        static void reply(OutputStream out, int code, byte... b) throws IOException {
            ByteArrayOutputStream all = new ByteArrayOutputStream(); // One write, or the computer waits between them.
            all.write(code); all.write((b.length + 3) >> 8); all.write(b.length + 3); all.write(b);
            out.write(all.toByteArray());
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) { System.out.println("FAILED: " + what); System.exit(1); }
    }

    public static void main(String[] a) throws Exception {
        byte[] app = new byte[120000], old = new byte[90000], mine = {1, 2, 3};
        new Random(1).nextBytes(app);
        for (Way way : Way.values()) {
            try (ServerSocket door = new ServerSocket(0); Socket c = new Socket("localhost", door.getLocalPort())) {
                Phone p = new Phone(way, door.accept());
                for (String d : new String[] {"", "/Images", "/Tom & Jerry", "/Applications", "/Applications/Games", "/Applications/Collection"}) p.disk.put(d, new TreeMap<>());
                Map<String, byte[]> games = p.disk.get("/Applications/Games"), other = p.disk.get("/Applications/Collection");
                games.put("A17LinkTest.jar", old);
                games.put("A17LinkTest(1).jar", old);
                other.put("A17LinkTest.jar", old);
                games.put("Snake.jar", mine);
                p.disk.get("/Images").put("A17LinkTest holiday.jpg", mine);
                p.start();
                Swap s = new Swap(new Obex(c.getInputStream(), c.getOutputStream()));
                boolean done = s.run(app);
                int copies = 0, good = 0;
                for (Map<String, byte[]> d : p.disk.values()) for (Map.Entry<String, byte[]> f : d.entrySet()) {
                    if (f.getKey().matches("A17LinkTest.*jar")) { copies++; if (Arrays.equals(f.getValue(), app)) good++; }
                }
                check(games.get("Snake.jar") == mine && p.disk.get("/Images").size() == 1, way + ": touched another file");
                if (way == Way.OVERWRITES || way == Way.RENAMES) check(done && copies == 1 && good == 1, way + ": " + done + " " + copies + " " + good + " " + s.said);
                else check(!done && copies == 3 && games.get("A17LinkTest.jar") == old && games.get("A17LinkTest(1).jar") == old && other.size() == 1, way + " must leave the old app: " + s.said);
                check(s.folders.toString().contains("Tom & Jerry"), "folder names " + s.folders);
            }
        }
        System.out.println("Swap OK");
    }
}
