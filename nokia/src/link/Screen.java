package link;

import java.io.IOException;
import java.util.Calendar;
import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;

/** Everything the Nokia shows, and what each key does. */
final class Screen extends Canvas implements CommandListener {
    // What is on screen
    private static final int OPENING = 0, HOME = 1, LISTEN = 2, ANSWER = 3, MESSAGES = 4, MESSAGE = 5, CALL = 6,
        TALKING = 7, FIND = 8, MORE = 9, SETTINGS = 10, TEXT = 11, CAMERA = 12, WEATHER = 13, WEEK = 14, CALENDAR = 15, GYM = 16, PLAN = 17;
    // How far a question has got
    private static final int SENDING = 0, THINKING = 1, DONE = 2, FAILED = 3;

    private static final int LEFT = -6, RIGHT = -7, MIDDLE = -5;
    /** The green and red keys. Most Nokias keep these to themselves, but if they arrive they should work. */
    private static final int GREEN = -10, RED = -11;

    private static final int INK = 0xffffff, SOFT = 0xc3dcf7, DARK = 0x04142f, LINE = 0x3a63a6, NUMBER = 0x9bd4ff,
        DIM = 0x7f8ca3;
    private static final int TOP_LEFT = Graphics.LEFT | Graphics.TOP, TOP_RIGHT = Graphics.RIGHT | Graphics.TOP;

    // Pictures in icons.png
    private static final int ICON = 34, PROJECT_ICONS = 12, MAIL = 12, FINDER = 13, SQUARES = 14, LINK = 15, GEAR = 3, LENS = 11,
        FOLDER = 10, TOOLS = 16, SKY = 20; // the last two count on into tools.png and sky.png

    private static final String[] MENU = {"Talk", "Type a question", "New conversation", "Settings", "Help"};
    private static final String HELP = "Press 1 to 9 to talk to that project. Speak, then press the middle button to send."
        + " Press it again to reply. Keys 1 to 5 without a project open the weather, calendar, gym timer, camera and day plan."
        + "\n\n* shows messages from your A17.\n0 makes your A17 ring.\n# opens More."
        + "\n\nIn Calendar, Copy puts the chosen event in the Nokia's own calendar. To send many at once, use the A17 app. Neither touches what you wrote there yourself."
        + "\n\nThe red key closes this app.";

    private final Phone phone;
    private final Display display;
    private final Font big = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private final Font bold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private final Font plain = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
    private final Font small = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_SMALL);
    private final Font smallBold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_SMALL);

    private final Image back = image("bg"), icons = image("icons"), mail = image("mail"), finder = image("find"),
        logo = image("link"), person = image("person"), digits = image("digits"),
        tools = image("tools"), sky = image("sky"), skyBig = image("skybig");

    private volatile int view = OPENING;
    private volatile int scroll;       // in pixels
    private volatile int most;         // how far this view can scroll
    private volatile String title = "";
    private volatile String text = "";

    // Home
    private final String[] names = new String[9];
    private final int[] pictures = new int[9];
    private volatile String[] saved = new String[0];
    private volatile int at;           // the highlighted key: 0 to 8 are 1 to 9, then star, 0 and hash
    private volatile boolean menu;
    private volatile int menuAt;
    private volatile int battery = -1;
    private volatile long exitAsked;

    // Talking to a project
    private volatile int key;
    private volatile int stage;
    private volatile String question = "";
    private volatile String said = "";
    private volatile long recordingSince;

    // Messages: each is {number, who, app, time, text, can be answered}
    private final Vector notes = new Vector();
    private volatile int noteAt;
    private volatile String[] open;
    private volatile String[] popup;

    // Calls
    private volatile long answeredAt;

    // Weather and calendar, as the A17 sent them. They stay readable while it is away.
    private volatile String[] weather, calendar;
    private volatile String noWeather = "Waiting for your A17", noCalendar = "Waiting for your A17";
    private volatile int eventAt;

    private final Gym gym = new Gym();
    private volatile int gymAt;
    private boolean ticking;

    // Settings
    private volatile boolean readAloud, lightUp = true;
    private volatile int settingAt, moreAt;

    // Typing
    private final Command send = new Command("Send", Command.OK, 1), cancel = new Command("Back", Command.BACK, 2);
    private volatile String typingFor; // a message number, or null for a question

    Screen(Phone phone, Display display) {
        this.phone = phone;
        this.display = display;
        setFullScreenMode(true);
        for (int i = 0; i < 9; i++) names[i] = "";
        String c = phone.config();
        if (c != null) config(c);
        String w = phone.weather(), e = phone.calendar(), y = phone.gym();
        if (w != null) weather(w);
        if (e != null) calendar(e);
        String d = phone.plan();
        if (d != null) plan(d);
        if (y != null) gym.load(y);
        String s = phone.choices();
        if (s != null && s.length() == 2) {
            readAloud = s.charAt(0) == '1';
            lightUp = s.charAt(1) == '1';
        }
    }

    private static Image image(String name) {
        try {
            return Image.createImage("/" + name + ".png");
        } catch (IOException e) {
            return Image.createImage(1, 1);
        }
    }

    // ---- Changes coming from the A17 ----

    void linked() {
        if (view == OPENING) show(HOME);
    }

    void linkEnded() {
        if (view == CALL || view == TALKING) text("WhatsApp call", "The link to your A17 ended. If you are still on the call, end it there.");
        if (view == FIND) show(HOME);
        if (view == ANSWER && stage < DONE) answer(Wire.TROUBLE, key, "The link to your A17 dropped.");
    }

    void config(String s) {
        String[] f = Wire.split(s, 18);
        for (int i = 0; i < 9; i++) {
            names[i] = f[i * 2];
            pictures[i] = Math.max(0, Math.min(PROJECT_ICONS - 1, Wire.number(f[i * 2 + 1], 0)));
        }
        Vector v = new Vector();
        for (int i = 18; i < f.length && v.size() < 9; i++) if (f[i].length() > 0) v.addElement(f[i]);
        String[] all = new String[v.size()];
        v.copyInto(all);
        saved = all;
        repaint();
    }

    /** Returns whether it is worth keeping. */
    boolean weather(String s) {
        String[] f = Wire.split(s, 6);
        boolean good = f[0].length() > 0;
        if (good) weather = f;
        else noWeather = f[1];
        repaint();
        return good;
    }

    boolean calendar(String s) {
        String[] f = Wire.split(s, 3);
        boolean good = f[0].equals("1");
        // Without permission the old events would only mislead.
        calendar = good ? f : null;
        if (!good) noCalendar = f[1];
        repaint();
        return true;
    }

    void plan(String s) {
        String[] f = Wire.split(s, 2);
        plan = f[0].equals("1") ? f : null;
        if (plan == null) noPlan = f[1];
        repaint();
    }

    void battery(int percent) {
        battery = percent;
        repaint();
    }

    void note(String[] f) {
        boolean fresh = f[6].equals("1");
        synchronized (notes) {
            remove(f[0]);
            notes.insertElementAt(f, 0);
            if (notes.size() > 20) notes.setSize(20);
            if (view == MESSAGES && noteAt > 0 && noteAt < notes.size() - 1) noteAt++;
        }
        if (open != null && open[0].equals(f[0])) open = f;
        if (fresh && view != LISTEN && view != CALL && view != TALKING) {
            if (lightUp) phone.alert(500);
            if (view == HOME && !menu) popup = f;
        }
        repaint();
    }

    void noteGone(String number) {
        synchronized (notes) {
            remove(number);
            if (noteAt >= notes.size()) noteAt = Math.max(0, notes.size() - 1);
        }
        String[] p = popup;
        if (p != null && p[0].equals(number)) popup = null;
        repaint();
    }

    private void remove(String number) {
        for (int i = notes.size() - 1; i >= 0; i--) {
            if (((String[]) notes.elementAt(i))[0].equals(number)) notes.removeElementAt(i);
        }
    }

    void answer(int kind, int from, String s) {
        if (from != key || (view != ANSWER && view != LISTEN)) return;
        if (view == LISTEN && kind != Wire.TROUBLE) return; // The next question is already being asked.
        if (kind == Wire.HEARD) {
            question = s;
            stage = THINKING;
        } else {
            said = s;
            stage = kind == Wire.SAID ? DONE : FAILED;
            if (view == LISTEN) question = "";
            scroll = 0;
            if (kind == Wire.SAID) {
                if (readAloud) phone.sendLater(Wire.READ, "" + key);
                else phone.alert(150);
            }
            view = ANSWER;
        }
        repaint();
    }

    /** The recording is finished and on its way. */
    void sending(int k) {
        question = "";
        said = "";
        stage = SENDING;
        key = k;
        show(ANSWER);
    }

    void recording(long since) {
        recordingSince = since;
        repaint();
    }

    void call(String who) {
        title = who;
        popup = null;
        menu = false;
        if (view == LISTEN) phone.dropRecording();
        phone.closeCamera();
        phone.hush();
        show(CALL);
        if (display.getCurrent() != this) display.setCurrent(this); // It may cover a half typed answer.
    }

    void inCall(String who) {
        title = who;
        text = "Talk on the A17. To hang up, press the big middle button, not the red key.";
        show(TALKING);
    }

    void callEnded() {
        // Not straight back to the start, where the same key means Exit.
        if (view == CALL || view == TALKING) text("WhatsApp call", "The call has ended.");
    }

    /** How something went on the A17. */
    void reply(String s) {
        if (view == TALKING) {
            text = s;
            repaint();
        } else if (view != CALL && view != LISTEN) {
            text("A17", s);
        }
    }

    void notice(String t, String s) {
        if (view != CALL && view != TALKING && view != LISTEN) text(t, s);
    }

    /** What the camera is doing, or an empty text when it is ready. */
    void camera(String s) {
        if (view != CAMERA) return;
        text = s;
        repaint();
    }

    boolean inCamera() { return view == CAMERA; }

    private void openCamera() {
        text = "Opening the camera";
        show(CAMERA);
        // The picture sits between the heading and the two lines above the keys.
        phone.openCamera(20, 50, getWidth() - 40, (getWidth() - 40) * 3 / 4);
    }

    boolean ringing() { return view == CALL; }

    boolean talking() { return view == TALKING; }

    boolean wantsSound() { return view == ANSWER; }

    private volatile int after = HOME; // where a text goes back to

    private void text(String t, String s) {
        after = HOME;
        title = t;
        text = s;
        show(TEXT);
    }

    private void show(int v) {
        scroll = 0;
        most = 0;
        view = v;
        repaint();
    }

    // ---- Keys ----

    protected void keyRepeated(int k) {
        if (move(k) != 0) keyPressed(k);
    }

    /** Up or left is -1, down or right 1. Number keys also count as arrows in Java, so only real arrows are used. */
    private int move(int k) {
        if (k >= 0 || k == LEFT || k == RIGHT || k == MIDDLE) return 0;
        int a = getGameAction(k);
        return a == UP || a == Canvas.LEFT ? -1 : a == DOWN || a == Canvas.RIGHT ? 1 : 0;
    }

    protected void keyPressed(int k) {
        boolean middle = k == MIDDLE || (k < 0 && k != LEFT && k != RIGHT && getGameAction(k) == FIRE);
        int step = move(k);
        int number = k >= KEY_NUM1 && k <= KEY_NUM9 ? k - KEY_NUM0 : 0;
        phone.hush();
        if (k == KEY_POUND && view != HOME && view != CALL && view != TALKING && view != OPENING) {
            leave();
            show(HOME);
            return;
        }
        switch (view) {
            case OPENING:
                if (k == RIGHT || middle) show(HOME);
                break;
            case HOME:
                if (popup != null) popupKey(k, middle);
                else if (menu) menuKey(k, middle, step, number);
                else homeKey(k, middle, number);
                break;
            case LISTEN:
                if (middle) phone.finishRecording();
                else if (k == RIGHT) {
                    leave();
                    show(HOME);
                }
                break;
            case ANSWER:
                if (step != 0) scroll(step);
                else if (k == RIGHT) {
                    leave();
                    show(HOME);
                } else if (stage >= DONE && middle) talk(key);
                else if (stage == DONE && k == LEFT) phone.sendLater(Wire.READ, "" + key);
                break;
            case MESSAGES:
                messagesKey(k, middle, step);
                break;
            case MESSAGE:
                messageKey(k, middle, step, number);
                break;
            case CALL:
                if (k == LEFT || k == GREEN || k == KEY_NUM1) {
                    phone.sendLater(Wire.ANSWER);
                    answeredAt = System.currentTimeMillis();
                    text = "Answering on the A17";
                    show(TALKING);
                    phone.silence();
                } else if (k == RIGHT || k == RED || k == KEY_NUM3) {
                    phone.sendLater(Wire.DECLINE);
                    text("WhatsApp call", "Declining on the A17");
                    phone.silence();
                }
                break;
            case TALKING:
                if (middle && System.currentTimeMillis() - answeredAt < 1500) break; // pressed twice
                if (middle || k == RIGHT || k == RED || k == KEY_NUM3) {
                    phone.sendLater(Wire.HANG_UP);
                    text = "Hanging up";
                    repaint();
                } else if (k == LEFT) {
                    show(HOME);
                }
                break;
            case FIND:
                if (middle || k == RIGHT || k == KEY_NUM0) {
                    phone.sendLater(Wire.FIND_STOP);
                    show(HOME);
                }
                break;
            case CAMERA:
                if (k == RIGHT) {
                    leave();
                    show(HOME);
                } else if (phone.live()) {
                    phone.stopLive();
                } else if (middle) {
                    phone.snap(false);
                } else if (k == LEFT) {
                    phone.snap(true);
                }
                break;
            case WEATHER:
                if (k == RIGHT) show(HOME);
                else if (k == LEFT && weather != null) show(WEEK);
                else if (middle) openCalendar();
                break;
            case WEEK:
                show(WEATHER);
                break;
            case CALENDAR: {
                int n = events();
                if (k == RIGHT) show(HOME);
                else if (k == LEFT && n > 0) copyCalendar();
                else if (n > 0 && step != 0) eventAt = (eventAt + step + n) % n;
                else if (n > 0 && middle) {
                    int i = Diary.FIRST + eventAt * Diary.EACH;
                    text(day(calendar[i], calendar[i + 1]) + " " + calendar[i + 2], calendar[i + 3]
                        + (calendar[i + 4].length() == 0 ? "" : "\n\n" + calendar[i + 4]));
                    after = CALENDAR;
                }
                repaint();
                break;
            }
            case PLAN:
                planKey(k, middle);
                break;
            case GYM:
                gymKey(k, middle);
                break;
            case MORE:
                if (step != 0) moreAt = (moreAt + step + MORES) % MORES;
                else if (k == RIGHT) show(HOME);
                else if (middle || number > 0 && number <= MORES) more(number > 0 ? number - 1 : moreAt);
                repaint();
                break;
            case SETTINGS:
                if (step != 0) settingAt = (settingAt + 2 + step) % 2;
                else if (k == RIGHT) show(MORE);
                else if (middle || number == 1 || number == 2) {
                    if ((number > 0 ? number - 1 : settingAt) == 0) readAloud = !readAloud;
                    else lightUp = !lightUp;
                    phone.choices((readAloud ? "1" : "0") + (lightUp ? "1" : "0"));
                }
                repaint();
                break;
            default:
                if (step != 0) scroll(step);
                else show(after);
                break;
        }
    }

    /** Stops whatever belongs to the view that is being closed. */
    private void leave() {
        if (view == LISTEN) phone.dropRecording();
        if (view == ANSWER && stage < DONE) phone.sendLater(Wire.STOP_TALK);
        if (view == FIND) phone.sendLater(Wire.FIND_STOP);
        if (view == CAMERA) phone.closeCamera();
    }

    private void scroll(int step) {
        scroll = Math.max(0, Math.min(most, scroll + step * 3 * (plain.getHeight() + 2)));
        repaint();
    }

    private void homeKey(int k, boolean middle, int number) {
        if (k < 0 && k != LEFT && k != RIGHT && !middle) {
            int a = getGameAction(k);
            int d = a == UP ? -3 : a == DOWN ? 3 : a == Canvas.LEFT ? -1 : a == Canvas.RIGHT ? 1 : 0;
            at = (at + d + 12) % 12;
        } else if (k == RIGHT) {
            // A key pressed once too often must not close the app.
            long now = System.currentTimeMillis();
            if (now - exitAsked < 5000 && now - exitAsked > 400) phone.app.quit();
            else if (now - exitAsked >= 5000) exitAsked = now;
        } else if (k == LEFT) {
            menuAt = 0;
            menu = true;
        } else if (number > 0) {
            at = number - 1;
            talk(number);
        } else if (k == KEY_STAR || middle && at == 9) {
            messages();
        } else if (k == KEY_NUM0 || middle && at == 10) {
            if (linkedOrSay()) {
                phone.sendLater(Wire.FIND);
                show(FIND);
            }
        } else if (k == KEY_POUND || middle && at == 11) {
            show(MORE);
        } else if (middle) {
            talk(at + 1);
        }
        repaint();
    }

    private void menuKey(int k, boolean middle, int step, int number) {
        if (step != 0) {
            menuAt = (menuAt + step + MENU.length) % MENU.length;
        } else if (k == RIGHT || k == LEFT) {
            menu = false;
        } else if (middle || number > 0 && number <= MENU.length) {
            menu = false;
            int pick = number > 0 ? number - 1 : menuAt;
            int project = at < 9 ? at + 1 : 1;
            if (pick == 0) {
                talk(project);
            } else if (pick == 1) {
                if (chosen(project)) type(null, names[project - 1]);
            } else if (pick == 2) {
                if (chosen(project)) {
                    phone.sendLater(Wire.NEW_TALK, "" + project);
                    text(names[project - 1], "The next question starts a new conversation.");
                }
            } else if (pick == 3) {
                show(SETTINGS);
            } else {
                text("Help", HELP);
            }
        }
        repaint();
    }

    private void popupKey(int k, boolean middle) {
        String[] p = popup;
        popup = null;
        if (k == LEFT || middle) {
            open = p;
            show(MESSAGE);
        }
        repaint();
    }

    private void messages() {
        noteAt = 0;
        show(MESSAGES);
    }

    private void messagesKey(int k, boolean middle, int step) {
        int n = notes.size();
        if (k == RIGHT) {
            show(HOME);
        } else if (n > 0 && step != 0) {
            noteAt = (noteAt + step + n) % n;
        } else if (n > 0 && (k == KEY_NUM0 || k == LEFT)) {
            synchronized (notes) { notes.removeAllElements(); }
            phone.sendLater(Wire.CLEAR);
        } else if (n > 0 && middle) {
            synchronized (notes) {
                if (noteAt < notes.size()) open = (String[]) notes.elementAt(noteAt);
            }
            show(MESSAGE);
        }
        repaint();
    }

    private void messageKey(int k, boolean middle, int step, int number) {
        boolean can = open[5].equals("1");
        if (step != 0) scroll(step);
        else if (k == RIGHT) show(MESSAGES);
        else if (can && middle) type(open[0], open[1]);
        else if (can && number > 0 && number <= saved.length) answerNote(open[0], saved[number - 1]);
    }

    private void answerNote(String number, String s) {
        if (!linkedOrSay()) return;
        phone.sendLater(Wire.REPLY_TO, Wire.fields(new String[] {number, s}));
        text(open == null ? "Message" : open[1], "Sending: " + s);
    }

    private static final int MORES = 8;
    private static final String[] TOOL = {"Weather", "Calendar", "Gym timer", "Camera", "Day plan"};
    private static final int[] TOOL_ICONS = {TOOLS, TOOLS + 1, TOOLS + 2, LENS, TOOLS + 3};

    private void tool(int n) {
        if (n == 0) {
            show(WEATHER);
            phone.sendLater(Wire.REFRESH, "weather");
        } else if (n == 1) {
            openCalendar();
        } else if (n == 2) {
            show(GYM);
        } else if (n == 3) {
            openCamera();
        } else {
            planDay = 0;
            planAt = -1;
            show(PLAN);
            phone.sendLater(Wire.REFRESH, "plan");
        }
    }

    /** What came of copying the events into the Nokia's own calendar. */
    private volatile String copied;
    private volatile boolean copying;

    /** One at a time, because the Nokia asks permission for each and has no setting to change that. */
    private void copyCalendar() {
        if (copying) return;
        copying = true;
        copied = "Copying to the Nokia's calendar...";
        final String[] c = calendar;
        final int which = eventAt;
        new Thread(new Runnable() {
            public void run() {
                try {
                    copied = phone.copyToDiary(c, which);
                    phone.sendLater(Wire.REPORT, "copying an event. " + copied);
                } finally {
                    copying = false;
                }
                repaint();
            }
        }).start();
    }

    private void openCalendar() {
        eventAt = 0;
        if (!copying) copied = null;
        show(CALENDAR);
        phone.sendLater(Wire.REFRESH, "calendar");
    }

    private void more(int pick) {
        if (pick < TOOL.length) tool(pick);
        else if (pick == 5) show(SETTINGS);
        else if (pick == 6) text("Connection", connection());
        else text("Help", HELP);
    }

    private String connection() {
        long since = phone.linkedAt;
        return phone.status + (since == 0 ? "" : " for " + time(System.currentTimeMillis() - since))
            + ".\nTimes dropped: " + phone.drops + ".\nVersion " + phone.version() + ".\n\n" + phone.detail;
    }

    private boolean linkedOrSay() {
        if (phone.linked()) return true;
        text("Not linked", "Your A17 is off, out of range, or its A17 Link app is stopped.");
        return false;
    }

    private boolean chosen(int project) {
        if (names[project - 1].length() == 0) {
            text("Key " + project, "Nothing is on this key yet. Add a project in the A17 app.");
            return false;
        }
        return linkedOrSay();
    }

    private void talk(int project) {
        if (project <= TOOL.length && names[project - 1].length() == 0) {
            tool(project - 1);
            return;
        }
        if (!chosen(project)) return;
        key = project;
        recordingSince = 0;
        show(LISTEN);
        if (!phone.record(project)) show(HOME);
    }

    // ---- Typing, with the Nokia's own text screen ----

    private void type(String number, String who) {
        typingFor = number;
        TextBox box = new TextBox(who, "", 500, TextField.ANY);
        box.addCommand(send);
        box.addCommand(cancel);
        box.setCommandListener(this);
        display.setCurrent(box);
    }

    public void commandAction(Command c, Displayable d) {
        String s = ((TextBox) d).getString().trim();
        display.setCurrent(this);
        if (c != send || s.length() == 0) return;
        if (typingFor != null) {
            answerNote(typingFor, s);
        } else if (linkedOrSay()) {
            sending(at < 9 ? at + 1 : 1);
            question = s;
            stage = THINKING;
            phone.sendLater(Wire.ASK, Wire.fields(new String[] {"" + key, s}));
        }
    }

    // ---- Drawing ----

    protected void paint(Graphics g) {
        int w = getWidth(), h = getHeight();
        g.setColor(0x020b24);
        g.fillRect(0, 0, w, h);
        g.drawImage(back, 0, 0, TOP_LEFT);
        int y = status(g, w);
        int foot = h - bold.getHeight() - 8;
        switch (view) {
            case OPENING: opening(g, y, w, foot); break;
            case HOME: home(g, y, w, foot); break;
            case LISTEN: listen(g, y, w, foot); break;
            case ANSWER: answer(g, y, w, foot); break;
            case MESSAGES: messages(g, y, w, foot); break;
            case MESSAGE: message(g, y, w, foot); break;
            case CALL: call(g, y, w, foot, "is calling your A17", "", "Answer", "", "Decline"); break;
            case TALKING: call(g, y, w, foot, "On a WhatsApp call", text, "Back", "Hang up", ""); break;
            case FIND: find(g, y, w, foot); break;
            case CAMERA: camera(g, y, w, foot); break;
            case WEATHER: weather(g, y, w, foot); break;
            case WEEK: week(g, y, w, foot); break;
            case CALENDAR: calendar(g, y, w, foot); break;
            case PLAN: plan(g, y, w, foot); break;
            case GYM: gym(g, y, w, foot); break;
            case MORE: more(g, y, w, foot); break;
            case SETTINGS: settings(g, y, w, foot); break;
            default:
                y = heading(g, title, "", y, w);
                g.setFont(plain);
                body(g, text, y + 6, w, foot);
                keys(g, "", "OK", "", w, foot);
                break;
        }
    }

    /** The line at the very top: link, the A17's battery, and the time. */
    private int status(Graphics g, int w) {
        boolean on = phone.linked();
        g.setColor(on ? INK : DIM);
        for (int i = 0; i < 4; i++) g.fillRect(8 + i * 4, 14 - i * 3, 3, 3 + i * 3);
        if (on && battery >= 0) {
            g.drawRect(30, 5, 19, 10);
            g.fillRect(50, 8, 2, 5);
            g.fillRect(32, 7, Math.max(1, 16 * battery / 100), 7);
        }
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.MINUTE);
        g.setColor(INK);
        g.setFont(smallBold);
        g.drawString(two(c.get(Calendar.HOUR_OF_DAY)) + ":" + two(m), w - 7, 3, TOP_RIGHT);
        return Math.max(18, 3 + smallBold.getHeight());
    }

    private int heading(Graphics g, String l, String r, int y, int w) {
        g.setFont(bold);
        g.setColor(INK);
        g.drawString(r, w - 7, y, TOP_RIGHT);
        g.drawString(fit(l, bold, w - 22 - bold.stringWidth(r)), 7, y, TOP_LEFT);
        return y + bold.getHeight() + 2;
    }

    private void opening(Graphics g, int y, int w, int foot) {
        int top = y + (foot - y - 87 - 24 - big.getHeight() - plain.getHeight() - 20) / 2;
        g.drawImage(logo, w / 2, top, Graphics.HCENTER | Graphics.TOP);
        g.setColor(INK);
        g.setFont(big);
        int t = center(g, "A17 Link", top + 97, w);
        g.setFont(small);
        t = center(g, fit(phone.status, small, w - 20), t + 2, w) + 8;
        g.setColor(SOFT);
        g.drawRoundRect(w / 2 - 80, t, 160, 11, 8, 8);
        int slide = (int) (System.currentTimeMillis() / 12 % 112);
        g.setColor(0x4f9df0);
        g.fillRoundRect(w / 2 - 77 + slide, t + 3, 43, 6, 5, 5);
        keys(g, "", "", "Cancel", w, foot);
        repaintSoon(OPENING);
    }

    private void home(Graphics g, int y, int w, int foot) {
        y = heading(g, !phone.linked() ? "Not linked" : battery < 0 ? "A17" : "A17 " + battery + "%", "", y, w);
        int cw = (w - 10) / 3, ch = (foot - y) / 4;
        for (int i = 0; i < 12; i++) {
            int x = 5 + i % 3 * cw, t = y + i / 3 * ch;
            boolean on = i == at;
            String name = i < 9 ? names[i] : i == 9 ? (notes.size() == 0 ? "Messages" : notes.size() == 1 ? "1 message" : notes.size() + " messages")
                : i == 10 ? "Find" : "More";
            boolean tool = i < TOOL.length && name.length() == 0;
            if (tool) name = TOOL[i];
            boolean empty = name.length() == 0;
            if (on) glow(g, x, t, cw - 1, ch - 1);
            g.setFont(smallBold);
            g.setColor(on ? DARK : empty ? DIM : INK);
            g.drawString(i < 9 ? "" + (i + 1) : i == 9 ? "*" : i == 10 ? "0" : "#", x + 5, t + 2, TOP_LEFT);
            if (empty) continue;
            int line = small.getHeight();
            int from = t + Math.max(0, (ch - ICON - line) / 2);
            icon(g, tool ? TOOL_ICONS[i] : i < 9 ? pictures[i] : i == 9 ? MAIL : i == 10 ? FINDER : SQUARES, x + cw / 2 - ICON / 2 + 6, from);
            if (i == 9 && notes.size() > 0) {
                g.setColor(0xe0202c);
                g.fillArc(x + cw / 2 + 14, from - 1, 13, 13, 0, 360);
            }
            g.setColor(on ? DARK : INK);
            g.drawString(fit(name, smallBold, cw - 4), x + cw / 2, from + ICON, Graphics.HCENTER | Graphics.TOP);
        }
        if (popup != null) {
            popup(g, w, foot);
            keys(g, "Show", "", "Back", w, foot);
        } else if (menu) {
            menu(g, w, foot);
            keys(g, "", "Select", "Back", w, foot);
        } else {
            boolean asked = System.currentTimeMillis() - exitAsked < 5000;
            keys(g, "Options", at < 9 && names[at].length() > 0 ? "Talk" : "Open", asked ? "Exit?" : "Exit", w, foot);
        }
    }

    private void menu(Graphics g, int w, int foot) {
        int line = plain.getHeight() + 8, height = MENU.length * line + 8, top = foot - height - 2;
        g.setColor(0x7db8ec);
        g.fillRoundRect(5, top - 1, w - 50, height + 2, 10, 10);
        g.setColor(0x0d2c66);
        g.fillRoundRect(6, top, w - 52, height, 10, 10);
        for (int i = 0; i < MENU.length; i++) {
            int t = top + 4 + i * line;
            if (i == menuAt) glow(g, 10, t, w - 60, line);
            g.setColor(i == menuAt ? DARK : INK);
            g.setFont(bold);
            g.drawString(fit(MENU[i], bold, w - 76), 18, t + 4, TOP_LEFT);
        }
    }

    private void popup(Graphics g, int w, int foot) {
        String[] p = popup;
        if (p == null) return;
        int height = 60 + bold.getHeight() * 2 + small.getHeight() + 30, top = (foot - height) / 2 + 14;
        glow(g, 10, top, w - 20, height);
        g.drawImage(mail, w / 2, top + 8, Graphics.HCENTER | Graphics.TOP);
        g.setColor(DARK);
        g.setFont(bold);
        int t = center(g, p[1], top + 72, w - 30, w / 2);
        g.setFont(small);
        t = center(g, p[2], t, w - 30, w / 2);
        g.setFont(plain);
        center(g, p[4].replace('\n', ' '), t + 4, w - 36, w / 2);
    }

    private static final int[] WAVE = {30, 58, 96, 140, 84, 168, 120, 190, 146, 92, 170, 110, 64, 128, 76, 40};

    private void listen(Graphics g, int y, int w, int foot) {
        y = heading(g, names[key - 1], "" + key, y, w);
        long since = recordingSince, now = System.currentTimeMillis();
        int s = since == 0 ? 0 : (int) ((now - since) / 1000);
        int mid = y + (foot - y) * 2 / 5;
        for (int i = 0; i < WAVE.length; i++) {
            // It moves to show that the phone is listening. The Nokia can't tell apps how loud the sound is.
            int size = since == 0 ? 6 : WAVE[(int) ((i + now / 160) % WAVE.length)] / 2;
            int x = w / 2 - WAVE.length * 6 + i * 12;
            for (int k = 0; k < size; k += 4) {
                int c = k * 160 / size;
                g.setColor((232 - c << 16) | (246 - c * 6 / 10 << 8) | 255 - c / 8);
                g.fillRect(x, mid - size / 2 + k, 8, Math.min(4, size - k));
            }
        }
        int t = mid + 54;
        if (t + 46 + plain.getHeight() > foot) t = foot - 46 - plain.getHeight();
        clock(g, s, t, w);
        g.setFont(plain);
        g.setColor(INK);
        center(g, since == 0 ? "Get ready" : Phone.RECORD_MS / 1000 - s <= 5 ? "Nearly out of time" : "Listening", t + 46, w);
        keys(g, "", since == 0 ? "" : "Send", "Cancel", w, foot);
        repaintSoon(LISTEN);
    }

    private void clock(Graphics g, int s, int y, int w) {
        String t = Gym.clock(s);
        int x = w / 2 - (t.length() * 26 - 12) / 2;
        for (int i = 0; i < t.length(); i++) {
            int d = t.charAt(i) == ':' ? 10 : t.charAt(i) - '0';
            int cut = d == 10 ? 6 : 0;
            g.setClip(x, y, 26 - 2 * cut, 46);
            g.drawImage(digits, x - d * 26 - cut, y, TOP_LEFT);
            x += 26 - 2 * cut;
        }
        g.setClip(0, 0, getWidth(), getHeight());
    }

    private void answer(Graphics g, int y, int w, int foot) {
        y = heading(g, names[key - 1], "" + key, y, w) + 2;
        g.setClip(0, y, w, foot - y);
        int t = y - scroll;
        if (question.length() > 0) t = bubble(g, question, t, w) + 8;
        g.setFont(plain);
        g.setColor(INK);
        if (stage >= DONE) {
            t = wrap(g, said, 8, t, w - 16, true);
            limit(t + scroll, foot);
        } else {
            int dots = (int) (System.currentTimeMillis() / 400 % 4);
            g.drawString((stage == SENDING ? "Sending" : "Thinking") + "....".substring(0, dots), 8, t, TOP_LEFT);
            repaintSoon(ANSWER);
        }
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, foot);
        keys(g, stage == DONE ? "Read" : "", stage < DONE ? "" : stage == DONE ? "Reply" : "Try again",
            stage < DONE ? "Cancel" : "Back", w, foot);
    }

    private void messages(Graphics g, int y, int w, int foot) {
        String[][] all;
        synchronized (notes) {
            all = new String[notes.size()][];
            notes.copyInto(all);
        }
        y = heading(g, "Messages", all.length == 0 ? "" : "" + all.length, y, w) + 2;
        if (all.length == 0) {
            g.setFont(plain);
            g.setColor(SOFT);
            center(g, "No new messages", y + (foot - y) / 3, w);
            keys(g, "", "", "Back", w, foot);
            return;
        }
        String[][] rows = new String[all.length][];
        int[] pics = new int[all.length];
        for (int i = 0; i < all.length; i++) {
            rows[i] = new String[] {all[i][1], all[i][4].replace('\n', ' '), all[i][3]};
            pics[i] = MAIL;
        }
        list(g, rows, pics, Math.min(noteAt, all.length - 1), y, w, foot);
        keys(g, "Clear", "Open", "Back", w, foot);
    }

    private void message(Graphics g, int y, int w, int foot) {
        String[] m = open;
        y = heading(g, m[1], m[3], y, w) + 2;
        g.setClip(0, y, w, foot - y);
        int t = bubble(g, m[4], y - scroll, w) + 4;
        boolean can = m[5].equals("1");
        int line = plain.getHeight() + 9;
        if (can) {
            String[] all = saved;
            for (int i = 0; i < all.length; i++) {
                g.setFont(bold);
                g.setColor(NUMBER);
                g.drawString("" + (i + 1), 13, t + 4, TOP_LEFT);
                g.setColor(INK);
                g.setFont(plain);
                g.drawString(fit(all[i], plain, w - 50), 36, t + 4, TOP_LEFT);
                t += line;
                g.setColor(LINE);
                g.drawLine(7, t - 1, w - 12, t - 1);
            }
        } else {
            g.setFont(small);
            g.setColor(SOFT);
            t = wrap(g, m[2] + " doesn't take answers from here.", 8, t + 4, w - 16, true);
        }
        limit(t + scroll, foot);
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, foot);
        keys(g, "", can ? "Type" : "", "Back", w, foot);
    }

    private void call(Graphics g, int y, int w, int foot, String line, String help, String l, String c, String r) {
        y = heading(g, "WhatsApp call", "", y, w);
        boolean room = foot - y > 100 + big.getHeight() + plain.getHeight() * (help.length() > 0 ? 5 : 2) + 16;
        int t = y + 6;
        if (room) {
            g.drawImage(person, w / 2, t, Graphics.HCENTER | Graphics.TOP);
            t += 106;
        }
        g.setColor(INK);
        g.setFont(big);
        t = center(g, title, t, w);
        g.setFont(plain);
        t = center(g, line, t, w);
        g.setFont(small);
        g.setColor(SOFT);
        wrap(g, help.length() > 0 ? help : "Use the two keys right under the screen.", 10, t + 4, w - 20, true);
        keys(g, l, c, r, w, foot);
    }

    private void find(Graphics g, int y, int w, int foot) {
        y = heading(g, "Find my A17", "", y, w);
        int t = y + (foot - y - 87 - big.getHeight() - small.getHeight() - 14) / 2;
        g.drawImage(finder, w / 2, t, Graphics.HCENTER | Graphics.TOP);
        g.setColor(INK);
        g.setFont(bold);
        t = center(g, "Ringing your A17", t + 97, w);
        g.setFont(small);
        center(g, "It rings even on silent", t + 2, w);
        keys(g, "", "Stop", "Back", w, foot);
    }

    // ---- Weather and calendar ----

    private static int number(Calendar c) {
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    /** The A17's name for a day, or Today or Tomorrow. Worked out here, because the news may be from yesterday. */
    private static String day(String number, String name) {
        Calendar c = Calendar.getInstance();
        int n = Wire.number(number, 0);
        if (n == number(c)) return "Today";
        c.setTime(new java.util.Date(System.currentTimeMillis() + 24 * 3600 * 1000L));
        return n == number(c) ? "Tomorrow" : name;
    }

    private static String updated(String day, String time) {
        int n = Wire.number(day, 0);
        boolean today = n == number(Calendar.getInstance());
        return "Updated " + (today ? "" : n % 100 + "." + n / 100 % 100 + ". ") + time;
    }

    private int events() { return calendar == null ? 0 : (calendar.length - Diary.FIRST) / Diary.EACH; }

    // ---- Day plan ----

    private static final int PART = 6; // fields for each part of a day, as in Wire.PLAN
    private static final String[] WEEKDAYS = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
    private volatile String[] plan;
    private volatile String noPlan = "Waiting for your A17";
    /** Days from today, and the chosen part of it. Minus one goes to what is on now. */
    private volatile int planDay, planAt;

    private static Calendar daysOn(int days) {
        Calendar c = Calendar.getInstance();
        c.setTime(new java.util.Date(System.currentTimeMillis() + days * 24 * 3600 * 1000L));
        return c;
    }

    /** Where the parts of this day are in the plan. */
    private static int[] parts(String[] p, int days) {
        if (p == null) return new int[0];
        String day = "" + number(daysOn(days));
        int n = 0;
        for (int i = 1; i + PART <= p.length; i += PART) if (p[i].equals(day)) n++;
        int[] all = new int[n];
        n = 0;
        for (int i = 1; i + PART <= p.length; i += PART) if (p[i].equals(day)) all[n++] = i;
        return all;
    }

    private static int minutes(String s) { return Wire.number(s.substring(0, 2), 0) * 60 + Wire.number(s.substring(2), 0); }

    private static int minutesNow() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** Which part is on at this minute of the day. The one that began last wins, so an appointment beats the usual plan. */
    private static int on(String[] p, int[] parts, int now) {
        int on = -1;
        for (int i = 0; i < parts.length; i++) {
            int at = parts[i];
            if (p[at + 1].length() < 4 || minutes(p[at + 1]) > now) continue;
            if (p[at + 2].length() < 4 || minutes(p[at + 2]) > now) on = i;
        }
        return on;
    }

    private static int next(String[] p, int[] parts) {
        int now = minutesNow();
        for (int i = 0; i < parts.length; i++) if (p[parts[i] + 1].length() == 4 && minutes(p[parts[i] + 1]) > now) return i;
        return -1;
    }

    private static String clock(String s) { return s.length() < 4 ? "" : s.substring(0, 2) + ":" + s.substring(2); }

    private static String lasting(int minutes) {
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }

    private String planLine() {
        String[] p = plan;
        if (p == null) return noPlan;
        int[] all = parts(p, 0);
        int on = on(p, all, minutesNow()), next = next(p, all);
        return on >= 0 ? "Now: " + p[all[on] + 3] : next >= 0 ? clock(p[all[next] + 1]) + " " + p[all[next] + 3] : "Nothing more today";
    }

    /** The chosen part, which follows the clock until a key is pressed. */
    private int planAt(String[] p, int[] all) {
        if (planAt >= 0) return Math.min(planAt, all.length - 1);
        if (planDay > 0) return 0;
        int on = on(p, all, minutesNow()), next = next(p, all);
        return on >= 0 ? on : next >= 0 ? next : all.length - 1;
    }

    /** What is on in an hour, which can be tomorrow. */
    private static String inAnHour(String[] p) {
        int then = minutesNow() + 60, days = then / (24 * 60);
        int[] all = parts(p, days);
        int on = on(p, all, then % (24 * 60));
        return on < 0 ? "Nothing planned" : p[all[on] + 3];
    }

    /** One line of the box at the top of today. */
    private int answer(Graphics g, String when, String what, String note, int y, int w) {
        g.setFont(small);
        g.setColor(NUMBER);
        g.drawString(when, 10, y, TOP_LEFT);
        g.setColor(SOFT);
        g.drawString(note, w - 12, y, TOP_RIGHT);
        y += small.getHeight();
        g.setFont(bold);
        g.setColor(INK);
        g.drawString(fit(what, bold, w - 22), 10, y, TOP_LEFT);
        return y + bold.getHeight() + 4;
    }

    private void planKey(int k, boolean middle) {
        String[] p = plan;
        int[] all = parts(p, planDay);
        int a = k < 0 && k != LEFT && k != RIGHT && !middle ? getGameAction(k) : 0;
        if (k == RIGHT) show(HOME);
        else if (a == Canvas.LEFT || a == Canvas.RIGHT) {
            planDay = (planDay + (a == Canvas.LEFT ? 6 : 1)) % 7;
            planAt = -1;
        } else if (k == LEFT) {
            planDay = 0;
            planAt = -1;
        } else if (all.length > 0 && (a == UP || a == DOWN)) {
            planAt = (planAt(p, all) + (a == UP ? all.length - 1 : 1)) % all.length;
        } else if (all.length > 0 && middle) {
            int i = all[planAt(p, all)];
            text(p[i + 1].length() == 0 ? "All day" : clock(p[i + 1]) + (p[i + 2].length() == 0 ? "" : " to " + clock(p[i + 2])),
                p[i + 3] + (p[i + 4].length() == 0 ? "" : "\n\n" + p[i + 4]) + (p[i + 5].equals("1") ? "\n\nFrom your calendar" : ""));
            after = PLAN;
        }
        repaint();
    }

    private void plan(Graphics g, int y, int w, int foot) {
        String[] p = plan;
        int days = planDay;
        int[] all = parts(p, days);
        Calendar c = daysOn(days);
        y = heading(g, days == 0 ? "Today" : days == 1 ? "Tomorrow" : WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1],
            c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1), y, w) + 2;
        g.setFont(small);
        int line = small.getHeight(), last = foot - line - 4;
        g.setColor(SOFT);
        g.drawString("Left or right: other days", 8, last + 1, TOP_LEFT);
        if (all.length == 0) {
            g.setFont(plain);
            body(g, p == null ? noPlan : "Nothing planned.", y + 6, w, last);
            keys(g, days == 0 ? "" : "Today", "", "Back", w, foot);
            return;
        }
        int at = planAt(p, all), on = days == 0 ? on(p, all, minutesNow()) : -1, next = days == 0 ? next(p, all) : -1, now = minutesNow();
        if (days == 0) {
            String to = on < 0 ? "" : p[all[on] + 2];
            y = answer(g, "Now", on < 0 ? "Nothing planned" : p[all[on] + 3], to.length() < 4 ? "" : lasting(minutes(to) - now) + " left", y, w);
            y = answer(g, "In an hour", inAnHour(p), "", y, w);
            g.setColor(LINE);
            g.drawLine(7, y, w - 8, y);
            y += 4;
        }
        int row = bold.getHeight() + line + 6, fits = Math.max(1, (last - y) / row);
        int first = Math.max(0, Math.min(at - fits / 2, all.length - fits));
        int x = 20 + bold.stringWidth("00:00");
        for (int i = first; i < all.length && i < first + fits; i++) {
            int t = y + (i - first) * row, f = all[i];
            boolean chosen = i == at;
            if (chosen) glow(g, 4, t, w - 14, row - 2);
            String from = p[f + 1], to = p[f + 2];
            boolean over = days == 0 && i != on && from.length() == 4 && minutes(to.length() == 4 ? to : from) <= now;
            g.setColor(p[f + 5].equals("1") ? 0x5fc13a : 0x4aa3ff); // green for the calendar, blue for the usual week
            g.fillRect(x - 6, t + 5, 3, row - 12);
            g.setFont(bold);
            g.setColor(chosen ? DARK : over ? DIM : INK);
            g.drawString(from.length() == 0 ? "All" : clock(from), 10, t + 2, TOP_LEFT);
            g.drawString(fit(p[f + 3], bold, w - x - 16), x + 2, t + 2, TOP_LEFT);
            String note = i == on ? "Now"
                : i == next ? "Next, in " + lasting(minutes(from) - now) : p[f + 4];
            g.setFont(small);
            g.setColor(chosen ? DARK : over ? DIM : SOFT);
            g.drawString(from.length() == 0 ? "day" : clock(to), 10, t + 2 + bold.getHeight(), TOP_LEFT);
            g.drawString(fit(note, small, w - x - 16), x + 2, t + 2 + bold.getHeight(), TOP_LEFT);
        }
        if (all.length > fits) track(g, y, w, last, first, fits, all.length);
        keys(g, days == 0 ? "" : "Today", "Open", "Back", w, foot);
    }

    private String nextEvent() {
        String[] c = calendar;
        if (c == null) return noCalendar;
        if (events() == 0) return "Nothing this week";
        String day = day(c[3], c[4]);
        return (day.equals("Today") ? "" : day + " ") + c[5] + " " + c[6];
    }

    private void weather(Graphics g, int y, int w, int foot) {
        String[] f = weather;
        y = heading(g, f == null ? "Weather" : f[0], "", y, w) + 2;
        if (f == null) {
            g.setFont(plain);
            body(g, noWeather, y + 6, w, foot);
            keys(g, "", "Calendar", "Back", w, foot);
            return;
        }
        big(g, Wire.number(f[4], 0), 8, y);
        int x = 100;
        x = degrees(g, f[3], x, y + 6);
        g.setFont(plain);
        g.setColor(INK);
        wrap(g, f[5], 100, y + 54, w - 106, true);
        int t = y + 56 + 2 * (plain.getHeight() + 2);
        icon(g, TOOLS + 1, 7, t);
        g.setFont(bold);
        g.drawString("Today", 48, t + (ICON - bold.getHeight()) / 2, TOP_LEFT);
        t += ICON + 3;
        int line = plain.getHeight() + 7, last = foot - small.getHeight() - 2;
        String[] c = calendar;
        int shown = 0;
        for (int i = Diary.FIRST; c != null && i + Diary.EACH <= c.length && t + line <= last; i += Diary.EACH) {
            if (!day(c[i], "").equals("Today")) continue;
            t = event(g, c[i + 2], c[i + 3], t, line, w);
            shown++;
        }
        if (shown == 0 && t + line <= last) event(g, "", c == null ? noCalendar : "Nothing planned", t, line, w);
        g.setFont(small);
        g.setColor(SOFT);
        g.drawString(updated(f[1], f[2]), 8, last, TOP_LEFT);
        keys(g, "Week", "Calendar", "Back", w, foot);
    }

    private int event(Graphics g, String time, String what, int t, int line, int w) {
        g.setColor(LINE);
        g.drawLine(7, t, w - 8, t);
        g.setColor(INK);
        g.setFont(bold);
        g.drawString(time, 10, t + 4, TOP_LEFT);
        int x = time.length() == 0 ? 10 : 20 + Math.max(bold.stringWidth(time), bold.stringWidth("00:00"));
        g.setFont(plain);
        g.drawString(fit(what, plain, w - x - 8), x, t + 4, TOP_LEFT);
        return t + line;
    }

    private void big(Graphics g, int kind, int x, int y) {
        g.setClip(x, y, 80, 80);
        g.drawImage(skyBig, x - kind * 80, y, TOP_LEFT);
        g.setClip(0, 0, getWidth(), getHeight());
    }

    private int degrees(Graphics g, String s, int x, int y) {
        g.setColor(INK);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '-') {
                g.fillRect(x + 2, y + 23, 14, 6);
                x += 19;
            } else if (c >= '0' && c <= '9') {
                g.setClip(x, y, 26, 46);
                g.drawImage(digits, x - (c - '0') * 26, y, TOP_LEFT);
                g.setClip(0, 0, getWidth(), getHeight());
                x += 26;
            }
        }
        for (int i = 0; i < 3; i++) g.drawArc(x + 3 + i, y + 5 + i, 12 - 2 * i, 12 - 2 * i, 0, 360);
        return x + 20;
    }

    private void week(Graphics g, int y, int w, int foot) {
        String[] f = weather;
        y = heading(g, "Week", "", y, w) + 2;
        int row = Math.max(ICON + 6, (foot - y) / 6);
        for (int i = 6; i + 5 < f.length && y + row <= foot; i += 6) {
            int text = y + (row - bold.getHeight() - small.getHeight()) / 2;
            icon(g, SKY + Math.max(0, Math.min(7, Wire.number(f[i + 2], 3))), 10, y + (row - ICON) / 2);
            g.setColor(INK);
            g.setFont(bold);
            String range = f[i + 3] + "\u00b0 / " + f[i + 4] + "\u00b0";
            g.drawString(range, w - 8, text, TOP_RIGHT);
            g.drawString(fit(day(f[i], f[i + 1]), bold, w - 66 - bold.stringWidth(range)), 52, text, TOP_LEFT);
            g.setFont(small);
            g.setColor(SOFT);
            if (f[i + 5].length() > 0) g.drawString("Rain " + f[i + 5] + "%", 52, text + bold.getHeight(), TOP_LEFT);
            g.setColor(LINE);
            g.drawLine(7, y + row - 1, w - 8, y + row - 1);
            y += row;
        }
        keys(g, "", "", "Back", w, foot);
    }

    private void calendar(Graphics g, int y, int w, int foot) {
        String[] c = calendar;
        int n = events();
        y = heading(g, "Calendar", n == 0 ? "" : "" + (Math.min(eventAt, n - 1) + 1), y, w) + 2;
        g.setFont(plain);
        if (n == 0) {
            body(g, c == null ? noCalendar : "Nothing in the next two weeks.", y + 6, w, foot);
            keys(g, "", "", "Back", w, foot);
            return;
        }
        String[][] rows = new String[n][];
        for (int i = 0; i < n; i++) {
            int at = Diary.FIRST + i * Diary.EACH;
            rows[i] = new String[] {c[at + 3], day(c[at], c[at + 1]) + (c[at + 4].length() == 0 ? "" : ", " + c[at + 4]), c[at + 2]};
        }
        g.setFont(small);
        String note = copied == null ? updated(c[1], c[2]) : copied;
        int last = foot - wrap(g, note, 8, 0, w - 16, false) - 2;
        list(g, rows, null, Math.min(eventAt, n - 1), y, w, last);
        g.setFont(small);
        g.setColor(SOFT);
        wrap(g, note, 8, last, w - 16, true);
        keys(g, "Copy", "Open", "Back", w, foot);
    }

    // ---- Gym timer. It runs here, so it works without the A17 ----

    private static final int[] TIMES = {0, 10, 15, 20, 30, 40, 45, 60, 75, 90, 120, 150, 180, 240, 300, 420, 600};

    private static int change(int seconds, int by) {
        int i = 0;
        while (i < TIMES.length - 1 && TIMES[i] < seconds) i++;
        return TIMES[Math.max(0, Math.min(TIMES.length - 1, i + by))];
    }

    private void gymKey(int k, boolean middle) {
        long now = System.currentTimeMillis();
        int phase = gym.phase();
        if (k == RIGHT) {
            show(HOME); // It goes on counting.
        } else if (phase == Gym.IDLE) {
            int a = k < 0 && k != LEFT && !middle ? getGameAction(k) : 0;
            if (middle) {
                gym.start(now);
                startTicking();
            } else if (a == UP || a == DOWN) {
                gymAt = (gymAt + (a == UP ? 2 : 1)) % 3;
            } else if (a == Canvas.LEFT || a == Canvas.RIGHT) {
                int by = a == Canvas.RIGHT ? 1 : -1;
                if (gymAt == 0) gym.sets = Math.max(1, Math.min(20, gym.sets + by));
                else if (gymAt == 1) gym.work = change(gym.work, by);
                else gym.rest = change(gym.rest, by);
                phone.gym(gym.save());
            }
        } else if (k == LEFT) {
            gym.reset();
        } else if (phase == Gym.DONE) {
            if (middle) gym.reset();
        } else if (k == KEY_NUM0 && !gym.paused()) {
            gym.next(now);
        } else if (middle) {
            if (phase == Gym.WORK && gym.work == 0 && !gym.paused()) gym.next(now);
            else gym.pause(now);
        }
        repaint();
    }

    private synchronized void startTicking() {
        if (ticking) return;
        ticking = true;
        new Thread(new Runnable() {
            public void run() {
                while (tick()) Phone.pause(200);
            }
        }).start();
    }

    private boolean tick() {
        synchronized (this) {
            if (!gym.running()) return ticking = false;
        }
        int what = gym.tick(System.currentTimeMillis());
        boolean quiet = view == CALL || view == TALKING || view == LISTEN;
        if (what == Gym.CHANGED && !quiet) phone.alert(700);
        if (what == Gym.SOON && !quiet) phone.beep();
        if (view == GYM) repaint();
        return true;
    }

    private String gymLine() {
        if (!gym.running()) return gym.plan();
        return (gym.phase() == Gym.REST ? "Rest " : "Set " + (gym.finished() + 1) + ", ")
            + Gym.clock(gym.seconds(System.currentTimeMillis()));
    }

    private void gym(Graphics g, int y, int w, int foot) {
        y = heading(g, "Gym timer", "", y, w) + 2;
        int phase = gym.phase();
        if (phase == Gym.IDLE) {
            list(g, new String[][] {{"Sets", "How many", "< " + gym.sets + " >"},
                {"Work", gym.work == 0 ? "Press a key after each set" : "Counts down", "< " + (gym.work == 0 ? "Key" : Gym.clock(gym.work)) + " >"},
                {"Rest", "Between sets", "< " + (gym.rest == 0 ? "None" : Gym.clock(gym.rest)) + " >"}}, null, gymAt, y, w, foot);
            g.setFont(small);
            g.setColor(SOFT);
            wrap(g, "Press left or right to change.", 10, foot - 2 * small.getHeight(), w - 20, true);
            keys(g, "", "Start", "Back", w, foot);
            return;
        }
        int sets = gym.sets, done = gym.finished();
        int t = y + Math.max(0, (foot - y - big.getHeight() - 46 - 14 - plain.getHeight() - small.getHeight() - 34) / 2);
        g.setColor(INK);
        g.setFont(big);
        t = center(g, phase == Gym.DONE ? "Well done" : gym.paused() ? "Paused" : phase == Gym.REST ? "Rest" : "Set " + (done + 1), t, w) + 8;
        if (phase != Gym.DONE) clock(g, gym.seconds(System.currentTimeMillis()), t, w);
        t += 46 + 10;
        int gap = sets > 10 ? 2 : 5, size = Math.min(30, (w - 24 - (sets - 1) * gap) / sets);
        int x = (w - sets * size - (sets - 1) * gap) / 2;
        for (int i = 0; i < sets; i++) {
            if (i < done) {
                for (int k = 0; k < 12; k++) {
                    g.setColor((208 - k * 13 << 16) | (255 - k * 8 << 8) | 140 - k * 10);
                    g.drawLine(x + 1, t + 1 + k, x + size - 2, t + 1 + k);
                }
            }
            g.setColor(i < done ? 0x8fdc50 : SOFT);
            g.drawRoundRect(x, t, size - 1, 13, 4, 4);
            x += size + gap;
        }
        g.setColor(INK);
        g.setFont(plain);
        t = center(g, done + " of " + sets + " sets done", t + 20, w);
        g.setFont(small);
        g.setColor(SOFT);
        boolean key = phase == Gym.WORK && gym.work == 0;
        if (gym.running() && !key && !gym.paused()) center(g, "Press 0 to skip", t + 2, w);
        keys(g, "Reset", phase == Gym.DONE ? "Again" : gym.paused() ? "Go on" : key ? "Done" : "Pause", "Back", w, foot);
    }

    private void camera(Graphics g, int y, int w, int foot) {
        heading(g, "Camera", "", y, w);
        g.setColor(0);
        g.fillRect(20, 50, w - 40, (w - 40) * 3 / 4);
        g.setFont(small);
        g.setColor(SOFT);
        wrap(g, text.length() > 0 ? text : "Photos go to your A17.", 10, 54 + (w - 40) * 3 / 4, w - 20, true);
        boolean live = phone.live();
        keys(g, live ? "" : "Live", live ? "Stop" : "Photo", "Back", w, foot);
    }

    private void more(Graphics g, int y, int w, int foot) {
        y = heading(g, "More", "" + (moreAt + 1), y, w) + 2;
        list(g, new String[][] {{"Weather", weather == null ? noWeather : weather[3] + "\u00b0, " + weather[5], ""},
            {"Calendar", nextEvent(), ""}, {"Gym timer", gymLine(), ""}, {"Camera", "Send a photo to your A17", ""}, {"Day plan", planLine(), ""},
            {"Settings", "Sound and light", ""},
            {"Connection", phone.linked() ? "Linked" : "Not linked", ""}, {"Help", "What the keys do", ""}},
            new int[] {TOOLS, TOOLS + 1, TOOLS + 2, LENS, TOOLS + 3, GEAR, LINK, FOLDER}, moreAt, y, w, foot);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void settings(Graphics g, int y, int w, int foot) {
        y = heading(g, "Settings", "" + (settingAt + 1), y, w) + 2;
        list(g, new String[][] {{"Read answers aloud", readAloud ? "On" : "Off", ""},
            {"Light up for messages", lightUp ? "On" : "Off", ""}}, null, settingAt, y, w, foot);
        keys(g, "", "Change", "Back", w, foot);
    }

    // ---- Parts that several screens share ----

    /** Rows of {name, line below, right hand text}, with the chosen one highlighted. */
    private void list(Graphics g, String[][] rows, int[] pics, int on, int y, int w, int foot) {
        int row = Math.max(ICON + 8, bold.getHeight() + small.getHeight() + 8);
        int fits = Math.max(1, (foot - y) / row);
        int first = Math.max(0, Math.min(on - fits / 2, rows.length - fits));
        for (int i = first; i < rows.length && i < first + fits; i++) {
            int t = y + (i - first) * row;
            if (i == on) glow(g, 4, t, w - 14, row - 2);
            int x = pics == null ? 12 : 50;
            if (pics != null) icon(g, pics[i], 11, t + (row - 2 - ICON) / 2);
            g.setFont(small);
            int right = small.stringWidth(rows[i][2]);
            g.setColor(i == on ? DARK : INK);
            g.drawString(rows[i][2], w - 16, t + 5, TOP_RIGHT);
            g.setFont(bold);
            g.drawString(fit(rows[i][0], bold, w - x - 24 - right), x, t + 3, TOP_LEFT);
            g.setFont(small);
            g.setColor(i == on ? DARK : SOFT);
            g.drawString(fit(rows[i][1], small, w - x - 18), x, t + 3 + bold.getHeight(), TOP_LEFT);
        }
        if (rows.length > fits) track(g, y, w, foot, first, fits, rows.length);
    }

    private void track(Graphics g, int y, int w, int foot, int from, int shown, int all) {
        int h = foot - y - 4;
        g.setColor(0x24488a);
        g.fillRect(w - 6, y, 3, h);
        g.setColor(INK);
        g.fillRect(w - 6, y + h * from / all, 3, Math.max(8, h * shown / all));
    }

    private void bar(Graphics g, int y, int w, int foot) {
        if (most > 0) track(g, y, w, foot, scroll, foot - y, foot - y + most);
    }

    private void limit(int end, int foot) {
        most = Math.max(0, end + 4 - foot);
        if (scroll > most) scroll = most;
    }

    private void body(Graphics g, String s, int y, int w, int foot) {
        g.setClip(0, y, w, foot - y);
        g.setColor(INK);
        limit(wrap(g, s, 8, y - scroll, w - 16, true) + scroll, foot);
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, foot);
    }

    private int bubble(Graphics g, String s, int y, int w) {
        g.setFont(plain);
        int h = wrap(g, s, 0, 0, w - 34, false) + 10;
        glow(g, 7, y, w - 18, h);
        g.setColor(DARK);
        wrap(g, s, 15, y + 5, w - 34, true);
        return y + h;
    }

    /** The pale blue highlight. */
    private static void glow(Graphics g, int x, int y, int w, int h) {
        for (int i = 0; i < h; i += 2) {
            int k = i * 100 / h;
            g.setColor((242 - k * 117 / 100 << 16) | (250 - k * 66 / 100 << 8) | 255 - k * 19 / 100);
            int in = i == 0 || i >= h - 2 ? 3 : i == 2 || i >= h - 4 ? 1 : 0;
            g.fillRect(x + in, y + i, w - 2 * in, Math.min(2, h - i));
        }
    }

    private void icon(Graphics g, int n, int x, int y) {
        int cx = g.getClipX(), cy = g.getClipY(), cw = g.getClipWidth(), ch = g.getClipHeight();
        g.clipRect(x, y, ICON, ICON);
        if (n < TOOLS) g.drawImage(icons, x - n * ICON, y, TOP_LEFT);
        else if (n < SKY) g.drawImage(tools, x - (n - TOOLS) * ICON, y, TOP_LEFT);
        else g.drawImage(sky, x - (n - SKY) * ICON, y, TOP_LEFT);
        g.setClip(cx, cy, cw, ch);
    }

    private void keys(Graphics g, String l, String c, String r, int w, int foot) {
        g.setColor(INK);
        g.setFont(plain);
        g.drawString(l, 7, foot + 4, TOP_LEFT);
        g.drawString(r, w - 7, foot + 4, TOP_RIGHT);
        g.setFont(bold);
        g.drawString(c, w / 2, foot + 4, Graphics.HCENTER | Graphics.TOP);
    }

    private static int center(Graphics g, String s, int y, int w) { return center(g, s, y, w - 16, w / 2); }

    private static int center(Graphics g, String s, int y, int room, int x) {
        g.drawString(fit(s, g.getFont(), room), x, y, Graphics.HCENTER | Graphics.TOP);
        return y + g.getFont().getHeight();
    }

    /** Breaks a text into lines. Returns where it ends. Lines outside the screen are measured, not drawn. */
    private int wrap(Graphics g, String s, int x, int y, int width, boolean draw) {
        Font f = g.getFont();
        int line = f.getHeight() + 2, from = 0, n = s.length();
        while (from < n) {
            int to = from, space = -1;
            while (to < n && s.charAt(to) != '\n' && f.substringWidth(s, from, to - from + 1) <= width) {
                if (s.charAt(to) == ' ') space = to;
                to++;
            }
            int next;
            if (to == n || s.charAt(to) == '\n' || s.charAt(to) == ' ') {
                next = to + 1;
            } else if (space > from) {
                to = space;
                next = space + 1;
            } else {
                if (to == from) to++; // wider than the screen by itself
                next = to;
            }
            if (draw && y + line > 0 && y < getHeight()) g.drawSubstring(s, from, to - from, x, y, TOP_LEFT);
            y += line;
            from = next;
        }
        return y;
    }

    private static String fit(String s, Font f, int width) {
        if (f.stringWidth(s) <= width) return s;
        while (s.length() > 1 && f.stringWidth(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s.trim() + "...";
    }

    private static String two(int n) { return n < 10 ? "0" + n : "" + n; }

    private static String time(long ms) {
        long s = ms / 1000;
        return s / 3600 + ":" + two((int) (s / 60 % 60)) + ":" + two((int) (s % 60));
    }

    private volatile boolean soon;

    /** Keeps moving pictures moving, as long as the same view is open. */
    private void repaintSoon(final int only) {
        if (soon) return;
        soon = true;
        new Thread(new Runnable() {
            public void run() {
                Phone.pause(200);
                soon = false;
                if (view == only) repaint();
            }
        }).start();
    }
}
