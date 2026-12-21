import com.xiaonongxingchen.emotodash.TrackMath;

/** Desktop JVM checks for ride-history track math (v2.16).
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/TrackMath.java tests/TrackMathTest.java
 *  java -cp /tmp/tm TrackMathTest */
public class TrackMathTest {
    static int checks;
    static void close(double a, double b, double eps, String what) {
        checks++;
        if (Math.abs(a - b) > eps) throw new AssertionError(what + ": " + a + " != " + b);
    }
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // speed bands
        ok(TrackMath.speedBand(0) == 0, "band parked");
        ok(TrackMath.speedBand(24.9) == 0, "band slow edge");
        ok(TrackMath.speedBand(25) == 1, "band mid edge");
        ok(TrackMath.speedBand(44.9) == 1, "band mid top");
        ok(TrackMath.speedBand(45) == 2, "band fast edge");
        ok(TrackMath.speedBand(120) == 2, "band fast");
        ok(TrackMath.speedBand(Double.NaN) == 0, "band NaN slow");
        ok(TrackMath.speedBand(-5) == 0, "band negative slow");

        // normalize: empty / single / identical points -> centre, no NaN
        ok(TrackMath.normalize(new double[0], new double[0], 0.1).length == 0, "norm empty");
        float[][] one = TrackMath.normalize(new double[]{38.05}, new double[]{114.53}, 0.1);
        close(one[0][0], 0.5, 1e-6, "norm single x");
        close(one[0][1], 0.5, 1e-6, "norm single y");
        float[][] same = TrackMath.normalize(
                new double[]{38.05, 38.05, 38.05},
                new double[]{114.53, 114.53, 114.53}, 0.1);
        for (float[] p : same) {
            ok(!Float.isNaN(p[0]) && !Float.isNaN(p[1]), "norm identical no NaN");
            close(p[0], 0.5, 1e-6, "norm identical centre");
        }

        // normalize: east-west line stays centred vertically, spans pad box
        float[][] ew = TrackMath.normalize(
                new double[]{38.05, 38.05}, new double[]{114.50, 114.56}, 0.1);
        close(ew[0][1], 0.5, 1e-4, "norm EW centred y");
        close(ew[0][0], 0.1, 1e-4, "norm EW left pad");
        close(ew[1][0], 0.9, 1e-4, "norm EW right pad");

        // normalize: north is up (smaller y), aspect preserved
        float[][] ns = TrackMath.normalize(
                new double[]{38.00, 38.10}, new double[]{114.53, 114.53}, 0.1);
        ok(ns[1][1] < ns[0][1], "norm north up");
        close(ns[0][0], 0.5, 1e-4, "norm NS centred x");

        // square in degrees is narrower in x after cos(lat) correction
        float[][] sq = TrackMath.normalize(
                new double[]{38.0, 38.0, 38.1, 38.1},
                new double[]{114.5, 114.6, 114.6, 114.5}, 0.0);
        double w = sq[1][0] - sq[0][0], h = sq[0][1] - sq[3][1];
        ok(w < h, "norm cos-lat narrows x");
        ok(w / h > 0.7 && w / h < 0.85, "norm cos38 ratio ~0.79");

        // all outputs inside [0,1]
        float[][] many = TrackMath.normalize(
                new double[]{37.9, 38.2, 38.05, 37.95},
                new double[]{114.3, 114.8, 114.5, 114.9}, 0.08);
        for (float[] p : many)
            ok(p[0] >= 0 && p[0] <= 1 && p[1] >= 0 && p[1] <= 1, "norm in box");

        // haversine: 0.01 deg lat ~ 1112 m
        close(TrackMath.haversineM(38.05, 114.53, 38.06, 114.53), 1112, 5, "haversine lat");
        close(TrackMath.haversineM(38.05, 114.53, 38.05, 114.53), 0, 1e-9, "haversine zero");

        // altitude stats: zeros ignored, jitter hysteresis
        double[] st = TrackMath.altitudeStats(new double[]{0, 80, 82, 81, 90, 0, 95});
        close(st[0], 80, 1e-9, "alt min");
        close(st[1], 95, 1e-9, "alt max");
        ok(st[2] >= 13 && st[2] <= 17, "alt climb ~15, got " + st[2]);
        double[] none = TrackMath.altitudeStats(new double[]{0, 0, 0});
        ok(Double.isNaN(none[0]) && Double.isNaN(none[2]), "alt all zero -> NaN");
        double[] flat = TrackMath.altitudeStats(new double[]{80, 80.4, 79.8, 80.3});
        close(flat[2], 0, 1e-9, "alt jitter no climb");

        // downsampling
        ok(TrackMath.downsampleIndices(0, 10, null).length == 0, "down empty");
        ok(TrackMath.downsampleIndices(5, 10, null).length == 5, "down keep all");
        int[] idx = TrackMath.downsampleIndices(1000, 100, null);
        ok(idx.length == 100 && idx[0] == 0 && idx[99] == 999, "down ends kept");
        double[] vals = new double[1000];
        vals[555] = 99; // spike inside a bucket must survive
        int[] idx2 = TrackMath.downsampleIndices(1000, 100, vals);
        boolean spike = false;
        for (int i : idx2) if (i == 555) spike = true;
        ok(spike, "down keeps peak");
        for (int i = 1; i < idx2.length; i++)
            ok(idx2[i] >= idx2[i - 1], "down monotonic");

        // scale bar
        close(TrackMath.scaleBarM(0), 0, 0, "scale zero");
        close(TrackMath.scaleBarM(90), 50, 0, "scale 90->50");
        close(TrackMath.scaleBarM(3000), 2000, 0, "scale 3000->2000");
        close(TrackMath.scaleBarM(8), 10, 0, "scale tiny floor");

        System.out.println("TrackMathTest OK, " + checks + " checks");
    }
}
