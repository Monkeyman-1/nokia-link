package uk.a17link.test;

import android.app.AppComponentFactory;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import dalvik.system.DexClassLoader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * Android asks this class which code to run, before anything else in the app starts. If Update has put a
 * newer version in the app's private folder, that one is used instead of the one Android installed, so an
 * update needs no install screen. A version that keeps failing as it starts is dropped for the one before.
 *
 * This class always comes from the installed version. It mustn't use any other class of the app, or the old
 * one would be loaded. Raise SHELL in build.sh when a change needs a real install: this class, the manifest or res.
 */
public class Shell extends AppComponentFactory {
    private static final int TRIES = 3, SETTLED_MS = 8000;

    private ClassLoader chosen;

    static File folder(ApplicationInfo i) { return new File(i.dataDir, "versions"); }

    static File file(File folder, int code) { return new File(folder, code + ".apk"); }

    @Override public ClassLoader instantiateClassLoader(ClassLoader installed, ApplicationInfo i) {
        if (chosen != null) return chosen; // Android may ask more than once.
        try {
            File folder = folder(i);
            File newer = pick(folder, code(installed));
            if (newer == null) return chosen = installed;
            File tries = tries(newer);
            ClassLoader l = loader(newer);
            // Its parent is Android itself rather than this app, so nothing comes from the installed version by mistake.
            new Handler(Looper.getMainLooper()).postDelayed(() -> tries.delete(), SETTLED_MS);
            return chosen = l;
        } catch (Exception | LinkageError e) {
            return chosen = installed;
        }
    }

    static ClassLoader loader(File apk) {
        return new DexClassLoader(apk.getPath(), null, null, Context.class.getClassLoader());
    }

    /** The version code that build.sh wrote into an app file. */
    static int code(ClassLoader l) throws IOException {
        try (InputStream in = l.getResourceAsStream("assets/build.txt")) {
            if (in == null) throw new IOException("no build.txt");
            byte[] b = new byte[2000];
            int n = 0;
            for (int more; n < b.length && (more = in.read(b, n, b.length - n)) > 0; ) n += more;
            return Integer.parseInt(new String(b, 0, n, "UTF-8").split("\n", -1)[4].trim());
        }
    }

    private static File tries(File apk) { return new File(apk.getPath() + ".tries"); }

    static File bad(File folder, int code) { return new File(folder, code + ".bad"); }

    /** The newest downloaded version worth running, or null for the installed one. Counts this as a try. */
    static File pick(File folder, int installed) throws IOException {
        while (true) {
            int best = 0;
            File[] files = folder.listFiles();
            if (files != null) for (File f : files) {
                if (!f.getName().matches("[0-9]{1,8}\\.apk")) continue;
                int code = Integer.parseInt(f.getName().replace(".apk", ""));
                if (code <= installed) f.delete();
                else best = Math.max(best, code);
            }
            if (best == 0) return null;
            File apk = file(folder, best), tries = tries(apk);
            if (tries.length() < TRIES) {
                // One byte for each start that hasn't settled yet.
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(tries, true)) { out.write('x'); }
                return apk;
            }
            bad(folder, best).createNewFile();
            tries.delete();
            if (!apk.delete()) return null;
        }
    }
}
