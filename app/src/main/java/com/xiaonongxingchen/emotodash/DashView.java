package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;
import java.util.Random;

/**
 * Pure (no-map) dashboard. One canvas, parameters embedded into the
 * instrument itself: central speed + arc (avg/max markers on the arc,
 * battery as outer arc), compass strip at the top edge, lean-bound confined moon / forward particle tunnel / speed-bound glow per style.
 * v2.23 layout: icon nav rail fully hidden until summoned from
 * the left edge (MainActivity) | bent tech guide lines in the
 * far-left gutter dragging the left data column (theme-coloured,
 * gradient-fading upward, light pulses) | central dial | right
 * side only a baseline with the speed curve moving on it. No
 * bottom dock, no bottom trip bar, no bottom handle.
 *
 * v2.2 极速：2400-particle preallocated pool in three layers — background
 * dust, dense mid streaks and foreground beams — all streaming radially
 * from the vanishing point behind the dial toward the viewer, plus
 * expanding surge rings on hard launches. Batched
 * drawPoints/drawLines by alpha bucket, zero allocation in onDraw,
 * frame-time adaptive quality so density never costs smoothness.
 * Layout is computed from the available rect + safe insets (DashMath.
 * dashLayout) so nothing clips or overlaps at any landscape size.
 */
public class DashView extends View {
    // ---- fed by MainActivity ----
    public int style = DashMath.STYLE_MOON;
    public float targetSpeedKmh, maxKmh = 120f;
    public int speedDigit = -1; // v2.18 anti-flicker digit (km/h)
    public boolean mph, gpsReady, overspeed, demo;
    public float leanDeg, pitchDeg;
    public boolean leanValid;
    public float headingDeg = -1, altitudeM, gForce, maxLeanL, maxLeanR;
    // v2.63: top nav bar open -> compass strip stays at the
    // top edge and is simply not drawn while the bar is
    // open (user: pushed-down compass collided with the
    // dial; no pushing, no collision)
    public boolean navTopOpen;
    public double tripM, odoM, avgKmh, maxSpeedKmh;
    public int batteryPct = -1;
    public boolean charging;
    public String clockText = "--:--", gpsText = "GPS 搜星中";
    public int recState; public String recText = "";
    public float accelOverride = Float.NaN; // demo profile accel
    public int particleLevel = 2;           // 0低 1中 2高 3极致
    public int speedSens = Sensitivity.DEFAULT_SPEED; // v2.17
    public int fxSens = Sensitivity.DEFAULT_FX;
    public int accelSens = Sensitivity.DEFAULT_ACCEL_FX; // v2.71
    public int brakeSens = Sensitivity.DEFAULT_BRAKE_FX;
    // v2.4 effect switches (Settings, default on)
    public boolean spaceBg = true, asteroidBelt = true;
    public boolean meteors = true, tunnelRings = true;
    public int tunnelShape = DashMath.TUNNEL_RECT; // v2.30, kept v2.31
    /** Tunnel colour like the music wave: album-art colour
     *  while music plays, style theme otherwise. */
    public boolean musicPlaying;
    public int musicWaveColor = MusicState.WAVE_FALLBACK;
    private int tunnelColor = MusicState.WAVE_FALLBACK;
    public float insetL, insetR, insetT, insetB; // px, cutout safe area
    public int moduleMask = DashMath.MODULE_ALL; // v2.24 selection

    // v2.23 right side: ONLY the speed curve on one baseline
    // (lean/accel panels removed at the user's request). 10 Hz
    // sampling, 60 s window, same display values as the dial so
    // demo follows the demo profile and parked rests on the line.
    private final DashMath.CurveBuffer speedCurve =
            new DashMath.CurveBuffer(600);
    private float curveSampleAcc;
    private float guidePhase; // v2.23 guide-line light pulses

    // ---- animation state ----
    private final float[] speedSpring = {0f, 0f};
    private final float[] leanSpring = {0f, 0f};
    private final float[] moonX = {0f, 0f}, moonY = {0f, 0f}, moonRoll = {0f, 0f};
    private float accel, prevSpeedForAccel, intensity, brake;
    private long lastFrameNs;
    private float phase;      // breathing/twinkle, rate bound to speed
    private float wavePhase;  // tunnel ring travel
    private float ringPhase;  // classic/speed tunnel light rings
    private float spaceTime;  // outer-space idle drift clock
    private float quality = 1f, frameMsEma = 16.7f;
    private float shockTimer, prevAccelForShock;
    private final float[] pulseSpring = {0f, 0f}; // accel elastic pulse
    private float jitterPhase;

    // ---- particles: pooled, layered, radial tunnel (angle + depth) ----
    private static final int PMAX = DashMath.PARTICLE_POOL;          // 2400
    private static final int DUST_END = DashMath.PARTICLE_LAYER_POOL[0];
    private static final int WAVE_END = DUST_END + DashMath.PARTICLE_LAYER_POOL[1];
    private final float[] pu = new float[PMAX];      // tunnel depth 0..1
    private final float[] pv = new float[PMAX];      // per-particle speed factor
    private final float[] pcos = new float[PMAX];    // radial direction
    private final float[] psin = new float[PMAX];
    private final float[] pphase = new float[PMAX];  // twinkle phase
    private final float[] psize = new float[PMAX];

    // batched draw buffers, 5 alpha buckets per layer (preallocated)
    private static final int BUCKETS = 5;
    private final float[][] dustPts = new float[BUCKETS][DashMath.PARTICLE_LAYER_POOL[0] * 2];
    private final float[][] waveLines = new float[BUCKETS][DashMath.PARTICLE_LAYER_POOL[1] * 4];
    private final float[][] foreLines = new float[BUCKETS][DashMath.PARTICLE_LAYER_POOL[2] * 4];
    private final int[] bucketCount = new int[BUCKETS];

    // shockwave rings
    private static final int RINGS = 6;
    private final float[] ringAge = new float[RINGS];
    private final boolean[] ringOn = new boolean[RINGS];
    private int ringNext;

    // stars (月球）: deterministic field, 3 parallax depths
    private static final int SMAX = 160;
    private final float[] sx = new float[SMAX], sy = new float[SMAX];
    private final float[] sdepth = new float[SMAX], ssize = new float[SMAX];

    // v2.4 outer space: near star layer (full screen, strongest
    // background parallax) + foreground asteroids drifting in the belt
    private static final int NMAX = 340;
    private final float[] nx = new float[NMAX], ny = new float[NMAX];
    private final float[] nsize = new float[NMAX], nphase = new float[NMAX];
    private final int[] ncolor = new int[NMAX];
    private static final int AMAX = 14;
    private final float[] ax = new float[AMAX], ay = new float[AMAX];
    private final float[] arad = new float[AMAX], arot = new float[AMAX];
    private final float[] aspin = new float[AMAX], adrift = new float[AMAX];
    private final float[][] ashape = new float[AMAX][9];
    // meteor state machine: idle countdown -> streak -> idle
    private float meteorTimer = 3.5f, meteorAge = -1f;
    private float meteorX, meteorY, meteorVx, meteorVy;
    private final Random meteorRnd = new Random(424242L);

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF(), oval2 = new RectF();
    private final Path path = new Path();
    private RadialGradient glowGrad, scrimGrad;
    private float gradGlowR = -1, gradScrimR = -1;
    // confined moon pre-rendered once per size; per frame only translate
    // + rotate the cached bitmap (no expensive texture redraw)
    private Bitmap moonBmp;
    private int moonBmpSize = -1;
    // pre-rendered outer-space layers (nebula+far stars+planet, and
    // the asteroid-belt strip); per frame only offset draws
    private Bitmap nebulaBmp, beltBmp;
    private int nebulaW = -1, nebulaH = -1, beltW = -1;
    private int gradStyle = -1, scrimStyle = -1;

    private static final float ARC_START = 135f, ARC_SWEEP = 270f;

    public DashView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        num.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        num.setTextAlign(Paint.Align.CENTER);
        Random r = new Random(7L);
        for (int i = 0; i < SMAX; i++) {
            // polar coords inside the effect ring: angle + radius frac
            sx[i] = r.nextFloat() * 6.283f;
            sy[i] = (float) Math.sqrt(r.nextFloat()) * 0.97f;
            sdepth[i] = 0.35f + r.nextFloat() * 0.65f;
            ssize[i] = 0.8f + r.nextFloat() * 1.9f;
        }
        Random pr = new Random(20261221L);
        for (int i = 0; i < PMAX; i++) {
            double ang = pr.nextDouble() * Math.PI * 2;
            pcos[i] = (float) Math.cos(ang);
            psin[i] = (float) Math.sin(ang);
            pu[i] = 0.02f + 0.98f * (float) Math.pow(pr.nextFloat(), 0.78);
            pphase[i] = pr.nextFloat() * 6.283f;
            if (i < DUST_END) {
                pv[i] = 0.45f + pr.nextFloat() * 0.65f;
                psize[i] = 0.8f + pr.nextFloat() * 1.0f;
            } else if (i < WAVE_END) {
                pv[i] = 0.75f + pr.nextFloat() * 0.85f;
                psize[i] = 1.0f + pr.nextFloat() * 1.4f;
            } else {
                pv[i] = 1.25f + pr.nextFloat() * 1.15f;
                psize[i] = 1.6f + pr.nextFloat() * 1.6f;
            }
        }
        Random nr = new Random(20261222L);
        int[] starTints = {0xFFFFFFFF, 0xFFD6E9FF, 0xFFFFE9C4, 0xFFBFE3FF};
        for (int i = 0; i < NMAX; i++) {
            nx[i] = nr.nextFloat(); ny[i] = nr.nextFloat();
            nsize[i] = 0.7f + (float) Math.pow(nr.nextDouble(), 2.4) * 2.6f;
            nphase[i] = nr.nextFloat() * 6.283f;
            ncolor[i] = starTints[nr.nextInt(starTints.length)];
        }
        Random ar = new Random(777001L);
        for (int i = 0; i < AMAX; i++) {
            ax[i] = ar.nextFloat();
            ay[i] = 0.16f + ar.nextFloat() * 0.62f;
            arad[i] = 3.5f + (float) Math.pow(ar.nextDouble(), 1.8) * 10.5f;
            arot[i] = ar.nextFloat() * 360f;
            aspin[i] = (ar.nextFloat() - 0.5f) * 14f;   // deg/s, slow tumble
            adrift[i] = 0.0016f + ar.nextFloat() * 0.0035f; // frac width/s
            for (int k = 0; k < 9; k++)
                ashape[i][k] = 0.68f + ar.nextFloat() * 0.45f;
        }
    }

    public float displaySpeedKmh() { return Math.max(0f, speedSpring[0]); }
    public float accelKmhS() { return accel; }
    public float intensity() { return intensity; }
    public float quality() { return quality; }

    /** Advance animation state; called from the activity frame loop. */
    public void advance(long frameTimeNs) {
        float rawDt = lastFrameNs == 0 ? 0.016f
                : (frameTimeNs - lastFrameNs) / 1e9f;
        lastFrameNs = frameTimeNs;
        float dt = DashMath.clamp(rawDt, 0.001f, 0.05f);

        // adaptive particle quality from real frame interval (only while
        // actually moving/demo, so parked throttling can't degrade it)
        if (rawDt > 0.004f && rawDt < 0.04f
                && (targetSpeedKmh > 2f || demo)) {
            frameMsEma += 0.08f * (rawDt * 1000f - frameMsEma);
            quality = DashMath.adaptiveQuality(quality, frameMsEma);
        }

        DashMath.spring(speedSpring, targetSpeedKmh,
                Sensitivity.speedSpringK(speedSens), 0.95f, dt);
        if (speedSpring[0] < 0) { speedSpring[0] = 0; speedSpring[1] = 0; }
        // parked: settle to exactly 0 promptly instead of lingering
        // at 1-2 km/h (v2.10 stationary filter already zeroes target)
        if (targetSpeedKmh == 0f && speedSpring[0] < 1.2f) {
            speedSpring[0] = 0; speedSpring[1] = 0;
        }
        float leanTarget = leanValid ? DashMath.clamp(leanDeg, -60f, 60f) : 0f;
        float leanScale = Sensitivity.leanSpringScale(fxSens);
        DashMath.spring(leanSpring, leanTarget, 30f * leanScale, 0.72f, dt);

        if (!Float.isNaN(accelOverride)) {
            accel += DashMath.smoothAlpha(dt, 0.10f) * (accelOverride - accel);
        } else {
            accel = DashMath.accelStep(accel, prevSpeedForAccel,
                    speedSpring[0], dt, Sensitivity.accelTau(speedSens));
        }
        prevSpeedForAccel = speedSpring[0];
        // v2.4 afterglow envelope: fast attack, decay governed by
        // braking strength — light brake keeps the effect alive so
        // re-acceleration surges straight back; hard brake decays
        // faster but still smoothly, never cutting to nothing.
        float fxGain = Sensitivity.fxGain(fxSens);
        float fxTau = Sensitivity.fxTauScale(fxSens);
        float targetI = DashMath.effectTarget(speedSpring[0], accel, fxGain, accelSens);
        intensity = DashMath.envelopeStep(intensity, targetI, accel, dt, fxTau);
        brake = DashMath.brakeEnvelopeStep(brake, accel, speedSpring[0], dt, fxTau, brakeSens);

        float[] mo = DashMath.moonOffset(leanSpring[0], pitchDeg, leanValid);
        // v2.3: stiffer springs with light overshoot — the moon reacts
        // big and settles with a pendulum swing, never sluggish
        // v2.20: soft inertial springs — the moon drifts/translates
        // in space with overshoot and slow recentring, no rolling
        DashMath.spring(moonX, mo[0], 15f * leanScale, 0.52f, dt);
        DashMath.spring(moonY, mo[1], 13f * leanScale, 0.55f, dt);
        DashMath.spring(moonRoll, mo[2], 10f * leanScale, 0.70f, dt);
        float pulseTarget = style == DashMath.STYLE_SPEED
                ? DashMath.clamp(accel / 18f, 0f, 1f) : 0f;
        if (pulseTarget >= pulseSpring[0])
            DashMath.spring(pulseSpring, pulseTarget, 55f, 0.45f, dt);
        else // font pulse also lingers after a light brake
            DashMath.spring(pulseSpring, pulseTarget,
                    55f * (float) Math.exp(-Math.max(0f, -accel) / 6f) + 4f,
                    0.7f, dt);
        jitterPhase += dt * (16f + speedSpring[0] * 0.38f);
        int tunnelTarget = musicPlaying ? musicWaveColor : accent();
        tunnelColor = MusicState.lerpColor(tunnelColor, tunnelTarget,
                1f - (float) Math.exp(-dt * 3f));
        phase += dt * (0.6f + speedSpring[0] / 45f);
        spaceTime += dt;
        // tunnel light rings: parked slow breathing, faster/brighter
        // with speed+envelope (classic and speed styles)
        float[] ringP = DashMath.tunnelRingParams(
                speedSpring[0], accel, intensity, fxGain);
        ringPhase += dt * ringP[0];
        if (ringPhase > 1000f) ringPhase -= 1000f;
        updateSpace(dt);

        // shockwaves: launch surge + periodic rings at peak intensity
        if (style == DashMath.STYLE_SPEED) {
            if (accel > 9f && prevAccelForShock <= 9f) spawnRing();
            shockTimer -= dt;
            if (intensity > 0.78f && shockTimer <= 0f) {
                spawnRing();
                shockTimer = 0.85f;
            }
        }
        prevAccelForShock = accel;
        for (int i = 0; i < RINGS; i++) {
            if (!ringOn[i]) continue;
            ringAge[i] += dt / 0.9f;
            if (ringAge[i] >= 1f) ringOn[i] = false;
        }

        // v2.23 speed-curve sampling at 10 Hz (real or demo
        // values — both arrive through the same fields)
        curveSampleAcc += dt;
        while (curveSampleAcc >= 0.1f) {
            curveSampleAcc -= 0.1f;
            speedCurve.push(Math.max(0f, speedSpring[0]));
        }
        // guide-line pulses: slow idle drift, quicker with speed
        guidePhase += dt * (0.10f + speedSpring[0] / 220f);
        if (guidePhase > 1000f) guidePhase -= 1000f;

        updateParticles(dt);
    }

    /** Outer-space idle motion: foreground asteroids drift/tumble,
     *  meteors streak every ~6-14 s. Runs even parked (slow), so the
     *  moon scene is alive at a standstill. */
    private void updateSpace(float dt) {
        if (style != DashMath.STYLE_MOON || !spaceBg) return;
        for (int i = 0; i < AMAX; i++) {
            ax[i] += dt * adrift[i];
            if (ax[i] > 1.08f) ax[i] -= 1.16f;
            arot[i] += dt * aspin[i];
        }
        if (!meteors) { meteorAge = -1f; return; }
        if (meteorAge >= 0f) {
            meteorAge += dt / 0.95f;
            if (meteorAge >= 1f) {
                meteorAge = -1f;
                meteorTimer = 6f + meteorRnd.nextFloat() * 8f;
            }
        } else {
            meteorTimer -= dt;
            if (meteorTimer <= 0f) {
                meteorAge = 0f;
                meteorX = 0.12f + meteorRnd.nextFloat() * 0.62f;
                meteorY = 0.04f + meteorRnd.nextFloat() * 0.22f;
                float dir = meteorRnd.nextBoolean() ? 1f : -1f;
                meteorVx = dir * (0.34f + meteorRnd.nextFloat() * 0.22f);
                meteorVy = 0.20f + meteorRnd.nextFloat() * 0.14f;
            }
        }
    }

    private void spawnRing() {
        ringOn[ringNext] = true;
        ringAge[ringNext] = 0f;
        ringNext = (ringNext + 1) % RINGS;
    }

    private void updateParticles(float dt) {
        if (style != DashMath.STYLE_SPEED) return;
        float flow = DashMath.particleFlow(speedSpring[0], intensity, brake,
                Sensitivity.fxGain(fxSens));
        // braking reverses the tunnel: particles contract to the centre
        float signed = flow * (1f - 1.75f * brake);
        wavePhase += dt * (0.10f + flow * 0.55f) * (1f - 1.45f * brake);
        if (wavePhase > 1000f) wavePhase -= 1000f;
        if (wavePhase < -1000f) wavePhase += 1000f;
        for (int i = 0; i < PMAX; i++) {
            float layerF = i < DUST_END ? 0.55f : i < WAVE_END ? 1f : 1.55f;
            pu[i] += dt * signed * pv[i] * layerF * 0.42f;
            if (pu[i] > 1f) pu[i] -= 1f;
            else if (pu[i] < 0f) pu[i] += 1f;
        }
    }

    private int accent() {
        return DashMath.themeAccent(style, brake, overspeed);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        style = DashMath.clampStyle(style);
        // v2.23: guide gutter | left data column | dial | baseline
        float[] lay = DashMath.pureLayout(w, h, insetL, insetR, insetT, insetB);
        float cx = lay[DashMath.PL_CX], cy = lay[DashMath.PL_CY];
        float r = lay[DashMath.PL_R], s = lay[DashMath.PL_S];
        float bottomY = lay[DashMath.PL_BOTTOM_Y];
        // Defensive fallback: a bad layout must never blank the dial.
        if (!(cx > 0 && cx < w && cy > 0 && cy < h && r > 20f && s > 0.2f)) {
            cx = w / 2f; cy = h / 2f;
            r = Math.min(w, h) * 0.32f; s = Math.max(0.6f, h / 360f);
            bottomY = h - 20f * s;
            lay = DashMath.pureLayout(w, h, 0, 0, 0, 0);
        }
        int acc = accent();
        try {
            drawBackground(canvas, w, h, s, cx, cy, r);
        } catch (Throwable t) {
            // Background effect failure must not take the instrument down.
            try { canvas.drawColor(0xFF0B0F14); } catch (Throwable ignored) {}
        }
        try {
            drawInstrument(canvas, w, h, s, cx, cy, r, lay, bottomY, acc);
        } catch (Throwable t) {
            // Last-resort dial: arc + big number always visible.
            try {
                drawScrim(canvas, cx, cy, r);
                drawArc(canvas, cx, cy, r, s, acc);
                drawCentre(canvas, cx, cy, r, s, bottomY, acc);
            } catch (Throwable ignored) {}
        }
    }

    private void drawBackground(Canvas canvas, int w, int h, float s,
                                float cx, float cy, float r) {
        if (style == DashMath.STYLE_MOON) {
            if (spaceBg) drawSpace(canvas, w, h, s, cx, cy, r);
            else canvas.drawColor(0xFF04070F);
            drawMoon(canvas, w, h, s, cx, cy, r);
        } else if (style == DashMath.STYLE_SPEED) {
            canvas.drawColor(0xFF060503);
            // rect tunnel is classic-only (user); extreme keeps
            // circular surge rings + particles
            drawTunnelRings(canvas, s, cx, cy, w, h, r);
            drawParticles(canvas, w, h, s, cx, cy);
            drawShockwaves(canvas, s, cx, cy, h);
            if (gradStyle != style || Math.abs(gradGlowR - r * 2.7f) > 2) {
                gradGlowR = r * 2.7f; gradStyle = style;
                glowGrad = new RadialGradient(cx, cy, gradGlowR,
                        new int[]{0x38FFC400, 0x00000000},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            }
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(glowGrad);
            fill.setAlpha((int) (70 + 150 * intensity));
            canvas.drawCircle(cx, cy, gradGlowR, fill);
            fill.setShader(null); fill.setAlpha(255);
        } else {
            canvas.drawColor(0xFF0B0F14);
            float glow = DashMath.glowStrength(speedSpring[0], maxKmh);
            float pulse = 0.85f + 0.15f * (float) Math.sin(phase * 2.4f);
            if (gradStyle != style || Math.abs(gradGlowR - r * 2.2f) > 2) {
                gradGlowR = r * 2.2f; gradStyle = style;
                glowGrad = new RadialGradient(cx, cy, gradGlowR,
                        new int[]{0x2E22E6A8, 0x00000000},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            }
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(glowGrad);
            fill.setAlpha((int) (255 * glow * pulse));
            canvas.drawCircle(cx, cy, gradGlowR, fill);
            fill.setShader(null); fill.setAlpha(255);
            // v2.32: the three STATIC concentric circles are gone
            // (user: 把圆形那几圈不动的去掉) — only the moving
            // tunnel rings remain, plus the functional lean arc.
            stroke.setStrokeCap(Paint.Cap.ROUND);
            if (tunnelRings && tunnelShape == DashMath.TUNNEL_RECT)
                drawRectTunnel(canvas, s, cx, cy, w, h, r, accent());
            else if (tunnelRings)
                drawClassicTunnelRings(canvas, s, cx, cy, w, h, r, accent());
            // lean arc in the dial's bottom gap (v2.7 original,
            // restored v2.9): bottom segment of a 1.20r circle,
            // fill from bottom centre toward the lean side
            float leanR = r * 1.20f;
            oval.set(cx - leanR, cy - leanR, cx + leanR, cy + leanR);
            stroke.setColor(0x2EFFFFFF);
            stroke.setStrokeWidth(4f * s);
            canvas.drawArc(oval, 58f, 64f, false, stroke);
            if (leanValid) {
                float leanFrac = DashMath.clamp(leanSpring[0] / 60f, -1f, 1f);
                stroke.setColor(Math.abs(leanSpring[0]) > 35f
                        ? 0xFFFFB020 : 0xFF35B6FF);
                canvas.drawArc(oval, 90f, 32f * leanFrac, false, stroke);
            }
        }
    }

    /** The instrument itself — ALWAYS drawn over the style background
     *  (v2.1 bug: onDraw returned after the background, so the pure
     *  dashboard showed only particles/moon and no dial at all). */
    private void drawInstrument(Canvas canvas, int w, int h, float s,
                                float cx, float cy, float r,
                                float[] lay, float bottomY, int acc) {
        drawScrim(canvas, cx, cy, r);
        if (style == DashMath.STYLE_MOON) {
            drawMoonHeading(canvas, s, cx, cy, r, acc);
        }
        drawArc(canvas, cx, cy, r, s, acc);
        drawCentre(canvas, cx, cy, r, s, bottomY, acc);
        // compass strip on top of the arc ticks, never pressed under
        // the dial (v2.10); v2.22 centred on the shifted dial
        if (style != DashMath.STYLE_MOON)
            drawCompassStrip(canvas, w, h, s, cx, bottomY);
        // v2.23: left data dragged by bent guide lines, right
        // side only the speed baseline; nav rail hidden until
        // summoned from the left edge (MainActivity).
        drawLeftData(canvas, s, lay, acc);
        drawSpeedBaseline(canvas, s, lay, acc);
        drawRecPill(canvas, h, s, cx);
        // v2.20: demo hint is drawn ONCE by MainActivity's banner;
        // DashView used to draw a second pill here (two hints).
    }

    /** Concentric surge rings expanding from the vanishing point toward
     *  the viewer (contracting under braking) — the layered-wave read,
     *  now facing forward instead of flowing sideways. */
    private void drawTunnelRings(Canvas canvas, float s, float cx, float cy,
                                 int w, int h, float dialR) {
        if (!tunnelRings) return;
        float maxR = (float) Math.hypot(w, h) * 0.52f;
        int col = blend(0xFFFFC400, 0xFFFF3D2E, brake);
        float[] rp = DashMath.tunnelRingParams(
                speedSpring[0], accel, intensity, Sensitivity.fxGain(fxSens));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        int rings = 10;
        for (int i = 0; i < rings; i++) {
            float age = ringPhase + i / (float) rings;
            age = age - (float) Math.floor(age);
            // v2.44: same centre + same depth scale as every
            // other tunnel (tunnelScale), fading at the border
            float scale = DashMath.tunnelScale(age);
            float rr = (float) Math.hypot(w, h) * 0.5f * scale;
            if (rr < 4f) continue;
            float alpha = (float) Math.sin(Math.min(1f, age * 1.04f) * Math.PI)
                    * (1f - age * 0.22f)
                    * DashMath.frameEdgeFade(scale)
                    * (20f + 130f * intensity) * rp[1];
            stroke.setColor(Ui.withAlpha(col, (int) Math.min(190f, alpha)));
            stroke.setStrokeWidth((1.2f + 4.5f * age * (0.4f + intensity))
                    * rp[2] * s);
            canvas.drawCircle(cx, cy, rr, stroke);
        }
    }

    /** Rectangular tunnel: rounded-rect frames layered
     *  large-to-small toward the centre, expanding outward
     *  toward the viewer （朝屏幕外）. Parked they advance
     *  slowly, accelerating fast, braking slows — rate from
     *  tunnelRingParams (speed/envelope bound). v2.31: kept
     *  on the pure dashboard (default, settings can switch
     *  to circular) AND added to the music page background.
     *  v2.34: restored to the original centre vanishing point
     *  (frames born small at the centre) on both pages. */
    private void drawRectTunnel(Canvas canvas, float s, float cx,
                                float cy, int w, int h, float dialR,
                                int col) {
        if (!tunnelRings) return;
        float[] rp = DashMath.tunnelRingParams(
                speedSpring[0], accel, intensity,
                Sensitivity.fxGain(fxSens));
        // colour like the music wave: album colour while
        // playing (tunnelColor), theme gradient otherwise;
        // braking reddens. Glow + layered fade per frame.
        int base = blend(tunnelColor, 0xFFFF3D2E, brake * 0.8f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        int frames = 10;
        // v2.34: restored to the original — perspective corner
        // lines from the centre vanishing point (digit/dial
        // centre = screen centre) to the four screen corners,
        // faint gradient segments
        // v2.44: lines run through the canonical frame
        // corners (same corner as drum wave/glow), fading
        // at the border so the edge stays one clean line
        float[] fs = DashMath.frameShape(w, h, 1f);
        float diag = fs[2] * (1f - 0.7071f);
        float[][] corners = {
                {cx - fs[0] + diag, cy - fs[1] + diag},
                {cx + fs[0] - diag, cy - fs[1] + diag},
                {cx + fs[0] - diag, cy + fs[1] - diag},
                {cx - fs[0] + diag, cy + fs[1] - diag}};
        for (int ci = 0; ci < 4; ci++) {
            float[] cn = corners[ci];
            float[] b0 = {cx, cy};
            for (int seg = 0; seg < 12; seg++) {
                float t0 = seg / 12f, t1 = (seg + 1) / 12f;
                float a = (14f + 60f * rp[1]) * t0 * t0
                        * DashMath.frameEdgeFade(t0);
                stroke.setColor(Ui.withAlpha(
                        MusicState.waveLayerColor(base, 2),
                        (int) a));
                stroke.setStrokeWidth((0.8f + 1.6f * t0) * s);
                stroke.setShadowLayer(0f, 0f, 0f, 0);
                canvas.drawLine(b0[0] + (cn[0] - b0[0]) * t0,
                        b0[1] + (cn[1] - b0[1]) * t0,
                        b0[0] + (cn[0] - b0[0]) * t1,
                        b0[1] + (cn[1] - b0[1]) * t1, stroke);
            }
        }
        for (int i = frames - 1; i >= 0; i--) {
            float age = ringPhase + i / (float) frames;
            age = age - (float) Math.floor(age);
            float[] f = DashMath.rectTunnelFrame(age, w, h);
            float alpha = f[2] * (34f + 126f * rp[1])
                    * DashMath.frameEdgeFade(
                            DashMath.tunnelScale(age));
            if (alpha < 3f) continue;
            // far frames paler （层层渐淡）, near frames saturated
            int layer = (int) ((1f - age) * 3.99f);
            int c = MusicState.waveLayerColor(base, layer);
            oval.set(cx - f[0], cy - f[1], cx + f[0], cy + f[1]);
            // glow pass （光晕染） then bright core, like music crest
            stroke.setShadowLayer(10f * s, 0f, 0f,
                    Ui.withAlpha(c, (int) (alpha * 0.75f)));
            stroke.setColor(Ui.withAlpha(c, (int) (alpha * 0.20f)));
            stroke.setStrokeWidth((3.6f + 6.5f * age) * rp[2] * s);
            canvas.drawRoundRect(oval, f[3], f[3], stroke);
            stroke.setColor(Ui.withAlpha(
                    MusicState.lightenColor(c, 0.25f),
                    (int) Math.min(205f, alpha)));
            stroke.setStrokeWidth((1.1f + 3.0f * age) * rp[2] * s);
            canvas.drawRoundRect(oval, f[3], f[3], stroke);
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    /** Classic circular tunnel (v2.32): same scale/depth as
     *  the rectangular tunnel — 10 perspective rings centred
     *  on the digit (v2.34: dial/tunnel concentric, whole at
     *  screen centre), expanding past the screen corners
     *  toward the viewer, fading out late at the edge. Parked
     *  slow advance, accelerating fast, braking slows; colour
     *  like the music wave (album colour while playing). */
    private void drawClassicTunnelRings(Canvas canvas, float s,
                                        float cx, float cy,
                                        int w, int h, float dialR,
                                        int acc) {
        float[] rp = DashMath.tunnelRingParams(
                speedSpring[0], accel, intensity, Sensitivity.fxGain(fxSens));
        int base = blend(tunnelColor, 0xFFFF3D2E, brake * 0.8f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        int rings = 10;
        for (int i = rings - 1; i >= 0; i--) {
            float age = ringPhase + i / (float) rings;
            age = age - (float) Math.floor(age);
            float[] f = DashMath.circleTunnelFrame(age, w, h);
            float alpha = f[1] * (34f + 126f * rp[1])
                    * DashMath.frameEdgeFade(
                            DashMath.tunnelScale(age));
            if (alpha < 3f || f[0] < 3f) continue;
            int layer = (int) ((1f - age) * 3.99f);
            int c = MusicState.waveLayerColor(base, layer);
            stroke.setShadowLayer(10f * s, 0f, 0f,
                    Ui.withAlpha(c, (int) (alpha * 0.75f)));
            stroke.setColor(Ui.withAlpha(c, (int) (alpha * 0.20f)));
            stroke.setStrokeWidth((3.6f + 6.5f * age) * rp[2] * s);
            canvas.drawCircle(cx, cy, f[0], stroke);
            stroke.setColor(Ui.withAlpha(
                    MusicState.lightenColor(c, 0.25f),
                    (int) Math.min(205f, alpha)));
            stroke.setStrokeWidth((1.1f + 3.0f * age) * rp[2] * s);
            canvas.drawCircle(cx, cy, f[0], stroke);
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    private void drawParticles(Canvas canvas, int w, int h, float s,
                               float cx, float cy) {
        int[] counts = DashMath.particleLayerCounts(intensity, brake,
                particleLevel, quality);
        float maxR = (float) Math.hypot(w, h) * 0.52f;
        // ---- dust points (far layer, small) ----
        for (int b = 0; b < BUCKETS; b++) bucketCount[b] = 0;
        for (int i = 0; i < counts[0]; i++) {
            float[] proj = DashMath.tunnelProjection(pu[i]);
            float rr = proj[0] * maxR;
            int b = bucket(i, pu[i]);
            float[] arr = dustPts[b];
            int o = bucketCount[b] * 2;
            if (o + 1 >= arr.length) continue;
            arr[o] = cx + pcos[i] * rr;
            arr[o + 1] = cy + psin[i] * rr;
            bucketCount[b]++;
        }
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(Math.max(1.4f, 2.1f * s));
        for (int b = 0; b < BUCKETS; b++) {
            if (bucketCount[b] == 0) continue;
            stroke.setColor(bucketColor(0, b));
            canvas.drawPoints(dustPts[b], 0, bucketCount[b] * 2, stroke);
        }
        drawTunnelLayer(canvas, s, maxR, cx, cy, DUST_END, counts[1], 1, waveLines);
        drawTunnelLayer(canvas, s, maxR, cx, cy, WAVE_END, counts[2], 2, foreLines);
    }

    /** Radial streaks: tail nearer the vanishing point, head nearer the
     *  viewer; both size and trail length grow with depth. */
    private void drawTunnelLayer(Canvas canvas, float s, float maxR,
                                 float cx, float cy, int start, int n,
                                 int layer, float[][] buffers) {
        for (int b = 0; b < BUCKETS; b++) bucketCount[b] = 0;
        for (int k = 0; k < n; k++) {
            int i = start + k;
            float depth = pu[i];
            float headR = DashMath.tunnelProjection(depth)[0] * maxR;
            float tailDepth = DashMath.tunnelTrailDepth(depth, intensity, pv[i]);
            float tailR = DashMath.tunnelProjection(tailDepth)[0] * maxR;
            int b = bucket(i, depth);
            float[] arr = buffers[b];
            int o = bucketCount[b] * 4;
            if (o + 3 >= arr.length) continue;
            arr[o] = cx + pcos[i] * tailR;
            arr[o + 1] = cy + psin[i] * tailR;
            arr[o + 2] = cx + pcos[i] * headR;
            arr[o + 3] = cy + psin[i] * headR;
            bucketCount[b]++;
        }
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(Math.max(1.4f, (layer == 1 ? 2.7f : 3.4f) * s));
        for (int b = 0; b < BUCKETS; b++) {
            if (bucketCount[b] == 0) continue;
            stroke.setColor(bucketColor(layer, b));
            canvas.drawLines(buffers[b], 0, bucketCount[b] * 4, stroke);
        }
    }

    private int bucket(int i, float depth) {
        float tw = 0.5f + 0.5f * (float) Math.sin(phase * 3.2f + pphase[i] * 7f);
        float v = (0.16f + 0.34f * tw + 0.50f * depth)
                * DashMath.tunnelProjection(depth)[2];
        int b = (int) (v * (BUCKETS - 0.01f));
        return Math.max(0, Math.min(BUCKETS - 1, b));
    }

    private int bucketColor(int layer, int b) {
        int[] base = layer == 0
                ? new int[]{0xFFFF8F00, 0xFFFFA726, 0xFFFFC400, 0xFFFFD54F, 0xFFFFEC8A}
                : layer == 1
                ? new int[]{0xFFFF6D00, 0xFFFF9100, 0xFFFFC400, 0xFFFFD740, 0xFFFFFF8D}
                : new int[]{0xFFFF9100, 0xFFFFC400, 0xFFFFD740, 0xFFFFFF8D, 0xFFFFFFFF};
        int alpha = (int) ((layer == 0 ? 70 : 95) + b * 38
                + intensity * 40);
        int col = blend(base[b], 0xFFFF3D2E, brake * 0.9f);
        return Ui.withAlpha(col, Math.min(255, alpha));
    }

    private void drawShockwaves(Canvas canvas, float s, float cx, float cy, int h) {
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < RINGS; i++) {
            if (!ringOn[i]) continue;
            float[] sw = DashMath.shockwave(ringAge[i]);
            float rx = sw[0] * h * 0.95f, ry = rx;
            oval.set(cx - rx, cy - ry, cx + rx, cy + ry);
            int col = blend(0xFFFFC400, 0xFFFF3D2E, brake);
            stroke.setColor(Ui.withAlpha(col, (int) (150 * sw[1])));
            stroke.setStrokeWidth((2f + 5f * sw[1]) * s);
            canvas.drawOval(oval, stroke);
        }
    }

    private static int blend(int a, int b, float f) {
        f = DashMath.clamp(f, 0f, 1f);
        return Color.rgb(
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    /** Dark radial scrim so the speed number stays readable over particles. */
    private void drawScrim(Canvas canvas, float cx, float cy, float r) {
        if (style == DashMath.STYLE_CLASSIC) return;
        boolean moon = style == DashMath.STYLE_MOON;
        float scrimR = moon ? r * 0.86f : r * 1.24f;
        if (Math.abs(gradScrimR - scrimR) > 2 || scrimStyle != style) {
            gradScrimR = scrimR;
            scrimStyle = style;
            scrimGrad = moon
                    ? new RadialGradient(cx, cy, gradScrimR,
                            new int[]{0xA608101E, 0x7A08101E, 0x0008101E},
                            new float[]{0f, 0.68f, 1f}, Shader.TileMode.CLAMP)
                    : new RadialGradient(cx, cy, gradScrimR,
                            new int[]{0xB8060503, 0x66060503, 0x00060503},
                            new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(scrimGrad);
        fill.setAlpha(255);
        canvas.drawCircle(cx, cy, gradScrimR, fill);
        fill.setShader(null);
    }

    /**
     * v2.4 outer-space backdrop for the moon style: pre-rendered nebula
     * + far stars + distant ringed planet (far layer), a diagonal
     * asteroid belt strip (mid layer), twinkling near stars and
     * tumbling foreground rocks (near layer), occasional meteors.
     * Every layer parallaxes opposite the lean at a gain well below
     * the moon's (DashMath.spaceParallaxGain) and drifts slowly when
     * parked, so the scene has depth without stealing the dial.
     */
    private void drawSpace(Canvas canvas, int w, int h, float s,
                           float cx, float cy, float r) {
        canvas.drawColor(0xFF02040C);
        int nw = (int) Math.min(1760f, w * 1.10f);
        int nh = (int) Math.min(860f, h * 1.10f);
        if (nebulaBmp == null || Math.abs(nebulaW - nw) > 32
                || Math.abs(nebulaH - nh) > 32) {
            if (nebulaBmp != null) nebulaBmp.recycle();
            nebulaBmp = renderNebulaBitmap(nw, nh);
            nebulaW = nw; nebulaH = nh;
        }
        float[] far = DashMath.spaceOffset(leanSpring[0], pitchDeg, leanValid, 0);
        float[] mid = DashMath.spaceOffset(leanSpring[0], pitchDeg, leanValid, 1);
        float[] near = DashMath.spaceOffset(leanSpring[0], pitchDeg, leanValid, 2);
        float driftX = (float) Math.sin(spaceTime * 0.021f) * 7f * s;
        float driftY = (float) Math.cos(spaceTime * 0.016f) * 4f * s;
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setAlpha(255);
        float coverW = w * 1.10f, coverH = h * 1.10f;
        oval.set((w - coverW) / 2f + far[0] * w + driftX,
                (h - coverH) / 2f + far[1] * h + driftY,
                (w + coverW) / 2f + far[0] * w + driftX,
                (h + coverH) / 2f + far[1] * h + driftY);
        canvas.drawBitmap(nebulaBmp, null, oval, fill);

        if (asteroidBelt) {
            int bw = (int) Math.min(2200f, w * 1.28f);
            if (beltBmp == null || Math.abs(beltW - bw) > 32) {
                if (beltBmp != null) beltBmp.recycle();
                beltBmp = renderBeltBitmap(bw, (int) (bw * 0.30f));
                beltW = bw;
            }
            float beltH = beltBmp.getHeight() * (w * 1.28f / bw);
            float beltDrift = (float) Math.sin(spaceTime * 0.013f) * 16f * s;
            canvas.save();
            canvas.translate(cx + mid[0] * w + beltDrift,
                    cy + mid[1] * h + driftY * 1.4f);
            canvas.rotate(-13f);
            oval.set(-w * 0.64f, -beltH / 2f, w * 0.64f, beltH / 2f);
            fill.setAlpha(238);
            canvas.drawBitmap(beltBmp, null, oval, fill);
            fill.setAlpha(255);
            canvas.restore();
        }

        // near stars: twinkle + strongest background parallax
        float nox = near[0] * w + driftX * 1.8f;
        float noy = near[1] * h + driftY * 1.8f;
        for (int i = 0; i < NMAX; i++) {
            float tw = 0.45f + 0.55f * (float) Math.abs(
                    Math.sin(spaceTime * (0.7f + nsize[i] * 0.35f) + nphase[i]));
            int a = (int) (40 + 190 * tw);
            fill.setColor(Ui.withAlpha(ncolor[i], a));
            float x = nx[i] * w + nox, y = ny[i] * h + noy;
            if (x < -4 || x > w + 4 || y < -4 || y > h + 4) continue;
            canvas.drawCircle(x, y, nsize[i] * s * 0.72f, fill);
            if (nsize[i] > 2.4f && tw > 0.82f) { // star sparkle cross
                stroke.setColor(Ui.withAlpha(ncolor[i], (int) (120 * tw)));
                stroke.setStrokeWidth(Math.max(1f, s * 0.8f));
                float gl = 7f * s * tw;
                canvas.drawLine(x - gl, y, x + gl, y, stroke);
                canvas.drawLine(x, y - gl, x, y + gl, stroke);
            }
        }

        if (asteroidBelt) drawForegroundAsteroids(canvas, w, h, s, nox, noy);
        if (meteors && meteorAge >= 0f) drawMeteor(canvas, w, h, s);
    }

    private void drawForegroundAsteroids(Canvas canvas, int w, int h, float s,
                                         float nox, float noy) {
        for (int i = 0; i < AMAX; i++) {
            float x = ax[i] * w + nox * 1.15f;
            float yFrac = 0.50f - (ax[i] - 0.5f) * 0.36f
                    + (ay[i] - 0.47f) * 0.30f;
            float y = yFrac * h + noy * 1.15f;
            float rad = arad[i] * s;
            if (x < -rad * 2 || x > w + rad * 2) continue;
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate(arot[i]);
            path.reset();
            for (int k = 0; k < 9; k++) {
                double a = k * Math.PI * 2 / 9;
                float rr = rad * ashape[i][k];
                float px = rr * (float) Math.cos(a);
                float py = rr * (float) Math.sin(a);
                if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(new RadialGradient(-rad * 0.45f, -rad * 0.45f,
                    rad * 1.9f,
                    new int[]{0xFF8FA3B5, 0xFF4A5A6B, 0xFF1C2733},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawPath(path, fill);
            fill.setShader(null);
            // crater shading + lit rim toward upper-left light
            fill.setColor(0x330A1220);
            canvas.drawCircle(rad * 0.22f, rad * 0.18f, rad * 0.30f, fill);
            fill.setColor(0x26FFFFFF);
            canvas.drawCircle(-rad * 0.30f, -rad * 0.32f, rad * 0.20f, fill);
            stroke.setColor(0x59D6E9FF);
            stroke.setStrokeWidth(Math.max(1f, s));
            canvas.drawPath(path, stroke);
            canvas.restore();
        }
    }

    private void drawMeteor(Canvas canvas, int w, int h, float s) {
        float age = meteorAge;
        float hx = (meteorX + meteorVx * age) * w;
        float hy = (meteorY + meteorVy * age) * h;
        float fade = (float) Math.sin(Math.min(1f, age) * Math.PI);
        int segs = 14;
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < segs; i++) {
            float f0 = i / (float) segs, f1 = (i + 1) / (float) segs;
            float tx0 = hx - meteorVx * w * 0.20f * f0;
            float ty0 = hy - meteorVy * h * 0.20f * f0;
            float tx1 = hx - meteorVx * w * 0.20f * f1;
            float ty1 = hy - meteorVy * h * 0.20f * f1;
            int a = (int) (230 * fade * (1f - f0) * (1f - f0));
            stroke.setColor(Ui.withAlpha(0xFFDFF2FF, a));
            stroke.setStrokeWidth((3.2f * (1f - f0) + 0.6f) * s);
            canvas.drawLine(tx0, ty0, tx1, ty1, stroke);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new RadialGradient(hx, hy, 16f * s,
                new int[]{Ui.withAlpha(0xFFFFFFFF, (int) (240 * fade)),
                        0x00000000},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(hx, hy, 16f * s, fill);
        fill.setShader(null);
    }

    /** Far layer: deep-space gradient, nebula clouds, milky-way band,
     *  ~1000 far stars, a distant ringed planet and a galaxy smudge.
     *  Rendered once per size; per frame it is one offset bitmap. */
    private Bitmap renderNebulaBitmap(int W, int H) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, W, H,
                new int[]{0xFF02040C, 0xFF071224, 0xFF040A18, 0xFF02040C},
                new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, W, H, p);
        p.setShader(null);
        Random rnd = new Random(20261224L);
        // nebula clouds: blue / violet / teal / magenta wisps
        int[] nebCols = {0xFF2B5CFF, 0xFF7A3CFF, 0xFF12B5C9,
                0xFFC93C8F, 0xFF2B8FFF, 0xFF5C3CFF};
        for (int i = 0; i < 46; i++) {
            float x = rnd.nextFloat() * W;
            float y = rnd.nextFloat() * H;
            // cluster extra density along the diagonal band
            if (i % 2 == 0) y = H * (0.72f - 0.44f * (x / W))
                    + (rnd.nextFloat() - 0.5f) * H * 0.30f;
            float rad = H * (0.10f + rnd.nextFloat() * 0.26f);
            int col = nebCols[rnd.nextInt(nebCols.length)];
            p.setShader(new RadialGradient(x, y, rad,
                    new int[]{Ui.withAlpha(col, 20 + rnd.nextInt(30)),
                            0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(x, y, rad, p);
        }
        p.setShader(null);
        // milky-way star dust along the band
        for (int i = 0; i < 1500; i++) {
            float x = rnd.nextFloat() * W;
            float bandY = H * (0.72f - 0.44f * (x / W));
            float y = bandY + (float) (rnd.nextGaussian() * H * 0.055f);
            int a = 18 + rnd.nextInt(90);
            p.setColor(Color.argb(a, 205, 225, 255));
            cv.drawCircle(x, y, 0.6f + rnd.nextFloat() * 1.3f, p);
        }
        // far stars with colour temperature variety
        int[] tints = {0xFFFFFFFF, 0xFFD6E9FF, 0xFFFFE9C4, 0xFFBFE3FF,
                0xFFFFD2B8};
        for (int i = 0; i < 950; i++) {
            float x = rnd.nextFloat() * W, y = rnd.nextFloat() * H;
            float sz = 0.5f + (float) Math.pow(rnd.nextDouble(), 2.6) * 1.9f;
            p.setColor(Ui.withAlpha(tints[rnd.nextInt(tints.length)],
                    60 + rnd.nextInt(180)));
            cv.drawCircle(x, y, sz, p);
        }
        // distant galaxy smudge (upper left)
        cv.save();
        cv.translate(W * 0.13f, H * 0.20f);
        cv.rotate(-24f);
        for (int i = 5; i >= 1; i--) {
            float rx = H * 0.028f * i, ry = rx * 0.34f;
            p.setShader(new RadialGradient(0, 0, rx,
                    new int[]{Ui.withAlpha(0xFFCFE4FF, 26), 0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            RectF rf = new RectF(-rx, -ry, rx, ry);
            cv.drawOval(rf, p);
        }
        p.setShader(null);
        p.setColor(0xCCFFFFFF);
        cv.drawCircle(0, 0, H * 0.008f, p);
        cv.restore();
        // ringed planet (upper right), lit from the left
        float px = W * 0.685f, py = H * 0.115f, pr = H * 0.046f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(H * 0.010f);
        p.setColor(0x669FD0FF);
        cv.save();
        cv.translate(px, py);
        cv.rotate(-16f);
        RectF ring = new RectF(-pr * 2.05f, -pr * 0.52f, pr * 2.05f, pr * 0.52f);
        cv.drawOval(ring, p);
        cv.restore();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(px - pr * 0.45f, py - pr * 0.4f,
                pr * 1.7f,
                new int[]{0xFFBFE8E2, 0xFF4E8FA8, 0xFF17344A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(px, py, pr, p);
        p.setShader(null);
        // planet cloud bands
        cv.save();
        Path pc = new Path();
        pc.addCircle(px, py, pr, Path.Direction.CW);
        cv.clipPath(pc);
        p.setColor(0x2EFFFFFF);
        for (int i = -2; i <= 2; i++)
            cv.drawRect(px - pr, py + i * pr * 0.34f - pr * 0.07f,
                    px + pr, py + i * pr * 0.34f + pr * 0.07f, p);
        cv.restore();
        // front half of the ring over the planet
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(H * 0.010f);
        p.setColor(0x8C9FD0FF);
        cv.save();
        cv.translate(px, py);
        cv.rotate(-16f);
        cv.drawArc(ring, 8f, 164f, false, p);
        cv.restore();
        // vignette
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(W / 2f, H / 2f, W * 0.62f,
                new int[]{0x00000000, 0x00000000, 0x66010408},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, W, H, p);
        p.setShader(null);
        return bmp;
    }

    /** Asteroid-belt strip: ~260 shaded rocks + dust along a band,
     *  transparent elsewhere. Drawn rotated across the screen. */
    private Bitmap renderBeltBitmap(int W, int H) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random rnd = new Random(1357911L);
        // belt dust haze
        for (int i = 0; i < 700; i++) {
            float x = rnd.nextFloat() * W;
            float y = H / 2f + (float) (rnd.nextGaussian() * H * 0.16f);
            p.setColor(Color.argb(14 + rnd.nextInt(46), 190, 205, 225));
            cv.drawCircle(x, y, 0.6f + rnd.nextFloat() * 1.8f, p);
        }
        Path rock = new Path();
        for (int i = 0; i < 270; i++) {
            float x = rnd.nextFloat() * W;
            float y = H / 2f + (float) (rnd.nextGaussian() * H * 0.17f);
            float rad = 1.6f + (float) Math.pow(rnd.nextDouble(), 2.1)
                    * H * 0.040f;
            int pts = 7 + rnd.nextInt(3);
            float rot = rnd.nextFloat() * 360f;
            rock.reset();
            for (int k = 0; k < pts; k++) {
                double a = Math.toRadians(rot + k * 360f / pts);
                float rr = rad * (0.68f + rnd.nextFloat() * 0.45f);
                float px2 = x + rr * (float) Math.cos(a);
                float py2 = y + rr * (float) Math.sin(a);
                if (k == 0) rock.moveTo(px2, py2); else rock.lineTo(px2, py2);
            }
            rock.close();
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(x - rad * 0.45f, y - rad * 0.45f,
                    rad * 1.9f,
                    new int[]{0xFF93A7BA, 0xFF4E6072, 0xFF1E2A38},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawPath(rock, p);
            p.setShader(null);
            if (rad > H * 0.028f) { // crater + rim on the big ones
                p.setColor(0x330A1220);
                cv.drawCircle(x + rad * 0.2f, y + rad * 0.16f, rad * 0.3f, p);
                p.setColor(0x26FFFFFF);
                cv.drawCircle(x - rad * 0.3f, y - rad * 0.32f, rad * 0.2f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, rad * 0.05f));
                p.setColor(0x4DD6E9FF);
                cv.drawPath(rock, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
        return bmp;
    }

    /**
     * Confined moon (v2.3): moon radius 0.82r inside an effect ring of
     * 1.16r, so the speed arc (radius r, tick labels outside it) wraps
     * AROUND the moon and the centre is free for a much bigger number.
     * Moon/stars/glow/parallax/horizon are clipped to the ring; lean
     * reaction gain is ~2x v2.2 (slide + roll + star parallax + ring
     * highlight + tilting horizon), spring overshoot in advance().
     * Texture is pre-rendered/cached; per frame only translate+rotate.
     */
    private void drawMoon(Canvas canvas, int w, int h, float s,
                          float cx, float cy, float r) {
        float ringR = r * 1.16f;
        float diameter = r * 1.64f;
        int bmpSize = (int) Math.min(1400f, diameter * 1.22f);
        if (moonBmp == null || Math.abs(moonBmpSize - bmpSize) > 24) {
            if (moonBmp != null) moonBmp.recycle();
            moonBmp = renderMoonBitmap(bmpSize);
            moonBmpSize = bmpSize;
        }
        float aw = Math.max(320f, w - insetL - insetR);
        float ah = Math.max(240f, h - insetT - insetB);
        float ringCy = cy;
        // idle space drift: slow Lissajous float even when parked
        float mx = cx + moonX[0] * aw
                + (float) Math.sin(spaceTime * 0.32f) * 0.005f * aw;
        float my = ringCy + moonY[0] * ah
                + (float) Math.cos(spaceTime * 0.24f) * 0.007f * ah;
        // moon must stay inside the ring (travel room = ringR - moonR)
        float maxOff = Math.max(0f, ringR - diameter / 2f);
        float offX = mx - cx, offY = my - ringCy;
        float offLen = (float) Math.hypot(offX, offY);
        if (offLen > maxOff && offLen > 0.01f) {
            mx = cx + offX * maxOff / offLen;
            my = ringCy + offY * maxOff / offLen;
        }
        canvas.save();
        path.reset();
        path.addCircle(cx, ringCy, ringR, Path.Direction.CW);
        canvas.clipPath(path);
        // deep-space disc inside the ring only
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new RadialGradient(cx, ringCy, ringR,
                new int[]{0xFF0A1626, 0xFF050B16, 0xFF03060D},
                new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, ringCy, ringR, fill);
        fill.setShader(null);
        // stars confined to the ring, strong parallax opposite the lean
        float par = DashMath.starParallax(leanSpring[0], leanValid) * s;
        for (int i = 0; i < SMAX; i++) {
            float tw = 0.55f + 0.45f * (float) Math.sin(phase * 2f + i * 1.7f);
            fill.setColor(Color.argb((int) (70 + 150 * tw * sdepth[i]),
                    210, 228, 255));
            float rr = sy[i] * ringR;
            float x = cx + (float) Math.cos(sx[i]) * rr + par * sdepth[i];
            float y = ringCy + (float) Math.sin(sx[i]) * rr;
            canvas.drawCircle(x, y, ssize[i] * s * 0.8f, fill);
        }
        float drawSize = diameter * 1.22f;
        canvas.save();
        canvas.translate(mx, my);
        canvas.rotate(moonRoll[0]);
        oval.set(-drawSize / 2f, -drawSize / 2f, drawSize / 2f, drawSize / 2f);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setAlpha(255);
        canvas.drawBitmap(moonBmp, null, oval, fill);
        canvas.restore();
        // light & shadow: terminator shadow sweeps with lean, rim
        // light strengthens on the side the bike leans toward
        canvas.save();
        path.reset();
        path.addCircle(mx, my, diameter / 2f, Path.Direction.CW);
        canvas.clipPath(path);
        float leanF = DashMath.clamp(leanSpring[0] / 60f, -1f, 1f);
        float shX = mx + diameter * (0.42f - 0.30f * leanF);
        fill.setShader(new RadialGradient(shX, my, diameter * 0.72f,
                new int[]{0x4D040A16, 0x1A040A16, 0x00040A16},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(mx, my, diameter / 2f, fill);
        fill.setShader(null);
        canvas.restore();
        oval.set(mx - diameter / 2f, my - diameter / 2f,
                mx + diameter / 2f, my + diameter / 2f);
        stroke.setColor(Ui.withAlpha(0xFFDFF2FF,
                (int) (70 + 90 * Math.abs(leanF))));
        stroke.setStrokeWidth(Math.max(1.6f, 2.6f * s));
        canvas.drawArc(oval, leanF >= 0 ? -58f : 122f, 116f, false, stroke);
        // faint orbital ellipse travelling WITH the moon (v2.20:
        // replaces the tilting horizon that made it look tabletop)
        canvas.save();
        canvas.translate(mx, my);
        canvas.rotate(DashMath.clamp(leanSpring[0], -60f, 60f) * 0.22f);
        stroke.setColor(0x409FD0FF);
        stroke.setStrokeWidth(Math.max(1.2f, 1.8f * s));
        oval.set(-diameter * 0.64f, -diameter * 0.21f,
                diameter * 0.64f, diameter * 0.21f);
        canvas.drawOval(oval, stroke);
        canvas.restore();
        canvas.restore();
        // effect-ring boundary + lean highlight travelling fast on it
        stroke.setStrokeCap(Paint.Cap.ROUND);
        oval.set(cx - ringR, ringCy - ringR, cx + ringR, ringCy + ringR);
        stroke.setColor(0x2E9FD0FF);
        stroke.setStrokeWidth(Math.max(1.2f, 1.6f * s));
        canvas.drawOval(oval, stroke);
        float hlStart = -90f + DashMath.clamp(leanSpring[0], -60f, 60f) * 3.0f - 42f;
        stroke.setColor(0xB39FD0FF);
        stroke.setStrokeWidth(Math.max(2f, 3.2f * s));
        canvas.drawArc(oval, hlStart, 84f, false, stroke);
        stroke.setColor(0x1F9FD0FF);
        stroke.setStrokeWidth(Math.max(5f, 8f * s));
        canvas.drawArc(oval, hlStart - 10f, 104f, false, stroke);
    }

    /** Heading ticks along the top inside of the moon ring + readout
     *  pill — integrated into the ring instead of a floating strip. */
    private void drawMoonHeading(Canvas canvas, float s, float cx, float cy,
                                 float r, int acc) {
        float ringR = r * 1.16f;
        if (headingDeg >= 0) {
            stroke.setStrokeCap(Paint.Cap.ROUND);
            int startDeg = (int) Math.ceil((headingDeg - 60) / 15.0) * 15;
            for (int ad = startDeg; ad <= headingDeg + 60; ad += 15) {
                float d = ad - headingDeg;
                float deg = ((ad % 360) + 360) % 360;
                boolean major = Math.round(deg) % 45 == 0;
                double a = Math.toRadians(-90f + d * 0.9f);
                float r1 = ringR - (major ? 16f : 10f) * s;
                float r2 = ringR - 4f * s;
                stroke.setColor(major ? 0xCCFFFFFF : 0x55FFFFFF);
                stroke.setStrokeWidth((major ? 2.2f : 1.4f) * s);
                canvas.drawLine(cx + r1 * (float) Math.cos(a),
                        cy + r1 * (float) Math.sin(a),
                        cx + r2 * (float) Math.cos(a),
                        cy + r2 * (float) Math.sin(a), stroke);
            }
            // v2.20: no heading pill here — it pressed on the arc top
            // and duplicated the right card's 航向 readout
        }
    }

    /** Pre-render the moon texture: glow margin, lit disc, maria,
     *  craters with rim light, terminator shadow, limb darkening. */
    private Bitmap renderMoonBitmap(int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        float c = size / 2f;
        float mr = size * 0.41f; // disc radius; rest is glow margin
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // edge glow
        p.setShader(new RadialGradient(c, c, size * 0.5f,
                new int[]{0x00000000, 0x2E9FD0FF, 0x149FD0FF, 0x00000000},
                new float[]{0f, 0.80f, 0.90f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, size * 0.5f, p);
        p.setShader(null);
        // lit disc, light from upper-left
        p.setShader(new RadialGradient(c - mr * 0.38f, c - mr * 0.38f, mr * 1.55f,
                new int[]{0xFFE9EDF1, 0xFFC3CDD6, 0xFF93A5B4, 0xFF6E8091},
                new float[]{0f, 0.45f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, mr, p);
        p.setShader(null);
        cv.save();
        Path clip = new Path();
        clip.addCircle(c, c, mr, Path.Direction.CW);
        cv.clipPath(clip);
        Random rnd = new Random(20261221L);
        // maria: large soft dark plains
        for (int i = 0; i < 26; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            double d = Math.sqrt(rnd.nextDouble()) * 0.78;
            float x = c + (float) (Math.cos(a) * d * mr);
            float y = c + (float) (Math.sin(a) * d * mr);
            float rx = mr * (0.07f + rnd.nextFloat() * 0.13f);
            float ry = rx * (0.55f + rnd.nextFloat() * 0.5f);
            // soft-edged maria via radial gradient (no hard ellipse rim)
            p.setShader(new RadialGradient(x, y, rx,
                    new int[]{Color.argb(12 + rnd.nextInt(16), 70, 88, 108),
                            0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            oval.set(x - rx, y - ry, x + rx, y + ry);
            cv.save();
            cv.rotate(rnd.nextFloat() * 180f, x, y);
            cv.drawOval(oval, p);
            cv.restore();
            p.setShader(null);
        }
        // craters: shadow bowl + bright rim offset toward the light
        for (int i = 0; i < 190; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            double d = Math.sqrt(rnd.nextDouble()) * 0.94;
            float x = c + (float) (Math.cos(a) * d * mr);
            float y = c + (float) (Math.sin(a) * d * mr);
            float cr = mr * (0.010f + (float) Math.pow(rnd.nextDouble(), 2.2) * 0.038f);
            p.setColor(Color.argb(12 + rnd.nextInt(20), 62, 78, 98));
            cv.drawCircle(x, y, cr, p);
            p.setColor(Color.argb(6 + rnd.nextInt(14), 255, 255, 255));
            cv.drawCircle(x - cr * 0.30f, y - cr * 0.30f, cr * 0.78f, p);
            p.setColor(Color.argb(14 + rnd.nextInt(22), 62, 78, 98));
            cv.drawCircle(x + cr * 0.16f, y + cr * 0.16f, cr * 0.55f, p);
        }
        // fine grain
        for (int i = 0; i < 900; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            double d = Math.sqrt(rnd.nextDouble()) * 0.98;
            float x = c + (float) (Math.cos(a) * d * mr);
            float y = c + (float) (Math.sin(a) * d * mr);
            p.setColor(rnd.nextBoolean()
                    ? Color.argb(14 + rnd.nextInt(26), 60, 76, 96)
                    : Color.argb(12 + rnd.nextInt(22), 255, 255, 255));
            cv.drawCircle(x, y, 1f + rnd.nextFloat() * mr * 0.008f, p);
        }
        // terminator: soft shadow sweeping in from the right limb
        p.setShader(new RadialGradient(c + mr * 0.95f, c, mr * 1.25f,
                new int[]{0x59040A16, 0x26040A16, 0x00040A16},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, mr, p);
        p.setShader(null);
        // limb darkening
        p.setShader(new RadialGradient(c, c, mr,
                new int[]{0x00000000, 0x00000000, 0x38040A16},
                new float[]{0f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, mr, p);
        p.setShader(null);
        cv.restore();
        // crisp rim light on the lit (upper-left) limb
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, mr * 0.006f));
        p.setColor(0x66FFFFFF);
        oval.set(c - mr, c - mr, c + mr, c + mr);
        cv.drawArc(oval, 140f, 130f, false, p);
        return bmp;
    }


    /** Centred pill with dark glass backing; returns pill width. */
    private float pillText(Canvas canvas, String str, float cx, float baselineY,
                           float s, int color, boolean bold) {
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        text.setTextSize(13.5f * s);
        float tw = text.measureText(str);
        float padX = 12f * s, ph = 24f * s;
        oval.set(cx - tw / 2f - padX, baselineY - ph + 6f * s,
                cx + tw / 2f + padX, baselineY + 6f * s);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xC20A1220);
        canvas.drawRoundRect(oval, ph / 2f, ph / 2f, fill);
        stroke.setColor(0x3DFFFFFF);
        stroke.setStrokeWidth(Math.max(1f, s));
        canvas.drawRoundRect(oval, ph / 2f, ph / 2f, stroke);
        text.setColor(color);
        canvas.drawText(str, cx, baselineY, text);
        return tw + padX * 2;
    }

    private void drawCompassStrip(Canvas canvas, int w, int h, float s,
                                  float cx, float bottomY) {
        if (headingDeg < 0 || navTopOpen) return;
        // v2.21: strip hugs the top edge (backing top 4s below the
        // safe-area top), clear of the arc-top tick label and the
        // corner clock/GPS pills. Moon style has no strip.
        float[] cl = DashMath.compassStripLayout(insetT, s);
        float y = cl[1];
        float pxPerDeg = 2.1f * s;
        // glass backing so labels read over particles
        oval.set(cx - cl[3], cl[0], cx + cl[3], cl[2]);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xB80A1220);
        canvas.drawRoundRect(oval, 14f * s, 14f * s, fill);
        stroke.setStrokeWidth(1.6f * s);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        int startDeg = (int) Math.ceil((headingDeg - 50) / 15.0) * 15;
        for (int ad = startDeg; ad <= headingDeg + 50; ad += 15) {
            float d = ad - headingDeg;
            float deg = ((ad % 360) + 360) % 360;
            float x = cx + d * pxPerDeg;
            if (x < insetL + 30f * s || x > w - insetR - 30f * s) continue;
            boolean major = Math.round(deg) % 45 == 0;
            stroke.setColor(major ? 0xCCFFFFFF : 0x55FFFFFF);
            canvas.drawLine(x, y, x, y + (major ? 10f : 6f) * s, stroke);
            if (major) {
                text.setTextSize(13f * s);
                text.setColor(0xDDFFFFFF);
                canvas.drawText(Util.compassZh(deg), x, y - 5f * s, text);
            }
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(accent());
        path.reset();
        path.moveTo(cx - 6f * s, y + 14f * s);
        path.lineTo(cx + 6f * s, y + 14f * s);
        path.lineTo(cx, y + 5f * s);
        path.close();
        canvas.drawPath(path, fill);
    }

    private void drawArc(Canvas canvas, float cx, float cy, float r,
                         float s, int acc) {
        boolean moon = style == DashMath.STYLE_MOON;
        boolean speed = style == DashMath.STYLE_SPEED;
        float link = speed ? intensity
                : DashMath.glowStrength(speedSpring[0], maxKmh);
        float strokeW = r * (0.105f + (speed ? 0.035f * intensity : 0f));
        float dispMax = (float) Util.kmhToDisplay(maxKmh, mph);
        float disp = (float) Util.kmhToDisplay(speedSpring[0], mph);
        float ratio = DashMath.clamp(disp / Math.max(1f, dispMax), 0f, 1f);
        // v2.7 original gauge arc (restored v2.9): 135deg start,
        // 270deg sweep, bottom gap — same in every style. Classic/
        // extreme add the outer tick ring, glow underlay, inside
        // ticks/labels and the wide battery arc; moon keeps its
        // dark track, outside ticks/labels and narrow battery arc.
        if (!moon) {
            float tr = r + strokeW * 1.45f;
            for (int i = 0; i < 72; i++) {
                double a = Math.toRadians(i * 5f);
                boolean major = i % 6 == 0;
                float ln = (major ? 9f : 5f) * s * (0.7f + 0.6f * link);
                stroke.setColor(Ui.withAlpha(acc,
                        (int) ((major ? 90 : 45) + 90 * link)));
                stroke.setStrokeWidth((major ? 2f : 1.3f) * s);
                canvas.drawLine(cx + (tr - ln) * (float) Math.cos(a),
                        cy + (tr - ln) * (float) Math.sin(a),
                        cx + tr * (float) Math.cos(a),
                        cy + tr * (float) Math.sin(a), stroke);
            }
        }
        oval.set(cx - r, cy - r, cx + r, cy + r);
        if (!moon && ratio > 0.002f) {
            stroke.setColor(Ui.withAlpha(acc, (int) (50 + 90 * link)));
            stroke.setStrokeWidth(strokeW * 1.9f);
            canvas.drawArc(oval, ARC_START, ARC_SWEEP * ratio, false, stroke);
        }
        stroke.setColor(moon ? 0x590A1220 : 0x2EFFFFFF);
        stroke.setStrokeWidth(strokeW);
        canvas.drawArc(oval, ARC_START, ARC_SWEEP, false, stroke);
        stroke.setColor(acc);
        if (ratio > 0.002f)
            canvas.drawArc(oval, ARC_START, ARC_SWEEP * ratio, false, stroke);
        int step = dispMax > 90 ? 10 : 5;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        for (int v = 0; v <= dispMax + 0.5f; v += step) {
            double a = Math.toRadians(ARC_START + ARC_SWEEP * v / dispMax);
            boolean major = v % (step * 2) == 0;
            float r1, r2;
            if (moon) {
                r1 = r + strokeW * 0.72f;
                r2 = r + strokeW * (major ? 1.30f : 1.05f);
            } else {
                r1 = r - strokeW * 0.75f;
                r2 = r - strokeW * (major ? 1.35f : 1.05f);
            }
            stroke.setColor(major ? 0xDDFFFFFF : 0x66FFFFFF);
            stroke.setStrokeWidth((major ? 2.4f : 1.5f) * s);
            canvas.drawLine(cx + r1 * (float) Math.cos(a),
                    cy + r1 * (float) Math.sin(a),
                    cx + r2 * (float) Math.cos(a),
                    cy + r2 * (float) Math.sin(a), stroke);
            if (major) {
                float rl;
                if (moon) {
                    boolean endpoint = v == 0 || v >= dispMax - 0.5f;
                    rl = endpoint ? r - strokeW * 2.2f
                            : r + strokeW * 2.05f;
                } else {
                    rl = r - strokeW * 2.45f;
                }
                text.setTextSize(13f * s);
                text.setColor(0xE6FFFFFF);
                canvas.drawText(String.valueOf(v),
                        cx + rl * (float) Math.cos(a),
                        cy + rl * (float) Math.sin(a) + 4.5f * s, text);
            }
        }
        drawArcMarker(canvas, cx, cy, r, s, avgKmh, 0xFF35B6FF);
        drawArcMarker(canvas, cx, cy, r, s, maxSpeedKmh, 0xFFFFB020);
        if (batteryPct >= 0) {
            float br = moon ? r * 0.90f : r + strokeW * 1.05f;
            float b0 = moon ? 58f : -60f, bsw = moon ? 64f : 120f;
            oval2.set(cx - br, cy - br, cx + br, cy + br);
            stroke.setStrokeWidth(strokeW * 0.34f);
            stroke.setColor(0x33FFFFFF);
            canvas.drawArc(oval2, b0, bsw, false, stroke);
            stroke.setColor(batteryPct <= 20 ? 0xFFFF5252
                    : charging ? 0xFF22E6A8 : 0xFF9FD0FF);
            canvas.drawArc(oval2, b0, bsw * batteryPct / 100f,
                    false, stroke);
        }
    }

    private void drawArcMarker(Canvas canvas, float cx, float cy, float r,
                               float s, double kmh, int color) {
        if (kmh <= 0.5) return;
        float ratio = DashMath.clamp((float) (kmh / Math.max(1f, maxKmh)), 0f, 1f);
        double a = Math.toRadians(ARC_START + ARC_SWEEP * ratio);
        float mr = r; // dot on the arc band, clear of battery ring
        float mx = cx + mr * (float) Math.cos(a);
        float my = cy + mr * (float) Math.sin(a);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xE60A1220);
        canvas.drawCircle(mx, my, 6.2f * s, fill);
        fill.setColor(color);
        canvas.drawCircle(mx, my, 4.2f * s, fill);
    }

    private void drawCentre(Canvas canvas, float cx, float cy, float r,
                            float s, float bottomY, int acc) {
        float disp = (float) Util.kmhToDisplay(speedSpring[0], mph);
        String numTxt = gpsReady || demo
                ? String.valueOf(speedDigit >= 0
                        ? Math.round(Util.kmhToDisplay(speedDigit, mph))
                        : Math.round(disp)) : "--";
        boolean speed = style == DashMath.STYLE_SPEED;
        // v2.3 big number; 极速 also grows with speed + elastic accel
        // pulse, skews harder, glows/chromatic-splits and jitters a
        // little as speed rises (all capped, parked = still)
        float size = DashMath.fittedNumberSize(r, style, numTxt.length());
        float jx = 0f, jy = 0f;
        if (speed) {
            // envelope-driven: after a light brake the number stays
            // big/skewed/jittery (afterglow), hard brake settles it
            size *= DashMath.speedNumberScale(speedSpring[0])
                    * (0.985f + 0.045f * intensity)
                    * (1f + 0.045f * pulseSpring[0]);
            float amp = DashMath.speedJitterAmp(speedSpring[0], accel, s)
                    * (0.45f + 0.75f * intensity);
            jx = amp * (float) Math.sin(jitterPhase * 2.3f);
            jy = amp * 0.7f * (float) Math.cos(jitterPhase * 3.1f);
        }
        num.setTextSize(size);
        num.setTextSkewX(speed ? Math.max(-0.36f,
                DashMath.speedSkew(speedSpring[0])
                        * (0.72f + 0.50f * intensity)) : 0f);
        float baseY = cy + r * 0.26f + jy;
        if (speed && speedSpring[0] > 4f) {
            float split = (1f + 3.2f * intensity) * s;
            num.setColor(Ui.withAlpha(0xFFFF3D2E, 90));
            canvas.drawText(numTxt, cx - split + jx, baseY, num);
            num.setColor(Ui.withAlpha(0xFFFFEC8A, 110));
            canvas.drawText(numTxt, cx + split + jx, baseY, num);
        }
        num.setColor(overspeed ? 0xFFFF5252 : 0xFFFFFFFF);
        if (speed) num.setShadowLayer((6f + 14f * intensity) * s,
                0f, 0f, Ui.withAlpha(acc, 200));
        canvas.drawText(numTxt, cx + jx, baseY, num);
        num.setShadowLayer(0f, 0f, 0f, 0);
        num.setTextSkewX(0f);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(16f * s);
        text.setColor(acc);
        String sub = Util.speedUnit(mph);
        if (speed)
            sub += " · " + DashMath.driveModeLabel(speedSpring[0], accel);
        // v2.20 centre stack: unit / line2 / legend keep fixed gaps
        // and clamp above the bottom strip, so Dock-shown compression
        // never presses them into each other or the 0/120 labels
        float legendY = Math.min(cy + r * 0.86f, bottomY - 24f * s);
        float line2Y = Math.min(cy + r * 0.66f, legendY - 16f * s);
        float subY = Math.min(cy + r * 0.47f, line2Y - 17f * s);
        canvas.drawText(sub, cx, subY, text);
        text.setTextSize(13.5f * s);
        text.setColor(0xD9FFFFFF);
        String line2 = null;
        if (speed) {
            line2 = DashMath.fmtAccelKmhS(accel);
        } else if (style == DashMath.STYLE_CLASSIC
                || style == DashMath.STYLE_MOON) {
            // v2.20: moon lean lives here under the unit instead of a
            // top pill pressing on the 60 tick / moon top; short form
            // so it stays readable between the 0/120 endpoint labels
            line2 = !leanValid ? "倾角 --"
                    : String.format(Locale.US, "倾角 %s%.0f°",
                            leanSpring[0] > 0.5f ? "右" : leanSpring[0] < -0.5f ? "左" : "",
                            Math.min(60f, Math.abs(leanSpring[0])));
        }
        if (line2 != null) {
            float lw = text.measureText(line2);
            if (lw > r * 0.85f) text.setTextSize(13.5f * s * r * 0.85f / lw);
            canvas.drawText(line2, cx, line2Y, text);
        }
        // avg/max marker legend (dots on the arc, words here)
        if (avgKmh > 0.5 || maxSpeedKmh > 0.5) {
            float ly = line2 != null ? legendY
                    : Math.min(cy + r * 0.78f, bottomY - 24f * s);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextSize(12.5f * s);
            text.setTextAlign(Paint.Align.LEFT);
            String leg1 = "均速", leg2 = "最高";
            float w1 = 14f * s + text.measureText(leg1);
            float w2 = 14f * s + text.measureText(leg2);
            float lx = cx - (w1 + 18f * s + w2) / 2f;
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(0xFF35B6FF);
            canvas.drawCircle(lx + 4f * s, ly - 4f * s, 4f * s, fill);
            text.setColor(0xD9FFFFFF);
            canvas.drawText(leg1, lx + 12f * s, ly, text);
            float lx2 = lx + w1 + 18f * s;
            fill.setColor(0xFFFFB020);
            canvas.drawCircle(lx2 + 4f * s, ly - 4f * s, 4f * s, fill);
            canvas.drawText(leg2, lx2 + 12f * s, ly, text);
            text.setTextAlign(Paint.Align.CENTER);
        }
    }


    // ================= v2.24 left data: tray lines =================
    /** One datum on its tray line (v2.24 user correction): NOT a
     *  line connecting modules — one whole line per datum, bent
     *  at the left then flat, the number sitting ON the flat run
     *  like on a tray. Bent tail gradient-fades, elbow node,
     *  progress fill + ticks along the flat, light pulse. */
    private void trayRow(Canvas canvas, float x, float top, float wdt,
                         float rowH, float s, String label, String value,
                         int acc, float frac, int row) {
        float link = style == DashMath.STYLE_SPEED ? intensity
                : DashMath.glowStrength(speedSpring[0], maxKmh) * 0.6f;
        float lineY = top + rowH - 7f * s;
        float[] g = DashMath.trayLinePoints(x, lineY, wdt, s);
        float baseA = 130f + 110f * link;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        // soft under-glow of the flat run
        stroke.setColor(Ui.withAlpha(acc, (int) (baseA * 0.18f)));
        stroke.setStrokeWidth(5f * s);
        canvas.drawLine(g[2], g[3], g[4], g[5], stroke);
        // bent tail: segmented gradient fade toward the tip
        int segs = 8;
        for (int i = 0; i < segs; i++) {
            float f0 = i / (float) segs, f1 = (i + 1) / (float) segs;
            stroke.setColor(Ui.withAlpha(acc,
                    (int) (baseA * DashMath.guideFadeAlpha(1f - f0))));
            stroke.setStrokeWidth(DashMath.guideFadeWidth(1f - f0, 2f * s));
            canvas.drawLine(g[0] + (g[2] - g[0]) * f0,
                    g[1] + (g[3] - g[1]) * f0,
                    g[0] + (g[2] - g[0]) * f1,
                    g[1] + (g[3] - g[1]) * f1, stroke);
        }
        // flat tray run (dim track) + progress fill riding it
        stroke.setColor(Ui.withAlpha(acc, (int) (baseA * 0.45f)));
        stroke.setStrokeWidth(2f * s);
        canvas.drawLine(g[2], g[3], g[4], g[5], stroke);
        float f = DashMath.clamp(frac, 0f, 1f);
        if (f > 0.01f) {
            stroke.setColor(Ui.withAlpha(acc, (int) Math.min(255f,
                    baseA + 30f)));
            stroke.setStrokeWidth(2.6f * s);
            canvas.drawLine(g[2], g[3],
                    g[2] + (g[4] - g[2]) * f, g[5], stroke);
        }
        // tick marks under the flat run (tech detail)
        stroke.setColor(Ui.withAlpha(acc, (int) (baseA * 0.7f)));
        stroke.setStrokeWidth(1.3f * s);
        for (int i = 1; i <= 3; i++) {
            float tx = g[2] + (g[4] - g[2]) * i / 4f;
            canvas.drawLine(tx, lineY + 2f * s, tx, lineY + 6f * s, stroke);
        }
        // elbow node (white core) + travelling pulse on the tray
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(acc);
        canvas.drawCircle(g[2], g[3], 3.4f * s, fill);
        fill.setColor(0xFFFFFFFF);
        canvas.drawCircle(g[2], g[3], 1.5f * s, fill);
        float ph = guidePhase + row * 0.17f;
        ph = ph - (float) Math.floor(ph);
        float px = g[2] + (g[4] - g[2]) * ph;
        float pa = (float) Math.sin(ph * Math.PI);
        if (pa > 0.05f) {
            fill.setColor(Ui.withAlpha(acc,
                    (int) (80f * pa * (0.4f + 0.6f * link))));
            canvas.drawCircle(px, lineY, 6f * s, fill);
            fill.setColor(Ui.withAlpha(0xFFFFFFFF, (int) (220f * pa)));
            canvas.drawCircle(px, lineY, 2.1f * s, fill);
        }
        // label + value sitting above the tray line
        float pad = 24f * s;
        float baseY = lineY - 9f * s;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(12.5f * s);
        text.setColor(0xFFB9CCDB);
        text.setShadowLayer(3f * s, 0f, 1f * s, 0xCC000000);
        canvas.drawText(label, x + pad, baseY, text);
        float labelW = text.measureText(label);
        float avail = Math.max(40f * s, wdt - pad - 6f * s - labelW - 8f * s);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        float vSize = 19f * s;
        text.setTextSize(vSize);
        float vw = text.measureText(value);
        if (vw > avail) {
            vSize = Math.max(12.5f * s, vSize * avail / vw);
            text.setTextSize(vSize);
        }
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(0xFFF2F7FA);
        canvas.drawText(value, x + wdt - 6f * s, baseY + 2f * s, text);
        text.setShadowLayer(0f, 0f, 0f, 0);
    }

    /** v2.24: left column, user-selected modules only, the whole
     *  group vertically centred; each datum on its tray line. */
    private void drawLeftData(Canvas canvas, float s, float[] lay, int acc) {
        float x = lay[DashMath.PL_DATA_L] - 30f * s; // tray tail room
        float wdt = lay[DashMath.PL_DATA_R] - x;
        float top = lay[DashMath.PL_DATA_T];
        float colH = lay[DashMath.PL_DATA_B] - top;
        String unit = Util.speedUnit(mph);
        // build visible rows from the selection mask
        String[][] all = {
            {"本次里程", Util.fmtKm(tripM)},
            {"平均速度", String.format(Locale.US, "%.0f %s",
                    Util.kmhToDisplay(avgKmh, mph), unit)},
            {"最高速度", String.format(Locale.US, "%.0f %s",
                    Util.kmhToDisplay(maxSpeedKmh, mph), unit)},
            {"航向", headingDeg < 0 ? "--" : String.format(Locale.CHINA,
                    "%s %.0f°", Util.compassZh(headingDeg), headingDeg)},
            {"海拔", String.format(Locale.US, "%.0f m", altitudeM)},
            {"G 值", String.format(Locale.US, "%.2f", gForce)}};
        float[] fracs = {DashMath.tripBarFrac(tripM),
                (float) (avgKmh / Math.max(1f, maxKmh)),
                (float) (maxSpeedKmh / Math.max(1f, maxKmh)),
                headingDeg < 0 ? 0f : headingDeg / 360f,
                DashMath.clamp(altitudeM / 1000f, 0f, 1f),
                DashMath.clamp(gForce / 1.2f, 0f, 1f)};
        int[] ids = {DashMath.MOD_TRIP, DashMath.MOD_AVG,
                DashMath.MOD_MAX, DashMath.MOD_HEAD, DashMath.MOD_ALT,
                DashMath.MOD_G};
        int n = DashMath.moduleCount(moduleMask, ids);
        float[] col = DashMath.centeredColumnLayout(colH, s, n);
        float headerH = col[0], pitch = col[2], rowH = col[3];
        float groupTop = top + col[5];
        float hx = x + 30f * s, hw = wdt - 30f * s;

        // header glass (clock / battery / style / GPS per selection)
        oval.set(hx, groupTop, hx + hw, groupTop + headerH);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0x8C0A1220);
        canvas.drawRoundRect(oval, 12f * s, 12f * s, fill);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0x1FFFFFFF);
        stroke.setStrokeWidth(Math.max(1f, s));
        canvas.drawRoundRect(oval, 12f * s, 12f * s, stroke);
        float pad = 13f * s;
        String styleTxt = DashMath.STYLE_NAMES[DashMath.clampStyle(style)];
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        float clockW;
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_CLOCK)) {
            text.setTextSize(19f * s);
            text.setColor(0xFFF2F7FA);
            canvas.drawText(clockText, hx + pad, groupTop + 24f * s, text);
            clockW = text.measureText(clockText);
        } else {
            text.setTextSize(15f * s);
            text.setColor(acc);
            canvas.drawText(styleTxt + "风格", hx + pad,
                    groupTop + 24f * s, text);
            clockW = text.measureText(styleTxt + "风格");
        }
        if (batteryPct >= 0
                && DashMath.moduleOn(moduleMask, DashMath.MOD_BATT)) {
            // v2.39 charging text is longer and used to overlap
            // the clock: fit into the space right of the clock,
            // shrink first, then abbreviate （电量 prefix drop)
            String bat = "电量 " + batteryPct + "%"
                    + (charging ? " · 充电中" : "");
            float avail = hw - pad * 2 - clockW - 10f * s;
            text.setTextSize(12.5f * s);
            float bw = text.measureText(bat);
            if (bw > avail && avail > 0) {
                float shrunk = Math.max(9.5f * s,
                        12.5f * s * avail / bw);
                text.setTextSize(shrunk);
                if (text.measureText(bat) > avail)
                    bat = batteryPct + "%"
                            + (charging ? " 充电中" : "");
                if (text.measureText(bat) > avail)
                    bat = batteryPct + "%"
                            + (charging ? "⚡" : "");
            }
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(batteryPct <= 20 ? 0xFFFF5252 : 0xFFD6E9FF);
            canvas.drawText(bat, hx + hw - pad, groupTop + 23f * s, text);
        }
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(12.5f * s);
        text.setColor(acc);
        canvas.drawText(styleTxt, hx + pad, groupTop + 44f * s, text);
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_GPS)) {
            float styleW = text.measureText(styleTxt);
            String shortGps = gpsText.replace("已定位 ", "")
                    .replace("定位弱 ", "弱 ");
            text.setTextSize(11.5f * s);
            float gpsAvail = hw - pad * 2 - styleW - 22f * s;
            float gw = text.measureText(shortGps);
            if (gw > gpsAvail && gw > 0)
                text.setTextSize(Math.max(9.5f * s,
                        11.5f * s * gpsAvail / gw));
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(0xD9FFFFFF);
            canvas.drawText(shortGps, hx + hw - pad,
                    groupTop + 44f * s, text);
            fill.setColor(gpsReady ? 0xFF22E6A8 : 0xFFFFB020);
            canvas.drawCircle(hx + hw - pad
                            - text.measureText(shortGps) - 9f * s,
                    groupTop + 40f * s, 4f * s, fill);
        }

        float y = top + col[1];
        int row = 0;
        for (int i = 0; i < ids.length; i++) {
            if (!DashMath.moduleOn(moduleMask, ids[i])) continue;
            float rowTop = y + pitch * row;
            trayRow(canvas, x, rowTop, wdt, rowH, s,
                    all[i][0], all[i][1], acc, fracs[i], row);
            if (ids[i] == DashMath.MOD_G) {
                // lean/accel dot gauge above the tray, left of value
                float gr = Math.min(12f * s, rowH * 0.28f);
                float gx = x + wdt - gr - 74f * s;
                float gy = rowTop + rowH * 0.40f;
                stroke.setColor(0x44FFFFFF);
                stroke.setStrokeWidth(1.4f * s);
                canvas.drawCircle(gx, gy, gr, stroke);
                canvas.drawLine(gx - gr, gy, gx + gr, gy, stroke);
                canvas.drawLine(gx, gy - gr, gx, gy + gr, stroke);
                float dotX = gx + DashMath.clamp(
                        leanSpring[0] / 60f, -1f, 1f) * gr * 0.8f;
                float dotY = gy + DashMath.clamp(
                        accel / 20f, -1f, 1f) * gr * 0.8f;
                fill.setColor(acc);
                canvas.drawCircle(dotX, dotY, 4.2f * s, fill);
            }
            row++;
        }
    }

    /** v2.23 right side, simplified per user: ONE baseline and
     *  only the speed curve moving on it (60 s window). No panel
     *  box, no lean/accel charts — big empty space above/below.
     *  Parked the curve rests exactly on the baseline. */
    private void drawSpeedBaseline(Canvas canvas, float s,
                                   float[] lay, int acc) {
        float x0 = lay[DashMath.PL_CURVE_L];
        float x1 = lay[DashMath.PL_CURVE_R];
        float top = lay[DashMath.PL_CURVE_T];
        float bot = lay[DashMath.PL_CURVE_B];
        // v2.26: baseline EXACTLY at the vertical centre (the
        // v2.24 formula put it below centre, so parked it read
        // off-centre); curve rises above, speed label just below
        float baseY = DashMath.speedBaselineCenterY(top, bot);
        float amp = Math.max(30f * s, (bot - top) * 0.42f);
        float maxV = Math.max(60f, maxKmh);
        // the baseline itself: theme-tinted, end ticks, soft glow
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setColor(Ui.withAlpha(acc, 60));
        stroke.setStrokeWidth(5f * s);
        canvas.drawLine(x0, baseY, x1, baseY, stroke);
        stroke.setColor(Ui.withAlpha(acc, 190));
        stroke.setStrokeWidth(1.8f * s);
        canvas.drawLine(x0, baseY, x1, baseY, stroke);
        stroke.setColor(Ui.withAlpha(acc, 120));
        stroke.setStrokeWidth(1.4f * s);
        canvas.drawLine(x0, baseY - 6f * s, x0, baseY + 6f * s, stroke);
        canvas.drawLine(x1, baseY - 6f * s, x1, baseY + 6f * s, stroke);
        for (int i = 1; i < 4; i++) {
            float tx = x0 + (x1 - x0) * i / 4f;
            canvas.drawLine(tx, baseY, tx, baseY + 5f * s, stroke);
        }
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(13f * s);
        text.setColor(acc);
        text.setShadowLayer(3f * s, 0f, 1f * s, 0xCC000000);
        canvas.drawText("速度 " + String.format(Locale.US, "%.0f %s",
                        Util.kmhToDisplay(speedSpring[0], mph),
                        Util.speedUnit(mph)),
                x1, baseY + 22f * s, text);
        text.setShadowLayer(0f, 0f, 0f, 0);
        int n = speedCurve.count();
        if (n < 2) return; // baseline alone until samples arrive
        path.reset();
        float lastX = x1, lastY = baseY;
        for (int i = 0; i < n; i++) {
            float fx = 1f - (n - 1 - i)
                    / (float) (speedCurve.capacity() - 1);
            float px = x0 + fx * (x1 - x0);
            float py = DashMath.speedBaselineY(
                    speedCurve.get(i), maxV, baseY, amp);
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            lastX = px; lastY = py;
        }
        // soft fill between curve and baseline
        Path area = new Path(path);
        area.lineTo(lastX, baseY);
        area.lineTo(x0 + (1f - (n - 1)
                / (float) (speedCurve.capacity() - 1)) * (x1 - x0), baseY);
        area.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(Ui.withAlpha(acc, 36));
        canvas.drawPath(area, fill);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setShadowLayer(6f * s, 0f, 0f, Ui.withAlpha(acc, 170));
        stroke.setColor(acc);
        stroke.setStrokeWidth(2.2f * s);
        canvas.drawPath(path, stroke);
        stroke.setShadowLayer(0f, 0f, 0f, 0);
        fill.setColor(0xFFFFFFFF);
        canvas.drawCircle(lastX, lastY, 3.4f * s, fill);
        fill.setColor(acc);
        canvas.drawCircle(lastX, lastY, 2.1f * s, fill);
    }

    /** Recording pill centred under the dial (the bottom bar is
     *  gone; this spot is free and clear of the legend). */
    private void drawRecPill(Canvas canvas, int h, float s, float cx) {
        if (recState == 0) return;
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(13f * s);
        float rw = text.measureText(recText);
        float py = h - insetB - 16f * s;
        oval.set(cx - rw / 2f - 22f * s, py - 17f * s,
                cx + rw / 2f + 14f * s, py + 9f * s);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xB30A1220);
        canvas.drawRoundRect(oval, 13f * s, 13f * s, fill);
        fill.setColor(recState == 1 ? 0xFFFF5252 : 0xFFFFB020);
        canvas.drawCircle(cx - rw / 2f - 8f * s, py - 4f * s, 5f * s, fill);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xEEFFFFFF);
        canvas.drawText(recText, cx - rw / 2f + 2f * s, py, text);
    }


}
