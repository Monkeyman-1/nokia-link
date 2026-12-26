package link;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The messages the two phones send each other. The same file is compiled into both apps,
 * so it sticks to what the Nokia's Java understands.
 * One message is: type (1 byte), length (4 bytes), then that many bytes.
 */
public final class Wire {
    /** The A17 answers calls to this one, and the Nokia answers calls to the other. */
    public static final String UUID = "a17c0de063034c1a9b7e2010b1ee6303";
    public static final String UUID_NOKIA = "a17c0de163034c1a9b7e2010b1ee6303";
    public static final String NAME = "A17 Link test";

    // Nokia to A17
    public static final int HELLO = 'H';    // text: about the Nokia
    public static final int PING = 'P';     // text: number
    public static final int ANSWER = 'A';
    public static final int DECLINE = 'D';
    public static final int HANG_UP = 'U';
    public static final int FIND = 'F';
    public static final int FIND_STOP = 'f';
    public static final int VOICE = 'V';    // text: sound type, then the recording

    // A17 to Nokia
    public static final int PONG = 'Q';     // text: number
    public static final int MESSAGE = 'M';  // two texts: who, what
    public static final int CALL = 'C';     // text: who
    public static final int IN_CALL = 'I';  // text: who. The call was answered
    public static final int CALL_END = 'c';
    public static final int REPLY = 'R';    // text: what was heard, or how something went

    public static final int MAX = 400000;

    public int type;
    public byte[] body;

    private Wire() { }

    public static void write(DataOutputStream out, int type, byte[] body) throws IOException {
        synchronized (out) {
            out.writeByte(type);
            out.writeInt(body.length);
            // Small pieces keep the Nokia's Bluetooth buffer happy.
            for (int at = 0; at < body.length; at += 512) {
                out.write(body, at, Math.min(512, body.length - at));
            }
            out.flush();
        }
    }

    /** Waits for the next whole message. */
    public static Wire read(DataInputStream in) throws IOException {
        Wire w = new Wire();
        w.type = in.readUnsignedByte();
        int n = in.readInt();
        if (n < 0 || n > MAX) throw new IOException("Bad length " + n);
        w.body = new byte[n];
        in.readFully(w.body);
        return w;
    }

    public static byte[] text(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return s.getBytes();
        }
    }

    /** A text (with its length in front) followed by raw bytes. */
    public static byte[] pair(String first, byte[] rest) {
        byte[] a = text(first);
        byte[] b = new byte[2 + a.length + rest.length];
        b[0] = (byte) (a.length >> 8);
        b[1] = (byte) a.length;
        System.arraycopy(a, 0, b, 2, a.length);
        System.arraycopy(rest, 0, b, 2 + a.length, rest.length);
        return b;
    }

    public String text() { return string(body, 0, body.length); }

    public String first() throws IOException { return string(body, 2, firstLength()); }

    public byte[] rest() throws IOException {
        int at = 2 + firstLength();
        byte[] r = new byte[body.length - at];
        System.arraycopy(body, at, r, 0, r.length);
        return r;
    }

    private int firstLength() throws IOException {
        if (body.length < 2) throw new IOException("Short message");
        int n = ((body[0] & 255) << 8) | (body[1] & 255);
        if (2 + n > body.length) throw new IOException("Short message");
        return n;
    }

    private static String string(byte[] b, int at, int n) {
        try {
            return new String(b, at, n, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return new String(b, at, n);
        }
    }
}
