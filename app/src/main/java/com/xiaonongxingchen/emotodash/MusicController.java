package com.xiaonongxingchen.emotodash;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.List;

/**
 * Music mini-page data source (v2.11).
 *
 * Reads the currently playing app through MediaSessionManager
 * (requires the same notification access the traffic-light card
 * uses — getActiveSessions takes our NotificationListenerService
 * component). Only the active media session is read: title, artist,
 * album art, duration, playback state/position, and a lyric line
 * ONLY when one actually exists in the metadata or in that same
 * app's own notification (see MusicState.pickLyric). Nothing is
 * stored or transmitted; other apps' notifications are never read.
 *
 * Transport controls drive the real playing app. When notification
 * access is missing, {@link #accessGranted} is false and the UI
 * shows the grant shortcut instead.
 */
public final class MusicController {
    public interface Listener { void onMusicChanged(); }

    // snapshot read by the view every frame
    public boolean accessGranted;
    public boolean hasSession;
    public String title = "", artist = "", album = "", lyric;
    // v2.14: full lyric lines when the metadata really carries
    // them (LRC/plain multi-line); empty = current-line only
    public String[] lyricLines = new String[0];
    public long[] lyricTimes = new long[0];
    public boolean canSeek;
    public Bitmap art;
    // v2.15: glow colour sampled from the album art dominant hue
    public int waveColor = MusicState.WAVE_FALLBACK;
    public boolean playing;
    public long durationMs = -1;
    public long basePosMs;
    public float playSpeed;
    public long baseAtMs;          // SystemClock.elapsedRealtime base
    public String appLabel = "";

    private final Context ctx;
    private final ComponentName listenerComponent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaSessionManager sessionManager;
    private MediaController controller;
    private Listener listener;
    private boolean started;
    // v2.15 raw metadata fields, resolved against the playing
    // app's notification title in readLyric (some players put the
    // current lyric line in the title field)
    private String rawTitle, rawDisplayTitle, rawArtist,
            rawAlbumArtist, rawDisplaySubtitle, rawMetaLyric;
    private Bitmap sampledArt;
    private String lastIdentity = ""; // pkg|title|artist (v2.25)
    private final java.util.List<String> metaTextCandidates =
            new java.util.ArrayList<>();

    private final MediaSessionManager.OnActiveSessionsChangedListener
            sessionsListener = controllers -> attach(controllers);

    private final MediaController.Callback callback =
            new MediaController.Callback() {
                @Override public void onMetadataChanged(MediaMetadata m) {
                    readMetadata(m);
                    notifyChanged();
                }
                @Override public void onPlaybackStateChanged(PlaybackState s) {
                    readState(s);
                    notifyChanged();
                }
                @Override public void onSessionDestroyed() {
                    refresh();
                }
            };

    public MusicController(Context c) {
        ctx = c.getApplicationContext();
        listenerComponent = new ComponentName(ctx,
                NaviNotificationListener.class);
    }

    public void setListener(Listener l) { listener = l; }

    /** Begin watching sessions (call when the music page opens /
     *  activity resumes). Safe to call repeatedly. */
    public void start() {
        if (started) { refresh(); return; }
        started = true;
        NaviNotificationListener.musicPing = pkg -> {
            if (controller != null
                    && pkg != null
                    && pkg.equals(controller.getPackageName())) {
                handler.post(() -> { readLyric(); notifyChanged(); });
            }
        };
        try {
            sessionManager = (MediaSessionManager)
                    ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessionManager != null) {
                sessionManager.addOnActiveSessionsChangedListener(
                        sessionsListener, listenerComponent, handler);
            }
        } catch (Throwable ignored) {}
        refresh();
    }

    public void stop() {
        started = false;
        NaviNotificationListener.musicPing = null;
        try {
            if (sessionManager != null)
                sessionManager.removeOnActiveSessionsChangedListener(
                        sessionsListener);
        } catch (Throwable ignored) {}
        detach();
    }

    /** Re-query active sessions now (also the access check:
     *  getActiveSessions throws SecurityException without
     *  notification access). */
    public void refresh() {
        List<MediaController> list = null;
        try {
            if (sessionManager == null)
                sessionManager = (MediaSessionManager)
                        ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessionManager != null)
                list = sessionManager.getActiveSessions(listenerComponent);
            accessGranted = true;
        } catch (SecurityException se) {
            accessGranted = false;
        } catch (Throwable ignored) {}
        attach(list);
    }

    private void attach(List<MediaController> list) {
        MediaController best = pick(list);
        if (best != null && controller != null
                && best.getSessionToken().equals(controller.getSessionToken())) {
            // same session: just re-read (lyric line may have moved)
            readAll();
            notifyChanged();
            return;
        }
        detach();
        controller = best;
        if (controller != null) {
            try { controller.registerCallback(callback, handler); }
            catch (Throwable ignored) {}
        }
        readAll();
        notifyChanged();
    }

    /** Prefer a playing session, else the first with metadata. */
    private MediaController pick(List<MediaController> list) {
        if (list == null || list.isEmpty()) return null;
        MediaController fallback = null;
        for (MediaController mc : list) {
            try {
                if (mc.getPackageName().equals(ctx.getPackageName()))
                    continue;
                PlaybackState s = mc.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING)
                    return mc;
                if (fallback == null && mc.getMetadata() != null)
                    fallback = mc;
            } catch (Throwable ignored) {}
        }
        return fallback != null ? fallback
                : (list.isEmpty() ? null : list.get(0));
    }

    private void detach() {
        // v2.25: never carry the previous app/song lyric across
        // a session switch （汽水->网易云->汽水 left stale text)
        lyric = null;
        lyricLines = new String[0]; lyricTimes = new long[0];
        metaTextCandidates.clear();
        if (controller != null) {
            try { controller.unregisterCallback(callback); }
            catch (Throwable ignored) {}
            controller = null;
        }
    }

    private void readAll() {
        hasSession = controller != null;
        if (!hasSession) {
            title = ""; artist = ""; album = ""; lyric = null;
            lyricLines = new String[0]; lyricTimes = new long[0];
            canSeek = false;
            art = null; sampledArt = null;
            waveColor = MusicState.WAVE_FALLBACK;
            playing = false; durationMs = -1;
            basePosMs = 0; playSpeed = 0; appLabel = "";
            metaTextCandidates.clear();
            rawTitle = rawDisplayTitle = rawArtist = null;
            rawAlbumArtist = rawDisplaySubtitle = rawMetaLyric = null;
            return;
        }
        String rawLabel = null;
        try {
            rawLabel = String.valueOf(ctx.getPackageManager()
                    .getApplicationLabel(ctx.getPackageManager()
                            .getApplicationInfo(controller.getPackageName(), 0)));
        } catch (Throwable ignored) {}
        appLabel = MusicState.appDisplayName(
                controller.getPackageName(), rawLabel);
        readMetadata(controller.getMetadata());
        readState(controller.getPlaybackState());
        readLyric();
    }

    private void readMetadata(MediaMetadata m) {
        if (m == null) {
            title = ""; artist = ""; album = ""; art = null;
            lyric = null;
            lyricLines = new String[0]; lyricTimes = new long[0];
            metaTextCandidates.clear();
            rawTitle = rawDisplayTitle = rawArtist = null;
            rawAlbumArtist = rawDisplaySubtitle = rawMetaLyric = null;
            durationMs = -1;
            return;
        }
        rawTitle = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        rawDisplayTitle =
                m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        rawArtist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        rawAlbumArtist =
                m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        rawDisplaySubtitle =
                m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        // some players expose lyrics under this key
        rawMetaLyric = m.getString("android.media.metadata.LYRICS");
        // v2.24: collect EVERY string metadata value as a lyric
        // candidate (private keys included); field names only to
        // Diag, values never logged/stored
        metaTextCandidates.clear();
        try {
            StringBuilder names = new StringBuilder();
            for (String k : m.keySet()) {
                if (names.length() < 400) names.append(k).append(' ');
                String v = null;
                try { v = m.getString(k); } catch (Throwable ignored) {}
                if (v != null && !v.trim().isEmpty()
                        && !metaTextCandidates.contains(v))
                    metaTextCandidates.add(v);
            }
            Diag.lyricFieldNames = "meta: " + names.toString().trim()
                    + " | " + Diag.lyricFieldNames;
        } catch (Throwable ignored) {}
        album = firstNonEmpty(
                m.getString(MediaMetadata.METADATA_KEY_ALBUM), "");
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (durationMs <= 0) durationMs = -1;
        Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        art = b;
        sampleWaveColor(b);
        readLyric();
    }

    /** v2.15: dominant album-art colour for the wave glow,
     *  sampled on a 32x32 downscale only when the art changes. */
    private void sampleWaveColor(Bitmap b) {
        if (b == sampledArt) return;
        sampledArt = b;
        if (b == null || b.isRecycled()) {
            waveColor = MusicState.WAVE_FALLBACK;
            return;
        }
        try {
            Bitmap small = Bitmap.createScaledBitmap(b, 32, 32, true);
            int[] px = new int[32 * 32];
            small.getPixels(px, 0, 32, 0, 0, 32, 32);
            if (small != b) small.recycle();
            waveColor = MusicState.dominantColor(px);
        } catch (Throwable ignored) {
            waveColor = MusicState.WAVE_FALLBACK;
        }
    }

    private void readState(PlaybackState s) {
        if (s == null) {
            playing = false; playSpeed = 0;
            return;
        }
        canSeek = (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0;
        int st = s.getState();
        playing = st == PlaybackState.STATE_PLAYING
                || st == PlaybackState.STATE_BUFFERING;
        basePosMs = Math.max(0, s.getPosition());
        playSpeed = playing ? s.getPlaybackSpeed() : 0f;
        if (playSpeed <= 0 && playing) playSpeed = 1f;
        baseAtMs = SystemClock.elapsedRealtime();
        // lyric line often rides the notification; re-check on
        // state changes (cheap, same-package only)
        readLyric();
    }

    private void readLyric() {
        String[] noti = controller != null
                ? NaviNotificationListener.notificationTextFor(
                        controller.getPackageName())
                : null;
        // v2.15: resolve title/artist against the notification
        // title first — 汽水音乐 puts the lyric line in the
        // metadata title and "Song — Artist" in the subtitle,
        // which used to display the lyric as the song name and
        // the artist as the lyric
        String[] resolved = MusicState.resolveTitleArtist(
                rawTitle, rawDisplayTitle, rawArtist, rawAlbumArtist,
                rawDisplaySubtitle, noti != null ? noti[0] : null,
                noti != null ? noti[1] : null);
        title = resolved[0];
        artist = resolved[1];
        String titleLyric = resolved[2];
        lyricLines = MusicState.parseLyricLines(rawMetaLyric, title, artist);
        lyricTimes = lyricLines.length > 0
                ? MusicState.parseLyricTimes(rawMetaLyric, title, artist)
                : new long[0];
        // lyric candidates, real text only: metadata lyric field,
        // notification text/sub-text/title and a lyric line found
        // riding an unused field (v2.23 汽水音乐 shape variants).
        // Echoes of title/artist/album are rejected inside
        // pickLyric/cleanLyric; no candidate -> 暂无歌词.
        // v2.25 order = the path that used to work first:
        // 1) metadata lyric field, 2) lyric line riding the
        // title field （汽水音乐 original shape), 3) the playing
        // app's notification current line, 4) scored deep scan
        // last (v2.24 put it before 2 and a numeric media id
        // won over the real lyric sentence).
        String identity = (controller != null
                ? controller.getPackageName() : "")
                + "|" + title + "|" + artist;
        if (!identity.equals(lastIdentity)) {
            lastIdentity = identity;
            lyric = null; // song/app changed: no stale lyric
        }
        lyric = MusicState.cleanLyric(rawMetaLyric, title, artist,
                album);
        if (lyric == null && titleLyric != null)
            lyric = MusicState.cleanLyric(titleLyric, title, artist,
                    album);
        if (lyric == null)
            lyric = MusicState.pickLyric(null,
                    noti != null ? noti[0] : null,
                    noti != null ? noti[1] : null,
                    noti != null ? noti[2] : null,
                    title, artist, album);
        if (lyric == null) {
            lyric = MusicState.pickLyricFromCandidates(
                    NaviNotificationListener.notificationAllTextFor(
                            controller != null
                                    ? controller.getPackageName() : null),
                    title, artist, album);
        }
        if (lyric == null) {
            lyric = MusicState.pickLyricFromCandidates(
                    metaTextCandidates, title, artist, album);
        }
    }

    public long positionMs() {
        return MusicState.positionAt(basePosMs, playSpeed, baseAtMs,
                SystemClock.elapsedRealtime(), durationMs);
    }

    // ---------- transport controls (real playing app) ----------
    public void playPause() {
        try {
            if (controller == null) return;
            if (playing) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
        } catch (Throwable ignored) {}
        handler.postDelayed(this::refresh, 350);
    }

    public void next() {
        try {
            if (controller != null)
                controller.getTransportControls().skipToNext();
        } catch (Throwable ignored) {}
        handler.postDelayed(this::refresh, 450);
    }

    public void previous() {
        try {
            if (controller != null)
                controller.getTransportControls().skipToPrevious();
        } catch (Throwable ignored) {}
        handler.postDelayed(this::refresh, 450);
    }

    /** Seek when the session advertises ACTION_SEEK_TO. */
    public void seekTo(long posMs) {
        try {
            if (controller != null && canSeek && durationMs > 0) {
                long p = Math.max(0, Math.min(durationMs, posMs));
                controller.getTransportControls().seekTo(p);
            }
        } catch (Throwable ignored) {}
        handler.postDelayed(this::refresh, 350);
    }

    public void volume(int dir) {
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    dir > 0 ? AudioManager.ADJUST_RAISE
                            : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {}
    }

    private void notifyChanged() {
        if (listener != null) listener.onMusicChanged();
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals)
            if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }
}
