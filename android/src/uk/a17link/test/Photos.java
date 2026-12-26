package uk.a17link.test;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Pictures from the Nokia's camera. */
final class Photos {
    /** The newest one, for the page. */
    static volatile Bitmap last;
    static volatile String about = "";

    private static long began;
    private static int count;

    private Photos() { }

    /** Shows a picture, and keeps it in the gallery unless it is part of the live view. */
    static synchronized void arrived(Context c, boolean live, String how, byte[] picture) {
        Bitmap b = BitmapFactory.decodeByteArray(picture, 0, picture.length);
        if (b == null) {
            Results.log(c, "Nokia camera: got " + picture.length + " bytes that are not a picture, " + how);
            return;
        }
        last = b;
        String size = b.getWidth() + " x " + b.getHeight() + ", " + (picture.length / 1024 + 1) + " KB";
        if (live) {
            long now = System.currentTimeMillis();
            if (count == 0 || now - began > 60000) {
                began = now;
                count = 0;
            }
            count++;
            about = "Live view, " + size;
            if (count == 2 || count % 20 == 0) {
                String rate = String.format(Locale.UK, "%.1f", (now - began) / 1000.0 / (count - 1));
                Results.log(c, "Nokia camera, live: one picture every " + rate + " s, " + size + ", " + how);
            }
            return;
        }
        count = 0;
        about = "Photo, " + size;
        Results.log(c, "Nokia camera: photo of " + size + ", " + how + (save(c, picture, "Nokia", "Pictures/Nokia") ? "" : ". The gallery didn't take it"));
    }

    static boolean save(Context c, byte[] picture, String name, String folder) {
        boolean png = picture[0] == (byte) 0x89;
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME,
            name + " " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.UK).format(new Date()) + (png ? ".png" : ".jpg"));
        v.put(MediaStore.MediaColumns.MIME_TYPE, png ? "image/png" : "image/jpeg");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
        try {
            Uri u = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (u == null) return false;
            try (OutputStream out = c.getContentResolver().openOutputStream(u)) { out.write(picture); }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
