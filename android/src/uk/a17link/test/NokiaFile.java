package uk.a17link.test;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Lets the A17's own Bluetooth sharing read the Nokia app, which travels inside this one. */
public class NokiaFile extends ContentProvider {
    static final String NAME = "A17LinkTest.jar";
    static final String TYPE = "application/java-archive";
    static final Uri URI = Uri.parse("content://uk.a17link.test.file/" + NAME);
    /** The last recording from the Nokia, for sharing. */
    static final Uri RECORDING = Uri.parse("content://uk.a17link.test.file/nokia-recording.amr");

    /** Calendar events, for the Nokia's own calendar. */
    static final Uri EVENTS = Uri.parse("content://uk.a17link.test.file/events.vcs");
    static final String EVENTS_TYPE = "text/x-vcalendar";

    static File events(Context c) { return new File(c.getCacheDir(), "events.vcs"); }

    @Override public boolean onCreate() { return true; }

    /** A fresh copy each time, so an updated A17 app never sends an old Nokia app. */
    static File unpack(Context c) throws IOException {
        File f = new File(c.getCacheDir(), NAME);
        try (InputStream in = Update.asset(NAME); FileOutputStream out = new FileOutputStream(f)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return f;
    }

    private File file(Uri u) {
        return RECORDING.equals(u) ? Speech.file(getContext()) : EVENTS.equals(u) ? events(getContext()) : new File(getContext().getCacheDir(), NAME);
    }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || !(URI.equals(u) || RECORDING.equals(u) || EVENTS.equals(u))) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] want, String where, String[] args, String order) {
        String[] cols = want != null ? want : new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = u.getLastPathSegment();
            if (OpenableColumns.SIZE.equals(cols[i])) row[i] = file(u).length();
        }
        MatrixCursor m = new MatrixCursor(cols, 1);
        m.addRow(row);
        return m;
    }

    @Override public String getType(Uri u) { return RECORDING.equals(u) ? "audio/amr" : EVENTS.equals(u) ? EVENTS_TYPE : TYPE; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String w, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String w, String[] a) { return 0; }
}
