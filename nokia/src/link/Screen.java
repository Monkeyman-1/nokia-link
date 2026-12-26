package link;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** Everything the Nokia shows, and what each key does. */
final class Screen extends Canvas {
    private static final int HOME = 0, NOTE = 1, CALL = 2, RECORD = 3, FIND = 4, TALK = 5;
    private static final int LEFT = -6, RIGHT = -7, MIDDLE = -5;
    /** The green and red keys. Most Nokias keep these to themselves, but if they arrive they should work. */
    private static final int GREEN = -10, RED = -11;
    private static final int INK = 0xffffff, SOFT = 0xc3dcf7;

    private final Phone phone;
    private final Font big = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private final Font bold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private final Font plain = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
    private final Font small = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_SMALL);

    private volatile int view = HOME;
    private volatile String title = "";
    private volatile String text = "";
    private volatile long recordingSince;

    Screen(Phone phone) {
        this.phone = phone;
        setFullScreenMode(true);
    }

    // ---- Changes coming from the phone ----

    void message(String who, String what) {
        if (view == CALL || view == TALK || view == RECORD) return;
        show(NOTE, who, what);
    }

    void call(String who) { show(CALL, who, ""); }

    void callEnded() {
        // Not straight back to the start, where the same key means Exit.
        if (view == CALL || view == TALK) show(NOTE, "WhatsApp call", "The call has ended");
    }

    void inCall(String who) { show(TALK, who, TALK_HELP); }

    private static final String TALK_HELP = "Talk on the A17. To hang up, press the big middle button, not the red key.";

    boolean talking() { return view == TALK; }

    boolean ringing() { return view == CALL; }

    void recording(long since) {
        recordingSince = since;
        repaint();
    }

    void reply(String s) {
        if (view == CALL) return;
        recordingSince = 0;
        if (view == TALK) show(TALK, title, s);
        else show(view == FIND ? FIND : NOTE, view == HOME ? "A17" : title, s);
    }

    private void show(int v, String t, String s) {
        title = t;
        text = s;
        view = v;
        repaint();
    }

    // ---- Keys ----

    protected void keyPressed(int key) {
        boolean middle = key == MIDDLE || (key < 0 && key != LEFT && key != RIGHT && getGameAction(key) == FIRE);
        switch (view) {
            case CALL:
                if (key == LEFT || key == GREEN || key == KEY_NUM1) {
                    phone.sendLater(Wire.ANSWER);
                    answeredAt = System.currentTimeMillis();
                    show(TALK, title, "Answering on the A17");
                    phone.silence();
                } else if (key == RIGHT || key == RED || key == KEY_NUM3) {
                    phone.sendLater(Wire.DECLINE);
                    show(NOTE, "WhatsApp call", "Declining on the A17");
                    phone.silence();
                }
                break;
            case TALK:
                if (middle && System.currentTimeMillis() - answeredAt < 1500) break; // pressed twice
                if (middle || key == RIGHT || key == RED || key == KEY_NUM3) {
                    phone.sendLater(Wire.HANG_UP);
                    show(TALK, title, "Hanging up");
                } else if (key == LEFT) {
                    show(HOME, "", "");
                }
                break;
            case RECORD:
                if (middle || key == KEY_NUM1) phone.finishRecording();
                break;
            case FIND:
                if (middle || key == RIGHT || key == KEY_NUM0) {
                    phone.sendLater(Wire.FIND_STOP);
                    show(HOME, "", "");
                }
                break;
            case NOTE:
                if (key == KEY_NUM1 || key == KEY_NUM2) startRecording(key == KEY_NUM2);
                else show(HOME, "", "");
                break;
            default:
                if (key == RIGHT) {
                    // A key pressed once too often must not close the app.
                    long now = System.currentTimeMillis();
                    if (now - exitAsked < 5000 && now - exitAsked > 400) phone.app.quit();
                    else if (now - exitAsked >= 5000) exitAsked = now;
                    repaint();
                }
                else if (key == KEY_NUM1 || key == KEY_NUM2 || middle) startRecording(key == KEY_NUM2);
                else if (key == KEY_NUM0) {
                    if (!phone.linked()) break;
                    phone.sendLater(Wire.FIND);
                    show(FIND, "Find my A17", "Ringing your A17");
                }
                break;
        }
    }

    private void startRecording(boolean clear) {
        if (!phone.linked()) return;
        recordingSince = 0;
        show(RECORD, "Speech test", "");
        phone.record(clear);
    }

    private volatile long exitAsked;
    private volatile long answeredAt;

    private String exit() { return System.currentTimeMillis() - exitAsked < 5000 ? "Exit?" : "Exit"; }

    // ---- Drawing ----

    protected void paint(Graphics g) {
        int w = getWidth(), h = getHeight();
        background(g, w, h);
        g.setColor(INK);
        g.setFont(bold);
        g.drawString("A17 Link test", 8, 5, Graphics.LEFT | Graphics.TOP);
        g.setFont(small);
        g.drawString("v" + phone.version(), w - 8, 6, Graphics.RIGHT | Graphics.TOP);
        int y = bold.getHeight() + 12;
        switch (view) {
            case CALL:
                g.setFont(plain);
                y = center(g, "WhatsApp call", y + h / 8, w);
                g.setFont(big);
                y = center(g, title, y + 8, w);
                g.setFont(plain);
                wrap(g, "Use the two keys right under the screen, not the green and red ones.", 10, y + 16, w - 20,
                    h - bold.getHeight() - 14);
                keys(g, "Answer", "", "Decline", w, h);
                break;
            case TALK:
                g.setFont(plain);
                y = center(g, "On a WhatsApp call", y + h / 8, w);
                g.setFont(big);
                y = center(g, title, y + 8, w);
                g.setFont(plain);
                wrap(g, text, 10, y + 16, w - 20, h - bold.getHeight() - 14);
                keys(g, "Back", "Hang up", "", w, h);
                break;
            case RECORD:
                g.setFont(big);
                long since = recordingSince;
                y = center(g, since == 0 ? "Get ready" : "Speak now", y + h / 8, w);
                if (since != 0) {
                    int done = (int) Math.min(Phone.RECORD_MS, System.currentTimeMillis() - since);
                    g.setColor(SOFT);
                    g.drawRect(20, y + 16, w - 41, 14);
                    g.fillRect(22, y + 18, (w - 44) * done / Phone.RECORD_MS, 11);
                    g.setColor(INK);
                    g.setFont(plain);
                    center(g, (Phone.RECORD_MS - done + 999) / 1000 + " seconds left", y + 44, w);
                    repaintSoon();
                }
                keys(g, "", since == 0 ? "" : "Send", "", w, h);
                break;
            case NOTE:
            case FIND:
                y = card(g, title, y, w);
                g.setFont(plain);
                wrap(g, text, 10, y + 10, w - 20, h - bold.getHeight() - 14);
                keys(g, "", view == FIND ? "Stop" : "OK", "", w, h);
                break;
            default:
                home(g, y, w, h);
                break;
        }
    }

    private void home(Graphics g, int y, int w, int h) {
        long at = phone.linkedAt;
        long now = System.currentTimeMillis();
        y = card(g, at == 0 ? phone.status : "Linked for " + time(now - at), y, w) + 8;
        g.setFont(plain);
        int step = plain.getHeight() + 4;
        if (at == 0 && phone.links == 0) {
            // Not linked yet, so show what was tried. This is what to read out when asking for help.
            wrap(g, phone.detail, 10, y, w - 20, h - bold.getHeight() - 14);
            keys(g, "", "", exit(), w, h);
            return;
        }
        g.drawString("Longest: " + time(Math.max(phone.longest, at == 0 ? 0 : now - at)), 10, y, 20);
        g.drawString("Times dropped: " + phone.drops, 10, y + step, 20);
        y += step * 2 + 6;
        g.setColor(SOFT);
        g.drawLine(10, y, w - 10, y);
        g.setColor(INK);
        g.drawString("1  Speech test", 10, y + 8, 20);
        g.drawString("2  Speech test, clear sound", 10, y + 8 + step, 20);
        g.drawString("0  Find my A17", 10, y + 8 + step * 2, 20);
        keys(g, "", at == 0 ? "" : "Speak", exit(), w, h);
    }

    private void background(Graphics g, int w, int h) {
        for (int y = 0; y < h; y += 4) {
            int k = y * 60 / h;
            g.setColor((2 + k / 8 << 16) | (11 + k / 2 << 8) | (36 + k));
            g.fillRect(0, y, w, 4);
        }
    }

    /** The pale blue highlight bar. Returns the space below it. */
    private int card(Graphics g, String s, int y, int w) {
        int h = bold.getHeight() + 12;
        for (int i = 0; i < h; i += 2) {
            int k = i * 60 / h;
            g.setColor((242 - k * 2 << 16) | (250 - k << 8) | 255 - k / 4);
            g.fillRect(6, y + i, w - 12, 2);
        }
        g.setColor(0x04142f);
        g.setFont(bold);
        g.drawString(fit(s, bold, w - 28), 14, y + 6, 20);
        g.setColor(INK);
        return y + h;
    }

    private void keys(Graphics g, String l, String c, String r, int w, int h) {
        g.setColor(INK);
        g.setFont(plain);
        g.drawString(l, 8, h - 4, Graphics.LEFT | Graphics.BOTTOM);
        g.drawString(r, w - 8, h - 4, Graphics.RIGHT | Graphics.BOTTOM);
        g.setFont(bold);
        g.drawString(c, w / 2, h - 4, Graphics.HCENTER | Graphics.BOTTOM);
    }

    private int center(Graphics g, String s, int y, int w) {
        g.drawString(fit(s, g.getFont(), w - 16), w / 2, y, Graphics.HCENTER | Graphics.TOP);
        return y + g.getFont().getHeight();
    }

    private void wrap(Graphics g, String s, int x, int y, int width, int bottom) {
        Font f = g.getFont();
        Vector words = new Vector();
        int from = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == ' ' || s.charAt(i) == '\n') {
                if (i > from) words.addElement(s.substring(from, i));
                from = i + 1;
            }
        }
        String line = "";
        for (int i = 0; i <= words.size(); i++) {
            String word = i < words.size() ? (String) words.elementAt(i) : null;
            if (word != null && f.stringWidth(line.length() == 0 ? word : line + " " + word) <= width) {
                line = line.length() == 0 ? word : line + " " + word;
                continue;
            }
            if (line.length() > 0) {
                if (y + f.getHeight() > bottom) return;
                g.drawString(line, x, y, 20);
                y += f.getHeight() + 2;
            }
            line = word == null ? "" : fit(word, f, width);
        }
    }

    private static String fit(String s, Font f, int width) {
        if (f.stringWidth(s) <= width) return s;
        while (s.length() > 1 && f.stringWidth(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private static String time(long ms) {
        long s = ms / 1000;
        long m = s / 60;
        String ss = s % 60 < 10 ? "0" + s % 60 : "" + s % 60;
        if (m < 60) return m + ":" + ss;
        return m / 60 + ":" + (m % 60 < 10 ? "0" : "") + m % 60 + ":" + ss;
    }

    private void repaintSoon() {
        new Thread(new Runnable() {
            public void run() {
                Phone.pause(200);
                repaint();
            }
        }).start();
    }
}
