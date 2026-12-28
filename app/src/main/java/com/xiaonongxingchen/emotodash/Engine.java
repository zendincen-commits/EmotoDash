package com.xiaonongxingchen.emotodash;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single owner of GPS + ride statistics. Started by the activity (foreground)
 * and kept alive by RideService while recording in background. Speed/position
 * always come from Android LocationManager, so the dashboard works with no
 * Gaode key at all.
 */
public class Engine implements LocationListener {
    public interface Listener { void onTelemetry(); }

    private static Engine instance;
    public static synchronized Engine get(Context c) {
        if (instance == null) instance = new Engine(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final LocationManager lm;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private boolean gpsStarted;
    private GnssStatus.Callback gnssCallback;

    // live telemetry
    public Location lastLoc;
    public double speedKmh;
    public float headingDeg = -1;
    public double altitudeM;
    public float accuracyM = -1;
    public int satsTotal, satsUsed;
    public long lastLocMs;

    // session stats
    public double tripM, odoM, maxSpeedKmh;
    public long movingMs, sessionStartMs = System.currentTimeMillis();
    /** Trip distance at which the average-speed clock was rebased.
     *  Average = (tripM - avgBaseTripM) / movingMs, all persisted
     *  together (v2.4 fix for the 726 km/h restart bug). */
    public double avgBaseTripM;
    private final MotionFilter motion = new MotionFilter();
    // v2.17 responsiveness: fused acceleration (GPS diff + IMU
    // longitudinal) driving lead-predicted display speed and the
    // effect envelope, instead of deriving accel from the laggy
    // display spring in the view layer.
    private float gpsAccelKmhS;
    private long imuAccelMs;
    private double prevFixSpeedKmh = -1;
    private long prevFixSpeedMs;
    // v2.18 IMU-led fusion: accelerometer integrates between GPS
    // fixes at sensor rate, GPS anchors drift. See SpeedFusion.
    private final SpeedFusion fusion = new SpeedFusion();
    private long lastImuFeedMs, lastImuCalSaveMs;
    public float accelKmhS() {
        boolean imuFresh = imuAccelMs != 0
                && System.currentTimeMillis() - imuAccelMs < 800;
        // v2.70: launch accel reaches particles immediately
        // (fusion itself gates parked vibration); the old
        // launch>0.5 gate hid the start animation.
        return fusion.accelKmhS(imuFresh);
    }
    /** IMU longitudinal acceleration (m/s^2, + = speeding up),
     *  fed by MainActivity at sensor rate from linear-acceleration
     *  projected on the heading axis. Integrates fused speed. */
    public void onForwardAccel(float ms2) {
        if (Float.isNaN(ms2) || Float.isInfinite(ms2)) return;
        long now = System.currentTimeMillis();
        float dt = lastImuFeedMs == 0 ? 0.02f
                : (now - lastImuFeedMs) / 1000f;
        lastImuFeedMs = now;
        imuAccelMs = now;
        fusion.onImu(ms2, dt, !stationary, Prefs.speedSensitivity(app));
    }
    /** Lean-calibration moment (upright + still): snap IMU bias. */
    public void onLeanCalibrated() {
        fusion.snapBiasToRest();
        Prefs.setImuCal(app, fusion.scale(), fusion.biasKmhS());
    }
    /** Display speed: IMU-integrated fused speed while the IMU is
     *  fresh (near follow-the-hand); GPS lead prediction as the
     *  fallback when sensors are unavailable. Parked hard 0. */
    public float displaySpeedKmh() {
        // v2.54: provisional IMU launch speed while GPS motion
        // proof is still pending — display only, stats/mileage
        // unchanged; decays to steady 0 if unconfirmed.
        if (stationary) return fusion.launchKmh();
        boolean imuFresh = imuAccelMs != 0
                && System.currentTimeMillis() - imuAccelMs < 1500;
        if (imuFresh && fusion.imuSeen()) return fusion.speedKmh();
        float age = lastLocMs == 0 ? 0f
                : (System.currentTimeMillis() - lastLocMs) / 1000f;
        return Sensitivity.predictSpeed((float) speedKmh, accelKmhS(),
                age, Prefs.speedSensitivity(app), true);
    }
    private long lastMovingTickMs;
    // accelerometer stillness (fed by onLeanG): EMA of linear-accel
    // magnitude deviation; parked phone ~0, riding vibration higher
    private float accelDevEma = -1f;
    public boolean stationary = true;
    private long lastPersistMs;

    // recording: 0 idle, 1 recording, 2 paused (manual)
    public int recState;
    public boolean autoPaused;
    public long rideId = -1, rideStartMs, ridePausedAccumMs, ridePauseStartMs;
    private double rideStartTripM, rideStartMovingMs, rideMaxSpeed;
    private Location lastPointLoc;
    private long lastPointMs, stillSinceMs;
    public final java.util.List<double[]> trackWgs = new java.util.ArrayList<>(); // {lat,lon}

    // lean / G (fed by activity sensors)
    public float leanDeg, pitchDeg, gForce;
    public float rawLeanDeg, rawPitchDeg;
    public boolean leanValid;
    public float maxLeanL, maxLeanR, maxG;
    public float rideMaxLeanL, rideMaxLeanR;
    public float rideMaxG;

    private Engine(Context app) {
        this.app = app;
        lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        odoM = Prefs.odoM(app);
        if (Prefs.resetTripOnLaunch(app)) {
            // v2.27: 本次行程每次重进从零开始 (user: 重进还是旧
            // 数据) — trip/avg/max/duration zeroed, total odo and
            // ride history kept; stale inconsistent leftovers go
            // with it. Page switches never reset (see MainActivity
            // fresh-create guard + recording guard).
            tripM = 0; movingMs = 0; maxSpeedKmh = 0;
            avgBaseTripM = 0;
            sessionStartMs = System.currentTimeMillis();
        } else {
            tripM = Prefs.tripM(app);
            movingMs = Prefs.tripMovingMs(app);
            maxSpeedKmh = Prefs.tripMaxKmh(app);
            avgBaseTripM = Prefs.avgBaseTripM(app);
        }
        if (!(maxSpeedKmh >= 0) || maxSpeedKmh > 220) maxSpeedKmh = 0;
        // v2.5 storage reconciliation: trip must never exceed total
        // odo (user screenshot: trip 1.24 km > odo 1.2 km). Raise odo
        // to at least trip and persist, so old data self-corrects.
        double[] rec = DashMath.reconcileDistances(tripM, odoM);
        tripM = rec[0]; odoM = rec[1];
        // Correct dirty/pre-v2.4 stats instead of displaying them:
        // old installs persisted trip distance but not the moving
        // clock, so the first average after a restart divided the
        // whole trip by a few seconds (user screenshot: 726 km/h).
        if (avgBaseTripM < 0 || avgBaseTripM > tripM
                || DashMath.tripStatsImplausible(
                        tripM - avgBaseTripM, movingMs, maxSpeedKmh)) {
            avgBaseTripM = tripM;
            movingMs = 0;
            if (maxSpeedKmh > 180) maxSpeedKmh = 0;
        }
        fusion.restoreCalibration(Prefs.imuScale(app), Prefs.imuBias(app));
        persistStats();
    }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }
    private void notifyListeners() { for (Listener l : listeners) l.onTelemetry(); }

    public boolean hasLocationPermission() {
        return app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public synchronized void startGps() {
        if (gpsStarted || lm == null || !hasLocationPermission()) return;
        // GPS restart (return from background/settings): the first
        // fix after the gap must not count as a jump.
        motion.reanchor();
        if (!motion.isMoving()) speedKmh = 0;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                // 200 ms request: most chipsets still deliver ~1 Hz,
                // some deliver faster; minTime only ever gates, and
                // every extra fix directly cuts display latency.
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 200, 0, this, Looper.getMainLooper());
        } catch (Exception ignored) {}
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, this, Looper.getMainLooper());
        } catch (Exception ignored) {}
        try {
            gnssCallback = new GnssStatus.Callback() {
                @Override public void onSatelliteStatusChanged(GnssStatus status) {
                    satsTotal = status.getSatelliteCount();
                    int used = 0;
                    for (int i = 0; i < satsTotal; i++) if (status.usedInFix(i)) used++;
                    satsUsed = used;
                }
            };
            if (Build.VERSION.SDK_INT >= 30) {
                lm.registerGnssStatusCallback(app.getMainExecutor(), gnssCallback);
            } else {
                @SuppressWarnings("deprecation")
                boolean ok = lm.registerGnssStatusCallback(gnssCallback, new Handler(Looper.getMainLooper()));
            }
        } catch (Exception ignored) {}
        gpsStarted = true;
    }

    public synchronized void stopGpsIfIdle() {
        if (recState != 0) return; // service keeps it alive while recording
        if (!gpsStarted || lm == null) return;
        try { lm.removeUpdates(this); } catch (Exception ignored) {}
        try { if (gnssCallback != null) lm.unregisterGnssStatusCallback(gnssCallback); } catch (Exception ignored) {}
        gpsStarted = false;
    }

    /** Page switch (pure <-> map): re-anchor so the position jump
     *  across the switch counts for nothing (v2.10). */
    public void reanchor() {
        motion.reanchor();
        lastPointLoc = lastLoc;
        if (!motion.isMoving()) speedKmh = 0;
    }

    @Override
    public void onLocationChanged(Location loc) {
        if (loc == null) return;
        long now = System.currentTimeMillis();
        boolean gpsProvider = LocationManager.GPS_PROVIDER.equals(loc.getProvider());
        // Prefer GPS fixes; accept network only if GPS is stale.
        if (!gpsProvider && lastLoc != null
                && LocationManager.GPS_PROVIDER.equals(lastLoc.getProvider())
                && now - lastLocMs < 5000) return;

        double gpsSpd = loc.hasSpeed() ? loc.getSpeed() * 3.6
                : Double.NaN;
        accuracyM = loc.hasAccuracy() ? loc.getAccuracy() : -1;
        if (loc.hasAltitude()) altitudeM = loc.getAltitude();

        // v2.10 stationary/drift filter: parked wander inside the
        // accuracy radius (user screenshot: ±30-42 m, 0 sats, fake
        // 8 km/h, trip growing while switching pages) counts for
        // nothing; motion must be proven before speed/distance/max
        // move. See MotionFilter for the confirmation rules.
        motion.setConfirmFixes(Sensitivity.confirmFixes(
                Prefs.speedSensitivity(app)));
        boolean accelKnown = accelDevEma >= 0;
        boolean accelStill = accelKnown && accelDevEma < 0.035f;
        MotionFilter.Result mr = motion.onFix(loc.getLatitude(),
                loc.getLongitude(), accuracyM, satsUsed, gpsSpd,
                accelStill, accelKnown, now);
        double spd = mr.speedKmh;
        speedKmh = spd;
        stationary = !mr.moving;
        // GPS-difference acceleration with sensitivity-chosen tau
        // (was: derived in DashView from the display spring with a
        // fixed 0.35 s layer on top of the spring lag).
        if (mr.moving && prevFixSpeedKmh >= 0 && prevFixSpeedMs != 0) {
            float dtFix = (now - prevFixSpeedMs) / 1000f;
            // v2.72: GPS-difference accel smoothed over ~1.2 s
            // and clamped — fix-to-fix speed sawtooth otherwise
            // injects fake decel spikes into the brake effect.
            gpsAccelKmhS = DashMath.clamp(DashMath.accelStep(gpsAccelKmhS,
                    (float) prevFixSpeedKmh, (float) spd, dtFix,
                    Math.max(1.2f,
                            Sensitivity.accelTau(Prefs.speedSensitivity(app)))),
                    -18f, 18f);
        } else if (!mr.moving) {
            gpsAccelKmhS = 0f;
        }
        prevFixSpeedKmh = mr.moving ? spd : -1;
        prevFixSpeedMs = now;
        // v2.18: GPS anchors the IMU-integrated speed + learns
        // axis scale/bias; persist calibration at most 1/min.
        fusion.onGps((float) spd, accuracyM, mr.moving,
                Prefs.speedSensitivity(app), gpsAccelKmhS,
                (float) gpsSpd);
        if (now - lastImuCalSaveMs > 60000) {
            lastImuCalSaveMs = now;
            Prefs.setImuCal(app, fusion.scale(), fusion.biasKmhS());
        }
        if (mr.moving && loc.hasBearing() && spd > 2)
            headingDeg = loc.getBearing();
        if (mr.distanceM > 0) {
            tripM += mr.distanceM;
            odoM += mr.distanceM;
        }

        if (mr.moving) {
            if (lastMovingTickMs != 0)
                movingMs += Math.min(5000, now - lastMovingTickMs);
            lastMovingTickMs = now;
        } else {
            lastMovingTickMs = 0;
        }
        if (mr.recordableKmh > maxSpeedKmh)
            maxSpeedKmh = mr.recordableKmh;
        if (recState == 1 && mr.recordableKmh > rideMaxSpeed)
            rideMaxSpeed = mr.recordableKmh;

        // auto-pause
        if (recState == 1 && Prefs.autoPause(app)) {
            if (!mr.moving) {
                if (stillSinceMs == 0) stillSinceMs = now;
                else if (now - stillSinceMs > 10000) autoPaused = true;
            } else {
                stillSinceMs = 0;
                if (spd > 3) autoPaused = false;
            }
        }

        // track recording (only confirmed-moving points, so parked
        // wander never scribbles on the track)
        if (recState == 1 && !autoPaused && mr.moving
                && accuracyM >= 0 && accuracyM <= 60) {
            boolean far = lastPointLoc == null
                    || lastPointLoc.distanceTo(loc) >= 5;
            boolean old = now - lastPointMs >= 5000;
            if (far || old) {
                trackWgs.add(new double[]{loc.getLatitude(),
                        loc.getLongitude()});
                if (rideId > 0) RideStore.get(app).addPoint(rideId,
                        loc.getLatitude(), loc.getLongitude(),
                        now, spd, altitudeM, leanValid ? leanDeg : Double.NaN);
                lastPointLoc = loc;
                lastPointMs = now;
            }
        }

        lastLoc = loc;
        lastLocMs = now;
        if (now - lastPersistMs > 5000) {
            lastPersistMs = now;
            persistStats();
        }
        notifyListeners();
    }

    private void persistStats() {
        double[] rec = DashMath.reconcileDistances(tripM, odoM);
        tripM = rec[0]; odoM = rec[1];
        Prefs.saveTripStats(app, odoM, tripM, movingMs, maxSpeedKmh,
                avgBaseTripM);
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) { startGps(); }
    @Override public void onProviderDisabled(String p) { notifyListeners(); }

    public double avgMovingKmh() {
        return DashMath.avgSpeedKmh(
                Math.max(0, tripM - avgBaseTripM), movingMs, maxSpeedKmh);
    }

    public long rideElapsedMs() {
        if (recState == 0) return 0;
        long paused = ridePausedAccumMs + (recState == 2 ? System.currentTimeMillis() - ridePauseStartMs : 0);
        return Math.max(0, System.currentTimeMillis() - rideStartMs - paused);
    }

    public double rideDistanceM() { return Math.max(0, tripM - rideStartTripM); }

    public void startRide() {
        if (recState != 0) return;
        recState = 1;
        autoPaused = false;
        stillSinceMs = 0;
        rideStartMs = System.currentTimeMillis();
        ridePausedAccumMs = 0;
        rideStartTripM = tripM;
        rideStartMovingMs = movingMs;
        rideMaxSpeed = 0;
        rideMaxLeanL = 0; rideMaxLeanR = 0; rideMaxG = 0;
        trackWgs.clear();
        lastPointLoc = null; lastPointMs = 0;
        rideId = RideStore.get(app).createRide(rideStartMs);
        startGps();
        notifyListeners();
    }

    public void pauseRide() {
        if (recState != 1) return;
        recState = 2;
        ridePauseStartMs = System.currentTimeMillis();
        notifyListeners();
    }

    public void resumeRide() {
        if (recState != 2) return;
        ridePausedAccumMs += System.currentTimeMillis() - ridePauseStartMs;
        recState = 1;
        notifyListeners();
    }

    /** Stops recording, persists summary, returns finished ride id (or -1). */
    public long stopRide() {
        if (recState == 0) return -1;
        long id = rideId;
        long duration = rideElapsedMs();
        long moving = Math.max(0, movingMs - (long) rideStartMovingMs);
        double dist = rideDistanceM();
        double avg = DashMath.avgSpeedKmh(dist, moving, rideMaxSpeed);
        if (id > 0) RideStore.get(app).finishRide(id, System.currentTimeMillis(), dist, duration,
                moving, avg, rideMaxSpeed, rideMaxLeanL, rideMaxLeanR, rideMaxG);
        recState = 0;
        autoPaused = false;
        rideId = -1;
        persistStats();
        notifyListeners();
        return id;
    }

    /** v2.27: re-entering the app (fresh MainActivity, process
     *  may still be alive) zeroes 本次行程 — but never mid-ride:
     *  an active/paused recording keeps its counters. */
    public void resetTripForLaunch() {
        if (recState != 0) return;
        resetTrip();
    }

    public void resetTrip() {
        tripM = 0; maxSpeedKmh = 0; movingMs = 0; avgBaseTripM = 0;
        sessionStartMs = System.currentTimeMillis();
        maxLeanL = 0; maxLeanR = 0; maxG = 0;
        if (recState == 0) trackWgs.clear();
        persistStats();
        notifyListeners();
    }

    public void resetOdo() {
        // Keep the invariant trip <= odo: resetting the total also
        // resets the trip counters (v2.5 reconciliation).
        odoM = 0;
        tripM = 0; maxSpeedKmh = 0; movingMs = 0; avgBaseTripM = 0;
        persistStats();
        notifyListeners();
    }

    /** Called by activity sensor callbacks (throttled there). */
    private float leanCandidate;
    private int leanCandidateCount;

    public void onLeanG(float lean, float pitch, float g, boolean valid,
                        float rawLean, float rawPitch) {
        leanValid = valid;
        rawLeanDeg = rawLean; rawPitchDeg = rawPitch;
        float clamped = valid ? Math.max(-LeanMath.MAX_PLAUSIBLE_LEAN,
                Math.min(LeanMath.MAX_PLAUSIBLE_LEAN, lean)) : 0f;
        // v2.10 dead zone: parked small jitter (<0.6 deg steps while
        // stationary) does not move the displayed lean around.
        if (!valid) leanDeg = 0f;
        else if (stationary && Math.abs(clamped - leanDeg) < 0.6f) {
            // hold
        } else leanDeg = clamped;
        pitchDeg = Math.max(-60f, Math.min(60f, pitch));
        gForce = g;
        if (g >= 0 && g < 5) {
            float dev = Math.abs(g - 0.03f);
            accelDevEma = accelDevEma < 0 ? dev
                    : accelDevEma + 0.04f * (dev - accelDevEma);
        }
        maxLeanL = LeanMath.sanitizeMaxLean(maxLeanL);
        maxLeanR = LeanMath.sanitizeMaxLean(maxLeanR);
        rideMaxLeanL = LeanMath.sanitizeMaxLean(rideMaxLeanL);
        rideMaxLeanR = LeanMath.sanitizeMaxLean(rideMaxLeanR);
        // Max lean: require the lean to be sustained (~3 samples at
        // 20 Hz) near the candidate value, so a single sensor spike
        // while handling the phone never becomes the recorded max.
        if (LeanMath.recordable(leanDeg, valid) && !stationary) {
            if (Math.abs(leanDeg - leanCandidate) < 3f) leanCandidateCount++;
            else { leanCandidate = leanDeg; leanCandidateCount = 1; }
            if (leanCandidateCount >= 3) {
                if (leanDeg < 0) { maxLeanL = Math.max(maxLeanL, -leanDeg); if (recState == 1) rideMaxLeanL = Math.max(rideMaxLeanL, -leanDeg); }
                else { maxLeanR = Math.max(maxLeanR, leanDeg); if (recState == 1) rideMaxLeanR = Math.max(rideMaxLeanR, leanDeg); }
            }
        } else {
            leanCandidateCount = 0;
        }
        if (g >= 0 && g < 5) {
            maxG = Math.max(maxG, g);
            if (recState == 1 && !stationary) rideMaxG = Math.max(rideMaxG, g);
        }
    }
}
