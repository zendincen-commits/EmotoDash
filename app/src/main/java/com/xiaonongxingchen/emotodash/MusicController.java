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
            rawAlbumArtist, rawDisplaySubtitle, rawMetaLyric;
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
    // v2.33: while playing, re-check the lyric every 1s even
    // when no metadata/state update arrives (position-based
    // LRC line selection stays current)
    private boolean lyricTickScheduled;
    private final Runnable lyricTick = new Runnable() {
        @Override public void run() {
            lyricTickScheduled = false;
            if (!started || !playing || controller == null) return;
            readLyric();
            notifyChanged();
            scheduleLyricTick();
        }
    };
    private void scheduleLyricTick() {
        if (lyricTickScheduled || !started || !playing) return;
        lyricTickScheduled = true;
        handler.postDelayed(lyricTick, 1000); // v2.52: 1s, LRC line follows closer
    }
    private final java.util.List<String> metaTextCandidates =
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
            if (controller != null)
                handler.post(() -> { readLyric(); notifyChanged(); });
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
        metaTextCandidates.clear();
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
            metaTextCandidates.clear();
            metaFieldNames.clear();
            stateTextCandidates.clear();
            stateFieldNames.clear();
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
            metaTextCandidates.clear();
            metaFieldNames.clear();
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
        // v2.24: collect EVERY text metadata value as a lyric
        // candidate (private keys included); field names only to
        // Diag/ErrorLog, values never logged/stored. v2.29:
        // getText (CharSequence) instead of getString — values
        // stored as CharSequence were invisible to getString and
        // a lyric parked that way never reached the parser.
        metaTextCandidates.clear();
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
                        && !metaTextCandidates.contains(v))
                    metaTextCandidates.add(v);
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
        stateTextCandidates.clear();
        stateFieldNames.clear();
        try {
            collectExtras(s.getExtras(), "state:",
                    stateTextCandidates, stateFieldNames);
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
        collectExtras(b, prefix, outCandidates, outNames, 0);
    }

    /** v2.56: recurse into nested bundles (depth-capped) —
     *  网易云 session extras carry hicar.media.bundle.*
     *  entries whose payload sits one level down and was
     *  invisible to the flat scan. */
    private static void collectExtras(Bundle b, String prefix,
            java.util.List<String> outCandidates,
            java.util.List<String> outNames, int depth) {
        if (b == null || depth > 3) return;
        for (String k : b.keySet()) {
            outNames.add(prefix + k);
            Object v = null;
            try { v = b.get(k); } catch (Throwable ignored) {}
            if (v instanceof CharSequence) {
                String s = v.toString();
                if (!s.trim().isEmpty()
                        && !outCandidates.contains(s))
                    outCandidates.add(s);
            } else if (v instanceof CharSequence[]) {
                for (CharSequence cs : (CharSequence[]) v) {
                    if (cs == null) continue;
                    String s = cs.toString();
                    if (!s.trim().isEmpty()
                            && !outCandidates.contains(s))
                        outCandidates.add(s);
                }
            } else if (v instanceof Bundle) {
                collectExtras((Bundle) v, prefix + k + "/",
                        outCandidates, outNames, depth + 1);
            }
        }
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
                noti != null ? noti[1] : null);
        title = resolved[0];
        artist = resolved[1];
        String titleLyric = resolved[2];
        String[] newLines = MusicState.parseLyricLines(
                rawMetaLyric, title, artist);
        if (newLines.length > 0) {
            lyricLines = newLines;
            lyricTimes = MusicState.parseLyricTimes(
                    rawMetaLyric, title, artist);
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
        if (cand == null) {
            cand = MusicState.pickLyric(null,
                    noti != null ? noti[0] : null,
                    noti != null ? noti[1] : null,
                    noti != null ? noti[2] : null,
                    title, artist, album);
            if (cand != null) {
                src = "通知当前句";
                candRaw = noti != null ? noti[1] : null;
            }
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
        java.util.List<String> notiAll =
                NaviNotificationListener.notificationAllTextFor(
                        controller != null ? pkg : null,
                        title, artist);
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
        if (controller != null) {
            try {
                collectExtras(controller.getExtras(), "session:",
                        sessionCandidates, sessionFieldNames);
            } catch (Throwable t) {
                ErrorLog.logError("lyric", t);
            }
        }
        java.util.List<String> deepPool = new java.util.ArrayList<>();
        deepPool.addAll(notiAll);
        deepPool.addAll(metaTextCandidates);
        deepPool.addAll(sessionCandidates);
        deepPool.addAll(stateTextCandidates);
        if (cand == null) {
            String[] deep = MusicState
                    .pickLyricFromCandidatesRaw(deepPool,
                            title, artist, album, posMs);
            if (deep != null) {
                cand = deep[0]; candRaw = deep[1];
                src = "字段深挖（通知+元数据+会话）";
                // v2.52: deep-scan LRC blob also feeds the
                // full page's scrolling lines (previously only
                // the metadata lyric field did, so the big
                // page had no lines to advance through)
                if (newLines.length == 0
                        && MusicState.lyricStampCount(candRaw) >= 2) {
                    String[] dl = MusicState.parseLyricLines(
                            candRaw, title, artist);
                    if (dl.length >= 2) {
                        lyricLines = dl;
                        lyricTimes = MusicState.parseLyricTimes(
                                candRaw, title, artist);
                    }
                }
            }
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
        if (lyric == null) {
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
        String diag = MusicState.lyricDiagSummary(allFieldNames,
                deepPool, title, artist, album);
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
