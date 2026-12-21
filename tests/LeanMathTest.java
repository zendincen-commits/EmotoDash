import com.xiaonongxingchen.emotodash.LeanMath;
import com.xiaonongxingchen.emotodash.TileMath;

/** Desktop JVM checks for LeanMath + placeholder detection.
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/TileMath.java app/src/main/java/com/xiaonongxingchen/emotodash/LeanMath.java tests/LeanMathTest.java
 *  java -cp /tmp/tm LeanMathTest */
public class LeanMathTest {
    static int checks;
    static void close(double a, double b, double eps, String what) {
        checks++;
        if (Math.abs(a - b) > eps) throw new AssertionError(what + ": " + a + " != " + b);
    }
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    /** Row-major rotation matrix whose columns are screen axes in world
     *  coords (X east, Y north, Z up), for lean-right theta, pitch phi
     *  (top of screen tilting toward rider = +pitch). */
    static float[] matrix(double leanDeg, double pitchDeg) {
        double t = Math.toRadians(leanDeg), f = Math.toRadians(pitchDeg);
        // Screen axes before pitch: X=(cos t,0,-sin t) Y=(sin t,0,cos t) Z=(0,-1,0)
        // Pitch rotates Y/Z around X axis.
        double[] X = {Math.cos(t), 0, -Math.sin(t)};
        double[] Y0 = {Math.sin(t), 0, Math.cos(t)};
        double[] Z0 = {0, -1, 0};
        double[] Y = new double[3], Z = new double[3];
        for (int i = 0; i < 3; i++) {
            Y[i] = Math.cos(f) * Y0[i] + Math.sin(f) * Z0[i];
            Z[i] = -Math.sin(f) * Y0[i] + Math.cos(f) * Z0[i];
        }
        // rows: [X.x Y.x Z.x; X.y Y.y Z.y; X.z Y.z Z.z]
        return new float[]{
                (float) X[0], (float) Y[0], (float) Z[0],
                (float) X[1], (float) Y[1], (float) Z[1],
                (float) X[2], (float) Y[2], (float) Z[2]};
    }

    public static void main(String[] args) {
        // Upright landscape-mounted phone: lean 0 (v1.1 read ~90-131 here).
        float[] lp = LeanMath.leanPitchFromMatrix(matrix(0, 0));
        close(lp[0], 0, 0.01, "upright lean");
        close(lp[1], 0, 0.01, "upright pitch");
        ok(lp[2] == 1f, "upright valid");
        // Lean right/left.
        close(LeanMath.leanPitchFromMatrix(matrix(30, 0))[0], 30, 0.01, "lean right 30");
        close(LeanMath.leanPitchFromMatrix(matrix(-45, 0))[0], -45, 0.01, "lean left 45");
        close(LeanMath.leanPitchFromMatrix(matrix(10, 0))[0], 10, 0.01, "lean right 10");
        // Pitch.
        close(LeanMath.leanPitchFromMatrix(matrix(0, 20))[1], 20, 0.01, "pitch 20");
        close(LeanMath.leanPitchFromMatrix(matrix(0, -15))[1], -15, 0.01, "pitch -15");
        // Combined lean+pitch keeps lean sign/magnitude sane.
        float[] both = LeanMath.leanPitchFromMatrix(matrix(25, 10));
        ok(both[0] > 20 && both[0] < 30, "combined lean sane: " + both[0]);
        // Flat face-up: invalid, lean 0 (not 131).
        float[] flat = LeanMath.leanPitchFromUp(0, 0, 1);
        ok(flat[2] == 0f && flat[0] == 0f, "flat invalid");
        float[] flatDown = LeanMath.leanPitchFromUp(0, 0, -1);
        ok(flatDown[2] == 0f, "face-down invalid");
        // Calibration + clamp.
        close(LeanMath.calibratedLean(35, 5), 30, 0.001, "calibrated lean");
        close(LeanMath.calibratedLean(131, 0), 60, 0.001, "lean clamped 60");
        close(LeanMath.calibratedLean(-170, 170), 20, 0.001, "calibrated wrap");
        ok(LeanMath.recordable(45, true), "recordable 45");
        ok(!LeanMath.recordable(131, true), "not recordable 131");
        ok(!LeanMath.recordable(10, false), "not recordable invalid");
        close(LeanMath.sanitizeMaxLean(157), 0, 0, "sanitize 157 -> 0");
        close(LeanMath.sanitizeMaxLean(42), 42, 0, "sanitize 42 kept");
        close(LeanMath.sanitizeMaxLean(-3), 0, 0, "sanitize negative");

        // Placeholder detection: uniform grey, grey+faint text, real-ish tile.
        int[] uniform = new int[256 * 256];
        java.util.Arrays.fill(uniform, 0xFFCCCCCC);
        ok(TileMath.isUniformPlaceholder(uniform), "uniform grey is placeholder");
        int[] watermark = uniform.clone();
        for (int i = 0; i < watermark.length; i += 37) watermark[i] = 0xFF999999;
        ok(TileMath.isUniformPlaceholder(watermark), "grey+watermark is placeholder");
        int[] real = new int[256 * 256];
        java.util.Random rnd = new java.util.Random(42);
        for (int i = 0; i < real.length; i++)
            real[i] = 0xFF000000 | (rnd.nextInt(200) << 16) | (rnd.nextInt(200) << 8) | rnd.nextInt(200);
        ok(!TileMath.isUniformPlaceholder(real), "varied tile is real");
        int[] half = new int[256 * 256];
        for (int i = 0; i < half.length; i++) half[i] = i < half.length / 2 ? 0xFF88AA66 : 0xFFEEEEEE;
        ok(!TileMath.isUniformPlaceholder(half), "half/half tile is real");
        ok(TileMath.dominantColourShare(uniform) > 0.99, "dominant share uniform");
        // Custom template validation.
        ok(TileMath.isValidCustomTemplate("https://a.example.com/{z}/{x}/{y}.png"), "custom valid");
        ok(!TileMath.isValidCustomTemplate("https://a.example.com/{z}/{x}.png"), "custom missing y");
        ok(!TileMath.isValidCustomTemplate("javascript:alert(1)"), "custom scheme rejected");
        // Source cycling skips custom without URL.
        ok(TileMath.nextSource(TileMath.SRC_GEOQ_NIGHT, false) == TileMath.SRC_OPENTOPO,
                "cycle skips custom");
        ok(TileMath.nextSource(TileMath.SRC_GEOQ_NIGHT, true) == TileMath.SRC_CUSTOM,
                "cycle includes custom with URL");
        ok(TileMath.nextAutoSource(TileMath.SRC_OPENTOPO) == TileMath.SRC_HOT,
                "auto order opentopo->hot");

        System.out.println("LeanMathTest OK (" + checks + " checks)");
    }
}
