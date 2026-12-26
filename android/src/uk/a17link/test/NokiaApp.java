package uk.a17link.test;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import link.Obex;
import link.Swap;

/** Replaces the app on the Nokia through Bluetooth file transfer, instead of sending a second copy. */
final class NokiaApp {
    private static final UUID FILE_TRANSFER = UUID.fromString("00001106-0000-1000-8000-00805F9B34FB");
    private static final long LONGEST_MS = 4 * 60 * 1000;

    /** While true, the link leaves the Nokia's Bluetooth alone. */
    static volatile boolean busy;

    interface Done { void done(boolean replaced, String said); }

    /** Works in the background and answers on the main thread. */
    static void replace(Context c, Done then) {
        if (busy) return;
        busy = true;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean ok = false;
            String said;
            BluetoothSocket[] line = new BluetoothSocket[1];
            Runnable giveUp = () -> close(line[0]);
            main.postDelayed(giveUp, LONGEST_MS);
            try {
                byte[] app = Files.readAllBytes(NokiaFile.unpack(c).toPath());
                BluetoothDevice nokia = LinkService.nokia(c);
                if (nokia == null) throw new IOException("No Nokia is paired with this A17");
                line[0] = nokia.createRfcommSocketToServiceRecord(FILE_TRANSFER);
                line[0].connect();
                Swap s = new Swap(new Obex(new BufferedInputStream(line[0].getInputStream()), line[0].getOutputStream()));
                try {
                    ok = s.run(app);
                } finally {
                    Results.log(c, "The Nokia showed these folders: " + (s.folders.isEmpty() ? "none" : String.join(", ", s.folders)));
                }
                said = s.said;
            } catch (IOException | RuntimeException e) {
                said = "File transfer with the Nokia failed: " + e.getMessage();
            }
            main.removeCallbacks(giveUp);
            close(line[0]);
            busy = false;
            Results.log(c, said);
            boolean replaced = ok;
            String text = said;
            main.post(() -> then.done(replaced, text));
        }, "replace").start();
    }

    private static void close(BluetoothSocket s) {
        if (s != null) try { s.close(); } catch (IOException e) { }
    }
}
