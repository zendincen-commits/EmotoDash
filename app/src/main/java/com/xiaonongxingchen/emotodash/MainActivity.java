package com.xiaonongxingchen.emotodash;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Landscape dashboard: left Gaode map (or guide card), right telemetry panel.
 * Works fully without a Gaode key (GPS speed/stats/recording).
 */
public class MainActivity extends Activity implements Engine.Listener, MapPane.Host, SensorEventListener {
    private Engine engine;
    private MapPane mapPane;
    private MapDashView mapDash;
    private FrameLayout rootFrame;
    private FrameLayout mapRoot;
    private FrameLayout pureRoot;
    private DashView dashView;
    private TextView pureRecLabel;
    // v2.1 tap-to-reveal floating dock menu (map page)
    private LinearLayout mapDock;
    // v2.22 pure page: left vertical drawer instead of bottom dock
    private android.widget.ScrollView drawerPanel;
    private View drawerHandle, pureStopItem;
    private final View[] styleChips = new View[3];
    private final DashMath.DrawerState drawer = new DashMath.DrawerState();
    private boolean drawerViewOpen;
    private final Runnable drawerAutoHide = () -> {
        if (drawer.tick(System.currentTimeMillis())) refreshDrawer(true);
        else if (drawer.isOpen()) scheduleDrawerAutoHide();
    };
    private FrameLayout cabinFrame;
    // v2.6 map-page layouts: cabin / scattered edge HUD / all-hidden
    private ScatterDashView scatterView;
    private final MapLayoutState layoutState = new MapLayoutState();
    private float layoutT;          // 0 = cabin geometry, 1 = scattered
    private float layoutTarget;
    private long lastFrameNs;
    // v2.7: dock shows briefly on entering the map page (minimal
    // tier), then collapses; full tier keeps it, hidden never shows
    private long dockTransientUntilMs;
    private int longPressModule;
    private boolean longPressFired;
    private final Runnable longPressHide = () -> {
        int id = longPressModule;
        if (id <= 0 || this.demoMode || Prefs.dashMode(this) != 0) return;
        if (layoutState.hideModule(id)) {
            longPressFired = true;
            this.tapCancelled = true;
            Prefs.setHiddenModules(this, layoutState.serializeHidden());
            if (rootFrame != null)
                rootFrame.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
            Toast.makeText(this, "已隐藏「" + MapLayoutState.moduleName(id)
                    + "」· 设置→地图可恢复", Toast.LENGTH_SHORT).show();
            applyMapLayout(true);
            // cancel the pressed control so its click never fires
            MotionEvent cancel = MotionEvent.obtain(this.tapDownMs,
                    android.os.SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL, this.tapDownX, this.tapDownY, 0);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
        }
    };
    private static final int TAP_BLANK = 0, TAP_CABIN = 1, TAP_MODULE = 2;
    private int tapTarget = TAP_BLANK;
    // v2.8 minimal-tier gestures: long-press essential module = demo,
    // double-tap blank = dock peek, single blank tap waits briefly
    private boolean longPressDemoArmed;
    private long lastBlankTapMs;
    private final Runnable pendingBlankCycle = () -> {
        lastBlankTapMs = 0;
        if (!MainActivity.this.demoMode && Prefs.dashMode(this) == 0
                && layoutState.isMinimal()) cycleTier();
    };
    private final Runnable longPressDemo = () -> {
        if (!longPressDemoArmed || MainActivity.this.demoMode
                || Prefs.dashMode(this) != 0) return;
        longPressDemoArmed = false;
        longPressFired = true;
        tapCancelled = true;
        if (rootFrame != null)
            rootFrame.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
        startDemo();
        MotionEvent cancel = MotionEvent.obtain(MainActivity.this.tapDownMs,
                android.os.SystemClock.uptimeMillis(),
                MotionEvent.ACTION_CANCEL, MainActivity.this.tapDownX,
                    MainActivity.this.tapDownY, 0);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    };
    private int safeL, safeR, safeT, safeB;
    private TextView menuHint;
    private boolean menuVisible = true;
    private float tapDownX, tapDownY;
    private long tapDownMs;
    private boolean tapDownOnControl, tapCancelled;
    private final Runnable autoHideMenu = () -> {
        if (Prefs.dashMode(MainActivity.this) == 0) {
            dockTransientUntilMs = 0;
            refreshDockVisibility(true);
        } else if (Prefs.tapMenu(MainActivity.this)) {
            drawer.close();
            refreshDrawer(true);
        }
    };
    private boolean mapResumed;
    private boolean demoMode;
    private boolean demoInMap;      // v2.5: demo started on map page
    private int preDemoLayout, preDemoDashMode;
    private boolean preDemoMenuVisible = true;
    private double demoBaseLat, demoBaseLon;
    private long demoStartMs;
    private float compassDeg = -1;  // stationary heading fallback
    private TrafficLightView trafficView;
    private TextView demoBanner;
    // v2.11 music mini-page (swipe left on speed card/disc)
    private MusicView musicView;
    private SpeedPillView speedPill;
    private MusicController musicController;
    private float musicT;           // 0 closed, 1 open (slide anim)
    private boolean swipeFired;     // page swipe already handled
    private boolean swipeOnSpeed;   // touch started on speed card/disc
    private boolean swipeOnMusic;   // touch started on the music page
    // v2.12: essential-zone touches are activity-consumed so the
    // Gaode map never pans under the cabin/disc/arc/music page;
    // the music page follows the finger while dragging
    private boolean zoneTouch;      // down on cabin/disc/arc/music
    private boolean musicButtonTouch; // down on a music button
    private boolean pageDragging;   // follow-finger page drag active
    private boolean dragBaseOpen;   // music open when the drag began
    // v2.14 pure-dashboard swipe-up music page + panel big art
    private MusicFullView musicFullView;
    private boolean fullMusicOpen;  // pure music page target state
    private float fullMusicT;       // 0 closed, 1 open (slide anim)
    private boolean fullDragging;   // follow-finger vertical drag
    private boolean fullDragBaseOpen;
    private boolean pureSwipeArmed; // down in pure lower area
    private boolean downOnArt;      // down on mini-page album art
    private boolean fullButtonTouch; // down on full-page button/seek
    private final NaviBroadcastReceiver naviReceiver =
            new NaviBroadcastReceiver();
    private boolean naviReceiverRegistered;
    private int batteryPct = -1;
    private boolean batteryCharging;
    private long stationarySinceMs;
    private View rainOverlay;
    private String clockStr = "--:--", dateStr = "", gpsStr = "GPS 搜星中";
    private String addressStr = "", weatherStr = "", statusStr = "";
    private TextView recLabel;
    private View stopItem;
    private boolean builtDayTheme;
    private String builtKeyState = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private float displaySpeedKmh;
    private final SpeedFusion.Digit speedDigitStabilizer =
            new SpeedFusion.Digit();
    private int speedDigit;
    private boolean frameRunning;
    private long lastUiMs, lastOverspeedTtsMs;
    private TextToSpeech tts;
    private boolean ttsReady;

    // sensors
    private SensorManager sensorManager;
    private final float[] gravity = new float[3];
    private boolean gravityInit;
    private final float[] rotMatrix = new float[9];
    private final float[] remapped = new float[9];
    private boolean leanSensorReady;
    private float smoothedLean, smoothedPitch;
    private boolean leanSmoothInit;
    private float smoothedG;
    private long lastSensorUiMs;

    // 0-50 timer: 0 off, 1 armed, 2 running
    private int timerState;
    private long timerStartMs;
    private float lastTimerResult;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateBattery(i); }
    };

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            updateClock();
            updateTelemetryViews();
            handler.postDelayed(this, 1000);
        }
    };

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!frameRunning) return;
            // Battery: stationary >30s (not demo) -> ~20fps is plenty.
            if (!demoMode && engine.speedKmh < 1) {
                if (stationarySinceMs == 0) stationarySinceMs = System.currentTimeMillis();
            } else stationarySinceMs = 0;
            boolean throttled = stationarySinceMs != 0
                    && System.currentTimeMillis() - stationarySinceMs > 30000
                    && (frameTimeNanos / 16666666L) % 3 != 0;
            // v2.19 demo fix: sample the demo profile FIRST, before
            // the display smoothing/digit, so every surface (pure
            // dash, cabin, scatter, music pill) shows the simulated
            // speed this frame. Before, feedDash ran first and its
            // demo branch never set dashView.speedDigit, so the pure
            // dashboard digit stayed at the parked 0 all demo long.
            if (demoMode) {
                double tSec = (System.currentTimeMillis() - demoStartMs) / 1000.0;
                float[] d = DashMath.demoAt(tSec);
                demoSpeedKmh = d[0]; demoLeanDeg = d[1];
            }
            // v2.17: lead-predicted speed (GPS lag compensation +
            // between-fix extrapolation), frame-rate-safe smoothing
            // with the sensitivity-chosen tau. Parked target is 0.
            float target = demoMode ? demoSpeedKmh
                    : engine.displaySpeedKmh();
            float diff = target - displaySpeedKmh;
            // v2.18: fused speed is already IMU-smooth; only a
            // light display layer remains (was double-smoothing).
            float tau = Sensitivity.speedTau(Prefs.speedSensitivity(MainActivity.this)) * 0.45f;
            if (target == 0f && displaySpeedKmh < 10f) tau *= 0.55f;
            float k = DashMath.smoothAlpha(1f / 60f, tau);
            displaySpeedKmh += diff * k;
            if (Math.abs(diff) < 0.05f
                    || (target == 0f && displaySpeedKmh < 0.6f))
                displaySpeedKmh = target;
            // demo is a clean simulated source: don't let poor real
            // GPS accuracy widen the digit hysteresis during demo
            speedDigit = speedDigitStabilizer.update(displaySpeedKmh,
                    System.currentTimeMillis(),
                    demoMode ? 5f : engine.accuracyM);
            if (!throttled) feedDash(frameTimeNanos);
            if (demoMode && demoInMap && mapPane != null) {
                double tSec = (System.currentTimeMillis() - demoStartMs) / 1000.0;
                double[] tr = DashMath.demoTrackAt(tSec, demoBaseLat, demoBaseLon);
                mapPane.setDemoLocation(tr[0], tr[1], (float) tr[2], tr[3]);
            }
            updateTrafficCard();
            stepMusicAnim(frameTimeNanos);
            stepLayoutAnim(frameTimeNanos);
            if (mapRoot != null && mapRoot.getVisibility() == View.VISIBLE && mapDash != null) {
                feedMapDash(frameTimeNanos);
                mapDash.invalidate();
                if (scatterView != null
                        && scatterView.getVisibility() == View.VISIBLE) {
                    scatterView.copyFrom(mapDash);
                    scatterView.advance(frameTimeNanos);
                    scatterView.invalidate();
                }
                if (mapPane != null) mapPane.refreshSelfRotation();
            }
            if (pureRoot != null && pureRoot.getVisibility() == View.VISIBLE)
                dashView.invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private float demoSpeedKmh, demoLeanDeg;

    private int styleAccent() {
        int st = Prefs.dashStyle(this);
        return st == DashMath.STYLE_SPEED ? 0xFFFFC400
                : st == DashMath.STYLE_MOON ? 0xFF9FD0FF : 0xFF22E6A8;
    }

    /** Feed the pure dashboard (real telemetry, or demo profile). Demo
     *  never touches Engine/odo/history. */
    private void feedDash(long frameTimeNs) {
        if (dashView == null) return;
        boolean mph = Prefs.useMph(this);
        dashView.style = Prefs.dashStyle(this);
        dashView.mph = mph;
        dashView.maxKmh = Prefs.gaugeMaxKmh(this);
        dashView.batteryPct = batteryPct;
        dashView.charging = batteryCharging;
        dashView.overspeed = !demoMode && engine.speedKmh > Prefs.overspeedKmh(this);
        dashView.demo = demoMode;
        if (demoMode) {
            double tSec = (System.currentTimeMillis() - demoStartMs) / 1000.0;
            float[] d = DashMath.demoAt(tSec);
            demoSpeedKmh = d[0]; demoLeanDeg = d[1];
            dashView.targetSpeedKmh = d[0];
            dashView.speedDigit = speedDigit; // v2.19: was missing -> digit stuck at 0
            dashView.leanDeg = d[1]; dashView.pitchDeg = d[2];
            dashView.leanValid = true;
            dashView.accelOverride = d[3];
            dashView.headingDeg = d[4];
            dashView.gpsReady = true;
            dashView.gpsText = "演示 GPS";
            dashView.altitudeM = 120 + d[0] * 0.4f;
            dashView.gForce = Math.min(1.2f, Math.abs(d[3]) / 28f + Math.abs(d[1]) / 90f);
            dashView.tripM = engine.tripM + tSec * 9.0;
            dashView.avgKmh = 42; dashView.maxSpeedKmh = 70;
            dashView.maxLeanL = 34; dashView.maxLeanR = 34;
        } else {
            dashView.targetSpeedKmh = engine.displaySpeedKmh();
            dashView.speedDigit = speedDigit;
            dashView.leanDeg = engine.leanDeg;
            dashView.pitchDeg = engine.pitchDeg;
            dashView.leanValid = engine.leanValid;
            // fused GPS+IMU accel: effects react to throttle/brake
            // immediately instead of waiting for the speed spring
            dashView.accelOverride = engine.accelKmhS();
            dashView.headingDeg = engine.headingDeg >= 0
                    ? engine.headingDeg : compassDeg;
            dashView.gpsReady = engine.lastLoc != null;
            dashView.gpsText = gpsStr;
            dashView.altitudeM = (float) engine.altitudeM;
            dashView.gForce = engine.gForce;
            dashView.tripM = DashMath.displayTripM(engine.tripM, engine.odoM);
            dashView.avgKmh = engine.avgMovingKmh();
            dashView.maxSpeedKmh = engine.maxSpeedKmh;
            dashView.maxLeanL = engine.maxLeanL;
            dashView.maxLeanR = engine.maxLeanR;
        }
        dashView.particleLevel = Prefs.particleLevel(this);
        dashView.speedSens = Prefs.speedSensitivity(this);
        dashView.fxSens = Prefs.fxSensitivity(this);
        dashView.spaceBg = Prefs.spaceBg(this);
        dashView.asteroidBelt = Prefs.asteroidBelt(this);
        dashView.meteors = Prefs.meteors(this);
        dashView.tunnelRings = Prefs.tunnelRings(this);
        dashView.odoM = Math.max(engine.odoM, engine.tripM);
        dashView.clockText = clockStr;
        dashView.recState = engine.recState;
        dashView.recText = engine.recState == 0 ? ""
                : (engine.recState == 1 ? (engine.autoPaused ? "自动暂停 " : "记录中 ")
                        : "已暂停 ")
                        + Util.fmtKm(engine.rideDistanceM()) + " · "
                        + Util.fmtDuration(engine.rideElapsedMs());
        dashView.advance(frameTimeNs);
    }

    /** Feed the map-page glass cabin (embedded data over full-screen map). */
    private void feedMapDash(long frameNs) {
        mapDash.style = Prefs.dashStyle(this);
        mapDash.mph = Prefs.useMph(this);
        mapDash.maxKmh = Prefs.gaugeMaxKmh(this);
        mapDash.speedKmh = displaySpeedKmh;
        mapDash.speedDigit = speedDigit;
        mapDash.fxSens = Prefs.fxSensitivity(this);
        mapDash.accelKmhS = engine.accelKmhS();
        if (demoMode && demoInMap) {
            // v2.5 map-page demo drives the cabin; real stats untouched
            double tSec = (System.currentTimeMillis() - demoStartMs) / 1000.0;
            float[] d = DashMath.demoAt(tSec);
            demoSpeedKmh = d[0]; demoLeanDeg = d[1];
            mapDash.accelKmhS = d[3];
            mapDash.gpsReady = true;
            mapDash.overspeed = false;
            mapDash.leanDeg = d[1];
            mapDash.leanValid = true;
            mapDash.headingDeg = d[4];
            mapDash.altitudeM = 120 + d[0] * 0.4f;
            mapDash.gForce = Math.min(1.2f,
                    Math.abs(d[3]) / 28f + Math.abs(d[1]) / 90f);
            mapDash.maxG = 0.9f;
            mapDash.maxLeanL = 34; mapDash.maxLeanR = 34;
            mapDash.tripM = engine.tripM + tSec * 9.0;
            mapDash.odoM = Math.max(engine.odoM, mapDash.tripM);
            mapDash.avgKmh = 42;
            mapDash.maxSpeedKmh = 72;
        } else {
            mapDash.gpsReady = engine.lastLoc != null;
            mapDash.overspeed = engine.speedKmh > Prefs.overspeedKmh(this);
            mapDash.leanDeg = engine.leanDeg;
            mapDash.leanValid = engine.leanValid;
            mapDash.headingDeg = engine.headingDeg >= 0
                    ? engine.headingDeg : compassDeg;
            mapDash.altitudeM = (float) engine.altitudeM;
            mapDash.gForce = engine.gForce;
            mapDash.maxG = engine.maxG;
            mapDash.maxLeanL = engine.maxLeanL;
            mapDash.maxLeanR = engine.maxLeanR;
            mapDash.tripM = DashMath.displayTripM(engine.tripM, engine.odoM);
            mapDash.odoM = Math.max(engine.odoM, engine.tripM);
            mapDash.avgKmh = engine.avgMovingKmh();
            mapDash.maxSpeedKmh = engine.maxSpeedKmh;
        }
        mapDash.elapsedMs = engine.recState != 0 ? engine.rideElapsedMs()
                : System.currentTimeMillis() - engine.sessionStartMs;
        mapDash.movingMs = engine.movingMs;
        mapDash.batteryPct = batteryPct;
        mapDash.charging = batteryCharging;
        mapDash.clockText = clockStr;
        mapDash.dateText = dateStr;
        mapDash.gpsText = demoMode && demoInMap ? "演示 GPS" : gpsStr;
        mapDash.addressText = addressStr;
        mapDash.weatherText = weatherStr;
        mapDash.statusText = statusStr;
        mapDash.recState = engine.recState;
        mapDash.spaceBg = Prefs.spaceBg(this);
        mapDash.asteroidBelt = Prefs.asteroidBelt(this);
        mapDash.tunnelRings = Prefs.tunnelRings(this);
        mapDash.advance(frameNs);
    }

    private void startDemo() {
        if (demoMode) return;
        drawer.close();
        refreshDrawer(true);
        closeFullMusic();
        fullMusicT = 0f;
        if (musicView != null) musicView.bigArt = false;
        // v2.8: demo respects the current interface — minimal tier
        // demos in the minimal interface (speed disc + arc, or just
        // the cabin), full stays full, hidden lifts to minimal.
        // Exiting restores the exact pre-demo tier/layout/mode.
        preDemoLayout = layoutState.layout();
        preDemoDashMode = Prefs.dashMode(this);
        preDemoMenuVisible = menuVisible;
        layoutState.beginDemo();
        demoMode = true;
        demoStartMs = System.currentTimeMillis();
        // v2.19: clean demo launch from 0, digit follows demo curve
        demoSpeedKmh = 0f; demoLeanDeg = 0f;
        displaySpeedKmh = 0f;
        speedDigitStabilizer.reset();
        speedDigit = 0;
        // v2.5: demo runs on whichever page you start it from. On the
        // map page the cabin + self marker + camera follow a simulated
        // track; on the pure page it behaves as before.
        demoInMap = Prefs.dashMode(this) == 0;
        if (engine.lastLoc != null) {
            demoBaseLat = engine.lastLoc.getLatitude();
            demoBaseLon = engine.lastLoc.getLongitude();
        } else {
            demoBaseLat = 38.0428; demoBaseLon = 114.5149;
        }
        if (demoBanner != null) {
            demoBanner.setText("演示中 · 点任意处退出");
            demoBanner.setVisibility(View.VISIBLE);
        }
        // dock follows the tier: full keeps it, minimal/hidden-lifted
        // keeps it away (double-tap peek is a riding entry, not demo)
        dockTransientUntilMs = 0;
        handler.removeCallbacks(pendingBlankCycle);
        lastBlankTapMs = 0;
        if (demoInMap && layoutState.isFull()) menuVisible = true;
        applyMapLayout(true);
        refreshDockVisibility(true);
        updateRecButtons();
        Toast.makeText(this, demoInMap
                        ? "地图演示：模拟加速/轻刹/重刹，标识沿轨迹移动，轻点退出"
                        : "演示模式：模拟加速/压弯/制动，轻点画面任意处退出",
                Toast.LENGTH_LONG).show();
    }

    private void stopDemo() {
        if (!demoMode) return;
        demoMode = false;
        // v2.19: snap straight back to the real (parked = 0) speed,
        // no demo residue rate-limiting down on any surface
        demoSpeedKmh = 0f; demoLeanDeg = 0f;
        displaySpeedKmh = engine.displaySpeedKmh();
        speedDigitStabilizer.reset();
        speedDigit = Math.round(displaySpeedKmh);
        if (demoInMap && mapPane != null) mapPane.clearDemo();
        demoInMap = false;
        if (demoBanner != null) demoBanner.setVisibility(View.GONE);
        // back to the exact pre-demo tier/layout/mode — no forced
        // dock transient, no tier jump (v2.8)
        layoutState.endDemo();
        menuVisible = preDemoMenuVisible;
        dockTransientUntilMs = 0;
        if (Prefs.dashMode(this) != preDemoDashMode)
            applyDashMode(preDemoDashMode, false);
        applyMapLayout(true);
        refreshDockVisibility(true);
        updateRecButtons();
        Toast.makeText(this, "已退出演示", Toast.LENGTH_SHORT).show();
    }

    /** Blank-tap tier cycle 全显 -> 精简 -> 全隐 with its toast. */
    private void cycleTier() {
        int tier = layoutState.tapBlank();
        dockTransientUntilMs = 0;
        handler.removeCallbacks(autoHideMenu);
        if (tier == MapLayoutState.TIER_FULL) menuVisible = true;
        Toast.makeText(this,
                tier == MapLayoutState.TIER_FULL
                        ? "全显：全部模块"
                        : tier == MapLayoutState.TIER_MINIMAL
                        ? (layoutState.isScatter()
                                ? "精简：只留速度盘+竖弧数据 · 双击出菜单 · 长按速度盘演示"
                                : "精简：只留仪表舱 · 双击出菜单 · 长按仪表舱演示")
                        : "全隐：只剩地图 · 点任意处恢复",
                Toast.LENGTH_SHORT).show();
        applyMapLayout(true);
    }

    /** Traffic-light card: visible ONLY with fresh real data. */
    private void updateTrafficCard() {
        if (trafficView == null) return;
        int[] cur = Prefs.trafficLight(this)
                && !(Prefs.dashMode(this) == 0 && layoutState.isHidden())
                ? TrafficLight.current(System.currentTimeMillis()) : null;
        if (cur == null) {
            if (trafficView.getVisibility() != View.GONE)
                trafficView.setVisibility(View.GONE);
        } else {
            trafficView.setData(cur[0], cur[1]);
            if (trafficView.getVisibility() != View.VISIBLE)
                trafficView.setVisibility(View.VISIBLE);
        }
    }

    // ================= v2.11 music mini-page =================
    /** Slide the music page in/out (~320 ms) and feed it + the
     *  top-centre speed pill every frame while visible. */
    private void stepMusicAnim(long frameNs) {
        stepFullMusicAnim(frameNs);
        if (musicView == null) return;
        float target = layoutState.musicOpen()
                && Prefs.dashMode(this) == 0 && !layoutState.isHidden()
                ? 1f : 0f;
        if (!pageDragging && musicT != target) {
            float dt = lastFrameNs == 0 ? 0.016f
                    : DashMath.clamp((frameNs - lastFrameNs) / 1e9f,
                            0.001f, 0.05f);
            float step = dt / 0.32f;
            musicT = target > musicT
                    ? Math.min(target, musicT + step)
                    : Math.max(target, musicT - step);
            syncMusicVisibility();
            updateLayoutMetrics();
            if (musicT == target) applyMapLayout(false);
        }
        if (musicT > 0.01f) {
            feedMusic(frameNs);
            musicView.invalidate();
            if (speedPill != null) speedPill.invalidate();
        }
    }

    /** Music page open / dragging / animating: secondary modules
     *  (chips, follow, zoom, dock, capsules) stay hidden. */
    private boolean musicChromeHidden() {
        return MusicState.secondaryHiddenForMusic(
                layoutState.musicOpen(), pageDragging, musicT);
    }

    private void syncMusicVisibility() {
        boolean show = musicT > 0.01f && Prefs.dashMode(this) == 0
                && !layoutState.isHidden();
        if (musicView != null) {
            musicView.setVisibility(show ? View.VISIBLE : View.GONE);
            // follow the finger 1:1 while dragging; the settle
            // animation eases musicT itself, so no extra easing
            int w = musicView.getWidth() > 0 ? musicView.getWidth()
                    : Ui.dp(this, 320);
            musicView.setAlpha(0.25f + 0.75f * musicT);
            musicView.setTranslationX((1f - musicT) * (w + Ui.dp(this, 16)));
            if (show) musicView.bringToFront();
        }
        if (speedPill != null) {
            speedPill.setVisibility(show ? View.VISIBLE : View.GONE);
            speedPill.setAlpha(musicT);
            speedPill.setTranslationY(-Ui.dp(this, 18) * (1f - musicT));
            if (show) speedPill.bringToFront();
        }
        if (scatterView != null)
            scatterView.musicOpen = musicChromeHidden();
        syncLayoutVisibility();
    }

    private void feedMusic(long frameNs) {
        if (musicController == null || musicView == null) return;
        musicView.accent = styleAccent();
        musicView.fxSens = Prefs.fxSensitivity(this);
        if (musicFullView != null)
            musicFullView.fxSens = Prefs.fxSensitivity(this);
        musicView.accessGranted = musicController.accessGranted;
        musicView.hasSession = musicController.hasSession;
        musicView.title = musicController.title;
        musicView.artist = musicController.artist;
        musicView.appLabel = musicController.appLabel;
        musicView.lyric = musicController.lyric;
        musicView.art = musicController.art;
        musicView.playing = musicController.playing;
        musicView.durationMs = musicController.durationMs;
        musicView.positionMs = musicController.positionMs();
        musicView.lyricLines = musicController.lyricLines;
        musicView.lyricTimes = musicController.lyricTimes;
        musicView.canSeek = musicController.canSeek;
        musicView.waveColorTarget = musicController.waveColor;
        musicView.advance(frameNs);
        if (speedPill != null) {
            speedPill.speedKmh = displaySpeedKmh;
            speedPill.speedDigit = speedDigit;
            speedPill.mph = Prefs.useMph(this);
            speedPill.overspeed = !demoMode
                    && engine.speedKmh > Prefs.overspeedKmh(this);
            speedPill.accent = styleAccent();
        }
    }

    private void openMusicPage() {
        if (!layoutState.swipeLeftMusic()) return;
        if (musicController != null) {
            musicController.start();
            musicController.refresh();
        }
        handler.removeCallbacks(pendingBlankCycle);
        lastBlankTapMs = 0;
        if (menuHint != null) menuHint.setVisibility(View.GONE);
        syncMusicVisibility();
        applyMapLayout(false);
        updateLayoutMetrics();
        updateTrafficCard();
    }

    private void closeMusicPage() {
        if (!layoutState.swipeRightMusic()) return;
        if (musicView != null) musicView.bigArt = false;
        syncMusicVisibility();
        applyMapLayout(false);
        updateLayoutMetrics();
        updateTrafficCard();
    }

    // ===== v2.14 pure-dashboard swipe-up music page =====
    private void stepFullMusicAnim(long frameNs) {
        if (musicFullView == null) return;
        float target = fullMusicOpen && Prefs.dashMode(this) == 1
                ? 1f : 0f;
        if (!fullDragging && fullMusicT != target) {
            float dt = lastFrameNs == 0 ? 0.016f
                    : DashMath.clamp((frameNs - lastFrameNs) / 1e9f,
                            0.001f, 0.05f);
            float step = dt / 0.34f;
            fullMusicT = target > fullMusicT
                    ? Math.min(target, fullMusicT + step)
                    : Math.max(target, fullMusicT - step);
        }
        boolean show = fullMusicT > 0.01f
                && Prefs.dashMode(this) == 1;
        musicFullView.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            int h = musicFullView.getHeight() > 0
                    ? musicFullView.getHeight()
                    : getResources().getDisplayMetrics().heightPixels;
            musicFullView.setTranslationY((1f - fullMusicT) * h);
            musicFullView.setAlpha(1f); // v2.22 opaque, slide only
            musicFullView.bringToFront();
            feedFullMusic(frameNs);
            musicFullView.invalidate();
        }
    }

    private void feedFullMusic(long frameNs) {
        if (musicController == null || musicFullView == null) return;
        musicFullView.accent = styleAccent();
        musicFullView.accessGranted = musicController.accessGranted;
        musicFullView.hasSession = musicController.hasSession;
        musicFullView.title = musicController.title;
        musicFullView.artist = musicController.artist;
        musicFullView.appLabel = musicController.appLabel;
        musicFullView.lyric = musicController.lyric;
        musicFullView.lyricLines = musicController.lyricLines;
        musicFullView.lyricTimes = musicController.lyricTimes;
        musicFullView.art = musicController.art;
        musicFullView.playing = musicController.playing;
        musicFullView.canSeek = musicController.canSeek;
        musicFullView.durationMs = musicController.durationMs;
        musicFullView.positionMs = musicController.positionMs();
        musicFullView.waveColorTarget = musicController.waveColor;
        musicFullView.wavePerimeter = Prefs.musicWavePerimeter(this);
        musicFullView.speedKmh = displaySpeedKmh;
        musicFullView.speedDigit = speedDigit;
        musicFullView.mph = Prefs.useMph(this);
        musicFullView.advance(frameNs);
    }

    private void openFullMusic() {
        if (fullMusicOpen) return;
        drawer.close();
        refreshDrawer(true);
        fullMusicOpen = true;
        if (musicController != null) {
            musicController.start();
            musicController.refresh();
        }
        if (menuHint != null) menuHint.setVisibility(View.GONE);
        stepFullMusicAnim(System.nanoTime());
    }

    private void closeFullMusic() {
        fullMusicOpen = false;
        stepFullMusicAnim(System.nanoTime());
    }

    private void openNotificationAccessSettings() {
        try {
            startActivity(new Intent(
                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        } catch (Throwable t) {
            Toast.makeText(this,
                    "无法打开系统设置，请手动到「设置 → 通知使用权」开启",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 0 = map split, 1 = pure dashboard. Persists and pauses map. */
    private void applyDashMode(int mode, boolean persist) {
        mode = DashMath.clampMode(mode);
        if (persist) {
            Prefs.setDashMode(this, mode);
            // v2.10: page switch re-anchors GPS so the jump across
            // the switch never counts as speed/distance
            if (engine != null) engine.reanchor();
        }
        boolean pure = mode == 1;
        if (pure) {
            layoutState.closeMusic();
            if (musicView != null) musicView.bigArt = false;
        } else if (fullMusicOpen) {
            closeFullMusic();
            fullMusicT = 0f;
        }
        syncMusicVisibility();
        if (pureRoot != null) pureRoot.setVisibility(pure ? View.VISIBLE : View.GONE);
        if (mapRoot != null) mapRoot.setVisibility(pure ? View.GONE : View.VISIBLE);
        refreshDockVisibility(false);
        if (mapPane != null) {
            if (pure && mapResumed) { mapPane.onPause(); mapResumed = false; }
            else if (!pure && !mapResumed && frameRunning) {
                mapPane.onResume(); mapResumed = true;
            }
        }
        refreshDrawer(false);
        updateStyleChips();
        if (!pure && persist && !layoutState.isFull()
                && !layoutState.isHidden()) {
            dockTransientUntilMs = System.currentTimeMillis() + 3200;
            refreshDockVisibility(true);
            scheduleAutoHide(3200);
        }
    }

    /** v2.22 drawer style chips: direct pick, highlight follows. */
    private void setStyle(int style) {
        int next = DashMath.clampStyle(style);
        Prefs.setDashStyle(this, next);
        updateStyleChips();
        Toast.makeText(this, DashMath.STYLE_NAMES[next] + "风格："
                + DashMath.STYLE_SUBS[next], Toast.LENGTH_SHORT).show();
    }

    private void updateStyleChips() {
        int sel = Prefs.dashStyle(this);
        int[] accents = {0xFF9FD0FF, 0xFFFFC400, 0xFF22E6A8};
        for (int i = 0; i < styleChips.length; i++) {
            if (styleChips[i] == null) continue;
            styleChips[i].setBackground(i == sel
                    ? Ui.glassAccent(this, 14, accents[i])
                    : Ui.glass(this, 14));
        }
    }

    // ================= lifecycle =================
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        engine = Engine.get(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersive();
        buildUi(savedInstanceState);
        initTts();
        if (!Prefs.privacyAsked(this)) {
            showPrivacyDialog();
        } else {
            App.applyGaodePrivacyAndKey(this);
            requestPermissionsIfNeeded();
            maybeShowCrashDialog();
        }
    }

    private void maybeShowCrashDialog() {
        try {
            if (!Diag.hasUnseenCrash(this)) return;
            Diag.markCrashSeen(this);
            new GlassDialog(this).title("上次运行异常退出")
                    .message("已保存崩溃日志，可在「更多 → 诊断日志」查看并复制发给开发者排查。")
                    .positive("查看诊断", () ->
                            startActivity(new Intent(this, DiagActivity.class)))
                    .negative("知道了", null)
                    .show();
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Rebuild if theme/key/consent changed in Settings.
        boolean day = Ui.resolveAndApply(this);
        String keyState = mapStateKey();
        if (day != builtDayTheme || !keyState.equals(builtKeyState)) {
            recreate();
            return;
        }
        if (mapPane != null) mapPane.applyTileSourceIfChanged();
        applyImmersive();
        applyBrightness();
        float hud = Prefs.hudMirror(this) ? -1f : 1f;
        if (mapRoot != null) mapRoot.setScaleX(hud);
        if (pureRoot != null) pureRoot.setScaleX(hud);
        if (!Prefs.tapMenu(this)) setMenuVisible(true, false);
        else if (menuVisible) scheduleAutoHide(4500);
        drawer.setPinned(!Prefs.tapMenu(this), System.currentTimeMillis());
        refreshDockVisibility(false);
        refreshDrawer(false);
        scheduleDrawerAutoHide();
        engine.addListener(this);
        engine.startGps();
        frameRunning = true;
        applyDashMode(Prefs.dashMode(this), false);
        // v2.6/v2.7: pick up scatter switch + long-press module hides
        // from Settings (turning scatter off while scattered collects
        // back to the cabin; restoring modules takes effect here)
        layoutState.setScatterEnabled(Prefs.scatterTap(this));
        layoutState.setMusicEnabled(Prefs.musicPage(this));
        layoutState.deserializeHidden(Prefs.hiddenModules(this));
        if (musicController != null) musicController.start();
        // entering the map page (launch / back from Settings): dock
        // shows briefly in the minimal tier, then collapses
        if (Prefs.dashMode(this) == 0 && layoutState.isMinimal()) {
            dockTransientUntilMs = System.currentTimeMillis() + 3200;
            scheduleAutoHide(3200);
        }
        applyMapLayout(true);
        // v2.8 one-time minimal-tier gesture hint (never nagged)
        if (Prefs.dashMode(this) == 0 && layoutState.isMinimal()
                && !Prefs.minimalHintShown(this)) {
            Prefs.setMinimalHintShown(this);
            Toast.makeText(this,
                    "点空白切换显隐 · 双击出菜单 · 长按速度盘/仪表舱演示",
                    Toast.LENGTH_LONG).show();
        }
        if (Prefs.dashMode(this) == 0 && !mapResumed) {
            mapPane.onResume(); mapResumed = true;
        }
        registerSensors();
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        try {
            IntentFilter naviFilter =
                    new IntentFilter(NaviBroadcastReceiver.ACTION);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(naviReceiver, naviFilter,
                        Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(naviReceiver, naviFilter);
            }
            naviReceiverRegistered = true;
        } catch (Throwable ignored) {}
        Choreographer.getInstance().postFrameCallback(frameCallback);
        handler.post(clockTick);
        updateTelemetryViews();
        updateRecButtons();
    }

    @Override
    protected void onPause() {
        super.onPause();
        frameRunning = false;
        if (musicController != null) musicController.stop();
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(autoHideMenu);
        engine.removeListener(this);
        if (mapResumed) { mapPane.onPause(); mapResumed = false; }
        unregisterSensors();
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
        if (naviReceiverRegistered) {
            try { unregisterReceiver(naviReceiver); } catch (Exception ignored) {}
            naviReceiverRegistered = false;
        }
        if (engine.recState == 0) engine.stopGpsIfIdle();
    }

    @Override
    protected void onDestroy() {
        mapPane.onDestroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    @Override public void onLowMemory() { super.onLowMemory(); mapPane.onLowMemory(); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); mapPane.onSaveInstanceState(b); }

    private String mapStateKey() {
        // tileSource deliberately excluded: auto-failover changes it while
        // riding, and recreating the whole page on return felt like a
        // crash/restart (v1.1 audit). Source changes apply in onResume.
        return Prefs.amapKey(this) + "|" + Prefs.privacyConsent(this)
                + "|" + Prefs.mapSourceMode(this);
    }

    private void applyImmersive() {
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void applyBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = Prefs.brightnessBoost(this) ? 1.0f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    // ================= UI construction =================
    private void buildUi(Bundle savedInstanceState) {
        builtDayTheme = Ui.resolveAndApply(this);
        builtKeyState = mapStateKey();

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Ui.BG);
        // v2.2: do NOT pad the whole root by safe insets (that left
        // black letterbox bars top/left on the user's phone). Content
        // fills the screen; insets only offset key controls (docks,
        // cabin, map chips) via updateLayoutMetrics().
        mapRoot = new FrameLayout(this);
        rootFrame.addView(mapRoot, new FrameLayout.LayoutParams(-1, -1));

        buildPureRoot();
        rootFrame.addView(pureRoot, new FrameLayout.LayoutParams(-1, -1));
        buildMenuChrome();

        // Full-screen map + right glass instrument cabin (embedded data,
        // same language as the pure dashboard). Map centre/controls are
        // offset into the visible area left of the cabin.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int cabinW = (int) Math.min(dm.widthPixels * 0.44f, dm.heightPixels * 0.97f);
        int cabinInset = cabinW + Ui.dp(this, 22);
        cabinInsetPx = cabinInset;
        float visibleFrac = 1f - cabinInset / (float) Math.max(1, dm.widthPixels);
        mapPane = new MapPane(this, this, cabinInset, visibleFrac);
        mapPane.onCreate(savedInstanceState);
        mapRoot.addView(mapPane.getView(), new FrameLayout.LayoutParams(-1, -1));

        cabinFrame = new FrameLayout(this);
        cabinFrame.setBackground(Ui.glass(this, 24));
        // v2.12: cabin consumes its own touches (never the map)
        cabinFrame.setClickable(true);
        cabinFrame.setFocusable(false);
        if (Build.VERSION.SDK_INT >= 21) cabinFrame.setElevation(Ui.dp(this, 8));
        mapDash = new MapDashView(this);
        cabinFrame.addView(mapDash, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams cabinLp = new FrameLayout.LayoutParams(cabinW, -1);
        cabinLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        cabinLp.setMargins(0, Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        mapRoot.addView(cabinFrame, cabinLp);

        // v2.6 scattered edge-HUD overlay (above map + cabin, below dock)
        layoutState.setScatterEnabled(Prefs.scatterTap(this));
        layoutState.deserializeHidden(Prefs.hiddenModules(this));
        scatterView = new ScatterDashView(this);
        mapRoot.addView(scatterView, new FrameLayout.LayoutParams(-1, -1));

        // v2.11 music mini-page: slides over the cabin slot (cabin
        // layout) / right arc slot (scatter layout), below the dock
        layoutState.setMusicEnabled(Prefs.musicPage(this));
        musicController = new MusicController(this);
        musicController.setListener(() -> {
            if (musicView != null && musicT > 0.01f)
                musicView.invalidate();
        });
        musicView = new MusicView(this);
        musicView.setVisibility(View.GONE);
        // v2.12 root cause of "music page hidden behind the cabin":
        // cabinFrame has 8dp elevation, musicView had none, so the
        // cabin drew ABOVE the later-added music page. Music page
        // is the top layer now (dock 10dp stays below it too).
        if (Build.VERSION.SDK_INT >= 21)
            musicView.setElevation(Ui.dp(this, 24));
        musicView.actions = new MusicView.Actions() {
            @Override public void onPrev() { musicController.previous(); }
            @Override public void onPlayPause() { musicController.playPause(); }
            @Override public void onNext() { musicController.next(); }
            @Override public void onVolume(int dir) { musicController.volume(dir); }
            @Override public void onGrantAccess() {
                try {
                    startActivity(new Intent(
                            "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this,
                            "无法打开系统设置，请手动到「设置 → 通知使用权」开启",
                            Toast.LENGTH_LONG).show();
                }
            }
        };
        FrameLayout.LayoutParams musicLp =
                new FrameLayout.LayoutParams(cabinW, -1);
        musicLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        musicLp.setMargins(0, Ui.dp(this, 10), Ui.dp(this, 10),
                Ui.dp(this, 10));
        mapRoot.addView(musicView, musicLp);

        addressStr = Prefs.useGaode(this) ? "定位中…"
                : Prefs.useFallback(this) ? "备用地图 · 地址需高德 Key"
                : "地址/天气需高德 Key（设置里填写）";
        weatherStr = Prefs.useGaode(this) ? "天气 --" : "天气需高德 Key";

        // Floating dock menu (tap-to-reveal): overlays the bottom, auto-
        // hides, so map + cabin stay fully visible while riding.
        mapDock = buildDock();
        View recItem = dockItem(Icons.ROUTE, "开始记录", true, v -> onRecButton());
        recLabel = (TextView) recItem.getTag();
        stopItem = dockItem(Icons.TIMER, "结束", false, v -> onStopButton());
        View[] items = {recItem, stopItem,
                dockItem(Icons.PIN, "周边", false, v -> showPoiMenu()),
                dockItem(Icons.HISTORY, "历史", false,
                        v -> safeStart(new Intent(this, HistoryActivity.class))),
                dockItem(Icons.GAUGE, "纯仪表", false, v -> applyDashMode(1, true)),
                dockItem(Icons.GEAR, "设置", false, v -> openSettings()),
                dockItem(Icons.LAYERS, "更多", false,
                        v -> safeStartForResult(new Intent(this, MoreActivity.class), 43))};
        float[] weights = {1.35f, 0.85f, 0.85f, 0.85f, 0.95f, 0.85f, 0.85f};
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = Ui.weight(weights[i], Ui.dp(this, 56));
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            mapDock.addView(items[i], lp);
        }
        mapRoot.addView(mapDock, dockLayoutParams(true));

        // v2.5 overlays: traffic-light card (real data only) + demo
        // banner, above both pages, positioned in updateLayoutMetrics
        trafficView = new TrafficLightView(this);
        if (Build.VERSION.SDK_INT >= 21)
            trafficView.setElevation(Ui.dp(this, 20));
        FrameLayout.LayoutParams tlLp = new FrameLayout.LayoutParams(-2, -2);
        tlLp.gravity = Gravity.TOP | Gravity.START;
        rootFrame.addView(trafficView, tlLp);
        // v2.8: small translucent capsule, not a solid banner —
        // it must not cover the follow/clock capsules (screenshot)
        demoBanner = Ui.text(this, "演示中 · 点任意处退出", 12f,
                Ui.ACCENT, true);
        demoBanner.setBackground(Ui.rounded(
                Ui.day ? 0xB3FFFFFF : 0x990A1424, Ui.ACCENT, 14, this));
        demoBanner.setPadding(Ui.dp(this, 12), Ui.dp(this, 5),
                Ui.dp(this, 12), Ui.dp(this, 5));
        demoBanner.setGravity(Gravity.CENTER);
        demoBanner.setVisibility(View.GONE);
        demoBanner.setClickable(true);
        demoBanner.setOnClickListener(v -> stopDemo());
        FrameLayout.LayoutParams dbLp = new FrameLayout.LayoutParams(-2, -2);
        dbLp.gravity = Gravity.TOP | Gravity.START;
        rootFrame.addView(demoBanner, dbLp);

        // v2.11 small top-centre speed capsule (music page open)
        speedPill = new SpeedPillView(this);
        speedPill.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 21)
            speedPill.setElevation(Ui.dp(this, 24));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 168), Ui.dp(this, 52));
        pillLp.gravity = Gravity.TOP | Gravity.START;
        rootFrame.addView(speedPill, pillLp);

        // v2.14 pure-dashboard swipe-up music page (top layer)
        musicFullView = new MusicFullView(this);
        musicFullView.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 21)
            musicFullView.setElevation(Ui.dp(this, 30));
        musicFullView.actions = new MusicFullView.Actions() {
            @Override public void onPrev() { musicController.previous(); }
            @Override public void onPlayPause() { musicController.playPause(); }
            @Override public void onNext() { musicController.next(); }
            @Override public void onVolume(int dir) { musicController.volume(dir); }
            @Override public void onGrantAccess() {
                openNotificationAccessSettings();
            }
            @Override public void onSeek(long posMs) {
                musicController.seekTo(posMs);
            }
            @Override public void onClose() { closeFullMusic(); }
        };
        rootFrame.addView(musicFullView,
                new FrameLayout.LayoutParams(-1, -1));

        setContentView(rootFrame);
        installSafeInsets();
        rootFrame.addOnLayoutChangeListener((v, l, t, r, b,
                ol, ot, orr, ob) -> updateLayoutMetrics());
        rootFrame.post(this::updateLayoutMetrics);
        applyDashMode(Prefs.dashMode(this), false);
        // Menu shows briefly on launch so it is discoverable, then fades
        // to full-screen immersion (unless tap-to-reveal is switched off).
        menuVisible = true;
        // v2.7: map page starts in the minimal tier; dock shows
        // briefly for discoverability, then collapses. v2.22: the
        // pure page drawer likewise slides in once, then retracts.
        dockTransientUntilMs = System.currentTimeMillis() + 3200;
        drawer.setPinned(!Prefs.tapMenu(this), System.currentTimeMillis());
        if (Prefs.dashMode(this) == 1)
            drawer.open(System.currentTimeMillis());
        refreshDockVisibility(false);
        refreshDrawer(true);
        scheduleDrawerAutoHide();
        if (Prefs.tapMenu(this)) {
            scheduleAutoHide(3200);
            if (Prefs.menuHintShown(this) < 3) {
                Prefs.bumpMenuHintShown(this);
                showMenuHint();
            }
        }
    }

    private LinearLayout buildDock() {
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setBackground(Ui.glass(this, 22));
        dock.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        if (Build.VERSION.SDK_INT >= 21) dock.setElevation(Ui.dp(this, 10));
        return dock;
    }

    /** Dock entry: icon over short label, always fully visible. */
    private LinearLayout dockItem(int icon, String label, boolean accent,
                                  View.OnClickListener click) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(Ui.dp(this, 1), Ui.dp(this, 4), Ui.dp(this, 1), Ui.dp(this, 4));
        item.setMinimumWidth(0);
        if (accent) {
            android.graphics.drawable.GradientDrawable d =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{Ui.lighten(Ui.ACCENT, 0.18f), Ui.ACCENT});
            d.setCornerRadius(Ui.dp(this, 16));
            item.setBackground(Ui.pressable(this, 16, d));
        } else {
            item.setBackground(Ui.pressable(this, 16, Ui.glass(this, 16)));
        }
        Icons.IconView iv = new Icons.IconView(this, icon,
                accent ? 0xFF0B3D2A : Ui.chipColor(icon * 7 + label.length()));
        item.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        TextView tv = Ui.text(this, label, 13f,
                accent ? 0xFF06231A : Ui.BTN_TEXT, true);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setMinWidth(0);
        if (Build.VERSION.SDK_INT >= 26)
            tv.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = Ui.dp(this, 2);
        item.addView(tv, tlp);
        item.setTag(tv);
        item.setClickable(true);
        item.setOnClickListener(click);
        return item;
    }

    private int cabinInsetPx;

    /** Map dock stays over the map area only, so it never covers the
     *  instrument cabin's bottom data line; pure dock is full width. */
    private FrameLayout.LayoutParams dockLayoutParams(boolean mapMode) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        int right = mapMode && cabinInsetPx > 0
                ? cabinInsetPx : safeR + Ui.dp(this, 16);
        lp.setMargins(safeL + Ui.dp(this, 18), 0, right,
                safeB + Ui.dp(this, 10));
        return lp;
    }

    /** Record cutout/system insets without padding the whole root:
     *  background/map/dashboard fill the screen, only controls offset. */
    private void installSafeInsets() {
        rootFrame.setOnApplyWindowInsetsListener((view, insets) -> {
            int sl = insets.getSystemWindowInsetLeft();
            int st = insets.getSystemWindowInsetTop();
            int sr = insets.getSystemWindowInsetRight();
            int sb = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                sl = Math.max(sl, insets.getDisplayCutout().getSafeInsetLeft());
                st = Math.max(st, insets.getDisplayCutout().getSafeInsetTop());
                sr = Math.max(sr, insets.getDisplayCutout().getSafeInsetRight());
                sb = Math.max(sb, insets.getDisplayCutout().getSafeInsetBottom());
            }
            safeL = sl; safeT = st; safeR = sr; safeB = sb;
            rootFrame.post(this::updateLayoutMetrics);
            return insets;
        });
        rootFrame.requestApplyInsets();
    }

    /** Recompute cabin/dock/map-control geometry from the ACTUAL root
     *  size + safe insets (not display metrics), so the map dock is
     *  always fully inside the visible map area and never truncated. */
    private void updateLayoutMetrics() {
        if (rootFrame == null) return;
        int w = rootFrame.getWidth(), h = rootFrame.getHeight();
        if (w <= 0 || h <= 0) return;
        int aw = Math.max(320, w - safeL - safeR);
        int ah = Math.max(240, h - safeT - safeB);
        int cabinW = (int) Math.min(aw * 0.44f, ah * 0.97f);
        // v2.6: right inset interpolates cabin -> scattered. Cabin:
        // map centre = centre of the visible area left of the cabin.
        // Scattered: inset collapses, map centre = screen centre.
        int cabinInsetFull = safeR + Ui.dp(this, 10) + cabinW + Ui.dp(this, 12);
        int scatterInset = safeR + Ui.dp(this, 16);
        cabinInsetPx = Math.round(cabinInsetFull
                + (scatterInset - cabinInsetFull) * layoutT);
        if (scatterView != null) {
            scatterView.safeL = safeL; scatterView.safeR = safeR;
            scatterView.safeT = safeT; scatterView.safeB = safeB;
            scatterView.dockReservePx = safeB + Ui.dp(this, 92);
            scatterView.cabinCx = w - safeR - Ui.dp(this, 10) - cabinW / 2f;
            scatterView.density = getResources().getDisplayMetrics().density;
            scatterView.cabinW = cabinW;
            scatterView.gaodeMap = mapPane == null || mapPane.mapActive;
        }
        if (cabinFrame != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) cabinFrame.getLayoutParams();
            lp.width = cabinW;
            lp.setMargins(0, safeT + Ui.dp(this, 10),
                    safeR + Ui.dp(this, 10), safeB + Ui.dp(this, 10));
            cabinFrame.setLayoutParams(lp);
        }
        if (musicView != null) {
            // cabin layout: exactly the cabin slot; scatter layout:
            // a panel over the right arc slot, disc stays visible
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) musicView.getLayoutParams();
            lp.width = layoutState.isScatter()
                    ? (int) Math.min(aw * 0.38f, ah * 0.94f) : cabinW;
            lp.setMargins(0, safeT + Ui.dp(this, 10),
                    safeR + Ui.dp(this, 10), safeB + Ui.dp(this, 10));
            musicView.setLayoutParams(lp);
        }
        if (dashView != null) {
            dashView.insetL = safeL; dashView.insetR = safeR;
            dashView.insetT = safeT; dashView.insetB = safeB;
        }
        if (mapDock != null) mapDock.setLayoutParams(dockLayoutParams(true));
        if (drawerHandle != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) drawerHandle.getLayoutParams();
            lp.leftMargin = safeL;
            drawerHandle.setLayoutParams(lp);
        }
        if (drawerPanel != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) drawerPanel.getLayoutParams();
            lp.leftMargin = safeL + Ui.dp(this, 6);
            lp.topMargin = safeT + Ui.dp(this, 8);
            lp.bottomMargin = safeB + Ui.dp(this, 8);
            drawerPanel.setLayoutParams(lp);
        }
        if (menuHint != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) menuHint.getLayoutParams();
            lp.topMargin = safeT + Ui.dp(this, 12);
            menuHint.setLayoutParams(lp);
        }
        if (mapPane != null) {
            float visibleFrac = (w - cabinInsetPx) / (float) w;
            int bottomReserve = safeB + Ui.dp(this, 92);
            mapPane.setLayoutInsets(cabinInsetPx, visibleFrac,
                    safeL, safeT, safeR, safeB, bottomReserve);
            mapPane.setChromeGeometry(w, h, !layoutState.isFull(),
                    cabinW);
        }
        boolean mapMode = Prefs.dashMode(this) == 0;
        // v2.13: traffic card + demo banner from the shared chrome
        // geometry (free band between disc/cabin and arc/control),
        // so they can never press the capsules or the arc module.
        float density = getResources().getDisplayMetrics().density;
        float ctlRight = w - cabinInsetPx
                + (layoutState.isScatter() ? 8f * density : 0f);
        DashMath.MapChrome chrome = DashMath.mapChromeLayout(
                w, h, safeL, safeT, safeR, safeB, density,
                layoutState.isScatter(), !layoutState.isFull(),
                mapPane == null || mapPane.mapActive, cabinW, ctlRight);
        if (trafficView != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) trafficView.getLayoutParams();
            float[] tr = chrome.r[DashMath.CH_TRAFFIC];
            lp.width = Math.round(tr[2] - tr[0]);
            lp.height = Math.round(tr[3] - tr[1]);
            lp.leftMargin = Math.round(tr[0]);
            // music page open: speed pill owns top-centre, traffic
            // card drops below it (never overlaps)
            lp.topMargin = Math.round(tr[1])
                    + (musicChromeHidden() ? Ui.dp(this, 60) : 0);
            trafficView.setLayoutParams(lp);
        }
        if (speedPill != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) speedPill.getLayoutParams();
            // top-centre of the visible map area: screen centre in
            // scatter, centre left of the cabin in cabin layout (a
            // screen-centred pill would cover the cabin panel corner)
            int visibleW = mapMode ? Math.max(200, w - cabinInsetPx) : w;
            int pillAreaW = layoutState.isScatter()
                    ? w - safeL - safeR : visibleW - safeL;
            lp.leftMargin = safeL + Math.max(Ui.dp(this, 10),
                    (pillAreaW - Ui.dp(this, 168)) / 2);
            lp.topMargin = safeT + Ui.dp(this, 10);
            speedPill.setLayoutParams(lp);
        }
        if (demoBanner != null) {
            // v2.20: ONE demo hint app-wide (DashView's duplicate pill
            // removed). Map page: chrome banner slot. Pure dashboard:
            // top-centre capsule below the compass strip, clear of the
            // arc-top tick labels.
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) demoBanner.getLayoutParams();
            if (mapMode) {
                float[] br = chrome.r[DashMath.CH_BANNER];
                lp.gravity = Gravity.TOP | Gravity.START;
                lp.width = Math.round(br[2] - br[0]);
                lp.height = Math.round(br[3] - br[1]);
                lp.leftMargin = Math.round(br[0]);
                lp.topMargin = Math.round(br[1]);
            } else {
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.width = FrameLayout.LayoutParams.WRAP_CONTENT;
                lp.height = FrameLayout.LayoutParams.WRAP_CONTENT;
                lp.leftMargin = 0;
                lp.topMargin = safeT + Ui.dp(this, 54);
            }
            demoBanner.setLayoutParams(lp);
        }
    }

    /** One-time hint pill. */
    private void buildMenuChrome() {
        menuHint = Ui.text(this, "点空白切换显隐（全显/精简/全隐）· 点仪表舱分散 · 长按模块隐藏", 13.5f, Ui.TEXT, true);
        menuHint.setBackground(Ui.glass(this, 16));
        menuHint.setPadding(Ui.dp(this, 16), Ui.dp(this, 9), Ui.dp(this, 16), Ui.dp(this, 9));
        menuHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(-2, -2);
        hintLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        hintLp.topMargin = Ui.dp(this, 12);
        rootFrame.addView(menuHint, hintLp);

        // v2.22: the bottom-centre short handle bar is gone (user
        // request) — the pure page menu is the left drawer handle.
    }

    private void showMenuHint() {
        if (menuHint == null) return;
        menuHint.setText(Prefs.dashMode(this) == 1
                ? "点左侧把手打开菜单 · 上滑打开音乐页"
                : "点空白切换显隐（全显/精简/全隐）· 点仪表舱分散 · 长按模块隐藏");
        menuHint.setVisibility(View.VISIBLE);
        menuHint.setAlpha(0f);
        menuHint.animate().alpha(1f).setDuration(300).start();
        handler.postDelayed(() -> {
            if (menuHint != null)
                menuHint.animate().alpha(0f).setDuration(400)
                        .withEndAction(() -> menuHint.setVisibility(View.GONE)).start();
        }, 3600);
    }

    private LinearLayout currentDock() {
        return mapDock; // v2.22: pure page uses the left drawer
    }

    /** v2.7 dock rules: pure page = tap-menu as before; map page
     *  full tier = dock stays, minimal = brief transient only,
     *  hidden tier = never. */
    private boolean dockWanted(LinearLayout dock) {
        if (Prefs.dashMode(this) != 0) return false; // pure: drawer
        if (dock == null || dock != currentDock()) return false;
        if (dock == mapDock) {
            if (layoutState.isHidden()) return false;
            // v2.12: music page open/dragging -> dock hides too
            if (musicChromeHidden()) return false;
            if (layoutState.isFull())
                return menuVisible || !Prefs.tapMenu(this);
            return System.currentTimeMillis() < dockTransientUntilMs;
        }
        return false; // pure page: no dock (left drawer instead)
    }

    private void refreshDockVisibility(boolean animate) {
        LinearLayout cur = currentDock();
        for (LinearLayout dock : new LinearLayout[]{mapDock}) {
            if (dock == null) continue;
            boolean want = dockWanted(dock);
            if (want) {
                if (dock.getVisibility() != View.VISIBLE) {
                    dock.setVisibility(View.VISIBLE);
                    if (animate) {
                        dock.setAlpha(0f);
                        dock.setTranslationY(Ui.dp(this, 26));
                        dock.setScaleX(0.97f); dock.setScaleY(0.97f);
                        dock.animate().alpha(1f).translationY(0f)
                                .scaleX(1f).scaleY(1f).setDuration(240)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                                .start();
                    } else {
                        dock.setAlpha(1f); dock.setTranslationY(0f);
                        dock.setScaleX(1f); dock.setScaleY(1f);
                    }
                }
            } else if (dock.getVisibility() == View.VISIBLE) {
                if (animate && dock == cur) {
                    final LinearLayout d = dock;
                    d.animate().alpha(0f).translationY(Ui.dp(this, 22))
                            .scaleX(0.97f).scaleY(0.97f).setDuration(200)
                            .setInterpolator(new android.view.animation.AccelerateInterpolator())
                            .withEndAction(() -> {
                                if (!dockWanted(d))
                                    d.setVisibility(View.GONE);
                            }).start();
                } else {
                    dock.setVisibility(View.GONE);
                }
            }
        }
    }

    private void setMenuVisible(boolean show, boolean animate) {
        if (!Prefs.tapMenu(this)) show = true;
        menuVisible = show;
        refreshDockVisibility(animate);
        if (!show) handler.removeCallbacks(autoHideMenu);
    }

    private void scheduleAutoHide(long ms) {
        handler.removeCallbacks(autoHideMenu);
        if (Prefs.tapMenu(this) && (menuVisible
                || System.currentTimeMillis() < dockTransientUntilMs))
            handler.postDelayed(autoHideMenu, ms);
    }

    // ================= v2.6 map-page layouts =================
    /** Sync view visibility / map chrome / dock with layoutState.
     *  Geometry (map centre, dock width, control insets) interpolates
     *  via layoutT in updateLayoutMetrics + stepLayoutAnim. */
    private void applyMapLayout(boolean animate) {
        layoutTarget = layoutState.geometryLayout() == MapLayoutState.SCATTER
                ? 1f : 0f;
        if (!animate) layoutT = layoutTarget;
        boolean hidden = layoutState.isHidden();
        if (mapPane != null) {
            // secondary map controls only in the full tier, minus
            // long-press-hidden modules; v2.12 music page hides
            // them all (chips/follow/zoom) to avoid overlaps
            mapPane.setChromeVisible(
                    layoutState.isFull() && !musicChromeHidden(),
                    layoutState.hiddenModules());
            mapPane.setScatterChrome(layoutTarget > 0.5f);
        }
        if (scatterView != null) {
            scatterView.minimal = !layoutState.isFull()
                    || musicChromeHidden();
            scatterView.hiddenModules = layoutState.hiddenModules();
        }
        if (hidden && menuHint != null) menuHint.setVisibility(View.GONE);
        syncMusicVisibility();
        syncLayoutVisibility();
        updateLayoutMetrics();
        refreshDockVisibility(animate);
        updateTrafficCard();
        if (!animate && mapPane != null) mapPane.refreshCenter();
    }

    private void syncLayoutVisibility() {
        boolean hidden = layoutState.isHidden();
        if (cabinFrame != null) {
            boolean show = !hidden && layoutT < 0.99f;
            cabinFrame.setVisibility(show ? View.VISIBLE : View.GONE);
            // v2.12: cabin slides left + fades as the music page
            // follows the finger in over its slot
            cabinFrame.setAlpha((1f - layoutT) * (1f - 0.9f * musicT));
            cabinFrame.setTranslationX(Ui.dp(this, 36) * layoutT
                    - Ui.dp(this, 56) * musicT);
        }
        if (scatterView != null) {
            scatterView.animT = layoutT;
            scatterView.setVisibility(!hidden && layoutT > 0.01f
                    ? View.VISIBLE : View.GONE);
        }
    }

    /** ~460 ms cabin <-> scatter transition, driven by the frame loop
     *  so data keeps updating mid-flight. */
    private void stepLayoutAnim(long frameNs) {
        float dt = lastFrameNs == 0 ? 0.016f
                : (frameNs - lastFrameNs) / 1e9f;
        lastFrameNs = frameNs;
        if (layoutT == layoutTarget) return;
        float step = DashMath.clamp(dt, 0.001f, 0.05f) / 0.46f;
        boolean done;
        if (layoutTarget > layoutT) {
            layoutT = Math.min(layoutTarget, layoutT + step);
            done = layoutT >= layoutTarget;
        } else {
            layoutT = Math.max(layoutTarget, layoutT - step);
            done = layoutT <= layoutTarget;
        }
        syncLayoutVisibility();
        updateLayoutMetrics();
        if (done && mapPane != null) mapPane.refreshCenter();
    }

    /** Full-screen tap gesture: map page — tap cabin scatters, tap
     *  speed disc/arc collects, tap blank cycles visibility tier
     *  全显 -> 精简 -> 全隐； long-press a secondary module (full tier)
     *  hides just that one. v2.8 minimal tier (no dock/settings
     *  entry): long-press an essential module starts demo in place,
     *  double-tap blank peeks the dock ~4.5 s without leaving the
     *  tier, single blank tap cycles after a short double-tap
     *  window. Pure page — tap toggles the dock as before. Map
     *  drags/pinches and button taps pass through. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (rainOverlay != null) return super.dispatchTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tapDownX = e.getX(); tapDownY = e.getY();
                tapDownMs = e.getEventTime();
                tapCancelled = false;
                longPressFired = false;
                swipeFired = false;
                swipeOnSpeed = false;
                swipeOnMusic = false;
                zoneTouch = false;
                musicButtonTouch = false;
                pageDragging = false;
                downOnArt = false;
                fullButtonTouch = false;
                fullDragging = false;
                pureSwipeArmed = false;
                tapDownOnControl = hitControl(rootFrame, e.getRawX(), e.getRawY());
                // touching inside the open drawer extends auto-retract
                if (Prefs.dashMode(this) == 1 && drawer.isOpen()
                        && e.getRawX() <= drawerPanelRightPx()) {
                    drawer.interact(System.currentTimeMillis());
                    scheduleDrawerAutoHide();
                }
                tapTarget = tapDownOnControl ? TAP_BLANK
                        : classifyMapTap(e.getRawX(), e.getRawY());
                // long-press hide: only full-tier secondary modules
                longPressModule = (!demoMode && Prefs.dashMode(this) == 0
                        && layoutState.isFull())
                        ? moduleIdAt(e.getRawX(), e.getRawY()) : 0;
                if (longPressModule > 0)
                    handler.postDelayed(longPressHide, 550);
                // v2.8: minimal tier long-press essential = demo entry
                longPressDemoArmed = !demoMode && !tapDownOnControl
                        && Prefs.dashMode(this) == 0
                        && MapLayoutState.canLongPressDemo(
                                layoutState.tier(), layoutState.layout(),
                                tapTarget);
                if (longPressDemoArmed)
                    handler.postDelayed(longPressDemo, 550);
                // v2.11 music swipe origins: speed card/disc (open),
                // music page itself (close). Demo/hidden never swipe.
                if (!demoMode && Prefs.dashMode(this) == 0
                        && layoutState.musicEnabled()
                        && !layoutState.isHidden()) {
                    if (layoutState.musicOpen()) {
                        swipeOnMusic = inMusicRect(e.getRawX(), e.getRawY());
                    } else if (layoutState.isCabin()) {
                        swipeOnSpeed = tapTarget == TAP_CABIN;
                    } else if (scatterView != null
                            && scatterView.getVisibility() == View.VISIBLE) {
                        int[] loc = new int[2];
                        scatterView.getLocationOnScreen(loc);
                        swipeOnSpeed = scatterView.hitSpeedDisc(
                                e.getRawX() - loc[0], e.getRawY() - loc[1]);
                    }
                }
                // v2.12 touch ownership: down on an essential module
                // (cabin / speed disc / arc / music page) is consumed
                // by the activity — the Gaode map never sees this
                // stream, so it cannot pan/zoom under the module.
                // Music buttons dispatch normally (the music view
                // consumes them itself, still never the map).
                if (Prefs.dashMode(this) == 0 && !layoutState.isHidden()) {
                    boolean essential = tapTarget == TAP_CABIN
                            || tapTarget == TAP_MODULE
                            || (layoutState.musicOpen()
                                    && inMusicRect(e.getRawX(), e.getRawY()));
                    if (essential && layoutState.musicOpen()
                            && musicView != null
                            && musicView.getVisibility() == View.VISIBLE) {
                        int[] loc = new int[2];
                        musicView.getLocationOnScreen(loc);
                        musicButtonTouch = musicView.hitButton(
                                e.getRawX() - loc[0], e.getRawY() - loc[1]);
                    }
                    zoneTouch = MusicState.consumeZoneTouch(
                            essential, musicButtonTouch);
                }
                // v2.14: tap album art -> big art inside the panel;
                // pure dashboard lower-area swipe-up -> music page;
                // full music page owns its touches (buttons dispatch)
                if (!demoMode && layoutState.musicEnabled()) {
                    if (Prefs.dashMode(this) == 0
                            && layoutState.musicOpen()
                            && musicView != null
                            && musicView.getVisibility() == View.VISIBLE) {
                        int[] loc = new int[2];
                        musicView.getLocationOnScreen(loc);
                        downOnArt = musicView.hitArt(
                                e.getRawX() - loc[0],
                                e.getRawY() - loc[1]);
                    }
                    if (Prefs.dashMode(this) == 1) {
                        if (fullMusicOpen && musicFullView != null
                                && musicFullView.getVisibility()
                                        == View.VISIBLE) {
                            int[] loc = new int[2];
                            musicFullView.getLocationOnScreen(loc);
                            fullButtonTouch = musicFullView.hitButton(
                                    e.getRawX() - loc[0],
                                    e.getRawY() - loc[1]);
                        } else if (!fullMusicOpen && !tapDownOnControl) {
                            pureSwipeArmed = e.getY()
                                    > rootFrame.getHeight() * 0.45f;
                        }
                    }
                }
                if (fullMusicOpen && Prefs.dashMode(this) == 1
                        && !fullButtonTouch) return true;
                if (zoneTouch) return true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getX() - tapDownX, e.getY() - tapDownY)
                        > Ui.dp(this, DashMath.TAP_SLOP_DP)) {
                    handler.removeCallbacks(longPressHide);
                    handler.removeCallbacks(longPressDemo);
                    longPressDemoArmed = false;
                }
                // v2.14 vertical follow-finger: pure swipe-up opens
                // the music page, swipe-down on it closes. Consumed
                // here so the tap-menu toggle never fires.
                if (!demoMode && layoutState.musicEnabled()
                        && Prefs.dashMode(this) == 1
                        && (pureSwipeArmed || fullMusicOpen)
                        && !fullButtonTouch) {
                    float dx = e.getX() - tapDownX;
                    float dy = e.getY() - tapDownY;
                    float density =
                            getResources().getDisplayMetrics().density;
                    if (!fullDragging) {
                        boolean start = fullMusicOpen
                                ? MusicState.isSwipeDownClose(dy, dx, density)
                                        || (dy > 24f * density
                                        && Math.abs(dy)
                                                >= Math.abs(dx) * 1.2f)
                                : MusicState.isSwipeUpOpen(tapDownY, dy, dx,
                                        rootFrame.getHeight(), density)
                                        || (pureSwipeArmed
                                        && dy < -24f * density
                                        && Math.abs(dy)
                                                >= Math.abs(dx) * 1.2f);
                        if (start) {
                            fullDragging = true;
                            fullDragBaseOpen = fullMusicOpen;
                            tapCancelled = true;
                            handler.removeCallbacks(longPressHide);
                            handler.removeCallbacks(longPressDemo);
                            longPressDemoArmed = false;
                            if (!fullDragBaseOpen
                                    && musicController != null) {
                                musicController.start();
                                musicController.refresh();
                            }
                            if (menuHint != null)
                                menuHint.setVisibility(View.GONE);
                        }
                    }
                    if (fullDragging) {
                        float travel = rootFrame.getHeight() * 0.62f;
                        fullMusicT = MusicState.fullDragFraction(
                                fullDragBaseOpen, dy, travel);
                        // visibility/translation without animating
                        boolean show = fullMusicT > 0.01f;
                        if (musicFullView != null) {
                            musicFullView.setVisibility(show
                                    ? View.VISIBLE : View.GONE);
                            musicFullView.setTranslationY(
                                    (1f - fullMusicT)
                                            * rootFrame.getHeight());
                            musicFullView.setAlpha(1f); // v2.22 opaque
                            if (show) musicFullView.bringToFront();
                        }
                        return true;
                    }
                    if (fullMusicOpen) return true;
                }
                // v2.12 follow-finger page drag: once the touch on
                // the speed card/disc (open) or music page (close)
                // moves horizontally past the start threshold, the
                // page tracks the finger and every event is consumed
                // (map never pans). Release decides commit/revert.
                if ((swipeOnSpeed || swipeOnMusic)
                        && layoutState.musicEnabled() && !demoMode) {
                    float dx = e.getX() - tapDownX;
                    float dy = e.getY() - tapDownY;
                    float density =
                            getResources().getDisplayMetrics().density;
                    if (!pageDragging
                            && MusicState.isPageDragStart(dx, dy, density)) {
                        pageDragging = true;
                        dragBaseOpen = layoutState.musicOpen();
                        swipeFired = true;
                        tapCancelled = true;
                        handler.removeCallbacks(longPressHide);
                        handler.removeCallbacks(longPressDemo);
                        handler.removeCallbacks(pendingBlankCycle);
                        lastBlankTapMs = 0;
                        longPressDemoArmed = false;
                        if (musicButtonTouch) {
                            // a button press turning into a swipe:
                            // cancel it so no transport action fires
                            MotionEvent cancel = MotionEvent.obtain(
                                    tapDownMs, e.getEventTime(),
                                    MotionEvent.ACTION_CANCEL,
                                    e.getX(), e.getY(), 0);
                            super.dispatchTouchEvent(cancel);
                            cancel.recycle();
                            musicButtonTouch = false;
                        }
                        if (!dragBaseOpen && musicController != null) {
                            musicController.start();
                            musicController.refresh();
                        }
                        if (menuHint != null)
                            menuHint.setVisibility(View.GONE);
                        applyMapLayout(false);
                    }
                    if (pageDragging) {
                        float travel = musicView != null
                                && musicView.getWidth() > 0
                                ? musicView.getWidth() * 0.62f
                                : Ui.dp(this, 220);
                        musicT = MusicState.dragFraction(
                                dragBaseOpen, dx, travel);
                        syncMusicVisibility();
                        updateLayoutMetrics();
                        return true;
                    }
                }
                if (zoneTouch || swipeFired) return true;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                tapCancelled = true;
                handler.removeCallbacks(longPressHide);
                handler.removeCallbacks(longPressDemo);
                longPressDemoArmed = false;
                // second finger on an essential zone: no map pinch
                if (zoneTouch || pageDragging) return true;
                break;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPressHide);
                handler.removeCallbacks(longPressDemo);
                longPressDemoArmed = false;
                if (fullDragging) {
                    fullDragging = false;
                    float density =
                            getResources().getDisplayMetrics().density;
                    boolean commitOpen = MusicState.fullDragCommitsOpen(
                            fullDragBaseOpen, fullMusicT,
                            e.getY() - tapDownY, density);
                    if (commitOpen) openFullMusic();
                    else closeFullMusic();
                    pureSwipeArmed = false;
                    return true;
                }
                if (pageDragging) {
                    // release: commit past ~40dp / half-open / flick,
                    // otherwise bounce back. The tap that this stream
                    // might look like is suppressed (no tier cycle,
                    // no scatter/collect) — one gesture, one action.
                    pageDragging = false;
                    swipeFired = false;
                    float density =
                            getResources().getDisplayMetrics().density;
                    int decide = MusicState.dragDecision(dragBaseOpen,
                            e.getX() - tapDownX,
                            e.getEventTime() - tapDownMs, density, musicT);
                    if (decide == MusicState.DECIDE_OPEN
                            && !layoutState.musicOpen()) {
                        openMusicPage();
                    } else if (decide == MusicState.DECIDE_CLOSE
                            && layoutState.musicOpen()) {
                        closeMusicPage();
                    } else {
                        syncMusicVisibility();
                        applyMapLayout(false);
                    }
                    zoneTouch = false;
                    musicButtonTouch = false;
                    return true;
                }
                if (swipeFired) {
                    swipeFired = false;
                    zoneTouch = false;
                    return true;
                }
                if (longPressFired) {
                    // module just hid; swallow the up so the pressed
                    // control's click never fires
                    longPressFired = false;
                    return true;
                }
                // v2.15 root cause of "scatter music panel buttons
                // do nothing": a press starting on a music button
                // dispatched DOWN to the music view, but this UP
                // was swallowed by the tap handling below ("tap on
                // the open music page: consume"), so the view never
                // saw the release and no transport action fired.
                // Button streams (panel + pure page) now dispatch
                // straight through; swipe-to-close still wins via
                // pageDragging/fullDragging above, which cancels
                // the button press when the drag starts.
                if (musicButtonTouch || fullButtonTouch) {
                    musicButtonTouch = false;
                    fullButtonTouch = false;
                    zoneTouch = false;
                    swipeOnMusic = false;
                    return super.dispatchTouchEvent(e);
                }
                if (!tapCancelled && !tapDownOnControl
                        && DashMath.isTap(tapDownX, tapDownY, e.getX(), e.getY(),
                                tapDownMs, e.getEventTime(),
                                Ui.dp(this, DashMath.TAP_SLOP_DP))) {
                    if (demoMode) { stopDemo(); return true; }
                    // v2.14 tap album art: big art inside the panel
                    // only (map + speed pill stay visible); tap
                    // again restores the round disc
                    if (downOnArt && layoutState.musicOpen()
                            && musicView != null) {
                        musicView.bigArt = !musicView.bigArt;
                        musicView.invalidate();
                        return true;
                    }
                    // tap on the pure music page (non-button):
                    // consume, never toggle the dock menu
                    if (fullMusicOpen && Prefs.dashMode(this) == 1)
                        return true;
                    // tap on the open music page (non-button area):
                    // consume, never scatter/collect/cycle tiers
                    if (layoutState.musicOpen()
                            && inMusicRect(e.getRawX(), e.getRawY()))
                        return true;
                    if (Prefs.dashMode(this) == 0) {
                        // one tap = one action (blank taps keep the
                        // pending single-tap for double-tap detection)
                        if (tapTarget != TAP_BLANK) {
                            handler.removeCallbacks(pendingBlankCycle);
                            lastBlankTapMs = 0;
                        }
                        if (tapTarget == TAP_CABIN
                                && layoutState.tapCabin()) {
                            applyMapLayout(true);
                            return true;
                        }
                        if (tapTarget == TAP_MODULE
                                && layoutState.tapDataModule()) {
                            applyMapLayout(true);
                            return true;
                        }
                        if (tapTarget == TAP_BLANK) {
                            long now = e.getEventTime();
                            if (MapLayoutState.isDoubleTapDock(
                                    layoutState.tier(),
                                    now - lastBlankTapMs)) {
                                // double-tap blank in minimal: peek
                                // the dock (settings/more entry) for
                                // ~4.5 s, stay in the tier
                                handler.removeCallbacks(pendingBlankCycle);
                                lastBlankTapMs = 0;
                                dockTransientUntilMs =
                                        System.currentTimeMillis() + 4500;
                                refreshDockVisibility(true);
                                scheduleAutoHide(4500);
                                return true;
                            }
                            long delay = MapLayoutState.singleTapDelayMs(
                                    layoutState.tier(), tapTarget);
                            if (delay > 0) {
                                // wait out the double-tap window,
                                // then cycle (single tap)
                                lastBlankTapMs = now;
                                handler.removeCallbacks(pendingBlankCycle);
                                handler.postDelayed(pendingBlankCycle, delay);
                            } else {
                                lastBlankTapMs = 0;
                                cycleTier();
                            }
                            return true;
                        }
                        // tap cabin with scatter switch off: toggle
                        // the dock, the pre-v2.6 behaviour
                        if (layoutState.isFull()) {
                            setMenuVisible(!menuVisible, true);
                            if (menuVisible) scheduleAutoHide(4500);
                        } else if (!layoutState.isHidden()) {
                            boolean showing = System.currentTimeMillis()
                                    < dockTransientUntilMs;
                            dockTransientUntilMs = showing ? 0
                                    : System.currentTimeMillis() + 4500;
                            refreshDockVisibility(true);
                            if (!showing) scheduleAutoHide(4500);
                        }
                        return true;
                    }
                    // v2.22 pure page: blank tap toggles the left
                    // drawer; tap outside an open drawer retracts it
                    if (drawer.isOpen()
                            && e.getRawX() > drawerPanelRightPx()) {
                        drawer.close();
                    } else {
                        drawer.toggle(System.currentTimeMillis());
                    }
                    refreshDrawer(true);
                    scheduleDrawerAutoHide();
                    return true;
                } else if (menuVisible && !layoutState.isHidden()) {
                    scheduleAutoHide(4500); // any interaction keeps menu up
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                tapCancelled = true;
                handler.removeCallbacks(longPressHide);
                handler.removeCallbacks(longPressDemo);
                longPressDemoArmed = false;
                if (pageDragging) {
                    pageDragging = false;
                    syncMusicVisibility();
                    applyMapLayout(false);
                }
                if (fullDragging) {
                    fullDragging = false;
                    stepFullMusicAnim(System.nanoTime());
                }
                if (zoneTouch) { zoneTouch = false; return true; }
                break;
        }
        // v2.12: essential-zone streams never reach the map
        if (zoneTouch) return true;
        return super.dispatchTouchEvent(e);
    }

    /** Secondary module id under a point (long-press hide target):
     *  tagged map controls first, then scattered capsules. */
    private int moduleIdAt(float rawX, float rawY) {
        int id = taggedModuleAt(rootFrame, rawX, rawY);
        if (id > 0) return id;
        if (layoutState.isScatter() && scatterView != null
                && scatterView.getVisibility() == View.VISIBLE) {
            int[] loc = new int[2];
            scatterView.getLocationOnScreen(loc);
            return scatterView.moduleAt(rawX - loc[0], rawY - loc[1]);
        }
        return 0;
    }

    private int taggedModuleAt(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != View.VISIBLE) return 0;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                int id = taggedModuleAt(g.getChildAt(i), rawX, rawY);
                if (id > 0) return id;
            }
        }
        Object tag = v.getTag();
        if (tag instanceof Integer
                && MapLayoutState.isHideable((Integer) tag)
                && !layoutState.isModuleHidden((Integer) tag)) {
            android.graphics.Rect rect = new android.graphics.Rect();
            if (v.getGlobalVisibleRect(rect)
                    && rect.contains((int) rawX, (int) rawY))
                return (Integer) tag;
        }
        return 0;
    }

    private boolean inMusicRect(float rawX, float rawY) {
        if (musicView == null
                || musicView.getVisibility() != View.VISIBLE) return false;
        android.graphics.Rect rect = new android.graphics.Rect();
        return musicView.getGlobalVisibleRect(rect)
                && rect.contains((int) rawX, (int) rawY);
    }

    /** v2.6: classify a non-control map-page tap as cabin / dispersed
     *  module / blank. Controls (dock, chips, zoom, banner) are
     *  filtered out before this by hitControl. */
    private int classifyMapTap(float rawX, float rawY) {
        if (Prefs.dashMode(this) != 0 || layoutState.isHidden())
            return TAP_BLANK;
        if (layoutState.isScatter() && scatterView != null
                && scatterView.getVisibility() == View.VISIBLE) {
            int[] loc = new int[2];
            scatterView.getLocationOnScreen(loc);
            if (scatterView.hitModule(rawX - loc[0], rawY - loc[1]))
                return TAP_MODULE;
            return TAP_BLANK;
        }
        if (layoutState.isCabin() && cabinFrame != null
                && cabinFrame.getVisibility() == View.VISIBLE) {
            android.graphics.Rect rect = new android.graphics.Rect();
            if (cabinFrame.getGlobalVisibleRect(rect)
                    && rect.contains((int) rawX, (int) rawY))
                return TAP_CABIN;
        }
        return TAP_BLANK;
    }

    /** True if the point lands on a real control (button/chip), not on
     *  the map canvas or dashboard background. */
    private boolean hitControl(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        if (v.isClickable() && v != rootFrame && v != mapRoot && v != pureRoot
                && v != cabinFrame && v != mapDash && v != scatterView
                && v != musicView && v != speedPill && v != trafficView
                && !(v instanceof OsmMapView)
                && !v.getClass().getName().contains("MapView")) {
            android.graphics.Rect rect = new android.graphics.Rect();
            if (v.getGlobalVisibleRect(rect) && rect.contains((int) rawX, (int) rawY))
                return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                if (hitControl(g.getChildAt(i), rawX, rawY)) return true;
        }
        return false;
    }

    /** Full-screen no-map dashboard (v2.22): left drawer handle +
     *  slide-in vertical menu; no bottom dock, no bottom handle. */
    private void buildPureRoot() {
        pureRoot = new FrameLayout(this);
        pureRoot.setBackgroundColor(0xFF050914);
        dashView = new DashView(this);
        pureRoot.addView(dashView, new FrameLayout.LayoutParams(-1, -1));

        // drawer panel (semi-transparent glass, slides from left,
        // auto-retracts; see DashMath.DrawerState)
        drawerPanel = new android.widget.ScrollView(this);
        drawerPanel.setBackground(Ui.glass(this, 20));
        drawerPanel.setClickable(true); // panel taps never fall through
        drawerPanel.setVerticalScrollBarEnabled(false);
        if (Build.VERSION.SDK_INT >= 21)
            drawerPanel.setElevation(Ui.dp(this, 18));
        LinearLayout drawerContent = new LinearLayout(this);
        drawerContent.setOrientation(LinearLayout.VERTICAL);
        drawerContent.setPadding(Ui.dp(this, 10), Ui.dp(this, 10),
                Ui.dp(this, 10), Ui.dp(this, 10));
        drawerPanel.addView(drawerContent,
                new android.widget.ScrollView.LayoutParams(-1, -2));
        TextView head = Ui.text(this, "菜单", 13f, Ui.SUB, true);
        head.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 6));
        drawerContent.addView(head);
        // style chips row: 月球 / 极速 / 经典 direct pick
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] chipIcons = {Icons.MOON, Icons.BOLT, Icons.GAUGE};
        for (int i = 0; i < 3; i++) {
            final int style = i;
            View chip = drawerItem(chipIcons[i],
                    DashMath.STYLE_NAMES[i], false, true, v -> {
                        setStyle(style);
                        drawer.select();
                        refreshDrawer(true);
                    });
            styleChips[i] = chip;
            LinearLayout.LayoutParams lp = Ui.weight(1f, Ui.dp(this, 48));
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            chipRow.addView(chip, lp);
        }
        drawerContent.addView(chipRow);
        View recItem = drawerItem(Icons.ROUTE, "开始记录", true, true, v -> {
            drawer.select(); refreshDrawer(true);
            if (demoMode) stopDemo(); else onRecButton();
        });
        pureRecLabel = (TextView) recItem.getTag();
        pureStopItem = drawerItem(Icons.TIMER, "结束记录", false, true, v -> {
            drawer.select(); refreshDrawer(true);
            onStopButton();
        });
        View[] items = {recItem, pureStopItem,
                drawerItem(Icons.MAP, "地图仪表", false, true, v -> {
                    drawer.select(); refreshDrawer(true);
                    stopDemo(); applyDashMode(0, true);
                }),
                drawerItem(Icons.PIN, "周边", false, true, v -> {
                    drawer.select(); refreshDrawer(true);
                    showPoiMenu();
                }),
                drawerItem(Icons.HISTORY, "历史记录", false, true, v -> {
                    drawer.select(); refreshDrawer(true);
                    safeStart(new Intent(this, HistoryActivity.class));
                }),
                drawerItem(Icons.LAYERS, "更多", false, true, v -> {
                    drawer.select(); refreshDrawer(true);
                    safeStartForResult(new Intent(this, MoreActivity.class), 43);
                }),
                drawerItem(Icons.GEAR, "设置", false, true, v -> {
                    drawer.select(); refreshDrawer(true);
                    openSettings();
                })};
        for (int i = 0; i < items.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, items.length); j++) {
                LinearLayout.LayoutParams lp =
                        Ui.weight(1f, Ui.dp(this, 58));
                if (j > i) lp.leftMargin = Ui.dp(this, 6);
                row.addView(items[j], lp);
            }
            if (i + 1 >= items.length) { // keep last row half-width grid
                View spacer = new View(this);
                LinearLayout.LayoutParams lp =
                        Ui.weight(1f, Ui.dp(this, 58));
                lp.leftMargin = Ui.dp(this, 6);
                row.addView(spacer, lp);
            }
            LinearLayout.LayoutParams rlp =
                    new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = Ui.dp(this, 6);
            drawerContent.addView(row, rlp);
        }
        FrameLayout.LayoutParams panelLp =
                new FrameLayout.LayoutParams(Ui.dp(this, 216), -1);
        panelLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        panelLp.setMargins(Ui.dp(this, 6), Ui.dp(this, 8),
                0, Ui.dp(this, 8));
        pureRoot.addView(drawerPanel, panelLp);

        // far-left handle strip: tap to slide the menu in/out
        TextView handle = Ui.text(this, "›", 22f, Ui.TEXT, true);
        handle.setGravity(Gravity.CENTER);
        handle.setBackground(Ui.glass(this, 12));
        handle.setClickable(true);
        if (Build.VERSION.SDK_INT >= 21)
            handle.setElevation(Ui.dp(this, 12));
        handle.setOnClickListener(v -> {
            drawer.toggle(System.currentTimeMillis());
            refreshDrawer(true);
            scheduleDrawerAutoHide();
        });
        drawerHandle = handle;
        FrameLayout.LayoutParams handleLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 22), Ui.dp(this, 132));
        handleLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        pureRoot.addView(handle, handleLp);
        pureRoot.setVisibility(View.GONE);
        updateStyleChips();
    }

    /** Drawer entry: icon + label in a row (chip = icon over label). */
    private LinearLayout drawerItem(int icon, String label, boolean accent,
                                    boolean chip, View.OnClickListener click) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(chip ? LinearLayout.VERTICAL
                : LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(Ui.dp(this, 6), Ui.dp(this, 4),
                Ui.dp(this, 6), Ui.dp(this, 4));
        if (accent) {
            android.graphics.drawable.GradientDrawable d =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{Ui.lighten(Ui.ACCENT, 0.18f), Ui.ACCENT});
            d.setCornerRadius(Ui.dp(this, 14));
            item.setBackground(Ui.pressable(this, 14, d));
        } else {
            item.setBackground(Ui.pressable(this, 14, Ui.glass(this, 14)));
        }
        Icons.IconView iv = new Icons.IconView(this, icon,
                accent ? 0xFF0B3D2A : Ui.chipColor(icon * 7 + label.length()));
        item.addView(iv, new LinearLayout.LayoutParams(
                Ui.dp(this, 24), Ui.dp(this, 24)));
        TextView tv = Ui.text(this, label, chip ? 13f : 15f,
                accent ? 0xFF06231A : Ui.BTN_TEXT, true);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        if (chip) tlp.topMargin = Ui.dp(this, 2);
        else tlp.leftMargin = Ui.dp(this, 10);
        item.addView(tv, tlp);
        if (!chip) {
            // chevron pinned right, like the reference list rows
            View spacer = new View(this);
            item.addView(spacer, Ui.weight(1f, 1));
            TextView chev = Ui.text(this, "›", 18f, Ui.SUB, false);
            item.addView(chev, new LinearLayout.LayoutParams(-2, -2));
        }
        item.setTag(tv);
        item.setClickable(true);
        item.setOnClickListener(click);
        return item;
    }

    /** Sync drawer views with DrawerState (pure page only). */
    private void refreshDrawer(boolean animate) {
        if (drawerPanel == null || drawerHandle == null) return;
        boolean pure = Prefs.dashMode(this) == 1;
        drawerHandle.setVisibility(pure ? View.VISIBLE : View.GONE);
        boolean open = pure && drawer.isOpen();
        float closedX = -(Ui.dp(this, 216) + Ui.dp(this, 24));
        if (open) {
            drawerPanel.setVisibility(View.VISIBLE);
            if (animate && !drawerViewOpen) {
                drawerPanel.setTranslationX(closedX);
                drawerPanel.setAlpha(0.4f);
                drawerPanel.animate().translationX(0f).alpha(1f)
                        .setDuration(260)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            } else if (!animate) {
                drawerPanel.setTranslationX(0f);
                drawerPanel.setAlpha(1f);
            }
        } else if (drawerPanel.getVisibility() == View.VISIBLE) {
            if (animate && pure) {
                drawerPanel.animate().translationX(closedX).alpha(0.4f)
                        .setDuration(220)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator())
                        .withEndAction(() -> {
                            if (!drawer.isOpen()
                                    || Prefs.dashMode(this) != 1)
                                drawerPanel.setVisibility(View.GONE);
                        }).start();
            } else {
                drawerPanel.setVisibility(View.GONE);
                drawerPanel.setTranslationX(closedX);
            }
        }
        drawerViewOpen = open;
        if (drawerHandle instanceof TextView)
            ((TextView) drawerHandle).setText(open ? "‹" : "›");
    }

    private void scheduleDrawerAutoHide() {
        handler.removeCallbacks(drawerAutoHide);
        if (!drawer.isOpen() || drawer.isPinned()) return;
        long wait = drawer.deadlineMs() - System.currentTimeMillis();
        handler.postDelayed(drawerAutoHide, Math.max(50L, wait));
    }

    private float drawerPanelRightPx() {
        if (drawerPanel == null) return 0f;
        int[] loc = new int[2];
        drawerPanel.getLocationOnScreen(loc);
        return loc[0] + drawerPanel.getWidth();
    }

    // ================= telemetry updates =================
    @Override
    public void onTelemetry() {
        long now = System.currentTimeMillis();
        if (now - lastUiMs < 200) return;
        lastUiMs = now;
        updateTelemetryViews();
        checkOverspeed();
        checkTimer();
        boolean weak = engine.lastLoc == null
                || System.currentTimeMillis() - engine.lastLocMs > 10000
                || engine.satsUsed == 0
                || engine.accuracyM > 50;
        mapPane.setLocationWeak(weak);
        mapPane.setCompassHeading(compassDeg);
        if (engine.lastLoc != null) mapPane.onGpsLocation(engine.lastLoc, engine.headingDeg);
        if (!demoMode) mapPane.refreshTrack(engine.trackWgs);
    }

    private void updateTelemetryViews() {
        if (!engine.hasLocationPermission()) {
            gpsStr = "GPS 未授权";
            statusStr = "未授予定位权限，请在系统设置中开启";
        } else if (engine.lastLoc == null) {
            gpsStr = "GPS 搜星中…";
        } else {
            boolean fresh = System.currentTimeMillis() - engine.lastLocMs < 10000;
            gpsStr = String.format(Locale.US, "%s ±%.0fm · %d/%d星",
                    fresh ? "已定位" : "定位弱", engine.accuracyM,
                    engine.satsUsed, engine.satsTotal);
            if (!Prefs.useGaode(this)) {
                addressStr = String.format(Locale.US,
                        Prefs.useFallback(this)
                                ? "%.5f, %.5f · 备用地图"
                                : "%.5f, %.5f",
                        engine.lastLoc.getLatitude(), engine.lastLoc.getLongitude());
            }
            if (engine.recState == 0 && timerState == 0) statusStr = "";
        }
        if (engine.recState == 1) {
            statusStr = (engine.autoPaused ? "自动暂停 · " : "记录中 · ")
                    + Util.fmtKm(engine.rideDistanceM()) + " · "
                    + Util.fmtDuration(engine.rideElapsedMs())
                    + "（移动 " + Util.fmtDuration(engine.movingMs) + "）";
        } else if (engine.recState == 2) {
            statusStr = "已暂停 · " + Util.fmtKm(engine.rideDistanceM());
        }
        updateRecButtons();
    }

    private void updateRecButtons() {
        String txt = demoMode ? "退出演示"
                : engine.recState == 0 ? "开始记录" : engine.recState == 1 ? "暂停" : "继续";
        if (recLabel != null && !txt.contentEquals(recLabel.getText()))
            recLabel.setText(txt);
        if (pureRecLabel != null && !txt.contentEquals(pureRecLabel.getText()))
            pureRecLabel.setText(txt);
        if (stopItem != null) {
            stopItem.setEnabled(engine.recState != 0);
            stopItem.setAlpha(engine.recState != 0 ? 1f : 0.45f);
        }
        if (pureStopItem != null) {
            pureStopItem.setEnabled(engine.recState != 0);
            pureStopItem.setAlpha(engine.recState != 0 ? 1f : 0.45f);
        }
    }

    private void updateClock() {
        Date now = new Date();
        clockStr = new SimpleDateFormat("HH:mm", Locale.CHINA).format(now);
        dateStr = new SimpleDateFormat("M月d日 E", Locale.CHINA).format(now);
    }

    private void updateBattery(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        if (level >= 0 && scale > 0) {
            batteryPct = Math.round(level * 100f / scale);
            batteryCharging = charging;
            // battery shown embedded in cabin arc + top row
        }
    }

    // ================= recording =================
    private void onRecButton() {
        if (!engine.hasLocationPermission()) { requestPermissionsIfNeeded(); return; }
        if (engine.recState == 0) {
            engine.startRide();
            Intent svc = new Intent(this, RideService.class).setAction(RideService.ACTION_START);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
            } catch (Throwable t) {
                Toast.makeText(this, "后台记录服务启动失败，请保持应用在前台记录", Toast.LENGTH_LONG).show();
            }
            Toast.makeText(this, "开始记录骑行", Toast.LENGTH_SHORT).show();
        } else if (engine.recState == 1) {
            engine.pauseRide();
        } else {
            engine.resumeRide();
        }
        updateTelemetryViews();
    }

    private void onStopButton() {
        if (engine.recState == 0) return;
        new GlassDialog(this).title("结束本次记录？")
                .message("里程 " + Util.fmtKm(engine.rideDistanceM())
                        + "，时长 " + Util.fmtDuration(engine.rideElapsedMs())
                        + "\n保存后可在「历史」查看轨迹、速度曲线并导出 GPX。")
                .positive("结束并保存", () -> {
                    engine.stopRide();
                    startService(new Intent(this, RideService.class).setAction(RideService.ACTION_STOP));
                    Toast.makeText(this, "已保存，可在「历史」查看/导出 GPX", Toast.LENGTH_LONG).show();
                    updateTelemetryViews();
                })
                .negative("取消", null)
                .show();
    }

    // ================= menus =================
    private void showPoiMenu() {
        final String[] items = {"充电站", "加油站", "停车场", "电动车维修", "厕所", "便利店", "搜目的地"};
        final String[] keywords = {"充电站", "加油站", "停车场", "电动车维修", "厕所", "便利店", ""};
        final int[] icons = {Icons.BOLT, Icons.FUEL, Icons.PARK, Icons.WRENCH,
                Icons.WC, Icons.STORE, Icons.SEARCH};
        final boolean noKey = !Prefs.hasKey(this) || !Prefs.privacyConsent(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        for (int row = 0; row < 2; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 4; col++) {
                final int idx = row * 4 + col;
                if (idx >= items.length) {
                    line.addView(new View(this), Ui.weight(1, Ui.dp(this, 96)));
                    continue;
                }
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(Ui.pressable(this, 16, Ui.glass(this, 16)));
                tile.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 10));
                Icons.IconView iv = new Icons.IconView(this, icons[idx],
                        Ui.chipColor(icons[idx] * 7 + items[idx].length()));
                tile.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
                TextView lab = Ui.text(this, items[idx], 15, Ui.TEXT, true);
                lab.setGravity(Gravity.CENTER);
                lab.setPadding(0, Ui.dp(this, 7), 0, 0);
                tile.addView(lab);
                tile.setClickable(true);
                tile.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    if (noKey) {
                        openExternalPoiSearch(keywords[idx]);
                    } else {
                        Intent i = new Intent(this, PoiActivity.class);
                        i.putExtra("keyword", keywords[idx]);
                        if (engine.lastLoc != null) {
                            i.putExtra("lat", engine.lastLoc.getLatitude());
                            i.putExtra("lon", engine.lastLoc.getLongitude());
                        }
                        safeStartForResult(i, 42);
                    }
                });
                LinearLayout.LayoutParams lp = Ui.weight(1, Ui.dp(this, 104));
                if (col > 0) lp.leftMargin = Ui.dp(this, 10);
                line.addView(tile, lp);
            }
            if (row > 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = Ui.dp(this, 10);
                grid.addView(line, lp);
            } else grid.addView(line);
        }
        GlassDialog g = new GlassDialog(this)
                .title(noKey ? "周边（无高德 Key）" : "周边")
                .widthFrac(0.78f)
                .view(grid);
        if (noKey) {
            g.message("应用内周边搜索和天气需要高德 Key。没有 Key 时，点分类会打开手机上的地图应用/浏览器帮你搜附近；"
                    + "备用地图本身可正常看位置和轨迹。");
            g.negative("去设置填 Key", this::openSettings);
        }
        holder[0] = g.show();
    }

    private void openExternalPoiSearch(String keyword) {
        String kw = keyword == null || keyword.isEmpty() ? "附近" : keyword;
        try {
            String geo = engine.lastLoc != null
                    ? String.format(Locale.US, "geo:%.6f,%.6f?q=%s",
                            engine.lastLoc.getLatitude(), engine.lastLoc.getLongitude(),
                            Uri.encode(kw))
                    : "geo:0,0?q=" + Uri.encode(kw);
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(geo)));
            return;
        } catch (Exception ignored) {}
        try {
            String web = "https://www.openstreetmap.org/search?query=" + Uri.encode(kw)
                    + (engine.lastLoc != null
                            ? String.format(Locale.US, "#map=16/%.6f/%.6f",
                                    engine.lastLoc.getLatitude(), engine.lastLoc.getLongitude())
                            : "");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(web)));
        } catch (Exception e) {
            Toast.makeText(this, "未找到可用的地图应用或浏览器", Toast.LENGTH_LONG).show();
        }
    }

    private void mediaKey(int code) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    // ================= rain lock =================
    private void enableRainLock() {
        if (rainOverlay != null) return;
        rainOverlay = new FrameLayout(this);
        rainOverlay.setBackgroundColor(0x22000000);
        TextView hint = Ui.text(this, "雨天锁定中 · 长按右下角 2 秒解锁", 15, Ui.TEXT, true);
        hint.setBackground(Ui.rounded(Ui.BTN, Ui.TILE_EDGE, 10, this));
        hint.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.setMargins(0, 0, Ui.dp(this, 14), Ui.dp(this, 14));
        ((FrameLayout) rainOverlay).addView(hint, lp);
        rainOverlay.setOnTouchListener(new View.OnTouchListener() {
            private long downMs;
            private float downX, downY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    downMs = System.currentTimeMillis();
                    downX = e.getX(); downY = e.getY();
                } else if (e.getAction() == MotionEvent.ACTION_UP) {
                    boolean corner = downX > v.getWidth() * 0.7f && downY > v.getHeight() * 0.7f;
                    if (corner && System.currentTimeMillis() - downMs >= 2000) disableRainLock();
                }
                return true; // swallow all touches
            }
        });
        rootFrame.addView(rainOverlay, new FrameLayout.LayoutParams(-1, -1));
        Toast.makeText(this, "雨天锁定已开启，长按右下角 2 秒解锁", Toast.LENGTH_LONG).show();
    }

    private void disableRainLock() {
        if (rainOverlay != null) {
            rootFrame.removeView(rainOverlay);
            rainOverlay = null;
            Toast.makeText(this, "已解锁", Toast.LENGTH_SHORT).show();
        }
    }

    // ================= 0-50 timer =================
    private void armTimer() {
        if (engine.speedKmh > 3) {
            Toast.makeText(this, "请先停车再开始 0-50 计时", Toast.LENGTH_SHORT).show();
            return;
        }
        timerState = 1;
        statusStr = "0-50 已就绪，起步自动计时…";
        Toast.makeText(this, "0-50 计时就绪，起步即开始", Toast.LENGTH_SHORT).show();
    }

    private void checkTimer() {
        if (timerState == 1 && engine.speedKmh >= 2) {
            timerState = 2;
            timerStartMs = System.currentTimeMillis();
        } else if (timerState == 2) {
            if (engine.speedKmh >= 50) {
                lastTimerResult = (System.currentTimeMillis() - timerStartMs) / 1000f;
                timerState = 0;
                float best = Prefs.best050(this);
                if (best == 0 || lastTimerResult < best) Prefs.setBest050(this, lastTimerResult);
                statusStr = String.format(Locale.US, "0-50 km/h：%.2f 秒（最佳 %.2f 秒）", lastTimerResult, Prefs.best050(this));
                speak(String.format(Locale.CHINA, "零到五十，%.1f秒", lastTimerResult));
            } else if (engine.speedKmh < 1
                    && System.currentTimeMillis() - timerStartMs > 3000) {
                timerState = 0;
                statusStr = "计时已取消";
            }
        }
    }

    // ================= overspeed + TTS =================
    private void initTts() {
        try {
            tts = new TextToSpeech(this, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    int r = tts.setLanguage(Locale.CHINA);
                    ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
                }
            });
        } catch (Exception ignored) {}
    }

    private void speak(String text) {
        if (ttsReady && tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "emotodash");
    }

    private void checkOverspeed() {
        int limit = Prefs.overspeedKmh(this);
        if (engine.speedKmh > limit && Prefs.ttsEnabled(this)) {
            long now = System.currentTimeMillis();
            if (now - lastOverspeedTtsMs > 30000) {
                lastOverspeedTtsMs = now;
                speak("已超速，请减速。当前" + Math.round(engine.speedKmh) + "公里每小时");
            }
        }
    }

    // ================= sensors: lean / pitch / G =================
    // Lean from TYPE_ROTATION_VECTOR remapped to screen axes (v1.2 fix:
    // v1.1 used raw device-axis gravity, which reads ~90-131 deg on a
    // landscape-mounted phone). See LeanMath for the convention.
    private void registerSensors() {
        try {
            sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
            if (sensorManager == null) return;
            Sensor rot = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            Sensor grav = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
            Sensor accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            Sensor linear = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
            if (rot != null) {
                sensorManager.registerListener(this, rot, SensorManager.SENSOR_DELAY_GAME);
            } else if (grav != null) {
                sensorManager.registerListener(this, grav, SensorManager.SENSOR_DELAY_GAME);
            } else if (accel != null) {
                sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
            }
            // 100 Hz linear accel: IMU-led speed integration (v2.18)
            if (linear != null) sensorManager.registerListener(this, linear, 10000);
            else if (accel != null && (rot != null || grav != null))
                sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        } catch (Throwable ignored) {}
    }

    private void unregisterSensors() {
        try {
            if (sensorManager != null) sensorManager.unregisterListener(this);
        } catch (Throwable ignored) {}
    }

    private int displayRotation() {
        try {
            Display d = getWindowManager().getDefaultDisplay();
            return d == null ? Surface.ROTATION_90 : d.getRotation();
        } catch (Throwable t) {
            return Surface.ROTATION_90;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e == null || e.values == null) return;
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_GRAVITY
                || (type == Sensor.TYPE_ACCELEROMETER && !gravityInit)) {
            float alpha = type == Sensor.TYPE_GRAVITY ? 0.25f : 0.08f;
            for (int i = 0; i < 3 && i < e.values.length; i++) {
                gravity[i] = gravityInit ? gravity[i] + alpha * (e.values[i] - gravity[i]) : e.values[i];
            }
            gravityInit = true;
        }
        float g = smoothedG;
        if (type == Sensor.TYPE_LINEAR_ACCELERATION && e.values.length >= 3) {
            float mag = (float) Math.sqrt(e.values[0] * e.values[0]
                    + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f;
            smoothedG += 0.2f * (mag - smoothedG);
            g = smoothedG;
            // v2.17: project linear accel onto the heading axis
            // (world = R * device; forward = east*sinAz + north*cosAz)
            // for instant throttle/brake response in speed prediction
            // and particle envelope. Fusion deadband guards tilt.
            if (leanSensorReady && compassDeg >= 0) {
                float wx = rotMatrix[0] * e.values[0]
                        + rotMatrix[1] * e.values[1]
                        + rotMatrix[2] * e.values[2];
                float wy = rotMatrix[3] * e.values[0]
                        + rotMatrix[4] * e.values[1]
                        + rotMatrix[5] * e.values[2];
                double az = Math.toRadians(compassDeg);
                engine.onForwardAccel((float) (wx * Math.sin(az)
                        + wy * Math.cos(az)));
            }
        } else if (type == Sensor.TYPE_ACCELEROMETER && gravityInit && e.values.length >= 3) {
            float dx = e.values[0] - gravity[0], dy = e.values[1] - gravity[1], dz = e.values[2] - gravity[2];
            float mag = (float) Math.sqrt(dx * dx + dy * dy + dz * dz) / 9.81f;
            smoothedG += 0.2f * (mag - smoothedG);
            g = smoothedG;
        }

        float rawLean, rawPitch;
        boolean valid;
        if (type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMatrix, e.values);
            int xAxis, yAxis;
            switch (displayRotation()) {
                case Surface.ROTATION_0:
                    xAxis = SensorManager.AXIS_X; yAxis = SensorManager.AXIS_Y; break;
                case Surface.ROTATION_180:
                    xAxis = SensorManager.AXIS_MINUS_X; yAxis = SensorManager.AXIS_MINUS_Y; break;
                case Surface.ROTATION_270:
                    xAxis = SensorManager.AXIS_MINUS_Y; yAxis = SensorManager.AXIS_X; break;
                case Surface.ROTATION_90:
                default:
                    xAxis = SensorManager.AXIS_Y; yAxis = SensorManager.AXIS_MINUS_X; break;
            }
            if (!SensorManager.remapCoordinateSystem(rotMatrix, xAxis, yAxis, remapped)) return;
            float[] orient = new float[3];
            SensorManager.getOrientation(remapped, orient);
            float az = (float) Math.toDegrees(orient[0]);
            compassDeg = ((az % 360f) + 360f) % 360f;
            float[] lp = LeanMath.leanPitchFromMatrix(remapped);
            rawLean = lp[0]; rawPitch = lp[1]; valid = lp[2] > 0.5f;
            leanSensorReady = true;
        } else if ((type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_ACCELEROMETER)
                && gravityInit && !leanSensorReady) {
            // Fallback (no rotation-vector sensor): gravity sensor reports
            // the up direction in device coords; rotate into screen coords
            // for the current display rotation, then same LeanMath.
            float[] up = deviceUpToScreen(gravity[0], gravity[1], gravity[2]);
            float norm = (float) Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]);
            if (norm < 1f) return;
            float[] lp = LeanMath.leanPitchFromUp(up[0] / norm, up[1] / norm, up[2] / norm);
            rawLean = lp[0]; rawPitch = lp[1]; valid = lp[2] > 0.5f;
            leanSensorReady = true;
        } else {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastSensorUiMs < 50) return; // 20 Hz is plenty
        lastSensorUiMs = now;
        float lean = LeanMath.calibratedLean(rawLean, Prefs.leanCalTheta(this));
        float pitch = LeanMath.calibratedPitch(rawPitch, Prefs.leanCalPitch(this));
        if (!leanSmoothInit || !valid) {
            smoothedLean = lean; smoothedPitch = pitch; leanSmoothInit = true;
        } else {
            smoothedLean += 0.35f * LeanMath.wrapDeg(lean - smoothedLean);
            smoothedPitch += 0.35f * LeanMath.wrapDeg(pitch - smoothedPitch);
        }
        engine.onLeanG(smoothedLean, smoothedPitch, g, valid, rawLean, rawPitch);
    }

    /** Device-axis vector -> screen-axis vector for the display rotation. */
    private float[] deviceUpToScreen(float x, float y, float z) {
        switch (displayRotation()) {
            case Surface.ROTATION_90:  return new float[]{y, -x, z};
            case Surface.ROTATION_180: return new float[]{-x, -y, z};
            case Surface.ROTATION_270: return new float[]{-y, x, z};
            case Surface.ROTATION_0:
            default:                   return new float[]{x, y, z};
        }
    }

    private void calibrateLean() {
        if (!engine.leanValid) {
            Toast.makeText(this, "传感器未就绪：等倾角显示正常、车身扶正后再校准",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Prefs.setLeanCal(this, engine.rawLeanDeg, engine.rawPitchDeg);
        engine.onLeanCalibrated(); // upright+still: snap IMU bias
        engine.maxLeanL = 0; engine.maxLeanR = 0;
        leanSmoothInit = false;
        Toast.makeText(this, "倾角已校准为 0°（请保持车身扶正、手机固定）", Toast.LENGTH_LONG).show();
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    // ================= privacy + permissions =================
    public void showPrivacyDialog() {
        new GlassDialog(this).title("隐私说明")
                .message("电摩仪表使用你的位置信息显示速度、里程并记录骑行轨迹，数据保存在本机。\n\n"
                        + "地图、定位地址、天气与周边搜索由高德地图 SDK 提供；同意后，高德 SDK 会按其隐私政策处理位置等信息以提供这些服务。"
                        + "还没有高德 Key 时，同意后会先用备用地图（OpenTopoMap 等图源，可在设置/地图上切换）："
                        + "应用会向所选图源服务器请求你所在区域的地图瓦片（对方能看到请求的大致区域与 IP），填上 Key 后自动切换高德地图。"
                        + "不同意也可以正常使用仪表盘与轨迹记录，只是地图等联网服务不可用。\n\n"
                        + "骑行中请勿操作手机，注意安全。")
                .positive("同意", () -> {
                    Prefs.setPrivacy(this, true);
                    App.applyGaodePrivacyAndKey(this);
                    recreate(); // new instance requests permissions in onCreate
                })
                .negative("不同意，仅用仪表盘", () -> {
                    Prefs.setPrivacy(this, false);
                    App.applyGaodePrivacyAndKey(this);
                    requestPermissionsIfNeeded();
                    updateTelemetryViews();
                })
                .cancelable(false)
                .widthFrac(0.72f)
                .show();
    }

    private void requestPermissionsIfNeeded() {
        java.util.List<String> need = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            Toast.makeText(this, "需要定位权限才能显示速度与记录轨迹", Toast.LENGTH_LONG).show();
            requestPermissions(need.toArray(new String[0]), 100);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (engine.hasLocationPermission()) {
            engine.startGps();
            if (Prefs.dashMode(this) == 0 && !mapResumed) {
                mapPane.onResume(); mapResumed = true;
            }
        } else {
            Toast.makeText(this, "未授予定位权限：速度/里程不可用，可在系统设置中开启", Toast.LENGTH_LONG).show();
        }
        updateTelemetryViews();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 43 && resultCode == RESULT_OK && data != null) {
            String action = data.getStringExtra("action");
            if ("rainlock".equals(action)) enableRainLock();
            else if ("timer050".equals(action)) armTimer();
            else if ("calibrate".equals(action)) calibrateLean();
            else if ("poi".equals(action)) showPoiMenu();
            else if ("demo".equals(action)) startDemo();
            return;
        }
        if (requestCode == 42 && resultCode == RESULT_OK && data != null) {
            double lat = data.getDoubleExtra("dest_lat", 0);
            double lon = data.getDoubleExtra("dest_lon", 0);
            String name = data.getStringExtra("dest_name");
            if (lat != 0 && lon != 0) mapPane.showDestination(lat, lon, name == null ? "目的地" : name);
        }
    }

    // ================= MapPane.Host =================
    @Override public void onAddress(String address) {
        runOnUiThread(() -> addressStr = address);
    }
    @Override public void onWeather(String text) {
        runOnUiThread(() -> weatherStr = text);
    }
    @Override public void openSettings() {
        safeStart(new Intent(this, SettingsActivity.class));
    }

    private void safeStart(Intent i) {
        try { startActivity(i); }
        catch (Throwable t) {
            Toast.makeText(this, "无法打开：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void safeStartForResult(Intent i, int code) {
        try { startActivityForResult(i, code); }
        catch (Throwable t) {
            Toast.makeText(this, "无法打开：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
    @Override public void showPrivacy() { showPrivacyDialog(); }
}
