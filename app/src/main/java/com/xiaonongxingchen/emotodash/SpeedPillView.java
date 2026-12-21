package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Small top-centre speed capsule shown while the music page is open
 * (v2.11): big number + km/h + 驻车/巡航 state, semi-transparent so
 * the map stays readable. The traffic-light card shifts below it
 * when both are present (traffic light keeps priority position
 * directly under the pill, never overlapping).
 */
public class SpeedPillView extends View {
    public float speedKmh;
    public int speedDigit = -1; // v2.18 anti-flicker digit (km/h)
    public boolean mph;
    public boolean overspeed;
    public int accent = 0xFF22E6A8;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public SpeedPillView(Context c) { super(c); }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float s = Math.max(1.6f, h / 52f);
        float alpha = getAlpha();
        rect.set(0, 0, w, h);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Ui.withAlpha(Ui.day ? 0xD9EDF4F9 : 0xCC0A1424,
                (int) (210 * alpha)));
        cv.drawRoundRect(rect, h / 2f, h / 2f, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.2f * s);
        stroke.setColor(Ui.withAlpha(overspeed ? 0xFFFF5252 : accent,
                (int) (140 * alpha)));
        cv.drawRoundRect(rect, h / 2f, h / 2f, stroke);

        float shown = speedDigit >= 0
                ? (mph ? speedDigit * 0.621371f : speedDigit)
                : (mph ? speedKmh * 0.621371f : speedKmh);
        String num = String.valueOf(Math.round(shown));
        String unit = mph ? "mph" : "km/h";
        String state = speedKmh < 1f ? "驻车" : "巡航";
        float cy = h / 2f;
        text.setTextAlign(Paint.Align.LEFT);
        text.setShadowLayer(2f * s, 0f, 1f * s, 0xB3000000);
        // measure the three parts and centre the group
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(30f * s);
        float numW = text.measureText(num);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(13f * s);
        float unitW = text.measureText(unit);
        text.setTextSize(12.5f * s);
        float stateW = text.measureText(state);
        float total = numW + 5f * s + unitW + 9f * s + stateW;
        float x = (w - total) / 2f;
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(30f * s);
        text.setColor(Ui.withAlpha(overspeed ? 0xFFFF5252 : Ui.TEXT,
                (int) (255 * alpha)));
        cv.drawText(num, x, cy + 11f * s, text);
        x += numW + 5f * s;
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(13f * s);
        text.setColor(Ui.withAlpha(accent, (int) (255 * alpha)));
        cv.drawText(unit, x, cy + 10f * s, text);
        x += unitW + 9f * s;
        text.setTextSize(12.5f * s);
        text.setColor(Ui.withAlpha(Ui.SUB, (int) (255 * alpha)));
        cv.drawText(state, x, cy + 10f * s, text);
        text.setShadowLayer(0f, 0f, 0f, 0);
    }
}
