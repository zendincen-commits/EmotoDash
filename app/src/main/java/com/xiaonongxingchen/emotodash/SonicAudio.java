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
    // v2.40: only the LATEST beat is kept, with its time.
    // The old counter accumulated while the music page was
    // closed (Visualizer keeps running, nobody drains) and
    // re-entering released them all at once （重进一股脑全放）.
    private volatile boolean pendingBeat;
    private volatile long pendingAtMs;
    private volatile float pendingStrength = 1f;
    private volatile boolean active;
    private volatile float[] latestBands;
    private volatile long bandsAtMs;
    private int statDiscarded, statCoalesced;
    private long statLastLogMs;
    // v2.69: last FFT frame that carried any sound; a
    // playing song with silentSec climbing = muted capture
    // (simulated fallback engages, see SonicFx)
    private volatile long lastAudibleMs;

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
                            // v2.42 spectral-shape gate: kick
                            // is low-dominant; other
                            // instruments must not fire waves
                            float[] bands = MusicState
                                    .bandEnergies(fft, rateHz);
                            latestBands = MusicState
                                    .spectrumBands(fft, rateHz);
                            bandsAtMs = SystemClock
                                    .uptimeMillis();
                            float bandPeak = 0f;
                            for (float bv : latestBands)
                                bandPeak = Math.max(bandPeak, bv);
                            if (bandPeak >= MusicState.SonicFx
                                    .SILENT_BAND_PEAK)
                                lastAudibleMs = bandsAtMs;
                            long now = SystemClock.uptimeMillis();
                            float st = detector.feedFrame(
                                    bands[0], bands[1], bands[2],
                                    now);
                            if (st > 0f) {
                                if (pendingBeat) statCoalesced++;
                                pendingStrength = st;
                                pendingAtMs = now;
                                pendingBeat = true;
                            }
                            // v2.40 hit-rate log (~every 10s)
                            if (now - statLastLogMs >= 10000) {
                                statLastLogMs = now;
                                ErrorLog.log("sonic",
                                        "stats frames=" + detector.feeds
                                        + " hits=" + detector.hits
                                        + " peakE=" + String.format(
                                                java.util.Locale.US,
                                                "%.3f",
                                                detector.peakEnergy)
                                        + " discarded=" + statDiscarded
                                        + " coalesced=" + statCoalesced
                                        + " rejectedOther="
                                        + detector.rejectedOther
                                        + " silentSec=" + (lastAudibleMs == 0
                                                ? -1 : (now - lastAudibleMs) / 1000)
                                        + " bands=" + bandsText());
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

    /** v2.51 diagnostic: latest 8 spectrum band values,
     *  so a flat/no-分频 report can be checked in the log. */
    private String bandsText() {
        float[] b = latestBands;
        if (b == null) return "none";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.US,
                    "%.2f", b[i]));
        }
        return sb.toString();
    }

    /** Fresh spectrum bands for glow segments, else null. */
    public float[] bandsIfFresh() {
        float[] b = latestBands;
        if (b == null || !active) return null;
        return SystemClock.uptimeMillis() - bandsAtMs <= 600
                ? b : null;
    }

    public synchronized void stop() {
        active = false;
        lastAudibleMs = 0;
        latestBands = null;
        pendingBeat = false;
        statDiscarded = 0; statCoalesced = 0; statLastLogMs = 0;
        detector.reset();
        if (viz != null) {
            try { viz.setEnabled(false); } catch (Throwable ignored) {}
            try { viz.release(); } catch (Throwable ignored) {}
            viz = null;
        }
    }

    /** 1 if a FRESH beat (<=350ms old) is waiting, else 0.
     *  Stale beats from while the page was closed are
     *  discarded, never released in a burst on re-enter. */
    public int drainBeats() {
        if (!pendingBeat) return 0;
        pendingBeat = false;
        if (SystemClock.uptimeMillis() - pendingAtMs > 350) {
            statDiscarded++;
            return 0;
        }
        return 1;
    }

    /** Drop any waiting beat (page re-enter starts clean). */
    public void clearPending() { pendingBeat = false; }

    /** v2.40 track changed: per-song drum calibration
     *  restarts （每一首歌鼓都不一样） + drop waiting beat. */
    public void onTrackChanged() {
        pendingBeat = false;
        detector.songReset();
        statDiscarded = 0; statCoalesced = 0; statLastLogMs = 0;
        ErrorLog.log("sonic", "track changed, drum baseline reset");
    }

    public float lastStrength() { return pendingStrength; }
}
