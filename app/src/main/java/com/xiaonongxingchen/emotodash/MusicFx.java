package com.xiaonongxingchen.emotodash;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * v2.25 music effects from the user's video reference, shared by
 * the full music page and the mini panel:
 *  - wave-hill progress: a thin line with soft filled hill bumps
 *    above it, main bump riding the playhead (default style);
 *  - wave-hill border: the same hill language around all four
 *    edges (rounded corners) or the bottom edge only;
 *  - crystal bead ring: translucent gradient beads (one gold)
 *    slowly rotating around the album art.
 * All playback-state animation, no audio sampling. Colours are
 * sampled from the album art (waveColor) by the caller.
 */
public final class MusicFx {
    private MusicFx() {}

    // ids live in MusicState (pure, desktop-tested); aliases here
    public static final int FX_OCEAN = MusicState.FX_OCEAN,
            FX_HILL = MusicState.FX_HILL, FX_BEADS = MusicState.FX_BEADS,
            FX_OCEAN_BEADS = MusicState.FX_OCEAN_BEADS,
            FX_OFF = MusicState.FX_OFF;
    public static final int PROG_HILL = MusicState.PROG_HILL,
            PROG_STRAIGHT = MusicState.PROG_STRAIGHT;

    public static boolean beadsOn(int borderEffect) {
        return MusicState.beadsOn(borderEffect);
    }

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
        float f = frac < 0f ? 0f : Math.min(1f, frac);
        float hillMax = 17f * s;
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
                        x01, f, tSec, amp) * hillMax;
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
                        x01, f, tSec, amp) * hillMax;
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
        if (frac >= 0f) {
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
        if (!perimeter) {
            drawHillProgress(cv, fill, stroke, 16f * s, w - 16f * s,
                    h - 12f * s, 1f, tSec, amp, s, waveColor,
                    alpha * 0.9f);
            return;
        }
        float inset = 11f * s;
        float cornerR = Math.max(16f * s, 56f * s - inset);
        float hillMax = 15f * s;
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

    /**
     * Crystal bead ring around the album art: translucent beads
     * with radial-gradient shading + specular highlight, one
     * small gold bead, slowly rotating while playing (caller
     * advances angleDeg only when playing).
     */
    public static void drawBeadRing(Canvas cv, Paint fill,
            Paint stroke, float cx, float cy, float ringR,
            float beadR, float angleDeg, int waveColor, float alpha) {
        // faint string through the beads
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, beadR * 0.07f));
        stroke.setColor(a(0xFFFFFFFF, alpha * 0.35f));
        cv.drawCircle(cx, cy, ringR, stroke);
        for (int i = 0; i < MusicState.BEAD_COUNT; i++) {
            float[] c = MusicState.beadCenter(i, cx, cy, ringR,
                    angleDeg);
            float r = beadR * MusicState.beadRadiusScale(i);
            int base = MusicState.beadColor(i, waveColor);
            int hi = MusicState.lightenColor(base, 0.75f);
            int lo = MusicState.lerpColor(base, 0xFF2A2438, 0.45f);
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(new RadialGradient(
                    c[0] - r * 0.38f, c[1] - r * 0.42f, r * 1.55f,
                    new int[]{a(hi, alpha), a(base, alpha * 0.92f),
                            a(lo, alpha * 0.95f)},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            cv.drawCircle(c[0], c[1], r, fill);
            fill.setShader(null);
            // specular window highlight (crystal look)
            fill.setColor(a(0xFFFFFFFF, alpha * 0.85f));
            cv.drawCircle(c[0] - r * 0.36f, c[1] - r * 0.44f,
                    r * 0.20f, fill);
            fill.setColor(a(0xFFFFFFFF, alpha * 0.45f));
            cv.drawCircle(c[0] + r * 0.30f, c[1] + r * 0.38f,
                    r * 0.11f, fill);
            stroke.setStrokeWidth(Math.max(1f, r * 0.05f));
            stroke.setColor(a(0xFFFFFFFF, alpha * 0.30f));
            cv.drawCircle(c[0], c[1], r, stroke);
        }
    }
}
