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
        NaviNotificationListener self = instance;
        if (self == null || pkg == null) return null;
        try {
            StatusBarNotification[] all = self.getActiveNotifications();
            if (all == null) return null;
            for (StatusBarNotification sbn : all) {
                if (!pkg.equals(sbn.getPackageName())) continue;
                Notification n = sbn.getNotification();
                if (n == null || n.extras == null) continue;
                Bundle ex = n.extras;
                return new String[]{
                        str(ex.getCharSequence(Notification.EXTRA_TITLE)),
                        str(ex.getCharSequence(Notification.EXTRA_TEXT)),
                        str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT))};
                // (all-extras scan: notificationAllTextFor)
            }
        } catch (Throwable ignored) {}
        return null;
    }


    /** v2.24: EVERY text value in the playing app's own
     *  notification extras (big text, summary, info, text lines
     *  and any custom CharSequence/String extra — some players
     *  park the lyric line under a private key). Exact package
     *  match only, read on demand, nothing stored. Field names
     *  (never values) go to Diag for troubleshooting. */
    public static java.util.List<String> notificationAllTextFor(
            String pkg) {
        java.util.List<String> out = new java.util.ArrayList<>();
        NaviNotificationListener self = instance;
        if (self == null || pkg == null) return out;
        try {
            StatusBarNotification[] all = self.getActiveNotifications();
            if (all == null) return out;
            StringBuilder names = new StringBuilder();
            for (StatusBarNotification sbn : all) {
                if (!pkg.equals(sbn.getPackageName())) continue;
                Notification n = sbn.getNotification();
                if (n == null || n.extras == null) continue;
                Bundle ex = n.extras;
                // well-known fields first (most likely lyric hosts)
                String[] keys = {Notification.EXTRA_TEXT,
                        Notification.EXTRA_BIG_TEXT,
                        Notification.EXTRA_SUB_TEXT,
                        Notification.EXTRA_SUMMARY_TEXT,
                        Notification.EXTRA_INFO_TEXT,
                        Notification.EXTRA_TITLE,
                        Notification.EXTRA_TITLE_BIG};
                for (String k : keys) {
                    String v = str(ex.getCharSequence(k));
                    if (v != null && !v.trim().isEmpty()) out.add(v);
                }
                CharSequence[] lines =
                        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                if (lines != null)
                    for (CharSequence l : lines)
                        if (l != null && l.length() > 0)
                            out.add(l.toString());
                // then every other text extra under custom keys
                for (String k : ex.keySet()) {
                    Object v = null;
                    try { v = ex.get(k); } catch (Throwable ignored) {}
                    if (names.length() < 400)
                        names.append(k).append(' ');
                    if (v instanceof CharSequence
                            && ((CharSequence) v).length() > 0) {
                        String s = v.toString();
                        if (!out.contains(s)) out.add(s);
                    }
                }
            }
            if (names.length() > 0)
                Diag.lyricFieldNames = "noti: " + names.toString().trim();
        } catch (Throwable ignored) {}
        return out;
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
