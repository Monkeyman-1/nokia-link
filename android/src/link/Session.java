package link;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** One live connection from the Nokia. Has no Android in it, so it can be tested on a computer. */
public final class Session {
    /** What the A17 app does when the Nokia asks for something. */
    public interface Host {
        /** The Nokia has introduced itself, so this is now the link to use. */
        void linked(Session s, String aboutNokia);
        void answer();
        void decline();
        void hangUp();
        void find(boolean ring);
        /** A recording to turn into words, either an answer to a message or a reminder. */
        void voice(String kind, boolean answer, byte[] sound);
        void remind(String words);
        void saveReminder(String what, String start);
        /** What to do with this phone's camera, as in Wire.LENS. */
        void lens(String what);
        void nokiaBattery(int percent);
        /** Someone stopped the Nokia's ringing. */
        void found();
        /** How the Nokia's timer is doing, as in Wire.TIMER_SAYS. */
        void timer(String how);
        void replyTo(int message, String text);
        void clearMessages();
        /** The Nokia wants fresh weather or calendar. */
        void refresh(String what);
        void report(String s);
        void photo(boolean live, String how, byte[] picture);
        void ended(Session s, long lastedMs);
    }

    private final Host host;
    private final Closeable link;
    private final DataInputStream in;
    private final DataOutputStream out;
    private volatile long lastHeard = System.nanoTime();

    public Session(InputStream in, OutputStream out, Closeable link, Host host) {
        this.link = link;
        this.in = new DataInputStream(new BufferedInputStream(in));
        this.out = new DataOutputStream(out);
        this.host = host;
    }

    /** Handles messages until the link ends. */
    public void run() {
        long began = 0;
        try {
            Wire hello = Wire.read(in);
            if (hello.type != Wire.HELLO) throw new IOException("Not the Nokia app");
            began = System.nanoTime();
            heard();
            send(Wire.PONG, "0");
            host.linked(this, hello.text());
            while (true) {
                Wire w = Wire.read(in);
                heard();
                switch (w.type) {
                    case Wire.PING: send(Wire.PONG, w.text()); break;
                    case Wire.ANSWER: host.answer(); break;
                    case Wire.DECLINE: host.decline(); break;
                    case Wire.HANG_UP: host.hangUp(); break;
                    case Wire.FIND: host.find(true); break;
                    case Wire.FIND_STOP: host.find(false); break;
                    case Wire.VOICE: {
                        String[] f = Wire.split(w.first(), 2);
                        host.voice(f[0], f[1].equals("reply"), w.rest());
                        break;
                    }
                    case Wire.REMIND: host.remind(w.text()); break;
                    case Wire.REMIND_SAVE: {
                        String[] f = Wire.split(w.text(), 2);
                        host.saveReminder(f[0], f[1]);
                        break;
                    }
                    case Wire.NOKIA_BATTERY: host.nokiaBattery(Wire.number(w.text(), -1)); break;
                    case Wire.FOUND: host.found(); break;
                    case Wire.TIMER_SAYS: host.timer(w.text()); break;
                    case Wire.LENS: host.lens(w.text()); break;
                    case Wire.REPLY_TO: {
                        String[] f = Wire.split(w.text(), 2);
                        host.replyTo(Wire.number(f[0], -1), f[1]);
                        break;
                    }
                    case Wire.CLEAR: host.clearMessages(); break;
                    case Wire.REPORT: host.report(w.text()); break;
                    case Wire.REFRESH: host.refresh(w.text()); break;
                    case Wire.PHOTO: {
                        String[] f = Wire.split(w.first(), 2);
                        host.photo(f[0].equals("live"), f[1], w.rest());
                        break;
                    }
                    default: break;
                }
            }
        } catch (IOException e) {
            // The link ended; the Nokia will come back by itself.
        } finally {
            close();
            if (began != 0) host.ended(this, (System.nanoTime() - began) / 1000000);
        }
    }

    public void close() {
        try {
            link.close();
        } catch (IOException e) {
            // Already closed.
        }
    }

    private void heard() { lastHeard = System.nanoTime(); }

    public long quietMs() { return (System.nanoTime() - lastHeard) / 1000000; }

    public boolean send(int type, String text) { return send(type, Wire.text(text)); }

    public boolean message(String who, String what) { return send(Wire.MESSAGE, Wire.pair(who, Wire.text(what))); }

    public boolean send(int type, byte[] body) {
        try {
            Wire.write(out, type, body);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
