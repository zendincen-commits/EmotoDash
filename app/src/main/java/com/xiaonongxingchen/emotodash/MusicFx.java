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
 *  v2.27: progress hills undulate evenly, playhead a marker.
 *  v2.28: OCEAN is the video's stack of filled translucent
 *  wave layers （一层层， shrinking gaps, fading colour, glow).
 *  v2.29: HILL border joins the progress bar's language —
 *  layered filled mounds (MusicState.hillLayerParams) sharing
 *  a baseline just OFF-screen, tallest/faintest behind,
 *  shorter/stronger in front; no longer a single line. The
 *  two stay distinct: ocean = bands inset from the edge
 *  rolling inward and fading; hill = same-baseline mountain
 *  layers undulating. All waves 分频跳 per segment
 *  (MusicState.bandGain) while playing, calm when paused.
 * All playback-state animation, no audio sampling. Colours are
 * sampled from the album art (waveColor) by the caller.
 *  v2.31: rectangular perspective tunnel ALSO as a music-page
 *  BACKGROUND layer (pure dashboard keeps its own) — frames
 *  large-to-small
 *  toward the centre vanishing point, corner perspective
 *  lines, glow + layered fade like the wave; drawn under the
 *  content and under the ocean/hill border, alpha restrained.
 */
public final class MusicFx {
    private MusicFx() {}

    // ids live in MusicState (pure, desktop-tested); aliases here
    public static final int FX_OCEAN = MusicState.FX_OCEAN,
            FX_HILL = MusicState.FX_HILL,
            FX_SONIC = MusicState.FX_SONIC,
            FX_OFF = MusicState.FX_OFF;
    public static final int PROG_HILL = MusicState.PROG_HILL,
            PROG_STRAIGHT = MusicState.PROG_STRAIGHT;

    /**
     * v2.31 rectangular perspective tunnel background for the
     * music page / mini card. Rounded-rect frames layered
     * large-to-small toward the centre vanishing point,
     * expanding outward toward the viewer; perspective corner
     * lines converge on the centre. Colour like the music
     * wave: album-art colour, glow pass + bright core, far
     * frames paler （层层渐淡）. phase advances by
     * MusicState.musicTunnelRate (paused creep, playing
     * stream). Alpha is capped low — background only, never
     * over text/buttons (caller draws it before content).
     */
    public static void drawRectTunnel(Canvas cv, Paint stroke,
            int w, int h, float phase, float s, int waveColor,
            float alpha, float amp) {
        float cx = w / 2f, cy = h / 2f;
        float glow = 0.45f + 0.55f * DashMath.clamp(amp, 0f, 1f);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        // perspective corner lines: vanishing point at centre
        // through the canonical frame corners (v2.44: same
        // corner the drum wave/glow use, not the raw screen
        // corner), faint gradient segments, fading at the
        // border so the edge stays one clean line
        float[] fs = DashMath.frameShape(w, h, 1f);
        float diag = fs[2] * (1f - 0.7071f);
        float[][] corners = {
                {cx - fs[0] + diag, cy - fs[1] + diag},
                {cx + fs[0] - diag, cy - fs[1] + diag},
                {cx + fs[0] - diag, cy + fs[1] - diag},
                {cx - fs[0] + diag, cy + fs[1] - diag}};
        for (float[] cn : corners) {
            for (int seg = 0; seg < 12; seg++) {
                float t0 = seg / 12f, t1 = (seg + 1) / 12f;
                float la = alpha * glow * 0.16f * t0 * t0
                        * DashMath.frameEdgeFade(t0);
                if (la < 0.004f) continue;
                stroke.setShadowLayer(0f, 0f, 0f, 0);
                stroke.setColor(a(MusicState.waveLayerColor(
                        waveColor, 2), la));
                stroke.setStrokeWidth((0.7f + 1.3f * t0) * s);
                cv.drawLine(cx + (cn[0] - cx) * t0,
                        cy + (cn[1] - cy) * t0,
                        cx + (cn[0] - cx) * t1,
                        cy + (cn[1] - cy) * t1, stroke);
            }
        }
        int frames = 10;
        android.graphics.RectF rect = new android.graphics.RectF();
        for (int i = frames - 1; i >= 0; i--) {
            float age = phase + i / (float) frames;
            age = age - (float) Math.floor(age);
            float[] f = DashMath.rectTunnelFrame(age, w, h);
            // v2.44: fade near the border (边框修修)
            float fa = f[2] * alpha * glow * 0.42f
                    * DashMath.frameEdgeFade(
                            DashMath.tunnelScale(age));
            if (fa < 0.01f) continue;
            int layer = (int) ((1f - age) * 3.99f);
            int c = MusicState.waveLayerColor(waveColor, layer);
            rect.set(cx - f[0], cy - f[1], cx + f[0], cy + f[1]);
            // glow pass （光晕染） then bright core, like wave crest
            stroke.setShadowLayer(10f * s, 0f, 0f,
                    a(c, fa * 0.8f));
            stroke.setColor(a(c, fa * 0.22f));
            stroke.setStrokeWidth((3.2f + 5.5f * age) * s);
            cv.drawRoundRect(rect, f[3], f[3], stroke);
            stroke.setColor(a(MusicState.lightenColor(c, 0.25f),
                    Math.min(0.55f, fa)));
            stroke.setStrokeWidth((1.0f + 2.4f * age) * s);
            cv.drawRoundRect(rect, f[3], f[3], stroke);
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    /**
     * v2.39 sonic as the THIRD music border effect
     * （海浪/山丘/音波/关 四选一，不叠加）, per the user's
     * sketch: the glow is a diffuse band hugging the inside
     * of the border （黑色区域）, floating/breathing with
     * the music; the sonic frame （红色示意， album colour)
     * is a regular border-shaped rounded-rect that only
     * waves in on drum hits and disappears when it reaches
     * the glow zone's maximum reach — never deeper toward
     * the centre, or it gets chaotic. Beats: real low-band
     * peaks (Visualizer) when permitted, else simulated.
     */
    public static void drawSonicWaves(Canvas cv, Paint stroke,
            int w, int h, MusicState.SonicFx fx, float tSec,
            float amp, float s, int waveColor, float alpha,
            float sensScale) {
        drawSonicWaves(cv, stroke, w, h, fx, tSec, amp, s,
                waveColor, alpha, sensScale,
                MusicState.SONIC_STYLE_MIRROR);
    }

    /** v2.43 corrected styles: MIRROR = 镜面反射 = the
     *  ORIGINAL v2.41 effect (bottom diffuse wash + edge
     *  glow + drum frames); GLOW = 光晕律动 = atom-island
     *  diffuse glow around the whole perimeter, staggered
     *  rise/fall, drum frames waving inward the same way.
     *  v2.44 (user: 光晕要更晕，不要一层层的，边框也修修，
     *  鼓波和所有隧道中心点和形状对齐）: the glow is now a
     *  TRUE diffuse — rendered into a small off-screen
     *  bitmap and drawn back upscaled with bilinear
     *  filtering, so there are no concentric layer stripes
     *  （一层层） at all, just soft漫射 dissolving inward.
     *  Drum frames, glow band and resident border all use
     *  the canonical frame shape (DashMath.frameShape:
     *  screen centre, screen aspect, one corner radius,
     *  scaled together) — exactly the tunnel frames' shape,
     *  so wave and tunnel line up. Border = ONE clean
     *  resident line on that frame. */
    public static void drawSonicWaves(Canvas cv, Paint stroke,
            int w, int h, MusicState.SonicFx fx, float tSec,
            float amp, float s, int waveColor, float alpha,
            float sensScale, int style) {
        boolean glowStyle = style
                == MusicState.SONIC_STYLE_GLOW;
        if (fx == null || w <= 0 || h <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        android.graphics.RectF rect = new android.graphics.RectF();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShader(null);
        float gt = fx.glowTime();
        // flashlight-smooth: halo driven by the smoothed amp
        float ampS = glowStyle ? fx.glowAmp() : amp;
        float depth01 = MusicState.sonicGlowDepth01(gt, ampS,
                sensScale);
        float amb = MusicState.sonicAmbient(gt, ampS, sensScale);
        // ---- diffuse glow （更晕， no layers) ----
        drawDiffuseGlow(cv, w, h, fx, glowStyle, gt, ampS, s,
                waveColor, alpha, sensScale, depth01, amb);
        // ---- resident border: ONE clean line on the
        // canonical frame, soft shadow, gentle pulse ----
        if (amb > 0.004f) {
            float[] fs = DashMath.frameShape(w, h, 0.997f);
            rect.set(cx - fs[0], cy - fs[1],
                    cx + fs[0], cy + fs[1]);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setShadowLayer(12f * s, 0f, 0f,
                    a(glowStyle ? MusicState.softenColor(waveColor)
                            : waveColor,
                    alpha * amb * (glowStyle ? 0.9f : 1.4f)));
            stroke.setStrokeWidth(1.7f * s);
            stroke.setColor(a(MusicState.lightenColor(
                    glowStyle ? MusicState.softenColor(waveColor)
                            : waveColor, 0.25f),
                    alpha * (glowStyle
                            ? Math.min(0.55f, amb * 1.1f)
                            : Math.min(0.8f, amb * 1.5f))));
            cv.drawRoundRect(rect, fs[2], fs[2], stroke);
            stroke.setShadowLayer(0f, 0f, 0f, 0);
        }
        // ---- drum frames (v2.41 每道放完， up to
        // SONIC_MAX_RINGS coexist; v2.44 canonical shape:
        // the frame shrinks toward the centre exactly like
        // a tunnel frame, stopping at the glow boundary) ----
        for (int ri = 0; ri < MusicState.SONIC_MAX_RINGS;
                ri++) {
            float prog = fx.ringProgress(ri);
            if (prog < 0f) continue;
            float strength = fx.ringStrength(ri);
            float ra = MusicState.sonicRingAlpha(prog)
                    * strength;
            if (ra < 0.01f) continue;
            float scale = MusicState.sonicFrameScale(
                    prog, strength);
            float[] fs = DashMath.frameShape(w, h, scale);
            rect.set(cx - fs[0], cy - fs[1],
                    cx + fs[0], cy + fs[1]);
            if (rect.width() <= 4f || rect.height() <= 4f)
                continue;
            float vib = 1f + 0.45f * (1f - prog)
                    * (float) Math.abs(Math.sin(prog * 30.0));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setShadowLayer(14f * s, 0f, 0f,
                    a(glowStyle ? MusicState.softenColor(waveColor)
                            : waveColor,
                    alpha * ra * (glowStyle ? 0.38f : 0.55f)));
            stroke.setStrokeWidth((5.5f + 3.5f * prog)
                    * s * vib);
            stroke.setColor(a(glowStyle
                    ? MusicState.softenColor(waveColor) : waveColor,
                    alpha * ra * (glowStyle ? 0.13f : 0.20f)));
            cv.drawRoundRect(rect, fs[2], fs[2], stroke);
            stroke.setShadowLayer(0f, 0f, 0f, 0);
            stroke.setStrokeWidth((1.8f + 1.2f * prog)
                    * s * vib);
            stroke.setColor(a(MusicState.lightenColor(
                    glowStyle ? MusicState.softenColor(waveColor)
                            : waveColor, 0.3f),
                    alpha * ra * (glowStyle ? 0.50f : 0.66f)));
            cv.drawRoundRect(rect, fs[2], fs[2], stroke);
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    // ---- v2.45 diffuse glow off-screen (UI thread only) ----
    private static android.graphics.Bitmap glowBmp;
    private static Canvas glowCanvas;
    private static final Paint glowPaint = new Paint(
            Paint.ANTI_ALIAS_FLAG);
    private static final Paint glowBlit = new Paint(
            Paint.FILTER_BITMAP_FLAG);

    /** v2.45 diffuse glow (user: 一整块没有一块块起伏、颜色
     *  只有一种、起伏小、颜色太重、没有渐变、不够丝滑、
     *  一层层叠上去的): segmented multi-colour blobs are
     *  painted into a ~1/4-size off-screen bitmap with a
     *  real BlurMaskFilter, then blitted back upscaled with
     *  bilinear filtering — blur + upscale fuse every
     *  segment boundary, so no layer stripes survive.
     *  Colours come from MusicState.glowPalette (hue
     *  neighbours of the sampled colour, desaturated +
     *  lifted = translucent), flowing along the perimeter
     *  and shifting again toward the inside, so the glow
     *  is a gradient in both directions, never one heavy
     *  solid block. Segment depth/alpha contrast is wide
     *  （一块块起伏） and every term is a smooth function of
     *  the glow clock, so motion interpolates silkily. */
    private static void drawDiffuseGlow(Canvas cv, int w,
            int h, MusicState.SonicFx fx, boolean glowStyle,
            float gt, float amp,
            float s, int waveColor, float alpha,
            float sensScale, float depth01, float amb) {
        int bw = glowStyle
                ? Math.max(160, Math.min(560, w / 4))
                : Math.max(96, Math.min(360, w / 6));
        int bh = Math.max(glowStyle ? 80 : 48,
                bw * h / Math.max(1, w));
        if (glowBmp == null || glowBmp.getWidth() != bw
                || glowBmp.getHeight() != bh) {
            if (glowBmp != null) glowBmp.recycle();
            glowBmp = android.graphics.Bitmap.createBitmap(
                    bw, bh,
                    android.graphics.Bitmap.Config.ARGB_8888);
            glowCanvas = new Canvas(glowBmp);
        }
        glowBmp.eraseColor(0);
        Canvas g = glowCanvas;
        float k = bw / (float) w; // bitmap scale
        g.save();
        g.scale(k, bh / (float) h);
        float cx = w / 2f, cy = h / 2f;
        float half = Math.min(w, h) / 2f;
        Paint p = glowPaint;
        p.setShader(null);
        p.setShadowLayer(0f, 0f, 0f, 0);
        int[] palette = MusicState.glowPalette(waveColor);
        float[] fs = DashMath.frameShape(w, h, 0.995f);
        int n = 120;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        if (glowStyle) {
            // 光晕律动： blocks around the whole perimeter,
            // bottom strongest, each block its own depth,
            // alpha and palette colour
            float wash = alpha * MusicState.atomGlowAlpha(
                    gt, amp, sensScale);
            if (wash > 0.008f) {
                float[] prev = null;
                float prevA = 0f, prevWdt = 0f, prevPos = 0f;
                for (int i = 0; i <= n; i++) {
                    float t01 = i / (float) n;
                    float[] b = MusicState.perimeterBasePoint(
                            t01, cx - fs[0], cy - fs[1],
                            cx + fs[0], cy + fs[1], fs[2]);
                    float seg = fx.segmentGain(t01, gt, amp,
                            sensScale);
                    float depthPx = Math.min(
                            MusicState.SONIC_GLOW_MAX01,
                            MusicState.sonicGlowDepth01(gt, amp,
                                    sensScale)
                                    * (0.20f + 0.92f * seg))
                            * half;
                    float bottomness = (1f - b[3]) / 2f;
                    // atom-island mechanism (frame-checked):
                    // brightest AT the edge (bottom + corners
                    // strongest), dissolving inward, hue
                    // shifting along the edge; blocks undulate
                    // mainly in DEPTH with a continuous alpha
                    // floor — no gaps, no hard boundary
                    float corner = Math.abs(b[2] * b[3]) * 2f;
                    float weight = 0.52f + 0.68f * bottomness
                            + 0.22f * corner;
                    float sa = wash * weight
                            * (0.30f + 0.58f * seg);
                    float pos = MusicState.glowPalettePos(
                            t01, gt);
                    if (prev != null) {
                        float wdt = (prevWdt + depthPx) * 0.5f;
                        // inner pass: colour shifted along the
                        // palette + lighter = inward gradient
                        p.setMaskFilter(new android.graphics
                                .BlurMaskFilter(
                                Math.max(2f, wdt * k * 0.80f),
                                android.graphics.BlurMaskFilter
                                        .Blur.NORMAL));
                        p.setStrokeWidth(wdt * 1.25f);
                        p.setColor(a(MusicState.lightenColor(
                                MusicState.glowPaletteAt(
                                        palette,
                                        (prevPos + pos) * 0.5f
                                                + 1.2f), 0.18f),
                                Math.min(0.42f,
                                        (prevA + sa) * 0.30f)));
                        g.drawLine(prev[0], prev[1],
                                b[0], b[1], p);
                        // edge pass: palette colour at the rim
                        p.setStrokeWidth(wdt * 0.72f);
                        p.setColor(a(MusicState.glowPaletteAt(
                                palette,
                                (prevPos + pos) * 0.5f),
                                Math.min(0.62f,
                                        (prevA + sa) * 0.5f)));
                        g.drawLine(prev[0], prev[1],
                                b[0], b[1], p);
                    }
                    prev = b; prevA = sa; prevWdt = depthPx;
                    prevPos = pos;
                }
                p.setMaskFilter(null);
            }
        } else {
            // 镜面反射: v2.44 ORIGINAL exactly as the user
            // confirmed （还是这样就行 / 镜面反射别动、不需要
            // 光晕） — bottom diffuse wash + uniform glow band
            // inside the canonical frame, single sampled
            // colour, 1/6 bitmap upscale. The v2.45 glow
            // rework applies to 光晕律动 only.
            float wash = alpha * Math.min(0.62f,
                    0.16f + amb * 1.5f);
            android.graphics.RectF rect =
                    new android.graphics.RectF();
            if (wash > 0.01f) {
                float top = h - depth01 * half * 2.6f;
                p.setStyle(Paint.Style.FILL);
                p.setShader(new android.graphics.LinearGradient(
                        0f, h, 0f, top, a(waveColor, wash),
                        a(waveColor, 0f),
                        android.graphics.Shader.TileMode.CLAMP));
                rect.set(0f, Math.max(0f, top), w, h);
                g.drawRect(rect, p);
                p.setShader(null);
            }
            float bandA = alpha * Math.min(0.80f,
                    0.22f + amb * 1.25f);
            if (bandA > 0.01f) {
                for (int k2 = 0; k2 < 2; k2++) {
                    float inner = 1f - depth01
                            * (k2 == 0 ? 1f : 0.52f);
                    float[] fo = DashMath.frameShape(
                            w, h, 1.02f);
                    float[] fi = DashMath.frameShape(
                            w, h, inner);
                    Path band = new Path();
                    band.setFillType(
                            Path.FillType.EVEN_ODD);
                    rect.set(cx - fo[0], cy - fo[1],
                            cx + fo[0], cy + fo[1]);
                    band.addRoundRect(rect, fo[2], fo[2],
                            Path.Direction.CW);
                    rect.set(cx - fi[0], cy - fi[1],
                            cx + fi[0], cy + fi[1]);
                    band.addRoundRect(rect, fi[2], fi[2],
                            Path.Direction.CW);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(a(waveColor,
                            bandA * (k2 == 0 ? 0.55f : 0.45f)));
                    g.drawPath(band, p);
                }
            }
        }
        g.restore();
        // blit: exact pass + slightly expanded faint pass
        // so the halo blooms past the edge a touch （更晕）
        float bloom = Math.max(6f, w * 0.012f);
        glowBlit.setAlpha(glowStyle ? 70 : 90);
        cv.drawBitmap(glowBmp, null,
                new android.graphics.RectF(-bloom, -bloom,
                        w + bloom, h + bloom), glowBlit);
        glowBlit.setAlpha(255);
        cv.drawBitmap(glowBmp, null,
                new android.graphics.RectF(0f, 0f, w, h),
                glowBlit);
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
        float hillMax = (20f + 11f * sensScale) * s; // soft-capped in MusicState
        int n = 160;
        // v2.29: shared layered filled mounds (same params as
        // the hill border), tallest/faintest behind, phase-
        // lagged, played part stronger; crest on top layer only
        for (int li = 0; li < MusicState.HILL_LAYERS; li++) {
            float[] lay = MusicState.hillLayerParams(li);
            for (int pass = 0; pass < 2; pass++) {
                float xEnd = pass == 0 ? barR
                        : barL + (barR - barL) * f;
                if (pass == 1 && frac < 0f) break;
                Path hill = new Path();
                hill.moveTo(barL, progY);
                for (int i = 0; i <= n; i++) {
                    float x01 = i / (float) n;
                    float x = barL + (barR - barL) * x01;
                    if (x > xEnd) x = xEnd;
                    float y = progY - MusicState.hillHeight(
                            x01, f, tSec - lay[3], amp, sensScale)
                            * hillMax * lay[0];
                    hill.lineTo(x, y);
                    if (x >= xEnd) break;
                }
                hill.lineTo(xEnd, progY);
                hill.close();
                fill.setStyle(Paint.Style.FILL);
                fill.setShader(null);
                fill.setColor(a(waveColor,
                        alpha * (pass == 0 ? lay[1] : lay[2])));
                cv.drawPath(hill, fill);
            }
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
     * v2.29 wave-hill border: layered FILLED mountain mounds
     * （山峰层叠起伏）, the same language as the hill progress
     * bar — HILL_LAYERS translucent layers sharing a baseline
     * just OFF-screen (HILL_EDGE_INSET_S < 0), tallest/faintest
     * behind, shorter/stronger in front, phase-lagged and
     * 分频跳 per segment; a thin crest line rides the tallest
     * layer only. Distinct from ocean's inset bands rolling
     * inward. Bottom-only: baseline below the screen, layered
     * mounds rise in. 四周/仅下方 + 音波灵敏度 as before.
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
        float hillMax = MusicState.hillBandMaxPx(h, s, sensScale); // v2.30 cap by screen height
        float glow = 0.60f + 0.40f * amp; // v2.35 visible paused too
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        if (!perimeter) {
            float baseY = h - MusicState.HILL_EDGE_INSET_S * s;
            int n = 220;
            float[][] crest = null;
            for (int li = 0; li < MusicState.HILL_LAYERS; li++) {
                float[] lay = MusicState.hillLayerParams(li);
                Path mound = new Path();
                mound.moveTo(0, baseY);
                float[][] pts = new float[n + 1][];
                for (int i = 0; i <= n; i++) {
                    float x01 = i / (float) n;
                    float x = w * x01;
                    float y = baseY - MusicState.hillBorderHeight01(
                            MusicState.hillHeight(x01, 1f,
                            tSec - lay[3], amp, sensScale))
                            * hillMax * lay[0];
                    pts[i] = new float[]{x, y};
                    mound.lineTo(x, y);
                }
                mound.lineTo(w, baseY);
                mound.close();
                fill.setColor(a(waveColor, alpha
                        * MusicState.hillBorderFillAlpha(li) * glow
                        * MusicState.HILL_BOTTOM_BOOST));
                cv.drawPath(mound, fill);
                if (li == 0) crest = pts;
            }
            drawHillCrest(cv, stroke, crest, s, waveColor,
                    alpha * glow, false);
            return;
        }
        float inset = MusicState.HILL_EDGE_INSET_S * s;
        float cornerR = MusicState.HILL_CORNER_R_S * s; // v2.30 corners hug edge
        int n = 460;
        float[][][] crests = new float[MusicState.HILL_LAYERS][][];
        for (int li = 0; li < MusicState.HILL_LAYERS; li++) {
            float[] lay = MusicState.hillLayerParams(li);
            float[][] pts = new float[n + 1][];
            Path mound = new Path();
            // mound ring: crest loop, then the off-screen
            // baseline loop reversed (fill between them)
            for (int i = 0; i <= n; i++) {
                float t01 = i / (float) n;
                float[] b = MusicState.perimeterBasePoint(t01,
                        inset, inset, w - inset, h - inset, cornerR);
                float hh = MusicState.perimeterHillHeight(t01,
                        tSec - lay[3], amp) * hillMax * lay[0]
                        * MusicState.cornerTaper(b[0], b[1], w, h);
                pts[i] = new float[]{b[0] + b[2] * hh,
                        b[1] + b[3] * hh};
                if (i == 0) mound.moveTo(pts[i][0], pts[i][1]);
                else mound.lineTo(pts[i][0], pts[i][1]);
            }
            float eo = inset - 6f * s; // past the baseline, off-screen
            for (int i = n; i >= 0; i--) {
                float[] b = MusicState.perimeterBasePoint(
                        i / (float) n, eo, eo, w - eo, h - eo,
                        cornerR - inset);
                mound.lineTo(b[0], b[1]);
            }
            mound.close();
            fill.setColor(a(waveColor, alpha
                    * MusicState.hillBorderFillAlpha(li) * glow));
            cv.drawPath(mound, fill);
            crests[li] = pts;
        }
        // v2.35 crest on EVERY layer (fainter in front) so the
        // layered mounds read complete all the way round
        for (int li = MusicState.HILL_LAYERS - 1; li >= 0; li--)
            drawHillCrest(cv, stroke, crests[li], s, waveColor,
                    alpha * glow * (li == 0 ? 1f
                            : 0.55f - 0.1f * li), true);
        // v2.30 bottom strip reinforcement: the bottom mounds
        // read faint against the dark page, so redraw the
        // bottom edge once more at boosted alpha
        float baseY = h - inset;
        int bn = 220;
        for (int li = 0; li < MusicState.HILL_LAYERS; li++) {
            float[] lay = MusicState.hillLayerParams(li);
            Path mound = new Path();
            mound.moveTo(0, baseY);
            for (int i = 0; i <= bn; i++) {
                float x01 = i / (float) bn;
                float y = baseY - MusicState.hillBorderHeight01(
                        MusicState.hillHeight(x01, 1f,
                        tSec - lay[3], amp, sensScale))
                        * hillMax * lay[0];
                mound.lineTo(w * x01, y);
            }
            mound.lineTo(w, baseY);
            mound.close();
            fill.setColor(a(waveColor, alpha
                    * MusicState.hillBorderFillAlpha(li) * glow
                    * (MusicState.HILL_BOTTOM_BOOST - 1f)));
            cv.drawPath(mound, fill);
        }
    }

    /** Thin glowing crest on the tallest hill layer only. */
    private static void drawHillCrest(Canvas cv, Paint stroke,
            float[][] pts, float s, int waveColor, float alpha,
            boolean close) {
        if (pts == null) return;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShadowLayer(9f * s, 0f, 0f,
                a(waveColor, alpha * 0.8f));
        Path line = new Path();
        for (int i = 0; i < pts.length; i++) {
            if (i == 0) line.moveTo(pts[i][0], pts[i][1]);
            else line.lineTo(pts[i][0], pts[i][1]);
        }
        if (close) line.close();
        stroke.setStrokeWidth(3.6f * s);
        stroke.setColor(a(waveColor, alpha * 0.22f));
        cv.drawPath(line, stroke);
        stroke.setStrokeWidth(1.6f * s);
        stroke.setColor(a(MusicState.lightenColor(waveColor, 0.3f),
                alpha * 0.95f));
        cv.drawPath(line, stroke);
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    /**
     * v2.28 ocean border: the video's layered stack — four
     * FILLED translucent wave bands from the edge inward,
     * shrinking gaps （外疏内密）, colour/alpha fading layer by
     * layer, phase-lagged crests rolling inward, glow crest
     * lines. Perimeter (rounded corners) or bottom only.
     */
    public static void drawOceanBorder(Canvas cv, Paint fill,
            Paint stroke, int w, int h, float tSec, float amp,
            float s, int waveColor, float alpha, boolean perimeter,
            float sensScale) {
        float glow = 0.58f + 0.42f * amp; // v2.35
        if (!perimeter) {
            drawOceanBottom(cv, fill, stroke, 0f, w, h, tSec, amp,
                    s, waveColor, alpha, sensScale);
            return;
        }
        int n = 380;
        // outermost band first; inner bands stack on top fainter
        for (int layer = 0; layer < MusicState.WAVE_LAYERS; layer++) {
            float[] lp = MusicState.waveLayerParams(layer);
            float inset = (MusicState.OCEAN_EDGE_INSET_S
                    + lp[0] * 13f) * s;
            float cornerR = Math.max(18f * s,
                    MusicState.OCEAN_CORNER_R_S * s - inset * 0.3f); // v2.30
            float ampPx = Math.min((9f + 9f * sensScale) * s * lp[1],
                    h * 0.060f); // v2.35 fuller bands, still inset-safe
            int col = MusicState.waveLayerColor(waveColor, layer);
            float[][] crest = new float[n + 1][];
            Path band = new Path();
            // band: crest loop, then expanded edge loop reversed
            for (int i = 0; i <= n; i++) {
                crest[i] = MusicState.perimeterWavePoint(
                        i / (float) n, inset, inset, w - inset,
                        h - inset, tSec - lp[3], amp, ampPx, cornerR);
                float[] cb = MusicState.perimeterBasePoint(
                        i / (float) n, inset, inset, w - inset,
                        h - inset, cornerR);
                float ct = MusicState.cornerTaper(cb[0], cb[1], w, h);
                crest[i][0] = cb[0] + (crest[i][0] - cb[0]) * ct;
                crest[i][1] = cb[1] + (crest[i][1] - cb[1]) * ct;
                if (i == 0) band.moveTo(crest[i][0], crest[i][1]);
                else band.lineTo(crest[i][0], crest[i][1]);
            }
            float eo = -6f * s; // just past the screen edge
            for (int i = n; i >= 0; i--) {
                float[] b = MusicState.perimeterBasePoint(
                        i / (float) n, eo, eo, w - eo, h - eo,
                        cornerR + inset);
                band.lineTo(b[0], b[1]);
            }
            band.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(a(col, alpha
                    * MusicState.oceanFillAlpha(layer) * glow));
            cv.drawPath(band, fill);
            // glowing crest line, gradient alpha flowing along it
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setShadowLayer(10f * s, 0f, 0f,
                    a(col, alpha * lp[2] * 0.8f * glow));
            stroke.setStrokeWidth(5.5f * s * lp[4]);
            stroke.setColor(a(col, alpha * lp[2] * 0.16f * glow));
            Path crestPath = new Path();
            for (int i = 0; i <= n; i++) {
                if (i == 0) crestPath.moveTo(crest[i][0], crest[i][1]);
                else crestPath.lineTo(crest[i][0], crest[i][1]);
            }
            crestPath.close();
            cv.drawPath(crestPath, stroke);
            stroke.setStrokeWidth(1.8f * s * lp[4]);
            int seg = 76;
            for (int k = 0; k < seg; k++) {
                int i0 = k * n / seg, i1 = (k + 1) * n / seg;
                float ga = alpha * MusicState.waveGradientAlpha(
                        layer, (k + 0.5f) / seg, tSec);
                stroke.setColor(a(col, ga * (0.5f + 0.5f * glow)));
                cv.drawLine(crest[i0][0], crest[i0][1],
                        crest[i1][0], crest[i1][1], stroke);
            }
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    /** Ocean bottom stack: filled translucent layers rising
     *  from the bottom edge, shrinking gaps, fading inward. */
    public static void drawOceanBottom(Canvas cv, Paint fill,
            Paint stroke, float left, float right, float bottomY,
            float tSec, float amp, float s, int waveColor,
            float alpha, float sensScale) {
        float glow = 0.58f + 0.42f * amp; // v2.35
        int n = 200;
        for (int layer = 0; layer < MusicState.WAVE_LAYERS; layer++) {
            float[] lp = MusicState.waveLayerParams(layer);
            float midY = bottomY - (10f + lp[0] * 13f) * s;
            float ampPx = (8f + 9f * sensScale) * s * lp[1];
            int col = MusicState.waveLayerColor(waveColor, layer);
            float[][] pts = new float[n + 1][];
            Path band = new Path();
            band.moveTo(left, bottomY + 4f * s);
            for (int i = 0; i <= n; i++) {
                float x01 = i / (float) n;
                float x = left + (right - left) * x01;
                float y = midY + MusicState.waveLineOffsetLayer(
                        x01, tSec, amp, layer) * ampPx;
                pts[i] = new float[]{x, y};
                band.lineTo(x, y);
            }
            band.lineTo(right, bottomY + 4f * s);
            band.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(a(col, alpha
                    * MusicState.oceanFillAlpha(layer) * glow));
            cv.drawPath(band, fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setShadowLayer(9f * s, 0f, 0f,
                    a(col, alpha * lp[2] * 0.8f * glow));
            stroke.setStrokeWidth(4.6f * s * lp[4]);
            stroke.setColor(a(col, alpha * lp[2] * 0.16f * glow));
            Path crest = new Path();
            for (int i = 0; i <= n; i++) {
                if (i == 0) crest.moveTo(pts[i][0], pts[i][1]);
                else crest.lineTo(pts[i][0], pts[i][1]);
            }
            cv.drawPath(crest, stroke);
            stroke.setStrokeWidth(1.7f * s * lp[4]);
            int seg = 44;
            for (int k = 0; k < seg; k++) {
                int i0 = k * n / seg, i1 = (k + 1) * n / seg;
                float ga = alpha * MusicState.waveGradientAlpha(
                        layer, (k + 0.5f) / seg, tSec);
                stroke.setColor(a(col, ga * (0.5f + 0.5f * glow)));
                cv.drawLine(pts[i0][0], pts[i0][1],
                        pts[i1][0], pts[i1][1], stroke);
            }
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }
}
