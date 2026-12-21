package com.xiaonongxingchen.emotodash;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Real traffic-light countdown data only (v2.5). Gaode's public Navi
 * SDK does not expose live light colour/countdown, so this class only
 * parses data that actually arrives from the Gaode app itself:
 *  - its navigation notification text (NotificationListenerService)
 *  - its AUTONAVI_STANDARD_BROADCAST_SEND broadcast (KEY_TYPE 60073:
 *    trafficLightStatus / redLightCountDownSeconds / lightsData, per
 *    publicly documented car-edition protocol notes)
 * Nothing is estimated or fabricated: with no fresh real data the UI
 * shows nothing at all. Pure logic, desktop-testable.
 */
public final class TrafficLight {
    public static final int NONE = 0, RED = 1, YELLOW = 2, GREEN = 3;
    /** Data older than this is stale and must be hidden. */
    public static final long STALE_MS = 5000;

    private TrafficLight() {}

    // ---------- shared live state (written by listener/receiver) ----------
    private static int stateColor = NONE;
    private static int stateSeconds = -1;
    private static long stateAtMs = 0;

    public static synchronized void update(int color, int seconds, long nowMs) {
        if (color == NONE || seconds < 0 || seconds > 300) return;
        stateColor = color;
        stateSeconds = seconds;
        stateAtMs = nowMs;
    }

    public static synchronized void clear() {
        stateColor = NONE; stateSeconds = -1; stateAtMs = 0;
    }

    /** {color, remainingSeconds} or null when no fresh real data.
     *  Remaining counts down from the last received value; data not
     *  refreshed within STALE_MS hides the card entirely. */
    public static synchronized int[] current(long nowMs) {
        if (stateColor == NONE || stateAtMs == 0) return null;
        long age = nowMs - stateAtMs;
        if (age < 0 || age > STALE_MS) return null;
        int remain = stateSeconds - (int) (age / 1000);
        if (remain < 0) return null;
        return new int[]{stateColor, remain};
    }

    // ---------- notification text parsing ----------
    // 「红灯 23秒」「前方红灯，还剩23秒」「绿灯 8s」「黄灯3秒」…
    private static final Pattern P_COLOR_FIRST = Pattern.compile(
            "(红灯|绿灯|黄灯|红|绿|黄)[^0-9]{0,8}?(\\d{1,3})\\s*(?:秒|s|S)");
    // 「23秒后变绿」「还剩 12 秒变红灯」…
    private static final Pattern P_SECONDS_FIRST = Pattern.compile(
            "(\\d{1,3})\\s*秒[^0-9]{0,6}?(变绿|变红|变黄|绿灯|红灯|黄灯)");

    /** Parse countdown from Gaode navigation notification text.
     *  Returns {color, seconds} or null. Defensive: requires an
     *  explicit colour word AND a seconds value close together, so
     *  distances/times in the same notification never match. */
    public static int[] parseText(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = P_COLOR_FIRST.matcher(text);
        if (m.find()) {
            int sec = parseSeconds(m.group(2));
            int color = colorOfWord(m.group(1));
            if (color != NONE && sec >= 0) return new int[]{color, sec};
        }
        m = P_SECONDS_FIRST.matcher(text);
        if (m.find()) {
            int sec = parseSeconds(m.group(1));
            String w = m.group(2);
            // 「23秒后变绿」 means currently red with 23 s left;
            // 「12秒变红」 means currently green.
            int color = w.contains("绿") ? RED
                    : w.contains("红") ? GREEN
                    : w.contains("黄") ? GREEN : NONE;
            if (color != NONE && sec >= 0) return new int[]{color, sec};
        }
        return null;
    }

    private static int colorOfWord(String w) {
        if (w == null) return NONE;
        if (w.contains("红")) return RED;
        if (w.contains("黄")) return YELLOW;
        if (w.contains("绿")) return GREEN;
        return NONE;
    }

    private static int parseSeconds(String s) {
        try {
            int v = Integer.parseInt(s);
            return (v >= 0 && v <= 300) ? v : -1;
        } catch (Exception e) { return -1; }
    }

    // ---------- broadcast field parsing ----------
    /** Colour from a trafficLightStatus value of unknown type.
     *  Strings are matched by word; numeric codes are NOT guessed
     *  (no publicly verified mapping) and return NONE — the caller
     *  then relies on redLightCountDownSeconds implying red. */
    public static int colorOfStatus(Object status) {
        if (status == null) return NONE;
        String s = String.valueOf(status).trim();
        int c = colorOfWord(s);
        if (c != NONE) return c;
        String low = s.toLowerCase(java.util.Locale.US);
        if (low.contains("red")) return RED;
        if (low.contains("yellow") || low.contains("amber")) return YELLOW;
        if (low.contains("green")) return GREEN;
        return NONE;
    }

    public static int intOf(Object v, int fallback) {
        if (v instanceof Number) return ((Number) v).intValue();
        if (v != null) {
            try { return Integer.parseInt(String.valueOf(v).trim()); }
            catch (Exception ignored) {}
            try { return (int) Double.parseDouble(String.valueOf(v).trim()); }
            catch (Exception ignored) {}
        }
        return fallback;
    }

    /** Parse KEY_TYPE=60073 extras (already extracted as objects).
     *  redLightCountDownSeconds > 0 is by definition a red light;
     *  a parseable status word wins when present. lightsData is a
     *  JSON array string in cruise mode — first countdown wins. */
    public static int[] parseBroadcast(Object status, Object redCountDown,
                                       Object lightsData) {
        int sec = intOf(redCountDown, -1);
        int color = colorOfStatus(status);
        if (sec >= 0 && sec <= 300) {
            return new int[]{color != NONE ? color : RED, sec};
        }
        if (lightsData != null) {
            String json = String.valueOf(lightsData);
            Matcher m = Pattern.compile(
                    "redLightCountDownSeconds\"?\\s*[:=]\\s*\"?(\\d{1,3})")
                    .matcher(json);
            if (m.find()) {
                int s2 = parseSeconds(m.group(1));
                if (s2 >= 0) return new int[]{RED, s2};
            }
            // generic countdown field inside lightsData entries
            m = Pattern.compile(
                    "(?:countDown|countdown|remainSeconds|seconds)\"?\\s*[:=]\\s*\"?(\\d{1,3})")
                    .matcher(json);
            if (m.find() && color != NONE) {
                int s2 = parseSeconds(m.group(1));
                if (s2 >= 0) return new int[]{color, s2};
            }
        }
        return null;
    }
}
