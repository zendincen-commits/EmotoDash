import com.xiaonongxingchen.emotodash.TileMath;

/** Desktop JVM checks for TileMath. Run:
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/TileMath.java tests/TileMathTest.java
 *  java -cp /tmp/tm TileMathTest */
public class TileMathTest {
    static int checks;
    static void eq(Object a, Object b, String what) {
        checks++;
        if (!a.equals(b)) throw new AssertionError(what + ": " + a + " != " + b);
    }
    static void close(double a, double b, double eps, String what) {
        checks++;
        if (Math.abs(a - b) > eps) throw new AssertionError(what + ": " + a + " != " + b);
    }
    public static void main(String[] args) {
        // Known tile for Beijing (39.9042, 116.4074) at z10 / z16.
        eq(TileMath.lonToTileX(116.4074, 10), 843, "Beijing tileX z10");
        eq(TileMath.latToTileY(39.9042, 10), 388, "Beijing tileY z10");
        eq(TileMath.lonToTileX(116.4074, 16), 53959, "Beijing tileX z16");
        eq(TileMath.latToTileY(39.9042, 16), 24833, "Beijing tileY z16");
        // Origin / edges.
        eq(TileMath.lonToTileX(0, 1), 1, "origin tileX");
        eq(TileMath.latToTileY(0, 1), 1, "origin tileY");
        eq(TileMath.lonToTileX(-180, 5), 0, "west edge");
        eq(TileMath.lonToTileX(179.999, 5), 31, "east edge");
        eq(TileMath.latToTileY(89, 5), 0, "lat clamp north");
        eq(TileMath.latToTileY(-89, 5), 31, "lat clamp south");
        // Round-trip world coords at fractional zoom.
        for (double z : new double[]{3, 10.5, 16, 18}) {
            close(TileMath.worldXToLon(TileMath.lonToWorldX(116.4074, z), z), 116.4074, 1e-9, "lon roundtrip z" + z);
            close(TileMath.worldYToLat(TileMath.latToWorldY(39.9042, z), z), 39.9042, 1e-9, "lat roundtrip z" + z);
        }
        close(TileMath.normalizeLon(190), -170, 0, "normalize 190");
        close(TileMath.normalizeLon(-190), 170, 0, "normalize -190");
        close(TileMath.angleDelta(10, 350), 20, 0, "angleDelta wrap");
        close(TileMath.angleDelta(350, 10), -20, 0, "angleDelta wrap neg");
        // URL construction, esp. Esri z/y/x order.
        eq(TileMath.tileUrl(TileMath.SRC_GEOQ, 16, 53959, 24833),
           "https://map.geoq.cn/ArcGIS/rest/services/ChinaOnlineCommunity/MapServer/tile/16/24833/53959", "GeoQ url z/y/x");
        eq(TileMath.tileUrl(TileMath.SRC_GEOQ_NIGHT, 16, 53959, 24833),
           "https://map.geoq.cn/ArcGIS/rest/services/ChinaOnlineStreetPurplishBlue/MapServer/tile/16/24833/53959", "GeoQ night url");
        // v1.2 sources (CARTO/GeoQ-gray removed).
        if (!TileMath.tileUrl(TileMath.SRC_OPENTOPO, 16, 53959, 24833)
                .endsWith(".tile.opentopomap.org/16/53959/24833.png"))
            throw new AssertionError("OpenTopoMap url");
        checks++;
        if (!TileMath.tileUrl(TileMath.SRC_HOT, 16, 53959, 24833)
                .endsWith(".tile.openstreetmap.fr/hot/16/53959/24833.png"))
            throw new AssertionError("HOT url");
        checks++;
        eq(TileMath.tileUrl(TileMath.SRC_CUSTOM, 16, 53959, 24833,
                "https://t.example.com/{z}/{x}/{y}.png"),
           "https://t.example.com/16/53959/24833.png", "custom url");
        eq(TileMath.tileUrl(TileMath.SRC_OSM, 16, 53959, 24833),
           "https://tile.openstreetmap.org/16/53959/24833.png", "OSM url");
        if (!TileMath.isGcjSource(TileMath.SRC_GEOQ) || TileMath.isGcjSource(TileMath.SRC_OPENTOPO)
                || TileMath.isGcjSource(TileMath.SRC_ESRI) || TileMath.isGcjSource(TileMath.SRC_OSM))
            throw new AssertionError("isGcjSource wrong");
        checks++;
        // GCJ-02: Tiananmen WGS84 (39.9093, 116.3974) -> approx (39.9107, 116.4037)
        double[] g = TileMath.wgsToGcj(39.9093, 116.3974);
        close(g[0], 39.9107, 0.001, "GCJ lat Tiananmen");
        close(g[1], 116.4037, 0.001, "GCJ lon Tiananmen");
        double[] w = TileMath.gcjToWgs(g[0], g[1]);
        close(w[0], 39.9093, 1e-5, "GCJ inverse lat");
        close(w[1], 116.3974, 1e-5, "GCJ inverse lon");
        double[] outside = TileMath.wgsToGcj(51.5074, -0.1278); // London: unchanged
        close(outside[0], 51.5074, 0, "out of China lat unchanged");
        close(outside[1], -0.1278, 0, "out of China lon unchanged");
        eq(TileMath.tileUrl(TileMath.SRC_ESRI, 16, 53959, 24833),
           "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/16/24833/53959", "Esri url z/y/x");
        // Auto-zoom ladder is monotonic non-increasing with speed.
        double prev = 99;
        for (double kmh = 0; kmh <= 120; kmh += 5) {
            double z = TileMath.zoomForSpeed(kmh);
            if (z > prev) throw new AssertionError("zoomForSpeed not monotonic at " + kmh);
            prev = z;
        }
        checks++;
        System.out.println("TileMathTest OK (" + checks + " checks)");
    }
}
