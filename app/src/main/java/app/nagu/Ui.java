package app.nagu;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared helpers so every screen has the same Sticker Journal look: dotted paper, thin ink outlines,
 *  washi-tape labels and stickers with a small hard shadow. */
final class Ui {
    private Ui() { }

    // Tape colours look the same in light and dark mode, and text on them is always dark ink.
    static final int TAPE_INK = 0xFF2B2833, MUSTARD = 0xFFF6C95E, PINK_T = 0xFFF7B5C2, MINT = 0xFFA8DDBF,
            SKY = 0xFFB9D4F5, LILAC = 0xFFD5C6F2, CORAL = 0xFFFF9F8A;
    // Theme colours. init() switches them for dark mode; they start with the light values.
    static int PAPER = 0xFFFBF6EC, DOT = 0xFFE2D6C0, CARD = 0xFFFFFFFF, INK = 0xFF2B2833, LINE = 0xFF2B2833,
            HARD = 0xFF2B2833, MUTE = 0xFF625B6B, SOFT = 0xFFF6EFE1, BLUSH = 0xFFFFF1EA, WARN = 0xFFB8323A,
            GOOD = 0xFF1E7A4C, STREAK = 0xFF8A5300;
    static boolean dark;
    private static Typeface hand, sans, sansBold;

    static void init(Context c) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            PAPER = 0xFF1B2131; DOT = 0xFF2C3449; CARD = 0xFF252C3F; INK = 0xFFEFE7D7; LINE = 0xFFEFE7D7; HARD = 0xFF0B0E17;
            MUTE = 0xFFB4AEC1; SOFT = 0xFF20273A; BLUSH = 0xFF33293B; WARN = 0xFFFF9C93; GOOD = 0xFF93D2AE; STREAK = 0xFFF2C46D;
        } else {
            PAPER = 0xFFFBF6EC; DOT = 0xFFE2D6C0; CARD = 0xFFFFFFFF; INK = 0xFF2B2833; LINE = 0xFF2B2833; HARD = 0xFF2B2833;
            MUTE = 0xFF625B6B; SOFT = 0xFFF6EFE1; BLUSH = 0xFFFFF1EA; WARN = 0xFFB8323A; GOOD = 0xFF1E7A4C; STREAK = 0xFF8A5300;
        }
        fonts(c);
    }

    private static void fonts(Context c) {
        if (hand != null) return;
        try {
            hand = c.getResources().getFont(R.font.gaegu_bold);
            sans = c.getResources().getFont(R.font.dmsans_regular);
            sansBold = c.getResources().getFont(R.font.dmsans_bold);
        } catch (Exception e) {
            hand = Typeface.create("casual", Typeface.BOLD);
            sans = Typeface.create("sans-serif", Typeface.NORMAL);
            sansBold = Typeface.create("sans-serif", Typeface.BOLD);
        }
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static float dpf(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** Text that reads well on a fill: dark ink on light fills, light ink on dark fills. */
    static int inkOn(int fill) {
        int r = (fill >> 16) & 0xFF, g = (fill >> 8) & 0xFF, b = fill & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) > 140 ? TAPE_INK : 0xFFEFE7D7;
    }

    /** A flat rounded box with a thin ink outline (strokeDp > 0) or none. */
    static GradientDrawable box(Context c, int fill, int radiusDp, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) g.setStroke(Math.max(1, Math.round(dpf(c, 1.5f))), LINE);
        return g;
    }

    /** A dashed outline box, like a space to write in. */
    static GradientDrawable dashed(Context c, int fill, int radiusDp, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, Math.round(dpf(c, 1.5f))), color, dpf(c, 5), dpf(c, 4));
        return g;
    }

    /** A sticker: an outlined box sitting on a small hard shadow, offset down and to the right. */
    static LayerDrawable sticker(Context c, int fill, int radiusDp, int offXdp, int offYdp, boolean pressed) {
        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(HARD);
        shadow.setCornerRadius(dp(c, radiusDp));
        LayerDrawable l = new LayerDrawable(new Drawable[]{shadow, box(c, fill, radiusDp, 1)});
        int ox = dp(c, offXdp), oy = dp(c, offYdp);
        l.setLayerInset(0, ox, oy, 0, 0);
        if (pressed) l.setLayerInset(1, ox - dp(c, 1), oy - dp(c, 1), dp(c, 1), dp(c, 1));
        else l.setLayerInset(1, 0, 0, ox, oy);
        return l;
    }

    static TextView text(Context c, String s, float sp, boolean bold, int color) {
        fonts(c);
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(bold ? sansBold : sans);
        return t;
    }

    /** Handwritten text, for headings, Nagu's speech and labels. */
    static TextView hand(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, true, color);
        t.setTypeface(hand);
        t.setLetterSpacing(-0.02f);
        return t;
    }

    static void useHand(TextView t, float sp) {
        fonts(t.getContext());
        t.setTypeface(hand);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setLetterSpacing(-0.02f);
    }

    /** A strip of washi tape with a handwritten label. */
    static TextView tape(Context c, String s, int color, float rotation) {
        TextView t = hand(c, s, 22, TAPE_INK);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, 2));
        t.setBackground(g);
        t.setPadding(dp(c, 12), dp(c, 2), dp(c, 12), dp(c, 4));
        t.setRotation(rotation);
        return t;
    }

    static Button button(Context c, String label, int fill, int ignoredInk) {
        fonts(c);
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(inkOn(fill));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(sansBold);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, sticker(c, fill, 14, 2, 3, true));
        s.addState(new int[]{}, sticker(c, fill, 14, 2, 3, false));
        b.setBackground(s);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 50));
        b.setMinimumHeight(dp(c, 50));
        b.setPadding(dp(c, 14), 0, dp(c, 16), dp(c, 3));
        return b;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** A sticker card. The extra right and bottom padding leaves room for its shadow. */
    static LinearLayout card(Context c, int fill) {
        LinearLayout l = col(c);
        l.setBackground(sticker(c, fill, 18, 3, 4, false));
        int p = dp(c, 14);
        l.setPadding(p, p, p + dp(c, 3), p + dp(c, 4));
        return l;
    }

    static LinearLayout.LayoutParams full(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    static LinearLayout.LayoutParams weight(Context c, float w, int startDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
        lp.setMarginStart(dp(c, startDp));
        return lp;
    }

    static LinearLayout.LayoutParams wrap(Context c, int startDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(c, startDp));
        return lp;
    }

    static View gap(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dp)));
        return v;
    }

    static int faceFor(int level) {
        return level >= 3 ? R.drawable.nagu_furious : level >= 2 ? R.drawable.nagu_angry : R.drawable.nagu_calm;
    }

    /** Dotted journal paper, used as the background of every screen. */
    static final class Paper extends Drawable {
        private final Paint bg = new Paint(), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float step, r;

        Paper(Context c) { this(c, PAPER, DOT); }

        Paper(Context c, int bgColor, int dotColor) {
            bg.setColor(bgColor);
            dot.setColor(dotColor);
            step = dpf(c, 20);
            r = dpf(c, 1.3f);
        }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            cv.drawRect(b, bg);
            for (float y = b.top + step / 2; y < b.bottom; y += step)
                for (float x = b.left + step / 2; x < b.right; x += step) cv.drawCircle(x, y, r, dot);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
