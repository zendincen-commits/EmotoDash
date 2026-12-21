package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Traffic-light countdown card (v2.5). Shows ONLY fresh real data
 * from TrafficLight state (Gaode app navigation notification /
 * broadcast); MainActivity hides it completely when there is none.
 * Three lamp dots (active one lit) + colour word + seconds.
 */
public class TrafficLightView extends View {
    public int color = TrafficLight.NONE;
    public int seconds = -1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public TrafficLightView(Context c) {
        super(c);
        setVisibility(GONE);
    }

    public void setData(int color, int seconds) {
        if (color != this.color || seconds != this.seconds) {
            this.color = color;
            this.seconds = seconds;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(Ui.dp(getContext(), 190),
                Ui.dp(getContext(), 46));
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        if (color == TrafficLight.NONE || seconds < 0) return;
        int w = getWidth(), h = getHeight();
        Context ctx = getContext();
        // v2.13: card width may clamp to the free band between
        // modules — scale lamps/text to fit, never spill
        float k = Math.min(1f, w / (float) Ui.dp(ctx, 190));
        rect.set(1, 1, w - 1, h - 1);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(232, 8, 14, 24));
        cv.drawRoundRect(rect, Ui.dp(ctx, 16), Ui.dp(ctx, 16), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, Ui.dp(ctx, 1)));
        paint.setColor(Color.argb(120, 255, 255, 255));
        cv.drawRoundRect(rect, Ui.dp(ctx, 16), Ui.dp(ctx, 16), paint);
        paint.setStyle(Paint.Style.FILL);

        int[] lampColors = {0xFFFF3B30, 0xFFFFCC00, 0xFF2EE66B};
        int[] lampKinds = {TrafficLight.RED, TrafficLight.YELLOW,
                TrafficLight.GREEN};
        float cy = h / 2f;
        for (int i = 0; i < 3; i++) {
            float cx = (Ui.dp(ctx, 22) + i * Ui.dp(ctx, 26)) * k;
            boolean lit = lampKinds[i] == color;
            if (lit) {
                paint.setColor(Color.argb(70,
                        Color.red(lampColors[i]), Color.green(lampColors[i]),
                        Color.blue(lampColors[i])));
                cv.drawCircle(cx, cy, Ui.dp(ctx, 13) * k, paint);
            }
            paint.setColor(lit ? lampColors[i]
                    : Color.argb(70, 160, 175, 190));
            cv.drawCircle(cx, cy, Ui.dp(ctx, 9) * k, paint);
            if (lit) {
                paint.setColor(Color.argb(160, 255, 255, 255));
                cv.drawCircle(cx - Ui.dp(ctx, 3) * k, cy - Ui.dp(ctx, 3) * k,
                        Ui.dp(ctx, 3) * k, paint);
            }
        }
        String word = color == TrafficLight.RED ? "红灯"
                : color == TrafficLight.YELLOW ? "黄灯" : "绿灯";
        paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(Ui.dp(ctx, 19) * k);
        paint.setColor(lampColors[color - 1]);
        String txt = word + " " + seconds + "秒";
        cv.drawText(txt, Ui.dp(ctx, 86) * k, cy + Ui.dp(ctx, 7) * k, paint);
        paint.setFakeBoldText(false);
    }
}
