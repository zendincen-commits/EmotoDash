package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.amap.api.location.AMapLocation;
import com.amap.api.location.AMapLocationClient;
import com.amap.api.location.AMapLocationClientOption;
import com.amap.api.location.AMapLocationListener;
import com.amap.api.maps.AMap;
import com.amap.api.maps.CameraUpdateFactory;
import com.amap.api.maps.CoordinateConverter;
import com.amap.api.maps.LocationSource;
import com.amap.api.maps.MapView;
import com.amap.api.maps.model.BitmapDescriptor;
import com.amap.api.maps.model.BitmapDescriptorFactory;
import com.amap.api.maps.model.Circle;
import com.amap.api.maps.model.CircleOptions;
import com.amap.api.maps.model.CameraPosition;
import com.amap.api.maps.model.LatLng;
import com.amap.api.maps.model.Marker;
import com.amap.api.maps.model.MarkerOptions;
import com.amap.api.maps.model.MyLocationStyle;
import com.amap.api.maps.model.Polyline;
import com.amap.api.maps.model.PolylineOptions;
import com.amap.api.services.weather.LocalWeatherLive;
import com.amap.api.services.weather.WeatherSearch;
import com.amap.api.services.weather.WeatherSearchQuery;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Left pane states (Settings map-source mode: auto / Gaode-only / fallback-only):
 *  - Gaode: consent + key (auto) or forced; Gaode location supplies GCJ-02
 *    position, address and weather city.
 *  - Fallback tile map (OsmMapView): consent, no key needed. Verified-real
 *    tile sources with placeholder detection + auto-failover (v1.2);
 *    no traffic/weather/POI in this state.
 *  - Guide card: no consent, or Gaode-only forced without a key.
 * GPS (Engine) remains the speed source of truth in all states.
 */
public class MapPane implements LocationSource, AMapLocationListener {
    public interface Host {
        void onAddress(String address);
        void onWeather(String text);
        void openSettings();
        void showPrivacy();
    }

    private final Context ctx;
    private final Host host;
    private final FrameLayout root;
    private MapView mapView;
    private AMap aMap;
    private AMapLocationClient locClient;
    private OnLocationChangedListener locListener;
    private LatLng lastLatLng;        // GCJ-02
    private float lastHeading;
    private long lastCameraMs;
    private Polyline trackLine;
    private Marker startMarker, endMarker, destMarker;
    // v2.5 self marker: pulsing dot + heading arrow + accuracy circle,
    // zIndex on top, grey + 「定位弱」 when the fix is weak. The built-in
    // AMap location dot was too small to find on satellite imagery
    // (user: 「不知道我在哪，也没有个标识」).
    private Marker selfMarker;
    private Marker weakLabelMarker; // v2.7: unrotated 定位弱 pill
    private Circle accCircle;
    private java.util.ArrayList<BitmapDescriptor> selfIconsNormal, selfIconsWeak;
    private LatLng realLatLng;       // last real fix (GCJ-02)
    private float compassHeading = -1;
    private boolean locationWeak;
    private boolean demoActive;
    private float selfHeading = -1;
    private int lastTrackSize = -1;
    private String lastAdCode;
    private long lastWeatherMs;
    private Button followBtn, trafficBtn, satBtn, nightBtn;
    private Button gaodeRecenterBtn, osmRecenterBtn;
    /** Every overlay button, for v2.29 module-transparency
     *  refresh when returning from Settings. */
    private final java.util.List<Button> overlayBtns =
            new java.util.ArrayList<>();
    private OsmMapView osmView;
    private Button osmFollowBtn, osmNightBtn, bannerBtn, sourceBtn;
    private LinearLayout bannerRow;
    private LinearLayout gaodeTopRow, gaodeRightCol, osmRightCol;
    private int safeL, safeT, safeR, safeB;
    // v2.29 ErrorLog de-dup state (status/accuracy tier only —
    // never coordinates, address or the Gaode Key)
    private int lastLocErrorCode = -999;
    private String lastAccTier = "";
    private boolean mapLoadFailLogged, locPermLogged;
    private int bottomReservePx; // dock height + gaps: follow/loading clear it
    public final boolean mapActive;    // Gaode map
    public final boolean osmFallback;  // OSM fallback map (consent, no key)
    /** Px reserved on the right for the glass instrument cabin; map
     *  centre + controls live in the visible area left of it. */
    private int rightInsetPx;
    private float visibleFrac;

    public MapPane(Context ctx, Host host, int rightInsetPx, float visibleFrac) {
        this.ctx = ctx;
        this.host = host;
        this.rightInsetPx = Math.max(0, rightInsetPx);
        this.visibleFrac = Math.max(0.3f, Math.min(1f, visibleFrac));
        this.bottomReservePx = Ui.dp(ctx, 92);
        root = new FrameLayout(ctx);
        root.setBackgroundColor(Ui.BG);
        mapActive = Prefs.useGaode(ctx);
        osmFallback = Prefs.useFallback(ctx);
        if (mapActive) {
            ErrorLog.log("map", "mode=gaode");
            App.applyGaodePrivacyAndKey(ctx);
            mapView = new MapView(ctx);
            root.addView(mapView, new FrameLayout.LayoutParams(-1, -1));
            buildMapControls();
        } else if (osmFallback) {
            osmView = new OsmMapView(ctx);
            osmView.setVisibleFrac(visibleFrac);
            root.addView(osmView, new FrameLayout.LayoutParams(-1, -1));
            buildOsmControls();
            ErrorLog.log("map", "mode=osm-fallback tileSource="
                    + TileMath.SOURCE_NAMES[osmView.getSource()]);
        } else {
            ErrorLog.log("map", "mode=guide (map not loaded) consent="
                    + Prefs.privacyConsent(ctx) + " sourceMode="
                    + Prefs.mapSourceMode(ctx) + " hasKey="
                    + Prefs.hasKey(ctx));
            FrameLayout.LayoutParams guideLp = new FrameLayout.LayoutParams(-1, -1);
            guideLp.rightMargin = rightInsetPx;
            guideLp.setMargins(Ui.dp(ctx, 10), Ui.dp(ctx, 10),
                    rightInsetPx, Ui.dp(ctx, 10));
            root.addView(buildGuideCard(), guideLp);
        }
    }

    public View getView() { return root; }

    /** v2.7 visibility tiers: map controls (chips/follow/zoom/source/
     *  banner/night) show only in the full tier, minus any module the
     *  user long-press hid. Minimal/hidden tiers leave the map +
     *  self marker (+ Gaode logo / tile attribution: licence, not
     *  modules). Compass/scale follow the same rule. */
    private boolean chromeVisible = true;
    public void setChromeVisible(boolean fullTier,
                                 java.util.Set<Integer> hiddenModules) {
        chromeVisible = fullTier;
        java.util.Set<Integer> hidden = hiddenModules == null
                ? java.util.Collections.emptySet() : hiddenModules;
        setModVis(gaodeTopRow, fullTier, hidden, MapLayoutState.MOD_CHIPS);
        setModVis(gaodeRightCol, fullTier, hidden, MapLayoutState.MOD_ZOOM);
        setModVis(followBtn, fullTier, hidden, MapLayoutState.MOD_FOLLOW);
        setModVis(sourceBtn, fullTier, hidden, MapLayoutState.MOD_SOURCE);
        setModVis(osmNightBtn, fullTier, hidden, MapLayoutState.MOD_NIGHT);
        setModVis(osmRightCol, fullTier, hidden, MapLayoutState.MOD_ZOOM);
        setModVis(osmFollowBtn, fullTier, hidden, MapLayoutState.MOD_FOLLOW);
        if (bannerRow != null) {
            bannerRow.setVisibility(fullTier
                    && !hidden.contains(MapLayoutState.MOD_BANNER)
                    && !Prefs.fallbackBannerDismissed(ctx)
                    ? View.VISIBLE : View.GONE);
        }
        if (osmView != null) osmView.setChromeVisible(fullTier);
        if (aMap != null) {
            try {
                aMap.getUiSettings().setCompassEnabled(fullTier);
                aMap.getUiSettings().setScaleControlsEnabled(fullTier);
            } catch (Throwable ignored) {}
        }
    }

    private void setModVis(View v, boolean fullTier,
                           java.util.Set<Integer> hidden, int modId) {
        if (v == null) return;
        v.setVisibility(fullTier && !hidden.contains(modId)
                ? View.VISIBLE : View.GONE);
    }

    /** Actual root geometry from MainActivity (safe insets + cabin).
     *  Repositions every map control so dock/follow/loading/attribution
     *  never overlap and nothing is truncated at the screen edge. */
    public void setLayoutInsets(int rightInsetPx, float visibleFrac,
                                int safeL, int safeT, int safeR, int safeB,
                                int bottomReservePx) {
        this.rightInsetPx = Math.max(0, rightInsetPx);
        this.visibleFrac = Math.max(0.3f, Math.min(1f, visibleFrac));
        this.safeL = Math.max(0, safeL);
        this.safeT = Math.max(0, safeT);
        this.safeR = Math.max(0, safeR);
        this.safeB = Math.max(0, safeB);
        this.bottomReservePx = Math.max(Ui.dp(ctx, 60), bottomReservePx);
        if (osmView != null) {
            osmView.setVisibleFrac(this.visibleFrac);
            osmView.setLayoutInsets(this.safeL, this.safeT, this.bottomReservePx);
        }
        repositionControls();
    }

    private boolean scatterChrome;
    /** v2.6: scattered layout chrome arrangement (follow button). */
    public void setScatterChrome(boolean scatter) {
        if (scatterChrome == scatter) return;
        scatterChrome = scatter;
        repositionControls();
    }

    // v2.13 unified chrome geometry inputs from MainActivity
    private int geoW, geoH;
    private boolean geoMinimal = true;
    private float geoCabinW;
    public void setChromeGeometry(int w, int h, boolean minimal,
                                  float cabinW) {
        geoW = w; geoH = h; geoMinimal = minimal; geoCabinW = cabinW;
        repositionControls();
    }

    private void setRect(View v, float[] r) {
        if (v == null || r == null || r[2] <= r[0]) return;
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) v.getLayoutParams();
        if (lp == null) return;
        lp.width = Math.round(r[2] - r[0]);
        lp.height = Math.round(r[3] - r[1]);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setMargins(Math.round(r[0]), Math.round(r[1]), 0, 0);
        v.setLayoutParams(lp);
    }

    private void repositionControls() {
        int left = safeL + Ui.dp(ctx, 10);
        if (geoW > 0 && geoH > 0) {
            // v2.13: every control placed from the shared chrome
            // geometry — zoom/回到我 column at the far right edge in
            // scatter (left of the cabin in cabin layout), chips in
            // the top band, follow on its own row above the dock.
            // controlRight interpolates with the cabin inset during
            // the cabin<->scatter transition so the column glides.
            float density = ctx.getResources().getDisplayMetrics().density;
            float ctlRight = geoW - rightInsetPx
                    + (scatterChrome ? 8f * density : 0f);
            DashMath.MapChrome mc = DashMath.mapChromeLayout(
                    geoW, geoH, safeL, safeT, safeR, safeB, density,
                    scatterChrome, geoMinimal, mapActive, geoCabinW,
                    ctlRight);
            setRect(gaodeTopRow, mc.r[DashMath.CH_CHIPS]);
            setRect(bannerRow, mc.r[DashMath.CH_OSMBANNER]);
            setRect(sourceBtn, mc.r[DashMath.CH_SOURCE]);
            setRect(osmNightBtn, mc.r[DashMath.CH_NIGHT]);
            setRect(gaodeRightCol, mc.r[DashMath.CH_CONTROL]);
            setRect(osmRightCol, mc.r[DashMath.CH_CONTROL]);
            setRect(followBtn, mc.r[DashMath.CH_FOLLOW]);
            setRect(osmFollowBtn, mc.r[DashMath.CH_FOLLOW]);
        }
        if (aMap != null) {
            try {
                aMap.getUiSettings().setLogoLeftMargin(left);
                aMap.getUiSettings().setLogoBottomMargin(
                        bottomReservePx + Ui.dp(ctx, 44));
                applyMapCenter();
            } catch (Throwable ignored) {}
        }
    }

    // ---------- guide card (no privacy consent: no map tiles at all) ----------
    private View buildGuideCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 16), Ui.dp(ctx, 22), Ui.dp(ctx, 16));
        card.setBackground(Ui.rounded(Ui.PANEL, Ui.TILE_EDGE, 14, ctx));

        TextView title = Ui.text(ctx, "地图未启用", 22, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        String body = !Prefs.privacyConsent(ctx)
                ? "你尚未同意隐私说明，地图未加载（高德 SDK 未初始化，也不加载备用地图瓦片）。\n"
                + "仪表盘（速度/里程/倾角/记录）不受影响。\n"
                + "同意隐私说明后，即使还没有高德 Key，也能先用备用地图；"
                + "填上高德 Key 后自动切换为高德地图（带路况/天气/周边）。"
                : "设置里选了「仅高德地图」，但还没有填高德 Key，所以地图未加载。\n"
                + "去设置填 Key，或把地图来源改回「自动」，即可先用备用地图（无需 Key）。";
        TextView tv = Ui.text(ctx, body, 15, Ui.SUB, false);
        tv.setPadding(0, Ui.dp(ctx, 12), 0, Ui.dp(ctx, 14));
        card.addView(tv);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button b1 = Ui.accentButton(ctx, "查看隐私说明", 16, Ui.ACCENT);
        b1.setOnClickListener(v -> host.showPrivacy());
        Button b2 = Ui.button(ctx, "打开高德控制台", 16);
        b2.setOnClickListener(v -> openUrl("https://lbs.amap.com/dev/key/app"));
        Button b3 = Ui.button(ctx, "复制包名+SHA1", 16);
        b3.setOnClickListener(v -> Util.copy(ctx, "包名+SHA1",
                "包名：" + ctx.getPackageName() + "\nSHA1：" + Util.signingSha1(ctx)));
        row.addView(b1, Ui.weight(1, Ui.dp(ctx, 52)));
        LinearLayout.LayoutParams lp = Ui.weight(1, Ui.dp(ctx, 52));
        lp.leftMargin = Ui.dp(ctx, 8);
        row.addView(b2, lp);
        LinearLayout.LayoutParams lp2 = Ui.weight(1, Ui.dp(ctx, 52));
        lp2.leftMargin = Ui.dp(ctx, 8);
        row.addView(b3, lp2);
        card.addView(row);
        return card;
    }

    private void openUrl(String url) {
        try {
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(ctx, "无法打开浏览器：" + url, Toast.LENGTH_LONG).show();
        }
    }

    // ---------- map controls ----------
    /** v2.29: colour with its alpha scaled by the 模块透明度
     *  setting. Only button/box backgrounds go through this;
     *  button text colours are never faded. */
    private int boxColor(int color) {
        return Ui.withAlpha(color, DashMath.moduleBoxAlpha(
                (color >>> 24) & 0xFF, Prefs.moduleTransparency(ctx)));
    }

    /** Glass box background at the current module transparency
     *  (same gradient/edge as Ui.glass, alpha-scaled). */
    private android.graphics.drawable.GradientDrawable glassBox(
            float radiusDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable
                                .Orientation.TOP_BOTTOM,
                        new int[]{boxColor(Ui.GLASS_TOP),
                                boxColor(Ui.GLASS_BOTTOM)});
        d.setCornerRadius(Ui.dp(ctx, radiusDp));
        d.setStroke(Math.max(1, Ui.dp(ctx, 1)), boxColor(Ui.GLASS_EDGE));
        return d;
    }

    private void styleOverlay(Button b, float radiusDp) {
        b.setBackground(Ui.pressable(ctx, radiusDp, glassBox(radiusDp)));
        b.setTextColor(Ui.BTN_TEXT);
    }

    private Button overlayBtn(String text) {
        Button b = Ui.button(ctx, text, 13.5f);
        b.setMinHeight(Ui.dp(ctx, 38));
        b.setMinimumHeight(Ui.dp(ctx, 38));
        b.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), 0);
        styleOverlay(b, 14);
        overlayBtns.add(b);
        return b;
    }

    private void styleToggle(Button b, boolean on) {
        if (b == null) return;
        if (on) {
            // solid-green state （回到我/路况/夜间/夜暗/跟随）: the
            // green background fades with 模块透明度 too, the
            // dark text on it stays fully opaque
            android.graphics.drawable.GradientDrawable d =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{boxColor(Ui.lighten(Ui.ACCENT, 0.18f)),
                                    boxColor(Ui.ACCENT)});
            d.setCornerRadius(Ui.dp(ctx, 18));
            b.setBackground(Ui.pressable(ctx, 18, d));
            b.setTextColor(Color.parseColor("#06231A"));
        } else {
            b.setBackground(Ui.pressable(ctx, 18, glassBox(18)));
            b.setTextColor(Ui.BTN_TEXT);
        }
    }

    /** Re-apply the module-transparency setting to every map
     *  overlay button (chips, zoom +/-, 回到我, follow, banner,
     *  source, night). Called on resume so a change made in
     *  Settings takes effect on return; toggle states are
     *  re-derived from prefs, text colours unchanged. */
    public void refreshModuleAlpha() {
        for (Button b : overlayBtns) styleOverlay(b, 14);
        styleToggle(trafficBtn, Prefs.traffic(ctx));
        styleToggle(satBtn, Prefs.satellite(ctx));
        styleToggle(nightBtn,
                Prefs.mapNight(ctx) && !Prefs.satellite(ctx));
        styleToggle(gaodeRecenterBtn, true);
        styleToggle(osmRecenterBtn, true);
        updateOsmNightBtn();
        updateOsmFollowBtn();
        // 定位弱 pill background follows too (its text stays
        // opaque); drop the cached bitmap so it redraws faded
        weakLabelIcon = null;
        if (weakLabelMarker != null) {
            try { weakLabelMarker.setIcon(weakLabelIcon()); }
            catch (Throwable ignored) {}
        }
    }

    private void buildMapControls() {
        LinearLayout top = new LinearLayout(ctx);
        gaodeTopRow = top;
        top.setTag(MapLayoutState.MOD_CHIPS); // v2.7 long-press hide
        top.setOrientation(LinearLayout.HORIZONTAL);
        trafficBtn = overlayBtn("路况");
        satBtn = overlayBtn("卫星");
        nightBtn = overlayBtn("夜间");
        trafficBtn.setOnClickListener(v -> {
            boolean on = !Prefs.traffic(ctx);
            Prefs.get(ctx).edit().putBoolean("map_traffic", on).apply();
            applyMapStyle();
        });
        satBtn.setOnClickListener(v -> {
            boolean on = !Prefs.satellite(ctx);
            Prefs.get(ctx).edit().putBoolean("map_satellite", on).apply();
            applyMapStyle();
        });
        nightBtn.setOnClickListener(v -> {
            boolean on = !Prefs.mapNight(ctx);
            Prefs.get(ctx).edit().putBoolean("map_night", on).apply();
            applyMapStyle();
        });
        for (int i = 0; i < 3; i++) {
            Button b = new Button[]{trafficBtn, satBtn, nightBtn}[i];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i < 2) lp.rightMargin = Ui.dp(ctx, 6);
            top.addView(b, lp);
        }
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-2, -2);
        topLp.gravity = Gravity.TOP | Gravity.START;
        topLp.setMargins(Ui.dp(ctx, 10), Ui.dp(ctx, 10), 0, 0);
        root.addView(top, topLp);

        LinearLayout right = new LinearLayout(ctx);
        gaodeRightCol = right;
        right.setTag(MapLayoutState.MOD_ZOOM);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        Button zoomIn = overlayBtn("＋");
        Button zoomOut = overlayBtn("－");
        Button recenter = overlayBtn("◎ 回到我");
        gaodeRecenterBtn = recenter;
        zoomIn.setTextSize(18); zoomOut.setTextSize(18); recenter.setTextSize(13.5f);
        styleToggle(recenter, true);
        zoomIn.setOnClickListener(v -> { if (aMap != null) aMap.animateCamera(CameraUpdateFactory.zoomIn()); });
        zoomOut.setOnClickListener(v -> { if (aMap != null) aMap.animateCamera(CameraUpdateFactory.zoomOut()); });
        recenter.setOnClickListener(v -> recenterToSelf());
        for (Button b : new Button[]{zoomIn, zoomOut}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
            lp.bottomMargin = Ui.dp(ctx, 6);
            right.addView(b, lp);
        }
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 96), Ui.dp(ctx, 42));
        right.addView(recenter, recLp);
        FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(-2, -2);
        rightLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        rightLp.setMargins(0, 0, rightInsetPx + Ui.dp(ctx, 8), 0);
        root.addView(right, rightLp);

        followBtn = overlayBtn("");
        followBtn.setTag(MapLayoutState.MOD_FOLLOW);
        followBtn.setOnClickListener(v -> {
            int mode = (Prefs.followMode(ctx) + 1) % 3;
            Prefs.get(ctx).edit().putInt("follow_mode", mode).apply();
            updateFollowBtn();
            moveCamera(true);
            Toast.makeText(ctx, followLabel(mode), Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams folLp = new FrameLayout.LayoutParams(Ui.dp(ctx, 118), Ui.dp(ctx, 40));
        folLp.gravity = Gravity.BOTTOM | Gravity.START;
        folLp.setMargins(Ui.dp(ctx, 10), 0, 0, bottomReservePx);
        root.addView(followBtn, folLp);
        updateFollowBtn();
    }

    private String followLabel(int mode) {
        return mode == 0 ? "跟随·自由" : mode == 1 ? "跟随·北向上" : "跟随·车头向上";
    }

    private void updateFollowBtn() {
        if (followBtn != null) followBtn.setText(followLabel(Prefs.followMode(ctx)));
    }

    // ---------- fallback tile-map controls ----------
    private void buildOsmControls() {
        // Dismissible banner chip: fallback works now, Gaode key is an upgrade.
        if (!Prefs.fallbackBannerDismissed(ctx)) {
            bannerRow = new LinearLayout(ctx);
            bannerRow.setTag(MapLayoutState.MOD_BANNER);
            bannerRow.setOrientation(LinearLayout.HORIZONTAL);
            bannerBtn = overlayBtn(Prefs.hasKey(ctx)
                    ? "备用地图 · 设置"
                    : "备用地图 · 填Key切换");
            bannerBtn.setTextSize(13f);
            bannerBtn.setOnClickListener(v -> host.openSettings());
            Button close = overlayBtn("\u00d7");
            close.setTextSize(16);
            close.setOnClickListener(v -> {
                Prefs.get(ctx).edit().putBoolean("fallback_banner_dismissed", true).apply();
                if (bannerRow != null) bannerRow.setVisibility(View.GONE);
            });
            bannerRow.addView(bannerBtn, new LinearLayout.LayoutParams(0, -1, 1f));
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 38), -1);
            closeLp.leftMargin = Ui.dp(ctx, 4);
            bannerRow.addView(close, closeLp);
            FrameLayout.LayoutParams bannerLp = new FrameLayout.LayoutParams(-2, -2);
            bannerLp.gravity = Gravity.TOP | Gravity.START;
            bannerLp.setMargins(Ui.dp(ctx, 10), Ui.dp(ctx, 10), 0, 0);
            root.addView(bannerRow, bannerLp);
        }

        // Current-source chip: tap cycles source WITHOUT entering Settings
        // (Settings crashed for the user in v1.1); v2.7 long-press hides it.
        sourceBtn = overlayBtn("");
        sourceBtn.setTag(MapLayoutState.MOD_SOURCE);
        sourceBtn.setTextSize(13f);
        sourceBtn.setOnClickListener(v -> {
            int next = TileMath.nextSource(osmView.getSource(),
                    TileMath.isValidCustomTemplate(Prefs.customTileUrl(ctx)));
            osmView.setSource(next, false);
            updateSourceBtn();
            Toast.makeText(ctx, "图源：" + TileMath.SOURCE_NAMES[next], Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams srcLp = new FrameLayout.LayoutParams(-2, Ui.dp(ctx, 32));
        srcLp.gravity = Gravity.TOP | Gravity.START;
        srcLp.setMargins(Ui.dp(ctx, 10), Ui.dp(ctx, 48), 0, 0);
        root.addView(sourceBtn, srcLp);
        updateSourceBtn();

        // Night-dimming toggle (fallback has no Gaode night style/traffic).
        osmNightBtn = overlayBtn("夜暗");
        osmNightBtn.setTag(MapLayoutState.MOD_NIGHT);
        osmNightBtn.setTextSize(13.5f);
        osmNightBtn.setOnClickListener(v -> {
            boolean on = !Prefs.fallbackNightDim(ctx);
            Prefs.get(ctx).edit().putBoolean("fallback_night_dim", on).apply();
            updateOsmNightBtn();
            osmView.invalidate();
            Toast.makeText(ctx, on ? "夜间变暗：开（夜间自动压暗地图）" : "夜间变暗：关",
                    Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams nightLp = new FrameLayout.LayoutParams(-2, Ui.dp(ctx, 36));
        nightLp.gravity = Gravity.TOP | Gravity.END;
        nightLp.setMargins(0, Ui.dp(ctx, 10), rightInsetPx + Ui.dp(ctx, 8), 0);
        root.addView(osmNightBtn, nightLp);
        updateOsmNightBtn();

        LinearLayout right = new LinearLayout(ctx);
        osmRightCol = right;
        right.setTag(MapLayoutState.MOD_ZOOM);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        Button zoomIn = overlayBtn("\uff0b");
        Button zoomOut = overlayBtn("\uff0d");
        Button recenter = overlayBtn("\u25ce 回到我");
        osmRecenterBtn = recenter;
        zoomIn.setTextSize(18); zoomOut.setTextSize(18); recenter.setTextSize(13.5f);
        styleToggle(recenter, true);
        zoomIn.setOnClickListener(v -> osmView.zoomBy(1));
        zoomOut.setOnClickListener(v -> osmView.zoomBy(-1));
        recenter.setOnClickListener(v -> osmView.recenter());
        for (Button b : new Button[]{zoomIn, zoomOut}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
            lp.bottomMargin = Ui.dp(ctx, 6);
            right.addView(b, lp);
        }
        right.addView(recenter,
                new LinearLayout.LayoutParams(Ui.dp(ctx, 96), Ui.dp(ctx, 42)));
        FrameLayout.LayoutParams rightLp = new FrameLayout.LayoutParams(-2, -2);
        rightLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        rightLp.setMargins(0, 0, rightInsetPx + Ui.dp(ctx, 8), 0);
        root.addView(right, rightLp);

        osmFollowBtn = overlayBtn("");
        osmFollowBtn.setTag(MapLayoutState.MOD_FOLLOW);
        osmFollowBtn.setOnClickListener(v -> {
            int mode = (Prefs.followMode(ctx) + 1) % 3;
            osmView.setFollowMode(mode);
            Toast.makeText(ctx, followLabel(mode), Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams folLp = new FrameLayout.LayoutParams(Ui.dp(ctx, 118), Ui.dp(ctx, 40));
        folLp.gravity = Gravity.BOTTOM | Gravity.START;
        folLp.setMargins(Ui.dp(ctx, 10), 0, 0, bottomReservePx);
        root.addView(osmFollowBtn, folLp);
        osmView.setListener(new OsmMapView.Listener() {
            @Override public void onFollowModeChanged(int mode) { updateOsmFollowBtn(); }
            @Override public void onSourceChanged(int source, boolean automatic) {
                // source NAME only — never the custom tile URL
                ErrorLog.log("tile", (automatic
                        ? "auto-failover (previous source failed) -> "
                        : "manual switch -> ")
                        + TileMath.SOURCE_NAMES[source]);
                updateSourceBtn();
                if (automatic) {
                    Toast.makeText(ctx, "原图源加载失败，已自动切换到 "
                            + TileMath.SOURCE_NAMES[source], Toast.LENGTH_LONG).show();
                }
            }
        });
        updateOsmFollowBtn();
    }

    private void updateOsmNightBtn() {
        if (osmNightBtn == null) return;
        boolean on = Prefs.fallbackNightDim(ctx);
        styleToggle(osmNightBtn, on);
        osmNightBtn.setText(on ? "夜暗·开" : "夜暗·关");
    }

    /** Apply a tile-source change made in Settings/More without recreating. */
    public void applyTileSourceIfChanged() {
        try {
            if (osmView != null && osmView.getSource() != Prefs.tileSource(ctx)) {
                osmView.setSource(Prefs.tileSource(ctx), false);
                updateSourceBtn();
            }
        } catch (Throwable ignored) {}
    }

    private void updateSourceBtn() {
        if (sourceBtn != null && osmView != null) {
            sourceBtn.setText("图源·" + TileMath.SOURCE_NAMES[osmView.getSource()] + " ›");
        }
    }

    private void updateOsmFollowBtn() {
        if (osmFollowBtn == null) return;
        int mode = Prefs.followMode(ctx);
        osmFollowBtn.setText(followLabel(mode));
        styleToggle(osmFollowBtn, mode != 0);
    }

    private void applyMapStyle() {
        if (aMap == null) return;
        aMap.setTrafficEnabled(Prefs.traffic(ctx));
        if (Prefs.satellite(ctx)) aMap.setMapType(AMap.MAP_TYPE_SATELLITE);
        else aMap.setMapType(Prefs.mapNight(ctx) ? AMap.MAP_TYPE_NIGHT : AMap.MAP_TYPE_NORMAL);
        styleToggle(trafficBtn, Prefs.traffic(ctx));
        styleToggle(satBtn, Prefs.satellite(ctx));
        styleToggle(nightBtn, Prefs.mapNight(ctx) && !Prefs.satellite(ctx));
    }

    private void initMap() {
        if (mapView == null || aMap != null) return;
        aMap = mapView.getMap();
        if (aMap == null) {
            if (!mapLoadFailLogged) {
                mapLoadFailLogged = true;
                ErrorLog.log("map", "gaode map init failed: getMap()=null");
            }
            return;
        }
        ErrorLog.log("map", "gaode map init ok");
        try {
            aMap.setOnMapLoadedListener(() ->
                    ErrorLog.log("map", "gaode map loaded"));
        } catch (Throwable t) {
            ErrorLog.logError("map", t);
        }
        aMap.getUiSettings().setCompassEnabled(true);
        aMap.getUiSettings().setScaleControlsEnabled(true);
        aMap.getUiSettings().setZoomControlsEnabled(false);
        aMap.getUiSettings().setMyLocationButtonEnabled(false);
        aMap.getUiSettings().setTiltGesturesEnabled(true);
        aMap.getUiSettings().setRotateGesturesEnabled(true);
        MyLocationStyle style = new MyLocationStyle();
        style.myLocationType(MyLocationStyle.LOCATION_TYPE_LOCATION_ROTATE_NO_CENTER);
        // v2.5: custom self marker replaces the tiny built-in dot
        style.showMyLocation(false);
        aMap.setMyLocationStyle(style);
        aMap.setLocationSource(this);
        aMap.setMyLocationEnabled(true);
        // centre the map in the visible area left of the instrument
        // cabin, so follow mode never hides the self marker under it
        mapView.post(this::applyMapCenter);
        aMap.moveCamera(CameraUpdateFactory.zoomTo(16f));
        applyMapStyle();
    }

    // ---------- lifecycle ----------
    public void onCreate(Bundle b) {
        try { if (mapView != null) mapView.onCreate(b); initMap(); }
        catch (Throwable t) { ErrorLog.logError("map", t); }
    }
    public void onResume() {
        if (mapView != null) mapView.onResume();
        if (osmView != null) osmView.setActive(true);
        initMap();
        refreshModuleAlpha(); // v2.29: pick up 设置->地图 changes
        startAmapLocation();
    }
    public void onPause() {
        stopAmapLocation();
        if (osmView != null) osmView.setActive(false);
        if (mapView != null) mapView.onPause();
    }
    public void onDestroy() {
        stopAmapLocation();
        if (osmView != null) osmView.shutdown();
        if (mapView != null) mapView.onDestroy();
    }
    public void onLowMemory() {
        if (mapView != null) mapView.onLowMemory();
        if (osmView != null) osmView.trimMemory();
    }
    public void onSaveInstanceState(Bundle b) { if (mapView != null) mapView.onSaveInstanceState(b); }

    // ---------- Gaode location (address / weather / GCJ-02 position) ----------
    private void startAmapLocation() {
        if (!mapActive || locClient != null) return;
        if (!Engine.get(ctx).hasLocationPermission()) {
            if (!locPermLogged) {
                locPermLogged = true;
                ErrorLog.log("location",
                        "amap location not started: no permission");
            }
            return;
        }
        try {
            locClient = new AMapLocationClient(ctx);
            AMapLocationClientOption opt = new AMapLocationClientOption();
            opt.setLocationMode(AMapLocationClientOption.AMapLocationMode.Hight_Accuracy);
            opt.setInterval(2000);
            opt.setNeedAddress(true);
            opt.setOnceLocation(false);
            locClient.setLocationOption(opt);
            locClient.setLocationListener(this);
            locClient.startLocation();
            ErrorLog.log("location", "amap location started");
        } catch (Exception e) {
            ErrorLog.logError("location", e);
            locClient = null;
        }
    }

    private void stopAmapLocation() {
        if (locClient != null) {
            try { locClient.stopLocation(); locClient.onDestroy(); } catch (Exception ignored) {}
            locClient = null;
        }
    }

    /** Accuracy tier label for logging (never the position). */
    private static String accTier(float accM) {
        if (accM <= 0) return "unknown";
        if (accM <= 20f) return "good(<=20m)";
        if (accM <= 50f) return "fair(<=50m)";
        return "weak(>50m)";
    }

    @Override
    public void onLocationChanged(AMapLocation loc) {
        if (loc == null || loc.getErrorCode() != 0) {
            int code = loc == null ? -1 : loc.getErrorCode();
            if (code != lastLocErrorCode) {
                lastLocErrorCode = code;
                ErrorLog.log("location",
                        "amap location error code=" + code);
            }
            return;
        }
        if (lastLocErrorCode != 0) {
            lastLocErrorCode = 0;
            ErrorLog.log("location", "amap location ok accTier="
                    + accTier(loc.getAccuracy()));
        }
        String tier = accTier(loc.getAccuracy());
        if (!tier.equals(lastAccTier)) {
            if (!lastAccTier.isEmpty())
                ErrorLog.log("location",
                        "accuracy tier " + lastAccTier + " -> " + tier);
            lastAccTier = tier;
        }
        realLatLng = new LatLng(loc.getLatitude(), loc.getLongitude());
        if (!demoActive) lastLatLng = realLatLng;
        if (loc.getBearing() > 0) lastHeading = loc.getBearing();
        if (!demoActive) {
            boolean weak = locationWeak || loc.getAccuracy() > 50f;
            updateSelfMarker(realLatLng, effectiveHeading(),
                    loc.getAccuracy(), weak);
        }
        if (locListener != null) {
            Location l = new Location("amap");
            l.setLatitude(loc.getLatitude());
            l.setLongitude(loc.getLongitude());
            l.setAccuracy(loc.getAccuracy());
            l.setBearing(loc.getBearing());
            l.setSpeed(loc.getSpeed());
            l.setTime(System.currentTimeMillis());
            locListener.onLocationChanged(l);
        }
        String addr = loc.getAddress();
        if (addr != null && !addr.isEmpty()) host.onAddress(addr);
        String adCode = loc.getAdCode();
        if (adCode != null && !adCode.isEmpty()) {
            boolean stale = System.currentTimeMillis() - lastWeatherMs > 30 * 60 * 1000;
            if (!adCode.equals(lastAdCode) || stale) {
                lastAdCode = adCode;
                fetchWeather(adCode);
            }
        }
        if (!demoActive) moveCamera(false);
    }

    private void fetchWeather(String adCode) {
        try {
            WeatherSearch search = new WeatherSearch(ctx);
            search.setQuery(new WeatherSearchQuery(adCode, WeatherSearchQuery.WEATHER_TYPE_LIVE));
            search.setOnWeatherSearchListener(new WeatherSearch.OnWeatherSearchListener() {
                @Override
                public void onWeatherLiveSearched(com.amap.api.services.weather.LocalWeatherLiveResult result, int code) {
                    if (code != 1000)
                        ErrorLog.log("weather",
                                "weather search failed code=" + code);
                    if (code == 1000 && result != null && result.getLiveResult() != null) {
                        LocalWeatherLive w = result.getLiveResult();
                        lastWeatherMs = System.currentTimeMillis();
                        host.onWeather(String.format(Locale.CHINA, "%s %s %s℃ 湿度%s%% %s风%s级",
                                w.getCity(), w.getWeather(), w.getTemperature(),
                                w.getHumidity(), w.getWindDirection(), w.getWindPower()));
                    }
                }
                @Override
                public void onWeatherForecastSearched(com.amap.api.services.weather.LocalWeatherForecastResult result, int code) {}
            });
            search.searchWeatherAsyn();
        } catch (Exception e) { ErrorLog.logError("weather", e); }
    }

    // ---------- GPS fallback + camera + track ----------
    /** Called by activity on GPS fixes; drives the OSM fallback directly,
     *  and seeds the Gaode camera when Gaode location has no fix yet. */
    public void onGpsLocation(Location loc, float headingDeg) {
        if (loc == null) return;
        if (osmView != null) {
            if (!demoActive)
                osmView.onLocation(loc, headingDeg,
                        Engine.get(ctx).speedKmh, locationWeak, compassHeading);
            else osmView.noteRealLocation(loc);
            return;
        }
        if (!mapActive) return;
        if (headingDeg >= 0) lastHeading = headingDeg;
        // GPS seeds/refreshes the self marker even before Gaode
        // location delivers (and keeps it alive if Gaode stalls);
        // never let it disappear once we have any fix.
        LatLng gcj = toGcj(loc.getLatitude(), loc.getLongitude());
        if (realLatLng == null) realLatLng = gcj;
        if (!demoActive) {
            boolean first = lastLatLng == null;
            if (first) lastLatLng = gcj;
            updateSelfMarker(realLatLng, effectiveHeading(),
                    loc.hasAccuracy() ? loc.getAccuracy() : -1f,
                    locationWeak);
            if (first) moveCamera(true);
        }
    }

    /** Compass azimuth fallback for stationary heading (from the
     *  rotation-vector sensor in MainActivity). */
    public void setCompassHeading(float deg) {
        compassHeading = deg;
        if (osmView != null) osmView.setCompassHeading(deg);
    }

    /** Weak-fix flag from Engine state (stale / no sats / coarse). */
    public void setLocationWeak(boolean weak) {
        if (weak != locationWeak) {
            locationWeak = weak;
            ErrorLog.log("location", "locationWeak=" + weak);
            if (!demoActive && realLatLng != null && mapActive)
                updateSelfMarker(realLatLng, effectiveHeading(), -1f, weak);
            if (osmView != null) osmView.setLocationWeak(weak);
        }
    }

    private float effectiveHeading() {
        // moving: GPS bearing; stationary: compass azimuth fallback
        Engine e = Engine.get(ctx);
        if (e.speedKmh > 2 && lastHeading > 0) return lastHeading;
        if (compassHeading >= 0) return compassHeading;
        return lastHeading > 0 ? lastHeading : -1f;
    }

    /** Map centre = centre of the VISIBLE area left of the cabin. */
    private void applyMapCenter() {
        if (aMap == null || mapView == null || mapView.getWidth() == 0) return;
        int cx = (int) (mapView.getWidth() * visibleFrac / 2f);
        aMap.setPointToCenter(cx, mapView.getHeight() / 2);
    }

    /** v2.6: after the layout (map centre) changed, re-centre on self
     *  so the marker lands exactly on the new centre point. */
    public void refreshCenter() {
        applyMapCenter();
        if (Prefs.followMode(ctx) != 0 || demoActive) moveCamera(true);
        if (osmView != null) osmView.invalidate();
    }

    private void recenterToSelf() {
        Prefs.get(ctx).edit().putInt("follow_mode", 1).apply();
        updateFollowBtn();
        if (lastLatLng == null && realLatLng == null) {
            Toast.makeText(ctx, "暂无定位，等 GPS 搜星后再试", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!demoActive && realLatLng != null) lastLatLng = realLatLng;
        applyMapCenter();
        moveCamera(true);
    }

    // ---------- v2.5 self marker ----------
    private java.util.ArrayList<BitmapDescriptor> selfIcons(boolean weak) {
        if (weak) {
            if (selfIconsWeak == null) {
                selfIconsWeak = new java.util.ArrayList<>();
                selfIconsWeak.add(BitmapDescriptorFactory.fromBitmap(
                        drawSelfBitmap(0f, true)));
            }
            return selfIconsWeak;
        }
        if (selfIconsNormal == null) {
            selfIconsNormal = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++)
                selfIconsNormal.add(BitmapDescriptorFactory.fromBitmap(
                        drawSelfBitmap(i / 8f, false)));
        }
        return selfIconsNormal;
    }

    /** Pulsing dot + direction cone/arrow bitmap (arrow points up =
     *  north; marker rotation applies the heading). Weak variant is
     *  grey with a 「定位弱」 pill so it never silently disappears. */
    private Bitmap drawSelfBitmap(float pulsePhase, boolean weak) {
        int size = Ui.dp(ctx, 104);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        float cx = size / 2f, cy = size / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int main = weak ? 0xFF75828F : 0xFF1E8CFF;
        if (!weak) {
            // breathing pulse ring
            float pr = Ui.dp(ctx, 16) + pulsePhase * Ui.dp(ctx, 26);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(ctx, 3));
            p.setColor(Color.argb((int) (170 * (1f - pulsePhase)),
                    30, 140, 255));
            cv.drawCircle(cx, cy, pr, p);
            // direction cone
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(64, 30, 140, 255));
            RectF cone = new RectF(cx - Ui.dp(ctx, 34), cy - Ui.dp(ctx, 34),
                    cx + Ui.dp(ctx, 34), cy + Ui.dp(ctx, 34));
            cv.drawArc(cone, -90 - 26, 52, true, p);
        }
        // heading arrow
        Path arrow = new Path();
        arrow.moveTo(cx, cy - Ui.dp(ctx, 30));
        arrow.lineTo(cx - Ui.dp(ctx, 9), cy - Ui.dp(ctx, 12));
        arrow.lineTo(cx + Ui.dp(ctx, 9), cy - Ui.dp(ctx, 12));
        arrow.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(main);
        cv.drawPath(arrow, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dp(ctx, 2));
        p.setColor(Color.WHITE);
        cv.drawPath(arrow, p);
        // dot with white ring + soft shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(70, 0, 0, 0));
        cv.drawCircle(cx, cy + Ui.dp(ctx, 2), Ui.dp(ctx, 13), p);
        p.setColor(Color.WHITE);
        cv.drawCircle(cx, cy, Ui.dp(ctx, 13), p);
        p.setColor(main);
        cv.drawCircle(cx, cy, Ui.dp(ctx, 9.5f), p);
        p.setColor(Color.WHITE);
        cv.drawCircle(cx, cy, Ui.dp(ctx, 3.5f), p);
        // v2.7: the 定位弱 pill is a SEPARATE unrotated marker —
        // baking it into this bitmap made it tilt with the heading
        // arrow (user screenshot: label skewed sideways).
        return bmp;
    }

    private BitmapDescriptor weakLabelIcon;
    /** Transparent bitmap same size as the self marker, pill below
     *  centre; drawn by a marker that never rotates. */
    private BitmapDescriptor weakLabelIcon() {
        if (weakLabelIcon != null) return weakLabelIcon;
        int size = Ui.dp(ctx, 104);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        float cx = size / 2f, cy = size / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        String label = "定位弱";
        p.setTextSize(Ui.dp(ctx, 11));
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        float tw = p.measureText(label);
        RectF pill = new RectF(cx - tw / 2 - Ui.dp(ctx, 7),
                cy + Ui.dp(ctx, 17), cx + tw / 2 + Ui.dp(ctx, 7),
                cy + Ui.dp(ctx, 36));
        // v2.29: pill background fades with 模块透明度, text not
        p.setColor(boxColor(Color.argb(215, 40, 48, 58)));
        cv.drawRoundRect(pill, Ui.dp(ctx, 9), Ui.dp(ctx, 9), p);
        p.setColor(Color.WHITE);
        cv.drawText(label, cx, cy + Ui.dp(ctx, 31), p);
        weakLabelIcon = BitmapDescriptorFactory.fromBitmap(bmp);
        return weakLabelIcon;
    }

    private void updateSelfMarker(LatLng pos, float headingDeg,
                                  float accuracyM, boolean weak) {
        if (aMap == null || pos == null) return;
        try {
            if (accCircle == null) {
                accCircle = aMap.addCircle(new CircleOptions()
                        .center(pos).radius(Math.max(5, accuracyM))
                        .strokeWidth(Ui.dp(ctx, 1.5f))
                        .strokeColor(Color.argb(160, 30, 140, 255))
                        .fillColor(Color.argb(36, 30, 140, 255))
                        .zIndex(90f));
            } else {
                accCircle.setCenter(pos);
                if (accuracyM > 0) accCircle.setRadius(Math.max(5, accuracyM));
            }
            accCircle.setVisible(accuracyM > 8);
            if (selfMarker == null) {
                selfMarker = aMap.addMarker(new MarkerOptions()
                        .position(pos).anchor(0.5f, 0.5f)
                        .title(weak ? "定位弱" : "我在这里")
                        .icons(selfIcons(weak)).period(13)
                        .zIndex(1000f));
                selfMarker.setFlat(false);
            } else {
                selfMarker.setPosition(pos);
                selfMarker.setIcons(selfIcons(weak));
                selfMarker.setTitle(weak ? "定位弱" : "我在这里");
            }
            selfMarker.setVisible(true);
            selfMarker.setToTop();
            if (weakLabelMarker == null) {
                weakLabelMarker = aMap.addMarker(new MarkerOptions()
                        .position(pos).anchor(0.5f, 0.5f)
                        .icon(weakLabelIcon()).zIndex(1001f));
                weakLabelMarker.setFlat(false);
            } else {
                weakLabelMarker.setPosition(pos);
            }
            weakLabelMarker.setRotateAngle(0f);
            weakLabelMarker.setVisible(weak);
            if (headingDeg >= 0) selfHeading = headingDeg;
            refreshSelfRotation();
        } catch (Throwable ignored) {}
    }

    /** Keep the arrow pointing along travel direction on screen,
     *  accounting for map bearing (heading-up mode). AMap official
     *  demo: setRotateAngle(360 - azimuth). */
    public void refreshSelfRotation() {
        if (selfMarker == null || selfHeading < 0) return;
        try {
            float bearing = aMap != null && aMap.getCameraPosition() != null
                    ? aMap.getCameraPosition().bearing : 0f;
            float eff = ((selfHeading - bearing) % 360f + 360f) % 360f;
            selfMarker.setRotateAngle(360f - eff);
        } catch (Throwable ignored) {}
    }

    // ---------- v2.5 map-page demo ----------
    /** Simulated position drives marker + camera; real fixes are
     *  noted but do not fight the demo. */
    public void setDemoLocation(double latWgs, double lonWgs,
                                float headingDeg, double speedKmh) {
        demoActive = true;
        if (osmView != null) {
            osmView.setDemoLocation(latWgs, lonWgs, headingDeg, speedKmh);
            return;
        }
        if (!mapActive) return;
        lastLatLng = toGcj(latWgs, lonWgs);
        lastHeading = headingDeg;
        updateSelfMarker(lastLatLng, headingDeg, 8f, false);
        long now = System.currentTimeMillis();
        if (now - lastCameraMs >= 700) {
            lastCameraMs = now;
            applyMapCenter();
            float zoom = aMap != null && aMap.getCameraPosition() != null
                    ? aMap.getCameraPosition().zoom : 16.5f;
            if (zoom < 14f || zoom > 17.5f) zoom = 16.5f;
            int mode = Prefs.followMode(ctx);
            float bearing = mode == 2 ? headingDeg : 0f;
            float tilt = mode == 2 ? 45f : 0f;
            if (aMap != null) aMap.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                            new CameraPosition(lastLatLng, zoom, tilt, bearing)),
                    700, null);
        }
    }

    public void clearDemo() {
        demoActive = false;
        if (osmView != null) { osmView.clearDemo(); return; }
        if (realLatLng != null) {
            lastLatLng = realLatLng;
            updateSelfMarker(realLatLng, effectiveHeading(), -1f, locationWeak);
            moveCamera(true);
        }
    }

    public LatLng toGcj(double lat, double lon) {
        try {
            return new CoordinateConverter(ctx)
                    .from(CoordinateConverter.CoordType.GPS)
                    .coord(new LatLng(lat, lon))
                    .convert();
        } catch (Exception e) {
            return new LatLng(lat, lon);
        }
    }

    private void moveCamera(boolean force) {
        if (aMap == null || lastLatLng == null) return;
        int mode = Prefs.followMode(ctx);
        if (mode == 0 && !force) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastCameraMs < 900) return;
        lastCameraMs = now;
        float zoom = aMap.getCameraPosition() == null ? 16.5f : aMap.getCameraPosition().zoom;
        if (zoom < 14f) zoom = 16.5f;
        float bearing = mode == 2 ? lastHeading : 0f;
        float tilt = mode == 2 ? 45f : 0f;
        aMap.animateCamera(CameraUpdateFactory.newCameraPosition(
                new CameraPosition(lastLatLng, zoom, tilt, bearing)), 650, null);
    }

    public void refreshTrack(List<double[]> trackWgs) {
        if (osmView != null) {
            osmView.setTrack(trackWgs);
            return;
        }
        if (aMap == null || trackWgs == null) return;
        if (trackWgs.size() == lastTrackSize) return;
        lastTrackSize = trackWgs.size();
        if (trackWgs.isEmpty()) {
            if (trackLine != null) { trackLine.remove(); trackLine = null; }
            if (startMarker != null) { startMarker.remove(); startMarker = null; }
            if (endMarker != null) { endMarker.remove(); endMarker = null; }
            return;
        }
        List<LatLng> pts = new ArrayList<>(trackWgs.size());
        for (double[] p : trackWgs) pts.add(toGcj(p[0], p[1]));
        if (trackLine == null) {
            trackLine = aMap.addPolyline(new PolylineOptions()
                    .width(14f).color(Ui.ACCENT).geodesic(true).zIndex(10f));
        }
        trackLine.setPoints(pts);
        if (startMarker == null) {
            startMarker = aMap.addMarker(new MarkerOptions().position(pts.get(0)).title("起点")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)));
        }
        LatLng last = pts.get(pts.size() - 1);
        if (endMarker == null) {
            endMarker = aMap.addMarker(new MarkerOptions().position(last).title("当前位置")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)));
        } else {
            endMarker.setPosition(last);
        }
    }

    public void showDestination(double latGcj, double lonGcj, String name) {
        if (osmView != null) {
            // POI coords are GCJ-02; fallback view stores WGS-84 and
            // re-converts per tile source, so convert back first.
            double[] wgs = TileMath.gcjToWgs(latGcj, lonGcj);
            osmView.showDestinationWgs(wgs[0], wgs[1], name);
            return;
        }
        if (aMap == null) return;
        LatLng ll = new LatLng(latGcj, lonGcj);
        if (destMarker != null) destMarker.remove();
        destMarker = aMap.addMarker(new MarkerOptions().position(ll).title(name)
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)));
        destMarker.showInfoWindow();
        Prefs.get(ctx).edit().putInt("follow_mode", 0).apply();
        updateFollowBtn();
        aMap.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 16f));
    }

    // LocationSource
    @Override public void activate(OnLocationChangedListener listener) { locListener = listener; }
    @Override public void deactivate() { locListener = null; }
}
