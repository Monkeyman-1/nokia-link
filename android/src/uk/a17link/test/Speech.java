package uk.a17link.test;

import android.content.Context;
import android.content.Intent;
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
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Consumer;

/** Turns a recording from the Nokia into text with the A17's own speech recognition. */
final class Speech {
    static final int RATE = 16000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer ear;

    Speech(Context c) { this.c = c; }

    static File file(Context c) { return new File(c.getCacheDir(), "nokia-recording"); }

    /** Call on the main thread. The answer comes back on the main thread, exactly once. */
    void listen(byte[] sound, Consumer<String> done) {
        new Thread(() -> {
            try {
                byte[] whole = withHeader(sound);
                try (FileOutputStream f = new FileOutputStream(file(c))) { f.write(whole); }
                byte[] pcm = decode(file(c).getPath());
                File raw = new File(c.getCacheDir(), "speech.pcm");
                try (FileOutputStream f = new FileOutputStream(raw)) {
                    f.write(pcm);
                    f.write(new byte[RATE * 2]); // a second of quiet tells it the sentence is over
                }
                main.post(() -> recognise(raw, done));
            } catch (IOException | RuntimeException e) {
                main.post(() -> done.accept("The A17 couldn't read the recording: " + e.getMessage()));
            }
        }).start();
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

    static byte[] resample(byte[] in, int rate, int channels) {
        int n = in.length / 2 / channels;
        int m = (int) ((long) n * RATE / rate);
        byte[] out = new byte[m * 2];
        for (int i = 0; i < m; i++) {
            double at = (double) i * rate / RATE;
            int a = Math.min((int) at, n - 1), b = Math.min(a + 1, n - 1);
            double v = sample(in, a * channels) * (1 - (at - a)) + sample(in, b * channels) * (at - a);
            int s = (int) Math.round(v);
            out[2 * i] = (byte) s;
            out[2 * i + 1] = (byte) (s >> 8);
        }
        return out;
    }

    private static int sample(byte[] b, int i) { return (b[2 * i] & 255) | b[2 * i + 1] << 8; }

    private void recognise(File raw, Consumer<String> done) {
        if (Build.VERSION.SDK_INT < 33) {
            done.accept("This Android is too old to read a recording");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)) {
            done.accept("No speech recognition on this A17");
            return;
        }
        if (ear != null) ear.destroy();
        ParcelFileDescriptor sound;
        try {
            sound = ParcelFileDescriptor.open(raw, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException e) {
            done.accept("The recording went missing");
            return;
        }
        ear = SpeechRecognizer.createSpeechRecognizer(c);
        boolean[] finished = {false};
        Consumer<String> once = s -> {
            if (finished[0]) return;
            finished[0] = true;
            try { sound.close(); } catch (IOException e) { /* Nothing to do. */ }
            done.accept(s);
        };
        main.postDelayed(() -> once.accept("Speech recognition gave no answer in 30 seconds"), 30000);
        ear.setRecognitionListener(new RecognitionListener() {
            @Override public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                once.accept(r == null || r.isEmpty() || r.get(0).isEmpty() ? "No words were heard" : r.get(0));
            }
            @Override public void onError(int code) {
                once.accept(code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "No words were heard" : "Speech recognition failed, code " + code);
            }
            @Override public void onReadyForSpeech(Bundle b) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float f) { }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onPartialResults(Bundle b) { }
            @Override public void onEvent(int t, Bundle b) { }
        });
        ear.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, sound)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE));
    }
}
