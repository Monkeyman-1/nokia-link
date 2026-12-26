package uk.a17link.test;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Looks for a newer version of this app and installs it. Android itself refuses any file
 * that isn't signed with the same key as the app already on the phone.
 */
final class Update {
    private static final int LARGEST = 20000000;

    final long code;
    final String name;
    final String url;
    final String sha256;

    private Update(long code, String name, String url, String sha256) {
        this.code = code;
        this.name = name;
        this.url = url;
        this.sha256 = sha256;
    }

    /** Lines: this version, the internet folder that holds updates (may be empty), the Nokia app's version. */
    private static String build(Context c, int line) {
        try (InputStream in = c.getAssets().open("build.txt")) {
            String[] all = new String(read(in, 10000), "UTF-8").split("\n", -1);
            return line < all.length ? all[line].trim() : "";
        } catch (IOException e) {
            return "";
        }
    }

    static String version(Context c) { return build(c, 0); }

    static String nokiaVersion(Context c) { return build(c, 2); }

    static boolean possible(Context c) { return build(c, 1).startsWith("https://"); }

    /** Returns the newer version, or null if this is the newest. Not for the main thread. */
    static Update check(Context c) throws IOException {
        String folder = build(c, 1);
        PackageInfo me;
        try {
            me = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
        return newer(new String(download(folder + "update.json", 10000), "UTF-8"), folder, me.getLongVersionCode());
    }

    static Update newer(String json, String folder, long mine) throws IOException {
        try {
            JSONObject o = new JSONObject(json);
            String file = o.getString("file");
            String sum = o.getString("sha256");
            if (!file.matches("[A-Za-z0-9._-]+") || !sum.matches("[0-9a-f]{64}")) throw new IOException("Odd update notice");
            return o.getLong("code") <= mine ? null
                : new Update(o.getLong("code"), o.getString("name"), folder + file, sum);
        } catch (JSONException e) {
            throw new IOException("Unreadable update notice");
        }
    }

    /** Downloads and installs. Android may still ask the person to confirm. Not for the main thread. */
    void install(Context c, Consumer<String> say) throws IOException {
        say.accept("Downloading " + name);
        byte[] apk = download(url, LARGEST);
        if (!sha256.equals(sum(apk))) throw new IOException("The download was damaged");
        say.accept("Installing " + name);
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (OutputStream out = s.openWrite("app", 0, apk.length)) {
                out.write(apk);
                s.fsync(out);
            }
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Result.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender());
        }
    }

    /** Samsung's own rule against apps that update themselves. Trying again never helps. */
    static boolean refused(String why) { return why.contains("Self update is blocked"); }

    /** Whether this phone wants updates to come through the browser, where the person installs them. */
    static boolean byBrowser(Context c) {
        return "samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER)
            || c.getSharedPreferences("update", 0).getBoolean("browser", false);
    }

    /** Hears how the install went. On success the app is replaced, so there is nothing to do. */
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                String why = String.valueOf(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                Results.log(c, "The update didn't install: " + why);
                if (refused(why)) c.getSharedPreferences("update", 0).edit().putBoolean("browser", true).apply();
            }
        }
    }

    static String sum(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] download(String from, int largest) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(from).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(15000);
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("The update page answered " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) { return read(in, largest); }
        } finally {
            h.disconnect();
        }
    }

    private static byte[] read(InputStream in, int largest) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
            all.write(b, 0, n);
            if (all.size() > largest) throw new IOException("The download is too big");
        }
        return all.toByteArray();
    }
}
