package link;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Puts a new Nokia app where the old one is, so that no second copy appears. It only ever writes or deletes files
 * with this app's own name, and an old copy goes only once the new one has been read back whole.
 */
public final class Swap {
    /** The name the A17 sends it under, or that name with the number a phone adds to a second copy. */
    private static final Pattern OURS = Pattern.compile("A17LinkTest[ _~-]?(\\(\\d+\\)|\\d{1,3})?\\.jar", Pattern.CASE_INSENSITIVE);
    private static final int FOLDERS = 60, DEEP = 4;

    /** For the results log: which folders the Nokia showed. No file names, because those are private. */
    public final List<String> folders = new ArrayList<>();
    public String said = "";

    private final Obex nokia;
    private final List<List<String>> places = new ArrayList<>();

    public Swap(Obex nokia) { this.nokia = nokia; }

    /** True if the Nokia now has this app and no other copy of it. */
    public boolean run(byte[] app) throws IOException {
        look();
        if (places.isEmpty()) {
            said = "The Nokia doesn't show its apps over file transfer";
            return false;
        }
        List<String> home = null;
        String kept = null;
        String why = "";
        for (List<String> p : places) {
            go(p);
            List<String> before = ours();
            for (String old : before) {
                try {
                    nokia.write(old, app);
                } catch (Obex.Refused e) {
                    why = e.getMessage();
                }
                kept = same(app);
                if (kept != null) break;
                tidy(before);
            }
            if (kept != null) {
                home = p;
                break;
            }
        }
        if (kept == null) {
            said = "The Nokia kept the old app" + (why.isEmpty() ? "" : ": " + why);
            return false;
        }
        int gone = 0, left = 0;
        for (List<String> p : places) {
            go(p);
            for (String name : ours()) {
                if (p == home && name.equals(kept)) continue;
                try {
                    nokia.delete(name);
                    gone++;
                } catch (Obex.Refused e) {
                    left++;
                }
            }
        }
        said = "The new app is in place of the old one. Other copies deleted: " + gone + (left == 0 ? "" : ". Could not delete: " + left);
        return left == 0;
    }

    /** Removes what a failed try left behind in the open folder. */
    private void tidy(List<String> before) throws IOException {
        for (String name : ours()) {
            if (before.contains(name)) continue;
            try {
                nokia.delete(name);
            } catch (Obex.Refused e) {
                // It stays, which does no harm.
            }
        }
    }

    /** The file in the open folder that is exactly this app, or null. */
    private String same(byte[] app) throws IOException {
        for (String name : ours()) {
            try {
                if (Arrays.equals(app, nokia.read(name))) return name;
            } catch (Obex.Refused e) {
                // This one can't be read, so it can't be trusted to be the new one.
            }
        }
        return null;
    }

    private List<String> ours() throws IOException {
        List<String> all = new ArrayList<>();
        for (Obex.Item i : nokia.list()) if (!i.folder && OURS.matcher(i.name).matches()) all.add(i.name);
        return all;
    }

    private void go(List<String> path) throws IOException {
        nokia.top();
        for (String f : path) nokia.open(f);
    }

    private void look() throws IOException {
        List<List<String>> next = new ArrayList<>();
        next.add(new ArrayList<>());
        for (int i = 0; i < next.size() && i < FOLDERS; i++) {
            List<String> path = next.get(i);
            try {
                go(path);
                boolean here = false;
                for (Obex.Item x : nokia.list()) {
                    if (x.name.equals(".") || x.name.equals("..") || x.name.isEmpty()) continue;
                    if (!x.folder) {
                        here |= OURS.matcher(x.name).matches();
                    } else if (path.size() < DEEP) {
                        List<String> p = new ArrayList<>(path);
                        p.add(x.name);
                        next.add(p);
                    }
                }
                if (here) places.add(path);
                if (path.size() == 1) folders.add(path.get(0) + (here ? " (has the app)" : ""));
                else if (here) folders.add(String.join("/", path) + " (has the app)");
            } catch (Obex.Refused e) {
                if (path.isEmpty()) throw e;
                folders.add(path.get(path.size() - 1) + " (closed)");
            }
        }
    }
}
