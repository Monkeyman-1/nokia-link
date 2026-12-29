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
    public static final int VOICE = 'V';    // fields: sound type, "reply" or "remind". Then a recording to turn into words
    public static final int REPLY_TO = 'W'; // fields: message number, answer
    public static final int CLEAR = 'Z';    // forget all messages
    public static final int REFRESH = 'r';  // text: which news to fetch again, such as "weather"
    public static final int REPORT = 'l';   // text: how something went, for the results on the A17
    public static final int PHOTO = 'O';    // fields: "photo" or "live", how it was taken. Then the picture
    public static final int REMIND = 'm';   // text: a reminder as it was typed. A spoken one goes as VOICE
    public static final int REMIND_SAVE = 's'; // fields: what, start such as 202612261830
    public static final int NOKIA_BATTERY = 'b'; // text: the Nokia's battery in percent
    public static final int FOUND = 'u';    // someone has stopped the Nokia's ringing
    public static final int CONTROL = 'd';  // text: which of the A17's controls to press
    public static final int LENS = 'K';     // text: "on", "off", "next" for the next picture, "png" if it can't show the usual kind, "photo" or "flip"
    public static final int TIMER_SAYS = 'y'; // text: seconds left on the timer, "rang", "off", or "sound" when it has kept one

    // A17 to Nokia
    public static final int PONG = 'Q';     // text: number
    public static final int MESSAGE = 'M';  // two texts: who, what
    public static final int CALL = 'C';     // text: who
    public static final int IN_CALL = 'I';  // text: who. The call was answered
    public static final int CALL_END = 'c';
    public static final int REPLY = 'R';    // text: what was heard, or how something went

    public static final int CONFIG = 'G';   // fields: 18 empty ones, which held Claude projects before 1.3, then the saved replies
    public static final int STATUS = 'B';   // text: battery in percent
    public static final int NOTE = 'n';     // fields: number, who, app, time, text, can be answered, is new
    public static final int NOTE_GONE = 'g'; // text: number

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

    /** The A17's own understanding of a reminder, to be checked. Fields: the words, what, start. */
    public static final int REMIND_CHECK = 'a';
    /** Fields: "1". Then for each checklist: name, how many lines, the lines. Or "0" and why there are none. */
    public static final int LISTS = 'k';
    /** Fields: "1". Then for each note: name, text. Or "0" and why there are none. */
    public static final int NOTES = 't';
    /** Fields: "1", day, time. Then for each headline: where from, time, headline, summary. Or "0" and why there is no news. */
    public static final int NEWS = 'N';
    public static final int HEARD = 'h';    // text: the words in a spoken answer, to be checked before it is sent
    public static final int RING = 'i';     // text: "on" or "off", to find the Nokia
    /** Things to switch on the A17. For each three fields: its own name for it, what to show, how it is now. */
    public static final int CONTROLS = 'o';
    public static final int FRAME = 'J';    // a picture from the A17's camera
    public static final int LENS_SAYS = 'j'; // text: how the A17's camera is doing, or empty
    public static final int TIMER = 'T';    // fields: in how many seconds to ring, or 0 for never, who to show as calling, 1 to call again after a hang-up, and 1 for simple tones
    public static final int SOUND = 'x';    // the timer's own ringtone. Text: its kind, such as audio/mpeg. Then the file. Empty for the usual one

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
