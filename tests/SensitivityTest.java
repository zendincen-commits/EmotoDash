import com.xiaonongxingchen.emotodash.DashMath;
import com.xiaonongxingchen.emotodash.MotionFilter;
import com.xiaonongxingchen.emotodash.Sensitivity;

/** Desktop JVM checks for v2.17 responsiveness settings.
 *  javac -encoding UTF-8 -d /tmp/tm \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/DashMath.java \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/Sensitivity.java \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/MotionFilter.java \
 *    tests/SensitivityTest.java
 *  java -cp /tmp/tm SensitivityTest */
public class SensitivityTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // ---- monotonic mappings across the whole slider range
        float prevTau = Float.MAX_VALUE, prevFxTau = Float.MAX_VALUE;
        float prevK = 0, prevGain = 0, prevHorizon = 0, prevCap = 0;
        int prevConfirm = Integer.MAX_VALUE;
        for (int s = 0; s <= 100; s += 5) {
            ok(Sensitivity.speedTau(s) < prevTau, "speedTau decreasing " + s);
            ok(Sensitivity.fxTauScale(s) < prevFxTau, "fxTauScale decreasing " + s);
            ok(Sensitivity.speedSpringK(s) > prevK, "springK increasing " + s);
            ok(Sensitivity.fxGain(s) > prevGain, "fxGain increasing " + s);
            ok(Sensitivity.predictHorizon(s) > prevHorizon, "horizon increasing " + s);
            ok(Sensitivity.predictCapKmh(s) > prevCap, "cap increasing " + s);
            ok(Sensitivity.confirmFixes(s) <= prevConfirm, "confirm nonincreasing " + s);
            prevTau = Sensitivity.speedTau(s);
            prevFxTau = Sensitivity.fxTauScale(s);
            prevK = Sensitivity.speedSpringK(s);
            prevGain = Sensitivity.fxGain(s);
            prevHorizon = Sensitivity.predictHorizon(s);
            prevCap = Sensitivity.predictCapKmh(s);
            prevConfirm = Sensitivity.confirmFixes(s);
        }
        ok(Sensitivity.clamp(-5) == 0 && Sensitivity.clamp(500) == 100, "clamp");

        // ---- defaults already much faster than v2.16 constants
        ok(Sensitivity.speedTau(65) < 0.16f, "default speed tau snappy");
        ok(Sensitivity.accelTau(65) < 0.20f, "default accel tau < old 0.35");
        ok(Sensitivity.fxTauScale(65) < 0.6f, "default fx tau ~half");
        ok(Sensitivity.fxGain(65) > 1.4f, "default fx gain up");
        ok(Sensitivity.confirmFixes(65) == 2, "default confirm 2 fixes");
        ok(Sensitivity.confirmFixes(0) == 3, "calm confirm 3 fixes");

        // ---- prediction: parked hard zero at EVERY sensitivity
        for (int s = 0; s <= 100; s += 10) {
            ok(Sensitivity.predictSpeed(8f, 20f, 0.5f, s, false) == 0f,
                    "parked zero at sens " + s);
            ok(Sensitivity.predictSpeed(0f, -30f, 2f, s, false) == 0f,
                    "parked zero brake sens " + s);
        }
        // acceleration leads, braking lags below base, both capped
        float lead = Sensitivity.predictSpeed(40f, 12f, 0.4f, 65, true);
        ok(lead > 44f && lead <= 40f + Sensitivity.predictCapKmh(65) + 0.01f,
                "accel lead capped: " + lead);
        float lag = Sensitivity.predictSpeed(40f, -18f, 0.4f, 65, true);
        ok(lag < 36f && lag >= 40f - Sensitivity.predictCapKmh(65) - 0.01f,
                "brake lead capped: " + lag);
        ok(Sensitivity.predictSpeed(5f, -40f, 3f, 100, true) >= 0f,
                "never negative");
        ok(Sensitivity.predictSpeed(40f, 0f, 0.9f, 100, true) == 40f,
                "cruise no drift");
        // higher sensitivity leads more for the same accel
        ok(Sensitivity.predictSpeed(40f, 10f, 0.3f, 90, true)
                > Sensitivity.predictSpeed(40f, 10f, 0.3f, 35, true),
                "sens leads more");
        // NaN safety
        ok(Sensitivity.predictSpeed(Float.NaN, Float.NaN, Float.NaN, 65, true) == 0f,
                "NaN safe");

        // ---- accel fusion
        ok(Sensitivity.fuseAccel(6f, 20f, true, false) == 6f,
                "parked: IMU ignored");
        ok(Sensitivity.fuseAccel(6f, 20f, false, true) == 6f,
                "stale IMU ignored");
        float fused = Sensitivity.fuseAccel(6f, 16f, true, true);
        ok(fused > 9f && fused < 13f, "IMU blends up: " + fused);
        ok(Sensitivity.fuseAccel(0f, 0.8f, true, true) == 0f,
                "IMU deadband");
        ok(Sensitivity.fuseAccel(-4f, -16f, true, true) < -8f,
                "brake fusion");

        // ---- envelope: high fx sensitivity attacks/decays faster,
        //      light brake still outlasts hard brake at every setting
        for (int s : new int[]{0, 35, 65, 90, 100}) {
            float scale = Sensitivity.fxTauScale(s);
            float light = 0.9f, hard = 0.9f;
            for (int i = 0; i < 60; i++) {
                light = DashMath.envelopeStep(light, 0.1f, -3f, 1f / 60f, scale);
                hard = DashMath.envelopeStep(hard, 0.1f, -22f, 1f / 60f, scale);
            }
            ok(light > hard, "light brake afterglow > hard at sens " + s);
        }
        float atkSlow = 0f, atkFast = 0f;
        for (int i = 0; i < 12; i++) {
            atkSlow = DashMath.envelopeStep(atkSlow, 1f, 14f, 1f / 60f,
                    Sensitivity.fxTauScale(0));
            atkFast = DashMath.envelopeStep(atkFast, 1f, 14f, 1f / 60f,
                    Sensitivity.fxTauScale(100));
        }
        ok(atkFast > atkSlow + 0.3f, "attack much faster at high sens");
        // gain: same accel -> higher target/flow at high sens
        ok(DashMath.effectTarget(40, 8, Sensitivity.fxGain(90))
                > DashMath.effectTarget(40, 8, Sensitivity.fxGain(35)) + 0.15f,
                "effect target gain");
        ok(DashMath.particleFlow(50, 0.7f, 0f, Sensitivity.fxGain(90))
                > DashMath.particleFlow(50, 0.7f, 0f, Sensitivity.fxGain(35)) * 1.3f,
                "particle flow gain");
        ok(DashMath.particleFlow(0, 0.055f, 0f, Sensitivity.fxGain(100)) < 0.2f,
                "idle drift stays gentle");

        // ---- stationary drift still counts for nothing at max sens
        MotionFilter mf = new MotionFilter();
        mf.setConfirmFixes(Sensitivity.confirmFixes(100));
        double lat = 38.0555, lon = 114.5332;
        long now = 1_000_000L;
        double dist = 0;
        java.util.Random rnd = new java.util.Random(7);
        for (int i = 0; i < 120; i++) {
            double la = lat + (rnd.nextDouble() - 0.5) * 60 / 111320.0;
            double lo = lon + (rnd.nextDouble() - 0.5) * 60
                    / (111320.0 * Math.cos(Math.toRadians(lat)));
            MotionFilter.Result r = mf.onFix(la, lo, 38, 0,
                    5 + rnd.nextDouble() * 8, true, true, now);
            ok(r.speedKmh == 0 && !r.moving, "drift parked at max sens fix " + i);
            dist += r.distanceM;
            now += 1000;
        }
        ok(dist == 0, "drift distance zero at max sens");

        // ---- pull-away confirms in 2 fixes at default sensitivity
        MotionFilter mf2 = new MotionFilter();
        mf2.setConfirmFixes(Sensitivity.confirmFixes(65));
        now = 2_000_000L;
        MotionFilter.Result r = mf2.onFix(lat, lon, 8, 12, 0, false, true, now);
        ok(!r.moving, "start parked");
        r = mf2.onFix(lat + 3 / 111320.0, lon, 8, 12, 9, false, true, now + 1000);
        ok(!r.moving, "one proving fix not yet");
        r = mf2.onFix(lat + 8 / 111320.0, lon, 8, 12, 14, false, true, now + 2000);
        ok(r.moving && r.speedKmh >= 10, "confirmed on 2nd proving fix");

        System.out.println("SensitivityTest OK (" + checks + " checks)");
    }
}
