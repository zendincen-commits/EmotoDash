package com.xiaonongxingchen.emotodash;

/**
 * Pure lean/pitch math for a landscape-mounted phone. No Android deps so it
 * can be unit-tested on a desktop JVM (tests/LeanMathTest.java).
 *
 * Convention: rotation matrix R (row-major, as produced by
 * SensorManager.getRotationMatrix + remapCoordinateSystem for the current
 * display rotation) maps SCREEN coordinates to world coordinates
 * (X east, Y north, Z up). Screen axes: X right, Y up, Z out of screen
 * toward the rider.
 *
 * The world "up" vector expressed in screen coordinates is the third row
 * of R: u = (R[6], R[7], R[8]).
 *  - Upright bike, screen vertical: u = (0, 1, 0) -> lean 0.
 *  - Lean right by theta (top of bike/screen tilts to rider's right):
 *    u = (-sin theta, cos theta, 0) -> lean = atan2(-u.x, u.y) = +theta.
 *  - Phone flat face-up: u = (0, 0, 1) -> lean undefined -> invalid.
 */
public final class LeanMath {
    private LeanMath() {}

    public static final float MAX_PLAUSIBLE_LEAN = 60f;

    /** Returns {leanDeg (+right), pitchDeg, valid(1/0)} from a remapped
     *  row-major rotation matrix (length 9 or 16). */
    public static float[] leanPitchFromMatrix(float[] r) {
        if (r == null || r.length < 9) return new float[]{0f, 0f, 0f};
        return leanPitchFromUp(r[6], r[7], r[8]);
    }

    /** Returns {leanDeg (+right), pitchDeg, valid(1/0)} from the world-up
     *  vector expressed in screen coordinates. */
    public static float[] leanPitchFromUp(float ux, float uy, float uz) {
        double inPlane = Math.hypot(ux, uy);
        // Screen nearly horizontal (flat on table / facing sky or ground):
        // lean around the forward axis is meaningless.
        boolean valid = inPlane > 0.35;
        float lean = (float) Math.toDegrees(Math.atan2(-ux, uy));
        float pitch = (float) Math.toDegrees(Math.atan2(-uz, uy));
        if (!valid) lean = 0f;
        return new float[]{lean, pitch, valid ? 1f : 0f};
    }

    public static float wrapDeg(float d) {
        float r = d % 360f;
        if (r > 180f) r -= 360f;
        if (r <= -180f) r += 360f;
        return r;
    }

    /** Apply calibration zero and clamp to a plausible display range. */
    public static float calibratedLean(float rawLean, float calLean) {
        float v = wrapDeg(rawLean - calLean);
        return Math.max(-MAX_PLAUSIBLE_LEAN, Math.min(MAX_PLAUSIBLE_LEAN, v));
    }

    public static float calibratedPitch(float rawPitch, float calPitch) {
        float v = wrapDeg(rawPitch - calPitch);
        return Math.max(-60f, Math.min(60f, v));
    }

    /** A lean sample may update max-lean records only if valid & plausible. */
    public static boolean recordable(float leanDeg, boolean valid) {
        return valid && Math.abs(leanDeg) <= MAX_PLAUSIBLE_LEAN;
    }

    /** Sanitize a persisted/recorded max-lean value (v1.1 stored up to 157). */
    public static float sanitizeMaxLean(float v) {
        if (Float.isNaN(v) || v < 0f || v > 70f) return 0f;
        return Math.min(v, MAX_PLAUSIBLE_LEAN);
    }
}
