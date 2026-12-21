package com.xiaonongxingchen.emotodash;

/**
 * Stationary / GPS-drift filter (v2.10). Pure Java, desktop-testable.
 *
 * Problem (user screenshots 2026-12-21): parked indoors-ish with
 * accuracy ±30-42 m and 0 satellites used, the fused location point
 * wandered, the provider-reported speed read 8 km/h, trip distance
 * kept growing (1.53 -> 1.57 km while switching pages) and avg/max
 * were polluted to 15 km/h. Switching pages made it worse and the
 * speed took a long time to come back to 0.
 *
 * Approach: a two-state machine with hysteresis.
 *  - STATIONARY (initial state): output speed is 0 and no distance
 *    accumulates. Position wander inside the accuracy radius is
 *    absorbed by periodically re-anchoring. Motion must be *proven*
 *    before anything counts (see confirm rules below).
 *  - MOVING: speed/distance count normally, but single-fix spikes
 *    are capped for max-speed recording, jump points re-anchor
 *    without counting, and dropping below ~2.5 km/h for ~1 s (or
 *    accelerometer-still + low speed) returns to STATIONARY so the
 *    display settles to 0 quickly.
 *
 * Motion confirmation (any rule, evaluated per fix):
 *  A. decent fix (accuracy <= 15 m) and GPS speed >= 4 km/h for
 *     3 consecutive fixes — slow riding still registers;
 *  B. displacement from the stationary anchor exceeds the drift
 *     gate max(12 m, 1.2 x accuracy, capped 60 m) with a sustained
 *     displacement speed >= 3.5 km/h — works even when the provider
 *     speed is untrustworthy (0 sats / poor accuracy), it just
 *     takes a few seconds longer;
 *  C. GPS speed >= 18 km/h on 2 consecutive fixes with at least
 *     8 m of real displacement — fast pull-away, drift cannot fake
 *     both;
 *  D. accelerometer says the phone is physically moving/vibrating
 *     (not still) and GPS speed >= 5 km/h with accuracy <= 35 m
 *     for 3 consecutive fixes.
 * Poor fixes (accuracy > 25 m or 0 satellites used) therefore need
 * displacement proof (B/C), not just a wandering provider speed.
 */
public final class MotionFilter {

    public static final class Result {
        public double speedKmh;          // display speed (0 parked)
        public double distanceM;         // distance to add this fix
        public boolean moving;           // confirmed-moving state
        public double recordableKmh;     // for max-speed, -1 = none
    }

    private boolean moving;
    private boolean hasAnchor;
    private double anchorLat, anchorLon;
    private long anchorMs;
    private boolean hasLast;
    private double lastLat, lastLon;
    private long lastMs;
    private double outSpeedKmh;
    private int confirmA, confirmC, confirmD, confirmB, stillCount;
    /** v2.17 speed sensitivity: proving fixes needed for rules
     *  A/B/D (2 = snappier pull-away, 3 = calm). Gates unchanged. */
    private int confirmFixes = 3;
    public void setConfirmFixes(int n) {
        confirmFixes = Math.max(2, Math.min(4, n));
    }

    public boolean isMoving() { return moving; }
    public double speedKmh() { return outSpeedKmh; }

    /** Page switch / GPS restart: forget the anchor so the position
     *  jump across the switch counts for nothing. Motion state is
     *  kept, so switching pages mid-ride does not zero the speed. */
    public void reanchor() {
        hasAnchor = false;
        confirmA = confirmC = confirmD = confirmB = 0;
        if (!moving) outSpeedKmh = 0;
    }

    /** Full reset (e.g. long GPS gap): back to parked until proven. */
    public void reset() {
        moving = false;
        hasAnchor = false;
        hasLast = false;
        outSpeedKmh = 0;
        prevRecordableBase = 0;
        pendingM = 0;
        confirmA = confirmC = confirmD = confirmB = stillCount = 0;
    }

    /**
     * Feed one location fix.
     * @param accuracyM  reported accuracy radius, <=0/NaN = unknown
     * @param satsUsed   satellites used in fix, -1 = unknown
     * @param gpsSpeedKmh provider speed, NaN = not reported
     * @param accelStill accelerometer-variance stillness verdict
     * @param accelKnown whether accelStill is meaningful yet
     */
    public Result onFix(double lat, double lon, double accuracyM,
                        int satsUsed, double gpsSpeedKmh,
                        boolean accelStill, boolean accelKnown,
                        long nowMs) {
        Result r = new Result();
        double acc = (accuracyM > 0 && accuracyM < 1000) ? accuracyM : 50;
        double gps = (gpsSpeedKmh >= 0 && gpsSpeedKmh <= 220)
                ? gpsSpeedKmh : Double.NaN;
        boolean poor = acc > 25 || satsUsed == 0;

        if (!hasLast) {
            setAnchor(lat, lon, nowMs);
            setLast(lat, lon, nowMs);
            r.speedKmh = outSpeedKmh = moving ? outSpeedKmh : 0;
            r.moving = moving;
            r.recordableKmh = -1;
            return r;
        }

        double dt = Math.max(0.05, (nowMs - lastMs) / 1000.0);
        if (dt > 15) {           // long gap: nothing across it counts
            boolean wasMoving = moving;
            reset();
            moving = wasMoving && !Double.isNaN(gps) && gps >= 5;
            setAnchor(lat, lon, nowMs);
            setLast(lat, lon, nowMs);
            r.speedKmh = outSpeedKmh = moving ? gps : 0;
            r.moving = moving;
            r.recordableKmh = -1;
            return r;
        }
        if (!hasAnchor) setAnchor(lastLat, lastLon, lastMs);

        double segM = haversineM(lastLat, lastLon, lat, lon);
        double segKmh = segM / dt * 3.6;
        double anchorM = haversineM(anchorLat, anchorLon, lat, lon);
        double anchorDt = Math.max(0.05, (nowMs - anchorMs) / 1000.0);
        double dispKmh = anchorM / anchorDt * 3.6;
        double gateM = clamp(acc * 1.2, 12, 60);

        if (!moving) {
            // ---- stationary: prove motion before counting anything
            confirmA = (!poor && acc <= 15 && !Double.isNaN(gps)
                    && gps >= 4) ? confirmA + 1 : 0;
            confirmC = (!Double.isNaN(gps) && gps >= 18 && anchorM >= 8)
                    ? confirmC + 1 : 0;
            confirmD = (accelKnown && !accelStill && acc <= 35
                    && !Double.isNaN(gps) && gps >= 5)
                    ? confirmD + 1 : 0;
            // Displacement proof must be sustained, and if the
            // accelerometer says the phone is physically still the
            // bar is much higher: wander inside the accuracy disc
            // can put single fixes a full gate away from the anchor,
            // but it cannot walk 2.2 gates in one direction.
            double dispGate = (accelKnown && accelStill)
                    ? gateM * 2.2 : gateM;
            confirmB = (anchorM >= dispGate && dispKmh >= 3.5
                    && dispKmh <= 80) ? confirmB + 1 : 0;
            boolean byDisplacement = confirmB >= confirmFixes;
            if (confirmA >= confirmFixes || confirmC >= 2
                    || confirmD >= confirmFixes || byDisplacement) {
                moving = true;
                stillCount = 0;
                // Count most of the proven displacement, minus a
                // drift allowance, so pull-away distance is not lost
                // but wander is not credited either.
                r.distanceM = Math.max(0, anchorM - gateM * 0.5);
                double v = !Double.isNaN(gps) ? gps : dispKmh;
                outSpeedKmh = clamp(v, 0, 220);
                setAnchor(lat, lon, nowMs);
                r.recordableKmh = recordable(outSpeedKmh, dt,
                        Math.max(dispKmh,
                                confirmA >= confirmFixes
                                        || confirmD >= confirmFixes
                                        ? outSpeedKmh : 0));
            } else {
                outSpeedKmh = 0;
                r.distanceM = 0;
                r.recordableKmh = -1;
                // Absorb slow wander: if the point drifted beyond
                // the gate too slowly to be riding, or the anchor
                // is old, move the anchor here and start over.
                if (anchorM >= gateM && dispKmh < 3.5) {
                    setAnchor(lat, lon, nowMs);
                    confirmA = confirmC = confirmD = confirmB = 0;
                }
            }
        } else {
            // ---- moving: count, with spike/jump protection
            boolean jump = segM > Math.max(80, acc * 4) && segKmh > 90;
            double v = !Double.isNaN(gps) ? gps : segKmh;
            if (jump) {
                // teleport / reacquire point: re-anchor, count
                // nothing, keep previous speed briefly
                setAnchor(lat, lon, nowMs);
                r.distanceM = 0;
                r.recordableKmh = -1;
            } else {
                if (segKmh <= 198) {                  // <= 55 m/s
                    // accumulate small segments so slow riding
                    // (0.55 m/fix at 4 km/h) is not rounded away
                    pendingM += acc > 20 ? Math.max(0, segM - 0.3) : segM;
                    if (pendingM >= 2) {
                        r.distanceM = pendingM;
                        pendingM = 0;
                    }
                }
                // speed: trust provider speed, but a lone spike far
                // above both previous speed and displacement speed
                // is clamped toward the displacement evidence
                double plausible = Math.max(segKmh, dispKmh) + 18;
                if (!Double.isNaN(gps) && gps > plausible
                        && gps > outSpeedKmh + 25) {
                    v = Math.max(outSpeedKmh, plausible);
                }
                outSpeedKmh = clamp(v, 0, 220);
                r.recordableKmh = recordable(outSpeedKmh, dt, 0);
                // keep anchor fresh for displacement evidence
                if (anchorDt > 4) setAnchor(lat, lon, nowMs);
            }
            // ---- exit to stationary (hysteresis + ~1 s sustain)
            boolean slow = outSpeedKmh < 2.5 && segKmh < 4;
            boolean stillPhone = accelKnown && accelStill
                    && outSpeedKmh < 4;
            if (slow || stillPhone) {
                stillCount += stillPhone ? 2 : 1;
                if (stillCount >= 2) {
                    moving = false;
                    outSpeedKmh = 0;
                    r.distanceM = 0;
                    r.recordableKmh = -1;
                    confirmA = confirmC = confirmD = confirmB = 0;
                    setAnchor(lat, lon, nowMs);
                }
            } else {
                stillCount = 0;
            }
        }

        setLast(lat, lon, nowMs);
        r.speedKmh = outSpeedKmh;
        r.moving = moving;
        return r;
    }

    /** Max-speed recording cap: speed may only be recorded up to
     *  previous output + plausible acceleration, so a one-fix spike
     *  never becomes the recorded maximum. */
    private double recordable(double v, double dt, double evidenceKmh) {
        if (v <= 0) return -1;
        double cap = Math.max(prevRecordableBase, evidenceKmh)
                + 30 * dt + 5;
        double rec = Math.min(v, cap);
        // A sustained real speed records fully within a fix or two
        // (the base follows it); a spike that immediately falls
        // back only ever records the cap.
        prevRecordableBase = v;
        return rec;
    }
    private double prevRecordableBase;
    private double pendingM; // sub-threshold segments, slow riding

    private void setAnchor(double lat, double lon, long ms) {
        anchorLat = lat; anchorLon = lon; anchorMs = ms;
        hasAnchor = true;
    }
    private void setLast(double lat, double lon, long ms) {
        lastLat = lat; lastLon = lon; lastMs = ms;
        hasLast = true;
    }

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static double haversineM(double lat1, double lon1,
                                    double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371000.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
