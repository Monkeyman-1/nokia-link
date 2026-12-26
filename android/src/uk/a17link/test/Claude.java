package uk.a17link.test;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One conversation with Claude for each key, kept on this phone. */
final class Claude {
    /** Where questions go. Only the tests change this. */
    static String url = "https://api.anthropic.com/v1/messages";

    private static final String HOW = "You are answering on an old Nokia phone with a very small screen, and your answer may be"
        + " read aloud. Answer in one to four short sentences unless asked for more. Write plain text only: no Markdown,"
        + " headings, tables, code blocks, links or emoji. The question was usually spoken and turned into words by a"
        + " phone, so some words may be wrong. Go with the most likely meaning, and ask only if you really can't tell.";
    /** Old turns are read again with every question, so a long conversation is cut back to this many messages. */
    private static final int KEEP = 12, MOST = 40;

    /** Something went wrong, in words that make sense on the Nokia. */
    static final class Trouble extends Exception {
        Trouble(String s) { super(s); }
    }

    private final Context c;
    private volatile HttpURLConnection open;
    private volatile int asked; // goes up with every question and every cancel

    Claude(Context c) { this.c = c; }

    private File file(int key) { return new File(c.getFilesDir(), "talk-" + key + ".json"); }

    void forget(int key) {
        cancel();
        file(key).delete();
    }

    void cancel() {
        asked++;
        HttpURLConnection o = open;
        if (o != null) new Thread(o::disconnect).start();
    }

    /** Asks and waits for the answer. Null means it was cancelled. Not for the main thread. */
    String ask(int key, String question) throws Trouble {
        int mine = ++asked;
        if (Setup.claudeKey(c).isEmpty()) throw new Trouble("Add your Claude key in the A17 app first.");
        int model = Setup.model(c);
        try {
            JSONArray talk = load(key);
            if (talk.length() > MOST) talk = words(talk, KEEP);
            talk.put(message("user", question));
            JSONObject answer;
            try {
                answer = send(key, model, talk);
            } catch (Refused e) {
                // Claude's own notes from earlier turns only work with the same account, model and instructions.
                // If those have changed, go on with the words alone.
                if (e.code != 400 || talk.length() < 2 || mine != asked) throw e;
                Results.log(c, "Claude: went on with only the words of the conversation");
                talk = words(talk, talk.length());
                answer = send(key, model, talk);
            }
            if (mine != asked) return null;
            JSONObject use = answer.optJSONObject("usage");
            if (use != null) {
                Setup.spend(c, model, use.optLong("input_tokens"), use.optLong("cache_read_input_tokens"),
                    use.optLong("output_tokens"), use.optLong("cache_creation_input_tokens"));
            }
            String stop = answer.optString("stop_reason");
            if (stop.equals("refusal")) throw new Trouble("Claude can't help with that one. Try asking another way.");
            JSONArray content = answer.getJSONArray("content");
            String text = text(content);
            if (text.isEmpty()) throw new Trouble("Claude sent an empty answer. Try again.");
            talk.put(new JSONObject().put("role", "assistant").put("content", content));
            save(key, talk);
            return stop.equals("max_tokens") ? text + "..." : text;
        } catch (Refused e) {
            if (mine != asked) return null;
            Results.log(c, "Claude refused: " + e.code + " " + e.getMessage());
            throw new Trouble(e.words());
        } catch (IOException e) {
            if (mine != asked) return null;
            Results.log(c, "Claude could not be reached: " + e.getClass().getSimpleName());
            throw new Trouble("The A17 couldn't reach Claude. Is it online?");
        } catch (JSONException e) {
            throw new Trouble("Claude's answer made no sense. Try again.");
        }
    }

    /** The last answer on this key, or an empty text. */
    String last(int key) {
        try {
            JSONArray talk = load(key);
            return talk.length() == 0 ? "" : text(talk.getJSONObject(talk.length() - 1).getJSONArray("content"));
        } catch (JSONException e) {
            return "";
        }
    }

    private static final class Refused extends IOException {
        final int code;

        Refused(int code, String kind) {
            super(kind);
            this.code = code;
        }

        String words() {
            switch (code) {
                case 401: return "Claude didn't accept your key. Check it in the A17 app.";
                case 402: return "Your Claude credit has run out. Add more on the Claude Console website.";
                case 403: return "Your Claude key isn't allowed to do this.";
                case 404: return "That Claude model isn't there. Choose another in the A17 app.";
                case 429: return "Too many questions, or your spending limit was reached. Try again in a minute.";
                case 500: case 529: return "Claude is very busy. Try again in a minute.";
                default: return getMessage().contains("credit") ? "Your Claude credit has run out. Add more on the Claude Console website."
                    : "Claude didn't accept the question (error " + code + ").";
            }
        }
    }

    private JSONObject send(int key, int model, JSONArray talk) throws IOException, JSONException {
        String about = Setup.about(c, key), name = Setup.name(c, key);
        String system = HOW + (name.isEmpty() ? "" : "\n\nThis conversation belongs to a project called \"" + name + "\".")
            + (about.isEmpty() ? "" : "\n\nAbout the project:\n" + about);
        JSONObject ask = new JSONObject().put("model", Setup.MODELS[model]).put("max_tokens", 4096)
            .put("system", system).put("messages", talk)
            .put("output_config", new JSONObject().put("effort", "low"))
            .put("cache_control", new JSONObject().put("type", "ephemeral"));
        boolean second = !Setup.MODELS[model].contains("haiku"); // Haiku has nobody to stand in for it.
        if (second) ask.put("fallbacks", "default");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        open = h;
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(90000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("content-type", "application/json");
            h.setRequestProperty("x-api-key", Setup.claudeKey(c));
            h.setRequestProperty("anthropic-version", "2026-10-21");
            if (second) h.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
            byte[] body = ask.toString().getBytes("UTF-8");
            h.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = h.getOutputStream()) { out.write(body); }
            int code = h.getResponseCode();
            String got = read(code < 400 ? h.getInputStream() : h.getErrorStream());
            if (code == 200) return new JSONObject(got);
            String why = "";
            try {
                JSONObject e = new JSONObject(got).optJSONObject("error");
                if (e != null) why = e.optString("type") + ": " + e.optString("message");
            } catch (JSONException e) {
                // The number says enough.
            }
            throw new Refused(code, why.length() > 200 ? why.substring(0, 200) : why);
        } finally {
            open = null;
            h.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = i.read(b)) > 0; ) all.write(b, 0, n);
            return all.toString("UTF-8");
        }
    }

    private static JSONObject message(String role, String text) throws JSONException {
        return new JSONObject().put("role", role).put("content",
            new JSONArray().put(new JSONObject().put("type", "text").put("text", text)));
    }

    private static String text(JSONArray content) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject o = content.optJSONObject(i);
            if (o != null && o.optString("type").equals("text")) s.append(o.optString("text"));
        }
        return s.toString().trim();
    }

    /** The end of a conversation, with only what was said. It starts with a question. */
    static JSONArray words(JSONArray talk, int most) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, talk.length() - most); i < talk.length(); i++) {
            JSONObject m = talk.getJSONObject(i);
            String role = m.getString("role"), text = text(m.getJSONArray("content"));
            if (text.isEmpty() || out.length() == 0 && !role.equals("user")) continue;
            out.put(message(role, text));
        }
        return out;
    }

    private JSONArray load(int key) {
        try {
            return new JSONArray(new String(Files.readAllBytes(file(key).toPath()), "UTF-8"));
        } catch (IOException | JSONException e) {
            return new JSONArray();
        }
    }

    private void save(int key, JSONArray talk) throws IOException {
        File next = new File(c.getFilesDir(), "talk-new");
        try (FileOutputStream f = new FileOutputStream(next)) { f.write(talk.toString().getBytes("UTF-8")); }
        if (!next.renameTo(file(key))) throw new IOException("could not keep the conversation");
    }
}
