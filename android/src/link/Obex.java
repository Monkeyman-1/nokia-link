package link;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bluetooth file transfer (OBEX FTP), as much of it as swapping one file needs. Has no Android in it. */
public final class Obex {
    /** The phone understood and said no. */
    public static final class Refused extends IOException {
        public final int code;
        Refused(String what, int code) {
            super(what + " was refused (0x" + Integer.toHexString(code) + ")");
            this.code = code;
        }
    }

    public static final class Item {
        public final String name;
        public final boolean folder;
        Item(String name, boolean folder) {
            this.name = name;
            this.folder = folder;
        }
    }

    private static final byte[] BROWSE = {(byte) 0xF9, (byte) 0xEC, 0x7B, (byte) 0xC4, (byte) 0x95, 0x3C, 0x11, (byte) 0xD2,
        (byte) 0x98, 0x4E, 0x52, 0x54, 0x00, (byte) 0xDC, (byte) 0x9E, 0x09};
    private static final int CONNECT = 0x80, PUT = 0x02, GET = 0x83, SETPATH = 0x85, FINAL = 0x80;
    private static final int OK = 0xA0, CREATED = 0xA1, CONTINUE = 0x90;
    private static final int NAME = 0x01, TYPE = 0x42, TARGET = 0x46, BODY = 0x48, END = 0x49, LENGTH = 0xC3, CONNECTION = 0xCB;
    private static final int MOST = 4000000;

    private final DataInputStream in;
    private final OutputStream out;
    private byte[] connection = {};
    private int packet = 1024;

    public Obex(InputStream in, OutputStream out) throws IOException {
        this.in = new DataInputStream(in);
        this.out = out;
        byte[] a = ask(CONNECT, join(new byte[] {0x10, 0, 0x20, 0}, header(TARGET, BROWSE)));
        if (code(a) != OK) throw new Refused("Opening file transfer", code(a));
        if (a.length < 7) throw new IOException("The Nokia's file transfer answer was too short");
        packet = Math.max(255, Math.min(8192, (a[5] & 255) << 8 | a[6] & 255));
        byte[] id = find(a, 7, CONNECTION);
        if (id != null) connection = join(new byte[] {(byte) CONNECTION}, id);
    }

    public void top() throws IOException { path(2, ""); }

    public void open(String folder) throws IOException { path(2, folder); }

    private void path(int flags, String name) throws IOException {
        byte[] a = ask(SETPATH, join(new byte[] {(byte) flags, 0}, connection, name(name)));
        if (code(a) != OK) throw new Refused("Opening a folder", code(a));
    }

    /** What is in the open folder. */
    public List<Item> list() throws IOException {
        byte[] type = "x-obex/folder-listing\0".getBytes(StandardCharsets.US_ASCII);
        String xml = new String(get(header(TYPE, type)), StandardCharsets.UTF_8);
        List<Item> all = new ArrayList<>();
        Matcher m = Pattern.compile("<(file|folder)\\s[^>]*?\\bname\\s*=\\s*(\"[^\"]*\"|'[^']*')").matcher(xml);
        while (m.find()) {
            String n = m.group(2);
            all.add(new Item(plain(n.substring(1, n.length() - 1)), m.group(1).equals("folder")));
        }
        return all;
    }

    public byte[] read(String file) throws IOException { return get(name(file)); }

    private byte[] get(byte[] what) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] a = ask(GET, join(connection, what));
        while (true) {
            if (code(a) != CONTINUE && code(a) != OK) throw new Refused("Reading", code(a));
            for (int kind : new int[] {BODY, END}) {
                byte[] part = find(a, 3, kind);
                if (part != null) all.write(part);
            }
            if (code(a) == OK) return all.toByteArray();
            if (all.size() > MOST) throw new IOException("The Nokia sent too much");
            a = ask(GET, connection);
        }
    }

    public void write(String file, byte[] data) throws IOException {
        byte[] size = {(byte) LENGTH, (byte) (data.length >> 24), (byte) (data.length >> 16), (byte) (data.length >> 8), (byte) data.length};
        byte[] first = join(connection, name(file), size);
        int at = 0;
        byte[] a = ask(PUT, first);
        while (code(a) == CONTINUE && at < data.length) {
            int n = Math.min(data.length - at, packet - 6 - connection.length);
            byte[] part = new byte[n];
            System.arraycopy(data, at, part, 0, n);
            at += n;
            boolean last = at == data.length;
            a = ask(last ? PUT | FINAL : PUT, join(connection, header(last ? END : BODY, part)));
        }
        if (at < data.length || code(a) != OK && code(a) != CREATED) throw new Refused("Writing", code(a));
    }

    public void delete(String file) throws IOException {
        byte[] a = ask(PUT | FINAL, join(connection, name(file)));
        if (code(a) != OK) throw new Refused("Deleting", code(a));
    }

    // ---- Packets ----

    /** Sends one packet and returns the whole answer, its first three bytes included. */
    private byte[] ask(int op, byte[] body) throws IOException {
        int n = body.length + 3;
        out.write(join(new byte[] {(byte) op, (byte) (n >> 8), (byte) n}, body));
        out.flush();
        byte[] head = new byte[3];
        in.readFully(head);
        int size = (head[1] & 255) << 8 | head[2] & 255;
        if (size < 3) throw new IOException("The Nokia's file transfer answer made no sense");
        byte[] all = new byte[size];
        System.arraycopy(head, 0, all, 0, 3);
        in.readFully(all, 3, size - 3);
        return all;
    }

    private static int code(byte[] a) { return a[0] & 255; }

    private static byte[] header(int id, byte[] value) {
        int n = value.length + 3;
        return join(new byte[] {(byte) id, (byte) (n >> 8), (byte) n}, value);
    }

    private static byte[] name(String s) {
        return header(NAME, s.isEmpty() ? new byte[0] : (s + "\0").getBytes(StandardCharsets.UTF_16BE));
    }

    private static byte[] find(byte[] a, int at, int want) {
        while (at < a.length) {
            int id = a[at] & 255, kind = id >> 6, from = kind < 2 ? at + 3 : at + 1, end;
            if (kind < 2 && at + 3 > a.length) return null;
            if (kind < 2) end = at + ((a[at + 1] & 255) << 8 | a[at + 2] & 255);
            else end = at + (kind == 2 ? 2 : 5);
            if (end < from || end > a.length) return null;
            if (id == want) return java.util.Arrays.copyOfRange(a, from, end);
            at = end;
        }
        return null;
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] p : parts) all.write(p, 0, p.length);
        return all.toByteArray();
    }

    private static String plain(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }
}
