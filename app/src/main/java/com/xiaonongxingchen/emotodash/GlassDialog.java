package com.xiaonongxingchen.emotodash;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * App-styled dialog (v2.16): replaces every grey system AlertDialog
 * with the dark-glass car-UI language — rounded glass panel, big
 * title, clear body text, large glove-friendly buttons. Builder
 * mirrors the AlertDialog calls it replaces.
 */
public final class GlassDialog {
    public interface OnButton { void onClick(); }

    private final Context ctx;
    private String title, message;
    private View customView;
    private boolean cancelable = true;
    private String posText, neuText, negText;
    private OnButton posCb, neuCb, negCb;
    private boolean posDanger, negDanger;
    private float widthFrac = 0.62f;

    public GlassDialog(Context c) { ctx = c; }

    public GlassDialog title(String t) { title = t; return this; }
    public GlassDialog message(String m) { message = m; return this; }
    public GlassDialog view(View v) { customView = v; return this; }
    public GlassDialog cancelable(boolean v) { cancelable = v; return this; }
    public GlassDialog widthFrac(float f) { widthFrac = f; return this; }
    public GlassDialog positive(String t, OnButton cb) { posText = t; posCb = cb; return this; }
    public GlassDialog positiveDanger(String t, OnButton cb) {
        posText = t; posCb = cb; posDanger = true; return this;
    }
    public GlassDialog neutral(String t, OnButton cb) { neuText = t; neuCb = cb; return this; }
    public GlassDialog negative(String t, OnButton cb) { negText = t; negCb = cb; return this; }
    public GlassDialog negativeDanger(String t, OnButton cb) {
        negText = t; negCb = cb; negDanger = true; return this;
    }

    public Dialog show() {
        final Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.glass(ctx, 24));
        panel.setPadding(Ui.dp(ctx, 26), Ui.dp(ctx, 22), Ui.dp(ctx, 26), Ui.dp(ctx, 20));
        if (title != null && !title.isEmpty()) {
            TextView t = Ui.text(ctx, title, 21, Ui.TEXT, true);
            t.setPadding(0, 0, 0, Ui.dp(ctx, 10));
            panel.addView(t);
        }
        if (message != null && !message.isEmpty()) {
            TextView m = Ui.text(ctx, message, 16, Ui.SUB, false);
            m.setLineSpacing(Ui.dp(ctx, 4), 1f);
            ScrollView sv = new ScrollView(ctx);
            sv.addView(m);
            panel.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        }
        if (customView != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dp(ctx, 6);
            panel.addView(customView, lp);
        }
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        boolean any = false;
        if (negText != null) { row.addView(makeButton(d, negText, negCb, negDanger, false)); any = true; }
        if (neuText != null) { row.addView(makeButton(d, neuText, neuCb, false, false)); any = true; }
        if (posText != null) { row.addView(makeButton(d, posText, posCb, posDanger, true)); any = true; }
        if (any) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(ctx, 54));
            lp.topMargin = Ui.dp(ctx, 18);
            panel.addView(row, lp);
        }
        d.setContentView(panel);
        d.setCancelable(cancelable);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            p.dimAmount = 0.62f;
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            int sh = ctx.getResources().getDisplayMetrics().heightPixels;
            p.width = Math.min((int) (sw * widthFrac), Ui.dp(ctx, 760));
            p.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            if (p.height > sh) p.height = (int) (sh * 0.92f);
            w.setAttributes(p);
            w.setGravity(Gravity.CENTER);
        }
        try { d.show(); } catch (Throwable ignored) {}
        return d;
    }

    private Button makeButton(final Dialog d, String text, final OnButton cb,
                              boolean danger, boolean primary) {
        Button b;
        if (danger) b = Ui.accentButton(ctx, text, 16, Ui.DANGER);
        else if (primary) b = Ui.accentButton(ctx, text, 16, Ui.ACCENT);
        else b = Ui.button(ctx, text, 16);
        if (danger) b.setTextColor(0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        lp.leftMargin = Ui.dp(ctx, 10);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            d.dismiss();
            if (cb != null) {
                try { cb.onClick(); } catch (Throwable ignored) {}
            }
        });
        return b;
    }

    /** Convenience confirm dialog: title + message + 取消 / 确定. */
    public static void confirm(Context c, String title, String msg,
                               String okText, boolean danger, OnButton ok) {
        GlassDialog g = new GlassDialog(c).title(title).message(msg)
                .negative("取消", null);
        if (danger) g.positiveDanger(okText, ok); else g.positive(okText, ok);
        g.show();
    }
}
