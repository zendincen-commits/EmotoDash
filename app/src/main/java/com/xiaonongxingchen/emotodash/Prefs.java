package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.content.SharedPreferences;

/** All user settings + persisted dashboard state, in one place. */
public final class Prefs {
    private static SharedPreferences sp;

    public static synchronized SharedPreferences get(Context c) {
        if (sp == null) sp = c.getApplicationContext().getSharedPreferences("emotodash", Context.MODE_PRIVATE);
        return sp;
    }

    public static String amapKey(Context c) { return get(c).getString("amap_key", "").trim(); }
    public static boolean hasKey(Context c) { return !amapKey(c).isEmpty(); }
    public static void setAmapKey(Context c, String k) { get(c).edit().putString("amap_key", k == null ? "" : k.trim()).apply(); }

    public static boolean privacyAsked(Context c) { return get(c).getBoolean("privacy_asked", false); }
    public static boolean privacyConsent(Context c) { return get(c).getBoolean("privacy_consent", false); }
    public static void setPrivacy(Context c, boolean consent) {
        get(c).edit().putBoolean("privacy_asked", true).putBoolean("privacy_consent", consent).apply();
    }

    public static int overspeedKmh(Context c) { return clamp(get(c).getInt("overspeed_kmh", 60), 10, 200); }
    public static int gaugeMaxKmh(Context c) { return clamp(get(c).getInt("gauge_max_kmh", 120), 40, 300); }
    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    public static boolean useMph(Context c) { return get(c).getBoolean("use_mph", false); }
    public static boolean ttsEnabled(Context c) { return get(c).getBoolean("tts", true); }
    /** 0=auto 1=day 2=night */
    public static int themeMode(Context c) { return clamp(get(c).getInt("theme_mode", 2), 0, 2); }
    public static boolean autoPause(Context c) { return get(c).getBoolean("auto_pause", true); }
    public static boolean brightnessBoost(Context c) { return get(c).getBoolean("brightness_boost", false); }
    public static boolean hudMirror(Context c) { return get(c).getBoolean("hud_mirror", false); }

    public static int followMode(Context c) { return clamp(get(c).getInt("follow_mode", 1), 0, 2); } // 0 free 1 north-up 2 heading-up

    /** Map source: 0=auto (Gaode if key, else fallback tiles) 1=Gaode only 2=fallback only. */
    public static int mapSourceMode(Context c) { return clamp(get(c).getInt("map_source_mode", 0), 0, 2); }
    /** Fallback tile source index, see TileMath.SOURCE_NAMES (v1.2 list).
     *  v1.1 indices: 0-2 GeoQ, 3 CARTO (removed: placeholder tiles),
     *  4 Esri, 5 OSM. Migrate once so a stuck CARTO choice resets. */
    public static int tileSource(Context c) {
        migrateTileSource(c);
        return TileMath.clampSource(get(c).getInt("tile_source_v12", TileMath.SRC_DEFAULT));
    }
    public static void setTileSource(Context c, int s) {
        get(c).edit().putInt("tile_source_v12", TileMath.clampSource(s)).apply();
    }
    private static void migrateTileSource(Context c) {
        if (get(c).getBoolean("tile_migrated_v12", false)) return;
        int old = get(c).getInt("tile_source", 0);
        int mapped = TileMath.SRC_DEFAULT;
        if (old >= 0 && old <= 2) mapped = TileMath.SRC_GEOQ;       // any GeoQ variant
        else if (old == 4) mapped = TileMath.SRC_ESRI;
        else if (old == 5) mapped = TileMath.SRC_OSM;
        // old == 3 (CARTO placeholder) and anything else -> default
        get(c).edit().putInt("tile_source_v12", mapped)
                .putBoolean("tile_migrated_v12", true).apply();
    }
    public static String customTileUrl(Context c) { return get(c).getString("custom_tile_url", "").trim(); }
    public static void setCustomTileUrl(Context c, String u) {
        get(c).edit().putString("custom_tile_url", u == null ? "" : u.trim()).apply();
    }
    public static boolean mapAutoZoom(Context c) { return get(c).getBoolean("map_auto_zoom", true); }
    public static boolean fallbackNightDim(Context c) { return get(c).getBoolean("fallback_night_dim", true); }
    public static boolean fallbackBannerDismissed(Context c) { return get(c).getBoolean("fallback_banner_dismissed", false); }

    /** Gaode map should be shown (consent + key + not forced to fallback). */
    public static boolean useGaode(Context c) {
        return privacyConsent(c) && hasKey(c) && mapSourceMode(c) != 2;
    }
    /** Fallback tile map should be shown (consent, and Gaode not in use,
     *  unless user forced Gaode-only). Works without a Gaode key. */
    public static boolean useFallback(Context c) {
        return privacyConsent(c) && !useGaode(c) && mapSourceMode(c) != 1;
    }
    public static boolean traffic(Context c) { return get(c).getBoolean("map_traffic", true); }
    public static boolean satellite(Context c) { return get(c).getBoolean("map_satellite", false); }
    public static boolean mapNight(Context c) { return get(c).getBoolean("map_night", true); }

    public static double odoM(Context c) { return get(c).getLong("odo_dm", 0) / 10.0; }
    public static double tripM(Context c) { return get(c).getLong("trip_dm", 0) / 10.0; }
    public static void saveDistances(Context c, double odoM, double tripM) {
        get(c).edit().putLong("odo_dm", Math.round(odoM * 10)).putLong("trip_dm", Math.round(tripM * 10)).apply();
    }
    public static float best050(Context c) { return get(c).getFloat("best_050", 0f); }
    public static void setBest050(Context c, float s) { get(c).edit().putFloat("best_050", s).apply(); }

    /** Dashboard mode: 0=map split, 1=pure no-map dashboard (v2.0). */
    public static int dashMode(Context c) { return clamp(get(c).getInt("dash_mode", 0), 0, 1); }
    public static void setDashMode(Context c, int m) {
        get(c).edit().putInt("dash_mode", clamp(m, 0, 1)).apply();
    }
    /** Pure-dashboard style: 0 moon, 1 speed particles, 2 classic. */
    public static int dashStyle(Context c) { return DashMath.clampStyle(get(c).getInt("dash_style", 0)); }
    public static void setDashStyle(Context c, int s) {
        get(c).edit().putInt("dash_style", DashMath.clampStyle(s)).apply();
    }

    /** v2.62 nav bar position: DashMath.NAV_POS_TOP (default,
     *  bracket blocks the left side) or NAV_POS_LEFT. */
    public static int navPosition(Context c) {
        return DashMath.clampNavPosition(
                get(c).getInt("nav_position", DashMath.NAV_POS_TOP));
    }
    public static void setNavPosition(Context c, int pos) {
        get(c).edit().putInt("nav_position",
                DashMath.clampNavPosition(pos)).apply();
    }

    /** v2.1 tap-to-reveal menu (default on; off = menu always visible). */
    public static boolean tapMenu(Context c) { return get(c).getBoolean("tap_menu", true); }
    public static void setTapMenu(Context c, boolean on) {
        get(c).edit().putBoolean("tap_menu", on).apply();
    }
    /** v2.1 particle density 0低 1中 2高 3极致 (default 高）. */
    public static int particleLevel(Context c) {
        return DashMath.clampParticleLevel(get(c).getInt("particle_level", 2));
    }
    public static void setParticleLevel(Context c, int l) {
        get(c).edit().putInt("particle_level", DashMath.clampParticleLevel(l)).apply();
    }
    public static int menuHintShown(Context c) { return get(c).getInt("menu_hint_shown", 0); }
    public static void bumpMenuHintShown(Context c) {
        get(c).edit().putInt("menu_hint_shown", menuHintShown(c) + 1).apply();
    }

    /** v2.4 effect switches (all default on). */
    public static boolean spaceBg(Context c) { return get(c).getBoolean("space_bg", true); }
    public static void setSpaceBg(Context c, boolean on) {
        get(c).edit().putBoolean("space_bg", on).apply();
    }
    public static boolean asteroidBelt(Context c) { return get(c).getBoolean("asteroid_belt", true); }
    public static void setAsteroidBelt(Context c, boolean on) {
        get(c).edit().putBoolean("asteroid_belt", on).apply();
    }
    public static boolean meteors(Context c) { return get(c).getBoolean("meteors", true); }
    public static void setMeteors(Context c, boolean on) {
        get(c).edit().putBoolean("meteors", on).apply();
    }
    public static boolean tunnelRings(Context c) { return get(c).getBoolean("tunnel_rings", true); }
    public static void setTunnelRings(Context c, boolean on) {
        get(c).edit().putBoolean("tunnel_rings", on).apply();
    }

    /** Tunnel shape: 0 rectangular (default), 1 circular. */
    public static int tunnelShape(Context c) {
        return get(c).getInt("tunnel_shape", 0);
    }
    public static void setTunnelShape(Context c, int v) {
        get(c).edit().putInt("tunnel_shape", v).apply();
    }

    /** v2.5 traffic-light countdown card (default on; only ever shows
     *  real data from the Gaode app's navigation notification /
     *  broadcast — see TrafficLight). */
    public static boolean trafficLight(Context c) { return get(c).getBoolean("traffic_light", true); }
    public static void setTrafficLight(Context c, boolean on) {
        get(c).edit().putBoolean("traffic_light", on).apply();
    }

    /** v2.6: tap the instrument cabin to scatter its data as edge HUD
     *  modules around the map (map centre moves to screen centre);
     *  tap any dispersed module to collect back. Default on; off =
     *  tapping the cabin keeps the pre-v2.6 behaviour. */
    public static boolean scatterTap(Context c) { return get(c).getBoolean("scatter_tap", true); }
    public static void setScatterTap(Context c, boolean on) {
        get(c).edit().putBoolean("scatter_tap", on).apply();
    }

    /** v2.7: secondary map modules the user long-press hid, as
     *  MapLayoutState's serialized id list. Restored from
     *  Settings -> 地图「恢复被隐藏的模块」. */
    public static String hiddenModules(Context c) {
        return get(c).getString("hidden_modules", "");
    }
    public static void setHiddenModules(Context c, String s) {
        get(c).edit().putString("hidden_modules", s == null ? "" : s).apply();
    }

    /** v2.29 map module-box transparency 0..100, default 45
     *  (boxes at 55% of their original alpha; text/icons stay
     *  opaque). 0 = original solid boxes, 100 = no box
     *  background. See DashMath.moduleBoxAlpha. */
    public static int moduleTransparency(Context c) {
        return DashMath.clampModuleTransparency(get(c).getInt(
                "module_transparency",
                DashMath.MODULE_TRANSPARENCY_DEFAULT));
    }
    public static void setModuleTransparency(Context c, int v) {
        get(c).edit().putInt("module_transparency",
                DashMath.clampModuleTransparency(v)).apply();
    }

    /** v2.11: music mini-page — swipe left on the speed card/disc
     *  opens music controls (MediaSession, needs notification
     *  access), swipe right returns. Default on. */
    public static boolean musicPage(Context c) { return get(c).getBoolean("music_page", true); }
    public static void setMusicPage(Context c, boolean on) {
        get(c).edit().putBoolean("music_page", on).apply();
    }

    /** v2.22: pure-dashboard music page ripple — true = thin
     *  glowing wave around all four edges, false = bottom edge
     *  only. Default four edges (user request). */
    public static boolean musicWavePerimeter(Context c) {
        return get(c).getBoolean("music_wave_perimeter", true);
    }
    public static void setMusicWavePerimeter(Context c, boolean on) {
        get(c).edit().putBoolean("music_wave_perimeter", on).apply();
    }

    /** v2.25 music progress style: 0 = wave-hill (video look,
     *  default), 1 = plain straight bar. */
    public static int musicProgressStyle(Context c) {
        int v = get(c).getInt("music_progress_style", 0);
        return v == 1 ? 1 : 0;
    }
    public static void setMusicProgressStyle(Context c, int v) {
        get(c).edit().putInt("music_progress_style", v == 1 ? 1 : 0)
                .apply();
    }

    /** Music border effect, ONE of （四选一不叠加）:
     *  0 = ocean layers (default), 1 = wave hills,
     *  2 = sonic frame+glow (v2.39 third effect), 4 = off.
     *  Range musicWavePerimeter applies to ocean/hill.
     *  Migration: v2.37/38 sonic was an independent layer
     *  stacked on ocean/hill; if the user had explicitly
     *  toggled that switch on (key present), border becomes
     *  sonic-only and the old key is consumed. Untouched
     *  default keeps the chosen ocean/hill/off. */
    public static int musicBorderEffect(Context c) {
        android.content.SharedPreferences p = get(c);
        int v = p.getInt("music_border_effect", 0);
        if (v != 0 && v != 1 && v != 2 && v != 4) v = 0;
        if (p.contains("music_sonic_fx")) {
            boolean wasOn = p.getBoolean("music_sonic_fx", false);
            p.edit().remove("music_sonic_fx")
                    .putInt("music_border_effect",
                            wasOn ? 2 : v).apply();
            return wasOn ? 2 : v;
        }
        return v;
    }
    public static void setMusicBorderEffect(Context c, int v) {
        get(c).edit().putInt("music_border_effect",
                v == 1 || v == 2 || v == 4 ? v : 0).apply();
    }

    /** v2.31 rectangular perspective tunnel ALSO on the
     *  music page (full page + mini card background layer),
     *  in addition to the pure dashboard. Default on. */
    public static boolean musicRectTunnel(Context c) {
        return get(c).getBoolean("music_rect_tunnel", true);
    }
    public static void setMusicRectTunnel(Context c, boolean on) {
        get(c).edit().putBoolean("music_rect_tunnel", on).apply();
    }

    /** v2.39: sonic is border effect 2 (see above), no
     *  longer an independent stacked layer. */
    /** v2.64: 网易云联网歌词 (default on). NetEase exposes
     *  no lyric line in notification/metadata/session (user
     *  log 2026-12-23), so fetch timed lyrics by song id;
     *  only the id is sent. Off = 暂无歌词 as before. */
    public static boolean musicNeteaseOnlineLyric(Context c) {
        return get(c).getBoolean("music_netease_online_lyric", true);
    }
    public static void setMusicNeteaseOnlineLyric(Context c,
                                                  boolean on) {
        get(c).edit().putBoolean("music_netease_online_lyric", on)
                .apply();
    }

    public static boolean musicSonicFx(Context c) {
        return musicBorderEffect(c) == 2;
    }

    /** v2.37 sonic beat source: true = real drum detection
     *  (RECORD_AUDIO + Visualizer low-band peaks, local only),
     *  false = 不用录音 (simulated beat, no permission asked).
     *  Default real; denial auto-falls back to simulated. */
    public static boolean musicSonicRealAudio(Context c) {
        return get(c).getBoolean("music_sonic_real_audio", true);
    }
    public static void setMusicSonicRealAudio(Context c, boolean on) {
        get(c).edit().putBoolean("music_sonic_real_audio", on).apply();
    }
    public static boolean sonicPermAsked(Context c) {
        return get(c).getBoolean("sonic_perm_asked", false);
    }
    public static void setSonicPermAsked(Context c) {
        get(c).edit().putBoolean("sonic_perm_asked", true).apply();
    }

    /** v2.26 音波灵敏度 0..100, default 75 (lively): scales
     *  edge-wave amplitude/motion + hill-progress pulsing. */
    public static int musicWaveSens(Context c) {
        int v = get(c).getInt("music_wave_sens", 75);
        return v < 0 ? 0 : Math.min(v, 100);
    }
    public static void setMusicWaveSens(Context c, int v) {
        get(c).edit().putInt("music_wave_sens",
                v < 0 ? 0 : Math.min(v, 100)).apply();
    }

    /** v2.40 音波移动速度 0..100, default 65 (faster than
     *  the old fixed travel): the single sonic frame's
     *  inward speed, see MusicState.sonicSpeedScale. */
    public static int musicSonicSpeed(Context c) {
        int v = get(c).getInt("music_sonic_speed",
                MusicState.SONIC_SPEED_DEFAULT);
        return v < 0 ? 0 : Math.min(v, 100);
    }
    /** v2.43 corrected sonic sub-style meanings (only shown
     *  when border effect = 音波）: 0 = 镜面反射 = the
     *  ORIGINAL v2.41 effect; 1 = 光晕律动 = atom-island
     *  diffuse glow around the whole perimeter. Stored ids
     *  unchanged from v2.42, so the selected label stays
     *  selected; untouched default is 镜面反射 (original
     *  look retained, as it was before the sub-options). */
    public static int musicSonicStyle(Context c) {
        return MusicState.sonicStyleValid(
                get(c).getInt("music_sonic_style",
                        MusicState.SONIC_STYLE_MIRROR));
    }
    public static void setMusicSonicStyle(Context c, int v) {
        get(c).edit().putInt("music_sonic_style",
                MusicState.sonicStyleValid(v)).apply();
    }

    /** v2.49 光晕亮度 0..100, default 65 (brighter): only
     *  shown when 音波样式 = 光晕律动 is selected. */
    public static int musicGlowBright(Context c) {
        int v = get(c).getInt("music_glow_bright",
                MusicState.GLOW_BRIGHT_DEFAULT);
        return v < 0 ? 0 : Math.min(v, 100);
    }
    public static void setMusicGlowBright(Context c, int v) {
        get(c).edit().putInt("music_glow_bright",
                v < 0 ? 0 : Math.min(v, 100)).apply();
    }

    /** v2.42: when sonic is selected, music tunnel contracts
     *  inward with the drum wave instead of expanding.
     *  Default off (current outward tunnel retained). */
    public static boolean musicSonicTunnelInward(Context c) {
        return get(c).getBoolean("music_sonic_tunnel_inward",
                false);
    }
    public static void setMusicSonicTunnelInward(Context c,
            boolean on) {
        get(c).edit().putBoolean("music_sonic_tunnel_inward",
                on).apply();
    }

    public static void setMusicSonicSpeed(Context c, int v) {
        get(c).edit().putInt("music_sonic_speed",
                v < 0 ? 0 : Math.min(v, 100)).apply();
    }


    /** v2.24 left-column / arc module multi-select mask
     *  (DashMath.MOD_* bits). Default all on = previous look. */
    public static int moduleMask(Context c) {
        return get(c).getInt("module_mask", DashMath.MODULE_ALL)
                & DashMath.MODULE_ALL;
    }
    public static void setModuleMask(Context c, int mask) {
        get(c).edit().putInt("module_mask",
                mask & DashMath.MODULE_ALL).apply();
    }

    /** v2.8: one-time minimal-tier gesture hint (tap blank cycles
     *  tiers, double-tap peeks the dock, long-press essential module
     *  starts demo). Shown once, never nagged again. */
    public static boolean minimalHintShown(Context c) {
        return get(c).getBoolean("minimal_hint_shown", false);
    }
    public static void setMinimalHintShown(Context c) {
        get(c).edit().putBoolean("minimal_hint_shown", true).apply();
    }

    /** v2.27: 本次行程 (trip/avg/max/duration) starts from zero
     *  every time the app is (re-)entered; total odo + history
     *  kept. Default on per user; off = keep accumulating
     *  across launches until manually reset. */
    public static boolean resetTripOnLaunch(Context c) {
        return get(c).getBoolean("reset_trip_on_launch", true);
    }
    public static void setResetTripOnLaunch(Context c, boolean on) {
        get(c).edit().putBoolean("reset_trip_on_launch", on).apply();
    }

    /** v2.4 trip-stat persistence: moving clock + max speed + average
     *  baseline travel WITH the trip distance, so a process restart can
     *  never divide old distance by a fresh clock (726 km/h bug). */
    public static long tripMovingMs(Context c) { return get(c).getLong("trip_moving_ms", 0); }
    public static double tripMaxKmh(Context c) { return get(c).getFloat("trip_max_kmh", 0f); }
    /** Distance (m) at which the average clock was last rebased;
     *  -1 = never stored (pre-v2.4 install, needs correction). */
    public static double avgBaseTripM(Context c) {
        return get(c).contains("avg_base_dm")
                ? get(c).getLong("avg_base_dm", 0) / 10.0 : -1;
    }
    public static void saveTripStats(Context c, double odoM, double tripM,
                                     long movingMs, double maxKmh,
                                     double avgBaseTripM) {
        get(c).edit()
                .putLong("odo_dm", Math.round(odoM * 10))
                .putLong("trip_dm", Math.round(tripM * 10))
                .putLong("trip_moving_ms", Math.max(0, movingMs))
                .putFloat("trip_max_kmh", (float) Math.max(0, maxKmh))
                .putLong("avg_base_dm", Math.round(Math.max(0, avgBaseTripM) * 10))
                .apply();
    }

    /** v2.17 responsiveness sliders 0..100 (default 75/75 since v2.18 =
     *  均衡偏灵敏， already much faster than v2.16). See Sensitivity. */
    public static int speedSensitivity(Context c) {
        return Sensitivity.clamp(get(c).getInt("speed_sens", Sensitivity.DEFAULT_SPEED));
    }
    public static void setSpeedSensitivity(Context c, int s) {
        get(c).edit().putInt("speed_sens", Sensitivity.clamp(s)).apply();
    }
    public static int fxSensitivity(Context c) {
        return Sensitivity.clamp(get(c).getInt("fx_sens", Sensitivity.DEFAULT_FX));
    }
    public static void setFxSensitivity(Context c, int s) {
        get(c).edit().putInt("fx_sens", Sensitivity.clamp(s)).apply();
    }

    /** v2.71 separate accel/brake animation sensitivity. */
    public static int accelFxSensitivity(Context c) {
        return Sensitivity.clamp(get(c).getInt("accel_fx_sens",
                Sensitivity.DEFAULT_ACCEL_FX));
    }
    public static void setAccelFxSensitivity(Context c, int s) {
        get(c).edit().putInt("accel_fx_sens",
                Sensitivity.clamp(s)).apply();
    }
    public static int brakeFxSensitivity(Context c) {
        return Sensitivity.clamp(get(c).getInt("brake_fx_sens",
                Sensitivity.DEFAULT_BRAKE_FX));
    }
    public static void setBrakeFxSensitivity(Context c, int s) {
        get(c).edit().putInt("brake_fx_sens",
                Sensitivity.clamp(s)).apply();
    }

    /** v2.18 IMU axis self-calibration (signed scale + bias),
     *  learned during GPS acceleration segments / at rest. */
    public static float imuScale(Context c) { return get(c).getFloat("imu_scale", 1f); }
    public static float imuBias(Context c) { return get(c).getFloat("imu_bias", 0f); }
    public static void setImuCal(Context c, float scale, float bias) {
        get(c).edit().putFloat("imu_scale", scale).putFloat("imu_bias", bias).apply();
    }

    public static float leanCalTheta(Context c) { return get(c).getFloat("lean_cal2_theta", 0f); }
    public static float leanCalPitch(Context c) { return get(c).getFloat("lean_cal2_pitch", 0f); }
    public static void setLeanCal(Context c, float theta, float pitch) {
        get(c).edit().putFloat("lean_cal2_theta", theta).putFloat("lean_cal2_pitch", pitch).apply();
    }
}
