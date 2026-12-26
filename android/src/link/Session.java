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
        void voice(String kind, byte[] sound);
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
                    case Wire.VOICE: host.voice(w.first(), w.rest()); break;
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

    private boolean send(int type, byte[] body) {
        try {
            Wire.write(out, type, body);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
