package uk.a17link.test;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Size;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pictures from the Nokia's camera. */
final class Photos {
    /** The newest one, for the page. */
    static volatile Bitmap last;
    static volatile String about = "";

    private static volatile long shownAt;

    /** Whether a picture came in just now, so the page shows it large. */
    static boolean watching() { return last != null && SystemClock.elapsedRealtime() - shownAt < 15000; }

    /** One of the Nokia's photos in the gallery. */
    static final class Kept {
        final Uri uri;
        final String name;
        final Bitmap small;

        Kept(Uri uri, String name, Bitmap small) {
            this.uri = uri;
            this.name = name;
            this.small = small;
        }
    }

    private static final int MOST = 60;
    private static final Map<Uri, Kept> read = new HashMap<>();

    /** The newest first. Not for the main thread. An app may always read the pictures that it put in the gallery itself. */
    static List<Kept> kept(Context c) {
        List<Kept> all = new ArrayList<>();
        try (Cursor r = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            new String[] {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME},
            MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[] {"Pictures/Nokia/"}, MediaStore.MediaColumns._ID + " DESC")) {
            while (r != null && r.moveToNext() && all.size() < MOST) {
                Uri u = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, r.getLong(0));
                Kept k = read.get(u);
                if (k == null) {
                    Bitmap b = null;
                    try {
                        b = c.getContentResolver().loadThumbnail(u, new Size(320, 320), null);
                    } catch (IOException | RuntimeException e) {
                        // It is shown as an empty square, and can still be opened.
                    }
                    k = new Kept(u, r.getString(1), b);
                    if (b != null) read.put(u, k);
                }
                all.add(k);
            }
        } catch (RuntimeException e) {
            Results.log(c, "Photos: " + e.getClass().getSimpleName());
        }
        return all;
    }

    static boolean same(List<Kept> a, List<Kept> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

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
        shownAt = SystemClock.elapsedRealtime();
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
