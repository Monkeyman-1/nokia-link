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
    public static final int VOICE = 'V';    // from the test versions before 1.0
    public static final int TALK = 'T';     // fields: project key, sound type. Then the recording
    public static final int ASK = 'K';      // fields: project key, typed question
    public static final int NEW_TALK = 'N'; // text: project key
    public static final int STOP_TALK = 'X';
    public static final int READ = 'L';     // text: project key. Read the last answer aloud
    public static final int REPLY_TO = 'W'; // fields: message number, answer
    public static final int CLEAR = 'Z';    // forget all messages
    public static final int REFRESH = 'r';  // text: "weather", "calendar" or "plan"
    public static final int REPORT = 'l';   // text: how something went, for the results on the A17
    public static final int PHOTO = 'O';    // fields: "photo" or "live", how it was taken. Then the picture

    // A17 to Nokia
    public static final int PONG = 'Q';     // text: number
    public static final int MESSAGE = 'M';  // two texts: who, what
    public static final int CALL = 'C';     // text: who
    public static final int IN_CALL = 'I';  // text: who. The call was answered
    public static final int CALL_END = 'c';
    public static final int REPLY = 'R';    // text: what was heard, or how something went

    public static final int CONFIG = 'G';   // fields: name and picture for keys 1 to 9, then the saved replies
    public static final int STATUS = 'B';   // text: battery in percent
    public static final int NOTE = 'n';     // fields: number, who, app, time, text, can be answered, is new
    public static final int NOTE_GONE = 'g'; // text: number
    public static final int HEARD = 'h';    // fields: project key, the question
    public static final int SAID = 's';     // fields: project key, Claude's answer
    public static final int TROUBLE = 't';  // fields: project key, what went wrong
    public static final int SOUND = 'S';    // text: sound type, then the sound to play

    /** Fields: place, day, time, degrees, sky, words. Then for each day: day, its name, sky, highest, lowest, chance of rain.
     *  Without a place, the second field says why there is no weather. A day is a number such as 20261226. */
    public static final int WEATHER = 'w';
    /** Fields: "1", day, time. Then for each event: day, its name, time, what, where, start, end. Or "0" and why there is no calendar.
     *  Start and end are whole, such as 202612261830, by the A17's clock. */
    public static final int CALENDAR = 'e';
    /** Fields: "1". Then for each part of a day: day, start, end, what, where, "1" if it is from the calendar.
     *  Start and end are such as 0930. They are empty for all day, and only end is empty when it isn't known.
     *  Or "0" and why there is no plan. */
    public static final int PLAN = 'p';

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

    private static final char BETWEEN = 1;

    /** Several texts in one. */
    public static String fields(String[] all) {
        StringBuffer s = new StringBuffer();
        for (int i = 0; i < all.length; i++) {
            if (i > 0) s.append(BETWEEN);
            s.append(all[i].replace(BETWEEN, ' '));
        }
        return s.toString();
    }

    /** Takes them apart again. There are always at least "least", so a short message can't cause a crash. */
    public static String[] split(String s, int least) {
        int n = 1;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == BETWEEN) n++;
        String[] all = new String[Math.max(n, least)];
        int from = 0;
        for (int i = 0; i < all.length; i++) {
            if (i >= n) {
                all[i] = "";
                continue;
            }
            int to = s.indexOf(BETWEEN, from);
            all[i] = to < 0 ? s.substring(from) : s.substring(from, to);
            from = to + 1;
        }
        return all;
    }

    /** A number, or the other one if it isn't one. */
    public static int number(String s, int other) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return other;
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
