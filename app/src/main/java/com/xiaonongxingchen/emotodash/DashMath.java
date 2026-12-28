package com.xiaonongxingchen.emotodash;

/** Pure animation/binding math for the pure dashboard (v2.1 forward particle tunnel). No Android
 *  deps, desktop-testable (tests/DashMathTest.java). All effects are bound
 *  to real parameters (speed, acceleration, lean, pitch), not free loops. */
public final class DashMath {
    private DashMath() {}

    public static final int STYLE_MOON = 0, STYLE_SPEED = 1, STYLE_CLASSIC = 2;
    public static final String[] STYLE_NAMES = {"月球", "极速", "经典"};
    public static final String[] STYLE_SUBS = {
            "外太空陨石带+流星，月亮随倾角摆动",
            "朝前粒子隧道，减速余韵缓慢退",
            "隧道光圈扩散，呼吸光随速度"};
    public static int clampStyle(int s) { return Math.max(0, Math.min(2, s)); }
    public static int clampMode(int m) { return Math.max(0, Math.min(1, m)); } // 0 map 1 pure

    // ================= v2.29 map module transparency =================
    /** Map module-box transparency 0..100 (Settings -> 地图
     *  「模块透明度」): 0 = the original solid boxes, 100 = box
     *  backgrounds fully gone. Default 45: every box background
     *  drops to 55% of its original alpha (opaque green buttons
     *  255 -> 140, glass buttons ~245 -> ~135, top capsules
     *  140 -> 77, arc capsules 115 -> 63, cabin backing
     *  242 -> 133) — clearly fainter over the map, still enough
     *  backing for the (unchanged) text to read against. */
    public static final int MODULE_TRANSPARENCY_DEFAULT = 45;
    public static int clampModuleTransparency(int v) {
        return Math.max(0, Math.min(100, v));
    }
    /** Fraction of a box background's original alpha that remains
     *  at this transparency: 1 at 0, 0 at 100, monotonic. */
    public static float moduleBoxAlphaFactor(int transparency) {
        return (100 - clampModuleTransparency(transparency)) / 100f;
    }
    /** Box-background alpha for a colour whose original alpha is
     *  baseAlpha (0..255), scaled by the transparency setting. */
    public static int moduleBoxAlpha(int baseAlpha, int transparency) {
        int base = Math.max(0, Math.min(255, baseAlpha));
        return Math.round(base * moduleBoxAlphaFactor(transparency));
    }
    /** Text/icon alpha never follows the transparency setting:
     *  only box backgrounds fade, readouts stay fully opaque
     *  (entry/exit animation fades are applied separately). */
    public static int moduleTextAlpha(int transparency) {
        return 255;
    }

    public static float clamp(float v, float lo, float hi) {
        if (Float.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    /** One spring step (semi-implicit Euler). state={pos,vel}; target,
     *  stiffness k, damping ratio zeta (~0.85 slight overshoot, 1 critical). */
    public static void spring(float[] state, float target, float k, float zeta, float dt) {
        dt = clamp(dt, 0f, 0.05f);
        float c = 2f * zeta * (float) Math.sqrt(Math.max(1f, k));
        float accel = k * (target - state[0]) - c * state[1];
        state[1] += accel * dt;
        state[0] += state[1] * dt;
    }

    /** Exponential smoothing factor for a time constant, frame-rate safe. */
    public static float smoothAlpha(float dt, float tauSec) {
        if (dt <= 0) return 0f;
        return 1f - (float) Math.exp(-dt / Math.max(0.01f, tauSec));
    }

    /** Acceleration in km/h per second from speed samples, smoothed.
     *  Returns new smoothed accel; dt<=0 or huge gaps keep previous. */
    public static float accelStep(float prevAccel, float prevSpeedKmh,
                                  float speedKmh, float dtSec) {
        return accelStep(prevAccel, prevSpeedKmh, speedKmh, dtSec, 0.35f);
    }

    /** v2.17: caller-chosen smoothing tau (speed sensitivity). */
    public static float accelStep(float prevAccel, float prevSpeedKmh,
                                  float speedKmh, float dtSec, float tauSec) {
        if (dtSec < 0.005f || dtSec > 2f) return prevAccel;
        float raw = (speedKmh - prevSpeedKmh) / dtSec;
        raw = clamp(raw, -45f, 45f); // e-moto plausible envelope
        float a = smoothAlpha(dtSec, Math.max(0.02f, tauSec));
        return prevAccel + a * (raw - prevAccel);
    }

    /** Particle intensity 0..1: mostly acceleration, some speed.
     *  Cruise at 60 -> ~0.25; hard accel +18 km/h/s -> ~1; braking -> low. */
    public static float particleIntensity(float speedKmh, float accelKmhS) {
        // v2.18 e-moto scale: gentle throttle already answers
        float byAccel = SpeedFusion.accelTarget(accelKmhS);
        float bySpeed = clamp(speedKmh / 110f, 0f, 1f) * 0.35f;
        return clamp(byAccel * 0.85f + bySpeed - brakeIntensity(accelKmhS) * 0.18f, 0f, 1f);
    }

    /** Braking strength 0..1, e-moto scale (v2.18): any sustained
     *  slowdown past ~0.8 km/h/s tints, -2 light brake visible,
     *  -8 strong, -15 full. The old law (nothing before -5, full
     *  at -19) never triggered on a city e-moto. */
    public static float brakeIntensity(float accelKmhS) {
        return SpeedFusion.brakeTarget(accelKmhS, 99f);
    }

    /** v2.71: brake-sensitivity slider driven. */
    public static float brakeIntensity(float accelKmhS, int brakeSens) {
        return SpeedFusion.brakeTarget(accelKmhS, 99f, brakeSens);
    }

    /** v2.72: speed-gated — brake animation must not fire
     *  parked / crawling (views previously passed no speed,
     *  so the gate inside brakeTarget never applied). */
    public static float brakeIntensity(float accelKmhS, float speedKmh,
                                       int brakeSens) {
        return SpeedFusion.brakeTarget(accelKmhS, speedKmh, brakeSens);
    }

    /** v2.72 display-speed step: light smoothing plus a
     *  plausible slew-rate limit (rise 20 km/h/s, fall
     *  30 km/h/s — beyond e-moto accel/brake). Whatever the
     *  source does (GPS confirmation, reacquire), the shown
     *  number ramps instead of jumping 0 -> current speed;
     *  normal riding accel is below the cap, unaffected. */
    public static float displayStep(float prevKmh, float targetKmh,
                                    float dtSec, float tauSec) {
        float prev = clamp(finiteOr(prevKmh, 0f), 0f, 220f);
        float tgt = clamp(finiteOr(targetKmh, 0f), 0f, 220f);
        float dt = clamp(finiteOr(dtSec, 1f / 60f), 0.001f, 0.1f);
        if (tgt == 0f && prev < 0.6f) return 0f;
        float next = prev + smoothAlpha(dt, Math.max(0.01f, tauSec))
                * (tgt - prev);
        float maxRise = 20f * dt, maxFall = 30f * dt;
        if (next - prev > maxRise) next = prev + maxRise;
        if (prev - next > maxFall) next = prev - maxFall;
        if (Math.abs(tgt - next) < 0.05f) next = tgt;
        return clamp(next, 0f, 220f);
    }

    // ================= v2.4 effect envelope (braking afterglow) =================
    /** Effect target intensity: acceleration + speed, with a small idle
     *  floor so particles drift slowly even parked. Braking does NOT
     *  subtract here — the envelope decay below handles the afterglow. */
    public static float effectTarget(float speedKmh, float accelKmhS) {
        return effectTarget(speedKmh, accelKmhS, 1f);
    }

    /** v2.17: gain > 1 reaches full intensity at lower acceleration
     *  (effect sensitivity); ceiling and idle floor unchanged. */
    public static float effectTarget(float speedKmh, float accelKmhS,
                                     float gain) {
        return effectTarget(speedKmh, accelKmhS, gain,
                Sensitivity.DEFAULT_ACCEL_FX);
    }

    /** v2.71: accel-sensitivity slider driven threshold/full. */
    public static float effectTarget(float speedKmh, float accelKmhS,
                                     float gain, int accelSens) {
        float g = clamp(finiteOr(gain, 1f), 0.2f, 4f);
        float byAccel = SpeedFusion.accelTarget(accelKmhS * g, accelSens);
        float bySpeed = clamp(speedKmh / 110f, 0f, 1f) * 0.35f;
        return clamp(0.055f + byAccel * 0.85f + bySpeed, 0f, 1f);
    }

    /** Decay time constant (s) for the effect envelope while braking.
     *  Light brake (decel ~3 km/h/s) -> tau ~3.1 s, the effect barely
     *  fades and surges straight back on re-acceleration; hard brake
     *  (decel >= 20) -> tau 0.45 s, fast but still smooth, never a cut. */
    public static float envelopeDecayTau(float accelKmhS) {
        float decel = Math.max(0f, -accelKmhS);
        return clamp(3.2f * (float) Math.exp(-decel / 5f), 0.35f, 3.2f);
    }

    /** One envelope step: fast attack when the target rises, decay tau
     *  governed by how hard the rider is braking. */
    public static float envelopeStep(float current, float target,
                                     float accelKmhS, float dtSec) {
        return envelopeStep(current, target, accelKmhS, dtSec, 1f);
    }

    /** v2.17: tauScale < 1 = faster attack AND faster braking decay
     *  (light-brake afterglow still proportionally longer than
     *  hard-brake decay; only the clock speeds up). */
    public static float envelopeStep(float current, float target,
                                     float accelKmhS, float dtSec,
                                     float tauScale) {
        float cur = clamp(finiteOr(current, 0f), 0f, 1f);
        float tgt = clamp(finiteOr(target, 0f), 0f, 1f);
        float scale = clamp(finiteOr(tauScale, 1f), 0.1f, 4f);
        float tau = (tgt > cur ? 0.13f : envelopeDecayTau(accelKmhS)) * scale;
        return cur + smoothAlpha(dtSec, tau) * (tgt - cur);
    }

    /** Red braking tint envelope: quick to appear, lingers while the
     *  afterglow fades (light brake keeps a faint warm tint). */
    public static float brakeEnvelopeStep(float current, float accelKmhS,
                                          float dtSec) {
        return brakeEnvelopeStep(current, accelKmhS, dtSec, 1f);
    }

    public static float brakeEnvelopeStep(float current, float accelKmhS,
                                          float dtSec, float tauScale) {
        return brakeEnvelopeStep(current, accelKmhS, dtSec, tauScale,
                Sensitivity.DEFAULT_BRAKE_FX);
    }

    /** v2.71: fast attack (brake tint lands with the lever),
     *  gradual decay — afterglow fades over ~0.5-2.2 s tau,
     *  never cuts when the decel signal flickers. */
    public static float brakeEnvelopeStep(float current, float accelKmhS,
                                          float dtSec, float tauScale,
                                          int brakeSens) {
        return brakeEnvelopeStep(current, accelKmhS, 99f, dtSec,
                tauScale, brakeSens);
    }

    /** v2.72: speed-gated brake envelope (see brakeIntensity). */
    public static float brakeEnvelopeStep(float current, float accelKmhS,
                                          float speedKmh, float dtSec,
                                          float tauScale, int brakeSens) {
        float cur = clamp(finiteOr(current, 0f), 0f, 1f);
        float tgt = brakeIntensity(accelKmhS, speedKmh, brakeSens);
        float scale = clamp(finiteOr(tauScale, 1f), 0.1f, 4f);
        float tau = (tgt > cur ? 0.06f
                : clamp(envelopeDecayTau(accelKmhS) * 0.7f, 0.5f, 2.2f)) * scale;
        return cur + smoothAlpha(dtSec, tau) * (tgt - cur);
    }

    // ================= v2.7 scattered arc-module fill =================
    /** Target fill level 0..1 for the right-edge vertical arc module:
     *  mostly speed (sqrt curve so city speeds already read clearly),
     *  plus an acceleration surge so the fill visibly rushes upward
     *  while accelerating and settles back at cruise. Parked keeps a
     *  low floor for the idle breathing glow. Braking does not cut
     *  the target — arcFillStep's decay tau handles the afterglow. */
    public static float arcFillTarget(float speedKmh, float gaugeMaxKmh,
                                      float accelKmhS) {
        return arcFillTarget(speedKmh, gaugeMaxKmh, accelKmhS, 1f);
    }

    public static float arcFillTarget(float speedKmh, float gaugeMaxKmh,
                                      float accelKmhS, float gain) {
        return arcFillTarget(speedKmh, gaugeMaxKmh, accelKmhS, gain,
                Sensitivity.DEFAULT_ACCEL_FX);
    }

    public static float arcFillTarget(float speedKmh, float gaugeMaxKmh,
                                      float accelKmhS, float gain,
                                      int accelSens) {
        float max = Math.max(40f, finiteOr(gaugeMaxKmh, 120f));
        float ratio = clamp(finiteOr(speedKmh, 0f) / max, 0f, 1f);
        float bySpeed = (float) Math.sqrt(ratio) * 0.92f;
        float g = clamp(finiteOr(gain, 1f), 0.2f, 4f);
        float surge = SpeedFusion.accelTarget(
                finiteOr(accelKmhS, 0f) * g, accelSens) * 0.22f;
        return clamp(0.04f + bySpeed + surge, 0.04f, 1f);
    }

    /** One arc-fill step: fast attack (fill surges up under throttle),
     *  decay governed by braking strength via the shared envelope tau
     *  (light brake = slow settle, hard brake = quicker fall, never
     *  a jump). Monotonic approach, no overshoot, no jitter. */
    public static float arcFillStep(float current, float target,
                                    float accelKmhS, float dtSec) {
        return arcFillStep(current, target, accelKmhS, dtSec, 1f);
    }

    public static float arcFillStep(float current, float target,
                                    float accelKmhS, float dtSec,
                                    float tauScale) {
        float cur = clamp(finiteOr(current, 0.04f), 0f, 1f);
        float tgt = clamp(finiteOr(target, 0.04f), 0f, 1f);
        float scale = clamp(finiteOr(tauScale, 1f), 0.1f, 4f);
        float tau = (tgt > cur ? 0.16f
                : clamp(envelopeDecayTau(accelKmhS) * 0.45f, 0.35f, 2.2f)) * scale;
        return cur + smoothAlpha(dtSec, tau) * (tgt - cur);
    }

    /** X offset (px, >=0, added to the arc's end anchor) of the
     *  vertical arc reference line at vertical fraction t (0 top,
     *  1 bottom): zero at both ends, maximum bulge in the middle.
     *  v2.9 (rider corrected v2.8, hand-drawn on the screenshot):
     *  the line sits OUTSIDE the data capsules against the right
     *  screen edge, middle bulging right toward the edge and ends
     *  tucking left — a ")" whose concave opening faces the screen
     *  centre, i.e. inward. Only this arc changed; every gauge arc
     *  went back to the v2.7 original. */
    public static float arcBulge(float t, float maxBulgePx) {
        float c = clamp(finiteOr(t, 0.5f), 0f, 1f);
        return Math.max(0f, finiteOr(maxBulgePx, 0f))
                * (float) Math.sin(Math.PI * c);
    }

    /** X of the right-edge vertical arc line at fraction t. The
     *  anchor is the line's end x; the middle bows right (toward
     *  the edge), so the ")" opening faces left/inward and
     *  middle x > end x. */
    public static float verticalArcLineX(float t, float anchorX,
                                         float maxBulgePx) {
        return finiteOr(anchorX, 0f) + arcBulge(t, maxBulgePx);
    }

    /** Right edge x of a data capsule staggered inside the vertical
     *  arc: always left of the arc line by gapPx, following its bow,
     *  so capsules never cross the line or the screen edge. */
    public static float arcCapsuleRight(float t, float anchorX,
                                        float gapPx, float maxBulgePx) {
        return verticalArcLineX(t, anchorX, maxBulgePx)
                - Math.max(0f, finiteOr(gapPx, 0f));
    }

    /** Displayed arc fill level: the parked floor stays clearly
     *  visible as a short glowing segment (v2.7 screenshot: at rest
     *  it was nearly invisible over satellite imagery), breathing
     *  gently; moving levels pass through untouched. */
    public static float arcFillDisplayLevel(float fill, float breathe01) {
        float f = clamp(finiteOr(fill, 0.04f), 0f, 1f);
        float floor = 0.075f + 0.025f * clamp(finiteOr(breathe01, 0f), 0f, 1f);
        return clamp(Math.max(f, floor), 0f, 1f);
    }

    // ================= gauge arc (v2.7 original, restored v2.9) ====
    /** Speed gauge arc, the original v2.7-and-earlier drawing the
     *  rider asked to restore in v2.9 (v2.8's outward crescents are
     *  gone): Android drawArc angles (0 east, 90 south, clockwise),
     *  starting bottom-left at 135 degrees and sweeping 270 degrees
     *  through west/north/east to bottom-right, gap at the bottom. */
    public static final float GAUGE_START_DEG = 135f;
    public static final float GAUGE_SWEEP_DEG = 270f;

    /** Angle (deg) at speed ratio 0..1 along the gauge arc. */
    public static float gaugeAngleAt(float ratio) {
        return GAUGE_START_DEG + GAUGE_SWEEP_DEG
                * clamp(finiteOr(ratio, 0f), 0f, 1f);
    }

    // ================= v2.4 outer-space background parallax =================
    /** Background parallax gain as a fraction of the moon's travel:
     *  far nebula 0.18, asteroid belt 0.30, near stars 0.41 — all well
     *  below the moon itself (1.0) so depth reads without seasickness. */
    public static float spaceParallaxGain(int layer) {
        switch (Math.max(0, Math.min(2, layer))) {
            case 0: return 0.18f;
            case 1: return 0.30f;
            default: return 0.41f;
        }
    }

    /** Background offset {dxFracOfWidth, dyFracOfHeight} for a depth
     *  layer: opposite the lean (world swings behind the moon), gain
     *  scaled by layer. Invalid lean -> centred (idle drift is added
     *  by the view). */
    public static float[] spaceOffset(float leanDeg, float pitchDeg,
                                      boolean valid, int layer) {
        if (!valid) return new float[]{0f, 0f};
        float g = spaceParallaxGain(layer);
        float lean = clamp(leanDeg, -60f, 60f);
        float n = lean / 60f;
        float dx = -Math.signum(n) * (float) Math.pow(Math.abs(n), 0.85)
                * MOON_MAX_DX_FRAC * g;
        float dy = -clamp(pitchDeg, -40f, 40f) / 40f * 0.030f * g
                - n * n * 0.010f * g;
        return new float[]{dx, dy};
    }

    // ================= v2.4 tunnel light rings (classic + speed) =================
    /** Tunnel-ring parameters {rateCyclesPerSec, alphaScale, widthScale}.
     *  Parked: slow breathing pulse (0.10 cyc/s, faint). Accelerating:
     *  rings spawn/expand faster and brighter like crossing a tunnel;
     *  the envelope input makes them fade slowly after a light brake. */
    public static float[] tunnelRingParams(float speedKmh, float accelKmhS,
                                           float envelope) {
        return tunnelRingParams(speedKmh, accelKmhS, envelope, 1f);
    }

    /** v2.17: gain scales ring spawn/expand rate (effect
     *  sensitivity); parked breathing floor unchanged. */
    public static float[] tunnelRingParams(float speedKmh, float accelKmhS,
                                           float envelope, float gain) {
        float env = clamp(finiteOr(envelope, 0f), 0f, 1f);
        float spd = clamp(speedKmh, 0f, 110f) / 110f;
        float g = clamp(finiteOr(gain, 1f), 0.2f, 4f);
        float acc = clamp(accelKmhS * g, 0f, 18f) / 18f;
        float rate = 0.10f + (0.55f * spd + 0.55f * Math.max(env, acc)) * g;
        float alpha = 0.30f + 0.70f * Math.max(env, spd * 0.8f);
        float width = 0.75f + 0.85f * env;
        return new float[]{rate, clamp(alpha, 0f, 1f), width};
    }

    /** Ring age 0..1 -> {radiusFrac of dial radius, alpha 0..1}: rings
     *  are born just outside the number and expand past the dial,
     *  fading as they grow (clear -> faint). */
    public static float[] tunnelRingShape(float age) {
        float a = clamp(finiteOr(age, 0f), 0f, 1f);
        float radius = 0.42f + 1.55f * (float) Math.pow(a, 1.35);
        float alpha = (float) Math.sin(Math.min(1f, a * 1.15f) * Math.PI)
                * (1f - a * 0.55f);
        return new float[]{radius, clamp(alpha, 0f, 1f)};
    }

    /** v2.32 circular tunnel frame at age 0..1: {radiusPx,
     *  alpha} for screen w x h — SAME scale/depth as the
     *  rectangular tunnel (outer ring reaches past the screen
     *  corners like the rect frame's corner, perspective
     *  scale ~ age^2.3, far rings compressed at the vanishing
     *  point), fading out LATER than before so rings survive
     *  to the edge instead of vanishing mid-screen. */
    public static float[] circleTunnelFrame(float age,
                                            float w, float h) {
        float a = clamp(finiteOr(age, 0f), 0f, 1f);
        float scale = tunnelScale(a);
        float radius = (float) Math.hypot(w, h) * 0.5f * scale;
        float alpha = (float) Math.sin(Math.min(1f, a * 1.04f)
                * Math.PI) * (1f - a * 0.22f);
        return new float[]{radius, clamp(alpha, 0f, 1f)};
    }

    // ================= rectangular tunnel =================
    public static final int TUNNEL_RECT = 0, TUNNEL_CIRCLE = 1;
    /** Rect-tunnel frame at age 0..1: {halfW, halfH, alpha,
     *  cornerR} px for screen w x h. Frames are born small at
     *  the centre and expand toward/out of the screen
     *  （朝屏幕外迎面而来）, aspect follows the screen so they
     *  read as a rectangular tunnel from large to small
     *  layered toward the centre. Pure dashboard (classic/
     *  extreme, default; settings can switch to circular)
     *  and, since v2.31, the music page background too. */
    public static float[] rectTunnelFrame(float age, float w, float h) {
        float a = clamp(finiteOr(age, 0f), 0f, 1f);
        float scale = tunnelScale(a);
        float alpha = (float) Math.sin(Math.min(1f, a * 1.12f)
                * Math.PI) * (1f - a * 0.35f);
        float[] shape = frameShape(w, h, scale);
        return new float[]{shape[0], shape[1],
                clamp(alpha, 0f, 1f), shape[2]};
    }

    // ================= v2.44 unified frame geometry =================
    /** v2.44 (user: 鼓的波形状能和隧道对齐吗，最好把所有的
     *  隧道效果和鼓波对齐，中心点和形状对齐）: ONE canonical
     *  frame shape for every tunnel + the drum wave + the
     *  glow/border: centred on the screen centre, aspect =
     *  screen aspect, corner radius a fixed fraction of the
     *  short side, all scaled together — a frame at any scale
     *  is the same shape shrunk/grown, never squarer as it
     *  travels inward (the old drum frame inset by equal px
     *  on all sides, so it squared off while the tunnel
     *  frames kept the screen aspect: visibly misaligned). */
    public static final float FRAME_CORNER_FRAC = 0.115f;

    /** Canonical frame at scale (1 = screen border):
     *  {halfW, halfH, cornerR} px for screen w x h. */
    public static float[] frameShape(float w, float h,
                                     float scale) {
        float ww = Math.max(2f, finiteOr(w, 2f));
        float hh = Math.max(2f, finiteOr(h, 2f));
        float k = clamp(finiteOr(scale, 1f), 0f, 2f);
        float halfW = ww * 0.5f * k, halfH = hh * 0.5f * k;
        float corner = Math.min(
                Math.min(ww, hh) * FRAME_CORNER_FRAC * k,
                Math.min(halfW, halfH));
        return new float[]{halfW, halfH, corner};
    }

    /** Shared tunnel depth scale at age 0..1 (rect + circle +
     *  surge rings): perspective ~ 1/(1+z) — far frames
     *  compressed near the vanishing point, near frames rush
     *  outward past the screen. */
    public static float tunnelScale(float age) {
        float a = clamp(finiteOr(age, 0f), 0f, 1f);
        return 0.045f + 1.16f * (float) Math.pow(a, 2.3f);
    }

    /** v2.44 border tidy （边框也修修）: tunnel frames fade
     *  down as they approach the screen border so the border
     *  reads as ONE clean line (glow + resident frame), not
     *  a stack of near-edge tunnel frames competing with it.
     *  1 well inside, ~0.18 at/past the border. */
    public static float frameEdgeFade(float scale) {
        float k = clamp(finiteOr(scale, 1f), 0f, 2f);
        if (k <= 0.86f) return 1f;
        float f = clamp((k - 0.86f) / 0.16f, 0f, 1f);
        return 1f - 0.82f * f * f * (3f - 2f * f);
    }

    // ================= v2.4 average-speed sanity =================
    /** Plausible moving average (km/h) from distance + moving time.
     *  Denominator floor caps the result at 160 km/h even if the
     *  moving clock is tiny (the v2.3 726 km/h bug: persisted trip
     *  distance divided by a fresh session's few moving seconds);
     *  result also never exceeds the recorded max by more than a
     *  small sampling margin. */
    public static double avgSpeedKmh(double distM, long movingMs,
                                     double maxSpeedKmh) {
        if (!(distM > 1) || movingMs < 1000) return 0;
        double minMovingMs = distM / (160.0 / 3.6) * 1000.0;
        double avg = distM / (Math.max(movingMs, minMovingMs) / 1000.0) * 3.6;
        // v2.5: average must NEVER read above the recorded max
        // (user screenshot: avg 4 > max 2). Hard clamp, no margin.
        if (maxSpeedKmh > 0) avg = Math.min(avg, maxSpeedKmh);
        return Math.min(avg, 160.0);
    }

    /** v2.5 display/storage reconciliation: trip distance can never
     *  exceed total odometer. Returns {tripM, odoM} with odo raised
     *  to at least trip (old data auto-corrected, nothing lost). */
    public static double[] reconcileDistances(double tripM, double odoM) {
        double trip = (tripM > 0 && tripM < 1e9) ? tripM : 0;
        double odo = (odoM > 0 && odoM < 1e9) ? odoM : 0;
        if (odo < trip) odo = trip;
        return new double[]{trip, odo};
    }

    /** Display clamp for trip vs odo (belt and braces with storage
     *  reconciliation): shown trip never exceeds shown odo. */
    public static double displayTripM(double tripM, double odoM) {
        double[] r = reconcileDistances(tripM, odoM);
        return Math.min(r[0], r[1]);
    }

    /** True when persisted trip stats are internally impossible and
     *  must be rebased (average clock reset) instead of displayed. */
    public static boolean tripStatsImplausible(double distSinceBaseM,
                                               long movingMs,
                                               double maxSpeedKmh) {
        if (movingMs < 0 || distSinceBaseM < 0) return true;
        if (distSinceBaseM > 50 && movingMs < 1000) return true;
        if (movingMs >= 1000) {
            double raw = distSinceBaseM / (movingMs / 1000.0) * 3.6;
            if (raw > 180) return true;
            if (maxSpeedKmh > 1 && raw > maxSpeedKmh * 1.25 + 10) return true;
        }
        return false;
    }

    /** Acceleration readout, never "-0.0" (user screenshot v2.9). */
    public static String fmtAccelKmhS(float accelKmhS) {
        float a = accelKmhS;
        if (!(a == a) || Math.abs(a) < 0.05f) a = 0f;
        return String.format(java.util.Locale.US, "%+.1f km/h/s", a);
    }

    /** Derived drive-mode label for the 极速 style. */
    public static String driveModeLabel(float speedKmh, float accelKmhS) {
        if (accelKmhS <= -6f) return "制动";
        if (accelKmhS >= 6f) return "加速";
        if (speedKmh < 1f) return "驻车";
        return "巡航";
    }

    /** Moon diameter as a fraction of screen height (v2.3 nominal):
     *  smaller relative to the ring so it has room to travel, with the
     *  speed ring drawn OUTSIDE the moon. */
    public static final float MOON_DIAMETER_FRAC = 0.62f;
    /** Effect-ring diameter as a fraction of screen height. The ring
     *  is the hard boundary for moon/stars/glow/parallax. */
    public static final float MOON_RING_DIAMETER_FRAC = 0.82f;
    /** Max horizontal moon travel inside the ring, fraction of width
     *  (v2.3: ~1.9x the v2.2 gain, nonlinear so small leans already
     *  move the moon visibly; the view clamps it inside the ring). */
    public static final float MOON_MAX_DX_FRAC = 0.046f;
    /** Max vertical moon travel, fraction of height (pitch-driven). */
    public static final float MOON_MAX_DY_FRAC = 0.030f;

    /** Moon offset (in fractions of screen w/h) from lean/pitch.
     *  v2.20: the moon floats in outer space, so it TRANSLATES about
     *  its own centre — lean drifts it sideways (and a touch up),
     *  pitch drifts it up/down — with only a whisper of roll. The old
     *  model rolled it ~1:1 with lean over a tilting horizon, which
     *  read as a ball resting/rolling on a tabletop (user feedback).
     *  Invalid lean (flat phone) -> centred (idle drift is added by
     *  the view). Returns {dxFracOfWidth, dyFracOfHeight, rollDeg}. */
    public static float[] moonOffset(float leanDeg, float pitchDeg, boolean valid) {
        if (!valid) return new float[]{0f, 0f, 0f};
        float lean = clamp(leanDeg, -60f, 60f);
        float n = lean / 60f;
        float dx = Math.signum(n)
                * (float) Math.pow(Math.abs(n), 0.78) * MOON_MAX_DX_FRAC;
        float dy = clamp(pitchDeg, -40f, 40f) / 40f * MOON_MAX_DY_FRAC
                - Math.abs(n) * 0.008f;
        return new float[]{dx, dy, clamp(lean * 0.12f, -7f, 7f)};
    }

    /** Side-card text layout (v2.20): label above value, guaranteed
     *  non-overlapping at any card height. The old fixed label size +
     *  bottom-anchored value overlapped when the Dock compressed the
     *  cards (user screenshot: label pressed into the value).
     *  Returns {labelSize, labelBaselineOff, valueSize,
     *  valueBaselineOff, barYOff} in px relative to the card top.
     *  Font boxes use ascent 0.82em / descent 0.24em. */
    public static float[] cardTextLayout(float cardH, float s) {
        float unit = Math.max(0.2f, finiteOr(s, 1f));
        float h = Math.max(36f, finiteOr(cardH, 60f * unit) / unit);
        float label = clamp(h * 0.27f, 11f, 13.5f);
        float value = clamp(h * 0.44f, 15f, 24f);
        // label box + gap + value box must fit above the progress bar
        float budget = h - 15.5f;
        if (1.06f * label + 0.82f * value > budget) {
            value = Math.max(h < 42f ? 12.5f : 14f,
                    (budget - 1.06f * label) / 0.82f);
        }
        if (1.06f * label + 0.82f * value > budget) {
            label = Math.max(h < 42f ? 10f : 10.5f,
                    (budget - 0.82f * value) / 1.06f);
        }
        float labelBase = 3.5f + 0.82f * label;
        float packed = labelBase + 0.24f * label + 2.5f + 0.82f * value;
        float valueBase = Math.min(h - 9.5f, packed);
        return new float[]{label * unit, labelBase * unit,
                value * unit, valueBase * unit, (h - 4.5f) * unit};
    }

    /** Star parallax shift (px at 360dp height scale) opposite the lean. */
    public static float starParallax(float leanDeg, boolean valid) {
        if (!valid) return 0f;
        return -clamp(leanDeg, -60f, 60f) / 60f * 56f;
    }

    /** Breathing-glow strength 0..1 bound to speed (classic style). */
    public static float glowStrength(float speedKmh, float maxKmh) {
        return 0.15f + 0.85f * clamp(speedKmh / Math.max(20f, maxKmh), 0f, 1f);
    }

    /** Base central-number size as a fraction of arc radius (v2.3:
     *  ~1.35-1.5x the v2.2 factors 0.76/0.84/0.76). */
    public static float numberSizeFactor(int style) {
        switch (clampStyle(style)) {
            case STYLE_SPEED: return 0.92f;
            case STYLE_CLASSIC: return 1.00f;
            default: return 1.02f; // moon: ring outside moon frees centre
        }
    }

    /** Fitted number size (px) for a digit count: monospace digits are
     *  ~0.62em wide; width is capped at 1.58r so three digits never
     *  overflow the dial or touch the tick labels. */
    public static float fittedNumberSize(float r, int style, int chars) {
        float base = numberSizeFactor(style) * Math.max(1f, r);
        float cap = 1.58f * Math.max(1f, r)
                / (Math.max(1, chars) * 0.62f);
        return Math.min(base, cap);
    }

    /** 极速 number growth with speed: 1.0 parked -> 1.20 at 90+ km/h,
     *  monotonic and capped so it never overflows. */
    public static float speedNumberScale(float speedKmh) {
        float f = clamp(speedKmh, 0f, 90f) / 90f;
        return 1f + 0.20f * (float) Math.pow(f, 0.9);
    }

    /** 极速 italic skew grows with speed: -0.08 parked -> -0.32 fast. */
    public static float speedSkew(float speedKmh) {
        return -(0.08f + 0.24f * clamp(speedKmh, 0f, 90f) / 90f);
    }

    /** 极速 number jitter amplitude in px: grows with speed and
     *  acceleration, hard-capped at 3*scale (~3dp), zero parked. */
    public static float speedJitterAmp(float speedKmh, float accelKmhS,
                                       float scale) {
        float sc = Math.max(0.2f, finiteOr(scale, 1f));
        float bySpeed = (float) Math.pow(clamp(speedKmh, 0f, 95f) / 95f, 1.4)
                * 2.2f;
        float byAccel = clamp(accelKmhS, 0f, 20f) / 20f * 0.8f;
        float amp = (bySpeed + byAccel) * sc;
        if (speedKmh < 2f && accelKmhS < 2f) return 0f;
        return Math.min(3f * sc, amp);
    }

    /** Demo ride profile, 30 s loop. Returns
     *  {speedKmh, leanDeg, pitchDeg, accelKmhS, headingDeg}.
     *  Launch 0->66, cruise S-curves, LIGHT brake 66->52 (effect
     *  afterglow barely fades), re-accelerate to 72, HARD brake to 16
     *  (effect decays fast but smoothly), accelerate again, stop.
     *  Pure function of t; never touches real trip/odo. */
    public static float[] demoAt(double tSec) {
        double t = tSec % 30.0;
        if (t < 0) t += 30.0;
        double speed, accel;
        if (t < 5) {           // launch
            double u = t / 5.0;
            speed = 66 * (1 - Math.pow(1 - u, 2.2));
            accel = 66 * 2.2 * Math.pow(1 - u, 1.2) / 5.0;
        } else if (t < 11) {   // cruise + curves
            speed = 66 + 4 * Math.sin((t - 5) * 0.9);
            accel = 3.6 * Math.cos((t - 5) * 0.9);
        } else if (t < 13) {   // LIGHT brake: gentle squeeze
            double u = (t - 11) / 2.0;
            speed = 66 - 14 * (u * u * (3 - 2 * u));
            accel = -14 * 6 * u * (1 - u) / 2.0;   // peak -10.5, avg -7
        } else if (t < 17) {   // re-accelerate: afterglow surges back
            double u = (t - 13) / 4.0;
            speed = 52 + 20 * (1 - Math.pow(1 - u, 2.0));
            accel = 20 * 2.0 * (1 - u) / 4.0;
        } else if (t < 20) {   // HARD brake
            double u = (t - 17) / 3.0;
            speed = 72 - 56 * (u * u * (3 - 2 * u));
            accel = -56 * 6 * u * (1 - u) / 3.0;   // peak -28
        } else if (t < 25) {   // accelerate again
            double u = (t - 20) / 5.0;
            speed = 16 + 42 * (1 - Math.pow(1 - u, 2.0));
            accel = 42 * 2.0 * (1 - u) / 5.0;
        } else {               // roll to stop
            double u = (t - 25) / 5.0;
            speed = 58 * Math.pow(1 - u, 1.6);
            accel = -58 * 1.6 * Math.pow(1 - u, 0.6) / 5.0;
        }
        double lean = 0;
        if (t >= 5 && t < 11) lean = 34 * Math.sin((t - 5) * Math.PI / 3.0);
        else if (t >= 13 && t < 17) lean = 18 * Math.sin((t - 13) * Math.PI / 2.0);
        else if (t >= 20 && t < 25) lean = 14 * Math.sin((t - 20) * Math.PI / 2.5);
        double pitch = accel * 0.35;
        double heading = (40 + t * 9) % 360;
        return new float[]{(float) Math.max(0, speed), (float) lean,
                (float) pitch, (float) accel, (float) heading};
    }

    /** v2.5 map-page demo: simulated position along the demo profile.
     *  Integrates demoAt speed/heading from the base point (real last
     *  fix when available) so the self marker drives a believable
     *  arc on the map and the camera can follow it. Pure function;
     *  demo data never touches trip/odo/history.
     *  Returns {lat, lon, headingDeg, speedKmh}. */
    public static double[] demoTrackAt(double tSec, double baseLat,
                                       double baseLon) {
        double t = tSec % 30.0;
        if (t < 0) t += 30.0;
        double lat = baseLat, lon = baseLon;
        double step = 0.25;
        for (double s = 0; s < t; s += step) {
            float[] d = demoAt(s + step / 2);
            double distM = d[0] / 3.6 * Math.min(step, t - s);
            double hdg = Math.toRadians(d[4]);
            lat += distM * Math.cos(hdg) / 111320.0;
            double cosLat = Math.max(0.2, Math.cos(Math.toRadians(lat)));
            lon += distM * Math.sin(hdg) / (111320.0 * cosLat);
        }
        float[] now = demoAt(t);
        return new double[]{lat, lon, now[4], now[0]};
    }

    // ================= v2.1: forward particle tunnel / gesture / layout =================
    /** Particle density level: 0 低 1 中 2 高（默认） 3 极致. */
    public static final String[] PARTICLE_LEVEL_NAMES = {"低", "中", "高", "极致"};
    public static final int PARTICLE_POOL = 2400;
    /** Pool split by layer: background dust / wave band / foreground beams. */
    public static final int[] PARTICLE_LAYER_POOL = {800, 1100, 500};
    public static int clampParticleLevel(int l) { return Math.max(0, Math.min(3, l)); }

    /** Fraction of the pool a level may use at full intensity. */
    public static float particleLevelFactor(int level) {
        switch (clampParticleLevel(level)) {
            case 0: return 0.30f;
            case 1: return 0.58f;
            case 3: return 1.00f;
            default: return 0.82f; // 高
        }
    }

    /** Visible particle counts per layer {dust, wave, foreground}.
     *  Cruise still flows (a few hundred), hard acceleration at 高 is
     *  ~1600+, 极致 approaches the full 2400 pool. Braking contracts the
     *  field (fewer, red). quality 0..1 is the adaptive frame-time scale. */
    public static int[] particleLayerCounts(float intensity, float brake,
                                            int level, float quality) {
        float i = clamp(intensity, 0f, 1f);
        float b = clamp(brake, 0f, 1f);
        float f = particleLevelFactor(level) * clamp(quality, 0.25f, 1f);
        float dust = 0.30f + 0.70f * i;                    // always some depth
        float wave = 0.16f + 0.84f * (float) Math.pow(i, 0.8);
        float fore = (float) Math.pow(i, 1.6);              // beams only when surging
        float contract = 1f - 0.45f * b;
        return new int[]{
                Math.round(PARTICLE_LAYER_POOL[0] * dust * f * contract),
                Math.round(PARTICLE_LAYER_POOL[1] * wave * f * contract),
                Math.round(PARTICLE_LAYER_POOL[2] * fore * f * contract)};
    }

    public static int particleTotal(int[] counts) {
        return counts[0] + counts[1] + counts[2];
    }

    /** Wave-lane vertical offset, in fractions of screen height.
     *  u = horizontal progress 0..1, phase advances with flow, lane is a
     *  per-particle phase. Amplitude grows with intensity so bands surge
     *  like layered waves instead of a flat starfield. */
    public static float waveOffset(float u, float phase, float lane,
                                   float intensity, int layer) {
        // Long wavelength (2.2 cycles across the screen) + larger
        // amplitude so the four bands read as layered waves, not noise.
        // Callers pass a per-BAND lane phase (shared by every particle
        // in the band) so particles gather along the sine crest.
        float amp = (layer == 0 ? 0.014f : layer == 1 ? 0.066f : 0.082f)
                * (0.35f + 0.65f * clamp(intensity, 0f, 1f));
        double a = (u * 2.2 - phase) * Math.PI * 2 + lane;
        double b = (u * 4.7 - phase * 1.7) * Math.PI * 2 + lane * 1.3;
        return (float) (amp * (0.78 * Math.sin(a) + 0.22 * Math.sin(b)));
    }

    /** Horizontal flow speed (screen widths / second) bound to speed+accel. */
    public static float particleFlow(float speedKmh, float intensity, float brake) {
        return particleFlow(speedKmh, intensity, brake, 1f);
    }

    /** v2.17: gain multiplies the speed/intensity-driven flow so
     *  particles visibly rush faster under throttle (idle drift
     *  floor stays gentle). */
    public static float particleFlow(float speedKmh, float intensity,
                                     float brake, float gain) {
        float g = clamp(finiteOr(gain, 1f), 0.2f, 4f);
        float v = 0.05f + (clamp(speedKmh, 0f, 160f) / 420f
                + clamp(intensity, 0f, 1f) * 0.85f) * g;
        return v * (1f - 0.55f * clamp(brake, 0f, 1f));
    }

    /** Adaptive quality: step down fast when frames run long, recover
     *  slowly. frameMs is an EMA of frame interval. Returns 0.3..1. */
    public static float adaptiveQuality(float quality, float frameMs) {
        float q = clamp(quality, 0.3f, 1f);
        if (frameMs > 26f) q -= 0.12f;
        else if (frameMs > 20f) q -= 0.05f;
        else if (frameMs < 17.5f) q += 0.02f;
        return clamp(q, 0.3f, 1f);
    }

    /** Shockwave ring: age 0..1 -> {radiusFrac of height, alpha 0..1}. */
    public static float[] shockwave(float age) {
        float a = clamp(age, 0f, 1f);
        float ease = 1f - (1f - a) * (1f - a);
        return new float[]{0.10f + ease * 0.85f, (1f - a) * (1f - a)};
    }

    /** Forward-facing particle tunnel projection. depth 0 is the
     *  vanishing point behind the speed dial, depth 1 is at/past the
     *  screen edge nearest the viewer. Returns {radiusFracOfMax,
     *  sizeScale, alphaScale}; radius grows super-linearly so particles
     *  accelerate outward toward the viewer, never sideways. */
    public static float[] tunnelProjection(float depth) {
        float d = clamp(depth, 0f, 1f);
        float radius = (float) Math.pow(d, 1.72);
        float size = 0.22f + 2.35f * d * d;
        float alpha = clamp(d * 5f, 0f, 1f) * (1f - 0.18f * d);
        return new float[]{radius, size, alpha};
    }

    /** Depth of the trail tail for a tunnel particle: trails lengthen
     *  as the particle approaches the viewer / intensity rises. */
    public static float tunnelTrailDepth(float depth, float intensity,
                                         float speedFactor) {
        float d = clamp(depth, 0f, 1f);
        float len = (0.018f + 0.105f * clamp(intensity, 0f, 1f))
                * clamp(speedFactor, 0.4f, 2.2f) * (0.25f + d);
        return Math.max(0f, d - len);
    }

    /** Map-page bottom chrome rectangles {dockL,dockT,dockR,dockB,
     *  followL,followT,followR,followB, loadCx,loadT,loadB,
     *  attrR,attrT,attrB}. Dock is confined to the visible map area
     *  (left of cabin) and inside safe insets; follow/loading sit in
     *  the row above the dock and attribution above loading, so the
     *  three can never overlap the dock or each other vertically. */
    public static float[] mapBottomChrome(float w, float h, float cabinInset,
                                          float safeL, float safeR,
                                          float safeB, float dp) {
        float W = finiteOr(w, 2048f), H = finiteOr(h, 930f);
        float d = Math.max(1f, finiteOr(dp, 2.625f));
        float sl = clamp(finiteOr(safeL, 0f), 0f, W * 0.25f);
        float sr = clamp(finiteOr(safeR, 0f), 0f, W * 0.25f);
        float sb = clamp(finiteOr(safeB, 0f), 0f, H * 0.25f);
        float visibleR = W - sr - Math.max(0f, finiteOr(cabinInset, 0f));
        float dockL = sl + 12f * d;
        float dockR = Math.max(dockL + 240f * d, visibleR - 8f * d);
        dockR = Math.min(dockR, W - sr - 8f * d);
        float dockB = H - sb - 10f * d;
        float dockT = dockB - 72f * d;
        float followL = dockL;
        float followR = followL + 104f * d;
        float followB = dockT - 10f * d;
        float followT = followB - 38f * d;
        float loadB = followB;
        float loadT = loadB - 30f * d;
        float loadCx = Math.max((dockL + dockR) / 2f,
                followR + 150f * d);
        loadCx = Math.min(loadCx, dockR - 80f * d);
        float attrR = dockR;
        float attrB = loadT - 6f * d;
        float attrT = attrB - 20f * d;
        return new float[]{dockL, dockT, dockR, dockB,
                followL, followT, followR, followB,
                loadCx, loadT, loadB, attrR, attrT, attrB};
    }

    public static float finiteOr(float v, float fallback) {
        return (Float.isNaN(v) || Float.isInfinite(v)) ? fallback : v;
    }

    // ---- tap-to-reveal gesture ----
    public static final float TAP_SLOP_DP = 14f;
    public static final long TAP_MAX_MS = 350L;
    /** A tap is short and nearly stationary; map drags/pinches are not. */
    public static boolean isTap(float downX, float downY, float upX, float upY,
                                long downMs, long upMs, float slopPx) {
        long dt = upMs - downMs;
        if (dt < 0 || dt > TAP_MAX_MS) return false;
        float dx = upX - downX, dy = upY - downY;
        return dx * dx + dy * dy <= slopPx * slopPx;
    }

    /** Responsive dashboard layout for any landscape size + safe insets.
     *  Returns {cx, cy, radius, scale, leftX, rightX, bottomBarY} in px.
     *  Scale is bound by BOTH dimensions so wide/short screens cannot push
     *  side parameters into the arc or off-screen. */
    public static float[] dashLayout(float w, float h, float safeL, float safeR,
                                     float safeT, float safeB, float menuFrac) {
        float W = Math.max(320f, finiteOr(w, 2048f));
        float H = Math.max(240f, finiteOr(h, 930f));
        float sl = clamp(finiteOr(safeL, 0f), 0f, W * 0.30f);
        float sr = clamp(finiteOr(safeR, 0f), 0f, W * 0.30f);
        float st = clamp(finiteOr(safeT, 0f), 0f, H * 0.30f);
        float sb = clamp(finiteOr(safeB, 0f), 0f, H * 0.30f);
        float aw = Math.max(320f, W - sl - sr);
        float ah = Math.max(240f, H - st - sb);
        float s = Math.min(ah / 360f, aw / 820f);
        if (!(s > 0.2f) || Float.isInfinite(s)) s = 1f;
        float menu = clamp(finiteOr(menuFrac, 0f), 0f, 1f);
        float cx = sl + aw / 2f;
        // v2.3: bigger dial. The arc gap is at the bottom (45..135 deg
        // has no stroke), so the radius is bound by the top reserve
        // (compass strip) and by the legend/bottom-bar clearance, not
        // by a full circle. When the dock opens the instrument shifts
        // up and shrinks so compass + odometer stay ABOVE the dock.
        float cy = st + ah * (0.515f - 0.075f * menu);
        float r = Math.min(ah * (0.355f - 0.050f * menu), aw * 0.235f);
        float margin = Math.max(18f * s, aw * 0.022f);
        float leftX = sl + margin;
        float rightX = sl + aw - margin;
        float bottomY = st + ah - (36f + 78f * menu) * s;
        r = Math.min(r, (cy - st - 58f * s) / 1.06f);
        r = Math.min(r, (bottomY - 14f * s - cy) / 0.88f);
        if (!(r > 20f) || Float.isInfinite(r)) r = Math.min(aw, ah) * 0.30f;
        cx = clamp(cx, sl + 40f, sl + aw - 40f);
        cy = clamp(cy, st + 40f, st + ah - 40f);
        bottomY = clamp(bottomY, st + ah * 0.55f, st + ah - 8f * s);
        return new float[]{cx, cy, Math.max(60f, r), s, leftX, rightX, bottomY};
    }

    /** Compass strip layout (v2.21): the 东南西北 strip hugs the top
     *  edge — backing top only 4s below the safe-area top (cutout
     *  inset respected), tick row at 24s, backing bottom at 40s.
     *  The old strip sat 16s..52s and pressed toward the arc-top
     *  tick label; user asked for it at the very top. Half-width is
     *  123.4s, centred, so the corner clock/GPS pills stay clear on
     *  every supported landscape size.
     *  Returns {backingTop, tickY, backingBottom, halfWidth} in px. */
    public static float[] compassStripLayout(float safeT, float s) {
        return compassStripLayout(safeT, s, 0f);
    }

    /** v2.63: the compass strip NEVER moves for the top nav
     *  bar (v2.62 pushed it down into the dial — user said
     *  no collision); DashView hides it while the bar is
     *  open instead. topOffsetPx kept for layout tests. */
    public static float[] compassStripLayout(float safeT, float s,
                                             float topOffsetPx) {
        float unit = Math.max(0.2f, finiteOr(s, 1f));
        float st = Math.max(0f, finiteOr(safeT, 0f))
                + Math.max(0f, finiteOr(topOffsetPx, 0f));
        return new float[]{st + 4f * unit, st + 24f * unit,
                st + 40f * unit, 123.4f * unit};
    }

    /** Bottom trip-progress fraction (v2.21): the bar under the dial
     *  is 本次里程 within its current 10 km cycle — 3.39 km fills
     *  ~34%, 10 km wraps to empty and refills. Same fraction as the
     *  本次里程 card's mini bar. Negative/NaN trip reads empty. */
    public static float tripBarFrac(double tripM) {
        if (!(tripM > 0)) return 0f;
        return (float) ((tripM % 10000.0) / 10000.0);
    }

    // ================= v2.22 pure-dashboard relayout =================
    /** Pure-layout rect indices for {@link #pureLayout}. */
    public static final int PL_CX = 0, PL_CY = 1, PL_R = 2, PL_S = 3,
            PL_HANDLE_L = 4, PL_HANDLE_R = 5, PL_DATA_L = 6, PL_DATA_R = 7,
            PL_DATA_T = 8, PL_DATA_B = 9, PL_CURVE_L = 10, PL_CURVE_R = 11,
            PL_CURVE_T = 12, PL_CURVE_B = 13, PL_BOTTOM_Y = 14,
            PL_COUNT = 15;

    /**
     * v2.23 pure-dashboard geometry: NO visible handle (the icon
     * nav rail is fully hidden until an edge swipe/tap summons
     * it), a slim guide-line gutter at the far left whose bent
     * tech lines drag the left data column, dial centred on
     * the screen (v2.34), and on the right only a speed-curve
     * baseline band (vertical middle, big empty areas above and
     * below for the dial/background). Rects are guaranteed
     * disjoint: dial arc extent (1.32r incl. moon ring/labels)
     * stays between the data column and the baseline band at
     * every landscape size. Returns PL_* indexed px values.
     * PL_HANDLE_L/R now bound the guide gutter.
     */
    public static float[] pureLayout(float w, float h, float safeL,
                                     float safeR, float safeT, float safeB) {
        float W = Math.max(320f, finiteOr(w, 2048f));
        float H = Math.max(240f, finiteOr(h, 930f));
        float sl = clamp(finiteOr(safeL, 0f), 0f, W * 0.30f);
        float sr = clamp(finiteOr(safeR, 0f), 0f, W * 0.30f);
        float st = clamp(finiteOr(safeT, 0f), 0f, H * 0.30f);
        float sb = clamp(finiteOr(safeB, 0f), 0f, H * 0.30f);
        float aw = Math.max(320f, W - sl - sr);
        float ah = Math.max(240f, H - st - sb);
        float s = Math.min(ah / 360f, aw / 820f);
        if (!(s > 0.2f) || Float.isInfinite(s)) s = 1f;
        float handleL = sl;
        float handleR = sl + 34f * s;   // guide-line gutter
        float dataL = handleR + 4f * s;
        float dataW = clamp(aw * 0.185f, 130f * s, 156f * s);
        float dataR = dataL + dataW;
        float curveR = sl + aw - 12f * s;
        float curveW = clamp(aw * 0.175f, 132f * s, 178f * s);
        float curveL = curveR - curveW;
        float regionL = dataR + 10f * s;
        float regionR = curveL - 10f * s;
        // v2.34 (user): digit + speed dial + tunnel centre are
        // concentric and the whole sits at the screen centre
        // (safe-area centre with a cutout), not offset toward
        // the wider side gap.
        float cx = sl + aw / 2f;
        float cy = st + ah / 2f;
        float r = Math.min(ah * 0.355f,
                Math.min(cx - regionL, regionR - cx) / 1.32f);
        r = Math.min(r, (cy - st - 54f * s) / 1.06f);
        float bottomY = st + ah - 16f * s;
        r = Math.min(r, (bottomY - 10f * s - cy) / 0.92f);
        if (!(r > 20f) || Float.isInfinite(r)) r = Math.min(aw, ah) * 0.26f;
        float[] out = new float[PL_COUNT];
        out[PL_CX] = cx; out[PL_CY] = cy; out[PL_R] = Math.max(50f, r);
        out[PL_S] = s;
        out[PL_HANDLE_L] = handleL; out[PL_HANDLE_R] = handleR;
        out[PL_DATA_L] = dataL; out[PL_DATA_R] = dataR;
        out[PL_DATA_T] = st + 10f * s; out[PL_DATA_B] = st + ah - 10f * s;
        out[PL_CURVE_L] = curveL; out[PL_CURVE_R] = curveR;
        // v2.26: band symmetric about the vertical centre so the
        // baseline (band middle) sits exactly mid-screen
        out[PL_CURVE_T] = st + ah * 0.30f;
        out[PL_CURVE_B] = st + ah * 0.70f;
        out[PL_BOTTOM_Y] = bottomY;
        return out;
    }

    /** Left data-column rows (v2.22): header block + N data rows
     *  fitted into the column height with guaranteed gaps.
     *  Returns {headerH, firstRowTop, pitch, rowH, gap} in px
     *  relative to the column top. */
    public static float[] dataColumnLayout(float colH, float s, int rows) {
        float unit = Math.max(0.2f, finiteOr(s, 1f));
        float h = Math.max(160f * unit, finiteOr(colH, 340f * unit));
        int n = Math.max(1, rows);
        float headerH = 52f * unit;
        float gap = Math.max(5f * unit, h * 0.014f);
        float avail = h - headerH - gap * n;
        float rowH = Math.min(46f * unit, avail / n);
        rowH = Math.max(30f * unit, rowH);
        float firstTop = headerH + gap;
        return new float[]{headerH, firstTop, rowH + gap, rowH, gap};
    }

    /**
     * v2.22 left drawer state machine (pure page): tap the left
     * handle (or blank) to slide the vertical menu in; it auto-
     * retracts after ~4 s idle, on tap-outside, or after picking
     * an item. Interaction inside extends the deadline. When the
     * tap-menu setting is off the drawer is pinned open (the old
     * "menu always visible" semantics). Time is injected so the
     * logic is desktop-testable.
     */
    public static final class DrawerState {
        public static final long AUTO_HIDE_MS = 3500L;
        private boolean open;
        private boolean pinned;
        private long deadlineMs;
        public boolean isOpen() { return open || pinned; }
        public boolean isPinned() { return pinned; }
        public void setPinned(boolean pin, long nowMs) {
            pinned = pin;
            if (pin) { open = true; deadlineMs = 0; }
            else if (open) deadlineMs = nowMs + AUTO_HIDE_MS;
        }
        /** Handle / blank tap toggles. Returns new open state. */
        public boolean toggle(long nowMs) {
            if (pinned) { open = true; return true; }
            open = !open;
            deadlineMs = open ? nowMs + AUTO_HIDE_MS : 0;
            return open;
        }
        public void open(long nowMs) {
            open = true;
            if (!pinned) deadlineMs = nowMs + AUTO_HIDE_MS;
        }
        /** Open for a caller-chosen peek (double-tap menu peek). */
        public void openFor(long nowMs, long ms) {
            open = true;
            if (!pinned) deadlineMs = nowMs + Math.max(500L, ms);
        }
        public void close() { if (!pinned) { open = false; deadlineMs = 0; } }
        /** Touch inside the panel: keep it up another cycle. */
        public void interact(long nowMs) {
            if (open && !pinned) deadlineMs = nowMs + AUTO_HIDE_MS;
        }
        /** Picking an item retracts (unless pinned). */
        public void select() { close(); }
        /** Advance time; returns true if it just auto-retracted. */
        public boolean tick(long nowMs) {
            if (open && !pinned && deadlineMs > 0 && nowMs >= deadlineMs) {
                open = false; deadlineMs = 0;
                return true;
            }
            return false;
        }
        public long deadlineMs() { return deadlineMs; }
    }

    /**
     * v2.22 live-curve ring buffer: fixed-capacity samples at a
     * steady cadence (view pushes ~10 Hz => 600 points = 60 s).
     * NaN/Inf samples are stored as the previous value (or 0) so a
     * bad sensor frame never tears the polyline; parked values are
     * pushed as-is (the caller deadbands lean/accel near zero, so
     * the line rests flat instead of jittering).
     */
    public static final class CurveBuffer {
        private final float[] buf;
        private int head;   // next write index
        private int count;
        private float last;
        public CurveBuffer(int capacity) {
            buf = new float[Math.max(8, capacity)];
        }
        public int capacity() { return buf.length; }
        public int count() { return count; }
        public void push(float v) {
            if (Float.isNaN(v) || Float.isInfinite(v)) v = last;
            last = v;
            buf[head] = v;
            head = (head + 1) % buf.length;
            if (count < buf.length) count++;
        }
        public void clear() { head = 0; count = 0; last = 0f; }
        /** i-th oldest sample, 0..count-1. */
        public float get(int i) {
            int idx = (head - count + i) % buf.length;
            if (idx < 0) idx += buf.length;
            return buf[idx];
        }
        public float latest() { return count == 0 ? 0f : get(count - 1); }
        public float peakAbs() {
            float p = 0f;
            for (int i = 0; i < count; i++)
                p = Math.max(p, Math.abs(get(i)));
            return p;
        }
        public float peak() {
            float p = count == 0 ? 0f : get(0);
            for (int i = 1; i < count; i++) p = Math.max(p, get(i));
            return p;
        }
    }

    /** Curve Y mapping: value in [lo,hi] -> 0..1 (0 = bottom). */
    public static float curveNorm(float v, float lo, float hi) {
        if (!(hi > lo)) return 0f;
        return clamp((finiteOr(v, lo) - lo) / (hi - lo), 0f, 1f);
    }

    /** Deadband for curve sampling: near-zero lean/accel rests at
     *  exactly 0 so parked curves are flat, not noise. */
    public static float curveDeadband(float v, float band) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
        return Math.abs(v) < Math.abs(band) ? 0f : v;
    }

    // ================= v2.62 icon nav bar position + guide lines =================
    /** Nav bar position setting （设置 → 显示 → 导航栏位置）:
     *  LEFT = the original far-left vertical rail, TOP = the
     *  horizontal bar flush with the top edge. Default TOP —
     *  the user's mount bracket blocks the left side. */
    public static final int NAV_POS_LEFT = 0, NAV_POS_TOP = 1;
    public static final String[] NAV_POS_NAMES = {"左边", "上面"};
    /** Stored value -> position; anything unknown = TOP. */
    public static int clampNavPosition(int v) {
        return v == NAV_POS_LEFT ? NAV_POS_LEFT : NAV_POS_TOP;
    }

    /** Top hot-zone height (dp) that summons the top bar.
     *  Only touches STARTING in the top-centre zone (under
     *  the slim handle tab) can open it, so map pan / cabin
     *  taps / music swipes elsewhere never trigger it. */
    public static final float NAV_TOP_ZONE_DP = 28f;
    /** Half-width (dp) of the top-centre summon zone. */
    public static final float NAV_TOP_HALF_DP = 76f;
    /** Expanded top bar height (dp), flush with the top. */
    public static final float NAV_BAR_H_DP = 56f;

    /** True if a touch-down (px, window coords) starts in
     *  the top-centre summon zone. w = window width px,
     *  safeT = cutout inset px. */
    public static boolean navTopStart(float downX, float downY,
                                      float w, float safeT,
                                      float density) {
        float d = Math.max(0.5f, finiteOr(density, 1f));
        float st = Math.max(0f, finiteOr(safeT, 0f));
        float ww = Math.max(1f, finiteOr(w, 1f));
        return finiteOr(downY, 1e9f) <= st + NAV_TOP_ZONE_DP * d
                && Math.abs(finiteOr(downX, -1e9f) - ww / 2f)
                        <= NAV_TOP_HALF_DP * d;
    }

    /** Top-edge swipe opens: decisive downward, vertically
     *  dominant (a horizontal music swipe or map drag from
     *  the top does not open the bar). dx/dy in px. */
    public static boolean navTopSwipeOpens(float dx, float dy,
                                           float density) {
        float d = Math.max(0.5f, finiteOr(density, 1f));
        return dy >= 28f * d && dy >= Math.abs(dx) * 1.2f;
    }

    /** Left-edge hot-zone width (dp) that summons the left
     *  rail (position = 左边， the pre-v2.62 behaviour). Only
     *  touches STARTING inside it can open the rail. */
    public static final float NAV_EDGE_DP = 24f;

    /** True if a touch-down x (px, window coords) starts in
     *  the far-left edge hot zone (safeL = cutout inset px). */
    public static boolean navEdgeStart(float downX, float safeL,
                                       float density) {
        float d = Math.max(0.5f, finiteOr(density, 1f));
        float sl = Math.max(0f, finiteOr(safeL, 0f));
        return finiteOr(downX, 1e9f) <= sl + NAV_EDGE_DP * d;
    }

    /** Left-edge swipe opens: decisive rightward,
     *  horizontally dominant. dx/dy in px. */
    public static boolean navEdgeSwipeOpens(float dx, float dy,
                                            float density) {
        float d = Math.max(0.5f, finiteOr(density, 1f));
        return dx >= 28f * d && dx >= Math.abs(dy) * 1.2f;
    }

    /** Per-style theme accent (guide lines / baseline curve):
     *  moon blue, extreme yellow (red under hard braking),
     *  classic green; overspeed always red. */
    public static int themeAccent(int style, float brake,
                                  boolean overspeed) {
        if (overspeed) return 0xFFFF5252;
        switch (clampStyle(style)) {
            case STYLE_SPEED:
                return brake > 0.35f ? 0xFFFF5252 : 0xFFFFC400;
            case STYLE_MOON:
                return 0xFF9FD0FF;
            default:
                return 0xFF22E6A8;
        }
    }

    /**
     * Bent guide-line geometry for one left data row (v2.23):
     * the line "drags" the row — a node at the row's left edge,
     * a horizontal run left, an elbow bend up-left, then a
     * vertical rise that gradient-fades away. Returns 8 floats:
     * {nodeX,nodeY, elbowX,elbowY, bendX,bendY, tipX,tipY} px.
     * dataL/rowMidY = row left edge / vertical centre, s = unit.
     * Invariants: node at the row, elbow left of node at row
     * height, bend above-left of elbow, tip straight above bend
     * (the fading segment), all inside the guide gutter.
     */
    public static float[] guideLinePoints(float dataL, float rowMidY,
                                          float s) {
        float u = Math.max(0.2f, finiteOr(s, 1f));
        float nodeX = finiteOr(dataL, 0f) - 4f * u;
        float nodeY = finiteOr(rowMidY, 0f);
        float elbowX = nodeX - 17f * u;
        float bendX = elbowX - 8f * u;
        float bendY = nodeY - 17f * u;
        float tipY = bendY - 30f * u;
        return new float[]{nodeX, nodeY, elbowX, nodeY,
                bendX, bendY, bendX, tipY};
    }

    /** Guide-line fade: alpha 0..1 along the rising segment
     *  (t=0 at the bend, 1 at the tip) — bright at the bend,
     *  fully vanished at the tip, monotonic. */
    public static float guideFadeAlpha(float t) {
        float x = clamp(t, 0f, 1f);
        return (1f - x) * (1f - x);
    }

    /** Guide-line width taper along the rising segment (px):
     *  full width at the bend, hairline at the tip. */
    public static float guideFadeWidth(float t, float baseW) {
        float x = clamp(t, 0f, 1f);
        return Math.max(0.4f, finiteOr(baseW, 1f) * (1f - 0.75f * x));
    }

    /** Light-pulse position along a guide line: phase 0..1 maps
     *  node -> elbow -> bend -> tip by segment lengths, so the
     *  pulse travels at even speed and fades with the line.
     *  Returns {x, y, alpha01}. */
    public static float[] guidePulse(float[] pts, float phase) {
        float p = phase - (float) Math.floor(finiteOr(phase, 0f));
        float[] seg = new float[3];
        float total = 0f;
        for (int i = 0; i < 3; i++) {
            seg[i] = (float) Math.hypot(pts[i * 2 + 2] - pts[i * 2],
                    pts[i * 2 + 3] - pts[i * 2 + 1]);
            total += seg[i];
        }
        if (!(total > 0f)) return new float[]{pts[0], pts[1], 1f};
        float dist = p * total;
        for (int i = 0; i < 3; i++) {
            if (dist <= seg[i] || i == 2) {
                float f = seg[i] > 0f ? clamp(dist / seg[i], 0f, 1f) : 0f;
                float x = pts[i * 2] + (pts[i * 2 + 2] - pts[i * 2]) * f;
                float y = pts[i * 2 + 1]
                        + (pts[i * 2 + 3] - pts[i * 2 + 1]) * f;
                float alpha = i < 2 ? 1f : guideFadeAlpha(f);
                return new float[]{x, y, alpha};
            }
            dist -= seg[i];
        }
        return new float[]{pts[6], pts[7], 0f};
    }

    /** Speed-baseline curve Y (v2.23 right side): value 0 rests
     *  exactly ON the baseline, maxV rises amp px above it,
     *  clamped so spikes never leave the band. */
    public static float speedBaselineY(float v, float maxV,
                                       float baseY, float amp) {
        float m = Math.max(10f, finiteOr(maxV, 60f));
        float f = clamp(finiteOr(v, 0f) / m, 0f, 1f);
        return finiteOr(baseY, 0f) - f * Math.max(0f, finiteOr(amp, 0f));
    }


    // ================= v2.24 tray lines + module selection =================
    /** Selectable left-column / arc data modules (settings
     *  multi-select). Bit i of the persisted mask = module i. */
    public static final String[] MODULE_NAMES = {
            "本次里程", "平均速度", "最高速度", "航向", "海拔",
            "G 值", "电量", "定位状态", "时间"};
    public static final int MOD_TRIP = 0, MOD_AVG = 1, MOD_MAX = 2,
            MOD_HEAD = 3, MOD_ALT = 4, MOD_G = 5, MOD_BATT = 6,
            MOD_GPS = 7, MOD_CLOCK = 8, MODULE_COUNT = 9;
    public static final int MODULE_ALL =
            (1 << MODULE_COUNT) - 1;

    public static boolean moduleOn(int mask, int idx) {
        if (idx < 0 || idx >= MODULE_COUNT) return false;
        return (mask & (1 << idx)) != 0;
    }

    public static int moduleCount(int mask, int... idxs) {
        int n = 0;
        for (int i : idxs) if (moduleOn(mask, i)) n++;
        return n;
    }

    /**
     * v2.24 tray-line geometry (user correction: NOT a line
     * connecting modules — each datum gets ONE whole line under
     * it: a short bent/fading tail at the left, then a long flat
     * horizontal run that the number sits on, like a tray).
     * Returns {tailX,tailY, elbowX,lineY, endX,lineY} px for a
     * row spanning x..x+w with the tray at lineY. Invariants:
     * tail above-left of the elbow, flat run perfectly level,
     * end at the row's right edge.
     */
    public static float[] trayLinePoints(float x, float lineY,
                                         float w, float s) {
        float u = Math.max(0.2f, finiteOr(s, 1f));
        float x0 = finiteOr(x, 0f);
        float y = finiteOr(lineY, 0f);
        float ww = Math.max(40f * u, finiteOr(w, 120f * u));
        float elbowX = x0 + 20f * u;
        return new float[]{x0, y - 15f * u, elbowX, y,
                x0 + ww, y};
    }

    /**
     * v2.24 centred data column: header + N visible rows as one
     * group, vertically centred in the column (fewer selected
     * modules => the group floats to the middle, rows keep a
     * readable capped height instead of stretching). Returns
     * {headerH, firstRowTop, pitch, rowH, gap, groupTop} px
     * relative to the column top. All rows fit inside colH.
     */
    public static float[] centeredColumnLayout(float colH, float s,
                                               int rows) {
        float unit = Math.max(0.2f, finiteOr(s, 1f));
        float h = Math.max(120f * unit, finiteOr(colH, 340f * unit));
        int n = Math.max(0, rows);
        float headerH = 52f * unit;
        float gap = Math.max(5f * unit, h * 0.014f);
        float rowH = 46f * unit;
        if (n > 0) {
            float avail = h - headerH - gap * n;
            rowH = Math.min(rowH, avail / n);
            rowH = Math.max(30f * unit, rowH);
        }
        float groupH = headerH + (n > 0 ? gap + n * rowH
                + (n - 1) * gap : 0f);
        float groupTop = Math.max(0f, (h - groupH) / 2f);
        float firstTop = groupTop + headerH + gap;
        return new float[]{headerH, firstTop, rowH + gap, rowH,
                gap, groupTop};
    }

    /** v2.62 top nav bar rect: horizontal, TRULY flush
     *  against the top edge (y = 0, no gap), centred in the
     *  safe area, width fits count icons in a row (52dp
     *  items, 8dp gaps, 8dp end padding) and clamps inside
     *  the safe width. Returns {l,t,r,b} px. The bar is
     *  narrow enough that the speed disc/cabin and the map
     *  compass chip stay clear on both pages; the pure-page
     *  compass strip stays put and hides while it is open
     *  (v2.63, never pushed down into the dial). */
    public static float[] navTopBarRect(float w, float safeL,
                                        float safeR, float density,
                                        int count) {
        float dp = clamp(finiteOr(density, 2f), 0.75f, 4f);
        float ww = Math.max(320f, finiteOr(w, 2048f));
        float sl = clamp(finiteOr(safeL, 0f), 0f, ww * 0.3f);
        float sr = clamp(finiteOr(safeR, 0f), 0f, ww * 0.3f);
        int n = Math.max(1, count);
        float want = (n * 52f + (n - 1) * 8f + 16f) * dp;
        float avail = Math.max(120f * dp, ww - sl - sr - 16f * dp);
        float bw = Math.min(want, avail);
        float cx = sl + (ww - sl - sr) / 2f;
        return new float[]{cx - bw / 2f, 0f, cx + bw / 2f,
                NAV_BAR_H_DP * dp};
    }

    /** v2.28 slim nav bar: 4 icons each page — pure （风格轮换/
     *  地图/记录/设置）, map （纯仪表/风格轮换/记录/设置）; style
     *  switch on BOTH pages; 周边/历史/更多 moved into Settings.
     *  mode 1 = pure, 0 = map. */
    public static int navRailItemCount(int mode) {
        return 4;
    }

    /** v2.62 top-bar icon fit: item size (px) so the whole
     *  icon row fits the bar width with clear gaps; items
     *  shrink below 52dp only on narrow screens. Returns
     *  {itemWPx, itemHPx, gapPx, groupWidthPx}. */
    public static float[] navTopBarFit(float barWidthPx,
                                       float density, int count) {
        float dp = clamp(finiteOr(density, 2f), 0.75f, 4f);
        int n = Math.max(1, count);
        float avail = Math.max(80f * dp,
                finiteOr(barWidthPx, 248f * dp) - 16f * dp);
        float gap = 8f * dp;
        float itemW = Math.min(52f * dp,
                (avail - gap * (n - 1)) / n);
        if (itemW < 40f * dp) { // squeeze gaps before tiny icons
            gap = Math.max(3f * dp, (avail - 40f * dp * n)
                    / Math.max(1, n - 1));
            itemW = Math.min(52f * dp,
                    (avail - gap * (n - 1)) / n);
        }
        itemW = Math.max(30f * dp, itemW);
        float itemH = Math.min(44f * dp, NAV_BAR_H_DP * dp
                - 12f * dp);
        float group = itemW * n + gap * (n - 1);
        return new float[]{itemW, itemH, gap, group};
    }

    /** Left rail rect (position = 左边）: TRULY flush against
     *  the far-left screen edge (x = 0, no gap), 58dp wide,
     *  full height; the icon group centres vertically so a
     *  corner punch-hole never covers an icon. {l,t,r,b} px. */
    public static float[] navLeftRailRect(float h, float density) {
        float dp = clamp(finiteOr(density, 2f), 0.75f, 4f);
        return new float[]{0f, 0f, 58f * dp,
                Math.max(0f, finiteOr(h, 0f))};
    }

    /** Left-rail icon fit: item size (px) so the whole icon
     *  group fits the screen height and centres vertically.
     *  Items shrink below 44dp when many; gap shrinks first.
     *  Returns {itemPx, gapPx, groupHeightPx}. */
    public static float[] navLeftRailFit(float hPx, float density,
                                         int count) {
        float dp = clamp(finiteOr(density, 2f), 0.75f, 4f);
        float h = Math.max(120f * dp, finiteOr(hPx, 360f * dp));
        int n = Math.max(1, count);
        float avail = h - 16f * dp;
        float gap = 5f * dp;
        float item = Math.min(44f * dp, (avail - gap * (n - 1)) / n);
        if (item < 30f * dp) { // squeeze gaps before tiny icons
            gap = Math.max(2f * dp, (avail - 30f * dp * n)
                    / Math.max(1, n - 1));
            item = Math.min(44f * dp, (avail - gap * (n - 1)) / n);
        }
        item = Math.max(22f * dp, item);
        float group = item * n + gap * (n - 1);
        return new float[]{item, gap, group};
    }

    /** v2.26 speed-curve baseline Y: exactly the band middle
     *  (= screen vertical centre); curve rises above it, the
     *  speed label sits just below. */
    public static float speedBaselineCenterY(float top, float bot) {
        return (finiteOr(top, 0f) + finiteOr(bot, 0f)) / 2f;
    }

    /** Side-card column layout (v2.10): three cards per side with a
     *  guaranteed gap, fitted between the top pills and the bottom
     *  odometer bar. Previously card height was fixed at 62s while
     *  row pitch was 0.165*ah, so on the user's 2048x930 phone the
     *  cards overlapped each other (right 航向/海拔/G值 stack).
     *  Returns {firstCardTop, pitch, cardHeight, gap} in px, all
     *  relative to the safe-area top. Card height shrinks to fit;
     *  pitch is always cardHeight + gap, so overlap is impossible. */
    public static float[] sideCardLayout(float ah, float s,
                                         float menuFrac, float bottomBarYRel) {
        float menu = clamp(finiteOr(menuFrac, 0f), 0f, 1f);
        float top = Math.max(86f * s, ah * (0.225f - 0.015f * menu));
        float bottomLimit = bottomBarYRel - 22f * s;
        float gap = Math.max(8f * s, ah * 0.013f);
        float avail = Math.max(120f * s, bottomLimit - top);
        float cardH = Math.min(60f * s, (avail - 2f * gap) / 3f);
        cardH = Math.max(40f * s, cardH);
        float pitch = cardH + gap;
        return new float[]{top, pitch, cardH, gap};
    }

    /** Width available for a side parameter block without touching the arc. */
    public static float sideBlockWidth(float cx, float r, float edgeX, boolean left) {
        float arcEdge = left ? cx - r * 1.30f : cx + r * 1.30f;
        return Math.max(40f, left ? arcEdge - edgeX : edgeX - arcEdge);
    }

    // ================= v2.13 map chrome layout =================
    /** Module rect indices for {@link #mapChromeLayout}. Rects are
     *  {left, top, right, bottom} in px; an all-zero rect means the
     *  module does not exist in that layout/tier. */
    public static final int CH_COMPASS = 0, CH_CHIPS = 1, CH_HEADING = 2,
            CH_TIME = 3, CH_BATT = 4, CH_DISC = 5, CH_ARC = 6,
            CH_CONTROL = 7, CH_FOLLOW = 8, CH_ADDRESS = 9, CH_DOCK = 10,
            CH_TRAFFIC = 11, CH_BANNER = 12, CH_CABIN = 13,
            CH_SOURCE = 14, CH_OSMBANNER = 15, CH_NIGHT = 16,
            CH_COUNT = 17; // v2.27: 纯仪表 pill slot removed;
            // v2.29: CH_ADDRESS slot kept for index stability but
            // never assigned (bottom address/weather capsule gone)

    /** One computed map-page chrome layout: every module rect plus
     *  the vertical-arc parameters the scatter view draws from. */
    public static final class MapChrome {
        public final float[][] r = new float[CH_COUNT][4];
        public float unit;          // s = h/360 drawing unit
        public float arcAnchorX;    // arc line end x (middle bulges +26s)
        public float arcTop, arcBottom, arcItemH, arcItemW, arcGap;
    }

    private static void setRect(MapChrome c, int i,
                                float l, float t, float r, float b) {
        c.r[i][0] = l; c.r[i][1] = t; c.r[i][2] = r; c.r[i][3] = b;
    }

    /**
     * v2.13 unified map-page chrome geometry (user screenshot: in
     * scattered-full the vertical arc collided with the zoom/回到我
     * column, the top capsules pressed the arc, the heading capsule
     * sat on the speed disc, follow/address squeezed the dock).
     * One pure function now places every module for cabin/scatter x
     * full/minimal so the activity, map pane and scatter view share
     * a single source of truth; desktop tests assert pairwise
     * non-overlap inside the safe area at common landscape sizes.
     *
     * Scattered-full zones: top information band, speed disc
     * left below the band, follow on its own bottom-left row
     * (v2.29: no bottom address/weather capsule any more),
     * and (v2.28, rider's request) the vertical-arc block whole
     * at the FAR RIGHT edge with the zoom/回到我 column swapped
     * to its left. The arc keeps its v2.9 ")" inward opening.
     *
     * controlRightPx is the control column's right edge (scatter:
     * near the right screen edge; cabin: just left of the cabin) —
     * the activity interpolates it during the cabin<->scatter
     * transition so the column glides instead of jumping.
     */
    public static MapChrome mapChromeLayout(
            float w, float h, float safeL, float safeT, float safeR,
            float safeB, float density, boolean scatter, boolean minimal,
            boolean gaode, float cabinW, float controlRightPx) {
        return mapChromeLayout(w, h, safeL, safeT, safeR, safeB,
                density, scatter, minimal, gaode, cabinW,
                controlRightPx, minimal ? 8 : 6);
    }

    /** v2.24: arcCount = visible arc rows after the user's module
     *  selection; the arc span centres on that count. */
    public static MapChrome mapChromeLayout(
            float w, float h, float safeL, float safeT, float safeR,
            float safeB, float density, boolean scatter, boolean minimal,
            boolean gaode, float cabinW, float controlRightPx,
            int arcCount) {
        MapChrome c = new MapChrome();
        w = Math.max(320f, finiteOr(w, 320f));
        h = Math.max(240f, finiteOr(h, 240f));
        safeL = Math.max(0f, finiteOr(safeL, 0f));
        safeT = Math.max(0f, finiteOr(safeT, 0f));
        safeR = Math.max(0f, finiteOr(safeR, 0f));
        safeB = Math.max(0f, finiteOr(safeB, 0f));
        float dp = clamp(finiteOr(density, 2f), 0.75f, 4f);
        float s = c.unit = Math.max(1.6f, h / 360f);
        float marginL = safeL + 12f * s;
        float marginR = w - safeR - 12f * s;
        float top = safeT + 8f * dp;
        float bandH = 40f * dp;
        float bandBottom = top + bandH;
        // v2.24: bottom dock is GONE (icon rail) — modules use
        // the freed bottom space. v2.27: 纯仪表 pill also gone
        // (nav-rail gauge icon instead), follow sits bottom-left.
        float dockTop = h - safeB - 12f * dp;
        float gap = 8f * dp;

        // control column （缩放 +/- over 回到我）: far right edge in
        // scatter, just left of the cabin in cabin layout; vertically
        // centred but clamped clear of the top band and the dock
        float ctlW = 96f * dp, ctlH = 142f * dp;
        float ctlRight = clamp(finiteOr(controlRightPx, marginR),
                marginL + ctlW, w - safeR - 4f * dp);
        float ctlTop = clamp((h - ctlH) / 2f, bandBottom + 10f * s,
                Math.max(bandBottom + 10f * s, dockTop - 10f * s - ctlH));
        // v2.28 scatter-full: arc module moves to the far right
        // edge, control column swaps to its LEFT (set below once
        // the arc rect is known); cabin keeps the column here.
        if (!minimal && !scatter)
            setRect(c, CH_CONTROL, ctlRight - ctlW, ctlTop, ctlRight,
                    ctlTop + ctlH);

        if (!scatter) {
            // ---- cabin layout: data lives inside the cabin ----
            float cabinLeft = w - safeR - 10f * dp - Math.max(0f, cabinW);
            setRect(c, CH_CABIN, cabinLeft, safeT + 10f * dp,
                    w - safeR - 10f * dp, h - safeB - 10f * dp);
            if (!minimal) {
                topBand(c, marginL, ctlRight, top, bandH, gap, dp, s,
                        gaode, false);
                float folW = 118f * dp, folH = 40f * dp;
                float folX = marginL;
                setRect(c, CH_FOLLOW, folX, dockTop - folH,
                        folX + folW, dockTop);
            }
            trafficRects(c, marginL, ctlRight, minimal
                    ? safeT + 12f * s : bandBottom + 10f * s, dp, s);
            return c;
        }

        if (minimal) {
            // ---- scatter minimal: speed disc + vertical arc only ----
            float bottomMin = h - safeB - 14f * s;
            float discBottomMin = dockTop - 10f * s;
            float d = Math.min(176f * s,
                    (discBottomMin - (safeT + 10f * s)) * 0.72f);
            d = Math.max(90f * s, d);
            float cy = clamp(h * 0.50f, safeT + 62f * s + d / 2f,
                    discBottomMin - d / 2f);
            setRect(c, CH_DISC, marginL, cy - d / 2f,
                    marginL + d, cy + d / 2f);
            arcModule(c, marginR - 38f * s, safeT + 12f * s, bottomMin,
                    Math.max(1, arcCount), s);
            trafficRects(c, marginL + d, c.r[CH_ARC][0],
                    safeT + 12f * s, dp, s);
            return c;
        }

        // ---- scatter full ----
        topBand(c, marginL, marginR, top, bandH, gap, dp, s, gaode, true);

        // follow on its own bottom-left row (v2.29: the address
        // capsule that shared this row is removed; the freed
        // middle-bottom space simply shows the map)
        float folW = 118f * dp, folH = 40f * dp;
        float rowBottom = dockTop;
        float folX2 = marginL;
        setRect(c, CH_FOLLOW, folX2, rowBottom - folH,
                folX2 + folW, rowBottom);

        // speed disc below the top band, clear of heading + follow
        float discTopLimit = bandBottom + 12f * s;
        float discBottomLimit = rowBottom - folH - 10f * s;
        float d = Math.min(178f * s, discBottomLimit - discTopLimit);
        d = Math.max(90f * s, d);
        float cy = clamp(h * 0.47f, discTopLimit + d / 2f,
                discBottomLimit - d / 2f);
        setRect(c, CH_DISC, marginL, cy - d / 2f, marginL + d, cy + d / 2f);

        // v2.28: vertical-arc block whole at the FAR RIGHT edge
        // (user: 弧形那一块完整搬到最后面）, zoom/回到我 column
        // swapped to the arc's left with a clear gap
        arcModule(c, marginR - 38f * s, bandBottom + 12f * s,
                rowBottom, Math.max(1, arcCount), s);
        float ctlRightScatter = c.r[CH_ARC][0] - 12f * s;
        setRect(c, CH_CONTROL, ctlRightScatter - ctlW, ctlTop,
                ctlRightScatter, ctlTop + ctlH);

        trafficRects(c, marginL + d, c.r[CH_CONTROL][0],
                bandBottom + 10f * s, dp, s);
        return c;
    }

    /** Top information band. Scatter-full carries compass, chips,
     *  heading, clock and battery/GPS capsules (fallback map: banner,
     *  source, heading, clock, battery, night); cabin-full only the
     *  map controls. Desired widths scale down together when the
     *  band is narrower than the sum, so items never overlap. */
    private static void topBand(MapChrome c, float left, float right,
                                float top, float bandH, float gap,
                                float dp, float s, boolean gaode,
                                boolean scatter) {
        int[] idx;
        float[] want;
        if (scatter && gaode) {
            idx = new int[]{CH_COMPASS, CH_CHIPS, CH_HEADING, CH_TIME,
                    CH_BATT};
            want = new float[]{46f * dp, 174f * dp, 118f * s, 176f * s,
                    260f * s};
        } else if (scatter) {
            idx = new int[]{CH_OSMBANNER, CH_SOURCE, CH_HEADING, CH_TIME,
                    CH_BATT, CH_NIGHT};
            want = new float[]{132f * dp, 112f * dp, 118f * s, 176f * s,
                    260f * s, 76f * dp};
        } else if (gaode) {
            idx = new int[]{CH_COMPASS, CH_CHIPS};
            want = new float[]{46f * dp, 174f * dp};
        } else {
            idx = new int[]{CH_OSMBANNER, CH_SOURCE, CH_NIGHT};
            want = new float[]{132f * dp, 112f * dp, 76f * dp};
        }
        float sum = gap * (idx.length - 1);
        for (float v : want) sum += v;
        float avail = Math.max(80f, right - left);
        float scale = Math.min(1f, avail / sum);
        float x = left;
        for (int i = 0; i < idx.length; i++) {
            float iw = want[i] * scale;
            // last item right-aligns when there is slack
            float ix = (i == idx.length - 1 && scale >= 1f)
                    ? right - iw : x;
            setRect(c, idx[i], ix, top, ix + iw, top + bandH);
            x += iw + gap;
        }
    }

    /** Vertical arc module bounding rect + capsule metrics. The arc
     *  line ends anchor at anchorX, middle bulges 26s right, ticks
     *  reach 11s further; capsules (172s wide) stagger inside it. */
    private static void arcModule(MapChrome c, float anchorX,
                                  float availTop, float availBottom,
                                  int n, float s) {
        float gap = 5f * s;
        float itemH = Math.min(38f * s,
                (availBottom - availTop - (n - 1) * gap) / n);
        itemH = Math.max(24f * s, itemH);
        float totalH = n * itemH + (n - 1) * gap;
        float arcTop = clamp((availTop + availBottom - totalH) / 2f,
                availTop, Math.max(availTop, availBottom - totalH));
        c.arcAnchorX = anchorX;
        c.arcTop = arcTop;
        c.arcBottom = arcTop + totalH;
        c.arcItemH = itemH;
        c.arcItemW = 172f * s;
        c.arcGap = gap;
        setRect(c, CH_ARC, anchorX - 188f * s, arcTop - 6f * s,
                anchorX + 39f * s, c.arcBottom + 6f * s);
    }

    /** Traffic-light card + demo banner stacked in the free band
     *  between the disc/cabin and the arc/control column. Widths
     *  clamp to the band so they can never touch either side. */
    private static void trafficRects(MapChrome c, float freeLeft,
                                     float freeRight, float top,
                                     float dp, float s) {
        float freeW = Math.max(80f, freeRight - freeLeft - 16f * s);
        float tw = Math.min(190f * dp, freeW);
        float cx = (freeLeft + freeRight) / 2f;
        setRect(c, CH_TRAFFIC, cx - tw / 2f, top, cx + tw / 2f,
                top + 46f * dp);
        float bw = Math.min(184f * dp, freeW);
        float bTop = top + 46f * dp + 8f * s;
        setRect(c, CH_BANNER, cx - bw / 2f, bTop, cx + bw / 2f,
                bTop + 32f * dp);
    }
}
