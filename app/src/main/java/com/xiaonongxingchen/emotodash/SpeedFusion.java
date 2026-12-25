package com.xiaonongxingchen.emotodash;

/**
 * v2.18 IMU-led speed fusion (pure Java, desktop-testable).
 *
 * Rider feedback on v2.17: speed still felt laggy, the digit
 * sometimes flickered rapidly, and the braking particle effect
 * never appeared because an e-moto simply does not decelerate
 * hard enough to reach the old G-based threshold. Asked: "can
 * speed be computed from sensors only?"
 *
 * Answer implemented here: not sensors ONLY — integrating an
 * accelerometer drifts within seconds (bias, tilt, vibration).
 * Instead the IMU leads and GPS anchors (complementary filter):
 *  - between GPS fixes (~1 Hz) the longitudinal accelerometer is
 *    integrated at sensor rate (~50-100 Hz), so throttle/brake
 *    moves the number within a frame or two;
 *  - each GPS fix pulls the fused speed back toward truth with a
 *    gain that grows with fix quality and speed sensitivity, and
 *    nudges the IMU bias estimate so drift stays bounded;
 *  - the longitudinal axis scale/sign self-calibrates during
 *    clear GPS acceleration segments (mount orientation varies),
 *    persisted across restarts;
 *  - parked = zero-velocity update (ZUPT): speed is pinned to 0
 *    and the bias relearns the at-rest reading, so stationary
 *    steady-0 and no-drift-mileage never regress. Mileage itself
 *    still comes from GPS displacement in MotionFilter only.
 */
public final class SpeedFusion {
    private float vKmh;          // fused speed
    private float accelKmhS;     // fused acceleration (IMU-led)
    private float imuRawEma;     // raw forward accel EMA, km/h/s
    private float biasKmhS;      // learned at-rest offset
    private float scale = 1f;    // signed axis calibration
    private float gpsAccelKmhS;  // last GPS-difference accel
    private boolean imuSeen;
    private boolean gpsAnchored;
    // v2.54 provisional launch speed (display only): while
    // MotionFilter still needs 2 GPS fixes to prove motion
    // (~2 s at 1 Hz), the old code pinned fused speed to 0
    // (ZUPT) and then snapped k=1 to the first confirmed GPS
    // speed — rider: "加速延迟，反应过来一下就到10". Other
    // dashboards (GPS+IMU Kalman speedometers) predict with
    // the accelerometer between fixes and compensate GPS
    // latency instead of waiting for proof. Here: sustained
    // forward IMU accel while stationary integrates a capped
    // provisional speed for the DISPLAY only (mileage/max/
    // recording still wait for MotionFilter proof); GPS
    // confirmation seeds fusion from it (no snap), and if no
    // confirmation arrives it decays back to steady 0.
    private float lastAccuracyM = -1f; // v2.54 GPS quality
    private float launchKmh;
    private float launchSustainSec;
    private float launchAgeSec;
    public float launchKmh() { return launchKmh; }

    public float speedKmh() { return vKmh; }
    public float biasKmhS() { return biasKmhS; }
    public float scale() { return scale; }
    public boolean imuSeen() { return imuSeen; }

    public void restoreCalibration(float savedScale, float savedBias) {
        if (Float.isFinite(savedScale) && Math.abs(savedScale) >= 0.4f
                && Math.abs(savedScale) <= 1.8f) scale = savedScale;
        if (Float.isFinite(savedBias))
            biasKmhS = DashMath.clamp(savedBias, -6f, 6f);
    }

    /** Lean calibration moment: bike upright and still, so the
     *  current IMU reading is pure bias — snap to it. */
    public void snapBiasToRest() {
        if (imuSeen) biasKmhS = DashMath.clamp(scale * imuRawEma, -6f, 6f);
    }

    /**
     * One IMU sample. rawForwardMs2 is linear acceleration
     * projected on the heading axis (+ = speeding up).
     */
    public void onImu(float rawForwardMs2, float dtSec,
                      boolean moving, int speedSens) {
        if (!Float.isFinite(rawForwardMs2)) return;
        float raw = DashMath.clamp(rawForwardMs2 * 3.6f, -30f, 30f);
        float dt = DashMath.clamp(DashMath.finiteOr(dtSec, 0.02f), 0f, 0.1f);
        imuSeen = true;
        // Fast EMA: mount vibration averaged, throttle step kept.
        // v2.54: poor GPS accuracy -> accelerometer carries
        // more weight (shorter tau, lower deadband below, GPS
        // anchor gain cut in onGps): rider noted flicker/lag
        // is worst when positioning is inaccurate.
        boolean poorGps = lastAccuracyM > 15f;
        float tau = 0.05f + 0.10f * (1f - Sensitivity.clamp(speedSens) / 100f);
        if (poorGps) tau *= 0.6f;
        imuRawEma += DashMath.smoothAlpha(Math.max(dt, 0.005f), tau)
                * (raw - imuRawEma);
        float a = scale * imuRawEma - biasKmhS;
        if (!moving) {
            // ZUPT: pin fused speed, relearn bias at rest.
            // v2.54: but integrate a provisional launch speed
            // for display when forward accel is sustained
            // (throttle pull-away), capped so handling the
            // phone / vibration can never fake real speed.
            // v2.70: rider still saw 0 for a while + no accel
            // animation. Causes: 2.0 km/h/s threshold is high
            // for a gentle e-moto pull-away, 0.15 s sustain
            // discarded the first integral, and bias learning
            // below chased the launch accel itself. Now a
            // lower threshold, shorter sustain, and the
            // sustain integral is kept (candidate), so the
            // digit starts moving ~0.08 s after throttle.
            if (a >= 1.1f) {
                launchSustainSec += Math.max(dt, 0.005f);
                if (launchSustainSec >= 0.08f) {
                    launchKmh = DashMath.clamp(
                            launchKmh + a * Math.max(dt, 0.005f)
                                    + (launchKmh == 0f
                                       ? a * launchSustainSec * 0.5f
                                       : 0f),
                            0f, 14f);
                    launchAgeSec = 0f;
                }
            } else if (a >= 0.7f && launchKmh > 0f) {
                // gentle continued pull-away keeps integrating
                launchKmh = DashMath.clamp(
                        launchKmh + a * dt, 0f, 14f);
                launchAgeSec = 0f;
            } else {
                launchSustainSec = 0f;
                launchAgeSec += Math.max(dt, 0.005f);
                // unconfirmed: bleed back to steady 0
                float decay = launchAgeSec > 1.2f ? 14f : 5f;
                launchKmh = Math.max(0f, launchKmh - decay * dt);
                if (a < -1.0f)
                    launchKmh = Math.max(0f,
                            launchKmh + a * dt);
            }
            vKmh = 0f;
            // accel effect follows the launch too (was pinned 0
            // until GPS proof, so particles answered late)
            // v2.70: particles answer the throttle at once,
            // not only after provisional speed passes 0.5.
            float aTarget = a > 0.6f || launchKmh > 0.5f
                    ? DashMath.clamp(a, -25f, 25f) : 0f;
            accelKmhS += DashMath.smoothAlpha(Math.max(dt, 0.005f), 0.08f)
                    * (aTarget - accelKmhS);
            // v2.70: only learn bias near rest. Learning
            // during pull-away (0.02/sample at ~100 Hz)
            // absorbed the launch accel into bias within
            // ~0.5 s, cancelling the provisional speed.
            if (Math.abs(a) < 0.8f) {
                biasKmhS += 0.02f * (scale * imuRawEma - biasKmhS);
                biasKmhS = DashMath.clamp(biasKmhS, -6f, 6f);
            }
            return;
        }
        launchKmh = 0f; launchSustainSec = 0f; launchAgeSec = 0f;
        // v2.71: asymmetric deadband — braking/coast decel is
        // small on an e-moto and the old symmetric 0.45 erased
        // light-brake signal before the effect ever saw it
        // ("刹车时有时候触发不了"). Negative side keeps 0.18.
        float deadband = a < 0f ? 0.18f : (poorGps ? 0.25f : 0.45f);
        if (Math.abs(a) < deadband) a = 0f; // vibration/tilt deadband
        a = DashMath.clamp(a, -25f, 25f);
        vKmh = DashMath.clamp(vKmh + a * dt, 0f, 220f);
        float aTau = Sensitivity.accelTau(speedSens) * 0.55f;
        accelKmhS += DashMath.smoothAlpha(Math.max(dt, 0.005f), aTau)
                * (a - accelKmhS);
    }

    /**
     * GPS anchor. gpsAccelKmhS is the GPS-difference acceleration
     * estimate (for axis self-calibration); accuracyM < 0 unknown.
     */
    public void onGps(float gpsKmh, float accuracyM, boolean moving,
                      int speedSens, float gpsAccel) {
        lastAccuracyM = accuracyM;
        gpsAccelKmhS = DashMath.clamp(
                DashMath.finiteOr(gpsAccel, 0f), -45f, 45f);
        if (!moving) {
            vKmh = 0f;
            // v2.70: an unconfirmed GPS fix must not zero the
            // launch accel effect every second.
            if (launchKmh <= 0f) accelKmhS = 0f;
            return;
        }
        float gps = DashMath.clamp(DashMath.finiteOr(gpsKmh, 0f), 0f, 220f);
        float sensF = Sensitivity.clamp(speedSens) / 100f;
        float k = 0.40f + 0.45f * sensF;         // 0.40..0.85
        // v2.54: inaccurate positioning -> trust IMU more,
        // GPS anchor pulls much less (was 0.45/0.7/0.8)
        if (accuracyM > 30f) k *= 0.22f;
        else if (accuracyM > 15f) k *= 0.45f;
        else if (accuracyM < 0f) k *= 0.6f;
        float err = gps - vKmh;
        // v2.54: small anchor errors are mostly GPS noise /
        // latency sawtooth (digit flicker ~25 km/h) — pull
        // gently; large errors still anchor hard.
        if (gpsAnchored && Math.abs(err) < 2.5f) k *= 0.45f;
        // v2.54: first confirmed fix seeds from the provisional
        // launch speed and blends (k<1) instead of snapping
        // 0 -> GPS speed in one frame; GPS latency means the
        // fix already trails the IMU estimate.
        if (!gpsAnchored && launchKmh > 0.5f) {
            vKmh = launchKmh;
            err = gps - vKmh;
            k = Math.max(k, 0.55f);
        } else if (!gpsAnchored) k = 1f;
        else if (Math.abs(err) > 25f) k = Math.max(k, 0.92f);
        launchKmh = 0f;
        gpsAnchored = true;
        vKmh = DashMath.clamp(vKmh + k * err, 0f, 220f);
        // Bias learning: fused speed persistently above GPS means
        // the IMU over-reads; raise bias (subtracted) to compensate.
        float biasRate = accuracyM > 15f ? 0.008f : 0.03f;
        biasKmhS = DashMath.clamp(biasKmhS - biasRate * err, -6f, 6f);
        // Axis self-calibration on clear acceleration segments:
        // scale that maps raw IMU onto GPS acceleration, sign
        // included (a flipped mount converges to negative scale).
        if (imuSeen && accuracyM >= 0f && accuracyM <= 20f
                && Math.abs(gpsAccelKmhS) > 2.5f
                && Math.abs(imuRawEma) > Math.max(2f, 0.6f * Math.abs(gpsAccelKmhS))) {
            float inst = (gpsAccelKmhS + biasKmhS) / imuRawEma;
            if (Math.abs(inst) >= 0.4f && Math.abs(inst) <= 1.8f) {
                scale += 0.10f * (inst - scale);
                // magnitude floor, but never block a sign flip
                // being learned (flipped mount crossing zero)
                if (Math.abs(scale) < 0.4f && (scale < 0) == (inst < 0))
                    scale = (scale < 0 ? -0.4f : 0.4f);
            }
            scale = DashMath.clamp(scale, -1.8f, 1.8f);
        }
    }

    /** Fused acceleration for effects: IMU-led, GPS keeps honest. */
    public float accelKmhS(boolean imuFresh) {
        if (!imuFresh) return gpsAccelKmhS;
        // v2.71: while braking, laggy 1 Hz GPS accel (still
        // positive from before the brake) diluted/cancelled the
        // IMU decel — weight IMU higher on the negative side so
        // brake onset is not averaged away.
        float w = accelKmhS < 0f ? 0.90f : 0.78f;
        return DashMath.clamp(w * accelKmhS + (1f - w) * gpsAccelKmhS,
                -45f, 45f);
    }

    // ---------- e-moto effect thresholds (v2.18) ----------
    /**
     * Braking-effect strength 0..1 on an e-moto scale. The old
     * law needed decel beyond 5 km/h/s before ANY red appeared
     * and ~19 for full — a city e-moto braking normally lives at
     * 2-8, so the rider never saw it. Now: any sustained slowdown
     * past ~0.8 km/h/s (incl. throttle-off coast) tints faintly,
     * -2 light brake is clearly visible, -8 strong, -15 full.
     */
    public static float brakeTarget(float accelKmhS, float speedKmh) {
        return brakeTarget(accelKmhS, speedKmh,
                Sensitivity.DEFAULT_BRAKE_FX);
    }

    /** v2.71 brake animation law, sensitivity-driven: threshold
     *  and full-scale come from the brake slider, and crossing
     *  the threshold already yields a clearly visible tint
     *  (lifted floor, envelope smooths the step) instead of the
     *  old near-invisible sqrt toe that made light braking
     *  look untriggered. Coast (~1-1.5) shows, light brake
     *  (~2-3) is obvious, hard brake saturates. */
    public static float brakeTarget(float accelKmhS, float speedKmh,
                                    int brakeSens) {
        float decel = -DashMath.finiteOr(accelKmhS, 0f);
        float thr = Sensitivity.brakeThreshold(brakeSens);
        if (speedKmh < 2f || decel <= thr) return 0f;
        float full = Math.max(thr + 1f, Sensitivity.brakeFull(brakeSens));
        float f = DashMath.clamp((decel - thr) / (full - thr), 0f, 1f);
        return DashMath.clamp(0.22f + 0.78f * (float) Math.sqrt(f), 0f, 1f);
    }

    /** Acceleration-effect strength 0..1, same e-moto scale:
     *  a gentle throttle twist (+2) already answers. */
    public static float accelTarget(float accelKmhS) {
        return accelTarget(accelKmhS, Sensitivity.DEFAULT_ACCEL_FX);
    }

    /** v2.71 accel animation law, sensitivity-driven (own
     *  slider, separate from brake). */
    public static float accelTarget(float accelKmhS, int accelSens) {
        float a = DashMath.finiteOr(accelKmhS, 0f);
        float thr = Sensitivity.accelThreshold(accelSens);
        if (a <= thr) return 0f;
        float full = Math.max(thr + 1f, Sensitivity.accelFull(accelSens));
        float f = DashMath.clamp((a - thr) / (full - thr), 0f, 1f);
        return DashMath.clamp(0.15f + 0.85f * (float) Math.sqrt(f), 0f, 1f);
    }

    // ---------- digit anti-flicker ----------
    /**
     * Integer speed digit with hysteresis + sustain + rate limit.
     * The continuous value (arc/needle) stays smooth; only the
     * printed digit is stabilised, so 30.4<->30.7 GPS wobble no
     * longer strobes 30/31, while real acceleration (digit must
     * move several km/h) passes immediately.
     */
    public static final class Digit {
        private int shown = -1;
        private int candidate = -1;
        private long candidateSinceMs;
        private long lastSwitchMs;
        private int lastSwitchDir; // v2.54 +1/-1 of last change

        public int update(float vKmh, long nowMs, float accuracyM) {
            float v = DashMath.clamp(DashMath.finiteOr(vKmh, 0f), 0f, 220f);
            if (shown < 0 || v < 0.6f) {
                shown = Math.round(v);
                candidate = -1;
                lastSwitchMs = nowMs;
                return shown;
            }
            int want = Math.round(v);
            if (want == shown) { candidate = -1; return shown; }
            int dir = want > shown ? 1 : -1;
            float dist = Math.abs(v - shown);
            if (dist >= 2.2f) {
                // Real speed change: move now, rate-limited to a
                // plausible e-moto slew (~14 km/h per second).
                long elapsed = Math.max(0, nowMs - lastSwitchMs);
                int allowed = 1 + (int) (elapsed / 70);
                int step = Math.min(Math.abs(want - shown), allowed);
                shown += want > shown ? step : -step;
                lastSwitchDir = dir;
                candidate = -1;
                lastSwitchMs = nowMs;
                return shown;
            }
            // ±1 zone: require crossing a hysteresis band beyond
            // the .5 boundary, sustained briefly. Poor accuracy
            // widens the band and the sustain time.
            // v2.54 rider: around 25 km/h the digit flicked back
            // and forth — IMU integration + 1 Hz GPS anchoring
            // sawtooths the fused value across the .5 boundary.
            // A REVERSAL of the last switch direction is
            // almost always that sawtooth, not real speed
            // change: demand a wider band + longer sustain.
            // Same-direction moves (real accel/decel trend)
            // keep the fast path, so no added lag.
            boolean poor = accuracyM > 25f;
            boolean reversal = lastSwitchDir != 0
                    && dir != lastSwitchDir;
            float band = poor ? 0.88f : 0.75f;
            long sustainMs = poor ? 200 : 110;
            if (reversal) {
                band = Math.max(band, 1.15f);
                sustainMs = Math.max(sustainMs, 650);
                // minimum dwell: a ±1 reversal sooner than
                // 1.4 s after the last switch is sawtooth;
                // real decel reaches the dist>=2.2 fast path
                if (nowMs - lastSwitchMs < 1400) {
                    candidate = -1;
                    return shown;
                }
            }
            if (dist < band) { candidate = -1; return shown; }
            if (candidate != want) {
                candidate = want;
                candidateSinceMs = nowMs;
                return shown;
            }
            if (nowMs - candidateSinceMs >= sustainMs) {
                shown = want;
                lastSwitchDir = dir;
                candidate = -1;
                lastSwitchMs = nowMs;
            }
            return shown;
        }

        public int shown() { return Math.max(0, shown); }

        /** v2.19: forget the shown digit (demo start/stop) so the
         *  next update snaps straight to the new source instead of
         *  rate-limiting down from a stale demo/real value. */
        public void reset() {
            shown = -1; candidate = -1;
            candidateSinceMs = 0; lastSwitchMs = 0;
            lastSwitchDir = 0;
        }
    }
}
