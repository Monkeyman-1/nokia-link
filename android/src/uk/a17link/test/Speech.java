package uk.a17link.test;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.system.ErrnoException;
import android.system.Os;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Turns a recording from the Nokia into text with the A17's own speech recognition. */
final class Speech {
    static final int RATE = 16000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());

    Speech(Context c) { this.c = c; }

    static File file(Context c) { return new File(c.getCacheDir(), "nokia-recording"); }

    /**
     * Call on the main thread. Says how it is going, and in the end what was heard, on the main thread.
     * Recognisers differ in whether they accept a recording at all, so it goes through all of them
     * until one works, and starts with that one next time.
     */
    void listen(byte[] sound, Consumer<String> progress, Consumer<String> done) {
        new Thread(() -> {
            try {
                if (sound != null) {
                    try (FileOutputStream f = new FileOutputStream(file(c))) { f.write(withHeader(sound)); }
                }
                byte[] pcm = decode(file(c).getPath());
                int peak = peak(pcm);
                Results.log(c, "Recording: " + pcm.length / (RATE / 5) / 10.0 + " s long, loudest point "
                    + peak * 100 / 32768 + "%, too loud for " + tooLoud(pcm) + "% of the time, speech level " + level(pcm)
                    + ", language " + Locale.getDefault().toLanguageTag());
                if (peak < 200) {
                    main.post(() -> done.accept(SILENT));
                    return;
                }
                byte[] loud = louder(pcm, level(pcm));
                List<int[]> joined = new ArrayList<>();
                List<byte[]> parts = new ArrayList<>();
                StringBuilder where = new StringBuilder();
                for (List<int[]> part : parts(loud)) {
                    parts.add(padded(cut(loud, part)));
                    joined.addAll(part);
                    where.append(where.length() == 0 ? "" : ", ").append(part.get(0)[0] * 10 / RATE / 10.0)
                        .append(" to ").append(part.get(part.size() - 1)[1] * 10 / RATE / 10.0).append(" s");
                }
                Results.log(c, "Speech found at: " + (parts.isEmpty() ? "nowhere, so using all of it" : where));
                if (parts.isEmpty()) parts.add(padded(loud));
                if (parts.size() == 1) {
                    main.post(() -> each(parts, 0, "", progress, done));
                    return;
                }
                // All of it in one go, with short pauses, is quicker and keeps the sentence together. If that heard
                // too few words for the time spoken, it stopped at a pause, so go through it part by part.
                List<byte[]> whole = new ArrayList<>();
                whole.add(padded(cut(loud, joined)));
                main.post(() -> each(whole, 0, "", progress, one -> {
                    if (enough(one, joined)) done.accept(one);
                    else main.postDelayed(() -> each(parts, 0, "", x -> { }, many -> done.accept(fuller(one, many))), 300);
                }));
            } catch (IOException | RuntimeException e) {
                main.post(() -> done.accept(UNREADABLE + e.getMessage()));
            }
        }).start();
    }

    static boolean enough(String heard, List<int[]> stretches) {
        int samples = 0;
        for (int[] s : stretches) samples += s[1] - s[0];
        return words(heard) >= 1.2 * samples / RATE;
    }

    static String fuller(String one, String many) {
        return words(many) > words(one) ? many : one;
    }

    private static int words(String s) { return FAILED.contains(s) ? 0 : s.trim().split("\\s+").length; }

    private static final String NOTHING = "No words were heard", NO_EARS = "No speech recognition on this A17",
        NO_LUCK = "None of the A17's recognisers understood it", SILENT = "The recording is silent",
        UNREADABLE = "The A17 couldn't read the recording: ";
    private static final List<String> FAILED = java.util.Arrays.asList(NOTHING, NO_EARS, NO_LUCK, SILENT);

    /** Whether this is a failure instead of what was said. */
    static boolean failed(String s) { return FAILED.contains(s) || s.startsWith(UNREADABLE); }

    /** Recognisers stop at the first pause, so each part between pauses is recognised by itself. */
    private void each(List<byte[]> parts, int at, String soFar, Consumer<String> progress, Consumer<String> done) {
        if (at >= parts.size()) {
            done.accept(soFar.isEmpty() ? NOTHING : soFar);
            return;
        }
        next(ways(), 0, parts.get(at), progress, (words, trouble) -> {
            if (words == null && parts.size() == 1) {
                done.accept(trouble);
                return;
            }
            String all = words == null ? soFar : (soFar + " " + words).trim();
            if (!all.isEmpty()) progress.accept(all);
            main.postDelayed(() -> each(parts, at + 1, all, progress, done), at + 1 < parts.size() ? 300 : 0);
        });
    }

    private static final int FRAME = RATE / 50; // 20 ms
    private static final int LONG_PAUSE = 30;   // frames. Split here
    private static final int SHORT_PAUSE = 15;  // frames. Longer pauses inside a part are cut to this

    /**
     * Finds the speech in a recording. Each part is a list of stretches (from, to, in samples) to be
     * joined: pauses in the middle of a part are shortened so that they don't end the listening.
     */
    static List<List<int[]>> parts(byte[] pcm) {
        double[] level = levels(pcm);
        int n = level.length;
        List<List<int[]>> parts = new ArrayList<>();
        if (n == 0) return parts;
        double[] sorted = level.clone();
        java.util.Arrays.sort(sorted);
        double quiet = sorted[n / 10], loud = sorted[n * 19 / 20];
        double limit = Math.max(loud * 0.05, Math.min(quiet * 2.5, loud * 0.2));
        int margin = SHORT_PAUSE / 2;
        List<int[]> part = null;
        int lastEnd = 0;
        for (int f = 0; f < n; ) {
            if (level[f] <= limit) {
                f++;
                continue;
            }
            int from = f;
            while (f < n && level[f] > limit) f++;
            if (f - from < 3) continue; // a click
            int[] stretch = {Math.max(0, from - margin) * FRAME, Math.min(n, f + margin) * FRAME};
            if (part == null || from - lastEnd >= LONG_PAUSE) {
                part = new ArrayList<>();
                parts.add(part);
                part.add(stretch);
            } else if (from - lastEnd > SHORT_PAUSE) {
                part.add(stretch);
            } else {
                part.get(part.size() - 1)[1] = stretch[1];
            }
            lastEnd = f;
        }
        return parts;
    }

    /** How loud each frame is. */
    private static double[] levels(byte[] pcm) {
        double[] level = new double[pcm.length / 2 / FRAME];
        for (int f = 0; f < level.length; f++) {
            double sum = 0;
            for (int i = f * FRAME; i < (f + 1) * FRAME; i++) sum += (double) sample(pcm, i) * sample(pcm, i);
            level[f] = Math.sqrt(sum / FRAME);
        }
        return level;
    }

    /** How loud the speech is, leaving out single knocks and pops. */
    static int level(byte[] pcm) {
        double[] all = levels(pcm);
        java.util.Arrays.sort(all);
        return all.length == 0 ? 0 : (int) all[all.length * 9 / 10];
    }

    private static byte[] cut(byte[] pcm, List<int[]> stretches) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int[] s : stretches) out.write(pcm, s[0] * 2, (s[1] - s[0]) * 2);
        return out.toByteArray();
    }

    static int peak(byte[] pcm) {
        int most = 0;
        for (int i = 0; i < pcm.length / 2; i++) most = Math.max(most, Math.abs(sample(pcm, i)));
        return most;
    }

    /** The share of tenths of a second in which the microphone was at its limit, in percent. */
    static int tooLoud(byte[] pcm) {
        int step = RATE / 10, all = 0, hit = 0;
        for (int from = 0; from + step <= pcm.length / 2; from += step) {
            int limit = 0;
            for (int i = from; i < from + step; i++) if (Math.abs(sample(pcm, i)) > 32000) limit++;
            all++;
            if (limit > 5) hit++;
        }
        return all == 0 ? 0 : hit * 100 / all;
    }

    private static final int GOOD_LEVEL = 5000, KNEE = 20000;

    /** Brings quiet speech up to a normal level, but never more than 8 times. Peaks are rounded off, not cut. */
    static byte[] louder(byte[] pcm, int level) {
        double by = Math.max(1, Math.min(8, (double) GOOD_LEVEL / Math.max(level, 1)));
        if (by == 1) return pcm;
        byte[] out = new byte[pcm.length];
        for (int i = 0; i < pcm.length / 2; i++) {
            double x = sample(pcm, i) * by, size = Math.abs(x);
            if (size > KNEE) x = Math.signum(x) * (KNEE + (32767 - KNEE) * Math.tanh((size - KNEE) / (32767 - KNEE)));
            int v = (int) Math.round(x);
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    /** Quiet before and after, so that the first and last words are not cut off. */
    private static final int BEFORE = RATE * 4 / 5; // 0.4 seconds

    private static byte[] padded(byte[] pcm) {
        int before = BEFORE, after = RATE * 2 * 5 / 2;
        byte[] out = new byte[before + pcm.length + after];
        System.arraycopy(pcm, 0, out, before, pcm.length);
        return out;
    }

    /** Some phones leave out the first line of an AMR file. */
    static byte[] withHeader(byte[] b) {
        boolean wav = b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F';
        boolean amr = b.length > 6 && b[0] == '#' && b[1] == '!' && b[2] == 'A';
        boolean mp4 = b.length > 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p';
        if (wav || amr || mp4) return b;
        byte[] head = {'#', '!', 'A', 'M', 'R', '\n'};
        byte[] all = new byte[head.length + b.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(b, 0, all, head.length, b.length);
        return all;
    }

    /** Unpacks a sound file into 16 bit, one channel, 16 kHz samples. */
    private static byte[] decode(String path) throws IOException {
        MediaExtractor x = new MediaExtractor();
        MediaCodec codec = null;
        try {
            x.setDataSource(path);
            if (x.getTrackCount() == 0) throw new IOException("unknown sound type");
            MediaFormat f = x.getTrackFormat(0);
            x.selectTrack(0);
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean fed = false;
            long until = System.currentTimeMillis() + 15000;
            while (true) {
                if (System.currentTimeMillis() > until) throw new IOException("took too long");
                if (!fed) {
                    int i = codec.dequeueInputBuffer(10000);
                    if (i >= 0) {
                        int n = x.readSampleData(codec.getInputBuffer(i), 0);
                        fed = n < 0;
                        codec.queueInputBuffer(i, 0, Math.max(n, 0), fed ? 0 : x.getSampleTime(),
                            fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        x.advance();
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o < 0) continue;
                byte[] piece = new byte[info.size];
                ByteBuffer b = codec.getOutputBuffer(o);
                b.position(info.offset);
                b.get(piece);
                pcm.write(piece);
                codec.releaseOutputBuffer(o, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            MediaFormat out = codec.getOutputFormat();
            return resample(pcm.toByteArray(), out.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                out.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
        } finally {
            if (codec != null) codec.release();
            x.release();
        }
    }

    static byte[] resample(byte[] in, int rate, int channels) { return resample(in, rate, channels, RATE); }

    static byte[] resample(byte[] in, int rate, int channels, int to) {
        if (to < rate) in = smooth(in, channels, rate / to);
        int n = in.length / 2 / channels;
        int m = (int) ((long) n * to / rate);
        byte[] out = new byte[m * 2];
        for (int i = 0; i < m; i++) {
            double at = (double) i * rate / to;
            int a = Math.min((int) at, n - 1), b = Math.min(a + 1, n - 1);
            double v = sample(in, a * channels) * (1 - (at - a)) + sample(in, b * channels) * (at - a);
            int s = (int) Math.round(v);
            out[2 * i] = (byte) s;
            out[2 * i + 1] = (byte) (s >> 8);
        }
        return out;
    }

    /** Averages neighbours, so that high notes don't turn into noise at a lower rate. */
    private static byte[] smooth(byte[] in, int channels, int over) {
        byte[] out = new byte[in.length];
        int n = in.length / 2;
        for (int i = 0; i < n; i++) {
            int sum = 0, count = 0;
            for (int k = i - over / 2 * channels; k <= i + over / 2 * channels; k += channels) {
                if (k < 0 || k >= n) continue;
                sum += sample(in, k);
                count++;
            }
            int s = sum / count;
            out[2 * i] = (byte) s;
            out[2 * i + 1] = (byte) (s >> 8);
        }
        return out;
    }

    private static int sample(byte[] b, int i) { return (b[2 * i] & 255) | b[2 * i + 1] << 8; }

    // ---- Recognisers ----

    /**
     * One recogniser to try. "whole" asks it to go on past pauses until the recording ends;
     * without that it stops at the first pause. "slow" feeds it no faster than speech.
     */
    private static final class Way {
        final String name;
        final ComponentName service; // null for the two that Android picks
        final boolean onDevice;
        final boolean whole;
        final boolean slow;

        Way(String name, ComponentName service, boolean onDevice, boolean whole, boolean slow) {
            this.name = name;
            this.service = service;
            this.onDevice = onDevice;
            this.whole = whole;
            this.slow = slow;
        }

        String id() { return name + (whole ? ", past pauses" : "") + (slow ? ", at talking speed" : ""); }
    }

    private List<Way> ways() {
        List<Way> all = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 33) return all;
        for (int slow = 0; slow < 2; slow++) {
            for (int whole = 1; whole >= 0; whole--) {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(c)) {
                    all.add(new Way("on this phone", null, true, whole == 1, slow == 1));
                }
                for (ResolveInfo r : c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0)) {
                    ComponentName n = new ComponentName(r.serviceInfo.packageName, r.serviceInfo.name);
                    all.add(new Way(r.serviceInfo.packageName, n, false, whole == 1, slow == 1));
                }
            }
        }
        String best = best();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(best)) all.add(0, all.remove(i));
        }
        return all;
    }

    private String best() { return c.getSharedPreferences("speech", 0).getString("best way", ""); }

    private void next(List<Way> ways, int at, byte[] pcm, Consumer<String> progress, BiConsumer<String, String> done) {
        if (at >= ways.size()) {
            done.accept(null, at == 0 ? NO_EARS : NO_LUCK);
            return;
        }
        Way w = ways.get(at);
        if (at > 0) progress.accept("Listening, try " + (at + 1) + " of " + ways.size());
        attempt(w, pcm, (words, trouble) -> {
            Results.log(c, "Recogniser " + w.id() + ": " + (words != null ? "heard " + words(words) + " words" + trouble : trouble));
            if (words != null) {
                c.getSharedPreferences("speech", 0).edit().putString("best way", w.id()).apply();
                done.accept(words, "");
            } else if (trouble.startsWith("no words") && w.id().equals(best())) {
                done.accept(null, NOTHING); // It has worked before, so believe it.
            } else {
                // A short rest, because a recogniser that has just been closed refuses the next caller.
                main.postDelayed(() -> next(ways, at + 1, pcm, progress, done), 700);
            }
        });
    }

    private void attempt(Way w, byte[] pcm, BiConsumer<String, String> end) {
        SpeechRecognizer ear;
        ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createPipe();
            ear = w.onDevice ? SpeechRecognizer.createOnDeviceSpeechRecognizer(c)
                : SpeechRecognizer.createSpeechRecognizer(c, w.service);
        } catch (IOException | RuntimeException e) {
            end.accept(null, "could not start: " + e.getMessage());
            return;
        }
        int held = shrink(pipe[1]);
        int[] sent = {0};
        boolean[] over = {false};
        String[] partial = {""};
        StringBuilder segments = new StringBuilder(); // the finished parts, one for each stretch of speech
        BiConsumer<String, String> once = (words, trouble) -> {
            if (over[0]) return;
            over[0] = true;
            closeQuietly(pipe[0]);
            closeQuietly(pipe[1]);
            ear.destroy();
            boolean read = wasRead(sent[0], held);
            String took = ", after taking " + (int) (100L * sent[0] / pcm.length) + "% of the recording";
            // One that doesn't read the recording listens to this phone's own microphone instead.
            if (words != null && !read) end.accept(null, "ignored the recording" + took);
            else end.accept(words, (words == null ? trouble : "") + took);
        };
        ear.setRecognitionListener(new RecognitionListener() {
            private String best(Bundle b) {
                ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
            }
            private void add(String more) {
                partial[0] = "";
                if (more.isEmpty()) return;
                if (segments.length() > 0) segments.append(' ');
                segments.append(more);
            }
            @Override public void onSegmentResults(Bundle b) { add(best(b).isEmpty() ? partial[0] : best(b)); }
            @Override public void onEndOfSegmentedSession() {
                add(partial[0]);
                once.accept(segments.length() == 0 ? null : segments.toString(), "no words");
            }
            @Override public void onResults(Bundle b) {
                add(best(b).isEmpty() ? partial[0] : best(b));
                once.accept(segments.length() == 0 ? null : segments.toString(), "no words");
            }
            @Override public void onPartialResults(Bundle b) {
                if (!best(b).isEmpty()) partial[0] = best(b);
            }
            @Override public void onError(int code) {
                add(partial[0]);
                if (segments.length() > 0) {
                    once.accept(segments.toString(), "");
                    return;
                }
                if (w.onDevice && code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    try {
                        ear.triggerModelDownload(ask(null));
                    } catch (RuntimeException e) {
                        // The next recogniser gets its turn.
                    }
                    main.postDelayed(() -> once.accept(null, "is fetching its language, try again in a few minutes"), 1500);
                    return;
                }
                once.accept(null, code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "no words" : "error " + code);
            }
            @Override public void onReadyForSpeech(Bundle b) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float f) { }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onEvent(int t, Bundle b) { }
        });
        try {
            Intent i = ask(pipe[0]);
            if (w.whole) i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
            ear.startListening(i);
        } catch (RuntimeException e) {
            once.accept(null, "refused: " + e);
            return;
        }
        long length = pcm.length * 1000L / (RATE * 2);
        main.postDelayed(() -> {
                String heard = (segments + " " + partial[0]).trim();
                once.accept(heard.isEmpty() ? null : heard, "no answer");
            },
            8000 + (w.slow ? length : length / 2));
        new Thread(() -> {
            try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                int step = RATE / 5; // a tenth of a second
                for (int at = 0; at < pcm.length && !over[0]; at += step) {
                    int n = Math.min(step, pcm.length - at);
                    out.write(pcm, at, n);
                    sent[0] = at + n;
                    if (w.slow) Thread.sleep(100);
                }
            } catch (IOException | InterruptedException e) {
                // The recogniser stopped reading. "sent" says how far it got.
            }
        }, "speech").start();
    }

    private Intent ask(ParcelFileDescriptor sound) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.getPackageName());
        if (sound == null) return i;
        return i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, sound)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE);
    }

    /** What has been sent but still fits in the pipe may never have been read. */
    static boolean wasRead(int sent, int held) { return sent > BEFORE + held; }

    /** Makes the pipe hold as little as it can. Returns how many bytes it holds. */
    private static int shrink(ParcelFileDescriptor p) {
        try {
            return Os.fcntlInt(p.getFileDescriptor(), 1031 /* F_SETPIPE_SZ */, 4096);
        } catch (ErrnoException | RuntimeException | LinkageError e) {
            return 65536; // what Android normally gives
        }
    }

    private static void closeQuietly(ParcelFileDescriptor p) {
        try {
            p.close();
        } catch (IOException e) {
            // Already closed.
        }
    }
}
