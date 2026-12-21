package com.xiaonongxingchen.emotodash;

/**
 * Pure math for ride-history track drawing (v2.16): coordinate
 * normalisation with latitude aspect correction, speed colour bands,
 * altitude stats and curve downsampling. No Android imports so the
 * desktop tests can cover it.
 */
public final class TrackMath {
    private TrackMath() {}

    // speed colour bands (km/h): slow blue / mid green / fast orange-red
    public static final double BAND_MID_KMH = 25;
    public static final double BAND_FAST_KMH = 45;

    /** 0 = slow, 1 = mid, 2 = fast. NaN/negative counts as slow. */
    public static int speedBand(double kmh) {
        if (!(kmh >= BAND_MID_KMH)) return 0;
        if (kmh < BAND_FAST_KMH) return 1;
        return 2;
    }

    /**
     * Normalise lat/lon points into a [0,1]x[0,1] box (y down, north
     * up), preserving aspect: longitude degrees are scaled by
     * cos(mean latitude), and the result is centred in the box with
     * {@code pad} fraction padding on the tight axis. Degenerate
     * inputs (0/1 points, identical points, straight vertical or
     * horizontal lines) never produce NaN: they collapse to the
     * centre / a centred line.
     *
     * @return float[n][2] of {x, y} in [0,1]
     */
    public static float[][] normalize(double[] lat, double[] lon, double pad) {
        int n = Math.min(lat.length, lon.length);
        float[][] out = new float[n][2];
        if (n == 0) return out;
        double meanLat = 0;
        for (int i = 0; i < n; i++) meanLat += lat[i];
        meanLat /= n;
        double kx = Math.max(0.05, Math.cos(Math.toRadians(meanLat)));
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[] xs = new double[n], ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = lon[i] * kx;
            ys[i] = lat[i];
            minX = Math.min(minX, xs[i]); maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]); maxY = Math.max(maxY, ys[i]);
        }
        double spanX = maxX - minX, spanY = maxY - minY;
        double span = Math.max(spanX, spanY);
        double usable = Math.max(0.05, 1 - 2 * Math.max(0, Math.min(0.45, pad)));
        for (int i = 0; i < n; i++) {
            double fx = span <= 0 ? 0.5 : (xs[i] - minX) / span;
            double fy = span <= 0 ? 0.5 : (ys[i] - minY) / span;
            // centre the shorter axis inside the box
            double offX = span <= 0 ? 0 : (1 - spanX / span) / 2;
            double offY = span <= 0 ? 0 : (1 - spanY / span) / 2;
            out[i][0] = (float) (0.5 + (fx + offX - 0.5) * usable);
            out[i][1] = (float) (0.5 - (fy + offY - 0.5) * usable);
        }
        return out;
    }

    /** Great-circle distance in metres. */
    public static double haversineM(double lat1, double lon1,
                                    double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371000.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /**
     * Altitude stats from point altitudes: {min, max, climb}.
     * Altitudes of exactly 0 are treated as "no fix" (GPS altitude is
     * often 0 indoors) and ignored unless every point is 0. Climb
     * sums only rises above a 1 m hysteresis so GPS altitude jitter
     * does not inflate it. Returns NaNs when there is no usable data.
     */
    public static double[] altitudeStats(double[] alt) {
        double min = Double.NaN, max = Double.NaN;
        for (double a : alt) {
            if (a == 0 || Double.isNaN(a)) continue;
            if (Double.isNaN(min) || a < min) min = a;
            if (Double.isNaN(max) || a > max) max = a;
        }
        if (Double.isNaN(min)) return new double[]{Double.NaN, Double.NaN, Double.NaN};
        double climb = 0, ref = Double.NaN;
        for (double a : alt) {
            if (a == 0 || Double.isNaN(a)) continue;
            if (Double.isNaN(ref)) { ref = a; continue; }
            if (a - ref >= 1.0) { climb += a - ref; ref = a; }
            else if (ref - a >= 1.0) { ref = a; }
        }
        return new double[]{min, max, climb};
    }

    /**
     * Indices to keep when downsampling n samples to at most maxOut
     * for curve drawing. Always keeps first and last; keeps local
     * peaks roughly by taking the max-|value| sample per bucket when
     * values are given (pass null for plain stride sampling).
     */
    public static int[] downsampleIndices(int n, int maxOut, double[] values) {
        if (n <= 0 || maxOut <= 0) return new int[0];
        if (n <= maxOut) {
            int[] all = new int[n];
            for (int i = 0; i < n; i++) all[i] = i;
            return all;
        }
        if (maxOut == 1) return new int[]{0};
        int[] out = new int[maxOut];
        out[0] = 0;
        out[maxOut - 1] = n - 1;
        for (int b = 1; b < maxOut - 1; b++) {
            int lo = (int) ((long) b * n / maxOut);
            int hi = (int) ((long) (b + 1) * n / maxOut);
            int pick = lo;
            if (values != null && values.length >= n) {
                double best = -1;
                for (int i = lo; i < hi && i < n; i++) {
                    double v = Math.abs(values[i]);
                    if (!Double.isNaN(v) && v > best) { best = v; pick = i; }
                }
            }
            out[b] = Math.min(pick, n - 1);
        }
        return out;
    }

    /** Nice round scale-bar length (metres) not exceeding spanM. */
    public static double scaleBarM(double spanM) {
        if (!(spanM > 0)) return 0;
        double[] steps = {10, 20, 50, 100, 200, 500, 1000, 2000, 5000,
                10000, 20000, 50000, 100000};
        double best = steps[0];
        for (double s : steps) if (s <= spanM) best = s;
        return best;
    }
}
