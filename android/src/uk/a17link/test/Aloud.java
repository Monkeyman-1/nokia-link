package uk.a17link.test;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Speaks an answer with the A17's own voice, into a sound that the Nokia can play. Use it on the main thread. */
final class Aloud {
    private static final int RATE = 8000, FRAME = 160 * 2, LONGEST = 1200;
    private static final String OTHER = "com.google.android.tts";

    private final Context c;
    private TextToSpeech voice;
    private boolean ready;
    private int count;

    Aloud(Context c) { this.c = c; }

    /** "done" gets the sound, or null and what went wrong. */
    void say(String text, BiConsumer<byte[], String> done) {
        if (ready) speak(text, done);
        else start(null, text, done);
    }

    private void start(String engine, String text, BiConsumer<byte[], String> done) {
        close();
        voice = new TextToSpeech(c, how -> {
            if (how == TextToSpeech.SUCCESS) {
                ready = true;
                voice.setLanguage(Locale.getDefault());
                speak(text, done);
            } else if (engine == null) {
                // The A17's chosen voice may be hidden from this app. Google's usually isn't.
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> start(OTHER, text, done));
            } else {
                done.accept(null, "The A17 has no voice this app can use");
            }
        }, engine);
    }

    private void speak(String text, BiConsumer<byte[], String> done) {
        String name = "answer" + ++count;
        File f = new File(c.getCacheDir(), "aloud.wav");
        voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) {
                if (!id.equals(name)) return;
                try {
                    done.accept(amr(wav(Files.readAllBytes(f.toPath()))), null);
                } catch (IOException | RuntimeException e) {
                    done.accept(null, "The A17 couldn't make the sound: " + e.getMessage());
                } finally {
                    f.delete();
                }
            }
            @Override public void onError(String id) {
                if (id.equals(name)) done.accept(null, "The A17's voice failed");
            }
        });
        String s = text.length() > LONGEST ? text.substring(0, LONGEST) : text;
        if (voice.synthesizeToFile(s, new Bundle(), f, name) != TextToSpeech.SUCCESS) {
            ready = false; // It may have been closed by Android. Start afresh next time.
            done.accept(null, "The A17's voice didn't start. Try again");
        }
    }

    void close() {
        if (voice != null) voice.shutdown();
        voice = null;
        ready = false;
    }

    /** The samples inside a WAV file, in the Nokia's 8 kHz. */
    static byte[] wav(byte[] b) throws IOException {
        int rate = 0, channels = 0;
        for (int at = 12; at + 8 <= b.length; ) {
            String name = new String(b, at, 4, "US-ASCII");
            int size = number(b, at + 4);
            if (name.equals("fmt ")) {
                channels = b[at + 10];
                rate = number(b, at + 12);
                if (b[at + 22] != 16) throw new IOException("unknown sound type");
            } else if (name.equals("data") && rate > 0 && channels > 0) {
                int from = at + 8, to = size < 0 || size > b.length - from ? b.length : from + size;
                return Speech.resample(java.util.Arrays.copyOfRange(b, from, to), rate, channels, RATE);
            }
            if (size < 0) break;
            at += 8 + size + (size & 1);
        }
        throw new IOException("no sound in it");
    }

    private static int number(byte[] b, int at) {
        return b[at] & 255 | (b[at + 1] & 255) << 8 | (b[at + 2] & 255) << 16 | b[at + 3] << 24;
    }

    private static byte[] amr(byte[] pcm) throws IOException {
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AMR_NB);
        try {
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AMR_NB, RATE, 1);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 12200);
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write("#!AMR\n".getBytes("US-ASCII"));
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int at = 0;
            boolean fed = false;
            long until = System.currentTimeMillis() + 30000;
            while (true) {
                if (System.currentTimeMillis() > until) throw new IOException("took too long");
                int i = fed ? -1 : codec.dequeueInputBuffer(10000);
                if (i >= 0) {
                    ByteBuffer b = codec.getInputBuffer(i);
                    int n = Math.min(pcm.length - at, b.remaining() / FRAME * FRAME);
                    b.put(pcm, at, n);
                    long time = at / 2 * 1000000L / RATE;
                    at += n;
                    fed = at >= pcm.length;
                    codec.queueInputBuffer(i, 0, n, time, fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o < 0) continue;
                byte[] piece = new byte[info.size];
                ByteBuffer b = codec.getOutputBuffer(o);
                b.position(info.offset);
                b.get(piece);
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) out.write(piece);
                codec.releaseOutputBuffer(o, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return out.toByteArray();
            }
        } finally {
            codec.release();
        }
    }
}
