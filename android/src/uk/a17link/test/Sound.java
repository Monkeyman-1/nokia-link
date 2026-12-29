package uk.a17link.test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** A ringtone small enough for the Nokia, which has little memory. */
final class Sound {
    static final int MOST = 200000;
    final String kind;
    final byte[] file;

    private Sound(String kind, byte[] file) {
        this.kind = kind;
        this.file = file;
    }

    /** Null if the Nokia can't play it. An MP3 may be cut anywhere, so only its first seconds are kept. */
    static Sound read(InputStream in) throws IOException {
        byte[] start = some(in, 10);
        if (start.length < 10) return null;
        if (start[0] == 'I' && start[1] == 'D' && start[2] == '3') {
            // A label with the title and the cover, which can be larger than the music that is kept.
            long skip = (start[6] & 127) << 21 | (start[7] & 127) << 14 | (start[8] & 127) << 7 | start[9] & 127;
            while (skip > 0) {
                int n = some(in, (int) Math.min(skip, 8192)).length;
                if (n == 0) return null;
                skip -= n;
            }
            byte[] b = some(in, MOST);
            return b.length > 1000 ? new Sound("audio/mpeg", b) : null;
        }
        byte[] rest = some(in, MOST + 1), b = Arrays.copyOf(start, start.length + rest.length);
        System.arraycopy(rest, 0, b, start.length, rest.length);
        if ((b[0] & 255) == 255 && (b[1] & 0xe6) == 0xe2) return new Sound("audio/mpeg", b.length > MOST ? Arrays.copyOf(b, MOST) : b);
        if (b.length > MOST) return null;
        String head = new String(b, 0, 5, "ISO-8859-1");
        return head.startsWith("MThd") ? new Sound("audio/midi", b) : head.equals("#!AMR") ? new Sound("audio/amr", b)
            : head.startsWith("RIFF") ? new Sound("audio/x-wav", b) : null;
    }

    private static byte[] some(InputStream in, int most) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        while (out.size() < most) {
            int n = in.read(b, 0, Math.min(b.length, most - out.size()));
            if (n < 0) break;
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }
}
