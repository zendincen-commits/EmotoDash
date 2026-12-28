package com.xiaonongxingchen.emotodash;

/**
 * v2.17 responsiveness settings (pure Java, desktop-testable).
 *
 * Rider feedback: real-ride speed felt very delayed, and the
 * extreme-style particles did not speed up / fall back fast enough
 * under acceleration and braking. The lag chain was: GPS fixes at
 * ~1 Hz, motion confirmation needing 3 fixes, a soft speed spring,
 * then acceleration derived from that spring with another 0.35 s
 * smoothing layer — particles ate an acceleration signal roughly
 * a second old.
 *
 * Two independent 0..100 sliders (Settings -> 仪表）:
 *  - speed sensitivity: display smoothing tau, motion-confirmation
 *    fix count, acceleration-estimate tau and the lead-prediction
 *    horizon that compensates GPS Doppler lag;
 *  - effect sensitivity: envelope attack/decay tau scale and the
 *    gain mapping acceleration -> particle intensity/flow, tunnel
 *    rings, arc fill, waveform and moon/lean spring stiffness.
 * Defaults (75/75, "均衡偏灵敏", raised a notch in v2.18) are already much faster than
 * v2.16; 100 is near follow-the-hand, 0 is the old calm feel.
 * Stationary safety does NOT depend on these: parked display is
 * hard-zeroed by MotionFilter at every setting.
 */
public final class Sensitivity {
    private Sensitivity() {}

    public static final int DEFAULT_SPEED = 75;
    public static final int DEFAULT_FX = 75;
    public static final int DEFAULT_ACCEL_FX = 75;
    public static final int DEFAULT_BRAKE_FX = 75;
    /** Presets {稳定， 均衡， 灵敏} applied to both sliders. */
    public static final int[] PRESETS = {35, 75, 95};
    public static final String[] PRESET_NAMES = {"稳定", "均衡", "灵敏"};

    public static int clamp(int s) { return Math.max(0, Math.min(100, s)); }
    private static float f(int s) { return clamp(s) / 100f; }
    /** Exponential interpolation between lo (s=0) and hi (s=100). */
    private static float expLerp(float lo, float hi, int s) {
        return lo * (float) Math.pow(hi / lo, f(s));
    }

    // ---------------- speed sensitivity ----------------
    /** Display-speed smoothing time constant (s): 0.45 -> 0.055. */
    public static float speedTau(int s) { return expLerp(0.45f, 0.055f, s); }

    /** Pure-dashboard speed spring stiffness: 20 -> 110 (zeta ~0.95,
     *  so higher = snappier settle, still no visible overshoot). */
    public static float speedSpringK(int s) { return expLerp(20f, 110f, s); }

    /** Acceleration-estimate smoothing tau (s): 0.38 -> 0.09. */
    public static float accelTau(int s) { return expLerp(0.38f, 0.09f, s); }

    /** Consecutive proving fixes MotionFilter needs to confirm
     *  motion (rules A/B/D): calm 3, default+ 2. Rule C (fast
     *  pull-away) is always 2. Drift safety is unchanged: the
     *  displacement/accuracy gates themselves do not move. */
    public static int confirmFixes(int s) { return clamp(s) >= 45 ? 2 : 3; }

    /** Lead-prediction horizon (s) compensating GPS speed lag:
     *  0.10 -> 0.80. Display = GPS speed + fused accel * lead,
     *  capped by predictCapKmh so it can never run away. */
    public static float predictHorizon(int s) { return expLerp(0.10f, 0.80f, s); }

    /** Max km/h the prediction may lead/lag the GPS speed by. */
    public static float predictCapKmh(int s) { return 2.5f + 9.5f * f(s); }

    /**
     * Predicted display speed between GPS fixes.
     * @param baseKmh   MotionFilter output speed (0 when parked)
     * @param accelKmhS fused acceleration estimate (GPS diff + IMU)
     * @param ageSec    seconds since the last GPS fix
     * @param moving    confirmed-moving state; parked is hard 0 at
     *                  every sensitivity, prediction never invents
     *                  motion out of drift
     */
    public static float predictSpeed(float baseKmh, float accelKmhS,
                                     float ageSec, int s, boolean moving) {
        if (!moving) return 0f;
        float base = DashMath.clamp(DashMath.finiteOr(baseKmh, 0f), 0f, 220f);
        float acc = DashMath.clamp(DashMath.finiteOr(accelKmhS, 0f), -45f, 45f);
        float horizon = predictHorizon(s);
        // Lead compensates chipset Doppler lag; extrapolation across
        // the fix gap keeps the number moving instead of stepping
        // once a second. Total lead time is bounded by the horizon
        // plus a fraction, and the km/h delta by the cap.
        float leadSec = horizon * 0.65f
                + Math.min(Math.max(0f, DashMath.finiteOr(ageSec, 0f)), horizon);
        float delta = DashMath.clamp(acc * leadSec,
                -predictCapKmh(s), predictCapKmh(s));
        return DashMath.clamp(base + delta, 0f, 220f);
    }

    /** Fuse GPS-difference acceleration with IMU longitudinal
     *  acceleration (km/h/s). IMU reacts ~instantly to throttle /
     *  brake but is noisy and tilt-sensitive, so it only ever
     *  blends in while moving and fresh; GPS keeps it honest. */
    public static float fuseAccel(float gpsAccelKmhS, float imuAccelKmhS,
                                  boolean imuFresh, boolean moving) {
        float gps = DashMath.clamp(DashMath.finiteOr(gpsAccelKmhS, 0f), -45f, 45f);
        if (!moving || !imuFresh) return gps;
        float imu = DashMath.clamp(DashMath.finiteOr(imuAccelKmhS, 0f), -45f, 45f);
        // Deadband: mount vibration / slight tilt must not steer it.
        if (Math.abs(imu) < 1.2f) imu = 0f;
        return DashMath.clamp(0.55f * gps + 0.45f * imu, -45f, 45f);
    }

    // ---------------- effect sensitivity ----------------
    /** Envelope attack/decay tau multiplier: 1.70 -> 0.28
     *  (default 65 -> ~0.52, about twice as fast as v2.16). */
    public static float fxTauScale(int s) { return expLerp(1.70f, 0.28f, s); }

    /** Acceleration -> effect gain: 0.75 -> 2.10 (default ~1.51).
     *  Scales particle intensity target, particle flow, tunnel
     *  ring rate and arc-fill surge. Amplitude ceilings unchanged. */
    public static float fxGain(int s) { return expLerp(0.75f, 2.10f, s); }

    /** Lean/moon spring stiffness multiplier: 0.7 -> 1.9. Response
     *  speed only — travel amplitude is untouched. */
    public static float leanSpringScale(int s) { return expLerp(0.7f, 1.9f, s); }

    // ---- v2.71 separate accel/brake animation sensitivity ----
    // v2.72 recalibration: rider reported brake animation too
    // sensitive and the slider felt useless. The v2.71 range
    // (threshold 2.4 -> 0.30, default ~0.5) meant even slider=0
    // triggered on ordinary coast/road-noise decel, and the
    // lifted floor in the curve made every trigger obvious.
    // Now the range is wide enough that 0 is genuinely calm
    // (coast ~1.5-3 never triggers), default 75 starts at
    // ~1.0 (coast faint, light brake clear), 100 starts at
    // 0.6 for riders who want coast to show.
    /** Decel (km/h/s) where brake animation starts: 4.5 -> 0.6. */
    public static float brakeThreshold(int s) { return expLerp(4.5f, 0.6f, s); }
    /** Decel for full brake animation: 30 -> 7 (default ~10). */
    public static float brakeFull(int s) { return expLerp(30f, 7f, s); }
    /** Accel (km/h/s) where accel animation starts: 3.0 -> 0.4
     *  (default ~0.67; slider 0 genuinely calm too). */
    public static float accelThreshold(int s) { return expLerp(3.0f, 0.4f, s); }
    /** Accel for full accel animation: 20 -> 6.5 (default ~8.6). */
    public static float accelFull(int s) { return expLerp(20f, 6.5f, s); }

    /** Music waveform envelope rate multiplier: 0.7 -> 2.2. */
    public static float waveRateScale(int s) { return expLerp(0.7f, 2.2f, s); }
}
