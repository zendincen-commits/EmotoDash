package com.xiaonongxingchen.emotodash;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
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
            rawAlbumArtist, rawDisplaySubtitle, rawMetaLyric,
            rawMediaId;
    // v2.64 NetEase online lyric cache (by song id)
    private final java.util.Map<String,String> neteaseLrcCache =
            new java.util.HashMap<>();
    private String neteaseFetchingId, neteaseFailedId;
    private long neteaseFailedAt;
    private Bitmap sampledArt;
    // v2.32 colour sampling: retry on failure, but never carry
    // the previous track's colour into the next track
    private String lastTrackKey;
    private int sampleRetries;
    private final Runnable sampleRetry = () -> {
        try {
            if (controller == null) return;
            MediaMetadata m = controller.getMetadata();
            if (m == null) return;
            Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null)
                b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (b != null) { art = b; sampleWaveColor(b); }
            else if (sampleRetries < 3) {
                ErrorLog.log("color", "采样失败 原因=暂无封面图 重试="
                        + sampleRetries + "/3");
                scheduleSampleRetry();
            } else ErrorLog.log("color",
                    "采样失败 原因=重试3次仍无封面 用主题色");
            notifyChanged();
        } catch (Throwable t) { ErrorLog.logError("music", t); }
    };
    private void scheduleSampleRetry() {
        if (sampleRetries >= 3) return;
        sampleRetries++;
        handler.removeCallbacks(sampleRetry);
        handler.postDelayed(sampleRetry, 700L * sampleRetries);
    }
    // v2.28: lyric keeper — empty updates keep the last line
    private final MusicState.LyricKeeper lyricKeeper =
            new MusicState.LyricKeeper();
    // v2.60: lagging title-field guard + candidate diag sig
    private final MusicState.TitleLyricGuard titleLyricGuard =
            new MusicState.TitleLyricGuard();
    private String lastCandDiagSig = "";
    private String stickyTitle="",stickyArtist="",stickyPkg=""; // v2.67
    // v2.61 previous resolved track (lagging notification
    // combo rejection); guard tracks its own pair too
    private String lastResolvedTitle = "", lastResolvedArtist = "";
    private String prevResolvedTitle = "", prevResolvedArtist = "";
    private String linesForTitle = "";
    // v2.68 perf: single-entry LRC parse cache — readLyric
    // runs every second / notification / metadata update
    // and used to re-parse the whole timestamped blob
    // (lines + times) on every pass
    private String parseCacheRaw, parseCacheTitle,
            parseCacheArtist;
    private String[] parseCacheLines;
    private long[] parseCacheTimes;
    private long lastDiagMs;
    private String lastDiagSummary = "";
    private long lastPingReadMs;
    private boolean pingQueued;

    private String[] parsedLines(String raw, String t,
                                 String a) {
        if (raw == null) return new String[0];
        if (!raw.equals(parseCacheRaw)
                || !eq(t, parseCacheTitle)
                || !eq(a, parseCacheArtist)) {
            parseCacheRaw = raw;
            parseCacheTitle = t;
            parseCacheArtist = a;
            parseCacheLines = MusicState.parseLyricLines(
                    raw, t, a);
            parseCacheTimes = MusicState.parseLyricTimes(
                    raw, t, a);
        }
        return parseCacheLines;
    }
    private long[] parsedTimes(String raw, String t,
                               String a) {
        parsedLines(raw, t, a);
        return parseCacheTimes == null
                ? new long[0] : parseCacheTimes;
    }
    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
    // v2.33: while playing, re-check the lyric every 1s even
    // when no metadata/state update arrives (position-based
    // LRC line selection stays current)
    private boolean lyricTickScheduled;
    private final Runnable lyricTick = new Runnable() {
        @Override public void run() {
            lyricTickScheduled = false;
            if (!started || controller == null) return;
            if (!playing && NaviNotificationListener.isConnected())
                return; // paused + bound: nothing to poll
            // v2.57: re-check listener binding every tick;
            // ensureBound only ran on start/refresh, so the
            // forced rebind never fired while waiting on the
            // music page (88 s in the user log).
            NaviNotificationListener.ensureBound(ctx);
            readLyric();
            notifyChanged();
            scheduleLyricTick();
        }
    };
    private void scheduleLyricTick() {
        // v2.57: keep ticking while paused if the listener is
        // unbound, so the rebind escalation still fires
        if (lyricTickScheduled || !started
                || (!playing && NaviNotificationListener.isConnected()))
            return;
        lyricTickScheduled = true;
        handler.postDelayed(lyricTick, 1000); // v2.52: 1s, LRC line follows closer
    }
    private final java.util.List<String> metaTextCandidates =
            new java.util.ArrayList<>();
    private final java.util.List<String> metaCandidateNames =
            new java.util.ArrayList<>();
    // v2.29 lyric diagnostics: field NAMES only (never values)
    // from metadata / notification / session+state extras, plus
    // transition tracking for the intermittent-lyric hunt
    // （歌词间歇出现）: presence flips, candidate-source flips,
    // field-set changes and retention entry/recovery are logged
    // via ErrorLog with source + reject-category counts only.
    private final java.util.List<String> metaFieldNames =
            new java.util.ArrayList<>();
    private final java.util.List<String> stateTextCandidates =
            new java.util.ArrayList<>();
    private final java.util.List<String> stateCandidateNames =
            new java.util.ArrayList<>();
    private final java.util.List<String> stateFieldNames =
            new java.util.ArrayList<>();
    // v2.52: stale-position rewind guard (see
    // MusicState.resolvePlaybackBase): a big rewind report
    // while playing is ignored once; a second consistent
    // report confirms a real seek/restart and is accepted.
    private long pendingRewindPos = -1;
    private long pendingRewindAt;
    private boolean trackJustChanged;
    private Boolean lastLyricPresent;
    private Boolean lastCandPresent;
    private String lastLyricSource = "";
    private java.util.Set<String> lastFieldSet;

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
                    ErrorLog.log("music", "媒体会话被销毁，重新查询");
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
            // v2.55: re-read on ANY notification post — the
            // lyric notification may be posted under another
            // package (vivo media island / systemui), and the
            // same-package-only ping missed every update.
            // The 1s lyric tick bounds the cost anyway.
            if (controller == null) return;
            // v2.68: coalesce — ANY notification used to
            // trigger a full lyric reparse immediately
            long now = SystemClock.elapsedRealtime();
            if (now - lastPingReadMs >= 600) {
                lastPingReadMs = now;
                handler.post(() -> {
                    readLyric(); notifyChanged();
                });
            } else if (!pingQueued) {
                pingQueued = true;
                handler.postDelayed(() -> {
                    pingQueued = false;
                    lastPingReadMs =
                            SystemClock.elapsedRealtime();
                    readLyric(); notifyChanged();
                }, 600);
            }
        };
        NaviNotificationListener.ensureBound(ctx);
        try {
            sessionManager = (MediaSessionManager)
                    ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessionManager != null) {
                sessionManager.addOnActiveSessionsChangedListener(
                        sessionsListener, listenerComponent, handler);
            }
        } catch (Throwable t) {
            ErrorLog.logError("music", t);
        }
        refresh();
    }

    /** v2.68: open-page entry — let the slide animation
     *  run on cached state first, refresh after it lands
     *  (stable versions only dropped frames entering;
     *  the synchronous refresh + diagnostics burst made
     *  it hitch). Coalesced. */
    private final Runnable deferredStart = () -> {
        if (!started) start(); else refresh();
    };
    public void startDeferred() {
        handler.removeCallbacks(deferredStart);
        handler.postDelayed(deferredStart, 400);
    }

    public void stop() {
        if (started)
            ErrorLog.log("music", "媒体会话监听停止 pkg="
                    + (controller != null
                            ? controller.getPackageName() : "无"));
        started = false;
        handler.removeCallbacks(lyricTick);
        lyricTickScheduled = false;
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
        NaviNotificationListener.ensureBound(ctx);
        List<MediaController> list = null;
        try {
            if (sessionManager == null)
                sessionManager = (MediaSessionManager)
                        ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sessionManager != null)
                list = sessionManager.getActiveSessions(listenerComponent);
            accessGranted = true;
        } catch (SecurityException se) {
            if (accessGranted)
                ErrorLog.log("music",
                        "媒体会话无通知使用权（getActiveSessions 被拒）");
            accessGranted = false;
        } catch (Throwable t) {
            ErrorLog.logError("music", t);
        }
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
        String oldPkg = controller != null
                ? controller.getPackageName() : null;
        detach();
        controller = best;
        if (controller != null) {
            ErrorLog.log("music", "媒体会话连接 pkg="
                    + controller.getPackageName()
                    + (oldPkg != null && !oldPkg.equals(
                            controller.getPackageName())
                            ? "（原 " + oldPkg + "）" : ""));
            try { controller.registerCallback(callback, handler); }
            catch (Throwable t) { ErrorLog.logError("music", t); }
        } else if (oldPkg != null) {
            ErrorLog.log("music", "媒体会话断开 pkg=" + oldPkg);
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
        // v2.28: session rebuilds (same song) must not wipe the
        // lyric; the keeper clears only on a real song/app
        // change when the next parse lands.
        metaTextCandidates.clear(); metaCandidateNames.clear();
        metaFieldNames.clear();
        if (controller != null) {
            try { controller.unregisterCallback(callback); }
            catch (Throwable t) { ErrorLog.logError("music", t); }
            controller = null;
        }
    }

    private void readAll() {
        hasSession = controller != null;
        if (!hasSession) {
            title = ""; artist = ""; album = "";
            // keeper retains last line for a same-song rebuild
            canSeek = false;
            art = null; sampledArt = null;
            waveColor = MusicState.WAVE_FALLBACK; // no carry-over
            lastTrackKey = null; sampleRetries = 0;
            playing = false; durationMs = -1;
            basePosMs = 0; playSpeed = 0; appLabel = "";
            metaTextCandidates.clear(); metaCandidateNames.clear();
            metaFieldNames.clear();
            stateTextCandidates.clear(); stateCandidateNames.clear();
            stateFieldNames.clear();
            rawTitle = rawDisplayTitle = rawArtist = null;
            rawAlbumArtist = rawDisplaySubtitle = rawMetaLyric = null;
            rawMediaId = null;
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
        // v2.52: state first — readMetadata triggers a lyric
        // read, and with the position base still at the old
        // song's/zero value the LRC pick landed on the first
        // line and the stale guard fired instantly (user log)
        readState(controller.getPlaybackState());
        readMetadata(controller.getMetadata());
        readLyric();
    }

    private void readMetadata(MediaMetadata m) {
        if (m == null) {
            // transient null metadata: keep lyric/lines (v2.28)
            // and keep art/colour (v2.32) until real metadata lands
            metaTextCandidates.clear(); metaCandidateNames.clear();
            metaFieldNames.clear();
            rawTitle = rawDisplayTitle = rawArtist = null;
            rawAlbumArtist = rawDisplaySubtitle = rawMetaLyric = null;
            rawMediaId = null;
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
        rawMediaId = m.getString(
                MediaMetadata.METADATA_KEY_MEDIA_ID);
        // v2.24: collect EVERY text metadata value as a lyric
        // candidate (private keys included); field names only to
        // Diag/ErrorLog, values never logged/stored. v2.29:
        // getText (CharSequence) instead of getString — values
        // stored as CharSequence were invisible to getString and
        // a lyric parked that way never reached the parser.
        metaTextCandidates.clear(); metaCandidateNames.clear();
        metaFieldNames.clear();
        try {
            for (String k : m.keySet()) {
                metaFieldNames.add(k);
                String v = null;
                try {
                    CharSequence cs = m.getText(k);
                    if (cs != null) v = cs.toString();
                } catch (Throwable ignored) {}
                if (v != null && !v.trim().isEmpty()
                        && !metaTextCandidates.contains(v)) {
                    metaTextCandidates.add(v);
                    metaCandidateNames.add(k);
                }
            }
        } catch (Throwable t) {
            ErrorLog.logError("lyric", t);
        }
        album = firstNonEmpty(
                m.getString(MediaMetadata.METADATA_KEY_ALBUM), "");
        durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        // v2.32 track identity (title excluded: 汽水音乐 puts
        // the lyric line there, it changes every line). On a
        // real track change drop the previous colour first —
        // sampling then retries, fallback theme if it fails.
        String trackKey = album + "|" + durationMs + "|"
                + rawArtist + "|" + rawAlbumArtist + "|"
                + rawDisplaySubtitle;
        if (lastTrackKey != null && !trackKey.equals(lastTrackKey)
                && (durationMs > 0 || !album.isEmpty()
                        || rawDisplaySubtitle != null)) {
            waveColor = MusicState.WAVE_FALLBACK;
            sampledArt = null;
            sampleRetries = 0;
            handler.removeCallbacks(sampleRetry);
            // v2.52: previous song's lyric lines must not
            // linger on the full page under the new song, and
            // the new song's position may legitimately rewind
            lyricLines = new String[0];
            lyricTimes = new long[0];
            trackJustChanged = true;
            pendingRewindPos = -1;
        }
        lastTrackKey = trackKey;
        if (durationMs <= 0) durationMs = -1;
        Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        art = b;
        if (b != null) sampleWaveColor(b);
        else scheduleSampleRetry();
        readLyric();
    }

    /** v2.15: dominant album-art colour for the wave glow,
     *  sampled on a 32x32 downscale only when the art changes. */
    private void sampleWaveColor(Bitmap b) {
        if (b == null || b.isRecycled() || b == sampledArt) return;
        try {
            Bitmap small = Bitmap.createScaledBitmap(b, 48, 48, true);
            int[] px = new int[48 * 48];
            small.getPixels(px, 0, 48, 0, 0, 48, 48);
            if (small != b) small.recycle();
            int[] res = MusicState.sampleColorDetailed(px);
            int c = res[0];
            if (c != 0) {
                waveColor = c;
                sampledArt = b; // only mark on success
                ErrorLog.log("color", "采样成功 类别="
                        + MusicState.sampleKindName(res[1])
                        + " 色=#" + String.format("%06X", c & 0xFFFFFF)
                        + " 重试=" + sampleRetries);
            } else {
                ErrorLog.log("color", "采样失败 原因=封面无可用像素 重试="
                        + sampleRetries + "/3");
                // retry a few times (art often lands a beat after
                // the title); still failing keeps theme fallback,
                // never the previous track's colour
                scheduleSampleRetry();
            }
        } catch (Throwable t) {
            ErrorLog.logError("music", t);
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
        long reportedPos = Math.max(0, s.getPosition());
        float reportedSpeed = playing ? s.getPlaybackSpeed() : 0f;
        if (reportedSpeed <= 0 && playing) reportedSpeed = 1f;
        long nowMs = SystemClock.elapsedRealtime();
        // v2.52: ignore a one-off stale rewind report (player
        // reporting 0/start mid-song) so LRC selection does
        // not snap back to the first line; accept when a
        // second report agrees (real seek/restart), on track
        // change, or while paused.
        boolean allowRewind = trackJustChanged || !playing;
        if (!allowRewind && pendingRewindPos >= 0) {
            long expected = pendingRewindPos
                    + Math.max(0, nowMs - pendingRewindAt);
            if (Math.abs(reportedPos - expected) <= 2500)
                allowRewind = true;
        }
        long[] base = MusicState.resolvePlaybackBase(
                basePosMs, playSpeed, baseAtMs, reportedPos,
                playing, nowMs, durationMs, allowRewind);
        if (base[2] == 1) {
            if (pendingRewindPos < 0)
                ErrorLog.log("lyric", "播放位置倒退报告已忽略"
                        + " reported=" + (reportedPos / 1000)
                        + "s kept=" + (base[0] / 1000) + "s");
            pendingRewindPos = reportedPos;
            pendingRewindAt = nowMs;
        } else {
            pendingRewindPos = -1;
            trackJustChanged = false;
        }
        basePosMs = base[0];
        baseAtMs = base[1];
        playSpeed = reportedSpeed;
        // v2.29: PlaybackState extras can park a lyric line /
        // custom text under private keys — collect as candidates
        // (field names only ever logged)
        stateTextCandidates.clear(); stateCandidateNames.clear();
        stateFieldNames.clear();
        try {
            collectExtras(s.getExtras(), "state:",
                    stateTextCandidates, stateFieldNames,
                    stateCandidateNames);
        } catch (Throwable t) {
            ErrorLog.logError("lyric", t);
        }
        // v2.32: retry colour sampling if art arrived after
        // the metadata that carried the title
        if (art != null && art != sampledArt) sampleWaveColor(art);
        // lyric line often rides the notification; re-check on
        // state changes (cheap, same-package only)
        readLyric();
        scheduleLyricTick();
    }

    /** Collect text values + field names from a Bundle
     *  (session / playback-state extras). Values become lyric
     *  candidates in memory only; names may be logged. */
    private static void collectExtras(Bundle b, String prefix,
            java.util.List<String> outCandidates,
            java.util.List<String> outNames) {
        collectExtras(b, prefix, outCandidates, outNames, 0, null);
    }

    private static void collectExtras(Bundle b, String prefix,
            java.util.List<String> outCandidates,
            java.util.List<String> outNames,
            java.util.List<String> outCandNames) {
        collectExtras(b, prefix, outCandidates, outNames, 0,
                outCandNames);
    }

    /** v2.56: recurse into nested bundles (depth-capped) —
     *  网易云 session extras carry hicar.media.bundle.*
     *  entries whose payload sits one level down and was
     *  invisible to the flat scan. */
    private static void collectExtras(Bundle b, String prefix,
            java.util.List<String> outCandidates,
            java.util.List<String> outNames, int depth,
            java.util.List<String> outCandNames) {
        if (b == null || depth > 3) return;
        for (String k : b.keySet()) {
            outNames.add(prefix + k);
            Object v = null;
            try { v = b.get(k); } catch (Throwable ignored) {}
            if (v instanceof CharSequence) {
                String s = v.toString();
                if (!s.trim().isEmpty()
                        && !outCandidates.contains(s)) {
                    outCandidates.add(s);
                    if (outCandNames != null)
                        outCandNames.add(prefix + k);
                }
            } else if (v instanceof CharSequence[]) {
                for (CharSequence cs : (CharSequence[]) v) {
                    if (cs == null) continue;
                    String s = cs.toString();
                    if (!s.trim().isEmpty()
                            && !outCandidates.contains(s)) {
                        outCandidates.add(s);
                        if (outCandNames != null)
                            outCandNames.add(prefix + k);
                    }
                }
            } else if (v instanceof Bundle) {
                collectExtras((Bundle) v, prefix + k + "/",
                        outCandidates, outNames, depth + 1,
                        outCandNames);
            }
        }
    }

    /** v2.64: fetch NetEase timed lyric for one song id on
     *  a background thread. Only the id is sent. Result is
     *  cached per id; failures cool down 60 s. Log carries
     *  success line count / failure category, no content. */
    private void maybeFetchNeteaseLyric(final String id) {
        if (id.equals(neteaseFetchingId)) return;
        if (id.equals(neteaseFailedId)
                && SystemClock.elapsedRealtime()
                        - neteaseFailedAt < 60000) return;
        neteaseFetchingId = id;
        new Thread(() -> {
            String lrc = null, fail = null;
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(
                        "https://music.163.com/api/song/lyric?id="
                                + id + "&lv=1&kv=1&tv=-1");
                conn = (java.net.HttpURLConnection)
                        url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("Referer",
                        "https://music.163.com/");
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android) "
                                + "EmotoDash");
                int code = conn.getResponseCode();
                if (code != 200) fail = "HTTP " + code;
                else {
                    java.io.InputStream in =
                            conn.getInputStream();
                    java.io.ByteArrayOutputStream buf =
                            new java.io.ByteArrayOutputStream();
                    byte[] tmp = new byte[8192];
                    int n;
                    while ((n = in.read(tmp)) > 0) {
                        buf.write(tmp, 0, n);
                        if (buf.size() > 512 * 1024) break;
                    }
                    in.close();
                    lrc = MusicState.extractNeteaseLrc(
                            buf.toString("UTF-8"));
                    if (lrc == null) fail = "无歌词/解析空";
                }
            } catch (Throwable t) {
                fail = t.getClass().getSimpleName();
            } finally {
                if (conn != null) conn.disconnect();
            }
            final String got = lrc, why = fail;
            handler.post(() -> {
                if (id.equals(neteaseFetchingId))
                    neteaseFetchingId = null;
                if (got != null) {
                    if (neteaseLrcCache.size() > 30)
                        neteaseLrcCache.clear();
                    neteaseLrcCache.put(id, got);
                    ErrorLog.log("lyric", "网易云联网歌词成功"
                            + " 时间戳行="
                            + MusicState.lyricStampCount(got));
                } else {
                    neteaseFailedId = id;
                    neteaseFailedAt =
                            SystemClock.elapsedRealtime();
                    ErrorLog.log("lyric", "网易云联网歌词失败 原因="
                            + why + "（60秒后重试）");
                }
                if (started) { readLyric(); notifyChanged(); }
            });
        }, "netease-lyric").start();
    }

    private void readLyric() {
        try {
            readLyricInner();
        } catch (Throwable t) {
            // parse failure must never blank a kept lyric line
            ErrorLog.logError("lyric", t);
        }
    }

    private void readLyricInner() {
        // v2.68: candidate diagnostics are for the log, not
        // the screen — build/emit them at most every 5 s
        // instead of on every 1 s tick / notification
        long diagNow = SystemClock.elapsedRealtime();
        boolean diagDue = diagNow - lastDiagMs >= 5000;
        if (diagDue) lastDiagMs = diagNow;
        String[] noti = controller != null
                ? NaviNotificationListener.notificationTextFor(
                        controller.getPackageName(),
                        rawTitle, rawArtist)
                : null;
        // v2.15: resolve title/artist against the notification
        // title first — 汽水音乐 puts the lyric line in the
        // metadata title and "Song — Artist" in the subtitle,
        // which used to display the lyric as the song name and
        // the artist as the lyric
        String[] resolved = MusicState.resolveTitleArtist(
                rawTitle, rawDisplayTitle, rawArtist, rawAlbumArtist,
                rawDisplaySubtitle, noti != null ? noti[0] : null,
                noti != null ? noti[1] : null,
                lastResolvedTitle, lastResolvedArtist, album);
        title = resolved[0];
        artist = resolved[1];
        if (!title.isEmpty() && !lastResolvedTitle.isEmpty()
                && !title.equals(lastResolvedTitle)) {
            prevResolvedTitle = lastResolvedTitle;
            prevResolvedArtist = lastResolvedArtist;
        }
        if (!title.isEmpty()) {
            lastResolvedTitle = title;
            lastResolvedArtist = artist;
        }
        String[] extraNames = {prevResolvedTitle,
                prevResolvedArtist,
                titleLyricGuard.prevTitle(),
                titleLyricGuard.prevArtist()};
        // v2.58: singer still unknown but the notification
        // sub-text names it (网易云 shapes vary; text carries
        // the current line, sub-text the artist) — only when
        // a real text line exists so a lyric riding sub-text
        // is never stolen as the artist
        if ((artist == null || artist.trim().isEmpty())
                && noti != null && noti[1] != null
                && !noti[1].trim().isEmpty()
                && noti[2] != null
                && noti[2].trim().length() >= 2
                && noti[2].trim().length() <= 30
                && !MusicState.isNonLyricText(noti[2])
                && !noti[2].trim().equals(noti[1].trim()))
            artist = noti[2].trim();
        String titleLyric = resolved[2];
        String[] newLines = parsedLines(
                rawMetaLyric, title, artist);
        if (newLines.length > 0) {
            lyricLines = newLines;
            lyricTimes = parsedTimes(
                    rawMetaLyric, title, artist);
            linesForTitle = title;
        }
        // (empty parse keeps previous lines within the song)
        // v2.33 parse order: 1) title-field current line
        // （汽水音乐， it changes every line), 2) metadata lyric
        // field — full LRC yields the line AT the play position,
        // never its first line (that static line, stamp and
        // all, stayed pinned on screen), 3) notification
        // current line, 4) position-aware deep scan last.
        // v2.28: result feeds the keeper — a null candidate
        // keeps the last real line of this song instead of
        // blanking to 暂无歌词 (notification throttling / tail
        // field changes); only a song/app change clears.
        long posMs = positionMs();
        String cand = null, candRaw = null;
        String src = "";
        String pkg0 = controller != null
                ? controller.getPackageName() : "";
        // v2.60: evaluate the notification candidate FIRST so
        // the title-field guard can compare against it, and
        // record every candidate for diagnostics.
        // v2.62: EVERY explicit notification field competes
        // (title/text/subText/bigText/infoText/summaryText/
        // textLines/tickerText) through the same echo/combo/
        // class-name filters — 网易云's current line (visible
        // in vivo's media island) rides one of the fields the
        // old title/text/sub pick never read. 汽水's
        // title-field line still wins before this group.
        java.util.List<String[]> notiCands = controller != null
                ? NaviNotificationListener
                        .notificationCandidatesFor(
                                controller.getPackageName(),
                                rawTitle, rawArtist)
                : new java.util.ArrayList<>();
        String[] notiValues = new String[notiCands.size()];
        int[] notiBonus = new int[notiCands.size()];
        for (int i = 0; i < notiCands.size(); i++) {
            notiValues[i] = notiCands.get(i)[2];
            try {
                notiBonus[i] = Integer.parseInt(
                        notiCands.get(i)[3]);
            } catch (Throwable ignored) { notiBonus[i] = 0; }
        }
        String[] notiPick = MusicState.pickNotificationLyricRaw(
                notiValues, notiBonus, title, artist, album,
                extraNames);
        String notiCand = notiPick == null ? null : notiPick[0];
        int notiWinIdx = -1;
        if (notiPick != null) {
            try {
                notiWinIdx = Integer.parseInt(notiPick[2]);
            } catch (Throwable ignored) {}
        }
        java.util.List<String> candDiag =
                new java.util.ArrayList<>();
        // v2.59: a title-field candidate that is just the
        // song/artist half of the notification combo is a
        // name, not a lyric — let the notification text
        // current line win instead
        String titleVerdict = "无候选";
        if (titleLyric != null && noti != null
                && MusicState.isNotiComboHalf(titleLyric,
                        noti[0], title, artist)) {
            titleLyric = null;
            titleVerdict = "拒绝:通知组合的歌名/歌手半边";
        }
        // v2.60: lagging title field = previous song name
        // feed the guard every update (also when null) so it
        // learns title changes for the previous-song check
        boolean guardOk = titleLyricGuard.accept(pkg0, title,
                artist, titleLyric, notiCand, playing,
                SystemClock.elapsedRealtime());
        if (titleLyric != null && !guardOk) {
            titleVerdict = "拒绝:" + titleLyricGuard.reason();
            titleLyric = null;
        } else if (titleLyric != null) {
            titleVerdict = "通过守卫";
        }
        if (titleLyric != null) {
            // v2.52: title field holding a whole LRC blob
            // yields the line at the position, not line one
            cand = MusicState.lrcLineAt(titleLyric, title,
                    artist, posMs);
            if (cand == null)
                cand = MusicState.cleanLyric(titleLyric, title,
                        artist, album);
            if (cand != null) { src = "标题字段歌词句"; candRaw = titleLyric; }
        }
        if (diagDue) candDiag.add(MusicState.lyricCandidateDiag("标题字段",
                "meta:TITLE/DISPLAY_TITLE", resolved[2],
                cand != null && "标题字段歌词句".equals(src)
                        ? cand : null,
                cand != null && "标题字段歌词句".equals(src)
                        ? MusicState.lyricScore(cand) : -1,
                cand != null && "标题字段歌词句".equals(src)
                        ? "选中" : titleVerdict));
        if (cand == null && rawMetaLyric != null) {
            if (newLines.length > 0) {
                // v2.34: nearest line by position; intro / long
                // gap still shows that line rather than nothing
                int idx = MusicState.lyricIndexAt(lyricTimes, posMs);
                if (idx < 0) idx = 0;
                if (idx >= lyricLines.length)
                    idx = lyricLines.length - 1;
                cand = lyricLines[idx];
                src = "元数据歌词字段（LRC按时间）";
                candRaw = rawMetaLyric;
            } else {
                // v2.34: stamped single line still shows (stamp
                // stripped by cleanLyric) — only-source fallback
                cand = MusicState.cleanLyric(rawMetaLyric,
                        title, artist, album);
                if (cand != null) {
                    src = "元数据歌词字段";
                    candRaw = rawMetaLyric;
                }
            }
        }
        // v2.60 diag: metadata lyric + each notification field
        if (diagDue) candDiag.add(MusicState.lyricCandidateDiag("元数据歌词",
                "meta:LYRICS", rawMetaLyric,
                MusicState.cleanLyric(rawMetaLyric, title,
                        artist, album),
                rawMetaLyric == null ? -1
                        : MusicState.lyricScore(
                                MusicState.cleanLyric(rawMetaLyric,
                                        title, artist, album) == null
                                        ? "" : MusicState.cleanLyric(
                                                rawMetaLyric, title,
                                                artist, album)),
                "元数据歌词字段".equals(src)
                        || src.startsWith("元数据歌词字段")
                        ? "选中"
                        : MusicState.lyricRejectReason(rawMetaLyric,
                                title, artist, album) != null
                                ? "拒绝:" + MusicState
                                        .lyricRejectReason(rawMetaLyric,
                                                title, artist, album)
                                : "可用未选(低优先)"));
        // v2.62: one diag line per explicit notification
        // field (incl. absent ones: 判定=拒绝:空), verdict from
        // the same full filter the pick applied; fingerprints
        // only, never content
        for (int i = 0; diagDue && i < notiCands.size(); i++) {
            String raw = notiCands.get(i)[2];
            String cl = MusicState.cleanLyric(raw, title,
                    artist, album, extraNames);
            String rej = MusicState.notificationRejectReason(
                    raw, title, artist, album, extraNames);
            candDiag.add(MusicState.lyricCandidateDiag(
                    notiCands.get(i)[0], notiCands.get(i)[1],
                    raw, cl,
                    rej != null || cl == null ? -1
                            : MusicState.lyricScore(cl)
                                    + notiBonus[i],
                    "整段LRC".equals(rej)
                            ? "整段LRC(深挖按时间取句)"
                            : rej != null ? "拒绝:" + rej
                            : i == notiWinIdx
                                    ? "通知组胜出" : "可用未选"));
        }
        if (cand == null && notiCand != null) {
            cand = notiCand;
            src = "通知当前句";
            candRaw = notiPick[1];
        }
        // v2.29: always gather the deep-scan candidate pool +
        // field names (notification extras, metadata text,
        // session extras, playback-state extras) so diagnostics
        // and field-set change logging see every update, and
        // the scored deep scan judges all sources together — a
        // fragment in one source no longer beats a real English
        // lyric sentence in another.
        String pkg = controller != null
                ? controller.getPackageName() : "";
        java.util.List<String[]> notiEntries =
                NaviNotificationListener
                        .notificationAllEntriesFor(
                                controller != null ? pkg : null,
                                title, artist);
        java.util.List<String> notiAll =
                new java.util.ArrayList<>();
        for (String[] e : notiEntries) notiAll.add(e[1]);
        java.util.List<String> notiFieldNames =
                new java.util.ArrayList<>();
        // notificationAllTextFor publishes field NAMES to Diag
        String diagNames = Diag.lyricFieldNames;
        if (diagNames != null && diagNames.startsWith("noti:")) {
            for (String tok : diagNames.substring(5)
                    .trim().split("\\s+"))
                if (!tok.isEmpty()) notiFieldNames.add(tok);
        }
        java.util.List<String> sessionCandidates =
                new java.util.ArrayList<>();
        java.util.List<String> sessionFieldNames =
                new java.util.ArrayList<>();
        java.util.List<String> sessionCandNames =
                new java.util.ArrayList<>();
        if (controller != null) {
            try {
                collectExtras(controller.getExtras(), "session:",
                        sessionCandidates, sessionFieldNames,
                        sessionCandNames);
            } catch (Throwable t) {
                ErrorLog.logError("lyric", t);
            }
        }
        java.util.List<String> deepPool = new java.util.ArrayList<>();
        java.util.List<String[]> deepEntries =
                new java.util.ArrayList<>();
        for (String[] e : notiEntries)
            deepEntries.add(new String[]{"noti:" + e[0], e[1]});
        for (int i = 0; i < metaTextCandidates.size(); i++)
            deepEntries.add(new String[]{"meta:" + (i
                    < metaCandidateNames.size()
                    ? metaCandidateNames.get(i) : "?"),
                    metaTextCandidates.get(i)});
        for (int i = 0; i < sessionCandidates.size(); i++)
            deepEntries.add(new String[]{i
                    < sessionCandNames.size()
                    ? sessionCandNames.get(i) : "session:?",
                    sessionCandidates.get(i)});
        for (int i = 0; i < stateTextCandidates.size(); i++)
            deepEntries.add(new String[]{i
                    < stateCandidateNames.size()
                    ? stateCandidateNames.get(i) : "state:?",
                    stateTextCandidates.get(i)});
        for (String[] e : deepEntries) deepPool.add(e[1]);
        // v2.61 final veto: a combo of current/previous names
        // from ANY route is metadata, never the lyric — fall
        // through to the deep scan instead of blocking it
        if (cand != null && MusicState.isComboMetadata(cand,
                title, artist, prevResolvedTitle,
                prevResolvedArtist, titleLyricGuard.prevTitle(),
                titleLyricGuard.prevArtist())) {
            cand = null; candRaw = null; src = "";
        }
        // v2.65: 汽水整段LRC覆盖歌名候选 — session blob
        // contains the title-field lyric line but not the
        // winning candidate (constant song name from the
        // notification text): blob line at position wins,
        // candidate becomes the displayed song title
        boolean linesFromBlob = false;
        if (cand != null) {
            String[] blobWin = MusicState
                    .blobLineOverridingCandidate(deepPool,
                            rawTitle, artist, cand, posMs);
            if (blobWin != null) {
                String songName = cand;
                cand = blobWin[0];
                candRaw = blobWin[1];
                src = "整段歌词（会话LRC按时间）";
                // display/keeper title only: lastResolvedTitle
                // keeps tracking the title-field lyric line so
                // track-change/favourite logic is undisturbed
                if (songName.trim().length() <= 48)
                    title = songName.trim();
                lyricLines = parsedLines(candRaw, null, artist);
                lyricTimes = parsedTimes(candRaw, null, artist);
                linesForTitle = title;
                linesFromBlob = lyricLines.length >= 2;
                candDiag.add("整段覆盖[标题字段句在整段内"
                        + " 候选不在整段内 判定=整段按时间取句"
                        + " 歌名归位]");
            }
        }
        if (cand == null) {
            String[] deep = MusicState
                    .pickLyricFromCandidatesRaw(deepPool,
                            title, artist, album, posMs,
                            extraNames);
            if (deep != null) {
                cand = deep[0]; candRaw = deep[1];
                src = "字段深挖（通知+元数据+会话）";
                // v2.52: deep-scan LRC blob also feeds the
                // full page's scrolling lines (previously only
                // the metadata lyric field did, so the big
                // page had no lines to advance through)
                if (newLines.length == 0
                        && MusicState.lyricStampCount(candRaw) >= 2) {
                    String[] dl = parsedLines(
                            candRaw, title, artist);
                    if (dl.length >= 2) {
                        lyricLines = dl;
                        lyricTimes = parsedTimes(
                                candRaw, title, artist);
                    }
                }
            }
        }
        // v2.60 diag: every deep-scan candidate (v2.68:
        // only when diagnostics are due)
        for (String[] e : diagDue ? deepEntries
                : java.util.Collections.<String[]>emptyList()) {
            String cl = MusicState.cleanLyric(e[1], title,
                    artist, album, extraNames);
            String rej = MusicState.lyricRejectReason(e[1],
                    title, artist, album, extraNames);
            boolean blob = MusicState.lyricStampCount(e[1]) >= 2;
            candDiag.add(MusicState.lyricCandidateDiag("深挖",
                    e[0], e[1], cl,
                    cl == null ? -1 : MusicState.lyricScore(cl),
                    blob ? "整段LRC(按时间取句/上下句)"
                            : rej != null ? "拒绝:" + rej
                            : cl != null && cl.equals(cand)
                                    && src.contains("深挖")
                                    ? "选中" : "可用未选"));
        }
        // v2.64: NetEase exposes no lyric line in any
        // readable channel (log-proven); fetch timed lyrics
        // by MEDIA_ID (song id) and pick by position. Real
        // notification/title lines still win above; 汽水
        // never reaches here (different package).
        String neteaseId = MusicState.neteaseSongId(pkg,
                rawMediaId);
        if (neteaseId != null
                && Prefs.musicNeteaseOnlineLyric(ctx)) {
            String lrc = neteaseLrcCache.get(neteaseId);
            if (lrc == null) maybeFetchNeteaseLyric(neteaseId);
            else if (cand == null) {
                String[] nl = parsedLines(lrc, title, artist);
                long[] nt = parsedTimes(lrc, title, artist);
                if (nl.length >= 2) {
                    lyricLines = nl;
                    lyricTimes = nt;
                    linesForTitle = title;
                    int idx = MusicState.lyricIndexAt(nt, posMs);
                    if (idx < 0) idx = 0;
                    if (idx >= nl.length) idx = nl.length - 1;
                    cand = nl[idx];
                    candRaw = lrc;
                    src = "网易云联网歌词（按歌曲ID）";
                } else {
                    String one = MusicState.cleanLyric(
                            lrc, title, artist, album);
                    if (one != null) {
                        cand = one; candRaw = lrc;
                        src = "网易云联网歌词（按歌曲ID）";
                    }
                }
            }
        }
        // v2.60: harvest multi-line blob REGARDLESS of winner
        // （上下句 regression: title-field win starved lines)
        // v2.65: skip when blob override already set lines
        // (harvest parses with title=lyric line and would
        // drop the current line from the scrolling view)
        if (newLines.length == 0 && !linesFromBlob) {
            java.util.List<String> blobPool =
                    new java.util.ArrayList<>(deepPool);
            if (titleLyric != null) blobPool.add(0, titleLyric);
            if (rawMetaLyric != null) blobPool.add(0, rawMetaLyric);
            String[] blob = MusicState.pickLyricBlob(blobPool,
                    title, artist, cand);
            if (blob != null) {
                String[] dl = parsedLines(
                        blob[0], title, artist);
                if (dl.length >= 2) {
                    lyricLines = dl;
                    lyricTimes = parsedTimes(
                            blob[0], title, artist);
                    linesForTitle = title;
                }
            } else if (!title.isEmpty()
                    && !title.equals(linesForTitle)) {
                // new song, no blob yet: drop previous lines
                lyricLines = new String[0];
                lyricTimes = new long[0];
                linesForTitle = title;
            }
        }
        // v2.66: display names last — title provably a lyric
        // line (inside blob) + Song-Artist combo in the
        // artist slot / pool => song name big, singer small
        String[] fixedNames = MusicState.fixDisplayNames(
                title, artist, deepPool, lyricLines);
        if (!fixedNames[0].equals(title)
                || !fixedNames[1].equals(artist))
            candDiag.add("显示名归位[大标题原为歌词句"
                    + " 组合拆歌名/歌手]");
        boolean namesChanged = !fixedNames[0].equals(title) || !fixedNames[1].equals(artist);
        title = fixedNames[0];
        artist = fixedNames[1];
        // v2.67 sticky proven names: some reads have no blob
        // proof / no combo, title flips back to lyric line.
        if (!title.isEmpty() && !artist.isEmpty()
                && (namesChanged || title.equals(stickyTitle)
                    || stickyTitle.isEmpty() && !MusicState.isLyricLine(title, lyricLines) && lyricLines.length>=2)) {
            stickyTitle = title; stickyArtist = artist; stickyPkg = pkg;
        } else if (MusicState.isLyricLine(title, lyricLines)
                && pkg.equals(stickyPkg) && !stickyTitle.isEmpty()
                && (artist.isEmpty() || artist.equals(stickyArtist)
                    || MusicState.isLyricLine(artist, lyricLines))) {
            title = stickyTitle; artist = stickyArtist;
            candDiag.add("显示名粘性[标题为歌词句 用已证歌名]");
        }
        candDiag.add("整段行数=" + lyricLines.length
                + " 选中来源=" + (src.isEmpty() ? "无" : src));
        String candDiagStr = diagDue
                ? String.join(" | ", candDiag) : lastCandDiagSig;
        if (diagDue && !candDiagStr.equals(lastCandDiagSig)) {
            lastCandDiagSig = candDiagStr;
            // v2.61: ErrorLog caps a line at 300 chars — the
            // v2.60 diag was truncated before 通知副文本/深挖，
            // hiding exactly the verdicts needed. Emit in
            // chunks, one candidate per line.
            ErrorLog.log("lyric", "歌词候选诊断 pkg="
                    + (pkg.isEmpty() ? "无" : pkg)
                    + " 歌名指纹="
                    + MusicState.lyricFingerprint(title)
                    + " 上一首指纹="
                    + MusicState.lyricFingerprint(
                            prevResolvedTitle));
            for (String d : candDiag)
                ErrorLog.log("lyric", "候选 " + d);
        }
        lyric = lyricKeeper.update(pkg, title, artist, cand,
                cand != null ? src : "", posMs, playing,
                SystemClock.elapsedRealtime());
        String keeperEvent = lyricKeeper.consumeEvent();
        if (keeperEvent != null)
            ErrorLog.log("lyric", keeperEvent
                    + " pkg=" + (pkg.isEmpty() ? "无" : pkg)
                    + " 来源=" + (src.isEmpty() ? "无" : src)
                    + " 带时间戳="
                    + (MusicState.hasLyricStamp(candRaw)
                            ? "是" : "否")
                    // v2.52: position + line count, no content
                    + " pos=" + (posMs / 1000) + "s"
                    + " 整段行数=" + lyricLines.length
                    + " 标题句=" + (titleLyric != null
                            ? "有" : "无")
                    + " 通知命中="
                    + NaviNotificationListener.lastHitHow);
        // v2.60: transient null lyric must not wipe the
        // multi-line lines of the same song （上下句消失）;
        // lines clear on song change above / track change
        if (lyric == null && !title.isEmpty()
                && !title.equals(linesForTitle)) {
            lyricLines = new String[0]; lyricTimes = new long[0];
        }
        // ---- v2.29 diagnostics: field names + reject counts
        // only, never lyric content / Key / location ----
        java.util.List<String> allFieldNames =
                new java.util.ArrayList<>();
        // v2.52: notification/session/state fields first —
        // the diag summary truncates, and the metadata field
        // names (already known) used to crowd them out of
        // the log entirely
        for (String f : notiFieldNames) allFieldNames.add("noti:" + f);
        allFieldNames.addAll(sessionFieldNames);
        allFieldNames.addAll(stateFieldNames);
        for (String f : metaFieldNames) allFieldNames.add("meta:" + f);
        String diag = diagDue
                ? MusicState.lyricDiagSummary(allFieldNames,
                        deepPool, title, artist, album)
                : lastDiagSummary;
        if (diagDue) lastDiagSummary = diag;
        Diag.lyricStatus = lyricKeeper.status() + " | " + diag;
        Diag.lyricFieldNames = "meta: "
                + String.join(" ", metaFieldNames)
                + " | noti: " + String.join(" ", notiFieldNames)
                + " | " + String.join(" ", sessionFieldNames)
                + " " + String.join(" ", stateFieldNames);
        logLyricTransitions(pkg, cand != null,
                cand != null ? src : lyricKeeper.source(),
                MusicState.hasLyricStamp(candRaw),
                allFieldNames, diag);
    }

    /** v2.29 intermittent-lyric hunt: log every lyric
     *  presence flip （无->有 / 有->无 after retention ends or
     *  song/app clears), candidate disappearance/recovery
     *  while the keeper retains the line, source changes and
     *  candidate field-set changes. ErrorLog stamps the time;
     *  messages carry pkg, source field, empty-update count,
     *  field-name diff and reject-category counts — never
     *  lyric content. */
    private void logLyricTransitions(String pkg,
            boolean candPresent, String source,
            boolean candStamped,
            java.util.List<String> fieldNames, String diag) {
        boolean present = lyric != null;
        String where = "pkg=" + (pkg == null || pkg.isEmpty()
                ? "无" : pkg)
                + " 来源=" + (source == null || source.isEmpty()
                        ? "无" : source)
                + " 空更新=" + lyricKeeper.emptyUpdates()
                // v2.33: was the winning candidate raw LRC text?
                + " 带时间戳=" + (candPresent
                        ? (candStamped ? "是" : "否") : "无")
                // v2.55: hit path + listener diag on EVERY
                // lyric log line (v2.54 only logged it on
                // keeper events, which never fired here)
                + " 通知命中=" + NaviNotificationListener.lastHitHow
                + " " + NaviNotificationListener.lastDiag
                + " " + diag;
        java.util.Set<String> fieldSet =
                new java.util.TreeSet<>(fieldNames);
        if (lastFieldSet != null && !fieldSet.equals(lastFieldSet)) {
            java.util.Set<String> added =
                    new java.util.TreeSet<>(fieldSet);
            added.removeAll(lastFieldSet);
            java.util.Set<String> removed =
                    new java.util.TreeSet<>(lastFieldSet);
            removed.removeAll(fieldSet);
            ErrorLog.log("lyric", "字段集合变化 新增" + added
                    + " 减少" + removed
                    + " 歌词=" + (present ? "有" : "无")
                    + " " + where);
        }
        lastFieldSet = fieldSet;
        if (lastLyricPresent == null) {
            ErrorLog.log("lyric", "歌词状态（首次）="
                    + (present ? "有" : "无") + " " + where);
        } else if (present != lastLyricPresent) {
            ErrorLog.log("lyric", present
                    ? "歌词无->有 " + where
                    : "歌词有->无（保留期结束/切歌清） " + where);
        } else if (present && lastCandPresent != null
                && candPresent != lastCandPresent) {
            ErrorLog.log("lyric", candPresent
                    ? "歌词候选恢复（保留期结束） " + where
                    : "歌词候选消失（进入保留期，仍显示上一句） "
                            + where);
        } else if (present && candPresent
                && source != null && !source.isEmpty()
                && !source.equals(lastLyricSource)
                && !lastLyricSource.isEmpty()) {
            ErrorLog.log("lyric", "歌词来源变化 "
                    + lastLyricSource + "->" + source + " " + where);
        }
        lastLyricPresent = present;
        lastCandPresent = candPresent;
        if (candPresent && source != null && !source.isEmpty())
            lastLyricSource = source;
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
