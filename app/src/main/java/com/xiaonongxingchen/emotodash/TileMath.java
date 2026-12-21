package com.xiaonongxingchen.emotodash;

/**
 * Pure Web-Mercator / tile-source math for the fallback map. No Android
 * dependencies so it can be unit-checked on a desktop JVM
 * (see tests/TileMathTest.java). GPS coordinates are WGS-84; GeoQ sources are GCJ-02 (converted).
 */
public final class TileMath {
    private TileMath() {}

    public static final int TILE = 256;
    public static final int MIN_ZOOM = 3;
    public static final double MAX_LAT = 85.05112878;

    // Tile sources v1.2 (index persisted in Prefs "tile_source_v12").
    // CARTO removed: its rastertiles endpoint now returns HTTP 200
    // "API KEY REQUIRED" placeholder tiles (user screenshot 2026-12-13).
    // GeoQ kept last: tiles failed both from VM and on the user's phone.
    // Order = auto-failover order; placeholder/uniform tiles count as
    // failures (see isUniformPlaceholder) so failover keeps walking.
    public static final int SRC_OPENTOPO = 0;
    public static final int SRC_HOT = 1;
    public static final int SRC_OSM = 2;
    public static final int SRC_OSM_DE = 3;
    public static final int SRC_CYCLOSM = 4;
    public static final int SRC_ESRI = 5;
    public static final int SRC_GEOQ = 6;
    public static final int SRC_GEOQ_NIGHT = 7;
    public static final int SRC_CUSTOM = 8;
    public static final int SRC_DEFAULT = SRC_OPENTOPO;
    public static final String[] SOURCE_NAMES = {
            "OpenTopoMap（推荐）",
            "HOT 人道主义图",
            "OpenStreetMap",
            "OpenStreetMap DE",
            "CyclOSM 骑行图",
            "Esri 街道图（城市细节少）",
            "GeoQ 彩色（可能不可用）",
            "GeoQ 午夜蓝（可能不可用）",
            "自定义图源",
    };
    public static final String[] SOURCE_ATTRIBUTION = {
            "\u00a9 OpenStreetMap contributors, SRTM | \u00a9 OpenTopoMap (CC-BY-SA)",
            "\u00a9 OpenStreetMap contributors | HOT",
            "\u00a9 OpenStreetMap contributors",
            "\u00a9 OpenStreetMap contributors",
            "\u00a9 OpenStreetMap contributors | CyclOSM",
            "Esri, HERE, Garmin, \u00a9 OpenStreetMap contributors",
            "GeoQ 智图 · ArcGIS中国（地图慧）",
            "GeoQ 智图 · ArcGIS中国（地图慧）",
            "自定义图源",
    };
    private static final int[] SOURCE_MAX_ZOOM = {17, 19, 19, 19, 18, 13, 18, 18, 19}; // Esri: z14+ placeholder in China (tested)
    /** Auto-failover walk order (custom excluded: user-chosen only). */
    public static final int[] AUTO_ORDER = {
            SRC_OPENTOPO, SRC_HOT, SRC_OSM, SRC_OSM_DE,
            SRC_CYCLOSM, SRC_ESRI, SRC_GEOQ, SRC_GEOQ_NIGHT};

    public static int clampSource(int s) {
        return (s < 0 || s >= SOURCE_NAMES.length) ? SRC_DEFAULT : s;
    }

    /** Next source for manual cycling; skips custom unless a URL is set. */
    public static int nextSource(int s, boolean hasCustom) {
        int n = clampSource(s);
        for (int i = 0; i < SOURCE_NAMES.length; i++) {
            n = (n + 1) % SOURCE_NAMES.length;
            if (n != SRC_CUSTOM || hasCustom) return n;
        }
        return SRC_DEFAULT;
    }

    public static int nextSource(int s) { return nextSource(s, false); }

    /** Next auto-failover source after {@code s} (wraps; custom -> default). */
    public static int nextAutoSource(int s) {
        for (int i = 0; i < AUTO_ORDER.length; i++) {
            if (AUTO_ORDER[i] == s) return AUTO_ORDER[(i + 1) % AUTO_ORDER.length];
        }
        return SRC_DEFAULT;
    }

    public static int maxZoom(int source) {
        return SOURCE_MAX_ZOOM[clampSource(source)];
    }

    /** GeoQ China basemaps are GCJ-02 shifted; OSM-derived/Esri/custom are
     *  assumed WGS-84. Plot GPS accordingly. */
    public static boolean isGcjSource(int source) {
        int s = clampSource(source);
        return s == SRC_GEOQ || s == SRC_GEOQ_NIGHT;
    }

    public static boolean isValidCustomTemplate(String t) {
        if (t == null) return false;
        String u = t.trim();
        return (u.startsWith("https://") || u.startsWith("http://"))
                && u.contains("{z}") && u.contains("{x}") && u.contains("{y}")
                && u.length() < 512 && !u.contains(" ");
    }

    /** Tile URL. NOTE: GeoQ/Esri order path segments z/y/x, others z/x/y.
     *  Subdomain rotation by (x+y) spreads load per provider policy. */
    public static String tileUrl(int source, int z, int x, int y) {
        return tileUrl(source, z, x, y, null);
    }

    public static String tileUrl(int source, int z, int x, int y, String customTemplate) {
        int s = clampSource(source);
        String sub = String.valueOf("abc".charAt(Math.abs(x + y) % 3));
        switch (s) {
            case SRC_HOT:
                // Wikimedia osm-intl rejected in testing: HTTP 403
                // (tiles restricted to Wikimedia sites). HOT verified real.
                return "https://" + sub + ".tile.openstreetmap.fr/hot/"
                        + z + "/" + x + "/" + y + ".png";
            case SRC_OSM:
                return "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
            case SRC_OSM_DE:
                return "https://tile.openstreetmap.de/" + z + "/" + x + "/" + y + ".png";
            case SRC_CYCLOSM:
                return "https://" + sub + ".tile-cyclosm.openstreetmap.fr/cyclosm/"
                        + z + "/" + x + "/" + y + ".png";
            case SRC_ESRI:
                return "https://server.arcgisonline.com/ArcGIS/rest/services/"
                        + "World_Street_Map/MapServer/tile/" + z + "/" + y + "/" + x;
            case SRC_GEOQ:
                return "https://map.geoq.cn/ArcGIS/rest/services/ChinaOnlineCommunity"
                        + "/MapServer/tile/" + z + "/" + y + "/" + x;
            case SRC_GEOQ_NIGHT:
                return "https://map.geoq.cn/ArcGIS/rest/services/ChinaOnlineStreetPurplishBlue"
                        + "/MapServer/tile/" + z + "/" + y + "/" + x;
            case SRC_CUSTOM:
                if (isValidCustomTemplate(customTemplate)) {
                    return customTemplate.trim()
                            .replace("{z}", String.valueOf(z))
                            .replace("{x}", String.valueOf(x))
                            .replace("{y}", String.valueOf(y));
                }
                return tileUrl(SRC_DEFAULT, z, x, y, null);
            case SRC_OPENTOPO:
            default:
                return "https://" + sub + ".tile.opentopomap.org/"
                        + z + "/" + x + "/" + y + ".png";
        }
    }

    // ---------- placeholder-tile detection ----------
    /** Share (0..1) of the dominant colour, quantised to 4 bits/channel so
     *  near-uniform placeholder art (grey + faint watermark text) counts. */
    public static double dominantColourShare(int[] argbPixels) {
        if (argbPixels == null || argbPixels.length == 0) return 1.0;
        java.util.HashMap<Integer, Integer> counts = new java.util.HashMap<>();
        int best = 0;
        for (int px : argbPixels) {
            int key = ((px >> 20) & 0xF00) | ((px >> 12) & 0xF0) | ((px >> 4) & 0xF);
            Integer c = counts.get(key);
            int n = c == null ? 1 : c + 1;
            counts.put(key, n);
            if (n > best) best = n;
        }
        return best / (double) argbPixels.length;
    }

    /** True if the tile is (near-)uniform: a placeholder/no-data tile such
     *  as CARTO's "API KEY REQUIRED" or Esri's uniform-grey no-data tile.
     *  Such tiles must count as load FAILURES, never be cached/shown. */
    public static boolean isUniformPlaceholder(int[] argbPixels) {
        return dominantColourShare(argbPixels) > 0.92;
    }

    // ---------- WGS-84 <-> GCJ-02 (standard transform) ----------
    private static final double GCJ_A = 6378245.0;
    private static final double GCJ_EE = 0.00669342162296594323;

    public static boolean outOfChina(double lat, double lon) {
        return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    /** Returns {lat, lon} in GCJ-02 for a WGS-84 input (unchanged outside China). */
    public static double[] wgsToGcj(double lat, double lon) {
        if (outOfChina(lat, lon)) return new double[]{lat, lon};
        double dLat = transformLat(lon - 105.0, lat - 35.0);
        double dLon = transformLon(lon - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - GCJ_EE * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((GCJ_A * (1 - GCJ_EE)) / (magic * sqrtMagic) * Math.PI);
        dLon = (dLon * 180.0) / (GCJ_A / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{lat + dLat, lon + dLon};
    }

    /** Approximate inverse (iterative), for plotting GCJ-02 points on WGS-84 tiles. */
    public static double[] gcjToWgs(double lat, double lon) {
        if (outOfChina(lat, lon)) return new double[]{lat, lon};
        double wLat = lat, wLon = lon;
        for (int i = 0; i < 5; i++) {
            double[] g = wgsToGcj(wLat, wLon);
            wLat -= g[0] - lat;
            wLon -= g[1] - lon;
        }
        return new double[]{wLat, wLon};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y
                + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLon(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y
                + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    /** World size in tile-pixels at a (possibly fractional) zoom level. */
    public static double worldSize(double zoom) {
        return TILE * Math.pow(2.0, zoom);
    }

    public static double lonToWorldX(double lon, double zoom) {
        return (normalizeLon(lon) + 180.0) / 360.0 * worldSize(zoom);
    }

    public static double latToWorldY(double lat, double zoom) {
        double clamped = Math.max(-MAX_LAT, Math.min(MAX_LAT, lat));
        double s = Math.sin(Math.toRadians(clamped));
        return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * worldSize(zoom);
    }

    public static double worldXToLon(double x, double zoom) {
        return normalizeLon(x / worldSize(zoom) * 360.0 - 180.0);
    }

    public static double worldYToLat(double y, double zoom) {
        double n = Math.PI * (1 - 2 * y / worldSize(zoom));
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    public static int lonToTileX(double lon, int z) {
        int n = 1 << z;
        int x = (int) Math.floor((normalizeLon(lon) + 180.0) / 360.0 * n);
        return Math.max(0, Math.min(n - 1, x));
    }

    public static int latToTileY(double lat, int z) {
        int n = 1 << z;
        int y = (int) Math.floor(latToWorldY(lat, z) / TILE);
        return Math.max(0, Math.min(n - 1, y));
    }

    public static double normalizeLon(double lon) {
        double r = lon % 360.0;
        if (r > 180) r -= 360;
        if (r < -180) r += 360;
        return r;
    }

    /** Shortest signed angular difference a-b in degrees, in (-180, 180]. */
    public static double angleDelta(double a, double b) {
        double d = (a - b) % 360.0;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }

    /** Target fallback-map zoom for a riding speed (auto-zoom). */
    public static double zoomForSpeed(double kmh) {
        if (kmh < 5) return 17.0;
        if (kmh < 25) return 16.5;
        if (kmh < 45) return 16.0;
        if (kmh < 70) return 15.5;
        return 15.0;
    }
}
