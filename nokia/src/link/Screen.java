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
    private static final int OPENING = 0, HOME = 1, MESSAGES = 4, MESSAGE = 5, CALL = 6,
        TALKING = 7, FIND = 8, MORE = 9, SETTINGS = 10, TEXT = 11, CAMERA = 12, WEATHER = 13, WEEK = 14, CALENDAR = 15, GYM = 16, PLAN = 17,
        CAMERAS = 18, LENS = 19, SUMMARY = 20, REMIND = 21, LISTEN = 22, CHECK = 23, LISTS = 24, LIST = 25, NOTES = 26, SAID = 27, NEWS = 28, STORY = 29, RUNG = 30, CONTROLS = 31, BABBLE = 32;

    private static final int LEFT = -6, RIGHT = -7, MIDDLE = -5;
    /** The green and red keys. Most Nokias keep these to themselves, but if they arrive they should work. */
    private static final int GREEN = -10, RED = -11;

    private static final int INK = 0xffffff, SOFT = 0xc3dcf7, DARK = 0x04142f, LINE = 0x3a63a6, NUMBER = 0x9bd4ff,
        DIM = 0x7f8ca3;
    private static final int TOP_LEFT = Graphics.LEFT | Graphics.TOP, TOP_RIGHT = Graphics.RIGHT | Graphics.TOP;

    // Pictures in icons.png
    private static final int ICON = 34, MAIL = 12, FINDER = 13, SQUARES = 14, LINK = 15, GEAR = 3, EYE = 11,
        FOLDER = 10, TOOLS = 16, SKY = 27; // the last two count on into tools.png and sky.png

    private static final String HELP = "Keys 1 to 9 open what is on the screen.\n\n* shows messages from your A17.\n0 makes your A17 ring."
        + "\n# opens Notes, Settings, Connection and Help, and brings you back here from anywhere."
        + "\n\nYou write the notes, checklists and timetable in the A17 app. They stay on this phone when the A17 is away."
        + "\n\nIn Calendar, Copy puts the chosen event in the Nokia's own calendar. To send many at once, use the A17 app."
        + " Neither touches what you wrote there yourself."
        + "\n\nThe red key closes this app.";

    private final Phone phone;
    private final Display display;
    private final Font big = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private final Font bold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private final Font plain = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
    /** Only for the time, the names under the home pictures, and when something was updated. */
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
    private volatile String[] saved = new String[0];
    private volatile int at;           // the highlighted key: 0 to 8 are 1 to 9, then star, 0 and hash
    private volatile int battery = -1;
    private volatile long exitAsked;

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

    // Checklists and notes, written on the A17. The ticks are only here
    private volatile String[][] lists, pages;
    private volatile String noLists = "Waiting for your A17", noPages = "Waiting for your A17";
    private volatile int listAt, lineAt, pageAt;
    private final Ticks ticks = new Ticks();

    // News: each is {where from, time, headline, summary}
    private volatile String[] news;
    private volatile String noNews = "Waiting for your A17";
    private volatile int newsAt;

    // Reminder, and spoken answers
    private volatile boolean answering; // the recording is an answer to the open message
    private volatile int remindAt;
    private volatile boolean asking;   // the A17 is reading a new one
    private volatile long recordingSince;
    private volatile String words = "", what = "";
    private volatile long start;

    // The A17's camera
    private volatile Image frame;
    private volatile String lensSays = "";
    private volatile boolean png;
    private volatile int cameraAt, summaryAt;

    // The A17's switches, for each {its name, what to show, how it is}. None until the A17 app offers some
    private volatile String[] controls = new String[0];
    private volatile int controlAt;

    // Settings
    private volatile boolean lightUp = true;
    private volatile int moreAt;

    // Typing
    private final Command send = new Command("Send", Command.OK, 1), cancel = new Command("Back", Command.BACK, 2);
    private volatile String typingFor; // a message number

    Screen(Phone phone, Display display) {
        this.phone = phone;
        this.display = display;
        setFullScreenMode(true);
        String c = phone.config();
        if (c != null) {
            config(c);
            view = HOME; // It has been linked before, so what was kept can be read straight away.
        }
        String w = phone.weather(), e = phone.calendar(), y = phone.gym();
        if (w != null) weather(w);
        if (e != null) calendar(e);
        String d = phone.plan();
        if (d != null) plan(d);
        if (y != null) gym.load(y);
        String t = phone.ticks(), l = phone.lists(), n = phone.pages(), h = phone.news();
        if (t != null) ticks.load(t);
        if (l != null) lists(l);
        if (n != null) pages(n);
        if (h != null) news(h);
        String s = phone.choices();
        if (s != null && s.length() == 2) {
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
        if (view == LENS) {
            show(HOME);
            hint("Camera stopped");
        }
        if (view == TEXT && asking) {
            show(after);
            hint(LOST);
        }
        if (sending) {
            sending = false;
            text("Not sure", "The link dropped before your A17 answered. Check on the A17 before you send it again.");
        }
        asking = false;
    }

    void config(String s) {
        String[] f = Wire.split(s, 18);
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

    void lists(String s) {
        String[] f = Wire.split(s, 2);
        boolean good = f[0].equals("1");
        String[][] all = good ? Ticks.lists(f) : new String[0][];
        if (view == LIST) { // It may have moved or gone.
            String name = listAt < lists.length ? lists[listAt][0] : "";
            int now = -1;
            for (int i = 0; i < all.length; i++) if (all[i][0].equals(name)) now = i;
            listAt = Math.max(0, now);
            lineAt = 0;
            if (now < 0) show(LISTS);
        } else {
            listAt = 0;
        }
        lists = all;
        if (!good) noLists = f[1];
        ticks.keep(all);
        phone.ticks(ticks.save());
        repaint();
    }

    void pages(String s) {
        String[] f = Wire.split(s, 2);
        boolean good = f[0].equals("1");
        String[][] all = new String[good ? (f.length - 1) / 2 : 0][];
        for (int i = 0; i < all.length; i++) all[i] = new String[] {f[1 + 2 * i], f[2 + 2 * i]};
        String was = pages != null && pageAt < pages.length ? pages[pageAt][0] : "";
        int now = 0;
        for (int i = 0; i < all.length; i++) if (all[i][0].equals(was)) now = i;
        pageAt = now;
        pages = all;
        if (!good) noPages = f[1];
        repaint();
    }

    void news(String s) {
        String[] f = Wire.split(s, 3);
        boolean good = f[0].equals("1");
        String was = headline(newsAt);
        news = good ? f : null;
        if (!good) noNews = f[1];
        // Stay on the same story when fresh ones arrive.
        int n = stories(), now = -1;
        for (int i = 0; i < n; i++) if (headline(i).equals(was)) now = i;
        newsAt = Math.max(0, now);
        if (view == STORY && now < 0) show(NEWS);
        repaint();
    }

    private int stories() { return news == null ? 0 : (news.length - 3) / 4; }

    private String headline(int i) { return i < stories() ? news[3 + i * 4 + 2] : ""; }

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
        if (fresh && view != CALL && view != TALKING && view != LISTEN) {
            if (lightUp) phone.alert(500);
            if (view == HOME) popup = f;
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

    void call(String who) {
        title = who;
        popup = null;
        asking = false;
        leave();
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
        sending = false;
        if (view == TALKING) {
            text = s;
            repaint();
        } else if (view != CALL && view != LISTEN) {
            asking = false;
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

    /** The A17 is looking for this phone. False if that has to wait. */
    boolean rung() {
        if (view == CALL || view == TALKING || view == LISTEN || view == BABBLE) return false;
        leave();
        timeIsUp = false;
        show(RUNG);
        if (display.getCurrent() != this) display.setCurrent(this);
        return true;
    }

    private volatile boolean timeIsUp; // it rings for the timer, not to be found

    /** The timer has ended, and a pretend call comes in. False if that has to wait. */
    boolean timeUp(String who, boolean again) {
        if (view == BABBLE || !rung()) return false;
        phone.silence();
        caller = who.length() == 0 ? "Unknown number" : who;
        callsAgain = again;
        timeIsUp = true;
        repaint();
        return true;
    }

    private volatile String caller = "";
    private volatile boolean callsAgain; // if it is hung up without an answer
    private volatile long babbleSince;

    private void hangUpBabble() {
        phone.silence();
        show(HOME);
    }

    boolean timeIsUp() { return view == RUNG && timeIsUp; }

    void found() {
        if (view != RUNG) return;
        phone.silence();
        show(HOME);
    }

    /** Whether it should ring and light up. */
    boolean loud() { return view == CALL || view == RUNG; }

    void controls(String[] f) {
        controls = f;
        if (controlAt >= f.length / 3) controlAt = 0;
        repaint();
    }

    boolean ringing() { return view == CALL; }

    boolean talking() { return view == TALKING; }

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
        if (timeIsUp()) {
            if (k == LEFT || k == GREEN || middle) {
                babbleSince = System.currentTimeMillis();
                show(BABBLE);
                phone.babble();
            } else if (k == RIGHT) {
                hangUpBabble();
                if (callsAgain) phone.callAgain(caller);
            }
            return;
        }
        if (view == BABBLE) {
            if (middle || k == RIGHT) hangUpBabble();
            return;
        }
        if (view == RUNG) { // Any key will do.
            phone.sendLater(Wire.FOUND);
            found();
            return;
        }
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
                else homeKey(k, middle, number);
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
            case CAMERAS:
                if (step != 0) cameraAt = 1 - cameraAt;
                else if (k == RIGHT) show(HOME);
                else if (middle || number == 1 || number == 2) {
                    if (number > 0) cameraAt = number - 1;
                    if (cameraAt == 0) openCamera();
                    else openLens();
                }
                repaint();
                break;
            case LENS:
                if (k == RIGHT) {
                    leave();
                    show(CAMERAS);
                } else if (middle) {
                    phone.sendLater(Wire.LENS, "photo");
                } else if (k == LEFT) {
                    phone.sendLater(Wire.LENS, "flip");
                }
                break;
            case SUMMARY:
                if (step != 0) summaryAt = (summaryAt + step + 4) % 4;
                else if (k == RIGHT) show(HOME);
                else if (middle) {
                    if (summaryAt == 3) messages();
                    else more(summaryAt == 0 ? 0 : summaryAt == 1 ? 1 : DAY);
                }
                repaint();
                break;
            case CONTROLS: {
                int n = controls.length / 3;
                if (k == RIGHT) show(MORE);
                else if (n > 0 && step != 0) controlAt = (controlAt + step + n) % n;
                else if (n > 0 && (middle || number > 0 && number <= n)) {
                    if (number > 0) controlAt = number - 1;
                    if (linkedOrSay()) phone.sendLater(Wire.CONTROL, controls[controlAt * 3]);
                }
                repaint();
                break;
            }
            case SAID:
                if (k == RIGHT) show(MESSAGE);
                else if (k == LEFT) listen(true);
                else if (middle) answerNote(open[0], words);
                else if (k == KEY_NUM0) type(open[0], open[1], words);
                else if (step != 0) scroll(step);
                break;
            case NEWS: {
                int n = stories();
                if (k == RIGHT) show(HOME);
                else if (n > 0 && step != 0) newsAt = (newsAt + step + n) % n;
                else if (n > 0 && middle) show(STORY);
                repaint();
                break;
            }
            case STORY: {
                int n = stories(), a = step == 0 ? 0 : getGameAction(k);
                if (n > 0 && (a == Canvas.LEFT || a == Canvas.RIGHT || middle)) {
                    newsAt = (newsAt + (a == Canvas.LEFT ? n - 1 : 1)) % n;
                    show(STORY);
                } else if (step != 0) scroll(step);
                else if (k == RIGHT) show(NEWS);
                break;
            }
            case REMIND:
                if (step != 0) remindAt = 1 - remindAt;
                else if (k == RIGHT) show(HOME);
                else if (middle || number == 1 || number == 2) {
                    if (number > 0) remindAt = number - 1;
                    if (remindAt == 0) typeReminder(draft);
                    else if (linkedOrSay()) listen(false);
                }
                repaint();
                break;
            case LISTEN:
                if (k == RIGHT) {
                    leave();
                    show(answering ? MESSAGE : REMIND);
                } else if (middle && recordingSince != 0) {
                    phone.finishRecording();
                }
                break;
            case CHECK:
                checkKey(k, middle);
                break;
            case LISTS: {
                int n = lists == null ? 0 : lists.length;
                if (k == RIGHT) show(HOME);
                else if (n > 0 && step != 0) listAt = (listAt + step + n) % n;
                else if (n > 0 && (middle || number > 0 && number <= n)) {
                    if (number > 0) listAt = number - 1;
                    lineAt = 0;
                    show(LIST);
                }
                repaint();
                break;
            }
            case LIST:
                listKey(k, middle, step);
                break;
            case NOTES: {
                int n = pages == null ? 0 : pages.length;
                if (k == RIGHT) show(HOME);
                else if (n > 0 && step != 0) pageAt = (pageAt + step + n) % n;
                else if (n > 0 && (middle || number > 0 && number <= n)) {
                    if (number > 0) pageAt = number - 1;
                    text(pages[pageAt][0], pages[pageAt][1]);
                    after = NOTES;
                }
                repaint();
                break;
            }
            case CAMERA:
                if (k == RIGHT) {
                    leave();
                    show(CAMERAS);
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
                if (step != 0) moreAt = (moreAt + step + mores()) % mores();
                else if (k == RIGHT) show(HOME);
                else if (middle || number > 0 && number <= mores()) more(MORE_FROM + (number > 0 ? number - 1 : moreAt));
                repaint();
                break;
            case SETTINGS:
                if (k == RIGHT) show(HOME);
                else if (middle || number == 1) {
                    lightUp = !lightUp;
                    phone.choices("0" + (lightUp ? "1" : "0")); // The first was for reading answers aloud, before 1.3.
                }
                repaint();
                break;
            default:
                if (step != 0) scroll(step);
                else {
                    asking = false;
                    show(after);
                }
                break;
        }
    }

    /** Stops whatever belongs to the view that is being closed. */
    private void leave() {
        if (view == FIND) phone.sendLater(Wire.FIND_STOP);
        if (view == CAMERA) phone.closeCamera();
        if (view == LISTEN) phone.dropRecording();
        if (view == LENS) {
            phone.sendLater(Wire.LENS, "off");
            frame = null; // It is large for this phone.
        }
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
            messages();
        } else if (number > 0) {
            at = number - 1;
            more(at);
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
            more(at);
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
        else if (can && middle) type(open[0], open[1], open[0].equals(unsentTo) ? unsent : "");
        else if (can && k == LEFT && linkedOrSay()) listen(true);
        else if (can && number > 0 && number <= saved.length) answerNote(open[0], saved[number - 1]);
    }

    /** An answer that could not go, kept so that it need not be typed again. */
    private String unsent = "", unsentTo = "";

    private void answerNote(String number, String s) {
        if (!linkedOrSay()) {
            unsent = s;
            unsentTo = number;
            return;
        }
        unsent = "";
        text(open == null ? "Message" : open[1], "Sending: " + s);
        sending = true;
        phone.sendLater(Wire.REPLY_TO, Wire.fields(new String[] {number, s}));
    }

    /** The tools on keys 1 to 9, and then those in More. */
    private static final String[] TOOL = {"Weather", "Calendar", "Gym timer", "Camera", "Day plan", "News", "Summary", "Reminder", "Checklist",
        "Notes", "Settings", "Connection", "Help"};
    private static final int[] TOOL_ICONS = {TOOLS, TOOLS + 1, TOOLS + 2, EYE, TOOLS + 3, TOOLS + 10, TOOLS + 5, TOOLS + 6, TOOLS + 7, TOOLS + 4, GEAR, LINK, FOLDER};
    private static final int DAY = 4, MORE_FROM = 9;

    private int mores() { return controls.length < 3 ? 4 : 5; }

    private void more(int n) {
        if (n == 0) {
            show(WEATHER);
            phone.sendLater(Wire.REFRESH, "weather");
        } else if (n == 1) {
            openCalendar();
        } else if (n == 2) {
            show(GYM);
        } else if (n == 3) {
            show(CAMERAS);
        } else if (n == DAY) {
            planDay = 0;
            planAt = -1;
            show(PLAN);
            phone.sendLater(Wire.REFRESH, "plan");
        } else if (n == 5) {
            show(NEWS);
            phone.sendLater(Wire.REFRESH, "news");
        } else if (n == 6) {
            summaryAt = 0;
            show(SUMMARY);
            phone.sendLater(Wire.REFRESH, "weather");
        } else if (n == 7) {
            remindAt = 0;
            show(REMIND);
        } else if (n == 8) {
            show(LISTS);
        } else if (n == 9) {
            pageAt = 0;
            show(NOTES);
        } else if (n == 10) {
            show(SETTINGS);
        } else if (n == 11) {
            text("Connection", connection());
        } else if (n == MORE_FROM + 4) {
            show(CONTROLS);
        } else {
            text("Help", HELP);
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

    private String connection() {
        long since = phone.linkedAt;
        return phone.status + (since == 0 ? "" : " for " + time(System.currentTimeMillis() - since))
            + ".\nTimes dropped: " + phone.drops + ".\nVersion " + phone.version() + ".\n\n" + phone.detail;
    }

    private boolean linkedOrSay() {
        if (phone.linked()) return true;
        hint(phone.away() ? "Needs your A17" : LOST);
        return false;
    }

    private static final String LOST = "Link lost, try again";

    private volatile String hint;
    private volatile long hintUntil;
    private volatile boolean sending; // the A17 has not said yet how it went

    /** A few words in the top line, which leave the screen underneath as it is. */
    private void hint(String s) {
        hint = s;
        hintUntil = System.currentTimeMillis() + 4000;
        repaint();
        new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(4100); } catch (InterruptedException e) { }
                repaint();
            }
        }).start();
    }

    // ---- Typing, with the Nokia's own text screen ----

    private void type(String number, String who, String before) {
        typingFor = number;
        type(who, before.length() > 500 ? before.substring(0, 500) : before, 500);
    }

    /** Without a message number, what is typed is a reminder. */
    private void typeReminder(String before) {
        typingFor = null;
        type("What and when? e.g. Dentist tomorrow 3pm", before.length() > 200 ? before.substring(0, 200) : before, 200);
    }

    private void type(String title, String before, int most) {
        TextBox box = new TextBox(title, before, most, TextField.ANY);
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
        } else if (!linkedOrSay()) {
            draft = s;
            hint("Kept, needs your A17");
        } else {
            draft = "";
            answering = false;
            waitForCheck("Your A17 is reading it");
            phone.sendLater(Wire.REMIND, s);
        }
    }

    // ---- Reminders. The A17 works out what and when, and this phone checks it with you ----

    private String draft = ""; // a reminder that waits for the A17

    private void waitForCheck(String s) {
        text("Reminder", s);
        after = REMIND;
        asking = true;
    }

    private void listen(boolean answer) {
        answering = answer;
        recordingSince = 0;
        show(LISTEN);
        if (!phone.record(answer)) show(answer ? MESSAGE : REMIND);
    }

    /** The words of a spoken answer. They are only sent once you say so. */
    void heard(String s) {
        if (!asking || !answering) return; // You have moved on.
        asking = false;
        words = s;
        show(SAID);
    }

    void recording(long since) {
        recordingSince = since;
        repaint();
    }

    /** The recording is on its way, unless there was trouble. */
    void recorded(String trouble) {
        if (view != LISTEN) return;
        if (trouble == null) {
            waitForCheck("Your A17 is listening to it. This takes a few seconds.");
            title = answering ? open[1] : title;
            after = answering ? MESSAGE : REMIND;
        } else {
            text(answering ? open[1] : "Reminder", trouble);
            after = answering ? MESSAGE : REMIND;
        }
    }

    void check(String[] f) {
        if (!asking || answering || f[2].length() != 12) return; // You have moved on.
        asking = false;
        words = f[0];
        what = f[1];
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, Wire.number(f[2].substring(0, 4), 2026));
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.MONTH, Wire.number(f[2].substring(4, 6), 1) - 1);
        c.set(Calendar.DAY_OF_MONTH, Wire.number(f[2].substring(6, 8), 1));
        c.set(Calendar.HOUR_OF_DAY, Wire.number(f[2].substring(8, 10), 9));
        c.set(Calendar.MINUTE, Wire.number(f[2].substring(10), 0));
        c.set(Calendar.SECOND, 0);
        start = c.getTime().getTime();
        show(CHECK);
    }

    private void checkKey(int k, boolean middle) {
        int a = k < 0 && k != LEFT && k != RIGHT && !middle ? getGameAction(k) : 0;
        if (k == RIGHT) {
            show(REMIND);
        } else if (k == LEFT) {
            typeReminder(words);
        } else if (middle) {
            if (!linkedOrSay()) return;
            Calendar c = Calendar.getInstance();
            c.setTime(new java.util.Date(start));
            text("Reminder", "Saving it in your A17's calendar");
            sending = true;
            phone.sendLater(Wire.REMIND_SAVE, Wire.fields(new String[] {what,
                number(c) + two(c.get(Calendar.HOUR_OF_DAY)) + two(c.get(Calendar.MINUTE))}));
        } else if (a == UP || a == DOWN) {
            shift(a == UP ? 1 : -1, 0);
        } else if (a == Canvas.LEFT || a == Canvas.RIGHT) {
            shift(0, a == Canvas.RIGHT ? 15 : -15);
        }
        repaint();
    }

    /** Moves the reminder. A whole day keeps its time, also when the clocks change. */
    private void shift(int days, int minutes) {
        Calendar c = Calendar.getInstance();
        c.setTime(new java.util.Date(start));
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        c.setTime(new java.util.Date(start + days * 24 * 3600000L + minutes * 60000L));
        if (days != 0) {
            c.set(Calendar.HOUR_OF_DAY, h);
            c.set(Calendar.MINUTE, m);
        }
        start = c.getTime().getTime();
    }

    // ---- Checklists ----

    private void listKey(int k, boolean middle, int step) {
        String[][] all = lists;
        String[] l = listAt < all.length ? all[listAt] : new String[] {""};
        int n = l.length - 1;
        if (k == RIGHT) show(LISTS);
        else if (n > 0 && step != 0) lineAt = (lineAt + step + n) % n;
        else if (n > 0 && middle) {
            ticks.flip(l[0], l[1 + lineAt]);
            // On to the next one that is still open.
            for (int i = 1; ticks.on(l[0], l[1 + lineAt]) && i <= n; i++) {
                int next = (lineAt + i) % n;
                if (ticks.on(l[0], l[1 + next])) continue;
                lineAt = next;
                break;
            }
            phone.ticks(ticks.save());
        } else if (k == LEFT) {
            ticks.clear(l[0]);
            lineAt = 0;
            phone.ticks(ticks.save());
        }
        repaint();
    }

    // ---- The A17's camera ----

    private void openLens() {
        if (!linkedOrSay()) return;
        frame = null;
        lensSays = "Opening your A17's camera";
        show(LENS);
        phone.sendLater(Wire.LENS, png ? "png" : "on");
    }

    void lensSays(String s) {
        lensSays = s;
        if (view == LENS) repaint();
    }

    void frame(byte[] b) {
        if (view != LENS) return;
        try {
            frame = null; // Two at once may not fit.
            frame = Image.createImage(b, 0, b.length);
            phone.sendLater(Wire.LENS, "next");
        } catch (Throwable e) {
            if (png) {
                lensSays = "This phone can't show the picture.";
            } else {
                png = true;
                phone.sendLater(Wire.LENS, "png");
            }
        }
        repaint();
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
            case MESSAGES: messages(g, y, w, foot); break;
            case MESSAGE: message(g, y, w, foot); break;
            case CALL: call(g, y, w, foot, "is calling your A17", "", "Answer", "", "Decline"); break;
            case TALKING: call(g, y, w, foot, "On a WhatsApp call", text, "Back", "Hang up", ""); break;
            case FIND: find(g, y, w, foot); break;
            case CAMERA: camera(g, y, w, foot); break;
            case WEATHER: weather(g, y, w, foot); break;
            case CAMERAS: cameras(g, y, w, foot); break;
            case LENS: lens(g, y, w, foot); break;
            case SUMMARY: summary(g, y, w, foot); break;
            case RUNG: rung(g, y, w, foot); break;
            case BABBLE: babble(g, y, w, foot); break;
            case CONTROLS: controls(g, y, w, foot); break;
            case SAID: said(g, y, w, foot); break;
            case NEWS: news(g, y, w, foot); break;
            case STORY: story(g, y, w, foot); break;
            case REMIND: remind(g, y, w, foot); break;
            case LISTEN: listen(g, y, w, foot); break;
            case CHECK: check(g, y, w, foot); break;
            case LISTS: lists(g, y, w, foot); break;
            case LIST: ticks(g, y, w, foot); break;
            case NOTES: pages(g, y, w, foot); break;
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
        // A short drop changes nothing here. Only a longer one is worth a few words.
        boolean on = !phone.away();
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
        String clock = two(c.get(Calendar.HOUR_OF_DAY)) + ":" + two(m);
        g.drawString(clock, w - 7, 3, TOP_RIGHT);
        String h = System.currentTimeMillis() < hintUntil ? hint : on ? null : phone.sinceAway();
        if (h != null) {
            int from = 30, room = w - 7 - smallBold.stringWidth(clock) - 8 - from;
            g.setColor(0xffd34d);
            g.fillRoundRect(from, 2, room, smallBold.getHeight() + 1, 6, 6);
            g.setColor(DARK);
            g.drawString(fit(h, smallBold, room - 8), from + room / 2, 3, Graphics.HCENTER | Graphics.TOP);
        }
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
        g.setFont(plain);
        t = center(g, fit(phone.status, plain, w - 20), t + 2, w) + 8;
        g.setColor(SOFT);
        g.drawRoundRect(w / 2 - 80, t, 160, 11, 8, 8);
        int slide = (int) (System.currentTimeMillis() / 12 % 112);
        g.setColor(0x4f9df0);
        g.fillRoundRect(w / 2 - 77 + slide, t + 3, 43, 6, 5, 5);
        keys(g, "", "", "Cancel", w, foot);
        repaintSoon(OPENING);
    }

    private void home(Graphics g, int y, int w, int foot) {
        y = heading(g, phone.away() ? "A17 Link" : battery < 0 ? "A17" : "A17 " + battery + "%", Phone.battery() < 0 ? "" : "Nokia " + Phone.battery() + "%", y, w);
        int cw = (w - 10) / 3, ch = (foot - y) / 4;
        for (int i = 0; i < 12; i++) {
            int x = 5 + i % 3 * cw, t = y + i / 3 * ch;
            boolean on = i == at;
            String name = i < 9 ? TOOL[i] : i == 9 ? (notes.size() == 0 ? "Messages" : notes.size() + " new")
                : i == 10 ? "Find" : "More";
            if (on) glow(g, x, t, cw - 1, ch - 1);
            g.setFont(smallBold);
            g.setColor(on ? DARK : INK);
            g.drawString(i < 9 ? "" + (i + 1) : i == 9 ? "*" : i == 10 ? "0" : "#", x + 5, t + 2, TOP_LEFT);
            int line = smallBold.getHeight();
            int from = t + Math.max(0, (ch - ICON - line) / 2);
            icon(g, i < 9 ? TOOL_ICONS[i] : i == 9 ? MAIL : i == 10 ? FINDER : SQUARES, x + cw / 2 - ICON / 2 + 6, from);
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
        } else {
            boolean asked = System.currentTimeMillis() - exitAsked < 5000;
            keys(g, "Inbox", "Open", asked ? "Exit?" : "Exit", w, foot);
        }
    }

    private void popup(Graphics g, int w, int foot) {
        String[] p = popup;
        if (p == null) return;
        int height = 60 + bold.getHeight() * 2 + plain.getHeight() + 30, top = (foot - height) / 2 + 14;
        glow(g, 10, top, w - 20, height);
        g.drawImage(mail, w / 2, top + 8, Graphics.HCENTER | Graphics.TOP);
        g.setColor(DARK);
        g.setFont(bold);
        int t = center(g, p[1], top + 72, w - 30, w / 2);
        g.setFont(plain);
        t = center(g, p[2], t, w - 30, w / 2);
        g.setFont(plain);
        center(g, p[4].replace('\n', ' '), t + 4, w - 36, w / 2);
    }

    private static final int[] WAVE = {30, 58, 96, 140, 84, 168, 120, 190, 146, 92, 170, 110, 64, 128, 76, 40};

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
            g.setFont(plain);
            g.setColor(SOFT);
            t = wrap(g, m[2] + " doesn't take answers from here.", 8, t + 4, w - 16, true);
        }
        limit(t + scroll, foot);
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, foot);
        keys(g, can ? "Speak" : "", can ? "Type" : "", "Back", w, foot);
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
        g.setFont(plain);
        g.setColor(SOFT);
        wrap(g, help.length() > 0 ? help : "Use the two keys right under the screen.", 10, t + 4, w - 20, true);
        keys(g, l, c, r, w, foot);
    }

    private void find(Graphics g, int y, int w, int foot) {
        y = heading(g, "Find my A17", "", y, w);
        int t = y + (foot - y - 87 - big.getHeight() - plain.getHeight() - 14) / 2;
        g.drawImage(finder, w / 2, t, Graphics.HCENTER | Graphics.TOP);
        g.setColor(INK);
        g.setFont(bold);
        t = center(g, "Ringing your A17", t + 97, w);
        g.setFont(plain);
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

    /** One half of the top of today: when in small words, and what in large ones. */
    private int answer(Graphics g, String when, String what, String note, int y, int w) {
        g.setFont(plain);
        g.setColor(NUMBER);
        g.drawString(when, 10, y, TOP_LEFT);
        g.setColor(SOFT);
        g.drawString(note, w - 12, y, TOP_RIGHT);
        g.setFont(big);
        g.setColor(INK);
        return few(g, what, 10, y + plain.getHeight(), w - 20, 2) + 4;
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
        y = heading(g, "< " + (days == 0 ? "Today" : days == 1 ? "Tomorrow" : WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1]) + " >",
            c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1), y, w) + 2;
        int line = plain.getHeight(), last = foot;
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
            g.setFont(plain);
            g.setColor(chosen ? DARK : over ? DIM : SOFT);
            g.drawString(from.length() == 0 ? "day" : clock(to), 10, t + 2 + bold.getHeight(), TOP_LEFT);
            g.drawString(fit(note, plain, w - x - 16), x + 2, t + 2 + bold.getHeight(), TOP_LEFT);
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
        g.setFont(plain);
        String note = copied == null ? updated(c[1], c[2]) : copied;
        int last = foot - wrap(g, note, 8, 0, w - 16, false) - 2;
        list(g, rows, null, Math.min(eventAt, n - 1), y, w, last);
        g.setFont(plain);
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
            g.setFont(plain);
            g.setColor(SOFT);
            wrap(g, "Press left or right to change.", 10, foot - 2 * plain.getHeight(), w - 20, true);
            keys(g, "", "Start", "Back", w, foot);
            return;
        }
        int sets = gym.sets, done = gym.finished();
        int t = y + Math.max(0, (foot - y - big.getHeight() - 46 - 14 - plain.getHeight() - plain.getHeight() - 34) / 2);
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
        g.setFont(plain);
        g.setColor(SOFT);
        boolean key = phase == Gym.WORK && gym.work == 0;
        if (gym.running() && !key && !gym.paused()) center(g, "Press 0 to skip", t + 2, w);
        keys(g, "Reset", phase == Gym.DONE ? "Again" : gym.paused() ? "Go on" : key ? "Done" : "Pause", "Back", w, foot);
    }

    private void camera(Graphics g, int y, int w, int foot) {
        heading(g, "Camera", "", y, w);
        g.setColor(0);
        g.fillRect(20, 50, w - 40, (w - 40) * 3 / 4);
        g.setFont(plain);
        g.setColor(SOFT);
        wrap(g, text.length() > 0 ? text : "Photos go to your A17.", 10, 54 + (w - 40) * 3 / 4, w - 20, true);
        boolean live = phone.live();
        keys(g, live ? "" : "Live", live ? "Stop" : "Photo", "Back", w, foot);
    }

    private void more(Graphics g, int y, int w, int foot) {
        y = heading(g, "More", "", y, w) + 2;
        String[][] all = {{"Notes", "Written on your A17", "1"}, {"Settings", "Message light", "2"},
            {"Connection", phone.linked() ? "Linked" : "Not linked", "3"}, {"Help", "What the keys do", "4"}, {"A17 controls", "Switches on your A17", "5"}};
        String[][] rows = new String[mores()][];
        System.arraycopy(all, 0, rows, 0, rows.length);
        list(g, rows, new int[] {TOOLS + 4, GEAR, LINK, FOLDER, SQUARES}, moreAt, y, w, foot);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void cameras(Graphics g, int y, int w, int foot) {
        y = heading(g, "Camera", "", y, w) + 2;
        list(g, new String[][] {{"This Nokia", "Photos go to the A17", "1"}, {"Your A17", "See it and press here", "2"}},
            new int[] {EYE, EYE}, cameraAt, y, w, foot);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void lens(Graphics g, int y, int w, int foot) {
        Image i = frame;
        g.setColor(0);
        g.fillRect(0, y, w, foot - y);
        if (i != null) g.drawImage(i, w / 2, y + (foot - y) / 2, Graphics.HCENTER | Graphics.VCENTER);
        String s = lensSays;
        if (s.length() > 0) {
            g.setFont(plain);
            int h = wrap(g, s, 0, 0, w - 24, false) + 8, t = i == null ? y + (foot - y - h) / 2 : foot - h;
            g.setColor(0x0d2350);
            g.fillRect(0, t, w, h);
            g.setColor(INK);
            wrap(g, s, 12, t + 4, w - 24, true);
        }
        keys(g, "Flip", "Photo", "Back", w, foot);
    }

    /** Weather, the next event, the day plan and messages, each opened with the middle button. */
    private void summary(Graphics g, int y, int w, int foot) {
        Calendar c = Calendar.getInstance();
        y = heading(g, WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1], c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1), y, w) + 2;
        String[] f = weather, last = null, m = calendar;
        int n;
        synchronized (notes) {
            n = notes.size();
            if (n > 0) last = (String[]) notes.elementAt(0);
        }
        String next = m == null ? noCalendar : events() == 0 ? "Nothing coming up" : m[Diary.FIRST + 3];
        String[][] rows = {
            {f == null ? "Weather" : f[0], f == null ? noWeather : f[3] + "\u00b0, " + f[5]},
            {events() == 0 ? "Next event" : day(m[Diary.FIRST], m[Diary.FIRST + 1]) + ", " + m[Diary.FIRST + 2], next},
            {"Day plan", planLine()},
            {n == 0 ? "Messages" : n == 1 ? "1 message" : n + " messages", last == null ? "Nothing new" : last[1] + ": " + last[4].replace('\n', ' ')}};
        int[] pics = {TOOLS, TOOLS + 1, TOOLS + 3, MAIL};
        int row = (foot - y) / 4;
        for (int i = 0; i < 4; i++) {
            int t = y + i * row;
            boolean on = i == summaryAt;
            if (on) glow(g, 4, t, w - 8, row - 2);
            icon(g, pics[i], 9, t + (row - 2 - ICON) / 2);
            boolean both = plain.getHeight() + 2 * bold.getHeight() <= row - 2;
            int high = plain.getHeight() + (both ? 2 : 1) * bold.getHeight(), from = t + (row - 2 - high) / 2;
            g.setFont(plain);
            g.setColor(on ? DARK : NUMBER);
            g.drawString(fit(rows[i][0], plain, w - 60), 48, from, TOP_LEFT);
            g.setFont(bold);
            g.setColor(on ? DARK : INK);
            few(g, rows[i][1], 48, from + plain.getHeight(), w - 58, both ? 2 : 1);
        }
        keys(g, "", "Open", "Back", w, foot);
    }

    /** The pretend call. It leaves out the A17, so that it looks like any other call. */
    private void babble(Graphics g, int y, int w, int foot) {
        boolean on = view == BABBLE;
        int t = y + (foot - y - 100 - big.getHeight() - 2 * plain.getHeight()) / 2;
        g.drawImage(person, w / 2, t, Graphics.HCENTER | Graphics.TOP);
        g.setColor(INK);
        g.setFont(big);
        t = center(g, fit(caller, big, w - 16), t + 108, w);
        g.setFont(plain);
        int s = (int) ((System.currentTimeMillis() - babbleSince) / 1000);
        center(g, on ? s / 60 + ":" + two(s % 60) : "calling", t, w);
        if (on) {
            keys(g, "", "Hang up", "", w, foot);
            repaintSoon(BABBLE);
        } else {
            keys(g, "Answer", "", "Hang up", w, foot);
        }
    }

    private void rung(Graphics g, int y, int w, int foot) {
        if (timeIsUp) {
            babble(g, y, w, foot);
            return;
        }
        y = heading(g, "Find my Nokia", "", y, w);
        int t = y + (foot - y - 87 - 2 * big.getHeight()) / 2;
        g.drawImage(finder, w / 2, t, Graphics.HCENTER | Graphics.TOP);
        g.setColor(INK);
        g.setFont(big);
        t = center(g, "Here I am", t + 97, w);
        g.setFont(plain);
        center(g, "Press any key to stop", t, w);
        keys(g, "", "Stop", "", w, foot);
    }

    private void controls(Graphics g, int y, int w, int foot) {
        String[] c = controls;
        y = heading(g, "A17 controls", "", y, w) + 2;
        String[][] rows = new String[c.length / 3][];
        for (int i = 0; i < rows.length; i++) rows[i] = new String[] {c[i * 3 + 1], c[i * 3 + 2], i < 9 ? "" + (i + 1) : ""};
        list(g, rows, null, controlAt, y, w, foot);
        keys(g, "", "Press", "Back", w, foot);
    }

    /** The words the A17 heard, before anything is sent. */
    private void said(Graphics g, int y, int w, int foot) {
        y = heading(g, "To " + open[1], "", y, w) + 2;
        g.setFont(plain);
        String s = "Press 0 to change it by typing.";
        int last = foot - wrap(g, s, 0, 0, w - 20, false) - 6;
        g.setClip(0, y, w, last - y);
        limit(bubble(g, words, y - scroll, w) + scroll, last);
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, last);
        g.setFont(plain);
        g.setColor(SOFT);
        wrap(g, s, 10, last + 4, w - 20, true);
        keys(g, "Again", "Send", "Cancel", w, foot);
    }

    private void news(Graphics g, int y, int w, int foot) {
        String[] f = news;
        int n = stories();
        y = heading(g, "News", f == null ? "" : f[2], y, w) + 2;
        if (n == 0) {
            g.setFont(plain);
            body(g, noNews, y + 6, w, foot);
            keys(g, "", "", "Back", w, foot);
            return;
        }
        int row = 3 * bold.getHeight() + 10, fits = Math.max(1, (foot - y) / row);
        row = (foot - y) / fits;
        int first = Math.max(0, Math.min(newsAt - fits / 2, n - fits));
        for (int i = first; i < n && i < first + fits; i++) {
            int t = y + (i - first) * row;
            boolean on = i == newsAt;
            if (on) glow(g, 4, t, w - 14, row - 3);
            else {
                g.setColor(LINE);
                g.drawLine(7, t + row - 2, w - 14, t + row - 2);
            }
            g.setFont(bold);
            g.setColor(on ? DARK : INK);
            few(g, f[3 + i * 4 + 2], 11, t + 3, w - 30, 3);
        }
        if (n > fits) track(g, y, w, foot, first, fits, n);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void story(Graphics g, int y, int w, int foot) {
        if (newsAt >= stories()) return;
        String[] f = news;
        int i = 3 + newsAt * 4;
        y = heading(g, f[i], f[i + 1], y, w) + 2;
        g.setClip(0, y, w, foot - y);
        g.setColor(INK);
        g.setFont(big);
        int t = wrap(g, f[i + 2], 8, y - scroll, w - 20, true) + 6;
        g.setFont(plain);
        t = wrap(g, f[i + 3].length() == 0 ? "There is no summary." : f[i + 3], 8, t, w - 20, true);
        limit(t + scroll, foot);
        g.setClip(0, 0, getWidth(), getHeight());
        bar(g, y, w, foot);
        keys(g, "", "Next", "Back", w, foot);
    }

    private void remind(Graphics g, int y, int w, int foot) {
        y = heading(g, "Reminder", "", y, w) + 2;
        list(g, new String[][] {{"Type it", "What and when", "1"}, {"Say it", "Your A17 writes it", "2"}},
            new int[] {TOOLS + 8, TOOLS + 9}, remindAt, y, w, foot);
        g.setFont(plain);
        g.setColor(SOFT);
        String s = "It goes in your A17's calendar, which rings when it's time.\nFor example: Dentist tomorrow at 3pm";
        wrap(g, s, 10, foot - wrap(g, s, 0, 0, w - 20, false) - 4, w - 20, true);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void listen(Graphics g, int y, int w, int foot) {
        y = heading(g, answering ? open[1] : "Reminder", "", y, w);
        long since = recordingSince, now = System.currentTimeMillis();
        int t = y + (foot - y) / 4;
        g.setColor(INK);
        g.setFont(big);
        t = center(g, since == 0 ? "Wait a moment" : "Speak now", t, w) + 12;
        if (since != 0) {
            for (int i = 0; i < WAVE.length; i++) {
                int h = 6 + WAVE[(int) ((i + now / 120) % WAVE.length)] / 5;
                g.setColor(0x4f9df0);
                g.fillRect(w / 2 - WAVE.length * 5 + i * 10, t + 22 - h / 2, 6, h);
            }
            g.setColor(SOFT);
            g.setFont(plain);
            center(g, (Phone.RECORD_MS - (now - since) + 999) / 1000 + " s left", t + 56, w);
        }
        keys(g, "", since == 0 ? "" : "Done", "Cancel", w, foot);
        repaintSoon(LISTEN);
    }

    private void check(Graphics g, int y, int w, int foot) {
        Calendar c = Calendar.getInstance();
        c.setTime(new java.util.Date(start));
        y = heading(g, "Is this right?", "", y, w) + 6;
        g.setFont(big);
        g.setColor(INK);
        y = few(g, what, 10, y, w - 20, 3) + 8;
        String day = "" + number(c);
        glow(g, 7, y, w - 14, plain.getHeight() + big.getHeight() + 10);
        g.setColor(DARK);
        g.setFont(plain);
        g.drawString(day(day, WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1]) + ", " + c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1), 15, y + 5, TOP_LEFT);
        g.setFont(big);
        g.drawString(two(c.get(Calendar.HOUR_OF_DAY)) + ":" + two(c.get(Calendar.MINUTE)), 15, y + 5 + plain.getHeight(), TOP_LEFT);
        g.setFont(plain);
        g.setColor(SOFT);
        String s = "Up or down: the day\nLeft or right: the time";
        wrap(g, s, 10, foot - wrap(g, s, 0, 0, w - 20, false) - 4, w - 20, true);
        keys(g, "Change", "Save", "Back", w, foot);
    }

    private void lists(Graphics g, int y, int w, int foot) {
        String[][] all = lists;
        y = heading(g, "Checklists", "", y, w) + 2;
        if (all == null || all.length == 0) {
            g.setFont(plain);
            body(g, noLists, y + 6, w, foot);
            keys(g, "", "", "Back", w, foot);
            return;
        }
        String[][] rows = new String[all.length][];
        for (int i = 0; i < all.length; i++) {
            String[] lines = lines(all[i]);
            int n = ticks.count(all[i][0], lines);
            rows[i] = new String[] {all[i][0], n == lines.length ? "All done" : n + " of " + lines.length + " done", i < 9 ? "" + (i + 1) : ""};
        }
        list(g, rows, null, Math.min(listAt, all.length - 1), y, w, foot);
        keys(g, "", "Open", "Back", w, foot);
    }

    private static String[] lines(String[] list) {
        String[] l = new String[list.length - 1];
        System.arraycopy(list, 1, l, 0, l.length);
        return l;
    }

    private void ticks(Graphics g, int y, int w, int foot) {
        String[][] all = lists;
        if (listAt >= all.length) return;
        String[] l = all[listAt], lines = lines(l);
        y = heading(g, l[0], ticks.count(l[0], lines) + "/" + lines.length, y, w) + 2;
        int high = 1; // lines of text in each row
        for (int i = 0; i < lines.length; i++) if (bold.stringWidth(lines[i]) > w - 56) high = 2;
        int row = high * bold.getHeight() + 14, fits = Math.max(1, (foot - y) / row);
        int first = Math.max(0, Math.min(lineAt - fits / 2, lines.length - fits));
        for (int i = first; i < lines.length && i < first + fits; i++) {
            int t = y + (i - first) * row, b = t + (row - 2 - 16) / 2;
            boolean on = i == lineAt, done = ticks.on(l[0], lines[i]);
            if (on) glow(g, 4, t, w - 14, row - 2);
            g.setColor(on ? DARK : SOFT);
            g.drawRect(12, b, 16, 16);
            if (done) {
                g.setColor(on ? 0x2f7d12 : 0x8fdc50);
                for (int k = 0; k < 3; k++) {
                    g.drawLine(15, b + 7 + k, 19, b + 11 + k);
                    g.drawLine(19, b + 11 + k, 26, b + 2 + k);
                }
            }
            g.setFont(bold);
            g.setColor(on ? DARK : done ? DIM : INK);
            int tall = bold.stringWidth(lines[i]) > w - 56 ? 2 : 1;
            few(g, lines[i], 38, t + (row - 2 - tall * bold.getHeight()) / 2, w - 56, tall);
        }
        if (lines.length > fits) track(g, y, w, foot, first, fits, lines.length);
        keys(g, "Reset", lineAt < lines.length && ticks.on(l[0], lines[lineAt]) ? "Untick" : "Tick", "Back", w, foot);
    }

    private void pages(Graphics g, int y, int w, int foot) {
        String[][] all = pages;
        y = heading(g, "Notes", "", y, w) + 2;
        if (all == null || all.length == 0) {
            g.setFont(plain);
            body(g, noPages, y + 6, w, foot);
            keys(g, "", "", "Back", w, foot);
            return;
        }
        String[][] rows = new String[all.length][];
        for (int i = 0; i < all.length; i++) rows[i] = new String[] {all[i][0], all[i][1].replace('\n', ' '), i < 9 ? "" + (i + 1) : ""};
        list(g, rows, null, Math.min(pageAt, all.length - 1), y, w, foot);
        keys(g, "", "Open", "Back", w, foot);
    }

    private void settings(Graphics g, int y, int w, int foot) {
        y = heading(g, "Settings", "", y, w) + 2;
        list(g, new String[][] {{"Light up for messages", lightUp ? "On" : "Off", ""}}, null, 0, y, w, foot);
        keys(g, "", "Change", "Back", w, foot);
    }

    // ---- Parts that several screens share ----

    /** Rows of {name, line below, right hand text}, with the chosen one highlighted. */
    private void list(Graphics g, String[][] rows, int[] pics, int on, int y, int w, int foot) {
        int row = Math.max(ICON + 8, bold.getHeight() + plain.getHeight() + 8);
        int fits = Math.max(1, (foot - y) / row);
        int first = Math.max(0, Math.min(on - fits / 2, rows.length - fits));
        for (int i = first; i < rows.length && i < first + fits; i++) {
            int t = y + (i - first) * row;
            if (i == on) glow(g, 4, t, w - 14, row - 2);
            int x = pics == null ? 12 : 50;
            if (pics != null) icon(g, pics[i], 11, t + (row - 2 - ICON) / 2);
            g.setFont(plain);
            int right = plain.stringWidth(rows[i][2]);
            g.setColor(i == on ? DARK : INK);
            g.drawString(rows[i][2], w - 16, t + 5, TOP_RIGHT);
            g.setFont(bold);
            g.drawString(fit(rows[i][0], bold, w - x - 24 - right), x, t + 3, TOP_LEFT);
            g.setFont(plain);
            g.setColor(i == on ? DARK : SOFT);
            g.drawString(fit(rows[i][1], plain, w - x - 18), x, t + 3 + bold.getHeight(), TOP_LEFT);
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

    /** Like wrap, but in at most so many lines, the last of which is cut short if it must be. */
    private int few(Graphics g, String s, int x, int y, int width, int lines) {
        Font f = g.getFont();
        while (s.length() > 0) {
            int cut = s.length();
            if (lines > 1) while (cut > 0 && f.substringWidth(s, 0, cut) > width) cut = s.lastIndexOf(' ', cut - 1);
            if (cut <= 0) cut = s.length(); // One long word.
            g.drawString(fit(s.substring(0, cut), f, width), x, y, TOP_LEFT);
            y += f.getHeight();
            s = s.substring(cut).trim();
            if (--lines == 0) break;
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
