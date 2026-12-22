package com.xiaonongxingchen.emotodash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * v2.25 music effects from the user's video reference, shared by
 * the full music page and the mini panel:
 *  - wave-hill progress: a thin line with soft filled hill bumps
 *    above it, main bump riding the playhead (default style);
 *  - wave-hill border: the same hill language around all four
 *    edges (rounded corners) or the bottom edge only.
 *  v2.26: bead ring removed per user; border waves hug the
 *  screen edge with bigger amplitude, scaled by 音波灵敏度.
 *  v2.27: border line pulled just inside the edge so the wave
 *  reads whole (too much was off-screen); progress hills
 *  undulate evenly, playhead is only a small marker.
 * All playback-state animation, no audio sampling. Colours are
 * sampled from the album art (waveColor) by the caller.
 */
public final class MusicFx {
    private MusicFx() {}

    // ids live in MusicState (pure, desktop-tested); aliases here
    public static final int FX_OCEAN = MusicState.FX_OCEAN,
            FX_HILL = MusicState.FX_HILL,
            FX_OFF = MusicState.FX_OFF;
    public static final int PROG_HILL = MusicState.PROG_HILL,
            PROG_STRAIGHT = MusicState.PROG_STRAIGHT;

    private static int a(int color, float alpha01) {
        int base = (color >>> 24) & 0xFF;
        return Ui.withAlpha(color,
                (int) (base * DashMath.clamp(alpha01, 0f, 1f)));
    }

    /**
     * Wave-hill progress bar between barL..barR at baseline progY.
     * Filled hill silhouette above a thin line, played part in the
     * wave colour, remainder faint; playhead dot on the line.
     * frac < 0 = unknown duration (faint hills, no dot).
     */
    public static void drawHillProgress(Canvas cv, Paint fill,
            Paint stroke, float barL, float barR, float progY,
            float frac, float tSec, float amp, float s,
            int waveColor, float alpha) {
        drawHillProgress(cv, fill, stroke, barL, barR, progY, frac,
                tSec, amp, s, waveColor, alpha, 1.59f);
    }

    public static void drawHillProgress(Canvas cv, Paint fill,
            Paint stroke, float barL, float barR, float progY,
            float frac, float tSec, float amp, float s,
            int waveColor, float alpha, float sensScale) {
        drawHillProgress(cv, fill, stroke, barL, barR, progY, frac,
                tSec, amp, s, waveColor, alpha, sensScale, true);
    }

    static void drawHillProgress(Canvas cv, Paint fill,
            Paint stroke, float barL, float barR, float progY,
            float frac, float tSec, float amp, float s,
            int waveColor, float alpha, float sensScale,
            boolean playheadDot) {
        float f = frac < 0f ? 0f : Math.min(1f, frac);
        float hillMax = (16f + 9f * sensScale) * s; // v2.27 taller, soft-capped in MusicState
        int n = 120;
        // filled silhouette (whole bar, faint) then played part
        for (int pass = 0; pass < 2; pass++) {
            float xEnd = pass == 0 ? barR : barL + (barR - barL) * f;
            if (pass == 1 && frac < 0f) break;
            Path hill = new Path();
            hill.moveTo(barL, progY);
            for (int i = 0; i <= n; i++) {
                float x01 = i / (float) n;
                float x = barL + (barR - barL) * x01;
                if (x > xEnd) x = xEnd;
                float y = progY - MusicState.hillHeight(
                        x01, f, tSec, amp, sensScale) * hillMax;
                hill.lineTo(x, y);
                if (x >= xEnd) break;
            }
            hill.lineTo(xEnd, progY);
            hill.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(a(waveColor,
                    alpha * (pass == 0 ? 0.16f : 0.42f)));
            cv.drawPath(hill, fill);
        }
        // thin crest line over the hills
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShadowLayer(6f * s, 0f, 0f,
                a(waveColor, alpha * 0.7f));
        for (int pass = 0; pass < 2; pass++) {
            stroke.setStrokeWidth((pass == 0 ? 1.6f : 2.0f) * s);
            stroke.setColor(a(pass == 0 ? 0xFFFFFFFF : waveColor,
                    alpha * (pass == 0 ? 0.35f : 0.95f)));
            Path crest = new Path();
            float xEnd = pass == 0 ? barR : barL + (barR - barL) * f;
            if (pass == 1 && frac < 0f) break;
            for (int i = 0; i <= n; i++) {
                float x01 = i / (float) n;
                float x = barL + (barR - barL) * x01;
                if (x > xEnd) x = xEnd;
                float y = progY - MusicState.hillHeight(
                        x01, f, tSec, amp, sensScale) * hillMax;
                if (i == 0) crest.moveTo(x, y); else crest.lineTo(x, y);
                if (x >= xEnd) break;
            }
            cv.drawPath(crest, stroke);
        }
        // baseline + playhead dot (video look)
        stroke.setShadowLayer(0f, 0f, 0f, 0);
        stroke.setStrokeWidth(1.4f * s);
        stroke.setColor(a(0xFFFFFFFF, alpha * 0.30f));
        cv.drawLine(barL, progY, barR, progY, stroke);
        if (frac >= 0f && playheadDot) {
            float px = barL + (barR - barL) * f;
            fill.setColor(a(0xFF0A1424, alpha));
            cv.drawCircle(px, progY, 5.5f * s, fill);
            stroke.setStrokeWidth(2f * s);
            stroke.setColor(a(waveColor, alpha));
            cv.drawCircle(px, progY, 5.5f * s, stroke);
            fill.setColor(a(0xFFFFFFFF, alpha));
            cv.drawCircle(px, progY, 2f * s, fill);
        }
    }

    /**
     * Wave-hill border around all four edges (rounded corners):
     * thin edge line with filled hill bumps bulging inward,
     * continuous around corners. Bottom-only variant below.
     */
    public static void drawHillBorder(Canvas cv, Paint fill,
            Paint stroke, int w, int h, float tSec, float amp,
            float s, int waveColor, float alpha, boolean perimeter) {
        drawHillBorder(cv, fill, stroke, w, h, tSec, amp, s,
                waveColor, alpha, perimeter, 1.59f);
    }

    public static void drawHillBorder(Canvas cv, Paint fill,
            Paint stroke, int w, int h, float tSec, float amp,
            float s, int waveColor, float alpha, boolean perimeter,
            float sensScale) {
        if (!perimeter) {
            // bottom edge: baseline just inside the screen edge,
            // hills swell up from it, no playhead dot
            drawHillProgress(cv, fill, stroke, 0f, w,
                    h - MusicState.HILL_EDGE_INSET_S * s, 1f, tSec,
                    amp, s, waveColor, alpha * 0.95f, sensScale,
                    false);
            return;
        }
        // v2.27: edge line just inside the screen edge, hills
        // bulge inward from it — whole wave visible, still
        // hugging the edge
        float inset = MusicState.HILL_EDGE_INSET_S * s;
        float cornerR = 64f * s;
        float hillMax = (16f + 14f * sensScale) * s;
        int n = 380;
        float[][] base = new float[n + 1][];
        float[][] crest = new float[n + 1][];
        for (int i = 0; i <= n; i++) {
            float t01 = i / (float) n;
            base[i] = MusicState.perimeterWavePoint(t01, inset, inset,
                    w - inset, h - inset, tSec, 0f, 0f, cornerR);
            float hh = MusicState.perimeterHillHeight(t01, tSec, amp)
                    * hillMax;
            // inward normal from the wave point displacement dir:
            // reuse perimeter point with unit amp trick is messy;
            // approximate inward as toward screen centre
            float dx = w / 2f - base[i][0], dy = h / 2f - base[i][1];
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1f) len = 1f;
            crest[i] = new float[]{base[i][0] + dx / len * hh,
                    base[i][1] + dy / len * hh};
        }
        // filled band between edge line and hill crest
        Path band = new Path();
        for (int i = 0; i <= n; i++) {
            if (i == 0) band.moveTo(crest[i][0], crest[i][1]);
            else band.lineTo(crest[i][0], crest[i][1]);
        }
        for (int i = n; i >= 0; i--)
            band.lineTo(base[i][0], base[i][1]);
        band.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(waveColor, alpha * 0.20f));
        cv.drawPath(band, fill);
        // crest + edge thin lines with glow
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShadowLayer(8f * s, 0f, 0f,
                a(waveColor, alpha * 0.75f));
        Path crestPath = new Path();
        for (int i = 0; i <= n; i++) {
            if (i == 0) crestPath.moveTo(crest[i][0], crest[i][1]);
            else crestPath.lineTo(crest[i][0], crest[i][1]);
        }
        crestPath.close();
        stroke.setStrokeWidth(1.9f * s);
        stroke.setColor(a(MusicState.lightenColor(waveColor, 0.25f),
                alpha * 0.95f));
        cv.drawPath(crestPath, stroke);
        Path edgePath = new Path();
        for (int i = 0; i <= n; i++) {
            if (i == 0) edgePath.moveTo(base[i][0], base[i][1]);
            else edgePath.lineTo(base[i][0], base[i][1]);
        }
        edgePath.close();
        stroke.setStrokeWidth(1.3f * s);
        stroke.setColor(a(0xFFFFFFFF, alpha * 0.32f));
        cv.drawPath(edgePath, stroke);
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

}
