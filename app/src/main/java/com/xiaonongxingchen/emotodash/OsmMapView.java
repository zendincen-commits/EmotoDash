package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.location.Location;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Fallback tile map used when no Gaode key is filled in (or the user forces
 * fallback in Settings): raster tiles drawn on a plain Canvas, no extra
 * dependencies. v1.2 sources are verified-real tile services
 * (OpenTopoMap default, HOT, OSM variants, CyclOSM, Esri, GeoQ last,
 * plus a user custom XYZ template); CARTO was removed because it served
 * "API KEY REQUIRED" placeholder tiles. Near-uniform placeholder tiles
 * count as failures, so auto-failover walks the source list until real
 * tiles appear and remembers the working source.
 *
 * Coordinates: GPS/track are stored WGS-84. GeoQ basemaps are GCJ-02
 * shifted, so positions are converted WGS-84 -> GCJ-02 before plotting on
 * GeoQ sources; OSM-derived/Esri/custom are WGS-84 and plotted directly.
 * Only visible tiles (+1 tile margin) are fetched, with an app-identifying
 * User-Agent, memory + disk caching and on-map attribution.
 */
public class OsmMapView extends View {
    public interface Listener {
        void onFollowModeChanged(int mode);
        void onSourceChanged(int source, boolean automatic);
    }

    private static final String USER_AGENT =
            "EmotoDash/1.2 (Android; personal e-motorcycle dashboard)";
    private static final long DISK_CAP_BYTES = 50L * 1024 * 1024;
    private static final long FAIL_RETRY_MS = 20_000;
    private static final int AUTO_SWITCH_FAILURES = 4;
    // Auto-failover order lives in TileMath.AUTO_ORDER (CARTO removed in
    // v1.2: it served "API KEY REQUIRED" placeholder tiles).

    private final float densityFactor;
    private final File cacheRoot;
    private final LruCache<String, Bitmap> memCache;
    private final ThreadPoolExecutor executor;
    private final Set<String> pending = new HashSet<>();
    private final Map<String, Long> failedAt = new HashMap<>();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private Listener listener;
    private boolean active = true;
    private volatile boolean shutdown;
    private int source;
    private volatile int consecutiveFailures;
    private volatile boolean sourceHadSuccess;
    private long lastFailMs;
    private long lastPruneMs;

    // map state (main thread); canonical coords are WGS-84
    private double zoomLevel = 16.0;
    private boolean manualZoom;
    private boolean hasCenter;
    private double centerLat, centerLon;      // WGS-84
    private boolean hasFix;
    private double myLat, myLon;              // WGS-84 (demo overrides)
    private double realLat, realLon;          // last real fix WGS-84
    private boolean hasRealFix;
    private boolean demoActive;
    private boolean locationWeak;
    private float compassHeading = -1;
    private float headingDeg = -1;
    private float accuracyM = -1;
    private double speedKmh;
    private float rotationDeg;                // canvas rotation (heading-up)
    /** Fraction of width not covered by the instrument cabin (v2.1):
     *  map centre, status pill and attribution live in this area. */
    private float visibleFrac = 1f;
    private int safeL, safeT;
    private int bottomReservePx;
    public void setVisibleFrac(float f) {
        visibleFrac = Math.max(0.3f, Math.min(1f, f));
        invalidate();
    }
    /** Safe insets + bottom reserve (dock row) from MainActivity. */
    public void setLayoutInsets(int safeL, int safeT, int bottomReservePx) {
        this.safeL = Math.max(0, safeL);
        this.safeT = Math.max(0, safeT);
        this.bottomReservePx = Math.max(0, bottomReservePx);
        invalidate();
    }
    private float focusX(int w) { return w * visibleFrac / 2f; }
    /** v2.6 hidden layout: only map + self marker (+ attribution). */
    private boolean chromeVisible = true;
    public void setChromeVisible(boolean visible) {
        chromeVisible = visible;
        invalidate();
    }
    private List<double[]> track = new ArrayList<>(); // WGS-84 {lat,lon}
    private int lastTrackSize = -1;
    private boolean hasDest;
    private double destLat, destLon;          // WGS-84
    private String destName = "";

    private float downX, downY, lastX, lastY;
    private boolean dragging;

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint dimPaint = new Paint();
    private final Paint trackUnderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint conePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Paint accPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();

    public OsmMapView(Context ctx) {
        super(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        densityFactor = Math.max(1f, Math.min(2.5f, d));
        bottomReservePx = Ui.dp(ctx, 92);
        cacheRoot = cacheDir(ctx);
        source = Prefs.tileSource(ctx);
        Diag.currentSourceName = TileMath.SOURCE_NAMES[source];
        memCache = new LruCache<String, Bitmap>(16 * 1024) {
            @Override protected int sizeOf(String key, Bitmap bmp) {
                return Math.max(1, bmp.getByteCount() / 1024);
            }
        };
        executor = new ThreadPoolExecutor(6, 6, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(128),
                new ThreadFactory() {
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "fallback-tile");
                        t.setDaemon(true);
                        return t;
                    }
                });
        executor.allowCoreThreadTimeOut(true);

        bgPaint.setColor(Color.rgb(242, 239, 233));
        gridPaint.setColor(Color.argb(60, 120, 130, 140));
        gridPaint.setStrokeWidth(1f);
        dimPaint.setColor(Color.argb(105, 4, 10, 18));
        trackUnderPaint.setStyle(Paint.Style.STROKE);
        trackUnderPaint.setStrokeCap(Paint.Cap.ROUND);
        trackUnderPaint.setStrokeJoin(Paint.Join.ROUND);
        trackUnderPaint.setColor(Color.argb(200, 255, 255, 255));
        trackUnderPaint.setStrokeWidth(Ui.dp(ctx, 8));
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeJoin(Paint.Join.ROUND);
        trackPaint.setColor(Ui.ACCENT);
        trackPaint.setStrokeWidth(Ui.dp(ctx, 5));
        conePaint.setColor(Color.argb(90, 53, 182, 255));
        accPaint.setColor(Color.argb(36, 53, 182, 255));
        pillPaint.setColor(Color.argb(200, 255, 255, 255));
        setBackgroundColor(Ui.PANEL);

        scaleDetector = new ScaleGestureDetector(ctx,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector det) {
                        double dz = Math.log(det.getScaleFactor()) / Math.log(2.0);
                        setZoomLevel(zoomLevel + dz, true);
                        return true;
                    }
                });
        gestureDetector = new GestureDetector(ctx,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        setZoomLevel(zoomLevel + 1, true);
                        return true;
                    }
                });
    }

    // ---------- cache dir helpers (also used by Settings) ----------
    public static File cacheDir(Context ctx) {
        // v2: v1.1 cache may hold CARTO placeholder tiles; never reuse it.
        return new File(ctx.getCacheDir(), "osm_tiles_v2");
    }

    /** Delete the v1.1 tile cache (placeholder-contaminated). */
    public static void purgeLegacyCache(Context ctx) {
        deleteRecursively(new File(ctx.getCacheDir(), "osm_tiles"));
    }

    public static long cacheSizeBytes(Context ctx) {
        return dirSize(cacheDir(ctx));
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) total += dirSize(k);
        return total;
    }

    public static void clearCache(Context ctx) {
        deleteRecursively(cacheDir(ctx));
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursively(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private File sourceDir(int src) {
        return new File(cacheRoot, "src" + src);
    }

    // ---------- public control ----------
    public void setListener(Listener l) { listener = l; }
    public int getSource() { return source; }
    public int followMode() { return Prefs.followMode(getContext()); }
    public boolean isFollow() { return followMode() != 0; }

    public void setFollowMode(int mode) {
        Prefs.get(getContext()).edit().putInt("follow_mode", mode).apply();
        if (mode != 0) manualZoom = false;
        if (listener != null) listener.onFollowModeChanged(mode);
        invalidate();
    }

    public void recenter() {
        if (followMode() == 0) setFollowMode(1);
        manualZoom = false;
        if (hasFix) { centerLat = myLat; centerLon = myLon; hasCenter = true; }
        invalidate();
    }

    public void zoomBy(int delta) { setZoomLevel(zoomLevel + delta, true); }

    private void setZoomLevel(double z, boolean manual) {
        double clamped = Math.max(TileMath.MIN_ZOOM,
                Math.min(TileMath.maxZoom(source), z));
        if (manual) manualZoom = true;
        if (Math.abs(clamped - zoomLevel) > 0.001) {
            zoomLevel = clamped;
            invalidate();
        }
    }

    /** Switch tile source (settings or auto-fallback). Persists as default. */
    public void setSource(int newSource, boolean automatic) {
        newSource = TileMath.clampSource(newSource);
        if (newSource == source && !automatic) return;
        source = newSource;
        consecutiveFailures = 0;
        sourceHadSuccess = false;
        synchronized (pending) { failedAt.clear(); }
        memCache.evictAll();
        Prefs.setTileSource(getContext(), source);
        Diag.currentSourceName = TileMath.SOURCE_NAMES[source];
        if (listener != null) listener.onSourceChanged(source, automatic);
        invalidate();
    }

    /** GPS fix (WGS-84) from Engine via MapPane. Main thread. */
    public void onLocation(Location loc, float heading, double speedKmhIn,
                           boolean weak, float compassDeg) {
        if (loc == null) return;
        noteRealLocation(loc);
        if (demoActive) return;
        myLat = realLat; myLon = realLon;
        hasFix = true;
        accuracyM = loc.hasAccuracy() ? loc.getAccuracy() : -1;
        locationWeak = weak;
        compassHeading = compassDeg;
        if (heading >= 0) headingDeg = heading;
        speedKmh = speedKmhIn;
        if (!hasCenter) {
            centerLat = myLat; centerLon = myLon; hasCenter = true;
        }
        invalidate();
    }

    public void noteRealLocation(Location loc) {
        if (loc == null) return;
        realLat = loc.getLatitude(); realLon = loc.getLongitude();
        hasRealFix = true;
    }

    public void setCompassHeading(float deg) { compassHeading = deg; }
    public void setLocationWeak(boolean weak) {
        if (weak != locationWeak) { locationWeak = weak; invalidate(); }
    }

    /** v2.5 map-page demo: simulated fix drives marker + follow. */
    public void setDemoLocation(double lat, double lon, float heading,
                                double speedKmhIn) {
        demoActive = true;
        myLat = lat; myLon = lon; hasFix = true;
        headingDeg = heading;
        speedKmh = speedKmhIn;
        accuracyM = 8f;
        if (!hasCenter) { centerLat = lat; centerLon = lon; hasCenter = true; }
        invalidate();
    }

    public void clearDemo() {
        demoActive = false;
        if (hasRealFix) {
            myLat = realLat; myLon = realLon; hasFix = true;
            centerLat = myLat; centerLon = myLon; hasCenter = true;
        }
        invalidate();
    }

    public void setTrack(List<double[]> trackWgs) {
        if (trackWgs == null || trackWgs.size() == lastTrackSize) return;
        lastTrackSize = trackWgs.size();
        track = new ArrayList<>(trackWgs);
        invalidate();
    }

    public void showDestinationWgs(double lat, double lon, String name) {
        hasDest = true;
        destLat = lat; destLon = lon;
        destName = name == null ? "目的地" : name;
        centerLat = lat; centerLon = lon; hasCenter = true;
        setFollowMode(0);
        if (zoomLevel < 15) zoomLevel = 16;
        invalidate();
    }

    public void setActive(boolean a) {
        active = a;
        if (a) invalidate();
    }

    public void trimMemory() { memCache.trimToSize(memCache.maxSize() / 2); }

    public void shutdown() {
        shutdown = true;
        executor.shutdownNow();
        memCache.evictAll();
    }

    // ---------- coordinate conversion for display ----------
    private double[] disp(double latWgs, double lonWgs) {
        return TileMath.isGcjSource(source)
                ? TileMath.wgsToGcj(latWgs, lonWgs)
                : new double[]{latWgs, lonWgs};
    }

    private double[] undisp(double latDisp, double lonDisp) {
        return TileMath.isGcjSource(source)
                ? TileMath.gcjToWgs(latDisp, lonDisp)
                : new double[]{latDisp, lonDisp};
    }

    // ---------- touch: drag pan + pinch zoom + double-tap zoom ----------
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        gestureDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                lastX = e.getX(); lastY = e.getY();
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (e.getPointerCount() > 1 || scaleDetector.isInProgress()) {
                    lastX = e.getX(); lastY = e.getY();
                    return true;
                }
                float dx = e.getX() - lastX;
                float dy = e.getY() - lastY;
                lastX = e.getX(); lastY = e.getY();
                if (!dragging && Math.hypot(e.getX() - downX, e.getY() - downY) > Ui.dp(getContext(), 8)) {
                    dragging = true;
                    if (followMode() != 0 && hasCenter) setFollowMode(0);
                }
                if (dragging && hasCenter) {
                    // screen delta -> map delta (undo canvas rotation), centre moves opposite
                    double rad = Math.toRadians(-rotationDeg);
                    double mdx = dx * Math.cos(rad) - dy * Math.sin(rad);
                    double mdy = dx * Math.sin(rad) + dy * Math.cos(rad);
                    int tz = tileZoom();
                    double scale = tileScale(tz);
                    double[] c = disp(centerLat, centerLon);
                    double cx = TileMath.lonToWorldX(c[1], tz) - mdx / scale;
                    double cy = TileMath.latToWorldY(c[0], tz) - mdy / scale;
                    double size = TileMath.worldSize(tz);
                    cy = Math.max(0, Math.min(size, cy));
                    double[] wgs = undisp(TileMath.worldYToLat(cy, tz),
                            TileMath.worldXToLon(cx, tz));
                    centerLat = wgs[0];
                    centerLon = TileMath.normalizeLon(wgs[1]);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private int tileZoom() {
        return Math.max(TileMath.MIN_ZOOM,
                Math.min(TileMath.maxZoom(source), (int) Math.round(zoomLevel)));
    }

    /** Screen px per tile-pixel at the current fractional zoom. */
    private double tileScale(int tz) {
        return densityFactor * Math.pow(2.0, zoomLevel - tz);
    }

    // ---------- drawing ----------
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (!hasCenter) {
            canvas.drawColor(Ui.PANEL);
            drawPlaceholder(canvas, w, h);
            drawAttribution(canvas, w, h);
            return;
        }

        boolean follow = followMode() != 0 || demoActive;
        boolean settling = false;
        if (follow && hasFix && !dragging) {
            double dLat = myLat - centerLat;
            double dLon = TileMath.normalizeLon(myLon - centerLon);
            if (Math.abs(dLat) > 0.02 || Math.abs(dLon) > 0.02) {
                centerLat = myLat; centerLon = myLon; // far jump: snap
            } else if (Math.abs(dLat) > 1e-6 || Math.abs(dLon) > 1e-6) {
                centerLat += dLat * 0.25;
                centerLon = TileMath.normalizeLon(centerLon + dLon * 0.25);
                settling = true;
            }
            if (Prefs.mapAutoZoom(getContext()) && !manualZoom) {
                double target = TileMath.zoomForSpeed(speedKmh);
                if (Math.abs(target - zoomLevel) > 0.02) {
                    zoomLevel += (target - zoomLevel) * 0.08;
                    settling = true;
                }
            }
        }
        // Smooth heading-up rotation.
        float targetRot = (followMode() == 2 && followMode() != 0 && headingDeg >= 0)
                ? -headingDeg : 0f;
        double rotDelta = TileMath.angleDelta(targetRot, rotationDeg);
        if (Math.abs(rotDelta) > 0.1) {
            rotationDeg = (float) ((rotationDeg + rotDelta * 0.18 + 360) % 360);
            settling = true;
        } else {
            rotationDeg = targetRot;
        }
        if (settling) postInvalidateDelayed(33);

        int tz = tileZoom();
        double scale = tileScale(tz);
        double[] c = disp(centerLat, centerLon);
        double cx = TileMath.lonToWorldX(c[1], tz);
        double cy = TileMath.latToWorldY(c[0], tz);
        // Cover the rotated viewport: use half-diagonal as extent.
        double halfDiag = Math.hypot(w, h) / 2.0 / scale;
        int n = 1 << tz;
        int tx0 = (int) Math.floor((cx - halfDiag) / TileMath.TILE) - 1;
        int tx1 = (int) Math.floor((cx + halfDiag) / TileMath.TILE) + 1;
        int ty0 = Math.max(0, (int) Math.floor((cy - halfDiag) / TileMath.TILE) - 1);
        int ty1 = Math.min(n - 1, (int) Math.floor((cy + halfDiag) / TileMath.TILE) + 1);

        canvas.drawRect(0, 0, w, h, bgPaint);
        canvas.save();
        canvas.rotate(rotationDeg, focusX(w), h / 2f);
        int drawn = 0, missing = 0;
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int wrappedX = ((tx % n) + n) % n;
                float left = (float) ((tx * (double) TileMath.TILE - cx) * scale + focusX(w));
                float top = (float) ((ty * (double) TileMath.TILE - cy) * scale + h / 2.0);
                float size = (float) (TileMath.TILE * scale);
                String key = source + "/" + tz + "/" + wrappedX + "/" + ty;
                Bitmap bmp = memCache.get(key);
                if (bmp == null) {
                    missing++;
                    // placeholder grid while loading
                    tmpRect.set(left, top, left + size, top + size);
                    canvas.drawRect(tmpRect, gridPaint);
                    requestTile(source, tz, wrappedX, ty, key);
                    continue;
                }
                tmpRect.set(left, top, left + size, top + size);
                canvas.drawBitmap(bmp, null, tmpRect, tilePaint);
                drawn++;
            }
        }
        if (Prefs.fallbackNightDim(getContext()) && !Ui.day
                && source != TileMath.SRC_GEOQ_NIGHT) {
            canvas.drawRect(-w, -h, w * 2f, h * 2f, dimPaint);
        }
        drawTrack(canvas, tz, scale, cx, cy, w, h);
        if (hasDest) drawDest(canvas, tz, scale, cx, cy, w, h);
        if (hasFix) drawMarker(canvas, tz, scale, cx, cy, w, h);
        canvas.restore();

        if (chromeVisible) drawNorth(canvas, w);
        if (chromeVisible && missing > 0) {
            boolean netFail = drawn == 0 && System.currentTimeMillis() - lastFailMs < 60_000;
            drawStatusPill(canvas, w, h, netFail
                    ? "地图瓦片加载失败，正在自动切换图源…"
                    : "地图加载中…（" + TileMath.SOURCE_NAMES[source] + "）");
        }
        drawAttribution(canvas, w, h);
        // keep the self-marker pulse breathing
        if (active && hasFix) postInvalidateDelayed(50);
    }

    private float sx(double worldX, double cx, double scale, int w) {
        return (float) ((worldX - cx) * scale + focusX(w));
    }

    private float sy(double worldY, double cy, double scale, int h) {
        return (float) ((worldY - cy) * scale + h / 2.0);
    }

    private void drawPlaceholder(Canvas canvas, int w, int h) {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        textPaint.setTextSize(Ui.dp(getContext(), 20));
        textPaint.setColor(Ui.TEXT);
        canvas.drawText("等待 GPS 定位…", focusX(w), h / 2f - Ui.dp(getContext(), 28), textPaint);
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(Ui.dp(getContext(), 14));
        textPaint.setColor(Ui.SUB);
        canvas.drawText("定位成功后自动显示周边地图（备用地图：" + TileMath.SOURCE_NAMES[source] + "）",
                focusX(w), h / 2f + Ui.dp(getContext(), 4), textPaint);
        canvas.drawText("加载地图瓦片需要联网；填高德 Key 后自动切换高德地图",
                focusX(w), h / 2f + Ui.dp(getContext(), 28), textPaint);
    }

    private void drawTrack(Canvas canvas, int tz, double scale, double cx, double cy, int w, int h) {
        if (track.size() < 2) return;
        Path path = new Path();
        boolean started = false;
        for (double[] p : track) {
            double[] d = disp(p[0], p[1]);
            float x = sx(TileMath.lonToWorldX(d[1], tz), cx, scale, w);
            float y = sy(TileMath.latToWorldY(d[0], tz), cy, scale, h);
            if (!started) { path.moveTo(x, y); started = true; }
            else path.lineTo(x, y);
        }
        canvas.drawPath(path, trackUnderPaint);
        canvas.drawPath(path, trackPaint);
        double[] s = disp(track.get(0)[0], track.get(0)[1]);
        float px = sx(TileMath.lonToWorldX(s[1], tz), cx, scale, w);
        float py = sy(TileMath.latToWorldY(s[0], tz), cy, scale, h);
        markerPaint.setColor(Color.rgb(0, 168, 118));
        canvas.drawCircle(px, py, Ui.dp(getContext(), 7), markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(px, py, Ui.dp(getContext(), 3), markerPaint);
    }

    private void drawDest(Canvas canvas, int tz, double scale, double cx, double cy, int w, int h) {
        double[] d = disp(destLat, destLon);
        float x = sx(TileMath.lonToWorldX(d[1], tz), cx, scale, w);
        float y = sy(TileMath.latToWorldY(d[0], tz), cy, scale, h);
        Context ctx = getContext();
        markerPaint.setColor(Color.rgb(245, 124, 0));
        canvas.drawCircle(x, y, Ui.dp(ctx, 10), markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, Ui.dp(ctx, 4), markerPaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(Ui.dp(ctx, 13));
        textPaint.setFakeBoldText(true);
        float tw = textPaint.measureText(destName);
        tmpRect.set(x - tw / 2 - Ui.dp(ctx, 8), y - Ui.dp(ctx, 38),
                x + tw / 2 + Ui.dp(ctx, 8), y - Ui.dp(ctx, 14));
        canvas.drawRoundRect(tmpRect, Ui.dp(ctx, 8), Ui.dp(ctx, 8), pillPaint);
        textPaint.setColor(Color.rgb(16, 32, 46));
        canvas.drawText(destName, x, y - Ui.dp(ctx, 20), textPaint);
        textPaint.setFakeBoldText(false);
    }

    /** v2.5 self marker: pulsing ring + direction cone/arrow +
     *  accuracy circle, drawn last (on top). Weak fix = grey dot
     *  with 「定位弱」 pill instead of disappearing. */
    private void drawMarker(Canvas canvas, int tz, double scale, double cx, double cy, int w, int h) {
        double[] d = disp(myLat, myLon);
        float x = sx(TileMath.lonToWorldX(d[1], tz), cx, scale, w);
        float y = sy(TileMath.latToWorldY(d[0], tz), cy, scale, h);
        Context ctx = getContext();
        boolean weak = locationWeak && !demoActive;
        int main = weak ? Color.rgb(117, 130, 143) : Color.rgb(30, 140, 255);
        if (accuracyM > 8) {
            double metersPerTilePx = 156543.03392 * Math.cos(Math.toRadians(myLat)) / (1 << tz);
            float r = (float) (accuracyM / metersPerTilePx * scale);
            r = Math.min(r, Math.min(w, h) * 0.75f);
            if (r > Ui.dp(ctx, 14)) {
                accPaint.setColor(weak ? Color.argb(30, 154, 167, 180)
                        : Color.argb(36, 30, 140, 255));
                canvas.drawCircle(x, y, r, accPaint);
                markerPaint.setStyle(Paint.Style.STROKE);
                markerPaint.setStrokeWidth(Ui.dp(ctx, 1.5f));
                markerPaint.setColor(weak ? Color.argb(140, 154, 167, 180)
                        : Color.argb(160, 30, 140, 255));
                canvas.drawCircle(x, y, r, markerPaint);
                markerPaint.setStyle(Paint.Style.FILL);
            }
        }
        float heading = speedKmh > 2 && headingDeg >= 0 ? headingDeg
                : compassHeading >= 0 ? compassHeading : headingDeg;
        if (!weak) {
            float phase = (System.currentTimeMillis() % 1400) / 1400f;
            markerPaint.setStyle(Paint.Style.STROKE);
            markerPaint.setStrokeWidth(Ui.dp(ctx, 3));
            markerPaint.setColor(Color.argb((int) (170 * (1f - phase)),
                    30, 140, 255));
            canvas.drawCircle(x, y,
                    Ui.dp(ctx, 16) + phase * Ui.dp(ctx, 26), markerPaint);
            markerPaint.setStyle(Paint.Style.FILL);
        }
        if (heading >= 0) {
            float r = Ui.dp(ctx, 34);
            tmpRect.set(x - r, y - r, x + r, y + r);
            conePaint.setColor(weak ? Color.argb(40, 154, 167, 180)
                    : Color.argb(64, 30, 140, 255));
            canvas.drawArc(tmpRect, heading - 90 - 26, 52, true, conePaint);
            // arrow at cone tip
            double a = Math.toRadians(heading - 90);
            float tipX = x + (float) Math.cos(a) * Ui.dp(ctx, 30);
            float tipY = y + (float) Math.sin(a) * Ui.dp(ctx, 30);
            float baseX = x + (float) Math.cos(a) * Ui.dp(ctx, 13);
            float baseY = y + (float) Math.sin(a) * Ui.dp(ctx, 13);
            float px = (float) Math.cos(a + Math.PI / 2) * Ui.dp(ctx, 8);
            float py = (float) Math.sin(a + Math.PI / 2) * Ui.dp(ctx, 8);
            path.reset();
            path.moveTo(tipX, tipY);
            path.lineTo(baseX + px, baseY + py);
            path.lineTo(baseX - px, baseY - py);
            path.close();
            markerPaint.setColor(main);
            canvas.drawPath(path, markerPaint);
            markerPaint.setStyle(Paint.Style.STROKE);
            markerPaint.setStrokeWidth(Ui.dp(ctx, 2));
            markerPaint.setColor(Color.WHITE);
            canvas.drawPath(path, markerPaint);
            markerPaint.setStyle(Paint.Style.FILL);
        }
        markerPaint.setColor(Color.argb(70, 0, 0, 0));
        canvas.drawCircle(x, y + Ui.dp(ctx, 2), Ui.dp(ctx, 13), markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, Ui.dp(ctx, 13), markerPaint);
        markerPaint.setColor(main);
        canvas.drawCircle(x, y, Ui.dp(ctx, 9.5f), markerPaint);
        markerPaint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, Ui.dp(ctx, 3.5f), markerPaint);
        if (weak) {
            // v2.7: counter-rotate so the pill stays level in
            // heading-up mode instead of tilting with the map
            canvas.save();
            canvas.rotate(-rotationDeg, x, y + Ui.dp(ctx, 26));
            String label = "定位弱";
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setFakeBoldText(true);
            textPaint.setTextSize(Ui.dp(ctx, 11));
            float tw = textPaint.measureText(label);
            tmpRect.set(x - tw / 2 - Ui.dp(ctx, 7), y + Ui.dp(ctx, 17),
                    x + tw / 2 + Ui.dp(ctx, 7), y + Ui.dp(ctx, 36));
            pillPaint.setColor(Color.argb(215, 40, 48, 58));
            canvas.drawRoundRect(tmpRect, Ui.dp(ctx, 9), Ui.dp(ctx, 9), pillPaint);
            textPaint.setColor(Color.WHITE);
            canvas.drawText(label, x, y + Ui.dp(ctx, 31), textPaint);
            textPaint.setFakeBoldText(false);
            canvas.restore();
        }
    }

    private void drawNorth(Canvas canvas, int w) {
        Context ctx = getContext();
        float r = Ui.dp(ctx, 15);
        float x = w * visibleFrac - Ui.dp(ctx, 10) - r;
        float y = safeT + Ui.dp(ctx, 56) + r;
        canvas.drawCircle(x, y, r, pillPaint);
        canvas.save();
        canvas.rotate(rotationDeg, x, y);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        textPaint.setTextSize(Ui.dp(ctx, 13));
        textPaint.setColor(Color.rgb(200, 40, 40));
        canvas.drawText("N↑", x, y + Ui.dp(ctx, 5), textPaint);
        textPaint.setFakeBoldText(false);
        canvas.restore();
    }

    private void drawStatusPill(Canvas canvas, int w, int h, String msg) {
        Context ctx = getContext();
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(Ui.dp(ctx, 11.5f));
        float followRight = safeL + Ui.dp(ctx, 124);
        float maxW = Math.max(Ui.dp(ctx, 120),
                w * visibleFrac - Ui.dp(ctx, 58) - followRight - Ui.dp(ctx, 16));
        float tw = textPaint.measureText(msg);
        if (tw > maxW && tw > 0) {
            textPaint.setTextSize(Math.max(Ui.dp(ctx, 9),
                    textPaint.getTextSize() * maxW / tw));
            tw = textPaint.measureText(msg);
        }
        float padX = Ui.dp(ctx, 10), padY = Ui.dp(ctx, 5);
        float cx = Math.max(focusX(w), followRight + tw / 2 + padX + Ui.dp(ctx, 8));
        cx = Math.min(cx, w * visibleFrac - Ui.dp(ctx, 58) - tw / 2 - padX);
        // row above the dock (same row as follow), never behind it
        float bottom = h - bottomReservePx;
        tmpRect.set(cx - tw / 2 - padX, bottom - textPaint.getTextSize() - padY,
                cx + tw / 2 + padX, bottom + padY);
        pillPaint.setColor(Color.argb(210, 10, 18, 32));
        canvas.drawRoundRect(tmpRect, Ui.dp(ctx, 12), Ui.dp(ctx, 12), pillPaint);
        pillPaint.setColor(Color.argb(200, 255, 255, 255));
        textPaint.setColor(Color.rgb(242, 247, 250));
        canvas.drawText(msg, cx, bottom, textPaint);
    }

    private void drawAttribution(Canvas canvas, int w, int h) {
        Context ctx = getContext();
        String msg = TileMath.SOURCE_ATTRIBUTION[source];
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setTextSize(Ui.dp(ctx, 9));
        float tw = textPaint.measureText(msg);
        float padX = Ui.dp(ctx, 6), padY = Ui.dp(ctx, 3);
        float right = w * visibleFrac - Ui.dp(ctx, 58); // clear of zoom column
        // above the loading pill row, clear of dock and loading text
        float bottom = h - bottomReservePx - Ui.dp(ctx, 38);
        tmpRect.set(right - tw - padX * 2, bottom - textPaint.getTextSize() - padY,
                right, bottom + padY);
        canvas.drawRoundRect(tmpRect, Ui.dp(ctx, 6), Ui.dp(ctx, 6), pillPaint);
        textPaint.setColor(Color.rgb(51, 51, 51));
        canvas.drawText(msg, right - padX, bottom, textPaint);
    }

    // ---------- tile loading (background threads) ----------
    private void requestTile(final int src, final int z, final int x, final int y,
                             final String key) {
        if (shutdown || !active) return;
        synchronized (pending) {
            if (pending.contains(key)) return;
            Long failed = failedAt.get(key);
            if (failed != null && System.currentTimeMillis() - failed < FAIL_RETRY_MS) return;
            pending.add(key);
        }
        try {
            executor.execute(new Runnable() {
                @Override public void run() { loadTile(src, z, x, y, key); }
            });
        } catch (RejectedExecutionException e) {
            synchronized (pending) { pending.remove(key); }
        }
    }

    private void loadTile(int src, int z, int x, int y, String key) {
        boolean ok = false;
        try {
            if (shutdown) return;
            File dir = sourceDir(src);
            File file = new File(dir, z + "_" + x + "_" + y + ".png");
            Bitmap bmp = null;
            if (file.isFile()) {
                bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bmp != null && System.currentTimeMillis() - file.lastModified() > 86_400_000L) {
                    //noinspection ResultOfMethodCallIgnored
                    file.setLastModified(System.currentTimeMillis());
                }
            }
            if (bmp != null && isPlaceholder(bmp)) {
                // Cached placeholder from an older build: drop it.
                bmp.recycle();
                bmp = null;
                //noinspection ResultOfMethodCallIgnored
                file.delete();
                Diag.tilePlaceholder++;
            }
            if (bmp == null) {
                byte[] bytes = fetchTileBytes(src, z, x, y);
                if (bytes != null) {
                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bmp != null && isPlaceholder(bmp)) {
                        // HTTP 200 placeholder art (e.g. CARTO API KEY
                        // REQUIRED, Esri uniform no-data): count as
                        // FAILURE so auto-failover keeps walking, and
                        // never cache or display it.
                        bmp.recycle();
                        bmp = null;
                        Diag.tilePlaceholder++;
                        Diag.lastTileError = TileMath.SOURCE_NAMES[src]
                                + " 返回占位图（无数据/需Key）";
                    } else if (bmp != null) {
                        writeDiskCache(dir, file, bytes);
                    }
                }
            }
            if (bmp != null && (bmp.getWidth() > 1024 || bmp.getHeight() > 1024)) {
                bmp.recycle(); // absurd tile size: treat as failure, avoid OOM
                bmp = null;
            }
            if (bmp != null) {
                ok = true;
                if (!shutdown && src == source) {
                    memCache.put(key, bmp);
                    postInvalidate();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            synchronized (pending) { pending.remove(key); }
            if (src == source && !shutdown) {
                if (ok) {
                    sourceHadSuccess = true;
                    consecutiveFailures = 0;
                    Diag.tileOk++;
                } else {
                    Diag.tileFail++;
                    lastFailMs = System.currentTimeMillis();
                    synchronized (pending) {
                        if (failedAt.size() > 1024) failedAt.clear();
                        failedAt.put(key, System.currentTimeMillis());
                    }
                    consecutiveFailures++;
                    postInvalidate();
                    if (!sourceHadSuccess && consecutiveFailures >= AUTO_SWITCH_FAILURES) {
                        post(new Runnable() {
                            @Override public void run() { autoAdvanceSource(); }
                        });
                    }
                }
            }
        }
    }

    /** Repeated failures with no success: try the next source, remember it. */
    private void autoAdvanceSource() {
        if (shutdown || sourceHadSuccess) return;
        setSource(TileMath.nextAutoSource(source), true);
    }

    /** Sample a grid of pixels; near-uniform tile = placeholder/no-data. */
    static boolean isPlaceholder(Bitmap bmp) {
        try {
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w < 8 || h < 8) return true;
            int stepX = Math.max(1, w / 32), stepY = Math.max(1, h / 32);
            int nx = (w + stepX - 1) / stepX, ny = (h + stepY - 1) / stepY;
            int[] sample = new int[nx * ny];
            int i = 0;
            for (int y = 0; y < h; y += stepY)
                for (int x = 0; x < w; x += stepX)
                    sample[i++] = bmp.getPixel(x, y);
            return TileMath.isUniformPlaceholder(sample);
        } catch (Throwable t) {
            return false;
        }
    }

    private byte[] fetchTileBytes(int src, int z, int x, int y) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(TileMath.tileUrl(src, z, x, y, Prefs.customTileUrl(getContext())));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "image/png,image/jpeg,image/*");
            conn.setConnectTimeout(4_000);
            conn.setReadTimeout(6_000);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Diag.lastTileError = TileMath.SOURCE_NAMES[src] + " HTTP " + code;
                return null;
            }
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                    if (out.size() > 1024 * 1024) return null;
                }
                return out.toByteArray();
            } finally {
                in.close();
            }
        } catch (Exception e) {
            Diag.lastTileError = TileMath.SOURCE_NAMES[src] + " "
                    + e.getClass().getSimpleName();
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void writeDiskCache(File dir, File file, byte[] bytes) {
        try {
            if (!dir.exists() && !dir.mkdirs()) return;
            File tmp = new File(dir, file.getName() + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            try { fos.write(bytes); } finally { fos.close(); }
            if (!tmp.renameTo(file)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            maybePruneDiskCache();
        } catch (Exception ignored) {
        }
    }

    private void maybePruneDiskCache() {
        long now = System.currentTimeMillis();
        synchronized (pending) {
            if (now - lastPruneMs < 10 * 60_000) return;
            lastPruneMs = now;
        }
        try {
            List<File> all = new ArrayList<>();
            collectFiles(cacheRoot, all);
            long total = 0;
            for (File f : all) total += f.length();
            if (total <= DISK_CAP_BYTES) return;
            all.sort(new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            long target = DISK_CAP_BYTES * 9 / 10;
            for (File f : all) {
                if (total <= target) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        } catch (Exception ignored) {}
    }

    private static void collectFiles(File f, List<File> out) {
        if (f == null || !f.exists()) return;
        if (f.isFile()) { out.add(f); return; }
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) collectFiles(k, out);
    }
}
