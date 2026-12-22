package com.xiaonongxingchen.emotodash;

import android.media.audiofx.Visualizer;
import android.os.SystemClock;

/**
 * v2.37 real drum-beat detection for the sonic-wave layer.
 * Visualizer on the output mix (audio session 0) captures FFT
 * frames; MusicState.BeatDetector watches low-band (40-180Hz)
 * energy peaks — one drum hit = one wave ring.
 *
 * Privacy: requires RECORD_AUDIO (system requirement for
 * Visualizer), but analysis is LOCAL ONLY — frames are reduced
 * to a low-band energy number on the spot, nothing is recorded,
 * stored or uploaded. Settings → 音乐 → 音波鼓点来源 can choose
 * 不用录音 (simulated beat, permission never asked); if the
 * permission is denied or Visualizer is unavailable/silent,
 * callers fall back to the simulated rhythm automatically.
 */
public final class SonicAudio {
    private Visualizer viz;
    private final MusicState.BeatDetector detector =
            new MusicState.BeatDetector();
    private volatile int pendingBeats;
    private volatile float pendingStrength = 1f;
    private volatile boolean active;

    public boolean isActive() { return active; }

    /** Start capturing. Returns false (caller falls back to
     *  simulated beats) if Visualizer cannot be created/enabled
     *  — e.g. no permission, OEM restriction. Idempotent. */
    public synchronized boolean start() {
        if (active) return true;
        try {
            viz = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.max(range[0],
                    Math.min(1024, range[1]));
            viz.setCaptureSize(size);
            viz.setScalingMode(
                    Visualizer.SCALING_MODE_NORMALIZED);
            final int rateHz = viz.getSamplingRate() / 1000;
            viz.setDataCaptureListener(
                    new Visualizer.OnDataCaptureListener() {
                        @Override
                        public void onWaveFormDataCapture(
                                Visualizer v, byte[] waveform,
                                int samplingRate) {}
                        @Override
                        public void onFftDataCapture(
                                Visualizer v, byte[] fft,
                                int samplingRate) {
                            float e = MusicState.lowBandEnergy(
                                    fft, rateHz);
                            float st = detector.feed(e,
                                    SystemClock.uptimeMillis());
                            if (st > 0f) {
                                pendingStrength = st;
                                pendingBeats++;
                            }
                        }
                    },
                    Visualizer.getMaxCaptureRate(), false, true);
            viz.setEnabled(true);
            active = true;
            ErrorLog.log("sonic",
                    "visualizer started rateHz=" + rateHz);
            return true;
        } catch (Throwable t) {
            ErrorLog.log("sonic", "visualizer unavailable: "
                    + t.getClass().getSimpleName());
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        active = false;
        pendingBeats = 0;
        detector.reset();
        if (viz != null) {
            try { viz.setEnabled(false); } catch (Throwable ignored) {}
            try { viz.release(); } catch (Throwable ignored) {}
            viz = null;
        }
    }

    /** Beats detected since last drain (one wave ring each). */
    public int drainBeats() {
        int n = pendingBeats;
        pendingBeats = 0;
        return Math.min(n, 4);
    }

    public float lastStrength() { return pendingStrength; }
}
