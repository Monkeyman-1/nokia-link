package uk.a17link.test;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.util.Base64;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Looks for a newer version of this app and gets it onto the phone. Most versions only need a restart (see Shell).
 * The rest need a real install. Either way, only files signed with this app's own key are used.
 */
final class Update {
    private static final int LARGEST = 20000000;

    final long code;
    final String name;
    final String url;
    final String sha256;

    private final int shell;
    private final String signed, sig;

    private Update(long code, String name, String url, String sha256, int shell, String signed, String sig) {
        this.shell = shell;
        this.signed = signed;
        this.sig = sig;
        this.code = code;
        this.name = name;
        this.url = url;
        this.sha256 = sha256;
    }

    /** A file packed in the version that is running, which may be newer than the one Android installed. */
    static InputStream asset(String name) throws IOException {
        InputStream in = Update.class.getClassLoader().getResourceAsStream("assets/" + name);
        if (in == null) throw new IOException("missing " + name);
        return in;
    }

    /**
     * Lines: this version, the internet folder that holds updates (may be empty), the Nokia app's version,
     * the number of the Shell, this version as a number.
     */
    private static String build(int line) {
        try (InputStream in = asset("build.txt")) {
            return line(in, line);
        } catch (IOException e) {
            return "";
        }
    }

    private static String line(InputStream in, int line) throws IOException {
        String[] all = new String(read(in, 10000), "UTF-8").split("\n", -1);
        return line < all.length ? all[line].trim() : "";
    }

    /** The Shell of the version that Android installed. */
    private static String installedShell(Context c) {
        try (InputStream in = c.getAssets().open("build.txt")) {
            return line(in, 3);
        } catch (IOException e) {
            return "";
        }
    }

    static String version(Context c) { return build(0); }

    static String nokiaVersion(Context c) { return build(2); }

    static boolean possible(Context c) { return build(1).startsWith("https://"); }

    /** Returns the newer version, or null if this is the newest. Not for the main thread. */
    static Update check(Context c) throws IOException {
        String folder = build(1);
        Update u = newer(new String(download(folder + "update.json", 10000), "UTF-8"), folder, Long.parseLong(build(4)));
        if (u != null && !genuine(u.signed, u.sig, certificate(c))) throw new IOException("The update isn't signed by this app's maker");
        return u;
    }

    private static byte[] certificate(Context c) throws IOException {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo.getApkContentsSigners()[0].toByteArray();
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
    }

    /** Whether the notice was signed with the key that signed the installed app. It covers the sum of the download. */
    static boolean genuine(String signed, String sig, byte[] certificate) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(certificate)));
            s.update(signed.getBytes("UTF-8"));
            return s.verify(Base64.getDecoder().decode(sig));
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return false;
        }
    }

    /** Whether a restart of the app is enough, with no install. */
    boolean quiet(Context c) {
        File folder = Shell.folder(c.getApplicationInfo());
        return String.valueOf(shell).equals(installedShell(c)) && !Shell.bad(folder, (int) code).exists();
    }

    /** Downloads this version to where Shell looks for it. Not for the main thread. */
    void fetch(Context c) throws IOException {
        File folder = Shell.folder(c.getApplicationInfo());
        File to = Shell.file(folder, (int) code);
        if (to.exists()) return;
        byte[] apk = download(url, LARGEST);
        if (!sha256.equals(sum(apk))) throw new IOException("The download was damaged");
        folder.mkdirs();
        File part = new File(folder, "part");
        part.delete();
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(apk); }
        // Android only runs downloaded code that nothing can change any more.
        if (!part.setReadOnly()) throw new IOException("Couldn't protect the download");
        try {
            if (Shell.code(Shell.loader(part)) != code) throw new IOException("The download has the wrong version");
        } catch (RuntimeException | LinkageError e) {
            throw new IOException("This phone can't run the download: " + e);
        }
        if (!part.renameTo(to)) throw new IOException("Couldn't keep the download");
    }

    /** Starts the app again, so that Shell picks the newest version. */
    static void restart(Context c) {
        c.stopService(new Intent(c, LinkService.class));
        c.startActivity(Intent.makeRestartActivityTask(new ComponentName(c, MainActivity.class)));
        Runtime.getRuntime().exit(0);
    }

    static Update newer(String json, String folder, long mine) throws IOException {
        try {
            JSONObject o = new JSONObject(json);
            String file = o.getString("file");
            String sum = o.getString("sha256");
            if (!file.matches("[A-Za-z0-9._-]+") || !sum.matches("[0-9a-f]{64}")) throw new IOException("Odd update notice");
            long code = o.getLong("code");
            String name = o.getString("name");
            int shell = o.getInt("shell");
            String signed = code + "\n" + name + "\n" + file + "\n" + sum + "\n" + shell + "\n"; // as in build.sh
            return code <= mine ? null : new Update(code, name, folder + file, sum, shell, signed, o.getString("sig"));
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
