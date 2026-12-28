import com.xiaonongxingchen.emotodash.DashMath;
import com.xiaonongxingchen.emotodash.Sensitivity;
import com.xiaonongxingchen.emotodash.SpeedFusion;

/** Desktop JVM checks for v2.18 IMU-led fusion + v2.19 demo chain.
 *  javac -encoding UTF-8 -d /tmp/tm \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/DashMath.java \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/Sensitivity.java \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/SpeedFusion.java \
 *    tests/SpeedFusionTest.java
 *  java -cp /tmp/tm SpeedFusionTest */
public class SpeedFusionTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }
    static void near(float v, float want, float tol, String what) {
        ok(Math.abs(v - want) <= tol, what + " got=" + v + " want~" + want);
    }

    /** Simulate riding: IMU at 100 Hz, GPS anchor at 1 Hz.
     *  accelProfile(tSec) in km/h/s; returns fused speed at end. */
    interface Profile { float accelAt(float t); }
    static SpeedFusion ride(Profile p, float seconds, float startKmh,
                            float imuBiasMs2, float imuScaleErr) {
        SpeedFusion f = new SpeedFusion();
        float truth = startKmh;
        f.onGps(truth, 6f, true, 75, 0f);
        int steps = (int) (seconds * 100);
        for (int i = 1; i <= steps; i++) {
            float t = i / 100f;
            float a = p.accelAt(t);
            truth = Math.max(0f, truth + a * 0.01f);
            float imuMs2 = (a / 3.6f) * imuScaleErr + imuBiasMs2;
            f.onImu(imuMs2, 0.01f, truth > 0.5f || a > 0, 75);
            // GPS accel is a difference over the past second, not instant
            if (i % 100 == 0) f.onGps(truth, 6f, truth > 0.5f, 75,
                    p.accelAt(Math.max(0f, t - 0.5f)));
        }
        return f;
    }

    public static void main(String[] args) {
        // ---- IMU-led: number moves BEFORE the next GPS fix
        SpeedFusion f = new SpeedFusion();
        f.onGps(30f, 6f, true, 75, 0f);
        for (int i = 0; i < 30; i++) // 0.3 s of +8 km/h/s throttle
            f.onImu(8f / 3.6f, 0.01f, true, 75);
        ok(f.speedKmh() > 31.5f,
                "IMU integration lifts speed pre-GPS: " + f.speedKmh());
        ok(f.accelKmhS(true) > 4f, "fused accel responds: " + f.accelKmhS(true));

        // braking likewise drops pre-GPS (from the accel peak)
        float peak = f.speedKmh();
        for (int i = 0; i < 50; i++)
            f.onImu(-6f / 3.6f, 0.01f, true, 75);
        ok(f.speedKmh() < peak - 1.2f, "brake drops fused speed: " + peak + "->" + f.speedKmh());
        ok(f.accelKmhS(true) < -3f, "fused decel: " + f.accelKmhS(true));

        // ---- full ride profiles with biased, mis-scaled IMU:
        // drift stays bounded thanks to GPS anchoring + learning
        SpeedFusion accel = ride(t -> t < 4 ? 7f : 0f, 8f, 0f, 0.15f, 1.15f);
        near(accel.speedKmh(), 28f, 3.5f, "accel+cruise bounded");
        SpeedFusion brake = ride(t -> t < 3 ? -6f : 0f, 6f, 40f, -0.12f, 0.85f);
        near(brake.speedKmh(), 22f, 3.5f, "brake+cruise bounded");
        SpeedFusion cruise = ride(t -> 0f, 20f, 45f, 0.2f, 1f);
        near(cruise.speedKmh(), 45f, 2.5f, "20s cruise drift bounded");

        // ---- axis sign self-calibration: flipped mount converges
        SpeedFusion flip = ride(t -> (t % 4 < 2) ? 6f : -6f, 24f, 30f, 0f, -1f);
        ok(flip.scale() < -0.4f, "flipped axis learned: " + flip.scale());

        // ---- ZUPT: parked pins 0 and relearns bias
        SpeedFusion parked = new SpeedFusion();
        parked.onGps(0f, 30f, false, 75, 0f);
        for (int i = 0; i < 500; i++)
            parked.onImu(0.25f, 0.01f, false, 75); // tilted mount
        ok(parked.speedKmh() == 0f, "parked hard zero");
        ok(Math.abs(parked.biasKmhS() - 0.25f * 3.6f) < 0.35f,
                "bias relearned at rest: " + parked.biasKmhS());
        ok(parked.accelKmhS(true) == 0f
                || Math.abs(parked.accelKmhS(true)) < 0.5f,
                "parked accel ~0");

        // ---- digit anti-flicker
        SpeedFusion.Digit d = new SpeedFusion.Digit();
        ok(d.update(30.4f, 0, 6f) == 30, "digit init");
        // rapid wobble across .5 must not strobe
        for (int i = 1; i <= 40; i++) {
            float v = (i % 2 == 0) ? 30.65f : 30.35f;
            ok(d.update(v, i * 50L, 6f) == 30, "wobble held at " + i);
        }
        // sustained real rise crosses after sustain time
        ok(d.update(30.9f, 3000, 6f) == 30, "sustain pending");
        ok(d.update(30.9f, 3050, 6f) == 30, "sustain pending 2");
        ok(d.update(30.9f, 3200, 6f) == 31, "sustained switch");
        // real acceleration moves immediately, rate limited
        int before = d.shown();
        int after = d.update(38f, 3300, 6f);
        ok(after > before && after <= before + 3,
                "fast rise moves but rate-limited: " + before + "->" + after);
        for (int i = 1; i <= 10; i++) d.update(38f, 3300 + i * 100L, 6f);
        ok(d.shown() == 38, "digit settles at truth");
        // poor accuracy: wider band holds longer
        SpeedFusion.Digit d2 = new SpeedFusion.Digit();
        d2.update(30f, 0, 40f);
        ok(d2.update(30.8f, 100, 40f) == 30, "poor-acc band holds");
        ok(d2.update(30.8f, 400, 40f) == 30, "poor-acc still holds");
        // parked -> 0 promptly
        ok(d2.update(0.2f, 500, 40f) == 0, "digit zero parked");

        // ---- e-moto brake/accel effect thresholds
        ok(SpeedFusion.brakeTarget(0f, 40f) == 0f, "cruise no red");
        ok(SpeedFusion.brakeTarget(3f, 40f) == 0f, "accel no red");
        ok(SpeedFusion.brakeTarget(-3f, 1f) == 0f, "parked no red");
        float b1 = SpeedFusion.brakeTarget(-1f, 40f);
        float b2 = SpeedFusion.brakeTarget(-2f, 40f);
        float b8 = SpeedFusion.brakeTarget(-8f, 40f);
        float b15 = SpeedFusion.brakeTarget(-15f, 40f);
        ok(b1 > 0.05f && b1 < b2, "coast faint red " + b1);
        ok(b2 > 0.2f, "light brake -2 clearly visible " + b2);
        ok(b8 > 0.6f && b8 < 1f, "strong brake -8 " + b8);
        ok(b15 == 1f, "full brake -15");
        ok(DashMath.brakeIntensity(-2f) > 0.2f, "DashMath brake -2 visible");
        ok(DashMath.brakeIntensity(0f) == 0f, "DashMath cruise no brake");
        float a2 = SpeedFusion.accelTarget(2f);
        ok(a2 > 0.25f, "gentle throttle answers " + a2);
        ok(SpeedFusion.accelTarget(12f) == 1f, "full accel");
        ok(SpeedFusion.accelTarget(-3f) == 0f, "brake no accel effect");
        ok(DashMath.effectTarget(30f, 2f, 1.5f) > 0.35f,
                "effect target light throttle");
        // brake envelope: red arrives fast at light decel
        float brakeEnv = 0f;
        for (int i = 0; i < 30; i++)
            brakeEnv = DashMath.brakeEnvelopeStep(brakeEnv, -2.5f, 1f / 60f, 0.5f);
        ok(brakeEnv > 0.15f, "red envelope up in 0.5s light brake: " + brakeEnv);
        // release: light brake lingers longer than hard brake settle
        float light = 0.8f, hard = 0.8f;
        for (int i = 0; i < 60; i++) {
            light = DashMath.envelopeStep(light, 0.1f, -2f, 1f / 60f, 0.5f);
            hard = DashMath.envelopeStep(hard, 0.1f, -15f, 1f / 60f, 0.5f);
        }
        ok(light > hard, "light-brake afterglow outlives hard brake");
        // v2.71 separate accel/brake animation sensitivity
        // v2.72 recalibrated: coast faint, light brake clear
        ok(SpeedFusion.brakeTarget(-1.2f, 40f, 75) < 0.2f,
                "v2.72 coast only faint");
        ok(SpeedFusion.brakeTarget(-3f, 40f, 75) > 0.3f,
                "v2.72 light brake clearly visible");
        ok(SpeedFusion.brakeTarget(-1.2f, 40f, 100)
                > SpeedFusion.brakeTarget(-1.2f, 40f, 25),
                "v2.71 brake slider monotonic");
        ok(SpeedFusion.brakeTarget(-1.2f, 40f, 0) == 0f,
                "v2.71 brake slider 0 calm");
        ok(SpeedFusion.accelTarget(1.2f, 100)
                > SpeedFusion.accelTarget(1.2f, 25),
                "v2.71 accel slider monotonic");
        ok(DashMath.brakeIntensity(-2f, 90)
                > DashMath.brakeIntensity(-2f, 30),
                "v2.71 DashMath brake sens");
        float bEnv71 = 0f;
        for (int i = 0; i < 12; i++)
            bEnv71 = DashMath.brakeEnvelopeStep(bEnv71, -2f,
                    1f / 60f, 0.5f, 75);
        ok(bEnv71 > 0.18f, "v2.72 brake tint lands fast " + bEnv71);
        float bFade = bEnv71;
        for (int i = 0; i < 30; i++)
            bFade = DashMath.brakeEnvelopeStep(bFade, 0f,
                    1f / 60f, 0.5f, 75);
        ok(bFade > 0.02f && bFade < bEnv71,
                "v2.71 brake tint fades gradually " + bFade);

        // ---- v2.19 demo display chain: demoAt -> display smoothing
        // -> digit, exactly as MainActivity's frame loop now wires it.
        // Regression: pure-dash demo digit stayed at parked 0 because
        // the demo branch never fed the digit. Real state parked (0)
        // the whole time; demo must still move, exit must return to 0.
        {
            SpeedFusion.Digit dd = new SpeedFusion.Digit();
            dd.reset(); // startDemo
            float disp = 0f;
            float tau = Sensitivity.speedTau(75) * 0.45f;
            int[] atSec = new int[31];
            for (int frame = 0; frame <= 30 * 60; frame++) {
                double tSec = frame / 60.0;
                float target = DashMath.demoAt(tSec)[0];
                float diff = target - disp;
                float tt = (target == 0f && disp < 10f) ? tau * 0.55f : tau;
                disp += diff * DashMath.smoothAlpha(1f / 60f, tt);
                if (Math.abs(diff) < 0.05f
                        || (target == 0f && disp < 0.6f)) disp = target;
                int digit = dd.update(disp, frame * 16L, 5f);
                if (frame % 60 == 0) atSec[frame / 60] = digit;
            }
            ok(atSec[0] == 0, "demo launches from 0");
            ok(atSec[3] > 30, "demo accelerating digit moves: " + atSec[3]);
            ok(atSec[5] > 55, "demo launch end near 66: " + atSec[5]);
            ok(atSec[8] > 55, "demo cruise digit: " + atSec[8]);
            ok(atSec[13] > 42 && atSec[13] < atSec[11],
                    "demo light brake sheds speed: " + atSec[11] + "->" + atSec[13]);
            ok(atSec[17] > 60, "demo re-accelerate: " + atSec[17]);
            ok(atSec[20] < 30, "demo hard brake: " + atSec[20]);
            ok(atSec[25] > 45, "demo accelerate again: " + atSec[25]);
            ok(atSec[30] < 5, "demo rolls to stop: " + atSec[30]);
            // exit demo while digit high -> snap back to real parked 0
            SpeedFusion.Digit dx = new SpeedFusion.Digit();
            dx.update(66f, 0, 5f);
            for (int i = 1; i <= 60; i++) dx.update(66f, i * 16L, 5f);
            ok(dx.shown() == 66, "pre-exit digit high");
            dx.reset(); // stopDemo
            ok(dx.update(0f, 2000, 30f) == 0, "exit demo returns to 0 at once");
        }

        // v2.54 launch: stationary IMU pull-away shows
        // provisional speed gradually (no 0 -> 10 snap),
        // unconfirmed decays to steady 0, GPS confirmation
        // seeds/blends instead of snapping.
        {
            SpeedFusion f54 = new SpeedFusion();
            // rest: bias learn, steady 0
            for (int i = 0; i < 100; i++)
                f54.onImu(0f, 0.01f, false, 75);
            ok(f54.launchKmh() == 0f, "v2.54 parked launch 0");
            // throttle: ~2.5 m/s^2 forward for 1.2 s while
            // MotionFilter still unconfirmed (moving=false)
            float prev = 0f; boolean gradual = true;
            for (int i = 0; i < 120; i++) {
                f54.onImu(2.5f, 0.01f, false, 75);
                if (f54.launchKmh() - prev > 0.5f) gradual = false; // v2.72 sustain integral
                prev = f54.launchKmh();
            }
            ok(gradual, "v2.54 launch rises gradually");
            ok(f54.launchKmh() > 3f && f54.launchKmh() <= 14f,
                    "v2.54 launch provisional speed: " + f54.launchKmh());
            ok(f54.speedKmh() == 0f,
                    "v2.54 fused stays 0 until GPS proof");
            float launchAtConfirm = f54.launchKmh();
            f54.onGps(10f, 8f, true, 75, 6f);
            // v2.70: launch integration no longer loses accel
            // to bias learning, so it may sit slightly above
            // the (latency-lagged) GPS fix; confirmation must
            // blend toward GPS, not snap.
            ok(Math.abs(f54.speedKmh() - 10f)
                    < Math.abs(launchAtConfirm - 10f) + 0.5f
                    && Math.abs(f54.speedKmh() - launchAtConfirm) < 2f,
                    "v2.54 confirm blends not snaps: "
                            + launchAtConfirm + "->" + f54.speedKmh());
            // unconfirmed launch decays back to 0
            SpeedFusion g = new SpeedFusion();
            for (int i = 0; i < 100; i++)
                g.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 80; i++)
                g.onImu(2.5f, 0.01f, false, 75);
            ok(g.launchKmh() > 1f, "v2.54 launch before decay");
            for (int i = 0; i < 400; i++)
                g.onImu(0f, 0.01f, false, 75);
            ok(g.launchKmh() == 0f,
                    "v2.54 unconfirmed launch decays to steady 0");
            // vibration / brief bump must not fake speed
            SpeedFusion h = new SpeedFusion();
            for (int i = 0; i < 100; i++)
                h.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 8; i++)
                h.onImu(3f, 0.01f, false, 75);
            for (int i = 0; i < 100; i++)
                h.onImu(0f, 0.01f, false, 75);
            ok(h.launchKmh() < 0.6f,
                    "v2.54 brief bump no fake speed: " + h.launchKmh());
        }
        // v2.70 launch earlier: gentle pull-away, immediate
        // accel effect, bias must not absorb launch accel.
        {
            SpeedFusion f70 = new SpeedFusion();
            for (int i = 0; i < 100; i++) f70.onImu(0f, 0.01f, false, 75);
            // gentle 0.5 m/s^2 pull-away for 0.3 s
            for (int i = 0; i < 30; i++) f70.onImu(0.5f, 0.01f, false, 75);
            ok(f70.launchKmh() > 0.2f,
                    "v2.70 gentle launch moves early: " + f70.launchKmh());
            ok(f70.accelKmhS(true) > 0.6f,
                    "v2.70 accel effect immediate: " + f70.accelKmhS(true));
            float biasBefore = f70.biasKmhS();
            for (int i = 0; i < 100; i++) f70.onImu(1.5f, 0.01f, false, 75);
            ok(Math.abs(f70.biasKmhS() - biasBefore) < 0.5f,
                    "v2.70 bias does not chase launch: " + f70.biasKmhS());
            ok(f70.launchKmh() > 3f, "v2.70 launch keeps rising: " + f70.launchKmh());
            float accBefore = f70.accelKmhS(true);
            f70.onGps(0f, 10f, false, 75, 0f);
            ok(f70.accelKmhS(true) > 0.5f * accBefore,
                    "v2.70 unconfirmed GPS keeps launch accel");
            // parked alternating vibration: steady 0
            SpeedFusion v70 = new SpeedFusion();
            for (int i = 0; i < 100; i++) v70.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 200; i++)
                v70.onImu(i % 2 == 0 ? 0.25f : -0.25f, 0.01f, false, 75);
            ok(v70.launchKmh() == 0f, "v2.70 parked vibration steady 0");
        }
        // v2.54 digit flicker ~25: sawtooth across boundary
        // must not strobe; real trend still moves promptly.
        {
            SpeedFusion.Digit d54 = new SpeedFusion.Digit();
            int changes = 0, prevD = -1;
            for (int i = 0; i <= 600; i++) { // 10 s at 60 fps
                double t = i / 60.0;
                float v = 25f + (float) (0.85 * Math.sin(t * 6.28));
                int dig = d54.update(v, i * 16L, 8f);
                if (prevD >= 0 && dig != prevD) changes++;
                prevD = dig;
            }
            ok(changes <= 3,
                    "v2.54 25km/h sawtooth no strobe, changes=" + changes);
            // steady real acceleration 20 -> 30 over 3 s: digit
            // follows with < ~0.5 s lag, monotonic
            SpeedFusion.Digit d54b = new SpeedFusion.Digit();
            int prev2 = -1; boolean mono = true; int at15 = -1;
            for (int i = 0; i <= 240; i++) {
                float v = 20f + Math.min(10f, i / 60f * 3.33f);
                int dig = d54b.update(v, i * 16L, 8f);
                if (prev2 >= 0 && dig < prev2) mono = false;
                if (i == 90) at15 = dig; // v=25 at 1.5 s
                prev2 = dig;
            }
            ok(mono, "v2.54 accel digit monotonic");
            ok(at15 >= 24, "v2.54 accel digit no added lag: " + at15);
            ok(prev2 >= 29, "v2.54 accel digit reaches 30: " + prev2);
            // steady cruise exactly on boundary stays put
            SpeedFusion.Digit d54c = new SpeedFusion.Digit();
            int c3 = 0, p3 = -1;
            for (int i = 0; i <= 300; i++) {
                float v = 25.5f + (i % 2 == 0 ? 0.12f : -0.12f);
                int dig = d54c.update(v, i * 16L, 8f);
                if (p3 >= 0 && dig != p3) c3++;
                p3 = dig;
            }
            ok(c3 <= 1, "v2.54 boundary cruise steady, changes=" + c3);
        }
        // v2.54 poor GPS: anchor pulls less, IMU weighs more
        {
            SpeedFusion good = new SpeedFusion();
            SpeedFusion poor = new SpeedFusion();
            good.onGps(25f, 5f, true, 75, 0f);
            poor.onGps(25f, 40f, true, 75, 0f);
            good.onGps(30f, 5f, true, 75, 0f);
            poor.onGps(30f, 40f, true, 75, 0f);
            ok(poor.speedKmh() < good.speedKmh() - 1.5f,
                    "v2.54 poor GPS anchor weaker: good="
                            + good.speedKmh() + " poor=" + poor.speedKmh());
            // v2.72 seeding blends (no snap), so poor GPS
            // converges over several fixes, still lagging good
            for (int i = 0; i < 6; i++) {
                good.onGps(30f, 5f, true, 75, 0f);
                poor.onGps(30f, 40f, true, 75, 0f);
            }
            ok(poor.speedKmh() > 20f && poor.speedKmh() < good.speedKmh(),
                    "v2.54 poor GPS anchors, lagging: poor="
                            + poor.speedKmh() + " good=" + good.speedKmh());
        }

        // ---- v2.72 rider report: brake too sensitive + slider
        // useless, coast false-trigger, parked false launch to
        // 14 stuck, launch jump 0 -> current speed.
        {
            // slider genuinely spans calm -> sensitive
            ok(SpeedFusion.brakeTarget(-3f, 40f, 0) == 0f,
                    "v2.72 brake slider 0: coast/light decel calm");
            ok(SpeedFusion.brakeTarget(-3f, 40f, 100)
                    > SpeedFusion.brakeTarget(-3f, 40f, 75) + 0.12f,
                    "v2.72 brake slider 100 clearly stronger");
            ok(SpeedFusion.brakeTarget(-3f, 40f, 25) < 0.15f,
                    "v2.72 brake slider 25 faint at -3");
            ok(SpeedFusion.accelTarget(2f, 0) == 0f,
                    "v2.72 accel slider 0 calm");
            // speed gate: parked/crawling never brake-red
            ok(DashMath.brakeIntensity(-8f, 0f, 75) == 0f,
                    "v2.72 parked no brake anim");
            ok(DashMath.brakeIntensity(-8f, 2f, 75) == 0f,
                    "v2.72 crawling no brake anim");
            // parked tilt offset: constant 0.45 m/s^2 (1.6
            // km/h/s) for 8 s must NOT sit at 14; expires,
            // bias relearns, accel effect back to ~0
            SpeedFusion tilt = new SpeedFusion();
            for (int i = 0; i < 100; i++) tilt.onImu(0f, 0.01f, false, 75);
            float tiltPeak = 0f;
            for (int i = 0; i < 800; i++) {
                tilt.onImu(0.45f, 0.01f, false, 75);
                tiltPeak = Math.max(tiltPeak, tilt.launchKmh());
            }
            ok(tilt.launchKmh() == 0f,
                    "v2.72 parked tilt launch expires, peak=" + tiltPeak);
            ok(Math.abs(tilt.accelKmhS(true)) < 0.4f,
                    "v2.72 parked tilt no accel anim: "
                            + tilt.accelKmhS(true));
            // GPS contradiction: launch showing but raw GPS
            // speed ~0 twice -> expire well before timeout
            SpeedFusion contra = new SpeedFusion();
            for (int i = 0; i < 100; i++) contra.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 200; i++) contra.onImu(0.45f, 0.01f, false, 75);
            ok(contra.launchKmh() > 2f,
                    "v2.72 false launch rising: " + contra.launchKmh());
            contra.onGps(0f, 8f, false, 75, 0f, 0.5f);
            for (int i = 0; i < 100; i++) contra.onImu(0.45f, 0.01f, false, 75);
            contra.onGps(0f, 8f, false, 75, 0f, 0.5f);
            for (int i = 0; i < 150; i++) contra.onImu(0.45f, 0.01f, false, 75);
            ok(contra.launchKmh() == 0f,
                    "v2.72 GPS contradiction kills false launch");
            // real launch raw GPS speed rising: not contradicted
            SpeedFusion real = new SpeedFusion();
            for (int i = 0; i < 100; i++) real.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 200; i++) real.onImu(1.2f, 0.01f, false, 75);
            real.onGps(0f, 8f, false, 75, 0f, 9f);
            for (int i = 0; i < 50; i++) real.onImu(1.2f, 0.01f, false, 75);
            ok(real.launchKmh() > 3f,
                    "v2.72 real launch survives GPS fixes: "
                            + real.launchKmh());
            // handover every launch: stop, launch again, seed
            // from provisional instead of snapping to GPS
            real.onGps(18f, 8f, true, 75, 8f, 18f);
            ok(real.speedKmh() < 17f && real.speedKmh() > 8f,
                    "v2.72 confirm blends: " + real.speedKmh());
            real.onGps(0f, 8f, false, 75, 0f, 0f); // stopped
            for (int i = 0; i < 100; i++) real.onImu(0f, 0.01f, false, 75);
            for (int i = 0; i < 100; i++) real.onImu(1.2f, 0.01f, false, 75);
            float preConfirm = real.launchKmh();
            real.onGps(16f, 8f, true, 75, 8f, 16f);
            ok(real.speedKmh() > preConfirm
                    && real.speedKmh() < 15f,
                    "v2.72 second launch blends too: " + preConfirm
                            + "->" + real.speedKmh());
            // display slew limit: 0 -> 30 target ramps, no jump;
            // normal accel tracking unaffected
            float disp = 0f, maxStep = 0f;
            for (int i = 0; i < 120; i++) {
                float nd = DashMath.displayStep(disp, 30f, 1f / 60f, 0.04f);
                maxStep = Math.max(maxStep, nd - disp);
                disp = nd;
            }
            ok(maxStep <= 20f / 60f + 0.001f,
                    "v2.72 display rise rate capped: " + maxStep);
            ok(disp > 28f, "v2.72 display reaches target: " + disp);
            ok(DashMath.displayStep(0.4f, 0f, 1f / 60f, 0.04f) == 0f,
                    "v2.72 display parked snap 0");
            // brake spike rejection: 0.1 s negative spike while
            // cruising must not read as braking; sustained does
            SpeedFusion spike = new SpeedFusion();
            spike.onGps(40f, 6f, true, 75, 0f);
            for (int i = 0; i < 100; i++) spike.onImu(0f, 0.01f, true, 75);
            for (int i = 0; i < 10; i++) spike.onImu(-2f, 0.01f, true, 75);
            ok(spike.accelKmhS(true) > -3.5f,
                    "v2.72 bump spike attenuated: "
                            + spike.accelKmhS(true));
            for (int i = 0; i < 60; i++) spike.onImu(-1.2f, 0.01f, true, 75);
            ok(spike.accelKmhS(true) < -2.7f,
                    "v2.72 sustained brake reads: "
                            + spike.accelKmhS(true));
        }
        System.out.println("SpeedFusionTest OK (" + checks + " checks)");
    }
}
