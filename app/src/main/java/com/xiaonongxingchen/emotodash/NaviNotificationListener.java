package com.xiaonongxingchen.emotodash;

import android.app.Notification;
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
            for (String k : ex.keySet()) {
                Object v = null;
                try { v = ex.get(k); } catch (Throwable ignored) {}
                if (names.length() < 400) names.append(k).append(' ');
                if (v instanceof CharSequence
                        && ((CharSequence) v).length() > 0) {
                    String s = v.toString();
                    if (!c.all.contains(s)) c.all.add(s);
                }
            }
            c.names = names.toString().trim();
            return c;
        } catch (Throwable ignored) { return null; }
    }

    private static Cached lookup(String pkg, String songTitle,
                                 String artist) {
        NaviNotificationListener self = instance;
        if (self != null) {
            try {
                StatusBarNotification[] all =
                        self.getActiveNotifications();
                if (all != null) {
                    Cached mediaMatch = null;
                    for (StatusBarNotification sbn : all) {
                        if (pkg != null
                                && pkg.equals(sbn.getPackageName())) {
                            Cached c = snapshot(sbn);
                            if (c != null) {
                                lastHitHow = "活动通知";
                                return c;
                            }
                        } else if (mediaMatch == null) {
                            Cached c = snapshot(sbn);
                            if (c != null && c.media
                                    && MusicState.notiTitleMatchesSong(
                                            c.title, songTitle, artist))
                                mediaMatch = c;
                        }
                    }
                    if (mediaMatch != null) {
                        lastHitHow = "媒体匹配";
                        return mediaMatch;
                    }
                }
            } catch (Throwable ignored) {}
        }
        Cached c = pkg == null ? null : CACHE.get(pkg);
        if (c != null) { lastHitHow = "缓存"; return c; }
        // media notification cached under another package
        Cached best = null;
        for (Cached v : CACHE.values()) {
            if (v.media && MusicState.notiTitleMatchesSong(
                    v.title, songTitle, artist)
                    && (best == null || v.atMs > best.atMs))
                best = v;
        }
        if (best != null) { lastHitHow = "媒体匹配缓存"; return best; }
        lastHitHow = instance == null ? "监听未连接" : "无";
        return null;
    }

    @Override
    public void onListenerConnected() { instance = this; }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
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
            if (snap != null && snap.pkg != null
                    && (snap.media || GAODE_PKG.equals(snap.pkg)))
                CACHE.put(snap.pkg, snap);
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
            if (sbn.getPackageName() != null)
                CACHE.remove(sbn.getPackageName());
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
