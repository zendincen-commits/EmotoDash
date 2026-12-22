package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;
import java.util.Set;

/**
 * Scattered layout: the instrument cabin's data dispersed around a
 * full-screen map (map centre = screen centre, self marker middle).
 * Tap the speed disc or the arc module to collect back into the cabin.
 *
 * v2.7 (user red-circled screenshots): only two essential modules —
 * a bigger, more transparent speed disc on the left and a vertical
 * arc data module at the right edge. Data capsules stagger inside a
 * ")" arc reference line (v2.9: middle bulging toward the edge,
 * opening facing screen centre, per the rider's hand-drawn arc);
 * the arc's fill/glow height is bound
 * to speed (surges up under acceleration, settles on braking via the
 * shared envelope, low breathing glow when parked). Secondary
 * modules （航向/时间/电量/地址 capsules) only draw in the full
 * visibility tier and can be long-press hidden individually; in the
 * minimal tier time + battery fold into the arc module instead.
 * No particle effects in this layout; arc sweep, dynamic number,
 * restrained tunnel rings and marker pulse stay.
 *
 * Modules fly from the cabin's position to their slots (animT 0 -> 1,
 * ~460 ms ease-out; reverse on collect) while data updates per frame.
 */
public class ScatterDashView extends View {
    // telemetry, copied from MapDashView each frame (single feed path)
    public int style = DashMath.STYLE_MOON;
    public float speedKmh, maxKmh = 120f, accelKmhS;
    public int speedDigit = -1; // v2.18 anti-flicker digit (km/h)
    public boolean mph, gpsReady, overspeed, leanValid;
    public float leanDeg, headingDeg = -1, altitudeM, gForce, maxG;
    public float maxLeanL, maxLeanR;
    public double tripM, odoM, avgKmh, maxSpeedKmh;
    public long elapsedMs;
    public int batteryPct = -1;
    public boolean charging;
    public String clockText = "--:--", dateText = "", gpsText = "GPS 搜星中";
    public String addressText = "", weatherText = "", statusText = "";
    public int recState;
    public boolean tunnelRings = true;
    public int fxSens = Sensitivity.DEFAULT_FX; // v2.17
    public int moduleMask = DashMath.MODULE_ALL; // v2.24

    /** 0 = inside the cabin, 1 = fully dispersed. Driven by activity. */
    public float animT;
    /** v2.7 visibility tier: minimal = speed disc + arc module only. */
    public boolean minimal = true;
    /** Long-press-hidden secondary module ids (MapLayoutState.MOD_*). */
    public Set<Integer> hiddenModules;
    public int safeL, safeR, safeT, safeB;
    /** Bottom px reserved for the dock; modules stay above it. */
    public int dockReservePx;
    /** Cabin centre x (px): modules fly out of / back into it. */
    public float cabinCx;
    /** v2.11: music page open over the right arc slot — skip the
     *  arc module so the music card owns that side. */
    public boolean musicOpen;
    /** v2.13 unified chrome geometry inputs (set by activity). */
    public float density = 2.2f, cabinW;
    public boolean gaodeMap = true;

    private float phase, wavePhase, intensity, brake, pulse, jitterPhase;
    private float arcFill = 0.04f;
    private float arcInsetT;   // 0 minimal (right edge), 1 full (clear of zoom col)
    private float chromeT;     // secondary-module fade 0 minimal, 1 full
    private long lastNs;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Path arcPath = new Path();
    private final Path fillPath = new Path();
    private final PathMeasure arcMeasure = new PathMeasure();
    private final float[] posTan = new float[4];
    private final RectF[] modules = new RectF[6];
    private final RectF[] arcItems = new RectF[8];
    private float unit = 2.6f;
    private float arcTop, arcBottom, arcRightBase, arcItemH;

    private static final int M_SPEED = 0, M_HEAD = 1, M_TIME = 2,
            M_BATT = 3, M_ARC = 4, M_ADDR = 5;

    public ScatterDashView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        num.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        num.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < modules.length; i++) modules[i] = new RectF();
        for (int i = 0; i < arcItems.length; i++) arcItems[i] = new RectF();
        setVisibility(GONE);
    }

    public void copyFrom(MapDashView m) {
        style = m.style; speedKmh = m.speedKmh; maxKmh = m.maxKmh;
        speedDigit = m.speedDigit;
        accelKmhS = m.accelKmhS; mph = m.mph; gpsReady = m.gpsReady;
        overspeed = m.overspeed; leanValid = m.leanValid;
        leanDeg = m.leanDeg; headingDeg = m.headingDeg;
        altitudeM = m.altitudeM; gForce = m.gForce; maxG = m.maxG;
        maxLeanL = m.maxLeanL; maxLeanR = m.maxLeanR;
        tripM = m.tripM; odoM = m.odoM; avgKmh = m.avgKmh;
        maxSpeedKmh = m.maxSpeedKmh; elapsedMs = m.elapsedMs;
        batteryPct = m.batteryPct; charging = m.charging;
        clockText = m.clockText; dateText = m.dateText;
        gpsText = m.gpsText; addressText = m.addressText;
        weatherText = m.weatherText; statusText = m.statusText;
        recState = m.recState; tunnelRings = m.tunnelRings; fxSens = m.fxSens;
        moduleMask = m.moduleMask;
    }

    public void advance(long frameNs) {
        float dt = lastNs == 0 ? 0.016f : (frameNs - lastNs) / 1e9f;
        lastNs = frameNs;
        dt = DashMath.clamp(dt, 0.001f, 0.05f);
        phase += dt * (0.6f + speedKmh / 45f);
        jitterPhase += dt * (16f + speedKmh * 0.38f);
        float pulseT = style == DashMath.STYLE_SPEED
                ? DashMath.clamp(accelKmhS / 18f, 0f, 1f) : 0f;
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
        wavePhase += dt * (0.10f + flow * 0.55f) * (1f - 1.45f * brake);
        // v2.7 arc fill: surges up under throttle, settles on braking
        arcFill = DashMath.arcFillStep(arcFill,
                DashMath.arcFillTarget(speedKmh, maxKmh, accelKmhS,
                        Sensitivity.fxGain(fxSens)),
                accelKmhS, dt, Sensitivity.fxTauScale(fxSens));
        float insetTarget = minimal ? 0f : 1f;
        arcInsetT += DashMath.smoothAlpha(dt, 0.22f)
                * (insetTarget - arcInsetT);
        chromeT += DashMath.smoothAlpha(dt, 0.18f)
                * (insetTarget - chromeT);
    }

    private int accent() {
        if (overspeed) return 0xFFFF5252;
        if (style == DashMath.STYLE_SPEED)
            return brake > 0.35f ? 0xFFFF5252 : 0xFFFFC400;
        if (style == DashMath.STYLE_MOON) return 0xFF9FD0FF;
        return 0xFF22E6A8;
    }

    /** v2.24 arc rows after module selection. Each row:
     *  {label, value, moduleBit}. 总里程/骑行时长 ride with
     *  本次里程's switch; 时间/电量 fold in only when minimal. */
    private String[][] arcRows(boolean min) {
        String unitTxt = Util.speedUnit(mph);
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        if (min) {
            if (DashMath.moduleOn(moduleMask, DashMath.MOD_CLOCK))
                rows.add(new String[]{"时间", clockText, ""});
            if (DashMath.moduleOn(moduleMask, DashMath.MOD_BATT))
                rows.add(new String[]{"电量", batteryPct >= 0
                        ? batteryPct + "%" + (charging ? " 充电" : "")
                        : "--%", ""});
        }
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_TRIP)) {
            rows.add(new String[]{"本次里程", Util.fmtKm(tripM), ""});
            rows.add(new String[]{"总里程",
                    String.format(Locale.US, "%.1f km", odoM / 1000.0), ""});
            rows.add(new String[]{"骑行时长",
                    Util.fmtDuration(elapsedMs), ""});
        }
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_AVG))
            rows.add(new String[]{"平均速度", String.format(Locale.US,
                    "%.0f %s", Util.kmhToDisplay(avgKmh, mph), unitTxt), ""});
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_MAX))
            rows.add(new String[]{"最高速度", String.format(Locale.US,
                    "%.0f %s", Util.kmhToDisplay(maxSpeedKmh, mph),
                    unitTxt), ""});
        if (DashMath.moduleOn(moduleMask, DashMath.MOD_ALT))
            rows.add(new String[]{"海拔",
                    String.format(Locale.US, "%.0f m", altitudeM), ""});
        if (rows.isEmpty())
            rows.add(new String[]{"本次里程", Util.fmtKm(tripM), ""});
        return rows.toArray(new String[0][]);
    }

    private int arcItemCount() { return arcRows(minimal).length; }

    /** Target (fully dispersed) rects; centre of the map stays clear.
     *  Right-edge geometry keeps a real margin inside the safe area —
     *  v2.6 screenshots showed 电量「星」/km/回到我 clipped at the
     *  edge, so nothing here may touch the screen border. */
    private void layoutModules(int w, int h) {
        float s = unit = Math.max(1.6f, h / 360f);
        // v2.13: single-source chrome geometry (DashMath) — control
        // column at the far right edge, arc module left of it with a
        // clear gap, top band / heading / follow / address all in
        // their own zones. Full and minimal geometries lerp with
        // chromeT so tier switches still slide smoothly.
        float ctlRight = w - safeR - 8f * density;
        DashMath.MapChrome full = DashMath.mapChromeLayout(w, h,
                safeL, safeT, safeR, safeB, density, true, false,
                gaodeMap, cabinW, ctlRight, arcRows(false).length);
        DashMath.MapChrome min = DashMath.mapChromeLayout(w, h,
                safeL, safeT, safeR, safeB, density, true, true,
                gaodeMap, cabinW, ctlRight, arcRows(true).length);
        float t = DashMath.clamp(chromeT, 0f, 1f);
        lerpRect(modules[M_SPEED], min.r[DashMath.CH_DISC],
                full.r[DashMath.CH_DISC], t);
        copyRect(modules[M_HEAD], full.r[DashMath.CH_HEADING]);
        copyRect(modules[M_TIME], full.r[DashMath.CH_TIME]);
        copyRect(modules[M_BATT], full.r[DashMath.CH_BATT]);
        copyRect(modules[M_ADDR], full.r[DashMath.CH_ADDRESS]);
        lerpRect(modules[M_ARC], min.r[DashMath.CH_ARC],
                full.r[DashMath.CH_ARC], t);
        arcTop = min.arcTop + (full.arcTop - min.arcTop) * t;
        arcBottom = min.arcBottom + (full.arcBottom - min.arcBottom) * t;
        arcItemH = min.arcItemH + (full.arcItemH - min.arcItemH) * t;
        arcRightBase = min.arcAnchorX
                + (full.arcAnchorX - min.arcAnchorX) * t;
        float itemW = full.arcItemW;
        float gap = full.arcGap;
        int n = arcItemCount();
        // item count differs per tier (8 minimal / 6 full): rows are
        // laid over the lerped arc span so the switch never jumps
        float rowH = (arcBottom - arcTop - (n - 1) * gap) / n;
        for (int i = 0; i < n; i++) {
            float tt = (i + 0.5f) / n;
            float itemRight = DashMath.arcCapsuleRight(
                    tt, arcRightBase, 12f * s, 26f * s);
            float itemTop = arcTop + i * (rowH + gap);
            arcItems[i].set(itemRight - itemW, itemTop,
                    itemRight, itemTop + rowH);
        }
        arcItemH = rowH;
    }

    private static void copyRect(RectF dst, float[] src) {
        dst.set(src[0], src[1], src[2], src[3]);
    }

    private static void lerpRect(RectF dst, float[] a, float[] b, float t) {
        dst.set(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t, a[3] + (b[3] - a[3]) * t);
    }

    /** True if a tap (view-local px) lands on an essential module
     *  (speed disc / arc module): tap collects back to the cabin. */
    public boolean hitModule(float x, float y) {
        if (getVisibility() != VISIBLE || animT < 0.7f) return false;
        if (getWidth() == 0 || getHeight() == 0) return false;
        layoutModules(getWidth(), getHeight());
        float grow = 8f * unit;
        for (int i : new int[]{M_SPEED, M_ARC}) {
            if (i == M_ARC && musicOpen) continue;
            RectF r = modules[i];
            if (x >= r.left - grow && x <= r.right + grow
                    && y >= r.top - grow && y <= r.bottom + grow)
                return true;
        }
        return false;
    }

    /** v2.11: point on the speed disc specifically (swipe-left
     *  there opens the music page). */
    public boolean hitSpeedDisc(float x, float y) {
        if (getVisibility() != VISIBLE || animT < 0.7f) return false;
        if (getWidth() == 0 || getHeight() == 0) return false;
        layoutModules(getWidth(), getHeight());
        float grow = 8f * unit;
        RectF r = modules[M_SPEED];
        return x >= r.left - grow && x <= r.right + grow
                && y >= r.top - grow && y <= r.bottom + grow;
    }

    /** v2.12: touches starting on the speed disc / arc module are
     *  consumed here so they never reach the Gaode map underneath
     *  (the activity dispatch still sees the stream first for
     *  tap / long-press / music-swipe handling). Blank map area
     *  returns false and the map pans as before. */
    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN)
            return hitModule(e.getX(), e.getY());
        return true;
    }

    /** Secondary module id under a point (for long-press hide), or 0.
     *  Only full-tier capsules that are actually drawn qualify. */
    public int moduleAt(float x, float y) {
        if (getVisibility() != VISIBLE || animT < 0.7f || minimal)
            return 0;
        if (getWidth() == 0 || getHeight() == 0) return 0;
        layoutModules(getWidth(), getHeight());
        int[][] map = {{M_HEAD, MapLayoutState.MOD_HEADING},
                {M_TIME, MapLayoutState.MOD_TIME},
                {M_BATT, MapLayoutState.MOD_BATTERY},
                {M_ADDR, MapLayoutState.MOD_ADDRESS}};
        float grow = 6f * unit;
        for (int[] pair : map) {
            if (hiddenModules != null && hiddenModules.contains(pair[1]))
                continue;
            RectF r = modules[pair[0]];
            if (x >= r.left - grow && x <= r.right + grow
                    && y >= r.top - grow && y <= r.bottom + grow)
                return pair[1];
        }
        return 0;
    }

    private boolean secondaryShown(int modId) {
        return chromeT > 0.02f
                && (hiddenModules == null || !hiddenModules.contains(modId));
    }

    private float fitText(Canvas cv, String str, float x, float y,
                          float size, float maxW, int color, boolean bold,
                          Paint.Align align) {
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        text.setTextAlign(align);
        text.setTextSize(size);
        float tw = text.measureText(str);
        if (tw > maxW && tw > 0) {
            // shrink hard enough that text NEVER spills past its
            // capsule (v2.6 航向/电量 truncation)
            text.setTextSize(Math.max(size * 0.45f, size * maxW / tw));
            tw = text.measureText(str);
        }
        text.setColor(color);
        text.setShadowLayer(2.2f * unit, 0f, 1.2f * unit, 0xB3000000);
        cv.drawText(str, x, y, text);
        text.setShadowLayer(0f, 0f, 0f, 0);
        return tw;
    }

    private int a(int color, float alpha01) {
        int base = (color >>> 24) & 0xFF;
        return Ui.withAlpha(color, (int) (base * DashMath.clamp(alpha01, 0f, 1f)));
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || animT <= 0.01f) return;
        layoutModules(w, h);
        float t = DashMath.clamp(animT, 0f, 1f);
        float e = 1f - (float) Math.pow(1f - t, 3); // easeOutCubic
        float originX = cabinCx > 0 ? cabinCx : w * 0.78f;
        for (int i = 0; i < modules.length; i++) {
            if (i == M_ARC && musicOpen) continue;
            if (i == M_HEAD && !secondaryShown(MapLayoutState.MOD_HEADING))
                continue;
            if (i == M_TIME && !secondaryShown(MapLayoutState.MOD_TIME))
                continue;
            if (i == M_BATT && !secondaryShown(MapLayoutState.MOD_BATTERY))
                continue;
            if (i == M_ADDR && !secondaryShown(MapLayoutState.MOD_ADDRESS))
                continue;
            float modAlpha = e;
            if (i != M_SPEED && i != M_ARC) modAlpha = e * chromeT;
            RectF target = modules[i];
            float tcx = target.centerX(), tcy = target.centerY();
            float ocy = DashMath.clamp(tcy, h * 0.18f, h * 0.82f);
            float cx = originX + (tcx - originX) * e;
            float cy = ocy + (tcy - ocy) * e;
            float scale = 0.25f + 0.75f * e;
            cv.save();
            cv.translate(cx, cy);
            cv.scale(scale, scale);
            cv.translate(-tcx, -tcy);
            drawModule(cv, i, target, modAlpha);
            cv.restore();
        }
    }

    /** Transparent glass (v2.7: noticeably see-through over satellite
     *  imagery; text carries its own shadow for readability). */
    private void glassRect(Canvas cv, RectF r, float radius, float alpha,
                           int acc) {
        float s = unit;
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(Ui.day ? 0xB3EDF4F9 : 0x8C0A1424, alpha));
        cv.drawRoundRect(r, radius, radius, fill);
        stroke.setColor(a(Ui.withAlpha(acc, 0x66), alpha));
        stroke.setStrokeWidth(Math.max(1f, 1.2f * s));
        cv.drawRoundRect(r, radius, radius, stroke);
    }

    /** v2.24 tray line under a module's numbers: bent fading
     *  tail at the left, flat run carrying the text, elbow node.
     *  Same language as the pure dashboard's left column. */
    private void trayLine(Canvas cv, RectF r, float alpha, int acc) {
        float s = unit;
        float lineY = r.bottom - 5f * s;
        float[] g = DashMath.trayLinePoints(
                r.left + 8f * s, lineY, r.width() - 16f * s, s);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        int segs = 8;
        for (int i = 0; i < segs; i++) {
            float f0 = i / (float) segs, f1 = (i + 1) / (float) segs;
            stroke.setColor(a(Ui.withAlpha(acc,
                    (int) (200 * DashMath.guideFadeAlpha(1f - f0))), alpha));
            stroke.setStrokeWidth(DashMath.guideFadeWidth(1f - f0, 2f * s));
            cv.drawLine(g[0] + (g[2] - g[0]) * f0,
                    g[1] + (g[3] - g[1]) * f0,
                    g[0] + (g[2] - g[0]) * f1,
                    g[1] + (g[3] - g[1]) * f1, stroke);
        }
        stroke.setColor(a(Ui.withAlpha(acc, 0x66), alpha));
        stroke.setStrokeWidth(5f * s);
        cv.drawLine(g[2], g[3], g[4], g[5], stroke);
        stroke.setColor(a(acc, alpha));
        stroke.setStrokeWidth(2.2f * s);
        cv.drawLine(g[2], g[3], g[4], g[5], stroke);
        for (int i = 1; i <= 3; i++) {
            float tx = g[2] + (g[4] - g[2]) * i / 4f;
            stroke.setColor(a(Ui.withAlpha(acc, 0xAA), alpha));
            stroke.setStrokeWidth(1.3f * s);
            cv.drawLine(tx, lineY + 2f * s, tx, lineY + 6f * s, stroke);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(acc, alpha));
        cv.drawCircle(g[2], g[3], 3.2f * s, fill);
        fill.setColor(a(0xFFFFFFFF, alpha));
        cv.drawCircle(g[2], g[3], 1.4f * s, fill);
    }

    private void drawModule(Canvas cv, int idx, RectF r, float alpha) {
        switch (idx) {
            case M_SPEED: drawSpeed(cv, r, alpha); break;
            case M_HEAD: drawHeading(cv, r, alpha); break;
            case M_TIME: drawTime(cv, r, alpha); break;
            case M_BATT: drawBattery(cv, r, alpha); break;
            case M_ARC: drawArcModule(cv, alpha); break;
            case M_ADDR: drawAddress(cv, r, alpha); break;
        }
    }

    private void drawSpeed(Canvas cv, RectF r, float alpha) {
        float s = unit;
        int acc = accent();
        // v2.14 fix: dial centre == glass-disc centre. It used to
        // sit 10s above the disc centre, so the arc/ticks and the
        // dark number scrim formed a second offset circle riding
        // on top of the disc (user screenshot: stray dark disc
        // upper-right of the speed disc).
        float cx = r.centerX(), cy = r.centerY();
        float dialR = r.width() / 2f - 9f * s;
        // restrained tunnel rings (no particles in scattered layout)
        if (tunnelRings && style != DashMath.STYLE_MOON) {
            for (int i = 0; i < 3; i++) {
                float age = wavePhase + i / 3f;
                age = age - (float) Math.floor(age);
                float rr = dialR * (0.95f + 0.38f * age);
                float al = (float) Math.sin(age * Math.PI)
                        * (26f + 70f * intensity) * alpha;
                stroke.setColor(Ui.withAlpha(acc, (int) Math.min(120f, al)));
                stroke.setStrokeWidth((1.1f + 2.4f * age) * s);
                cv.drawCircle(cx, cy, rr, stroke);
            }
        }
        // transparent glass disc
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(Ui.day ? 0xB3EDF4F9 : 0x8C0A1424, alpha));
        cv.drawCircle(cx, r.centerY(), r.width() / 2f, fill);
        stroke.setColor(a(Ui.withAlpha(acc, 0x66), alpha));
        stroke.setStrokeWidth(Math.max(1f, 1.2f * s));
        cv.drawCircle(cx, r.centerY(), r.width() / 2f, stroke);
        // v2.14: the moon-style offset crescent circles that used
        // to sit at (+18s,-24s)/(+32s,-32s) are gone — over a
        // satellite map the dark offset circle read as a stray
        // disc riding on the speed disc (user screenshot).
        // v2.7 original speed arc (restored v2.9): centred on the
        // disc, 135deg start / 270deg sweep, ticks inside
        float dispMax = (float) Util.kmhToDisplay(maxKmh, mph);
        float ratio = DashMath.clamp(
                (float) Util.kmhToDisplay(speedKmh, mph)
                        / Math.max(1f, dispMax), 0f, 1f);
        oval.set(cx - dialR, cy - dialR, cx + dialR, cy + dialR);
        if (ratio > 0.002f) {
            stroke.setStrokeWidth(13f * s);
            stroke.setColor(a(Ui.withAlpha(acc, 0x40), alpha));
            cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                    DashMath.GAUGE_SWEEP_DEG * ratio, false, stroke);
        }
        stroke.setStrokeWidth(7.5f * s);
        stroke.setColor(a(0x40FFFFFF, alpha));
        cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                DashMath.GAUGE_SWEEP_DEG, false, stroke);
        if (ratio > 0.002f) {
            stroke.setStrokeWidth(7.5f * s);
            stroke.setColor(a(acc, alpha));
            cv.drawArc(oval, DashMath.GAUGE_START_DEG,
                    DashMath.GAUGE_SWEEP_DEG * ratio, false, stroke);
        }
        int step = dispMax > 90 ? 20 : 10;
        for (int v = 0; v <= dispMax + 0.5f; v += step) {
            double ang = Math.toRadians(
                    DashMath.gaugeAngleAt(v / dispMax));
            float r1 = dialR - 8f * s, r2 = dialR - 15f * s;
            stroke.setColor(a(0x99FFFFFF, alpha));
            stroke.setStrokeWidth(1.6f * s);
            cv.drawLine(cx + r1 * (float) Math.cos(ang),
                    cy + r1 * (float) Math.sin(ang),
                    cx + r2 * (float) Math.cos(ang),
                    cy + r2 * (float) Math.sin(ang), stroke);
        }
        // soft scrim behind the number so satellite labels showing
        // through the transparent disc never fight the digits
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(Ui.day ? 0x59EDF4F9 : 0x59040A14, alpha));
        cv.drawCircle(cx, cy + 2f * s, dialR * 0.58f, fill);
        // heading small line above the number — minimal tier only;
        // in full tier the heading capsule already shows it (v2.7
        // screenshot had 东 80° twice)
        if (minimal) {
            String head = headingDeg < 0 ? "航向 --"
                    : String.format(Locale.CHINA, "%s %.0f°",
                            Util.compassZh(headingDeg), headingDeg);
            fitText(cv, head, cx, cy - 44f * s, 14.5f * s,
                    r.width() - 48f * s, a(acc, alpha), true,
                    Paint.Align.CENTER);
        }
        // big number (dynamic in 极速 style, same law as cabin)
        String numTxt = gpsReady
                ? String.valueOf(speedDigit >= 0
                        ? Math.round(Util.kmhToDisplay(speedDigit, mph))
                        : Math.round(Util.kmhToDisplay(speedKmh, mph)))
                : "--";
        boolean speed = style == DashMath.STYLE_SPEED;
        float size = 66f * s;
        if (numTxt.length() >= 3) size = 52f * s;
        float jx = 0f, jy = 0f;
        if (speed) {
            size *= DashMath.speedNumberScale(speedKmh) * (1f + 0.045f * pulse);
            float amp = DashMath.speedJitterAmp(speedKmh, accelKmhS, s);
            jx = amp * (float) Math.sin(jitterPhase * 2.3f);
            jy = amp * 0.7f * (float) Math.cos(jitterPhase * 3.1f);
        }
        num.setTextSize(size);
        num.setTextSkewX(speed ? DashMath.speedSkew(speedKmh) : 0f);
        num.setColor(a(overspeed ? 0xFFFF5252 : Ui.TEXT, alpha));
        // always shadowed: transparent disc over satellite imagery
        num.setShadowLayer((speed && speedKmh > 4f
                        ? 4f + 9f * intensity : 3.5f) * s, 0f, 1.5f * s,
                speed && speedKmh > 4f
                        ? Ui.withAlpha(acc, (int) (180 * alpha))
                        : Ui.withAlpha(0xFF000000, (int) (190 * alpha)));
        cv.drawText(numTxt, cx + jx, cy + 22f * s + jy, num);
        num.setShadowLayer(0f, 0f, 0f, 0);
        num.setTextSkewX(0f);
        String sub = Util.speedUnit(mph);
        if (speed) sub += " · " + DashMath.driveModeLabel(speedKmh, accelKmhS);
        fitText(cv, sub, cx, cy + 42f * s, 14.5f * s,
                r.width() - 36f * s, a(acc, alpha), true, Paint.Align.CENTER);
        // lean + G strip inside the disc chord
        String leanTxt = !leanValid ? "倾角 --"
                : String.format(Locale.US, "倾角 %s%.0f°",
                        leanDeg > 0.5f ? "右" : leanDeg < -0.5f ? "左" : "",
                        Math.min(60f, Math.abs(leanDeg)));
        String gTxt = String.format(Locale.US, "G %.2f/%.2f", gForce, maxG);
        fitText(cv, leanTxt + " · " + gTxt, cx, cy + 62f * s,
                12.5f * s, r.width() - 48f * s, a(Ui.SUB, alpha), true,
                Paint.Align.CENTER);
    }

    /** Right-edge vertical arc data module (v2.9): arc line outside
     *  the capsules against the right edge, ")" opening inward
     *  (middle bulging toward the edge); fill/glow climbs the line
     *  upward with speed. */
    private void drawArcModule(Canvas cv, float alpha) {
        float s = unit;
        int acc = accent();
        String[][] rows = arcRows(minimal);
        int n = rows.length;
        // arc reference line geometry (bottom -> top for fill measure).
        // v2.9: line OUTSIDE the capsules, ends anchored 38s inside
        // the margin, middle bowing right toward the edge — ")"
        // opening inward, as hand-drawn by the rider.
        float anchorX = arcRightBase;
        arcPath.reset();
        int segs = 40;
        for (int i = 0; i <= segs; i++) {
            float t = 1f - i / (float) segs; // 1 bottom -> 0 top
            float x = DashMath.verticalArcLineX(t, anchorX, 26f * s);
            float y = arcTop + t * (arcBottom - arcTop);
            if (i == 0) arcPath.moveTo(x, y); else arcPath.lineTo(x, y);
        }
        // soft filled band just inside the arc line, up to the fill
        // height; parked it keeps a clearly visible breathing floor
        float breathe = speedKmh < 1f
                ? 0.5f + 0.5f * (float) Math.sin(phase * 2.2f) : 0f;
        float fillLevel = DashMath.arcFillDisplayLevel(arcFill, breathe);
        float fillY = arcBottom - fillLevel * (arcBottom - arcTop);
        fillPath.reset();
        fillPath.moveTo(anchorX, arcBottom);
        for (int i = 1; i <= segs; i++) {
            float t = 1f - fillLevel * i / (float) segs;
            float x = DashMath.verticalArcLineX(t, anchorX, 26f * s);
            float y = arcTop + t * (arcBottom - arcTop);
            fillPath.lineTo(x, y);
        }
        float headT = 1f - fillLevel;
        fillPath.lineTo(DashMath.verticalArcLineX(headT, anchorX, 26f * s)
                - 14f * s, fillY);
        for (int i = segs; i >= 0; i--) {
            float t = 1f - fillLevel * i / (float) segs;
            float x = DashMath.verticalArcLineX(t, anchorX, 26f * s)
                    - 14f * s;
            float y = arcTop + t * (arcBottom - arcTop);
            fillPath.lineTo(x, y);
        }
        fillPath.close();
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, fillY, 0, arcBottom,
                a(Ui.withAlpha(acc, 0x66), alpha),
                a(Ui.withAlpha(acc, 0x1A), alpha), Shader.TileMode.CLAMP));
        cv.drawPath(fillPath, fill);
        fill.setShader(null);

        // track + ticks
        stroke.setColor(a(0x4DFFFFFF, alpha));
        stroke.setStrokeWidth(3.2f * s);
        cv.drawPath(arcPath, stroke);
        for (int i = 0; i <= 20; i++) {
            float t = i / 20f;
            float x = DashMath.verticalArcLineX(t, anchorX, 26f * s);
            float y = arcTop + t * (arcBottom - arcTop);
            boolean major = i % 5 == 0;
            stroke.setColor(a(major ? 0x99FFFFFF : 0x55FFFFFF, alpha));
            stroke.setStrokeWidth(1.4f * s);
            float len = (major ? 9f : 5f) * s;
            // ticks point outward, toward the edge (margin fits them)
            cv.drawLine(x + 2f * s, y, x + 2f * s + len, y, stroke);
        }
        // glowing fill segment along the arc, bottom -> fill height
        arcMeasure.setPath(arcPath, false);
        float len = arcMeasure.getLength();
        Path seg = new Path();
        if (arcMeasure.getSegment(0f, len * fillLevel, seg, true)) {
            stroke.setColor(a(acc, alpha));
            stroke.setStrokeWidth(5.5f * s);
            stroke.setShadowLayer((5f + 9f * intensity + 3f * breathe) * s,
                    0f, 0f, Ui.withAlpha(acc, (int) (200 * alpha)));
            cv.drawPath(seg, stroke);
            stroke.setShadowLayer(0f, 0f, 0f, 0);
            if (arcMeasure.getPosTan(len * fillLevel, posTan, null)) {
                fill.setColor(a(0xFFFFFFFF, alpha));
                cv.drawCircle(posTan[0], posTan[1], 4.2f * s, fill);
                fill.setColor(a(acc, alpha));
                cv.drawCircle(posTan[0], posTan[1], 2.6f * s, fill);
            }
        }

        // data capsules along the arc. Backing a touch deeper than
        // the other glass so labels （本次里程/骑行时长） stay readable
        // over satellite imagery while keeping the transparent feel.
        for (int i = 0; i < n; i++) {
            RectF r = arcItems[i];
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            // v2.24 tray style: faint backing only for map
            // readability, the tray line carries the numbers
            fill.setColor(a(Ui.day ? 0x99EDF4F9 : 0x730A1424, alpha));
            cv.drawRoundRect(r, 12f * s, 12f * s, fill);
            trayLine(cv, r, alpha, acc);
            float cy = r.centerY() - 3f * s;
            fitText(cv, rows[i][0], r.left + 14f * s, cy + 5f * s,
                    13.5f * s, 66f * s,
                    a(Ui.day ? Ui.SUB : 0xFFC9D9EA, alpha), true,
                    Paint.Align.LEFT);
            boolean danger = "电量".equals(rows[i][0])
                    && batteryPct >= 0 && batteryPct <= 20;
            fitText(cv, rows[i][1], r.right - 14f * s, cy + 6f * s,
                    17f * s, r.width() - 92f * s,
                    a(danger ? Ui.DANGER : Ui.TEXT, alpha), true,
                    Paint.Align.RIGHT);
        }
    }

    private void drawHeading(Canvas cv, RectF r, float alpha) {
        float s = unit;
        int acc = accent();
        glassRect(cv, r, 12f * s, alpha, acc);
        trayLine(cv, r, alpha, acc);
        String head = headingDeg < 0 ? "航向 --"
                : String.format(Locale.CHINA, "%s %.0f°",
                        Util.compassZh(headingDeg), headingDeg);
        float nx = r.left + 20f * s, ny = r.centerY();
        if (headingDeg >= 0) {
            double ang = Math.toRadians(headingDeg - 90);
            stroke.setColor(a(acc, alpha));
            stroke.setStrokeWidth(2.4f * s);
            cv.drawLine(nx, ny, nx + 10f * s * (float) Math.cos(ang),
                    ny + 10f * s * (float) Math.sin(ang), stroke);
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(acc, alpha));
        cv.drawCircle(nx, ny, 3f * s, fill);
        fitText(cv, head, r.left + 38f * s, r.centerY() + 5.5f * s,
                15.5f * s, r.width() - 48f * s, a(Ui.TEXT, alpha), true,
                Paint.Align.LEFT);
    }

    private void drawTime(Canvas cv, RectF r, float alpha) {
        float s = unit;
        glassRect(cv, r, 12f * s, alpha, accent());
        trayLine(cv, r, alpha, accent());
        fitText(cv, clockText, r.left + r.width() * 0.30f, r.centerY() + 7.5f * s,
                21f * s, r.width() * 0.52f, a(Ui.TEXT, alpha), true, Paint.Align.CENTER);
        fitText(cv, dateText, r.left + r.width() * 0.76f, r.centerY() + 5f * s,
                13f * s, r.width() * 0.44f, a(Ui.SUB, alpha), true, Paint.Align.CENTER);
    }

    private void drawBattery(Canvas cv, RectF r, float alpha) {
        float s = unit;
        glassRect(cv, r, 12f * s, alpha, accent());
        trayLine(cv, r, alpha, accent());
        String bat = batteryPct >= 0
                ? "电量 " + batteryPct + "%" + (charging ? " 充电中" : "")
                : "电量 --%";
        fitText(cv, bat, r.left + 14f * s, r.centerY() + 5.5f * s,
                15f * s, r.width() * 0.38f,
                a(batteryPct >= 0 && batteryPct <= 20 ? Ui.DANGER : Ui.TEXT,
                        alpha),
                true, Paint.Align.LEFT);
        float gw = fitText(cv, gpsText, r.right - 14f * s,
                r.centerY() + 5f * s, 12.5f * s, r.width() * 0.56f, a(Ui.SUB, alpha),
                true, Paint.Align.RIGHT);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(a(gpsReady ? 0xFF22E6A8 : 0xFFFFB020, alpha));
        cv.drawCircle(r.right - 14f * s - gw - 9f * s, r.centerY(),
                3.6f * s, fill);
    }

    private void drawAddress(Canvas cv, RectF r, float alpha) {
        float s = unit;
        String line;
        if (statusText != null && !statusText.isEmpty()) line = statusText;
        else if (!addressText.isEmpty()
                && weatherText != null && !weatherText.isEmpty())
            line = addressText + " · " + weatherText;
        else line = addressText;
        if (line == null || line.isEmpty()) return;
        glassRect(cv, r, r.height() / 2f, alpha, accent());
        fitText(cv, line, r.centerX(), r.centerY() + 5f * s,
                13f * s, r.width() - 36f * s,
                a(recState != 0 ? Ui.DANGER : Ui.SUB, alpha),
                recState != 0, Paint.Align.CENTER);
        if (recState != 0) {
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(null);
            fill.setColor(a(recState == 1 ? 0xFFFF5252 : 0xFFFFB020, alpha));
            cv.drawCircle(r.right - 16f * s, r.centerY(), 4.5f * s, fill);
        }
    }
}
