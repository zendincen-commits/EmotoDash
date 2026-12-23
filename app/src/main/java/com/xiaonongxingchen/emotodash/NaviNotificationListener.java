package com.xiaonongxingchen.emotodash;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Traffic-light countdown source (v2.5): reads ONLY Gaode Map app
 * (com.autonavi.minimap) navigation notifications and extracts a
 * red/green countdown if the notification text actually contains
 * one. Other apps' notifications are ignored unread; nothing is
 * stored or transmitted. Requires the user to grant notification
 * access in system settings (Settings page has the shortcut).
 */
public class NaviNotificationListener extends NotificationListenerService {
    static final String GAODE_PKG = "com.autonavi.minimap";

    // v2.11: live instance so MusicController can ask for the
    // CURRENTLY PLAYING app's own notification line (lyric) — exact
    // package match only, read on demand, nothing stored.
    private static volatile NaviNotificationListener instance;

    // v2.54: last posted notification text per package (memory
    // only). User log 2026-12-23: 网易云 lyric line was in its
    // notification (title「歌名-歌手」, text=current line) yet
    // getActiveNotifications yielded zero noti: fields — vivo
    // hides / re-posts media notifications so the active list
    // misses them, while onNotificationPosted still sees each
    // lyric update. Cache those (title/text/sub + all text
    // extras + field names) and fall back to the cache; also
    // match a media-session notification posted under another
    // package when its title names the playing song.
    static final class Cached {
        String pkg, title, text, sub, names;
        java.util.List<String> all = new java.util.ArrayList<>();
        boolean media;
        long atMs;
    }
    private static final java.util.Map<String, Cached> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** How the last lookup hit: 活动通知/缓存/媒体匹配/无. */
    public static volatile String lastHitHow = "无";
    /** v2.55 diag (package names / counts only, no content):
     *  listener state, active-notification count, cached
     *  packages, last posted package + media flag. The
     *  v2.54 log carried none of this on the lines that
     *  actually appeared, so the miss was undiagnosable. */
    public static volatile String lastDiag = "监听=未知";
    private static volatile String lastPosted = "无";
    private static final java.util.Set<String> LOGGED_POST =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile long lastRebindMs;
    private static volatile long lastToggleMs;
    private static volatile long unboundSinceMs;
    private static volatile Boolean lastGranted;
    /** v2.56: for the music page hint — lyric missing
     *  because the listener is unbound reads differently
     *  from a song that simply has no lyric. */
    public static boolean isConnected() { return instance != null; }
    public static boolean accessGranted() {
        return Boolean.TRUE.equals(lastGranted);
    }

    /** v2.55/v2.56: after an overwrite install / process
     *  restart the listener may stay unbound while media
     *  sessions still answer — then no notification is ever
     *  seen （网易云歌词只在通知里）. User log 2026-12-23:
     *  requestRebind alone never reconnected it. Escalate
     *  per MusicState.listenerRebindAction: requestRebind,
     *  then toggle the component enabled state (forces the
     *  system to rebind a stale binding), throttled. The
     *  granted state is logged on change so the next log
     *  separates 未授予 from 已授予但未绑定. */
    public static void ensureBound(Context ctx) {
        if (ctx == null) return;
        if (instance != null) { unboundSinceMs = 0; return; }
        long now = System.currentTimeMillis();
        if (unboundSinceMs <= 0) unboundSinceMs = now;
        ComponentName cn = new ComponentName(ctx,
                NaviNotificationListener.class);
        boolean granted = false;
        try {
            String enabled = android.provider.Settings.Secure
                    .getString(ctx.getContentResolver(),
                            "enabled_notification_listeners");
            if (enabled != null)
                for (String part : enabled.split(":")) {
                    ComponentName c =
                            ComponentName.unflattenFromString(part);
                    if (cn.equals(c)) { granted = true; break; }
                }
        } catch (Throwable ignored) {}
        if (lastGranted == null || lastGranted != granted) {
            lastGranted = granted;
            ErrorLog.log("lyric", "通知使用权="
                    + (granted ? "已授予" : "未授予")
                    + " 监听=未连接");
        }
        int action = MusicState.listenerRebindAction(false,
                granted, unboundSinceMs, lastRebindMs,
                lastToggleMs, now);
        try {
            if (action == MusicState.REBIND_TOGGLE) {
                lastToggleMs = now;
                lastRebindMs = now;
                PackageManager pm = ctx.getPackageManager();
                pm.setComponentEnabledSetting(cn,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
                pm.setComponentEnabledSetting(cn,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP);
                requestRebind(cn);
                ErrorLog.log("lyric",
                        "通知监听仍未连接，已切换组件状态强制重绑");
            } else if (action == MusicState.REBIND_REQUEST) {
                lastRebindMs = now;
                requestRebind(cn);
                ErrorLog.log("lyric",
                        "通知监听未连接，已请求重新绑定");
            }
        } catch (Throwable t) {
            ErrorLog.logError("lyric", t);
        }
    }

    private static void refreshDiag(int activeCount) {
        lastDiag = "监听=" + (instance != null ? "已连接" : "未连接")
                + " 活动通知=" + activeCount
                + " 缓存包=" + CACHE.keySet()
                + " 最近通知=" + lastPosted;
    }

    private static Cached snapshot(StatusBarNotification sbn) {
        try {
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return null;
            Bundle ex = n.extras;
            Cached c = new Cached();
            c.pkg = sbn.getPackageName();
            c.title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            c.text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            c.sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            c.media = ex.containsKey(Notification.EXTRA_MEDIA_SESSION)
                    || (n.category != null
                        && n.category.equals(Notification.CATEGORY_TRANSPORT));
            c.atMs = System.currentTimeMillis();
            StringBuilder names = new StringBuilder();
            String[] keys = {Notification.EXTRA_TEXT,
                    Notification.EXTRA_BIG_TEXT,
                    Notification.EXTRA_SUB_TEXT,
                    Notification.EXTRA_SUMMARY_TEXT,
                    Notification.EXTRA_INFO_TEXT,
                    Notification.EXTRA_TITLE,
                    Notification.EXTRA_TITLE_BIG};
            for (String k : keys) {
                String v = str(ex.getCharSequence(k));
                if (v != null && !v.trim().isEmpty()
                        && !c.all.contains(v)) c.all.add(v);
            }
            CharSequence[] lines =
                    ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null)
                for (CharSequence l : lines)
                    if (l != null && l.length() > 0
                            && !c.all.contains(l.toString()))
                        c.all.add(l.toString());
            collectBundleText(ex, "", c.all, names, 0);
            c.names = names.toString().trim();
            return c;
        } catch (Throwable ignored) { return null; }
    }

    /** v2.56: text values from a Bundle, recursing into
     *  nested bundles (depth-capped) — some players park
     *  lyric/custom text one level down (e.g. hicar-style
     *  bundles); field NAMES only ever logged. */
    static void collectBundleText(Bundle b, String prefix,
            java.util.List<String> out, StringBuilder names,
            int depth) {
        if (b == null || depth > 3) return;
        for (String k : b.keySet()) {
            Object v = null;
            try { v = b.get(k); } catch (Throwable ignored) {}
            if (names != null && names.length() < 400)
                names.append(prefix).append(k).append(' ');
            if (v instanceof CharSequence
                    && ((CharSequence) v).length() > 0) {
                String s = v.toString();
                if (!out.contains(s)) out.add(s);
            } else if (v instanceof CharSequence[]) {
                for (CharSequence cs : (CharSequence[]) v)
                    if (cs != null && cs.length() > 0
                            && !out.contains(cs.toString()))
                        out.add(cs.toString());
            } else if (v instanceof Bundle) {
                collectBundleText((Bundle) v, prefix + k + "/",
                        out, names, depth + 1);
            }
        }
    }

    private static Cached lookup(String pkg, String songTitle,
                                 String artist) {
        long now = System.currentTimeMillis();
        NaviNotificationListener self = instance;
        int activeCount = -1;
        Cached activeExact = null;
        if (self != null) {
            try {
                StatusBarNotification[] all =
                        self.getActiveNotifications();
                if (all != null) {
                    activeCount = all.length;
                    Cached mediaMatch = null;
                    for (StatusBarNotification sbn : all) {
                        Cached c = snapshot(sbn);
                        if (c == null) continue;
                        // seed/refresh cache from active list
                        if (c.media || GAODE_PKG.equals(c.pkg)
                                || MusicState.isKnownMusicPkg(c.pkg))
                            CACHE.put(c.pkg, c);
                        if (pkg != null && pkg.equals(c.pkg)) {
                            // an empty/island placeholder from
                            // the playing app must not shadow a
                            // usable cached lyric notification
                            boolean usable =
                                    MusicState.notiTitleMatchesSong(
                                            c.title, songTitle, artist)
                                    || (c.title != null
                                        && !c.title.trim().isEmpty()
                                        && c.text != null
                                        && !c.text.trim().isEmpty());
                            if (usable && activeExact == null)
                                activeExact = c;
                        } else if (mediaMatch == null
                                && c.text != null
                                && !c.text.trim().isEmpty()
                                && MusicState.notiTitleMatchesSong(
                                        c.title, songTitle, artist)) {
                            // v2.55: title naming this song is
                            // proof enough; media flag may be
                            // stripped by the island
                            mediaMatch = c;
                        }
                    }
                    refreshDiag(activeCount);
                    if (activeExact != null) {
                        lastHitHow = "活动通知";
                        return activeExact;
                    }
                    if (mediaMatch != null) {
                        lastHitHow = "媒体匹配";
                        return mediaMatch;
                    }
                }
            } catch (Throwable ignored) {}
        }
        refreshDiag(activeCount);
        Cached c = pkg == null ? null : CACHE.get(pkg);
        if (c != null && MusicState.notiCacheUsable(
                MusicState.notiTitleMatchesSong(c.title,
                        songTitle, artist),
                now - c.atMs)) {
            lastHitHow = "缓存";
            return c;
        }
        // media notification cached under another package
        Cached best = null;
        for (Cached v : CACHE.values()) {
            if (v.text != null && !v.text.trim().isEmpty()
                    && MusicState.notiTitleMatchesSong(
                            v.title, songTitle, artist)
                    && MusicState.notiCacheUsable(true,
                            now - v.atMs)
                    && (best == null || v.atMs > best.atMs))
                best = v;
        }
        if (best != null) { lastHitHow = "媒体匹配缓存"; return best; }
        lastHitHow = instance == null ? "监听未连接" : "无";
        return null;
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        unboundSinceMs = 0;
        // v2.55: seed the cache with already-active media /
        // music notifications — after an update the playing
        // app may not re-post until the next lyric line.
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null)
                for (StatusBarNotification sbn : all) {
                    Cached c = snapshot(sbn);
                    if (c != null && (c.media
                            || GAODE_PKG.equals(c.pkg)
                            || MusicState.isKnownMusicPkg(c.pkg)))
                        CACHE.put(c.pkg, c);
                }
            refreshDiag(all == null ? -1 : all.length);
        } catch (Throwable ignored) {}
        ErrorLog.log("lyric", "通知监听已连接 " + lastDiag);
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        unboundSinceMs = System.currentTimeMillis();
        ErrorLog.log("lyric", "通知监听已断开");
    }

    /** {title, text, subText} of the given package's active
     *  notification, or null. Only ever called with the active
     *  media session's package (music lyric line). */
    public static String[] notificationTextFor(String pkg) {
        return notificationTextFor(pkg, null, null);
    }

    public static String[] notificationTextFor(String pkg,
            String songTitle, String artist) {
        Cached c = lookup(pkg, songTitle, artist);
        if (c == null) return null;
        return new String[]{c.title, c.text, c.sub};
    }

    /** v2.24: EVERY text value in the playing app's own
     *  notification extras (big text, summary, info, text lines
     *  and any custom CharSequence/String extra — some players
     *  park the lyric line under a private key). Exact package
     *  match only, read on demand, nothing stored. Field names
     *  (never values) go to Diag for troubleshooting. */
    public static java.util.List<String> notificationAllTextFor(
            String pkg) {
        return notificationAllTextFor(pkg, null, null);
    }

    public static java.util.List<String> notificationAllTextFor(
            String pkg, String songTitle, String artist) {
        Cached c = lookup(pkg, songTitle, artist);
        if (c == null) return new java.util.ArrayList<>();
        if (c.names != null && !c.names.isEmpty())
            Diag.lyricFieldNames = "noti: " + c.names;
        return new java.util.ArrayList<>(c.all);
    }

    private static String str(CharSequence cs) {
        return cs == null ? null : cs.toString();
    }

    /** v2.11: pinged (package name only) when any notification
     *  posts, so the music page can re-read the playing app's lyric
     *  line promptly. The callback itself decides relevance. */
    public static volatile java.util.function.Consumer<String> musicPing;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            Cached snap = snapshot(sbn);
            if (snap != null && snap.pkg != null) {
                lastPosted = snap.pkg + "/media="
                        + (snap.media ? "是" : "否");
                // v2.55: known music packages cached even
                // without the media flag (网易云 on vivo)
                if (snap.media || GAODE_PKG.equals(snap.pkg)
                        || MusicState.isKnownMusicPkg(snap.pkg))
                    CACHE.put(snap.pkg, snap);
                if ((snap.media
                        || MusicState.isKnownMusicPkg(snap.pkg))
                        && LOGGED_POST.add(snap.pkg))
                    ErrorLog.log("lyric", "通知到达 pkg="
                            + snap.pkg + " media="
                            + (snap.media ? "是" : "否")
                            + " 有标题=" + (snap.title != null
                                    && !snap.title.trim().isEmpty()
                                    ? "是" : "否")
                            + " 有正文=" + (snap.text != null
                                    && !snap.text.trim().isEmpty()
                                    ? "是" : "否"));
            }
            java.util.function.Consumer<String> ping = musicPing;
            if (ping != null) {
                try { ping.accept(sbn.getPackageName()); }
                catch (Throwable ignored) {}
            }
            if (!GAODE_PKG.equals(sbn.getPackageName())) return;
            if (!Prefs.trafficLight(this)) return;
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle ex = n.extras;
            StringBuilder sb = new StringBuilder();
            append(sb, ex.getCharSequence(Notification.EXTRA_TITLE));
            append(sb, ex.getCharSequence(Notification.EXTRA_TEXT));
            append(sb, ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            append(sb, ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            append(sb, ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
            CharSequence[] lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) for (CharSequence l : lines) append(sb, l);
            int[] parsed = TrafficLight.parseText(sb.toString());
            if (parsed != null) {
                TrafficLight.update(parsed[0], parsed[1],
                        System.currentTimeMillis());
            }
        } catch (Throwable ignored) {}
    }

    private static void append(StringBuilder sb, CharSequence cs) {
        if (cs != null && cs.length() > 0) sb.append(cs).append(' ');
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            // v2.55: do NOT drop the cached lyric
            // notification on removal — vivo's media island
            // removes the original right after posting, which
            // wiped the v2.54 cache before it was ever read.
            // Staleness is guarded by notiCacheUsable.
            // v2.25: music lyric may have vanished with the
            // notification — let the music page re-read (no stale)
            java.util.function.Consumer<String> ping = musicPing;
            if (ping != null) {
                try { ping.accept(sbn.getPackageName()); }
                catch (Throwable ignored) {}
            }
            if (GAODE_PKG.equals(sbn.getPackageName()))
                TrafficLight.clear();
        } catch (Throwable ignored) {}
    }
}
