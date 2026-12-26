package uk.a17link.test;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** How the app looks: the blue Nokia screens, on a larger one. */
final class Look {
    static final int NIGHT = 0xff020b24, INK = 0xffffffff, SOFT = 0xffc3dcf7, BLUE = 0xff9bd4ff, DARK = 0xff04142f, GREEN = 0xff2f8f1c;
    private static final int PANEL = 0xeb0d2350, LINE = 0xff2a4f8e, KEY = 0xff0d3a86;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final Map<String, Bitmap> PICTURES = new HashMap<>();

    private final Activity a;

    Look(Activity a) { this.a = a; }

    int dp(int n) { return Math.round(n * a.getResources().getDisplayMetrics().density); }

    // Pictures are packed next to the code rather than in Android's own resources, because those only change with a real install.
    private static Bitmap bitmap(String name) {
        Bitmap b = PICTURES.get(name);
        if (b != null) return b;
        try (InputStream in = Update.asset("ui/" + name)) {
            b = BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            return null;
        }
        PICTURES.put(name, b);
        return b;
    }

    /** The blue sweep, which fills the screen and stays put while the page moves over it. */
    Drawable back() {
        Bitmap b = bitmap("back.jpg");
        if (b == null) return new ColorDrawable(NIGHT);
        return new ColorDrawable(NIGHT) {
            private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
            @Override public void draw(Canvas c) {
                super.draw(c);
                float w = getBounds().width(), h = getBounds().height(), by = Math.max(w / b.getWidth(), h / b.getHeight());
                Matrix m = new Matrix();
                m.setScale(by, by);
                m.postTranslate((w - b.getWidth() * by) / 2, (h - b.getHeight() * by) / 2);
                c.drawBitmap(b, m, smooth);
            }
        };
    }

    // ---- Places to put things ----

    LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout line() {
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams room(int above) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(above);
        return p;
    }

    LinearLayout.LayoutParams third(boolean gap, int height) {
        LinearLayout.LayoutParams p = third(gap);
        p.height = dp(height);
        return p;
    }

    LinearLayout.LayoutParams third(boolean gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1);
        if (gap) p.leftMargin = dp(8);
        return p;
    }

    void beside(LinearLayout to, View v, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
        p.leftMargin = dp(gap);
        to.addView(v, p);
    }

    LinearLayout card(LinearLayout to) {
        LinearLayout c = column();
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.setBackground(panel());
        to.addView(c, room(12));
        return c;
    }

    LinearLayout pale(LinearLayout to) {
        LinearLayout c = line();
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xfff2faff, 0xffbfe0fb, 0xff7db8ec});
        d.setCornerRadius(dp(14));
        c.setBackground(d);
        to.addView(c, room(12));
        return c;
    }

    private GradientDrawable panel() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(PANEL);
        d.setCornerRadius(dp(14));
        d.setStroke(Math.max(1, dp(1)), LINE);
        return d;
    }

    private Drawable ripple(Drawable under, int corner) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(INK);
        shape.setCornerRadius(dp(corner));
        return new RippleDrawable(ColorStateList.valueOf(0x449bd4ff), under, shape);
    }

    /** Makes a whole card one large button. */
    void press(LinearLayout card, View.OnClickListener press) {
        card.setBackground(ripple(panel(), 14));
        asButton(card);
        card.setOnClickListener(press);
    }

    private static void asButton(View v) {
        v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(host, i);
                i.setClassName(Button.class.getName());
            }
        });
    }

    // ---- Things ----

    TextView text(LinearLayout to, String s, int size, int colour, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        boolean across = to.getOrientation() == LinearLayout.HORIZONTAL;
        to.addView(t, new LinearLayout.LayoutParams(across ? WRAP : MATCH, WRAP));
        return t;
    }

    TextView oneLine(TextView t) {
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** A few words about the page. */
    void about(LinearLayout to, String s) {
        TextView t = text(to, s, 16, SOFT, false);
        t.setPadding(dp(4), dp(8), dp(4), 0);
    }

    void heading(LinearLayout to, String s) {
        TextView t = text(to, s, 17, BLUE, true);
        ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(22);
        t.setPadding(dp(4), 0, 0, 0);
        t.setAccessibilityHeading(true);
    }

    /** The name of the page, with the way back or the way to the settings. */
    LinearLayout top(String name, View.OnClickListener back, View.OnClickListener gear) {
        LinearLayout l = line();
        l.setMinimumHeight(dp(48));
        if (back != null) {
            TextView b = text(l, "\u2039", 34, INK, false);
            b.setGravity(Gravity.CENTER);
            b.setMinimumWidth(dp(48));
            b.setMinimumHeight(dp(48));
            b.setPadding(0, 0, 0, dp(6));
            b.setContentDescription("Back");
            b.setBackground(ripple(null, 24));
            asButton(b);
            b.setOnClickListener(back);
        }
        TextView t = text(l, name, 26, INK, true);
        t.setAccessibilityHeading(true);
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) t.getLayoutParams();
        p.width = 0;
        p.weight = 1;
        if (back == null) p.leftMargin = dp(4);
        if (gear != null) {
            ImageView g = picture("gear", 48, 48);
            g.setPadding(dp(7), dp(7), dp(7), dp(7));
            g.setContentDescription("Settings");
            g.setBackground(ripple(null, 24));
            asButton(g);
            g.setOnClickListener(gear);
            l.addView(g);
        }
        return l;
    }

    ImageView picture(String name, int w, int h) {
        ImageView v = new ImageView(a);
        v.setImageBitmap(bitmap(name + ".png"));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(w), dp(h)));
        return v;
    }

    /** A small photo with round corners. */
    ImageView thumb(Bitmap b) {
        ImageView v = new ImageView(a);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xff1b3a70);
        d.setCornerRadius(dp(8));
        v.setBackground(d);
        v.setClipToOutline(true);
        if (b != null) v.setImageBitmap(b);
        return v;
    }

    ImageView wide(LinearLayout to) {
        ImageView v = new ImageView(a);
        v.setAdjustViewBounds(true);
        v.setContentDescription("What the Nokia's camera sees");
        to.addView(v, room(12));
        return v;
    }

    Button button(LinearLayout to, String s, View.OnClickListener press) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(INK);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setStateListAnimator(null);
        GradientDrawable d = new GradientDrawable();
        d.setColor(KEY);
        d.setCornerRadius(dp(10));
        if (to.getBackground() == null && to.getChildCount() > 0 && to.getChildAt(0) instanceof LinearLayout) d.setStroke(dp(1), BLUE);
        b.setBackground(ripple(d, 10));
        b.setOnClickListener(press);
        to.addView(b, room(10));
        return b;
    }

    /** Returns the line under its name. */
    TextView tile(LinearLayout to, String icon, String name, boolean gap, View.OnClickListener press) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER);
        t.setMinimumHeight(dp(104));
        t.setPadding(dp(4), dp(6), dp(4), dp(8));
        t.setTag(name);
        t.addView(picture(icon, 44, 44));
        press(t, press);
        TextView n = oneLine(text(t, name, 16, INK, true)), s = oneLine(text(t, "", 13, SOFT, false));
        n.setGravity(Gravity.CENTER);
        s.setGravity(Gravity.CENTER);
        to.addView(t, third(gap));
        return s;
    }

    static final class Row {
        final LinearLayout view;
        private final TextView title, below;

        private Row(LinearLayout view, TextView title, TextView below) {
            this.view = view;
            this.title = title;
            this.below = below;
        }

        void say(String t, String s) {
            if (!t.contentEquals(title.getText())) title.setText(t);
            if (!s.contentEquals(below.getText())) below.setText(s);
            below.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    Row row(LinearLayout card, String title, String below, View.OnClickListener press) {
        thinLine(card);
        LinearLayout l = line(), c = column();
        l.setMinimumHeight(dp(56));
        l.setPadding(0, dp(6), 0, dp(6));
        beside(l, c, 0);
        TextView t = text(c, "", 17, INK, true), s = text(c, "", 15, SOFT, false);
        s.setMaxLines(2);
        s.setEllipsize(TextUtils.TruncateAt.END);
        if (press != null) {
            TextView more = text(l, "\u203a", 26, BLUE, false);
            more.setPadding(dp(10), 0, 0, dp(4));
            more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            l.setBackground(ripple(null, 8));
            asButton(l);
            l.setOnClickListener(press);
        }
        card.addView(l);
        Row r = new Row(l, t, s);
        r.say(title, below);
        return r;
    }

    void toggle(LinearLayout card, String name, boolean on, Consumer<Boolean> change) {
        thinLine(card);
        Switch s = new Switch(a);
        s.setText(name);
        s.setTextSize(17);
        s.setTextColor(INK);
        s.setMinHeight(dp(52));
        s.setChecked(on);
        int[][] when = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(when, new int[] {INK, 0xffaebccd}));
        s.setTrackTintList(new ColorStateList(when, new int[] {0xff3f8ff0, 0xff4a5f86}));
        s.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        s.setOnCheckedChangeListener((v, yes) -> change.accept(yes));
        card.addView(s, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void thinLine(LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View v = new View(a);
        v.setBackgroundColor(LINE);
        card.addView(v, new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(1))));
    }

    EditText type(LinearLayout to, String s, String name) {
        EditText e = new EditText(a);
        e.setText(s);
        e.setContentDescription(name);
        e.setTextSize(20);
        e.setTextColor(DARK);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xfff2faff);
        d.setCornerRadius(dp(10));
        e.setBackground(d);
        to.addView(e, room(12));
        return e;
    }

    Battery battery(LinearLayout to) {
        Battery b = new Battery(a);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(46), dp(22));
        p.leftMargin = dp(10);
        to.addView(b, p);
        return b;
    }

    static final class Battery extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int level;

        Battery(Activity a) { super(a); }

        void level(int percent) {
            level = percent;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float u = getWidth() / 46f;
            p.setColor(DARK);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * u);
            c.drawRoundRect(new RectF(u, u, 40 * u, 21 * u), 4 * u, 4 * u, p);
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(new RectF(42 * u, 7 * u, 45 * u, 15 * u), u, u, p);
            p.setColor(level <= 15 ? 0xffd8202c : GREEN);
            c.drawRoundRect(new RectF(4 * u, 4 * u, (4 + 33 * Math.max(4, level) / 100f) * u, 18 * u), 2 * u, 2 * u, p);
        }
    }
}
