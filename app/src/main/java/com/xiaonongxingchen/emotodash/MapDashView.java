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
import android.view.View;

import java.util.Locale;
import java.util.Random;

/**
 * Map-page instrument cabin (v2.1 redesign): the pure dashboard's
 * embedded-data language in a glass cabin over the full-screen map.
 * Speed arc with avg/max markers + battery ring, compass strip, lean
 * horizon, G dot, and hairline data rows — no tile grid. All text is
 * measured and shrunk to fit, so nothing truncates at any size.
 */
public class MapDashView extends View {
    public int style = DashMath.STYLE_MOON;
    public float speedKmh, maxKmh = 120f, accelKmhS;
    public int speedDigit = -1; // v2.18 anti-flicker digit (km/h)
    public boolean mph, gpsReady, overspeed, leanValid;
    public float leanDeg, headingDeg = -1, altitudeM, gForce, maxG, maxLeanL, maxLeanR;
    public double tripM, odoM, avgKmh, maxSpeedKmh;
    public long elapsedMs, movingMs;
    public int batteryPct = -1;
    public boolean charging;
    public String clockText = "--:--", dateText = "", gpsText = "GPS 搜星中";
    public String addressText = "", weatherText = "", statusText = "";
    public int recState;
    public boolean spaceBg = true, asteroidBelt = true, tunnelRings = true;
    public int fxSens = Sensitivity.DEFAULT_FX; // v2.17
    public int moduleMask = DashMath.MODULE_ALL; // v2.24

    private float phase, wavePhase, intensity, brake;
    private float jitterPhase, pulse;
    private long lastNs;
    // mini forward-tunnel particles for 极速 style inside the cabin
    private static final int PMAX = 260;
    private final float[] pu = new float[PMAX];
    private final float[] pv = new float[PMAX], pphase = new float[PMAX];
    private final float[] pcos = new float[PMAX], psin = new float[PMAX];
    private final float[] lineBuf = new float[PMAX * 4];

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF(), oval2 = new RectF();
    private final Path path = new Path();
    private RadialGradient glowGrad;
    private float gradR = -1;
    private int gradStyle = -1;

    public MapDashView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        num.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        num.setTextAlign(Paint.Align.CENTER);
        Random r = new Random(99L);
        for (int i = 0; i < PMAX; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            pcos[i] = (float) Math.cos(ang);
            psin[i] = (float) Math.sin(ang);
            pu[i] = 0.02f + 0.98f * (float) Math.pow(r.nextFloat(), 0.78);
            pv[i] = 0.7f + r.nextFloat() * 1.1f;
            pphase[i] = r.nextFloat() * 6.283f;
        }
    }

    public void advance(long frameNs) {
        float dt = lastNs == 0 ? 0.016f : (frameNs - lastNs) / 1e9f;
        lastNs = frameNs;
        dt = DashMath.clamp(dt, 0.001f, 0.05f);
        phase += dt * (0.6f + speedKmh / 45f);
        jitterPhase += dt * (16f + speedKmh * 0.38f);
        float pulseT = style == DashMath.STYLE_SPEED
                ? DashMath.clamp(accelKmhS / 18f, 0f, 1f) : 0f;
        // v2.4 afterglow envelope, same law as the pure dashboard
        float pulseTau = pulseT > pulse ? 0.10f
                : DashMath.envelopeDecayTau(accelKmhS) * 0.55f
                        * Sensitivity.fxTauScale(fxSens);
        pulse += DashMath.smoothAlpha(dt, pulseTau) * (pulseT - pulse);
        float ti = DashMath.effectTarget(speedKmh, accelKmhS,
                Sensitivity.fxGain(fxSens));
        intensity = DashMath.envelopeStep(intensity, ti, accelKmhS, dt,
                Sensitivity.fxTauScale(fxSens));
        brake = DashMath.brakeEnvelopeStep(brake, accelKmhS, dt,
                Sensitivity.fxTauScale(fxSens));
        float flow = DashMath.particleFlow(speedKmh, intensity, brake,
                Sensitivity.fxGain(fxSens));
        float signed = flow * (1f - 1.75f * brake);
        wavePhase += dt * (0.10f + flow * 0.55f) * (1f - 1.45f * brake);
        if (style == DashMath.STYLE_SPEED) {
            for (int i = 0; i < PMAX; i++) {
                pu[i] += dt * signed * pv[i] * 0.42f;
                if (pu[i] > 1f) pu[i] -= 1f;
                else if (pu[i] < 0f) pu[i] += 1f;
            }
        }
    }

    private int accent() {
        if (overspeed) return 0xFFFF5252;
        if (style == DashMath.STYLE_SPEED) return brake > 0.35f ? 0xFFFF5252 : 0xFFFFC400;
        if (style == DashMath.STYLE_MOON) return 0xFF9FD0FF;
        return 0xFF22E6A8;
    }

    /** Draw text shrunk to fit maxW; returns drawn width. */
    private float fitText(Canvas cv, String str, float x, float y, float size,
                          float maxW, int color, boolean bold, Paint.Align align) {
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        text.setTextAlign(align);
        text.setTextSize(size);
        float tw = text.measureText(str);
        if (tw > maxW && tw > 0) {
            text.setTextSize(Math.max(size * 0.62f, size * maxW / tw));
            tw = text.measureText(str);
        }
        text.setColor(color);
        cv.drawText(str, x, y, text);
        return tw;
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float s = Math.min(h / 360f, w / 336f);
        float pad = 18f * s;
        float cx = w / 2f;
        int acc = accent();

        // near-opaque cabin backing (v2.5): satellite labels must not
        // bleed through and fight the readouts
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(Ui.day ? 0xF2EDF4F9 : 0xF20A1220);
        oval.set(0, 0, w, h);
        cv.drawRoundRect(oval, 24f * s, 24f * s, fill);
        float u = h / 360f;
        float cy = 156f * u;
        float r = Math.min(w * 0.34f, 82f * u);
        drawBackdrop(cv, w, h, s, cx, cy, r, acc);
        drawTopRow(cv, w, s, pad, acc);
        drawCompass(cv, w, s, pad, cx, acc);
        drawArc(cv, cx, cy, r, s, acc);
        drawCentre(cv, cx, cy, r, s, acc);

        float gridTop = cy + r + 16f * s;
        drawDataRows(cv, w, s, pad, gridTop, acc);
        drawBottomLines(cv, w, h, s, pad, acc);
    }

    private void drawBackdrop(Canvas cv, int w, int h, float s, float cx,
                              float cy, float r, int acc) {
        if (style == DashMath.STYLE_SPEED) {
            // forward tunnel inside the cabin: radial streaks from the
            // dial centre toward the viewer + expanding surge rings
            float maxR = (float) Math.hypot(w, h) * 0.52f;
            int col = brake > 0.35f ? 0xFFFF5252 : 0xFFFFC400;
            stroke.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; tunnelRings && i < 5; i++) {
                float age = wavePhase + i / 5f;
                age = age - (float) Math.floor(age);
                float rr = DashMath.tunnelProjection(age)[0] * maxR;
                if (rr < 4f) continue;
                float alpha = (float) Math.sin(age * Math.PI)
                        * (22f + 105f * intensity);
                stroke.setColor(Ui.withAlpha(col, (int) Math.min(170f, alpha)));
                stroke.setStrokeWidth((1.1f + 3.6f * age) * s);
                cv.drawCircle(cx, cy, rr, stroke);
            }
            int n = (int) (PMAX * (0.25f + 0.75f * intensity));
            int o = 0;
            for (int i = 0; i < n; i++) {
                float headR = DashMath.tunnelProjection(pu[i])[0] * maxR;
                float tailR = DashMath.tunnelProjection(
                        DashMath.tunnelTrailDepth(pu[i], intensity, pv[i]))[0] * maxR;
                lineBuf[o++] = cx + pcos[i] * tailR;
                lineBuf[o++] = cy + psin[i] * tailR;
                lineBuf[o++] = cx + pcos[i] * headR;
                lineBuf[o++] = cy + psin[i] * headR;
            }
            stroke.setStrokeWidth(Math.max(1.2f, 2.0f * s));
            stroke.setColor(Ui.withAlpha(col,
                    (int) (90 + 140 * intensity)));
            cv.drawLines(lineBuf, 0, o, stroke);
        } else if (style == DashMath.STYLE_MOON) {
            // confined moon: effect ring around the dial, moon/stars/
            // glow clipped inside it, dimmed for cabin readability
            float ringR = r * 1.24f;
            float mr = r * 0.82f;
            float[] mo = DashMath.moonOffset(leanDeg, 0f, leanValid);
            float mx = cx + mo[0] * w;
            float my = cy + mo[1] * h;
            float maxOff = Math.max(0f, ringR - mr);
            float offLen = (float) Math.hypot(mx - cx, my - cy);
            if (offLen > maxOff && offLen > 0.01f) {
                mx = cx + (mx - cx) * maxOff / offLen;
                my = cy + (my - cy) * maxOff / offLen;
            }
            float moonRoll = mo[2];
            cv.save();
            path.reset();
            path.addCircle(cx, cy, ringR, Path.Direction.CW);
            cv.clipPath(path);
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(new RadialGradient(cx, cy, ringR,
                    new int[]{0xFF0A1626, 0xFF050B16, 0xFF03060D},
                    new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, ringR, fill);
            fill.setShader(null);
            if (spaceBg) {
                // dimmed nebula wisps inside the cabin ring
                int[] nebCols = {0xFF2B5CFF, 0xFF7A3CFF, 0xFF12B5C9};
                Random nb = new Random(4242L);
                for (int i = 0; i < 7; i++) {
                    float nx2 = cx + (nb.nextFloat() - 0.5f) * ringR * 1.5f;
                    float ny2 = cy + (nb.nextFloat() - 0.5f) * ringR * 1.5f;
                    float nrad = ringR * (0.30f + nb.nextFloat() * 0.35f);
                    fill.setShader(new RadialGradient(nx2, ny2, nrad,
                            new int[]{Ui.withAlpha(
                                    nebCols[nb.nextInt(nebCols.length)], 34),
                                    0x00000000},
                            new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                    cv.drawCircle(nx2, ny2, nrad, fill);
                }
                fill.setShader(null);
                if (asteroidBelt) {
                    Random bt = new Random(1357L);
                    for (int i = 0; i < 46; i++) {
                        float bx = cx + (bt.nextFloat() - 0.5f) * ringR * 1.9f;
                        float by = cy - (bx - cx) * 0.23f
                                + (float) (bt.nextGaussian() * ringR * 0.10f);
                        fill.setColor(Color.argb(40 + bt.nextInt(80),
                                170, 190, 212));
                        cv.drawCircle(bx, by,
                                (0.7f + bt.nextFloat() * 1.8f) * s * 0.8f, fill);
                    }
                }
            }
            Random rnd = new Random(7L);
            float par = DashMath.starParallax(leanDeg, leanValid) * s * 0.9f;
            for (int i = 0; i < 70; i++) {
                double a = rnd.nextDouble() * Math.PI * 2;
                double d = Math.sqrt(rnd.nextDouble()) * 0.97;
                fill.setColor(Color.argb(50 + rnd.nextInt(110), 210, 228, 255));
                cv.drawCircle(cx + (float) (Math.cos(a) * d * ringR) + par,
                        cy + (float) (Math.sin(a) * d * ringR),
                        (0.7f + rnd.nextFloat() * 1.3f) * s * 0.8f, fill);
            }
            fill.setColor(0x149FD0FF);
            cv.drawCircle(mx, my, mr * 1.08f, fill);
            RadialGradient mg = new RadialGradient(mx - mr * 0.35f, my - mr * 0.35f,
                    mr * 1.5f, new int[]{0xE6E8EEF4, 0xD9B9C6D2, 0xC98FA3B5},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
            cv.save();
            cv.translate(mx, my);
            cv.rotate(moonRoll);
            cv.translate(-mx, -my);
            fill.setShader(mg);
            cv.drawCircle(mx, my, mr, fill);
            fill.setShader(null);
            Random cr = new Random(99L);
            for (int i = 0; i < 60; i++) {
                double a = cr.nextDouble() * Math.PI * 2;
                double d = Math.sqrt(cr.nextDouble()) * 0.92;
                float x = mx + (float) (Math.cos(a) * d * mr);
                float y = my + (float) (Math.sin(a) * d * mr);
                float crad = mr * (0.015f + (float) Math.pow(cr.nextDouble(), 2) * 0.06f);
                fill.setColor(Color.argb(14 + cr.nextInt(22), 62, 78, 98));
                cv.drawCircle(x, y, crad, fill);
                fill.setColor(Color.argb(10 + cr.nextInt(20), 255, 255, 255));
                cv.drawCircle(x - crad * 0.3f, y - crad * 0.3f, crad * 0.75f, fill);
            }
            cv.restore();
            RadialGradient sc = new RadialGradient(cx, cy, r * 1.1f,
                    new int[]{0x8C08101E, 0x4D08101E, 0x0008101E},
                    new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP);
            fill.setShader(sc);
            cv.drawCircle(cx, cy, r * 1.1f, fill);
            fill.setShader(null);
            fill.setColor(0x4008101E);
            cv.drawCircle(cx, cy, ringR, fill);
            cv.restore();
            // ring boundary + lean highlight
            stroke.setStrokeCap(Paint.Cap.ROUND);
            oval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
            stroke.setColor(0x2E9FD0FF);
            stroke.setStrokeWidth(Math.max(1.2f, 1.5f * s));
            cv.drawOval(oval, stroke);
            float hl = -90f + DashMath.clamp(leanDeg, -60f, 60f) * 3.0f - 42f;
            stroke.setColor(0xB39FD0FF);
            stroke.setStrokeWidth(Math.max(2f, 3f * s));
            cv.drawArc(oval, hl, 84f, false, stroke);
        }
        // soft accent glow behind arc
        if (gradStyle != style || Math.abs(gradR - r * 2.1f) > 2) {
            gradR = r * 2.1f; gradStyle = style;
            glowGrad = new RadialGradient(cx, cy, gradR,
                    new int[]{Ui.withAlpha(acc, 0x30), 0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(glowGrad);
        fill.setAlpha(200);
        cv.drawCircle(cx, cy, gradR, fill);
        fill.setShader(null);
        fill.setAlpha(255);
        if (style == DashMath.STYLE_SPEED) {
            fill.setColor(0x8C060503);
            cv.drawCircle(cx, cy, r * 0.98f, fill);
        }
    }

    private void drawTopRow(Canvas cv, int w, float s, float pad, int acc) {
        // clock + date left (never truncated: measured + shrunk)
        fitText(cv, clockText, pad, 30f * s, 22.5f * s, w * 0.34f,
                Ui.TEXT, true, Paint.Align.LEFT);
        fitText(cv, dateText, pad, 48f * s, 12.5f * s, w * 0.44f,
                Ui.SUB, true, Paint.Align.LEFT);
        // battery + GPS right
        String bat = batteryPct >= 0
                ? "电量 " + batteryPct + "%" + (charging ? " 充电中" : "") : "电量 --%";
        fitText(cv, bat, w - pad, 30f * s, 15f * s, w * 0.44f,
                batteryPct >= 0 && batteryPct <= 20 ? Ui.DANGER : Ui.TEXT,
                true, Paint.Align.RIGHT);
        // GPS dot + text
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(12.5f * s);
        float gw = Math.min(text.measureText(gpsText), w * 0.44f);
        fitText(cv, gpsText, w - pad, 48f * s, 12.5f * s, w * 0.44f,
                Ui.SUB, true, Paint.Align.RIGHT);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(gpsReady ? 0xFF22E6A8 : 0xFFFFB020);
        cv.drawCircle(w - pad - gw - 10f * s, 44f * s, 4f * s, fill);
    }

    private void drawCompass(Canvas cv, int w, float s, float pad, float cx, int acc) {
        String head = headingDeg < 0 ? "航向 --"
                : String.format(Locale.CHINA, "%s %.0f°",
                        Util.compassZh(headingDeg), headingDeg);
        fitText(cv, head, cx, 30f * s, 15f * s, 96f * s, acc, true,
                Paint.Align.CENTER);
        float y = 40f * s;
        stroke.setColor(0x26FFFFFF);
        stroke.setStrokeWidth(Math.max(1f, s));
        cv.drawLine(pad, 58f * s, w - pad, 58f * s, stroke);
        // moon: heading readout only — tick strip would collide with
        // the outer speed ring's 60 label
        if (headingDeg < 0 || style == DashMath.STYLE_MOON) return;
        // tick strip confined to the free centre column between the
        // date block (left) and GPS block (right) — never overlaps
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(11.5f * s);
        float dateW = text.measureText(dateText);
        float gpsW = text.measureText(gpsText) + 16f * s;
        float half = Math.min(58f * s, Math.min(
                cx - (pad + dateW) - 12f * s,
                (w - pad - gpsW) - cx - 12f * s));
        if (half < 18f * s) return;
        float pxPerDeg = half / 45f;
        int startDeg = (int) Math.ceil((headingDeg - 45) / 15.0) * 15;
        for (int ad = startDeg; ad <= headingDeg + 45; ad += 15) {
            float d = ad - headingDeg;
            float deg = ((ad % 360) + 360) % 360;
            float x = cx + d * pxPerDeg;
            boolean major = Math.round(deg) % 45 == 0;
            stroke.setColor(major ? 0xCCFFFFFF : 0x55FFFFFF);
            stroke.setStrokeWidth(1.4f * s);
            cv.drawLine(x, y, x, y + (major ? 8f : 5f) * s, stroke);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(acc);
        path.reset();
        path.moveTo(cx - 4.5f * s, y + 15f * s);
        path.lineTo(cx + 4.5f * s, y + 15f * s);
        path.lineTo(cx, y + 8f * s);
        path.close();
        cv.drawPath(path, fill);
    }

    private void drawArc(Canvas cv, float cx, float cy, float r, float s, int acc) {
        boolean moon = style == DashMath.STYLE_MOON;
        float strokeW = r * (0.11f + (style == DashMath.STYLE_SPEED
                ? 0.03f * intensity : 0f));
        float dispMax = (float) Util.kmhToDisplay(maxKmh, mph);
        float ratio = DashMath.clamp(
                (float) Util.kmhToDisplay(speedKmh, mph)
                        / Math.max(1f, dispMax), 0f, 1f);
        // v2.7 original gauge arc (restored v2.9): 135deg start,
        // 270deg sweep, bottom gap — same in every style. Moon keeps
        // its dark track + outside ticks/labels; classic/extreme use
        // the translucent track, glow underlay and inside ticks.
        oval.set(cx - r, cy - r, cx + r, cy + r);
        if (!moon && ratio > 0.002f) {
            stroke.setColor(Ui.withAlpha(acc, (int) (46 + 80 * intensity)));
            stroke.setStrokeWidth(strokeW * 1.9f);
            cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                    DashMath.GAUGE_SWEEP_DEG * ratio, false, stroke);
        }
        stroke.setColor(moon ? 0x590A1220 : 0x2EFFFFFF);
        stroke.setStrokeWidth(strokeW);
        cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                DashMath.GAUGE_SWEEP_DEG, false, stroke);
        stroke.setColor(acc);
        if (ratio > 0.002f)
            cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                    DashMath.GAUGE_SWEEP_DEG * ratio, false, stroke);
        int step = dispMax > 90 ? 10 : 5;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT);
        for (int v = 0; v <= dispMax + 0.5f; v += step) {
            double a = Math.toRadians(
                    DashMath.gaugeAngleAt(v / dispMax));
            boolean major = v % (step * 2) == 0;
            float r1, r2;
            if (moon) {
                r1 = r + strokeW * 0.72f;
                r2 = r + strokeW * (major ? 1.30f : 1.05f);
            } else {
                r1 = r - strokeW * 0.75f;
                r2 = r - strokeW * (major ? 1.35f : 1.05f);
            }
            stroke.setColor(major ? 0xAAFFFFFF : 0x55FFFFFF);
            stroke.setStrokeWidth((major ? 2f : 1.3f) * s);
            cv.drawLine(cx + r1 * (float) Math.cos(a),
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
                text.setTextSize(11f * s);
                text.setColor(0xCCFFFFFF);
                cv.drawText(String.valueOf(v),
                        cx + rl * (float) Math.cos(a),
                        cy + rl * (float) Math.sin(a) + 3.5f * s, text);
            }
        }
        marker(cv, cx, cy, r, s, avgKmh, 0xFF35B6FF);
        marker(cv, cx, cy, r, s, maxSpeedKmh, 0xFFFFB020);
        if (batteryPct >= 0) {
            float br = moon ? r * 0.90f : r + strokeW * 1.05f;
            float b0 = moon ? 58f : -60f, bsw = moon ? 64f : 120f;
            oval2.set(cx - br, cy - br, cx + br, cy + br);
            stroke.setStrokeWidth(strokeW * 0.32f);
            stroke.setColor(0x33FFFFFF);
            cv.drawArc(oval2, b0, bsw, false, stroke);
            stroke.setColor(batteryPct <= 20 ? 0xFFFF5252
                    : charging ? 0xFF22E6A8 : 0xFF9FD0FF);
            cv.drawArc(oval2, b0, bsw * batteryPct / 100f, false, stroke);
        }
    }

    private void marker(Canvas cv, float cx, float cy, float arcR,
                        float s, double kmh, int color) {
        if (kmh <= 0.5) return;
        float ratio = DashMath.clamp((float) (kmh / Math.max(1f, maxKmh)), 0f, 1f);
        double a = Math.toRadians(DashMath.gaugeAngleAt(ratio));
        // dot ON the arc band with a dark ring; no text label, so it
        // can never collide with a tick number (avg/max are in the
        // data rows below)
        float mx = cx + arcR * (float) Math.cos(a);
        float my = cy + arcR * (float) Math.sin(a);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xE60A1220);
        cv.drawCircle(mx, my, 6.2f * s, fill);
        fill.setColor(color);
        cv.drawCircle(mx, my, 4.2f * s, fill);
    }

    private void drawCentre(Canvas cv, float cx, float cy, float r, float s, int acc) {
        float disp = (float) Util.kmhToDisplay(speedKmh, mph);
        num.setColor(overspeed ? 0xFFFF5252 : Ui.TEXT);
        String numTxt = gpsReady ? String.valueOf(speedDigit >= 0
                ? Math.round(Util.kmhToDisplay(speedDigit, mph))
                : Math.round(disp)) : "--";
        boolean speed = style == DashMath.STYLE_SPEED;
        float size = DashMath.fittedNumberSize(r, style, numTxt.length());
        float jx = 0f, jy = 0f;
        if (speed) {
            size *= DashMath.speedNumberScale(speedKmh) * (1f + 0.045f * pulse);
            float amp = DashMath.speedJitterAmp(speedKmh, accelKmhS, s);
            jx = amp * (float) Math.sin(jitterPhase * 2.3f);
            jy = amp * 0.7f * (float) Math.cos(jitterPhase * 3.1f);
        }
        num.setTextSize(size);
        num.setTextSkewX(speed ? DashMath.speedSkew(speedKmh) : 0f);
        float baseY = cy + r * 0.24f + jy;
        if (speed && speedKmh > 4f) {
            float split = (1f + 3f * intensity) * s;
            num.setColor(Ui.withAlpha(0xFFFF3D2E, 90));
            cv.drawText(numTxt, cx - split + jx, baseY, num);
            num.setColor(Ui.withAlpha(0xFFFFEC8A, 110));
            cv.drawText(numTxt, cx + split + jx, baseY, num);
            num.setColor(overspeed ? 0xFFFF5252 : Ui.TEXT);
            num.setShadowLayer((5f + 12f * intensity) * s, 0f, 0f,
                    Ui.withAlpha(acc, 200));
        }
        cv.drawText(numTxt, cx + jx, baseY, num);
        num.setShadowLayer(0f, 0f, 0f, 0);
        num.setTextSkewX(0f);
        String sub = Util.speedUnit(mph);
        if (style == DashMath.STYLE_SPEED)
            sub += " · " + DashMath.driveModeLabel(speedKmh, accelKmhS);
        fitText(cv, sub, cx, cy + r * 0.45f, 14f * s, r * 1.6f, acc, true,
                Paint.Align.CENTER);
        // lean horizon: short, below the unit text, never crosses it
        float ly = cy + r * 0.58f, lw = r * 0.30f;
        if (leanValid) {
            double la = Math.toRadians(DashMath.clamp(leanDeg, -60f, 60f));
            stroke.setColor(Math.abs(leanDeg) > 35 ? Ui.WARN : Ui.ACCENT2);
            stroke.setStrokeWidth(Math.max(2f, 3f * s));
            cv.drawLine(cx - lw * (float) Math.cos(la), ly + lw * (float) Math.sin(la),
                    cx + lw * (float) Math.cos(la), ly - lw * (float) Math.sin(la), stroke);
        }
        // lean + G on ONE row under the horizon, clear of tick labels
        // and of the data-row hairline below
        String leanTxt = !leanValid ? "倾角 --"
                : String.format(Locale.US, "倾角 %s%.0f° · 最大 左%.0f° 右%.0f°",
                        leanDeg > 0.5f ? "右" : leanDeg < -0.5f ? "左" : "",
                        Math.min(60f, Math.abs(leanDeg)), maxLeanL, maxLeanR);
        String gTxt = String.format(Locale.US, "G %.2f/%.2f", gForce, maxG);
        float rowY = cy + r * 0.88f;
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(11.5f * s);
        float leanW = text.measureText(leanTxt);
        float gW = text.measureText(gTxt) + 26f * s;
        float total = leanW + 18f * s + gW;
        float maxTotal = r * 2.05f;
        float scale = total > maxTotal ? maxTotal / total : 1f;
        float x0 = cx - total * scale / 2f;
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0x960A1220);
        oval.set(x0 - 12f * s, rowY - 13f * s,
                x0 + total * scale + 12f * s, rowY + 6f * s);
        cv.drawRoundRect(oval, 12f * s, 12f * s, fill);
        fitText(cv, leanTxt, x0, rowY, 11.5f * s * scale, leanW * scale + 2,
                Ui.SUB, false, Paint.Align.LEFT);
        float gx = x0 + (leanW + 18f * s) * scale + 9f * s;
        float gr = 8f * s;
        stroke.setColor(0x44FFFFFF);
        stroke.setStrokeWidth(1.2f * s);
        cv.drawCircle(gx, rowY - 4f * s, gr, stroke);
        cv.drawLine(gx - gr, rowY - 4f * s, gx + gr, rowY - 4f * s, stroke);
        cv.drawLine(gx, rowY - 4f * s - gr, gx, rowY - 4f * s + gr, stroke);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(acc);
        cv.drawCircle(gx + DashMath.clamp(leanDeg / 60f, -1f, 1f) * gr * 0.8f,
                rowY - 4f * s + DashMath.clamp(accelKmhS / 20f, -1f, 1f) * gr * 0.8f,
                2.8f * s, fill);
        fitText(cv, gTxt, gx + 13f * s, rowY, 11.5f * s * scale,
                gW * scale, Ui.SUB, false, Paint.Align.LEFT);
    }

    /** v2.24 cabin data cells on tray lines (same language as
     *  pure/scatter): bent fading tail, flat run under the
     *  number. Module selection filters cells; the grid group
     *  centres vertically in its band. */
    private void drawDataRows(Canvas cv, int w, float s, float pad,
                              float top, int acc) {
        String unit = Util.speedUnit(mph);
        String[][] all = {
                {"本次里程", Util.fmtKm(tripM)},
                {"总里程", String.format(Locale.US, "%.1f km", odoM / 1000.0)},
                {"骑行时长", Util.fmtDuration(elapsedMs)},
                {"平均速度", String.format(Locale.US, "%.0f %s",
                        Util.kmhToDisplay(avgKmh, mph), unit)},
                {"最高速度", String.format(Locale.US, "%.0f %s",
                        Util.kmhToDisplay(maxSpeedKmh, mph), unit)},
                {"海拔", String.format(Locale.US, "%.0f m", altitudeM)}};
        int[] ids = {DashMath.MOD_TRIP, DashMath.MOD_TRIP,
                DashMath.MOD_TRIP, DashMath.MOD_AVG, DashMath.MOD_MAX,
                DashMath.MOD_ALT};
        java.util.List<String[]> cells = new java.util.ArrayList<>();
        for (int i = 0; i < all.length; i++)
            if (DashMath.moduleOn(moduleMask, ids[i])) cells.add(all[i]);
        if (cells.isEmpty()) return;
        float rowH = 42f * s;
        float colW = (w - pad * 2) / 3f;
        int rows = (cells.size() + 2) / 3;
        float y0 = top + Math.max(0f, (2 * rowH - rows * rowH) / 2f);
        for (int i = 0; i < cells.size(); i++) {
            int row = i / 3, col = i % 3;
            float x = pad + col * colW;
            float y = y0 + row * rowH;
            // tray line under the cell
            float lineY = y + rowH - 6f * s;
            float[] g = DashMath.trayLinePoints(
                    x + 2f * s, lineY, colW - 12f * s, s);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            int segs = 8;
            for (int k = 0; k < segs; k++) {
                float f0 = k / (float) segs, f1 = (k + 1) / (float) segs;
                stroke.setColor(Ui.withAlpha(acc,
                        (int) (190 * DashMath.guideFadeAlpha(1f - f0))));
                stroke.setStrokeWidth(
                        DashMath.guideFadeWidth(1f - f0, 1.8f * s));
                cv.drawLine(g[0] + (g[2] - g[0]) * f0,
                        g[1] + (g[3] - g[1]) * f0,
                        g[0] + (g[2] - g[0]) * f1,
                        g[1] + (g[3] - g[1]) * f1, stroke);
            }
            stroke.setColor(Ui.withAlpha(acc, 0x55));
            stroke.setStrokeWidth(4.5f * s);
            cv.drawLine(g[2], g[3], g[4], g[5], stroke);
            stroke.setColor(acc);
            stroke.setStrokeWidth(2f * s);
            cv.drawLine(g[2], g[3], g[4], g[5], stroke);
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(acc);
            cv.drawCircle(g[2], g[3], 3f * s, fill);
            fill.setColor(0xFFFFFFFF);
            cv.drawCircle(g[2], g[3], 1.3f * s, fill);
            fitText(cv, cells.get(i)[0], x + 24f * s, y + 13f * s,
                    11.5f * s, colW - 30f * s, Ui.SUB, true,
                    Paint.Align.LEFT);
            text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            float vSize = 17.5f * s;
            text.setTextSize(vSize);
            text.setTextAlign(Paint.Align.LEFT);
            String val = cells.get(i)[1];
            float vw = text.measureText(val);
            if (vw > colW - 30f * s)
                text.setTextSize(Math.max(11f * s,
                        vSize * (colW - 30f * s) / vw));
            text.setColor(Ui.TEXT);
            Paint.FontMetrics fm = text.getFontMetrics();
            float vBase = lineY - 5f * s - fm.descent;
            cv.drawText(val, x + 24f * s, vBase, text);
        }
    }

    private void drawBottomLines(Canvas cv, int w, int h, float s, float pad, int acc) {
        // one quiet status line: recording > address · weather
        String line;
        if (statusText != null && !statusText.isEmpty()) line = statusText;
        else if (!addressText.isEmpty() && weatherText != null && !weatherText.isEmpty())
            line = addressText + " · " + weatherText;
        else line = addressText;
        if (line == null || line.isEmpty()) return;
        float y = h - 20f * s;
        fitText(cv, line, pad, y, 12f * s, w - pad * 2 - 16f * s,
                recState != 0 ? Ui.DANGER : Ui.SUB, recState != 0,
                Paint.Align.LEFT);
        if (recState != 0) {
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(recState == 1 ? 0xFFFF5252 : 0xFFFFB020);
            cv.drawCircle(w - pad - 6f * s, y - 4f * s, 5f * s, fill);
        }
    }
}
