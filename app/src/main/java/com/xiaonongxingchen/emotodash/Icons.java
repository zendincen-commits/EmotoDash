package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Tiny hand-drawn stroke icons (own vector-style drawings, no emoji font
 * dependence — emoji glyphs rendered inconsistently / clipped on the
 * user's phone). Used in the rounded-square icon chips of Settings / More
 * rows, Material-style: icon + title + subtitle + chevron/switch.
 */
public final class Icons {
    private Icons() {}

    public static final int MAP = 1, LAYERS = 2, GAUGE = 3, BELL = 4, MOON = 5,
            MUSIC = 6, HISTORY = 7, SEARCH = 8, TIMER = 9, EYE = 10, RAIN = 11,
            INFO = 12, GEAR = 13, CHART = 14, KEY = 15, TRASH = 16, COMPASS = 17,
            PIN = 18, SUN = 19, PHONE = 20, ROUTE = 21, SHIELD = 22, DATABASE = 23,
            COMPASS2 = 24, RULER = 25, BOLT = 26, FUEL = 27, PARK = 28,
            WRENCH = 29, WC = 30, STORE = 31, BOOK = 32;

    public static class IconView extends View {
        private int type;
        private final int chipColor;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        public IconView(Context c, int type, int chipColor) {
            super(c);
            this.type = type;
            this.chipColor = chipColor;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
        }

        /** v2.28: style-cycle rail icon follows current style. */
        public void setType(int type) {
            this.type = type;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f;
            // rounded-square chip
            fill.setColor(chipColor);
            oval.set(0, 0, w, h);
            cv.drawRoundRect(oval, r * 0.55f, r * 0.55f, fill);
            stroke.setColor(0xFFFFFFFF);
            fill.setColor(0xFFFFFFFF);
            float u = r * 0.52f;                 // glyph half-size
            stroke.setStrokeWidth(Math.max(2f, r * 0.13f));
            Path p = new Path();
            switch (type) {
                case MAP: // folded map
                    p.moveTo(cx - u, cy - u * 0.7f);
                    p.lineTo(cx - u * 0.33f, cy - u);
                    p.lineTo(cx + u * 0.33f, cy - u * 0.7f);
                    p.lineTo(cx + u, cy - u);
                    p.lineTo(cx + u, cy + u * 0.7f);
                    p.lineTo(cx + u * 0.33f, cy + u);
                    p.lineTo(cx - u * 0.33f, cy + u * 0.7f);
                    p.lineTo(cx - u, cy + u);
                    p.close();
                    cv.drawPath(p, stroke);
                    cv.drawLine(cx - u * 0.33f, cy - u, cx - u * 0.33f, cy + u * 0.7f, stroke);
                    cv.drawLine(cx + u * 0.33f, cy - u * 0.7f, cx + u * 0.33f, cy + u, stroke);
                    break;
                case LAYERS:
                    for (int i = 0; i < 3; i++) {
                        float yy = cy - u * 0.55f + i * u * 0.55f;
                        p.reset();
                        p.moveTo(cx, yy - u * 0.35f);
                        p.lineTo(cx + u, yy);
                        p.lineTo(cx, yy + u * 0.35f);
                        p.lineTo(cx - u, yy);
                        p.close();
                        cv.drawPath(p, stroke);
                    }
                    break;
                case GAUGE: // arc + needle
                    oval.set(cx - u, cy - u * 0.85f, cx + u, cy + u * 1.15f);
                    cv.drawArc(oval, 150, 240, false, stroke);
                    cv.drawLine(cx, cy + u * 0.15f, cx + u * 0.55f, cy - u * 0.45f, stroke);
                    cv.drawCircle(cx, cy + u * 0.15f, r * 0.09f, fill);
                    break;
                case BELL:
                    p.moveTo(cx - u * 0.75f, cy + u * 0.55f);
                    p.lineTo(cx - u * 0.55f, cy - u * 0.1f);
                    p.quadTo(cx - u * 0.5f, cy - u * 0.85f, cx, cy - u * 0.85f);
                    p.quadTo(cx + u * 0.5f, cy - u * 0.85f, cx + u * 0.55f, cy - u * 0.1f);
                    p.lineTo(cx + u * 0.75f, cy + u * 0.55f);
                    p.close();
                    cv.drawPath(p, stroke);
                    cv.drawCircle(cx, cy + u * 0.85f, r * 0.10f, fill);
                    break;
                case MOON:
                    p.moveTo(cx + u * 0.75f, cy + u * 0.65f);
                    p.arcTo(new RectF(cx - u, cy - u, cx + u, cy + u), 55, 250, false);
                    p.quadTo(cx + u * 0.1f, cy + u * 0.15f, cx + u * 0.75f, cy + u * 0.65f);
                    cv.drawPath(p, stroke);
                    break;
                case SUN:
                    cv.drawCircle(cx, cy, u * 0.45f, stroke);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        cv.drawLine(cx + (float) Math.cos(a) * u * 0.68f,
                                cy + (float) Math.sin(a) * u * 0.68f,
                                cx + (float) Math.cos(a) * u, cy + (float) Math.sin(a) * u, stroke);
                    }
                    break;
                case MUSIC:
                    cv.drawLine(cx + u * 0.55f, cy - u, cx + u * 0.55f, cy + u * 0.55f, stroke);
                    cv.drawLine(cx - u * 0.55f, cy - u * 0.7f, cx - u * 0.55f, cy + u * 0.8f, stroke);
                    cv.drawLine(cx - u * 0.55f, cy - u * 0.7f, cx + u * 0.55f, cy - u, stroke);
                    oval.set(cx - u, cy + u * 0.45f, cx - u * 0.1f, cy + u * 1.05f);
                    cv.drawOval(oval, fill);
                    oval.set(cx + u * 0.1f, cy + u * 0.2f, cx + u, cy + u * 0.8f);
                    cv.drawOval(oval, fill);
                    break;
                case HISTORY: // clock + arrow
                    oval.set(cx - u, cy - u, cx + u, cy + u);
                    cv.drawArc(oval, -60, 300, false, stroke);
                    p.moveTo(cx + u * 0.95f, cy - u * 0.95f);
                    p.lineTo(cx + u * 0.95f, cy - u * 0.35f);
                    p.lineTo(cx + u * 0.35f, cy - u * 0.35f);
                    cv.drawPath(p, stroke);
                    cv.drawLine(cx, cy, cx, cy - u * 0.55f, stroke);
                    cv.drawLine(cx, cy, cx + u * 0.4f, cy + u * 0.25f, stroke);
                    break;
                case SEARCH:
                    cv.drawCircle(cx - u * 0.18f, cy - u * 0.18f, u * 0.62f, stroke);
                    cv.drawLine(cx + u * 0.3f, cy + u * 0.3f, cx + u * 0.9f, cy + u * 0.9f, stroke);
                    break;
                case TIMER:
                    cv.drawCircle(cx, cy + u * 0.15f, u * 0.8f, stroke);
                    cv.drawLine(cx, cy + u * 0.15f, cx, cy - u * 0.35f, stroke);
                    cv.drawLine(cx - u * 0.35f, cy - u * 0.95f, cx + u * 0.35f, cy - u * 0.95f, stroke);
                    cv.drawLine(cx, cy - u * 0.95f, cx, cy - u * 0.65f, stroke);
                    break;
                case EYE:
                    p.moveTo(cx - u, cy);
                    p.quadTo(cx, cy - u * 1.05f, cx + u, cy);
                    p.quadTo(cx, cy + u * 1.05f, cx - u, cy);
                    cv.drawPath(p, stroke);
                    cv.drawCircle(cx, cy, u * 0.34f, fill);
                    break;
                case RAIN:
                    p.moveTo(cx - u * 0.8f, cy + u * 0.15f);
                    p.arcTo(new RectF(cx - u, cy - u * 0.75f, cx + u * 0.2f, cy + u * 0.45f), 90, 180, false);
                    p.arcTo(new RectF(cx - u * 0.25f, cy - u, cx + u, cy + u * 0.3f), 180, 180, false);
                    p.lineTo(cx + u * 0.8f, cy + u * 0.15f);
                    cv.drawPath(p, stroke);
                    for (int i = -1; i <= 1; i++)
                        cv.drawLine(cx + i * u * 0.5f, cy + u * 0.45f,
                                cx + i * u * 0.5f - u * 0.15f, cy + u * 0.95f, stroke);
                    break;
                case INFO:
                    cv.drawCircle(cx, cy, u * 0.92f, stroke);
                    cv.drawCircle(cx, cy - u * 0.45f, r * 0.10f, fill);
                    cv.drawLine(cx, cy - u * 0.1f, cx, cy + u * 0.55f, stroke);
                    break;
                case GEAR:
                    cv.drawCircle(cx, cy, u * 0.38f, stroke);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        cv.drawLine(cx + (float) Math.cos(a) * u * 0.62f,
                                cy + (float) Math.sin(a) * u * 0.62f,
                                cx + (float) Math.cos(a) * u * 0.95f,
                                cy + (float) Math.sin(a) * u * 0.95f, stroke);
                    }
                    break;
                case CHART:
                    cv.drawLine(cx - u, cy + u, cx + u, cy + u, stroke);
                    cv.drawLine(cx - u * 0.6f, cy + u, cx - u * 0.6f, cy + u * 0.25f, stroke);
                    cv.drawLine(cx, cy + u, cx, cy - u * 0.35f, stroke);
                    cv.drawLine(cx + u * 0.6f, cy + u, cx + u * 0.6f, cy - u * 0.85f, stroke);
                    break;
                case KEY:
                    cv.drawCircle(cx - u * 0.4f, cy, u * 0.55f, stroke);
                    cv.drawLine(cx + u * 0.12f, cy, cx + u, cy, stroke);
                    cv.drawLine(cx + u * 0.62f, cy, cx + u * 0.62f, cy + u * 0.45f, stroke);
                    cv.drawLine(cx + u, cy, cx + u, cy + u * 0.45f, stroke);
                    break;
                case TRASH:
                    p.moveTo(cx - u * 0.7f, cy - u * 0.55f);
                    p.lineTo(cx + u * 0.7f, cy - u * 0.55f);
                    p.lineTo(cx + u * 0.55f, cy + u);
                    p.lineTo(cx - u * 0.55f, cy + u);
                    p.close();
                    cv.drawPath(p, stroke);
                    cv.drawLine(cx - u * 0.9f, cy - u * 0.55f, cx + u * 0.9f, cy - u * 0.55f, stroke);
                    cv.drawLine(cx - u * 0.3f, cy - u * 0.55f, cx - u * 0.3f, cy - u * 0.9f, stroke);
                    cv.drawLine(cx + u * 0.3f, cy - u * 0.9f, cx + u * 0.3f, cy - u * 0.55f, stroke);
                    break;
                case COMPASS:
                case COMPASS2:
                    cv.drawCircle(cx, cy, u * 0.95f, stroke);
                    p.moveTo(cx, cy - u * 0.72f);
                    p.lineTo(cx + u * 0.28f, cy + u * 0.28f);
                    p.lineTo(cx, cy + u * 0.72f);
                    p.lineTo(cx - u * 0.28f, cy - u * 0.28f);
                    p.close();
                    cv.drawPath(p, fill);
                    break;
                case PIN:
                    p.moveTo(cx, cy + u);
                    p.quadTo(cx - u * 0.85f, cy + u * 0.1f, cx - u * 0.7f, cy - u * 0.35f);
                    p.arcTo(new RectF(cx - u * 0.7f, cy - u, cx + u * 0.7f, cy + u * 0.4f), 180, 180, false);
                    p.quadTo(cx + u * 0.85f, cy + u * 0.1f, cx, cy + u);
                    cv.drawPath(p, stroke);
                    cv.drawCircle(cx, cy - u * 0.3f, u * 0.26f, fill);
                    break;
                case PHONE:
                    oval.set(cx - u * 0.55f, cy - u, cx + u * 0.55f, cy + u);
                    cv.drawRoundRect(oval, u * 0.22f, u * 0.22f, stroke);
                    cv.drawLine(cx - u * 0.2f, cy + u * 0.72f, cx + u * 0.2f, cy + u * 0.72f, stroke);
                    break;
                case ROUTE:
                    cv.drawCircle(cx - u * 0.65f, cy + u * 0.7f, u * 0.28f, stroke);
                    cv.drawCircle(cx + u * 0.65f, cy - u * 0.7f, u * 0.28f, fill);
                    p.moveTo(cx - u * 0.65f, cy + u * 0.42f);
                    p.cubicTo(cx - u * 0.65f, cy - u * 0.4f, cx + u * 0.65f, cy + u * 0.4f,
                            cx + u * 0.65f, cy - u * 0.42f);
                    cv.drawPath(p, stroke);
                    break;
                case SHIELD:
                    p.moveTo(cx, cy - u);
                    p.lineTo(cx + u * 0.8f, cy - u * 0.65f);
                    p.lineTo(cx + u * 0.8f, cy + u * 0.1f);
                    p.quadTo(cx + u * 0.8f, cy + u * 0.75f, cx, cy + u);
                    p.quadTo(cx - u * 0.8f, cy + u * 0.75f, cx - u * 0.8f, cy + u * 0.1f);
                    p.lineTo(cx - u * 0.8f, cy - u * 0.65f);
                    p.close();
                    cv.drawPath(p, stroke);
                    p.reset();
                    p.moveTo(cx - u * 0.38f, cy);
                    p.lineTo(cx - u * 0.1f, cy + u * 0.35f);
                    p.lineTo(cx + u * 0.45f, cy - u * 0.35f);
                    cv.drawPath(p, stroke);
                    break;
                case DATABASE:
                    oval.set(cx - u * 0.8f, cy - u, cx + u * 0.8f, cy - u * 0.35f);
                    cv.drawOval(oval, stroke);
                    cv.drawLine(cx - u * 0.8f, cy - u * 0.68f, cx - u * 0.8f, cy + u * 0.68f, stroke);
                    cv.drawLine(cx + u * 0.8f, cy - u * 0.68f, cx + u * 0.8f, cy + u * 0.68f, stroke);
                    oval.set(cx - u * 0.8f, cy + u * 0.35f, cx + u * 0.8f, cy + u);
                    cv.drawArc(oval, 0, 180, false, stroke);
                    oval.set(cx - u * 0.8f, cy - u * 0.32f, cx + u * 0.8f, cy + u * 0.32f);
                    cv.drawArc(oval, 0, 180, false, stroke);
                    break;
                case RULER:
                    p.moveTo(cx - u, cy + u * 0.55f);
                    p.lineTo(cx + u * 0.55f, cy - u);
                    p.lineTo(cx + u, cy - u * 0.55f);
                    p.lineTo(cx - u * 0.55f, cy + u);
                    p.close();
                    cv.drawPath(p, stroke);
                    for (int i = 0; i < 3; i++) {
                        float t = -0.45f + i * 0.45f;
                        cv.drawLine(cx + t * u, cy - t * u + u * 0.28f,
                                cx + t * u + u * 0.22f, cy - t * u + u * 0.5f, stroke);
                    }
                    break;
                case BOLT: // charging bolt
                    p.moveTo(cx + u * 0.25f, cy - u);
                    p.lineTo(cx - u * 0.55f, cy + u * 0.15f);
                    p.lineTo(cx - u * 0.02f, cy + u * 0.15f);
                    p.lineTo(cx - u * 0.25f, cy + u);
                    p.lineTo(cx + u * 0.55f, cy - u * 0.15f);
                    p.lineTo(cx + u * 0.02f, cy - u * 0.15f);
                    p.close();
                    cv.drawPath(p, fill);
                    break;
                case FUEL: // fuel pump
                    oval.set(cx - u * 0.75f, cy - u, cx + u * 0.35f, cy + u);
                    cv.drawRoundRect(oval, u * 0.15f, u * 0.15f, stroke);
                    oval.set(cx - u * 0.5f, cy - u * 0.7f, cx + u * 0.1f, cy - u * 0.15f);
                    cv.drawRoundRect(oval, u * 0.1f, u * 0.1f, fill);
                    p.moveTo(cx + u * 0.35f, cy - u * 0.4f);
                    p.lineTo(cx + u * 0.75f, cy - u * 0.1f);
                    p.lineTo(cx + u * 0.75f, cy + u * 0.55f);
                    cv.drawPath(p, stroke);
                    break;
                case PARK: // P sign
                    oval.set(cx - u * 0.85f, cy - u * 0.85f, cx + u * 0.85f, cy + u * 0.85f);
                    cv.drawRoundRect(oval, u * 0.3f, u * 0.3f, stroke);
                    p.moveTo(cx - u * 0.3f, cy + u * 0.55f);
                    p.lineTo(cx - u * 0.3f, cy - u * 0.55f);
                    p.lineTo(cx + u * 0.15f, cy - u * 0.55f);
                    p.arcTo(new RectF(cx - u * 0.3f, cy - u * 0.55f,
                            cx + u * 0.45f, cy + u * 0.05f), -90, 180, false);
                    p.lineTo(cx - u * 0.3f, cy + u * 0.05f);
                    cv.drawPath(p, stroke);
                    break;
                case WRENCH: // repair wrench
                    p.moveTo(cx + u * 0.55f, cy - u * 0.95f);
                    p.arcTo(new RectF(cx - u * 0.1f, cy - u, cx + u * 0.95f, cy + u * 0.05f),
                            -60, 240, false);
                    p.lineTo(cx - u * 0.75f, cy + u * 0.75f);
                    cv.drawPath(p, stroke);
                    cv.drawLine(cx - u * 0.75f, cy + u * 0.75f,
                            cx - u * 0.45f, cy + u * 0.95f, stroke);
                    break;
                case WC: // restroom person
                    cv.drawCircle(cx, cy - u * 0.68f, u * 0.3f, fill);
                    p.moveTo(cx, cy - u * 0.3f);
                    p.lineTo(cx, cy + u * 0.25f);
                    p.moveTo(cx - u * 0.55f, cy - u * 0.05f);
                    p.lineTo(cx + u * 0.55f, cy - u * 0.05f);
                    p.moveTo(cx, cy + u * 0.25f);
                    p.lineTo(cx - u * 0.45f, cy + u);
                    p.moveTo(cx, cy + u * 0.25f);
                    p.lineTo(cx + u * 0.45f, cy + u);
                    cv.drawPath(p, stroke);
                    break;
                case STORE: // shop awning
                    p.moveTo(cx - u * 0.85f, cy - u * 0.25f);
                    p.lineTo(cx - u * 0.6f, cy - u * 0.85f);
                    p.lineTo(cx + u * 0.6f, cy - u * 0.85f);
                    p.lineTo(cx + u * 0.85f, cy - u * 0.25f);
                    p.arcTo(new RectF(cx + u * 0.28f, cy - u * 0.55f,
                            cx + u * 0.85f, cy + u * 0.05f), 0, 180, false);
                    p.arcTo(new RectF(cx - u * 0.28f, cy - u * 0.55f,
                            cx + u * 0.28f, cy + u * 0.05f), 0, 180, false);
                    p.arcTo(new RectF(cx - u * 0.85f, cy - u * 0.55f,
                            cx - u * 0.28f, cy + u * 0.05f), 0, 180, false);
                    cv.drawPath(p, stroke);
                    oval.set(cx - u * 0.62f, cy + u * 0.15f, cx + u * 0.62f, cy + u);
                    cv.drawRect(oval, stroke);
                    break;
                case BOOK: // manual
                    p.moveTo(cx, cy - u * 0.8f);
                    p.quadTo(cx - u * 0.5f, cy - u, cx - u * 0.85f, cy - u * 0.8f);
                    p.lineTo(cx - u * 0.85f, cy + u * 0.8f);
                    p.quadTo(cx - u * 0.5f, cy + u * 0.6f, cx, cy + u * 0.8f);
                    p.quadTo(cx + u * 0.5f, cy + u * 0.6f, cx + u * 0.85f, cy + u * 0.8f);
                    p.lineTo(cx + u * 0.85f, cy - u * 0.8f);
                    p.quadTo(cx + u * 0.5f, cy - u, cx, cy - u * 0.8f);
                    cv.drawPath(p, stroke);
                    cv.drawLine(cx, cy - u * 0.8f, cx, cy + u * 0.8f, stroke);
                    break;
                default:
                    cv.drawCircle(cx, cy, u * 0.7f, stroke);
                    break;
            }
        }
    }
}
