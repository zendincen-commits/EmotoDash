import com.xiaonongxingchen.emotodash.MotionFilter;
import java.util.Random;

/** Desktop JVM checks for the stationary/drift filter (v2.10).
 *  javac -encoding UTF-8 -d /tmp/tm \
 *    app/src/main/java/com/xiaonongxingchen/emotodash/MotionFilter.java \
 *    tests/MotionFilterTest.java
 *  java -cp /tmp/tm MotionFilterTest */
public class MotionFilterTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }
    static void close(double a, double b, double eps, String what) {
        checks++;
        if (Math.abs(a - b) > eps)
            throw new AssertionError(what + ": " + a + " != " + b);
    }

    // metres north -> latitude offset
    static double latPlus(double lat, double m) { return lat + m / 111320.0; }
    static double lonPlus(double lat, double lon, double m) {
        return lon + m / (111320.0 * Math.cos(Math.toRadians(lat)));
    }

    public static void main(String[] args) {
        final double LAT = 38.0555, LON = 114.5332;

        // ---- 1. parked drift: accuracy 30-42 m, 0 sats, provider
        // speed wandering up to 8-15 km/h (user screenshots) ----
        {
            MotionFilter f = new MotionFilter();
            Random rnd = new Random(42);
            double dist = 0, maxRec = 0, maxSpd = 0;
            long t = 1000000;
            for (int i = 0; i < 240; i++) {           // 2 minutes @2Hz
                double ang = rnd.nextDouble() * Math.PI * 2;
                double rad = rnd.nextDouble() * 30;   // inside acc radius
                double la = latPlus(LAT, Math.cos(ang) * rad);
                double lo = lonPlus(LAT, LON, Math.sin(ang) * rad);
                double gps = rnd.nextDouble() * 15;   // lying provider
                MotionFilter.Result r = f.onFix(la, lo, 30 + rnd.nextDouble() * 12,
                        0, gps, true, true, t);
                dist += r.distanceM;
                maxSpd = Math.max(maxSpd, r.speedKmh);
                if (r.recordableKmh > 0) maxRec = Math.max(maxRec, r.recordableKmh);
                ok(!r.moving, "drift must stay parked, fix " + i);
                t += 500;
            }
            close(dist, 0, 0.001, "drift distance must be 0");
            close(maxSpd, 0, 0.001, "drift speed must display 0");
            close(maxRec, 0, 0.001, "drift must not record max");
        }

        // ---- 2. sustained 10 km/h, decent accuracy: counts ----
        {
            MotionFilter f = new MotionFilter();
            double dist = 0, spd = 0;
            long t = 2000000;
            // 60 s at 10 km/h = 166.7 m, fixes every 0.5 s
            for (int i = 0; i <= 120; i++) {
                double la = latPlus(LAT, i * 0.5 * (10 / 3.6));
                MotionFilter.Result r = f.onFix(la, LON, 8, 12, 10,
                        false, true, t);
                dist += r.distanceM;
                spd = r.speedKmh;
                t += 500;
            }
            ok(f.isMoving(), "10km/h must be moving");
            close(spd, 10, 0.5, "10km/h display speed");
            ok(dist > 140 && dist < 175,
                    "10km/h distance ~166m, got " + dist);
        }

        // ---- 3. slow ride 4 km/h, good accuracy: not clamped ----
        {
            MotionFilter f = new MotionFilter();
            double dist = 0;
            long t = 3000000;
            for (int i = 0; i <= 120; i++) {          // 60 s, 66.7 m
                double la = latPlus(LAT, i * 0.5 * (4 / 3.6));
                MotionFilter.Result r = f.onFix(la, LON, 6, 15, 4,
                        false, true, t);
                dist += r.distanceM;
                t += 500;
            }
            ok(f.isMoving(), "4km/h slow ride must register");
            ok(dist > 45 && dist < 75, "4km/h distance, got " + dist);
        }

        // ---- 4. slow ride with poor accuracy: displacement proof
        // eventually registers (gate 36 m at acc 30) ----
        {
            MotionFilter f = new MotionFilter();
            long t = 4000000;
            boolean moved = false;
            for (int i = 0; i <= 240; i++) {          // 10 km/h, 120 s
                double la = latPlus(LAT, i * 0.5 * (10 / 3.6));
                MotionFilter.Result r = f.onFix(la, LON, 30, 0, 8,
                        true, true, t);
                if (r.moving) moved = true;
                t += 500;
            }
            ok(moved, "poor-acc sustained ride must eventually register");
        }

        // ---- 5. page-switch jump while parked: reanchor, no count
        {
            MotionFilter f = new MotionFilter();
            long t = 5000000;
            f.onFix(LAT, LON, 30, 0, 0, true, true, t);
            f.onFix(LAT, LON, 30, 0, 3, true, true, t + 500);
            f.reanchor();                              // page switch
            MotionFilter.Result r = f.onFix(latPlus(LAT, 25), LON,
                    30, 0, 8, true, true, t + 1000);   // jumped 25 m
            close(r.distanceM, 0, 0.001, "switch jump distance");
            close(r.speedKmh, 0, 0.001, "switch jump speed");
            ok(!r.moving, "switch jump stays parked");
        }

        // ---- 6. speed spike while moving: max not polluted ----
        {
            MotionFilter f = new MotionFilter();
            long t = 6000000;
            double maxRec = 0;
            // settle into 20 km/h
            for (int i = 0; i <= 40; i++) {
                double la = latPlus(LAT, i * 0.5 * (20 / 3.6));
                MotionFilter.Result r = f.onFix(la, LON, 8, 12, 20,
                        false, true, t);
                if (r.recordableKmh > 0) maxRec = Math.max(maxRec, r.recordableKmh);
                t += 500;
            }
            ok(f.isMoving(), "20km/h moving before spike");
            // one-fix spike: provider says 90, position barely moved
            double la = latPlus(LAT, 41 * 0.5 * (20 / 3.6));
            MotionFilter.Result spike = f.onFix(la, LON, 8, 12, 90,
                    false, true, t);
            if (spike.recordableKmh > 0)
                maxRec = Math.max(maxRec, spike.recordableKmh);
            ok(spike.speedKmh < 45,
                    "spike display clamped, got " + spike.speedKmh);
            ok(maxRec < 45, "spike must not record as max, got " + maxRec);
            // back to normal
            MotionFilter.Result back = f.onFix(
                    latPlus(LAT, 42 * 0.5 * (20 / 3.6)), LON, 8, 12, 20,
                    false, true, t + 500);
            close(back.speedKmh, 20, 1, "speed recovers after spike");
        }

        // ---- 7. ride then stop: returns to 0 within ~1 s ----
        {
            MotionFilter f = new MotionFilter();
            long t = 7000000;
            double la = LAT;
            for (int i = 0; i <= 40; i++) {
                la = latPlus(LAT, i * 0.5 * (30 / 3.6));
                f.onFix(la, LON, 8, 12, 30, false, true, t);
                t += 500;
            }
            ok(f.isMoving(), "30km/h moving before stop");
            MotionFilter.Result r1 = f.onFix(la, LON, 8, 12, 0,
                    true, true, t);
            MotionFilter.Result r2 = f.onFix(la, LON, 8, 12, 0,
                    true, true, t + 500);
            ok(!r2.moving, "stopped state after ~1s");
            close(r2.speedKmh, 0, 0.001, "stopped speed 0");
            ok(r1.speedKmh <= 30, "decel not above cruise");
        }

        // ---- 8. fast pull-away with poor accuracy (rule C) ----
        {
            MotionFilter f = new MotionFilter();
            long t = 8000000;
            f.onFix(LAT, LON, 35, 0, 0, false, true, t);
            MotionFilter.Result r = null;
            for (int i = 1; i <= 6; i++) {
                double la = latPlus(LAT, i * 0.5 * (25 / 3.6));
                r = f.onFix(la, LON, 35, 0, 25, false, true, t + i * 500);
            }
            ok(r != null && r.moving, "fast pull-away registers");
            close(r.speedKmh, 25, 1, "pull-away speed");
        }

        // ---- 9. teleport while moving: no distance counted ----
        {
            MotionFilter f = new MotionFilter();
            long t = 9000000;
            for (int i = 0; i <= 40; i++) {
                f.onFix(latPlus(LAT, i * 0.5 * (20 / 3.6)), LON,
                        8, 12, 20, false, true, t);
                t += 500;
            }
            MotionFilter.Result jump = f.onFix(latPlus(LAT, 5000), LON,
                    8, 12, 20, false, true, t);
            close(jump.distanceM, 0, 0.001, "teleport distance 0");
        }

        System.out.println("MotionFilterTest OK: " + checks + " checks");
    }
}
