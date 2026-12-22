package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Calendar;

/**
 * Shared design language (v2.1): dark glass car-UI — layered translucent
 * cards, hairline borders, soft glow accents, pill toggles, segmented
 * controls, floating dock. Day variant kept. No platform Switch (OEM
 * theme crash suspect in v1.1); toggles are self-drawn.
 */
public final class Ui {
    public static int BG, PANEL, TILE, TILE_EDGE, TEXT, SUB, ACCENT, ACCENT2, WARN, DANGER, BTN, BTN_TEXT;
    public static int GLASS_TOP, GLASS_BOTTOM, GLASS_EDGE, DOCK_BG;
    public static boolean day;

    static { applyTheme(false); }

    public static void applyTheme(boolean dayTheme) {
        day = dayTheme;
        if (dayTheme) {
            BG = Color.parseColor("#E9EFF4"); PANEL = Color.parseColor("#F4F8FB");
            TILE = Color.parseColor("#FFFFFF"); TILE_EDGE = Color.parseColor("#CBD9E4");
            TEXT = Color.parseColor("#0E1E2C"); SUB = Color.parseColor("#577086");
            ACCENT = Color.parseColor("#00A876"); ACCENT2 = Color.parseColor("#0077CC");
            WARN = Color.parseColor("#E8890C"); DANGER = Color.parseColor("#E53935");
            BTN = Color.parseColor("#D9E6EF"); BTN_TEXT = Color.parseColor("#0E1E2C");
            GLASS_TOP = 0xF7FFFFFF; GLASS_BOTTOM = 0xF2EDF4F9; GLASS_EDGE = 0xFFC3D4E2;
            DOCK_BG = 0xF5FFFFFF;
        } else {
            BG = Color.parseColor("#05080D"); PANEL = Color.parseColor("#0B1220");
            TILE = Color.parseColor("#101A2A"); TILE_EDGE = Color.parseColor("#22344D");
            TEXT = Color.parseColor("#F2F7FA"); SUB = Color.parseColor("#8FA6B8");
            ACCENT = Color.parseColor("#22E6A8"); ACCENT2 = Color.parseColor("#35B6FF");
            WARN = Color.parseColor("#FFB020"); DANGER = Color.parseColor("#FF5252");
            BTN = Color.parseColor("#16233A"); BTN_TEXT = Color.parseColor("#F2F7FA");
            GLASS_TOP = 0xF51A2942; GLASS_BOTTOM = 0xF20A1220; GLASS_EDGE = 0xFF2A425F;
            DOCK_BG = 0xF20C1626;
        }
    }

    /** Resolve theme mode pref (0 auto / 1 day / 2 night) and apply. Returns isDay. */
    public static boolean resolveAndApply(Context c) {
        int mode = Prefs.themeMode(c);
        boolean isDay;
        if (mode == 1) isDay = true;
        else if (mode == 2) isDay = false;
        else {
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            isDay = h >= 7 && h < 19;
        }
        applyTheme(isDay);
        return isDay;
    }

    /** v2.38 real version from the installed package (no
     *  hardcoded version strings in UI — they went stale). */
    public static String versionLabel(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            return "v" + pi.versionName;
        } catch (Throwable t) { return ""; }
    }
    public static long versionCode(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28
                    ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) { return 0; }
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable rounded(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, 1)), stroke);
        return d;
    }

    /** Vertical glass gradient + hairline edge. */
    public static GradientDrawable glass(Context c, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{GLASS_TOP, GLASS_BOTTOM});
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(Math.max(1, dp(c, 1)), GLASS_EDGE);
        return d;
    }

    /** v2.29 glass whose fill/edge alpha follows the module
     *  transparency setting (0 = original solid, 100 = invisible). */
    public static GradientDrawable glassAlpha(Context c, float radiusDp,
                                              int transparency) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        withAlpha(GLASS_TOP, DashMath.moduleBoxAlpha(
                                android.graphics.Color.alpha(GLASS_TOP), transparency)),
                        withAlpha(GLASS_BOTTOM, DashMath.moduleBoxAlpha(
                                android.graphics.Color.alpha(GLASS_BOTTOM), transparency))});
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(Math.max(1, dp(c, 1)),
                withAlpha(GLASS_EDGE, DashMath.moduleBoxAlpha(
                        android.graphics.Color.alpha(GLASS_EDGE), transparency)));
        return d;
    }

    public static GradientDrawable glassAccent(Context c, float radiusDp, int accent) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{withAlpha(accent, 0x3D), GLASS_BOTTOM});
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(Math.max(1, dp(c, 1.2f)), accent);
        return d;
    }

    public static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** Pressed-state wrapper so every tappable surface answers the finger. */
    public static StateListDrawable pressable(Context c, float radiusDp,
                                              android.graphics.drawable.Drawable normal) {
        GradientDrawable pressed = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{withAlpha(ACCENT2, 0x40), withAlpha(ACCENT2, 0x1A)});
        pressed.setCornerRadius(dp(c, radiusDp));
        pressed.setStroke(Math.max(1, dp(c, 1)), withAlpha(ACCENT2, 0x99));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        return s;
    }

    public static Button button(Context c, String text, float textSp) {
        Button b = new Button(c);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        b.setTextColor(BTN_TEXT);
        b.setAllCaps(false);
        b.setBackground(pressable(c, 14, glass(c, 14)));
        b.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
        b.setMinHeight(dp(c, 44));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 26) {
            b.setAutoSizeTextTypeUniformWithConfiguration(10, (int) textSp, 1,
                    TypedValue.COMPLEX_UNIT_SP);
        }
        return b;
    }

    public static Button accentButton(Context c, String text, float textSp, int fill) {
        Button b = button(c, text, textSp);
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(fill, 0.18f), fill});
        d.setCornerRadius(dp(c, 14));
        b.setBackground(pressable(c, 14, d));
        b.setTextColor(Color.parseColor("#06231A"));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    public static int lighten(int color, float f) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        r += (255 - r) * f; g += (255 - g) * f; b += (255 - b) * f;
        return Color.rgb(r, g, b);
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Telemetry tile: label over tabular value, glass, auto-shrinking text
     *  so large system fonts cannot clip values. */
    public static LinearLayout tile(Context c, String label, TextView[] holder) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(glass(c, 14));
        box.setPadding(dp(c, 4), dp(c, 3), dp(c, 4), dp(c, 3));
        TextView lab = text(c, label, 9.5f, SUB, false);
        lab.setSingleLine(true);
        lab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lab.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 26)
            lab.setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, TypedValue.COMPLEX_UNIT_SP);
        TextView val = text(c, "--", 14, TEXT, true);
        val.setGravity(Gravity.CENTER);
        val.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        val.setSingleLine(true);
        val.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 26)
            val.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        box.addView(lab, new LinearLayout.LayoutParams(-1, -2));
        box.addView(val, new LinearLayout.LayoutParams(-1, -2));
        holder[0] = val;
        return box;
    }

    public static LinearLayout.LayoutParams weight(float w, int h) {
        return new LinearLayout.LayoutParams(0, h, w);
    }

    public static void setTextIfChanged(TextView t, String s) {
        if (t != null && !s.contentEquals(t.getText())) t.setText(s);
    }

    /** Add display-cutout / system-bar safe padding on top of base padding. */
    public static void applySafePadding(final View v, final int l, final int t,
                                        final int r, final int b) {
        v.setPadding(l, t, r, b);
        v.setOnApplyWindowInsetsListener((view, insets) -> {
            int sl = insets.getSystemWindowInsetLeft();
            int st = insets.getSystemWindowInsetTop();
            int sr = insets.getSystemWindowInsetRight();
            int sb = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                sl = Math.max(sl, insets.getDisplayCutout().getSafeInsetLeft());
                st = Math.max(st, insets.getDisplayCutout().getSafeInsetTop());
                sr = Math.max(sr, insets.getDisplayCutout().getSafeInsetRight());
                sb = Math.max(sb, insets.getDisplayCutout().getSafeInsetBottom());
            }
            view.setPadding(l + sl, t + st, r + sr, b + sb);
            return insets;
        });
        v.requestApplyInsets();
    }

    // ---------- grouped rows (Settings / More) ----------
    public static TextView sectionHeader(Context c, String title) {
        TextView t = text(c, title, 13, ACCENT, true);
        t.setLetterSpacing(0.12f);
        t.setPadding(dp(c, 6), dp(c, 18), dp(c, 4), dp(c, 8));
        return t;
    }

    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(c, 20));
        card.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(c, 3));
        return card;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(withAlpha(GLASS_EDGE, 0x66));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1)));
        lp.leftMargin = dp(c, 64);
        lp.rightMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    private static final int[] CHIP_COLORS = {
            0xFF0E9F6E, 0xFF1D7FE0, 0xFFF59E0B, 0xFF8B5CF6,
            0xFFEC4899, 0xFF06B6D4, 0xFFF43F5E, 0xFF65A30D};

    public static int chipColor(int seed) {
        return CHIP_COLORS[Math.abs(seed) % CHIP_COLORS.length];
    }

    /** Icon chip + title + subtitle row; right view or chevron. */
    public static LinearLayout iconRow(Context c, int icon, String title,
                                       String subtitle, View right,
                                       View.OnClickListener click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        row.setMinimumHeight(dp(c, 60));
        row.setBackground(pressable(c, 14,
                rounded(0x00000000, 0, 14, c)));
        Icons.IconView iv = new Icons.IconView(c, icon, chipColor(icon * 7 + title.length()));
        row.addView(iv, new LinearLayout.LayoutParams(dp(c, 42), dp(c, 42)));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(c, 13), 0, dp(c, 8), 0);
        TextView t = text(c, title, 16, TEXT, false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 12.5f, SUB, false);
            sub.setMaxLines(2);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(c, 3);
            texts.addView(sub, slp);
        }
        row.addView(texts, weight(1, -2));
        if (right != null) {
            row.addView(right);
        } else if (click != null) {
            TextView chev = text(c, "›", 24, SUB, false);
            chev.setGravity(Gravity.CENTER);
            row.addView(chev, new LinearLayout.LayoutParams(dp(c, 28), -2));
        }
        if (click != null) {
            row.setClickable(true);
            row.setOnClickListener(click);
        }
        return row;
    }

    public static TextView valueText(Context c, String s) {
        TextView t = text(c, s, 13.5f, ACCENT2, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(withAlpha(ACCENT2, day ? 0x1A : 0x26),
                withAlpha(ACCENT2, 0x55), 12, c));
        t.setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 6));
        t.setMaxWidth(dp(c, 190));
        return t;
    }

    /** Page header: pill back button + big title. */
    public static LinearLayout pageHeader(Context c, String title, View.OnClickListener back) {
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(c, 2), 0, dp(c, 4));
        Button b = button(c, "← 返回", 15);
        b.setOnClickListener(back);
        head.addView(b, new LinearLayout.LayoutParams(dp(c, 92), dp(c, 46)));
        TextView t = text(c, title, 24, TEXT, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(c, 16), 0, 0, 0);
        head.addView(t, weight(1, -2));
        return head;
    }

    // ---------- self-drawn pill toggle ----------
    public static class ToggleView extends View {
        private boolean on;
        private float knob; // 0..1 animated
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        public ToggleView(Context c, boolean initial) {
            super(c);
            on = initial;
            knob = initial ? 1f : 0f;
            setClickable(true);
            setContentDescription(initial ? "开" : "关");
        }

        public boolean isOn() { return on; }

        public void setOn(boolean v) {
            on = v;
            setContentDescription(v ? "开" : "关");
            animate().cancel();
            final float from = knob, to = v ? 1f : 0f;
            android.animation.ValueAnimator a =
                    android.animation.ValueAnimator.ofFloat(from, to);
            a.setDuration(180);
            a.addUpdateListener(an -> {
                knob = (Float) an.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(dp(getContext(), 58), dp(getContext(), 34));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = h / 2f;
            int trackOff = day ? 0xFFC7D5E0 : 0xFF24344C;
            int track = blend(trackOff, ACCENT, knob);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(track);
            oval.set(0, 0, w, h);
            cv.drawRoundRect(oval, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(getContext(), 1)));
            paint.setColor(withAlpha(GLASS_EDGE, 0xAA));
            cv.drawRoundRect(oval, r, r, paint);
            float kr = r - dp(getContext(), 3);
            float kx = r + knob * (w - 2 * r);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setShadowLayer(dp(getContext(), 3), 0, dp(getContext(), 1), 0x66000000);
            cv.drawCircle(kx, r, kr, paint);
            paint.clearShadowLayer();
        }

        private int blend(int a, int b, float f) {
            return Color.rgb(
                    (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                    (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                    (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
        }
    }

    // ---------- segmented control ----------
    public interface OnSegment { void onSelect(int index); }

    public static LinearLayout segmented(Context c, String[] labels, int selected,
                                         OnSegment cb) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(rounded(withAlpha(BTN, 0xCC), GLASS_EDGE, 14, c));
        bar.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        final Button[] btns = new Button[labels.length];
        final int[] sel = {selected};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = new Button(c);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setIncludeFontPadding(false);
            b.setMinHeight(dp(c, 40));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setStateListAnimator(null);
            b.setOnClickListener(v -> {
                sel[0] = idx;
                styleSegmented(c, btns, sel[0]);
                if (cb != null) cb.onSelect(idx);
            });
            btns[i] = b;
            LinearLayout.LayoutParams lp = weight(1, dp(c, 42));
            if (i > 0) lp.leftMargin = dp(c, 3);
            bar.addView(b, lp);
        }
        styleSegmented(c, btns, sel[0]);
        bar.setTag(btns);
        return bar;
    }

    private static void styleSegmented(Context c, Button[] btns, int sel) {
        for (int i = 0; i < btns.length; i++) {
            boolean on = i == sel;
            if (on) {
                GradientDrawable d = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{lighten(ACCENT, 0.15f), ACCENT});
                d.setCornerRadius(dp(c, 11));
                btns[i].setBackground(d);
                btns[i].setTextColor(0xFF06231A);
                btns[i].setTypeface(Typeface.DEFAULT_BOLD);
                btns[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            } else {
                btns[i].setBackground(rounded(0x00000000, 0, 11, c));
                btns[i].setTextColor(SUB);
                btns[i].setTypeface(Typeface.DEFAULT);
                btns[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            }
        }
    }

    /** Style the platform SeekBar into the design language. */
    public static void styleSeekBar(Context c, SeekBar sb) {
        try {
            GradientDrawable track = rounded(withAlpha(GLASS_EDGE, 0x88), 0, 3, c);
            GradientDrawable fill = rounded(ACCENT, 0, 3, c);
            android.graphics.drawable.ClipDrawable clip =
                    new android.graphics.drawable.ClipDrawable(fill, Gravity.START,
                            android.graphics.drawable.ClipDrawable.HORIZONTAL);
            android.graphics.drawable.LayerDrawable layers =
                    new android.graphics.drawable.LayerDrawable(
                            new android.graphics.drawable.Drawable[]{track, clip});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            sb.setProgressDrawable(layers);
            GradientDrawable thumb = new GradientDrawable();
            thumb.setShape(GradientDrawable.OVAL);
            thumb.setColor(0xFFFFFFFF);
            thumb.setStroke(Math.max(1, dp(c, 2)), ACCENT);
            thumb.setSize(dp(c, 24), dp(c, 24));
            sb.setThumb(thumb);
            sb.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        } catch (Throwable ignored) {}
    }

    /** Mini live preview of a dashboard style, drawn originally. */
    public static class StylePreviewView extends View {
        private final int style;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path path = new Path();

        public StylePreviewView(Context c, int style) {
            super(c);
            this.style = style;
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float cx = w / 2f, cy = h * 0.56f, r = Math.min(w * 0.34f, h * 0.40f);
            int acc = style == 0 ? 0xFF9FD0FF : style == 1 ? 0xFFFFC400 : 0xFF22E6A8;
            // clip EVERYTHING to the card's rounded rect — particles,
            // moon glow and arc can never spill outside the card
            cv.save();
            path.reset();
            oval.set(0, 0, w, h);
            path.addRoundRect(oval, dp(getContext(), 12), dp(getContext(), 12),
                    Path.Direction.CW);
            cv.clipPath(path);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(style == 1 ? 0xFF070604 : 0xFF050914);
            cv.drawRect(0, 0, w, h, paint);
            java.util.Random rnd = new java.util.Random(42 + style);
            if (style == 0) {
                // confined moon: effect ring + smaller moon inside it
                float ringR = Math.min(w, h) * 0.47f;
                cv.save();
                path.reset();
                path.addCircle(cx, cy, ringR, Path.Direction.CW);
                cv.clipPath(path);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF050B16);
                cv.drawCircle(cx, cy, ringR, paint);
                for (int i = 0; i < 42; i++) {
                    double a = rnd.nextDouble() * Math.PI * 2;
                    double d = Math.sqrt(rnd.nextDouble()) * 0.97;
                    paint.setColor(Color.argb(90 + rnd.nextInt(140), 210, 228, 255));
                    cv.drawCircle(cx + (float) (Math.cos(a) * d * ringR),
                            cy + (float) (Math.sin(a) * d * ringR),
                            1f + rnd.nextFloat() * 1.6f, paint);
                }
                float mr = ringR * 0.71f, mx = cx + w * 0.035f, my = cy;
                paint.setColor(0x229FD0FF);
                cv.drawCircle(mx, my, mr * 1.10f, paint);
                RadialGradient g = new RadialGradient(mx - mr * 0.35f, my - mr * 0.35f,
                        mr * 1.5f, new int[]{0xFFF4F7FA, 0xFFC9D4DE, 0xFF8FA3B5},
                        new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
                paint.setShader(g);
                cv.drawCircle(mx, my, mr, paint);
                paint.setShader(null);
                for (int i = 0; i < 34; i++) {
                    double a = rnd.nextDouble() * Math.PI * 2;
                    double d = Math.sqrt(rnd.nextDouble()) * 0.92;
                    float x = mx + (float) (Math.cos(a) * d * mr);
                    float y = my + (float) (Math.sin(a) * d * mr);
                    float cr = mr * (0.02f + (float) Math.pow(rnd.nextDouble(), 2) * 0.07f);
                    paint.setColor(Color.argb(14 + rnd.nextInt(22), 62, 78, 98));
                    cv.drawCircle(x, y, cr, paint);
                    paint.setColor(Color.argb(10 + rnd.nextInt(20), 255, 255, 255));
                    cv.drawCircle(x - cr * 0.3f, y - cr * 0.3f, cr * 0.75f, paint);
                }
                RadialGradient sc = new RadialGradient(cx, cy, r * 1.45f,
                        new int[]{0x9908101E, 0x4D08101E, 0x0008101E},
                        new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP);
                paint.setShader(sc);
                cv.drawCircle(cx, cy, r * 1.45f, paint);
                paint.setShader(null);
                cv.restore();
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                oval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
                paint.setColor(0x669FD0FF);
                paint.setStrokeWidth(Math.max(1.5f, r * 0.03f));
                cv.drawOval(oval, paint);
                paint.setColor(0xCC9FD0FF);
                cv.drawArc(oval, -132f, 84f, false, paint);
                paint.setStyle(Paint.Style.FILL);
            } else if (style == 1) {
                // forward particle tunnel: radial streaks + surge rings
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                float maxR = (float) Math.hypot(w, h) * 0.52f;
                for (int i = 0; i < 5; i++) {
                    float age = 0.12f + i * 0.19f;
                    float rr = DashMath.tunnelProjection(age)[0] * maxR;
                    paint.setColor(withAlpha(0xFFFFC400,
                            (int) (Math.sin(age * Math.PI) * 130)));
                    paint.setStrokeWidth(1.2f + age * 3.2f);
                    cv.drawCircle(cx, cy, rr, paint);
                }
                for (int i = 0; i < 420; i++) {
                    double ang = rnd.nextDouble() * Math.PI * 2;
                    float depth = 0.03f + 0.97f
                            * (float) Math.pow(rnd.nextFloat(), 0.78);
                    float headR = DashMath.tunnelProjection(depth)[0] * maxR;
                    float tailR = DashMath.tunnelProjection(
                            DashMath.tunnelTrailDepth(depth, 0.9f, 1.2f))[0] * maxR;
                    int col = rnd.nextInt(3) == 0 ? 0xFFFF8F00
                            : rnd.nextInt(2) == 0 ? 0xFFFFC400 : 0xFFFFEC8A;
                    paint.setColor(withAlpha(col,
                            70 + (int) (170 * depth * rnd.nextFloat())));
                    paint.setStrokeWidth(1.1f + depth * 2.4f);
                    cv.drawLine(cx + (float) Math.cos(ang) * tailR,
                            cy + (float) Math.sin(ang) * tailR,
                            cx + (float) Math.cos(ang) * headR,
                            cy + (float) Math.sin(ang) * headR, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            } else {
                RadialGradient g = new RadialGradient(cx, cy, r * 2.1f,
                        new int[]{0x3322E6A8, 0x00000000},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP);
                paint.setShader(g);
                cv.drawCircle(cx, cy, r * 2.1f, paint);
                paint.setShader(null);
            }
            // arc + number (moon: arc ring outside the moon)
            float arcR = style == 0
                    ? Math.min(w, h) * 0.47f * 0.86f : r;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(arcR * 0.12f);
            oval.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
            paint.setColor(style == 0 ? 0x4D0A1220 : 0x2EFFFFFF);
            cv.drawArc(oval, 135, 270, false, paint);
            paint.setColor(acc);
            cv.drawArc(oval, 135, 270 * 0.55f, false, paint);
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextSize(arcR * 0.98f);
            textPaint.setTextSkewX(style == 1 ? -0.26f : 0f);
            cv.drawText("58", cx, cy + arcR * 0.26f, textPaint);
            textPaint.setTextSkewX(0f);
            cv.restore();
        }
    }
}
