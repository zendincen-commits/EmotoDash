package com.xiaonongxingchen.emotodash;

/**
 * Music mini-page pure logic (v2.11), desktop-tested.
 *
 * Gesture: a decisive horizontal swipe starting on the speed card
 * (cabin) / speed disc (scatter) opens the music page (swipe left);
 * swiping right on the music page returns. Vertical moves, slow
 * drags and map pans must never trigger it.
 *
 * Lyrics: only ever text that actually exists — MediaMetadata lyric
 * fields or the current lyric line the playing app itself puts in
 * its notification. Nothing is fetched, guessed or fabricated; when
 * neither exists the UI shows 「暂无歌词」.
 */
public final class MusicState {
    private MusicState() {}

    // ---------- swipe classification ----------
    public static final int SWIPE_NONE = 0, SWIPE_LEFT = 1, SWIPE_RIGHT = 2;
    /** Minimum horizontal travel (dp) for a page swipe. */
    public static final float SWIPE_MIN_DP = 40f;
    /** Horizontal must dominate vertical by this factor. */
    public static final float SWIPE_DOMINANCE = 1.6f;
    /** Slower than this is a drag, not a page swipe. */
    public static final long SWIPE_MAX_MS = 700;

    /**
     * Classify a touch stream as a page swipe.
     * @param dxPx total horizontal travel (up - down), px
     * @param dyPx total vertical travel, px
     * @param durationMs down->now duration
     * @param dpPx pixels per dp
     */
    public static int classifySwipe(float dxPx, float dyPx,
                                    long durationMs, float dpPx) {
        if (dpPx <= 0) return SWIPE_NONE;
        if (durationMs < 0 || durationMs > SWIPE_MAX_MS) return SWIPE_NONE;
        float adx = Math.abs(dxPx), ady = Math.abs(dyPx);
        if (adx < SWIPE_MIN_DP * dpPx) return SWIPE_NONE;
        if (adx < ady * SWIPE_DOMINANCE) return SWIPE_NONE;
        return dxPx < 0 ? SWIPE_LEFT : SWIPE_RIGHT;
    }

    // ---------- v2.12 follow-finger page drag ----------
    /** Horizontal travel (dp) that commits a page change on release. */
    public static final float DRAG_COMMIT_DP = 40f;
    /** Travel (dp) before a touch on the speed card/disc/music page
     *  becomes a page drag (below this it is still a tap/long-press). */
    public static final float DRAG_START_DP = 10f;
    public static final int DECIDE_OPEN = 1, DECIDE_CLOSE = 2;

    /** True once a touch stream is a horizontal page drag: enough
     *  travel and clearly horizontal, so taps, long-presses and
     *  vertical drags never start one. Slow drags DO start (the page
     *  follows the finger); the commit decision happens on release. */
    public static boolean isPageDragStart(float dxPx, float dyPx,
                                          float dpPx) {
        if (dpPx <= 0) return false;
        float adx = Math.abs(dxPx), ady = Math.abs(dyPx);
        return adx >= DRAG_START_DP * dpPx
                && adx >= ady * 1.2f;
    }

    /** Music-page openness 0..1 while dragging: base 0 (closed,
     *  swipe left opens) or 1 (open, swipe right closes), moved by
     *  dx over the full page travel, clamped. */
    public static float dragFraction(boolean baseOpen, float dxPx,
                                     float travelPx) {
        if (travelPx <= 0) return baseOpen ? 1f : 0f;
        float f = (baseOpen ? 1f : 0f) - dxPx / travelPx;
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    /** Release decision: commit past DRAG_COMMIT_DP in the page
     *  direction, or past half-open; a quick flick commits with
     *  less travel. Otherwise revert to the base page (slow drag
     *  halfway and release bounces back). */
    public static int dragDecision(boolean baseOpen, float dxPx,
                                   long durationMs, float dpPx,
                                   float fraction) {
        float dxDp = dpPx > 0 ? dxPx / dpPx : 0f;
        boolean flick = durationMs > 0 && durationMs <= 280
                && Math.abs(dxDp) >= 24f;
        if (!baseOpen) {
            return (dxDp <= -DRAG_COMMIT_DP || fraction >= 0.5f
                    || (flick && dxDp < 0)) ? DECIDE_OPEN : DECIDE_CLOSE;
        }
        return (dxDp >= DRAG_COMMIT_DP || fraction <= 0.5f
                || (flick && dxDp > 0)) ? DECIDE_CLOSE : DECIDE_OPEN;
    }

    /** v2.12 touch ownership: a touch starting on an essential
     *  module (cabin / speed disc / arc / music page) is consumed
     *  by the app and must never reach the Gaode map — except a
     *  press on a music button, which the music view itself
     *  consumes (still never the map). */
    public static boolean consumeZoneTouch(boolean onEssentialZone,
                                           boolean onMusicButton) {
        return onEssentialZone && !onMusicButton;
    }

    /** While the music page is open, dragging, or still animating
     *  out, secondary modules (chips/follow/zoom/dock/capsules)
     *  stay hidden so nothing overlaps the page or speed pill. */
    public static boolean secondaryHiddenForMusic(boolean musicOpen,
                                                  boolean dragging,
                                                  float musicT) {
        return musicOpen || dragging || musicT > 0.01f;
    }

    // ---------- playback progress ----------
    /** Current position extrapolated from the last PlaybackState
     *  report; clamped to [0, duration] when duration is known. */
    public static long positionAt(long basePosMs, float speed,
                                  long baseAtMs, long nowMs,
                                  long durationMs) {
        long pos = basePosMs;
        if (speed > 0 && nowMs > baseAtMs)
            pos += (long) ((nowMs - baseAtMs) * speed);
        if (pos < 0) pos = 0;
        if (durationMs > 0 && pos > durationMs) pos = durationMs;
        return pos;
    }

    /** v2.52: some players intermittently report a stale
     *  PlaybackState position (0 / song start) while playing
     *  mid-song. Accepting it rewinds the extrapolated
     *  position, so position-based LRC selection snaps back
     *  to the first lines and the lyric looks stuck /
     *  unrecognised (user log 2026-12-22: deep-scan stamped
     *  lyric, same line stale over and over). A big rewind
     *  while playing is ignored (extrapolation continues)
     *  unless the caller confirms it (real seek / track
     *  change: allowRewind) or playback is paused.
     *  Returns {basePosMs, baseAtMs, rewindIgnored?1:0}. */
    public static long[] resolvePlaybackBase(long prevBasePosMs,
            float prevSpeed, long prevBaseAtMs,
            long reportedPosMs, boolean playing, long nowMs,
            long durationMs, boolean allowRewind) {
        long reported = Math.max(0, reportedPosMs);
        if (playing && !allowRewind && prevBaseAtMs > 0
                && prevSpeed > 0) {
            long extrapolated = positionAt(prevBasePosMs,
                    prevSpeed, prevBaseAtMs, nowMs, durationMs);
            if (reported < extrapolated - 4000)
                return new long[]{extrapolated, nowMs, 1};
        }
        return new long[]{reported, nowMs, 0};
    }

    /** 0..1 progress fraction, -1 when duration unknown. */
    public static float progressFrac(long posMs, long durationMs) {
        if (durationMs <= 0) return -1f;
        float f = posMs / (float) durationMs;
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    /** m:ss (or h:mm:ss past an hour); "--:--" when unknown. */
    public static String fmtTime(long ms) {
        if (ms < 0) return "--:--";
        long s = ms / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return h + ":" + pad(m) + ":" + pad(sec);
        return m + ":" + pad(sec);
    }

    private static String pad(long v) { return v < 10 ? "0" + v : "" + v; }

    // ---------- lyric extraction (real text only) ----------
    // v2.29 reject-reason categories for the diagnostic log:
    // counts + field names only, never candidate content.
    public static final String REJECT_EMPTY = "空",
            REJECT_SHORT = "太短", REJECT_ID = "数字ID",
            REJECT_NO_LETTER = "无字母", REJECT_URL_PKG = "URL/包名",
            REJECT_ECHO = "回声", REJECT_COMBO = "组合元数据",
            REJECT_BANNER = "横幅/时间";

    /** v2.25/v2.29: why a text can never be a lyric line, or
     *  null when it could be one — pure-digit / long numeric
     *  IDs (the v2.24 deep scan showed a 19-digit media id as
     *  "lyrics"), hex/UUID ids, URLs, package-name-shaped
     *  strings, bare timestamps, and any text with no letters
     *  at all (CJK counts as letters). v2.29: a long spaceless
     *  token is only ID-like when it carries digits, an
     *  underscore or mixed case — a plain long English word
     *  ("unforgettable…") is no longer rejected outright. */
    static String nonLyricReason(String s) {
        if (s == null || s.trim().isEmpty()) return REJECT_EMPTY;
        String t = s.trim();
        if (t.length() < 2) return REJECT_SHORT;
        if (t.contains("://") || t.startsWith("www."))
            return REJECT_URL_PKG;
        if (t.matches("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$"))
            return REJECT_URL_PKG; // package-name shaped
        // v2.58: qualified class names from system extras
        // (android.template = "android.app.Notification$MediaStyle"
        // was deep-scanned and shown as the lyric after a track
        // change) — $-inner-class / dotted spaceless system names
        if (t.indexOf(' ') < 0 && t.indexOf('.') > 0
                && t.matches("^[A-Za-z][A-Za-z0-9_.$]*$"))
            return REJECT_URL_PKG;
        if (t.matches("^\\d{1,2}:\\d{2}(:\\d{2})?$"))
            return REJECT_BANNER;
        int letters = 0, digits = 0, spaces = 0;
        boolean lower = false, upper = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (c >= 'a' && c <= 'z') lower = true;
                if (c >= 'A' && c <= 'Z') upper = true;
            } else if (Character.isDigit(c)) digits++;
            else if (Character.isWhitespace(c)) spaces++;
        }
        if (letters == 0)
            return digits > 0 ? REJECT_ID : REJECT_NO_LETTER;
        if (digits >= 6 && digits > letters * 2) return REJECT_ID;
        // long spaceless id-ish token (hex / base-ish / media id)
        if (spaces == 0 && t.length() >= 14
                && t.matches("^[A-Za-z0-9_\\-]+$")
                && (digits > 0 || t.indexOf('_') >= 0
                        || (lower && upper)))
            return REJECT_ID;
        return null;
    }

    public static boolean isNonLyricText(String s) {
        return nonLyricReason(s) != null;
    }

    // ---------- v2.33 LRC timestamp stamps ----------
    // The deep scan grabbed a raw LRC line whose stamp rode at
    // the END ("…sacred [00:11]") — only leading stamps were
    // stripped, so the stamp showed in the UI and the static
    // first line stayed pinned while the song moved on.
    private static final java.util.regex.Pattern LRC_STAMP =
            java.util.regex.Pattern.compile(
                    "\\[(\\d{1,2}):(\\d{2})(?:[.,](\\d{1,3}))?\\]");

    /** First [mm:ss(.xx)] stamp in the text, ms, or -1. */
    public static long lyricStampMs(String s) {
        if (s == null) return -1;
        java.util.regex.Matcher m = LRC_STAMP.matcher(s);
        if (!m.find()) return -1;
        long frac = 0;
        if (m.group(3) != null)
            frac = Long.parseLong((m.group(3) + "000")
                    .substring(0, 3));
        return (Long.parseLong(m.group(1)) * 60
                + Long.parseLong(m.group(2))) * 1000 + frac;
    }

    public static boolean hasLyricStamp(String s) {
        return lyricStampMs(s) >= 0;
    }

    /** How many [mm:ss] stamps a text carries. */
    public static int lyricStampCount(String s) {
        if (s == null) return 0;
        java.util.regex.Matcher m = LRC_STAMP.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** v2.52: normalise an LRC blob for line parsing. Some
     *  players park the whole lyric text in one field with
     *  NO newlines ("[00:11]line one[00:17]line two…") or
     *  with literal backslash-n escapes; line splitting then
     *  saw one giant line and cleanLyric pinned its first
     *  line forever (log: deep-scan stamped source, same
     *  line stale repeatedly). With >=2 stamps, break the
     *  text at every stamp so each stamped line parses and
     *  position-based selection can advance. */
    public static String normalizeLrcText(String raw) {
        if (raw == null) return null;
        String t = raw.replace("\\r\\n", "\n")
                .replace("\\n", "\n").replace("\\r", "\n");
        if (lyricStampCount(t) < 2) return t;
        return LRC_STAMP.matcher(t).replaceAll("\n$0");
    }

    /** Line of an LRC blob current at posMs, or null when
     *  the text is not a multi-stamp LRC blob. Intro / long
     *  gap yields the nearest line (never nothing). */
    public static String lrcLineAt(String raw, String title,
                                   String artist, long posMs) {
        if (lyricStampCount(raw) < 2) return null;
        String[] lines = parseLyricLines(raw, title, artist);
        if (lines.length == 0) return null;
        long[] times = parseLyricTimes(raw, title, artist);
        int idx = posMs >= 0 ? lyricIndexAt(times, posMs) : -1;
        if (idx < 0) idx = 0;
        if (idx >= lines.length) idx = lines.length - 1;
        return lines[idx];
    }

    /** Remove [mm:ss.xx] stamps ANYWHERE in the line (leading,
     *  trailing or embedded) and tidy the leftover spaces. */
    public static String stripLyricStamps(String s) {
        if (s == null) return null;
        return LRC_STAMP.matcher(s).replaceAll(" ")
                .replaceAll("\\s+", " ").trim();
    }

    /** A stamped single line is only the CURRENT line near its
     *  stamp: a little early is fine, ~10s after it the song
     *  has moved on and the line must not pose as current. */
    public static boolean stampNearPosition(long stampMs,
                                            long positionMs) {
        if (stampMs < 0 || positionMs < 0) return false;
        return positionMs >= stampMs - 1500
                && positionMs <= stampMs + 10000;
    }

    /** Banner / app-name texts that are never a lyric line. */
    static boolean isBannerText(String t) {
        if (t == null) return true;
        String s = t.trim();
        if (s.contains("正在播放") || s.contains("正在为您播放"))
            return true;
        switch (s) {
            case "汽水音乐": case "网易云音乐": case "QQ音乐":
            case "酷狗音乐": case "酷我音乐": case "小米音乐":
            case "Spotify": case "音乐":
                return true;
            default:
                return s.matches("^\\d{1,2}:\\d{2}(:\\d{2})?$");
        }
    }

    /** v2.25/v2.29 candidate score: real lyric sentences (CJK
     *  or spaced words, punctuation, sane length) beat metadata
     *  fragments. -1 = rejected outright. v2.29 rebalance: CJK
     *  used to score 4/char ON TOP of the letter count, so a
     *  12-char Chinese fragment (~72) outscored a full English
     *  lyric sentence (~57) and English lines lost the deep-scan
     *  contest; now a Chinese sentence and an English sentence
     *  of comparable length score comparably, and spaced-word
     *  structure (words/spaces) counts for English. */
    public static int lyricScore(String s) {
        if (isNonLyricText(s)) return -1;
        String t = s.trim();
        int cjk = 0, letters = 0, digits = 0, spaces = 0;
        int punct = 0, words = 0;
        boolean inWord = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) {
                cjk++; letters++; inWord = false;
            } else if (Character.isLetter(c)) {
                letters++;
                if (!inWord) { words++; inWord = true; }
            } else if (Character.isDigit(c)) { digits++; inWord = false; }
            else if (Character.isWhitespace(c)) { spaces++; inWord = false; }
            else {
                if ("，。！？、；：,.!?;:'\"’".indexOf(c) >= 0) punct++;
                if (c != '\'' && c != '’') inWord = false;
            }
        }
        int score = Math.min(letters, 36)
                + Math.min(cjk, 18) * 2
                + Math.min(spaces, 10) * 2
                + Math.min(words, 8)
                + Math.min(punct, 4) * 4;
        if (t.length() >= 4 && t.length() <= 60) score += 12;
        if (t.length() > 60) score -= 15;
        score -= digits * 3;
        return score;
    }

    /**
     * Pick a lyric line from candidate texts that actually exist.
     * Candidates: metadata lyric field, notification text /
     * sub-text, and (v2.23, last) the notification title — some
     * 汽水音乐 shapes put the current lyric line there while the
     * song name lives in metadata; the echo filter below still
     * rejects it whenever it merely repeats title/artist/album,
     * so the song name can never pose as a lyric. Returns
     * null when no real lyric text is present — the UI then shows
     * 「暂无歌词」, never the song name as a stand-in.
     */
    public static String pickLyric(String metadataLyric,
                                   String notiTitle, String notiText,
                                   String notiSubText,
                                   String songTitle, String artist) {
        return pickLyric(metadataLyric, notiTitle, notiText,
                notiSubText, songTitle, artist, null);
    }

    public static String pickLyric(String metadataLyric,
                                   String notiTitle, String notiText,
                                   String notiSubText,
                                   String songTitle, String artist,
                                   String album) {
        return pickLyric(metadataLyric, notiTitle, notiText,
                notiSubText, songTitle, artist, album,
                (String[]) null);
    }

    /** v2.61: extraNames = previous track title/artist — a
     *  lagging notification carrying the previous combo must
     *  not win over the real current line. */
    public static String pickLyric(String metadataLyric,
                                   String notiTitle, String notiText,
                                   String notiSubText,
                                   String songTitle, String artist,
                                   String album,
                                   String[] extraNames) {
        String fromMeta = lyricStampCount(metadataLyric) >= 2
                ? null
                : cleanLyric(metadataLyric, songTitle,
                        artist, album);
        if (fromMeta != null) return fromMeta;
        // v2.29: scored, not first-wins — a metadata fragment in
        // the notification text must not beat a real (e.g.
        // English) lyric sentence riding the title/sub-text.
        // Small priority bonus keeps text > sub-text > title on
        // near-ties, as before.
        String[] r = pickNotificationLyricRaw(
                new String[]{notiText, notiSubText, notiTitle},
                new int[]{6, 3, 0}, songTitle, artist, album,
                extraNames);
        return r == null ? null : r[0];
    }

    /** v2.62: why a notification-field candidate cannot be the
     *  current line, or null when it can compete. This is the
     *  FULL filter the notification pick applies (echo / combo /
     *  tight-combo / class-name / banner via cleanLyric), shared
     *  with the candidate diagnostics so a field's logged verdict
     *  matches the pick exactly. A multi-stamp LRC blob is not a
     *  current line here (the position-aware deep scan owns it),
     *  reported as 整段LRC. Category only, never content. */
    public static String notificationRejectReason(String raw,
            String songTitle, String artist, String album,
            String[] extraNames) {
        if (raw == null || raw.trim().isEmpty()) return REJECT_EMPTY;
        if (lyricStampCount(raw) >= 2) return "整段LRC";
        // v2.54: 网易云通知标题「歌名-歌手」无空格组合不是歌词句
        if (splitTightCombo(raw, songTitle, artist) != null)
            return REJECT_COMBO;
        String[] sc2 = splitCombo(raw);
        if (sc2 != null && (isEcho(sc2[0], songTitle)
                || isEcho(sc2[1], artist)))
            return REJECT_COMBO;
        if (comboVsNames(raw, songTitle, artist, extraNames))
            return REJECT_COMBO;
        return lyricRejectReason(raw, songTitle, artist, album,
                extraNames);
    }

    /** v2.62: scored pick over EVERY explicit notification field
     *  (title / text / subText / bigText / infoText /
     *  summaryText / textLines / tickerText — the caller supplies
     *  values + per-field bonus). User log/video 2026-12-23
     *  (v2.61): 网易云 title was the song-name echo, text the
     *  「歌名-歌手」 combo, subText empty, deep scan found
     *  nothing, yet vivo's media island showed the current line
     *  — it must ride one of the notification fields the old
     *  pick never read (deep scan skips android.* extras, and
     *  tickerText is not an extra at all). Every field still
     *  passes the same echo/combo/class-name filters, so a
     *  combo or echo in bigText/ticker can never pose as the
     *  lyric, and 汽水's title-field line still wins before this
     *  group is consulted. Returns {cleanedLine, rawValue,
     *  index} or null (暂无歌词, never fabricated). */
    public static String[] pickNotificationLyricRaw(
            String[] candidates, int[] bonus, String songTitle,
            String artist, String album, String[] extraNames) {
        if (candidates == null) return null;
        String best = null, bestRaw = null;
        int bestScore = -1, bestIdx = -1;
        for (int i = 0; i < candidates.length; i++) {
            if (notificationRejectReason(candidates[i], songTitle,
                    artist, album, extraNames) != null)
                continue;
            String v = cleanLyric(candidates[i], songTitle,
                    artist, album, extraNames);
            if (v == null) continue;
            int sc = lyricScore(v)
                    + (bonus != null && i < bonus.length
                            ? bonus[i] : 0);
            if (sc > bestScore) {
                bestScore = sc; best = v;
                bestRaw = candidates[i]; bestIdx = i;
            }
        }
        return best == null ? null
                : new String[]{best, bestRaw,
                        String.valueOf(bestIdx)};
    }

    /** Display name for the playing app: known packages map to
     *  their real name （汽水音乐 = com.luna.music — package
     *  visibility rules made getApplicationLabel fail and the
     *  raw package name leaked into the UI); a label that looks
     *  like a package name is never shown. */
    public static String appDisplayName(String pkg, String label) {
        if (pkg != null) {
            switch (pkg) {
                case "com.luna.music": return "汽水音乐";
                case "com.netease.cloudmusic": return "网易云音乐";
                case "com.tencent.qqmusic": return "QQ音乐";
                case "com.kugou.android": return "酷狗音乐";
                case "cn.kuwo.player": return "酷我音乐";
                case "com.miui.player": return "小米音乐";
                case "com.spotify.music": return "Spotify";
                default: break;
            }
        }
        if (label != null && !label.trim().isEmpty()
                && !label.trim().equals(pkg)
                && !label.contains("."))
            return label.trim();
        return "音乐应用";
    }

    /** v2.24: lyric from ANY candidate text field (all metadata
     *  string values + all notification extras), echo-filtered.
     *  First real line wins; null = 暂无歌词， never fabricated. */
    public static String pickLyricFromCandidates(
            java.util.List<String> candidates, String songTitle,
            String artist, String album) {
        String[] r = pickLyricFromCandidatesRaw(candidates,
                songTitle, artist, album, -1);
        return r == null ? null : r[0];
    }

    /** v2.33 position-aware deep scan. A candidate carrying
     *  LRC stamps is raw lyric-file text, not a current line:
     *  multi-line LRC yields the line AT the play position
     *  (never its first line — that static line stayed pinned
     *  on screen, stamp and all); a single stamped line only
     *  counts near its stamp and is demoted below any unstamped
     *  sentence. Returns {line, rawCandidate} or null. */
    public static String[] pickLyricFromCandidatesRaw(
            java.util.List<String> candidates, String songTitle,
            String artist, String album, long positionMs) {
        return pickLyricFromCandidatesRaw(candidates, songTitle,
                artist, album, positionMs, (String[]) null);
    }

    public static String[] pickLyricFromCandidatesRaw(
            java.util.List<String> candidates, String songTitle,
            String artist, String album, long positionMs,
            String[] extraNames) {
        if (candidates == null) return null;
        // v2.25: scored, not first-wins — an ID/echo fragment
        // early in the list must not beat a real lyric sentence
        String best = null, bestRaw = null;
        // v2.34: heavily demoted fallback lines score below 0
        // and must still win when they are the only candidate
        int bestScore = Integer.MIN_VALUE;
        for (String c : candidates) {
            if (c == null) continue;
            String v;
            int sc;
            if (lyricStampCount(c) >= 2) {
                // full LRC text parked in some field: only the
                // line at the play position is current
                String[] lines = parseLyricLines(c, songTitle,
                        artist);
                long[] times = parseLyricTimes(c, songTitle,
                        artist);
                if (lines.length == 0) continue;
                int idx = positionMs >= 0
                        ? lyricIndexAt(times, positionMs) : -1;
                // v2.34: before the first stamp / long gap after
                // a line still yields the nearest line (demoted)
                // — showing the deep-scan line beats 暂无歌词
                // when it is the only source (user log: the
                // stamped candidate vanished, then stale-clear
                // left no lyric at all, looping).
                boolean atPos = idx >= 0 && idx < lines.length
                        && positionMs - times[idx] <= 15000;
                if (idx < 0) idx = 0;
                if (idx >= lines.length) idx = lines.length - 1;
                v = lines[idx];
                sc = lyricScore(v) + (atPos ? 25 : -30);
            } else {
                if (splitTightCombo(c, songTitle, artist) != null)
                    continue;
                if (comboVsNames(c, songTitle, artist,
                        extraNames))
                    continue;
                v = cleanLyric(c, songTitle, artist, album,
                        extraNames);
                if (v == null) continue;
                sc = lyricScore(v);
                long stamp = lyricStampMs(c);
                if (stamp >= 0) {
                    // v2.34: a stamped line is demoted, never
                    // rejected for stamp distance — near its
                    // stamp it is likely current (-30, still
                    // below any unstamped line); far from it,
                    // it is the last-resort fallback (-80) so
                    // the only source still shows, stamp
                    // stripped, instead of 暂无歌词.
                    sc -= stampNearPosition(stamp, positionMs)
                            ? 30 : 80;
                }
                // a very long single-line field is a description /
                // promo blurb, not a lyric line (cleanLyric caps
                // the line at 60, hiding length from lyricScore)
                if (c.trim().length() > 80
                        && c.indexOf('\n') < 0) sc -= 20;
            }
            if (sc > bestScore) {
                bestScore = sc; best = v; bestRaw = c;
            }
        }
        return best == null ? null : new String[]{best, bestRaw};
    }

    /** Normalise for echo comparison: lower-case, drop spaces and
     *  punctuation/separators, so "Airplane Mode — Limbo",
     *  "airplane mode-limbo" and "AirplaneModeLimbo" compare
     *  equal, and a bare "Limbo" is contained in the combo. */
    static String normEcho(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    /** Title with version suffixes removed: "Song（降调版）" ->
     *  "Song", "Song (Live)" -> "Song". Used so the bare song
     *  name still counts as an echo of the suffixed title,
     *  while a chorus line that merely shares words with the
     *  title does not. */
    static String stripVersionSuffix(String name) {
        if (name == null) return "";
        return name.replaceAll(
                "[（(\\[【][^）)\\]】]*[）)\\]】]", " ").trim();
    }

    /** True when candidate merely echoes one of the given names.
     *  v2.29: containment only rejects when NEAR-equal (<=1
     *  normalised char of difference) — before, ANY candidate
     *  contained in a long English title was rejected, so a
     *  chorus fragment / title-phrase lyric line of an
     *  English-titled song could never show. Exact match, the
     *  version-stripped title, and a title+artist concatenation
     *  (either order) still reject, so the song name itself
     *  never poses as a lyric. */
    static boolean isEcho(String candidate, String... names) {
        String nc = normEcho(candidate);
        if (nc.isEmpty()) return true;
        for (String name : names) {
            if (name == null) continue;
            String nn = normEcho(name);
            if (nn.isEmpty()) continue;
            if (nc.equals(nn)) return true;
            String ns = normEcho(stripVersionSuffix(name));
            if (!ns.isEmpty() && nc.equals(ns)) return true;
            // v2.58: candidate carrying the parenthetical
            // ("夢灯籠（梦灯笼）" vs title "夢灯籠") is still
            // the song name, not a lyric line
            String cs = normEcho(stripVersionSuffix(candidate));
            if (!cs.isEmpty() && (cs.equals(nn) || cs.equals(ns)))
                return true;
            if (nn.length() >= 3 && nc.contains(nn)
                    && nc.length() <= nn.length() + 1) return true;
            if (nc.length() >= 3 && nn.contains(nc)
                    && nn.length() <= nc.length() + 1) return true;
            if (ns.length() >= 3 && nc.contains(ns)
                    && nc.length() <= ns.length() + 1) return true;
        }
        // "SongArtist" / "ArtistSong" with no separator is still
        // metadata, not a lyric
        for (int i = 0; i < names.length; i++) {
            for (int j = 0; j < names.length; j++) {
                if (i == j || names[i] == null || names[j] == null)
                    continue;
                String a = normEcho(stripVersionSuffix(names[i]));
                String b = normEcho(names[j]);
                if (a.length() >= 2 && b.length() >= 2
                        && nc.equals(a + b)) return true;
            }
        }
        return false;
    }

    /** Sentence-like fragment: spaced words with lowercase —
     *  an English lyric half ("I don't wanna"), as opposed to
     *  a song/artist name in a "Song — Artist" combo. */
    static boolean isSentenceFragment(String s) {
        if (s == null || s.indexOf(' ') < 0) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') return true;
        }
        return false;
    }

    /** Split "Song — Artist" / "Song - Artist" / "Song · Artist"
     *  combos (spaces required around the separator so hyphenated
     *  titles survive). Returns {left, right} or null. */
    static String[] splitCombo(String s) {
        if (s == null) return null;
        String t = s.trim();
        String[] seps = {" — ", " – ", " - ", " · ", " | ", " / "};
        for (String sep : seps) {
            int i = t.indexOf(sep);
            if (i > 0 && i + sep.length() < t.length()) {
                String l = t.substring(0, i).trim();
                String r = t.substring(i + sep.length()).trim();
                if (!l.isEmpty() && !r.isEmpty())
                    return new String[]{l, r};
            }
        }
        return null;
    }

    /** v2.61: candidate is "Artist - Song" / "Song - Artist"
     *  combo METADATA for one of the given name pairs (current
     *  AND previous track), not a lyric line. User log/video
     *  2026-12-23 (v2.60): 网易云 notification text carried the
     *  PREVIOUS track's combo ("漂移的人 (Drifting Man) - Love
     *  Me Anymore", halves echoing neither CURRENT name), so
     *  every current-name echo/combo check passed it, it won
     *  via title-field candidate AND notification text, and
     *  the deep scan (where a real line may sit) never ran.
     *  Also catches halves echoing each other and a half that
     *  is itself title+artist concatenated
     *  ("江上青山JasonYama - 江上青山JasonYama"). A dash lyric
     *  whose halves echo no known name stays usable. */
    public static boolean isComboMetadata(String candidate,
                                          String... names) {
        if (candidate == null) return false;
        String[] c = splitCombo(candidate);
        if (c == null) return false;
        if (isEcho(c[0], c[1])) return true;
        if (names == null) return false;
        for (String n : names)
            if (n != null && (isEcho(c[0], n) || isEcho(c[1], n)))
                return true;
        // half = title+artist concatenation (either order,
        // version suffixes stripped on either side)
        for (int i = 0; i < names.length; i++)
            for (int j = 0; j < names.length; j++) {
                if (i == j || names[i] == null || names[j] == null)
                    continue;
                String a = normEcho(stripVersionSuffix(names[i]));
                String b = normEcho(names[j]);
                String a2 = normEcho(names[i]);
                String b2 = normEcho(stripVersionSuffix(names[j]));
                if (a.length() < 2 || b.length() < 2) continue;
                for (String half : c) {
                    String nh = normEcho(half);
                    String hs = normEcho(stripVersionSuffix(half));
                    if (nh.equals(a + b) || nh.equals(a2 + b2)
                            || hs.equals(a + b)
                            || hs.equals(a2 + b2))
                        return true;
                }
                String nc = normEcho(candidate);
                if (nc.equals(a + b) || nc.equals(a2 + b2))
                    return true;
            }
        return false;
    }

    static boolean comboVsNames(String c, String title,
                                String artist,
                                String[] extraNames) {
        java.util.List<String> ns = new java.util.ArrayList<>();
        ns.add(title); ns.add(artist);
        if (extraNames != null)
            for (String e : extraNames) ns.add(e);
        return isComboMetadata(c,
                ns.toArray(new String[0]));
    }

    /**
     * Resolve display title/artist from raw metadata + the
     * playing app's notification title. Some players （汽水音乐）
     * put the CURRENT LYRIC LINE in the metadata title and
     * "Song — Artist" in the display subtitle / notification
     * title; showing those raw made the lyric look like the song
     * name and the artist echo as the lyric. When a combo names
     * a different song than the title field, the combo wins and
     * the title field is returned as a lyric candidate.
     * Returns {title, artist, lyricCandidateOrNull}.
     */
    public static String[] resolveTitleArtist(String metaTitle,
                                              String displayTitle,
                                              String artist,
                                              String albumArtist,
                                              String displaySubtitle,
                                              String notiTitle) {
        return resolveTitleArtist(metaTitle, displayTitle, artist,
                albumArtist, displaySubtitle, notiTitle, null);
    }

    /** v2.23: also reads the notification TEXT — 汽水音乐 field
     *  shapes vary by version (lyric in title field / subtitle /
     *  notification title / notification text, combo in any of
     *  subtitle/notification title/text). Any field that is not
     *  the resolved title/artist and does not echo them is a
     *  lyric candidate; echoes are still rejected downstream. */
    public static String[] resolveTitleArtist(String metaTitle,
                                              String displayTitle,
                                              String artist,
                                              String albumArtist,
                                              String displaySubtitle,
                                              String notiTitle,
                                              String notiText) {
        return resolveTitleArtist(metaTitle, displayTitle, artist,
                albumArtist, displaySubtitle, notiTitle, notiText,
                null, null);
    }

    /** v2.61: prevTitle/prevArtist — the lagging notification
     *  text is the previous track's combo; the dash-lyric
     *  allowance below must not adopt it as a lyric. */
    public static String[] resolveTitleArtist(String metaTitle,
                                              String displayTitle,
                                              String artist,
                                              String albumArtist,
                                              String displaySubtitle,
                                              String notiTitle,
                                              String notiText,
                                              String prevTitle,
                                              String prevArtist) {
        return resolveTitleArtist(metaTitle, displayTitle, artist,
                albumArtist, displaySubtitle, notiTitle, notiText,
                prevTitle, prevArtist, null);
    }

    /** v2.63: album-aware. User log/video 2026-12-23 (v2.62):
     *  网易云 notification text was 「歌手 - 专辑」
     *  ("DJ Snake/Justin Bieber - Running Trax 2017 -
     *  Ministry of Sound"), the generic combo search adopted
     *  it as Song-Artist, so the artist showed as the song
     *  title, the album as the singer and the real song
     *  title (title field + notification title agreed on it)
     *  was selected as the lyric. An Artist-Album combo is
     *  not a Song-Artist combo. */
    public static String[] resolveTitleArtist(String metaTitle,
                                              String displayTitle,
                                              String artist,
                                              String albumArtist,
                                              String displaySubtitle,
                                              String notiTitle,
                                              String notiText,
                                              String prevTitle,
                                              String prevArtist,
                                              String album) {
        String titleField = firstText(metaTitle, displayTitle);
        String plainArtist = firstText(artist, albumArtist);
        // v2.59: 网易云 video — artist shown as song title,
        // song title shown as the lyric, singer 未知歌手，
        // while the notification title plainly read
        // 「歌名-歌手」 and its text carried the current
        // line. Metadata field roles had shifted (a bogus
        // same-name combo / swapped fields hijacked the
        // generic combo search below). When the
        // notification title is a Song-Artist combo whose
        // half echoes ANY known metadata field, it is
        // authoritative for title/singer; a title field
        // echoing either half is a name, never a lyric.
        String[] knowns = {titleField, plainArtist, metaTitle,
                displayTitle, displaySubtitle, albumArtist};
        String[] nc = splitCombo(notiTitle);
        if (nc == null)
            for (String k : knowns) {
                nc = splitTightCombo(notiTitle, k, null);
                if (nc != null) break;
            }
        if (nc != null && !isEcho(nc[0], nc[1])
                && nc[0].length() <= 48 && nc[1].length() <= 48
                && nc[0].trim().split("\\s+").length <= 5
                && nc[1].trim().split("\\s+").length <= 5
                && (isEcho(nc[0], knowns) || isEcho(nc[1], knowns))) {
            String singer = nc[1];
            // fuller plain artist list beats the combo tail,
            // unless it is really the song title (swapped)
            if (plainArtist != null
                    && splitCombo(plainArtist) == null
                    && !isEcho(plainArtist, nc[0])
                    && !normEcho(plainArtist).isEmpty())
                singer = plainArtist;
            String cand = null;
            String[] titleFields = {metaTitle, displayTitle};
            for (String tf : titleFields)
                if (tf != null && !isEcho(tf, nc[0], nc[1], singer)
                        && normEcho(tf).length() >= 2
                        && !isNonLyricText(tf)) {
                    cand = tf.trim();
                    break;
                }
            if (normEcho(singer).equals(normEcho(nc[0])))
                singer = "";
            return new String[]{nc[0], singer, cand};
        }
        String[] combo = null;
        String[] comboSrc = {displaySubtitle, notiTitle, notiText,
                displayTitle, plainArtist, albumArtist};
        for (int i = 0; i < comboSrc.length; i++) {
            combo = splitCombo(comboSrc[i]);
            // v2.54: 网易云无空格组合「歌名-歌手」（通知标题/
            // 显示标题），一半与已知歌名/歌手互证才拆
            if (combo == null && i <= 2)
                combo = splitTightCombo(comboSrc[i], titleField,
                        plainArtist);
            if (combo == null) continue;
            // v2.63: a combo source that IS the album, or a
            // combo half echoing the album, is album metadata
            if (album != null && !album.trim().isEmpty()
                    && (isEcho(comboSrc[i], album)
                        || isEcho(combo[0], album)
                        || isEcho(combo[1], album))) {
                combo = null;
                continue;
            }
            // v2.59: same-name combo ("Artist — Artist")
            // hijacked title/singer and left singer empty
            // after de-duplication; keep searching
            if (isEcho(combo[0], combo[1])) {
                combo = null;
                continue;
            }
            // v2.59: reversed "Artist - Song" combo (left
            // echoes the artist field, right echoes the
            // title field) — swap back to Song-Artist
            if (plainArtist != null && titleField != null
                    && isEcho(combo[0], plainArtist)
                    && isEcho(combo[1], titleField)
                    && !isEcho(combo[0], titleField))
                combo = new String[]{combo[1], combo[0]};
            // v2.63: 「歌手 - 专辑/其他」 — left half is the
            // known artist but the right half is not the known
            // song title, so this is not Song-Artist (the
            // reversed Artist-Song case was swapped above)
            if (plainArtist != null
                    && isEcho(combo[0], plainArtist)
                    && !isEcho(combo[1], titleField)) {
                combo = null;
                continue;
            }
            // v2.29: an English lyric line with " - " in the
            // notification title/text ("I don't wanna - see u
            // anymore") is not a "Song — Artist" combo when
            // neither half echoes the known title/artist and
            // both halves read as sentence fragments; it stays
            // available as a lyric candidate below instead of
            // hijacking the song title.
            if ((i == 1 || i == 2 || i == 3)
                    && (titleField != null || plainArtist != null)
                    && isSentenceFragment(combo[0])
                    && isSentenceFragment(combo[1])
                    && !isEcho(combo[0], titleField, plainArtist)
                    && !isEcho(combo[1], titleField, plainArtist)) {
                combo = null;
                continue;
            }
            break;
        }
        String lyricCand = null;
        String title, singer;
        if (combo != null) {
            title = combo[0];
            singer = combo[1];
            // a plain (non-combo) artist field beats the combo
            // tail, unless it echoes the song title (swapped
            // metadata roles, v2.59)
            if (plainArtist != null && splitCombo(plainArtist) == null
                    && !isEcho(plainArtist, title)
                    && !normEcho(plainArtist).isEmpty())
                singer = plainArtist;
            if (titleField != null
                    && !isEcho(titleField, title, singer)
                    && normEcho(titleField).length() >= 2)
                lyricCand = titleField; // title field held a lyric
        } else {
            title = titleField != null ? titleField
                    : firstText(notiTitle, null);
            singer = plainArtist != null ? plainArtist
                    : firstText(displaySubtitle, null);
            // metadata vs display title disagree and the
            // notification title names one of them: the other
            // one is a lyric line riding the title field
            if (metaTitle != null && displayTitle != null
                    && notiTitle != null
                    && !normEcho(metaTitle)
                            .equals(normEcho(displayTitle))) {
                if (normEcho(notiTitle)
                        .equals(normEcho(displayTitle))) {
                    title = displayTitle.trim();
                    lyricCand = metaTitle.trim();
                } else if (normEcho(notiTitle)
                        .equals(normEcho(metaTitle))) {
                    title = metaTitle.trim();
                    lyricCand = displayTitle.trim();
                }
            }
        }
        if (title == null) title = "";
        if (singer == null) singer = "";
        // v2.23 extra lyric candidates from unused fields;
        // v2.59: notification TEXT first — it carries the
        // current line for 网易云， while the notification
        // title is the Song-Artist combo and must not be
        // grabbed as a lyric before the text is checked
        if (lyricCand == null) {
            String[] fields = {notiText, displaySubtitle, notiTitle};
            for (int fi = 0; fi < fields.length; fi++) {
                String f = fields[fi];
                if (f == null || f.trim().length() < 2) continue;
                String[] fc = splitCombo(f);
                if (fc == null)
                    fc = splitTightCombo(f, title, singer);
                if (fc != null) {
                    // combo metadata blocks the field, except a
                    // dash-bearing lyric line in the notification
                    // fields whose halves echo neither name
                    boolean dashLyric = f != displaySubtitle
                            && !isEcho(fc[0], title, singer)
                            && !isEcho(fc[1], title, singer)
                            && !isComboMetadata(f, title, singer,
                                    prevTitle, prevArtist);
                    if (!dashLyric) continue;
                }
                if (isEcho(f, title, singer)) continue;
                // v2.61: previous track's name/combo riding a
                // lagging notification field is not a lyric
                if (isEcho(f, prevTitle, prevArtist)
                        || isComboMetadata(f, title, singer,
                                prevTitle, prevArtist))
                    continue;
                // a field serving as the singer fallback is the
                // artist, not a lyric — unless a real artist
                // field exists, freeing the subtitle to be lyric
                if (f == displaySubtitle && plainArtist == null
                        && normEcho(f).equals(normEcho(singer)))
                    continue;
                lyricCand = f.trim();
                break;
            }
        }
        // de-duplicate: artist echoing the title (or a combo
        // starting with it) collapses to just the singer part
        String[] ac = splitCombo(singer);
        if (ac != null && normEcho(ac[0]).equals(normEcho(title)))
            singer = ac[1];
        if (normEcho(singer).equals(normEcho(title))) singer = "";
        if (lyricCand != null && (isEcho(lyricCand, title, singer)
                || isNonLyricText(lyricCand)
                || isComboMetadata(lyricCand, title, singer,
                        prevTitle, prevArtist)))
            lyricCand = null;
        return new String[]{title, singer, lyricCand};
    }

    /** v2.54: 网易云通知标题是无空格组合「歌名-歌手」、正文是
     *  当前歌词句。splitCombo 只认带空格分隔符，无空格组合
     *  拆不开时标题/歌手对不上、歌词句易被回声误拒。仅当
     *  一半与已知歌名或歌手互证（回声）时才按无空格 '-'/'—'
     *  拆分，避免误拆带连字符的真歌名/歌词句。 */
    static String[] splitTightCombo(String s, String knownTitle,
                                    String knownArtist) {
        if (s == null) return null;
        String t = s.trim();
        for (String sep : new String[]{"-", "\u2014", "\u2013"}) {
            int i = t.lastIndexOf(sep);
            if (i <= 0 || i + sep.length() >= t.length()) continue;
            String l = t.substring(0, i).trim();
            String r = t.substring(i + sep.length()).trim();
            if (l.isEmpty() || r.isEmpty()) continue;
            if (isEcho(l, knownTitle) || isEcho(r, knownArtist)
                    || isEcho(l, knownArtist)
                    || isEcho(r, knownTitle))
                return new String[]{l, r};
        }
        return null;
    }

    /** v2.54: does a notification title name this song? Used
     *  when the playing app's media notification is posted
     *  under another package (vivo media island / systemui)
     *  so exact-package lookup finds nothing — the log showed
     *  zero noti: fields for 网易云 while its notification
     *  clearly carried the current lyric line. Title must
     *  echo the song title or be a tight/spaced combo whose
     *  one half echoes title/artist. */
    public static boolean notiTitleMatchesSong(String notiTitle,
            String songTitle, String artist) {
        if (notiTitle == null || notiTitle.trim().isEmpty())
            return false;
        if (songTitle != null && !songTitle.trim().isEmpty()
                && isEcho(notiTitle, songTitle)) return true;
        String[] c = splitCombo(notiTitle);
        if (c == null) c = splitTightCombo(notiTitle, songTitle,
                artist);
        if (c == null) return false;
        return isEcho(c[0], songTitle) || isEcho(c[1], artist)
                || isEcho(c[0], artist) || isEcho(c[1], songTitle);
    }

    /** v2.59: is this text merely one half (song or artist
     *  name) of the notification title combo? Such a
     *  title-field candidate must not outrank the
     *  notification text current line （网易云 video: song
     *  title displayed as the lyric). */
    public static boolean isNotiComboHalf(String text,
            String notiTitle, String songTitle, String artist) {
        if (text == null || notiTitle == null) return false;
        String[] c = splitCombo(notiTitle);
        if (c == null) c = splitTightCombo(notiTitle, text, null);
        if (c == null) c = splitTightCombo(notiTitle, songTitle,
                artist);
        return c != null && (isEcho(text, c[0]) || isEcho(text, c[1]));
    }

    /** v2.55: is a cached notification still usable as the
     *  lyric source? vivo's media island removes the original
     *  notification right after posting, so deleting the cache
     *  on removal (v2.54) left 网易云 with nothing. Keep it,
     *  but guard staleness: a title that still names this
     *  song is trusted up to 30 min (paused line stays
     *  valid); an unmatched title only briefly (2 min, the
     *  song metadata may not have caught up yet). */
    public static boolean notiCacheUsable(boolean titleMatches,
                                          long ageMs) {
        if (ageMs < 0) return true;
        return titleMatches ? ageMs <= 30L * 60 * 1000
                            : ageMs <= 2L * 60 * 1000;
    }

    /** v2.55: known music packages whose notifications are
     *  cached even when the media flag is missing — 网易云
     *  on vivo posts without EXTRA_MEDIA_SESSION/category
     *  transport (or the island strips them), so the v2.54
     *  media-only cache admission never stored its lyric
     *  notification. Exact-package read still applies. */
    public static boolean isKnownMusicPkg(String pkg) {
        if (pkg == null) return false;
        switch (pkg) {
            case "com.netease.cloudmusic":
            case "com.luna.music":
            case "com.tencent.qqmusic":
            case "com.kugou.android":
            case "cn.kuwo.player":
            case "com.miui.player":
            case "com.spotify.music":
            case "com.apple.android.music":
                return true;
            default:
                return false;
        }
    }

    // v2.56: listener rebind escalation. User log 2026-12-23
    // (v2.55): media sessions connected (notification access
    // granted — getActiveSessions would throw otherwise) yet
    // the NotificationListenerService never bound and plain
    // requestRebind changed nothing across minutes. After an
    // overwrite install vivo can keep a stale listener
    // binding; toggling the component enabled state forces
    // the system to rebind it. Escalate: requestRebind first,
    // component toggle after 5 s still unbound (v2.57 log:
    // requestRebind did nothing for 88 s, the toggle then
    // connected in 1 s; 20 s was too patient and the check
    // only ran on start/refresh), then at
    // most every 2 min. Never toggle when access is not
    // granted (that cannot grant it; the user must).
    public static final int REBIND_NONE = 0;
    public static final int REBIND_REQUEST = 1;
    public static final int REBIND_TOGGLE = 2;
    public static int listenerRebindAction(boolean connected,
            boolean granted, long unboundSinceMs,
            long lastRequestMs, long lastToggleMs, long nowMs) {
        if (connected || !granted) return REBIND_NONE;
        long unboundFor = unboundSinceMs > 0
                ? Math.max(0, nowMs - unboundSinceMs) : 0;
        if (unboundFor >= 5000
                && (lastToggleMs <= 0
                    || nowMs - lastToggleMs >= 120000))
            return REBIND_TOGGLE;
        if (lastRequestMs <= 0 || nowMs - lastRequestMs >= 30000)
            return REBIND_REQUEST;
        return REBIND_NONE;
    }

    private static String firstText(String a, String b) {
        if (a != null && !a.trim().isEmpty()) return a.trim();
        if (b != null && !b.trim().isEmpty()) return b.trim();
        return null;
    }

    // ---------- v2.14 full-page music: gestures ----------
    /** Pure-dashboard swipe-up opens the music page: touch must
     *  start in the lower part of the screen and travel up
     *  decisively, clearly vertical, so taps (menu toggle) and
     *  horizontal moves never trigger it. */
    public static boolean isSwipeUpOpen(float downY, float dyPx,
                                        float dxPx, float screenH,
                                        float dpPx) {
        if (screenH <= 0 || dpPx <= 0) return false;
        if (downY < screenH * 0.45f) return false;
        float ady = Math.abs(dyPx), adx = Math.abs(dxPx);
        return dyPx <= -56f * dpPx && ady >= adx * 1.4f;
    }

    /** Swipe-down closes the full music page (either mode). */
    public static boolean isSwipeDownClose(float dyPx, float dxPx,
                                           float dpPx) {
        if (dpPx <= 0) return false;
        float ady = Math.abs(dyPx), adx = Math.abs(dxPx);
        return dyPx >= 56f * dpPx && ady >= adx * 1.4f;
    }

    /** Full-page openness while follow-finger dragging up (open)
     *  or down (close), clamped 0..1. */
    public static float fullDragFraction(boolean baseOpen, float dyPx,
                                         float travelPx) {
        if (travelPx <= 0) return baseOpen ? 1f : 0f;
        float f = (baseOpen ? 1f : 0f) - dyPx / travelPx;
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    /** Release decision for the full page: past 35% open (or a
     *  decisive swipe) commits open; below 65% while closing
     *  commits closed; otherwise bounce back. */
    public static boolean fullDragCommitsOpen(boolean baseOpen,
                                              float fraction,
                                              float dyPx, float dpPx) {
        if (!baseOpen)
            return fraction >= 0.35f
                    || (dpPx > 0 && dyPx <= -90f * dpPx);
        return fraction > 0.65f
                && !(dpPx > 0 && dyPx >= 90f * dpPx);
    }

    // ---------- v2.29 分频跳 band gains (state-driven) ----------
    /** Spectrum-style bands across any wave strip: each of the
     *  BAND_COUNT segments oscillates at its OWN frequency,
     *  phase and amplitude (low bands slow+big, high bands
     *  fast+small, order shuffled so neighbours always differ),
     *  so the wave never jumps as one piece — segments rise and
     *  fall independently like frequency bands. Pure function
     *  of (x, t, amp); playback-state animation, no audio. */
    public static final int BAND_COUNT = 8;
    // {freqHz, phaseRad, ampScale} per band
    private static final float[][] BAND_PARAMS = {
            {0.9f, 0.0f, 1.00f}, {2.6f, 1.7f, 0.72f},
            {1.5f, 3.9f, 0.90f}, {3.4f, 0.8f, 0.60f},
            {1.1f, 2.6f, 0.95f}, {2.9f, 5.1f, 0.66f},
            {1.8f, 4.4f, 0.82f}, {3.9f, 2.2f, 0.52f}};

    /** {freqHz, phaseRad, ampScale} of one band (index wraps). */
    public static float[] bandParams(int band) {
        int b = ((band % BAND_COUNT) + BAND_COUNT) % BAND_COUNT;
        return BAND_PARAMS[b].clone();
    }

    private static double bandOsc(int band, float tSec) {
        float[] bp = BAND_PARAMS[((band % BAND_COUNT)
                + BAND_COUNT) % BAND_COUNT];
        return bp[2] * (0.72 * Math.sin(
                        2 * Math.PI * bp[0] * tSec + bp[1])
                + 0.28 * Math.sin(2 * Math.PI * bp[0] * 1.73f
                        * tSec + bp[1] * 1.31f + 0.9f));
    }

    /** Band gain at x01 (0..1 across a strip): ~0.46..1.34
     *  while playing (amp 1), a calm uniform 0.90 when paused
     *  (amp 0, every segment rests the same). Cosine-blended
     *  between band centres so the strip stays smooth. */
    public static float bandGain(float x01, float tSec, float amp) {
        return bandGainImpl(x01, tSec, amp, false);
    }

    /** Cyclic variant for the perimeter: band 7 blends back
     *  into band 0, so the wrap point is continuous. */
    public static float bandGainCyclic(float t01, float tSec,
                                       float amp) {
        return bandGainImpl(t01, tSec, amp, true);
    }

    private static float bandGainImpl(float x01, float tSec,
                                      float amp, boolean wrap) {
        float a01 = Math.max(0f, Math.min(1f, amp));
        double osc;
        if (wrap) {
            double x = x01 - Math.floor(x01);
            double u = x * BAND_COUNT - 0.5;
            int i = (int) Math.floor(u);
            double frac = u - i;
            double w = 0.5 - 0.5 * Math.cos(Math.PI * frac);
            osc = bandOsc(i, tSec) * (1 - w)
                    + bandOsc(i + 1, tSec) * w;
        } else {
            float x = x01 < 0f ? 0f : x01 > 1f ? 1f : x01;
            double u = x * BAND_COUNT - 0.5;
            if (u <= 0) {
                osc = bandOsc(0, tSec);
            } else if (u >= BAND_COUNT - 1) {
                osc = bandOsc(BAND_COUNT - 1, tSec);
            } else {
                int i = (int) Math.floor(u);
                double frac = u - i;
                double w = 0.5 - 0.5 * Math.cos(Math.PI * frac);
                osc = bandOsc(i, tSec) * (1 - w)
                        + bandOsc(i + 1, tSec) * w;
            }
        }
        return (float) (0.90 + 0.44 * a01 * osc);
    }

    // ---------- v2.14 waveform envelope (state-driven, not audio) --
    /** Wave amplitude envelope: rises smoothly while playing,
     *  decays to a calm flat line when paused. This is a playback
     *  -state animation only — no microphone/audio sampling. */
    public static float waveAmpStep(float amp, boolean playing,
                                    float dtSec) {
        return waveAmpStep(amp, playing, dtSec, 1f);
    }

    /** v2.31 music-page rectangular tunnel advance rate
     *  (phase/sec, one frame layer per 0.1): paused/still it
     *  creeps slowly forward, playing it streams with the
     *  wave amplitude; 音波灵敏度 (sensScale) scales both.
     *  Always > 0 so the tunnel never freezes dead. */
    public static float musicTunnelRate(boolean playing,
            float amp, float sensScale) {
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        float base = playing ? 0.045f + 0.075f * a : 0.016f;
        return base * (0.55f + 0.45f * sens);
    }

    // ---------- v2.37 sonic-wave layer (音波特效) ----------
    // User: 平时灵敏度小、波动小的光晕跳动；敲鼓时一道波从屏幕外
    // 向内波动进去再渐渐消失，打多少次鼓就有几次波. Beat source:
    // real low-band peaks via Visualizer when RECORD_AUDIO is
    // granted (local analysis only), else simulated rhythm
    // (不用录音 in settings / permission denied).
    // Each beat spawns ONE independent ring in the queue; rings
    // advance inward and fade on their own clock.
    public static final float SONIC_RING_LIFE = 1.7f; // sec
    /** v2.43 corrected sonic sub-style meanings (the v2.42
     *  labels were swapped): MIRROR = 镜面反射 = the ORIGINAL
     *  v2.41 effect exactly as it was; GLOW = 光晕律动 = the
     *  atom-island bottom diffuse glow wrapped around the
     *  whole screen perimeter, rounder corners, glow rising
     *  and falling in staggered segments （起起落落、错落
     *  有致）, drum frames still waving inward the same way.
     *  Stored ids are unchanged, so a v2.42 selection stays
     *  selected under the same label; the untouched default
     *  is MIRROR so the original look is retained. */
    public static final int SONIC_STYLE_MIRROR = 0,
            SONIC_STYLE_GLOW = 1;
    public static int sonicStyleValid(int v) {
        return v == SONIC_STYLE_GLOW ? v : SONIC_STYLE_MIRROR;
    }
    /** v2.45 光晕律动 wash strength 0..~0.62 (user: 颜色太重):
     *  translucent atom-island diffuse glow, breathing with
     *  amp on the glow clock. Around the whole perimeter. */
    public static float atomGlowAlpha(float tSec, float amp,
            float sensScale) {
        float t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0f : tSec;
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        double pulse = 0.5 + 0.5 * Math.sin(t * 2.1)
                * Math.sin(t * 0.83 + 1.1);
        // v2.47 (user: 刚开始能看到一点光晕，很浅，之后
        // 好像没了，能放大点吗): floor raised so the halo
        // stays clearly visible the whole song, never
        // fading away after the opening seconds
        float v = (0.38f + 0.46f * a)
                * (0.82f + 0.18f * (float) pulse)
                * (0.65f + 0.35f * Math.min(1.6f, sens));
        return v < 0f ? 0f : Math.min(v, 0.82f);
    }
    /** v2.43 光晕律动 segment gain around the perimeter:
     *  neighbouring stretches rise and fall out of step
     *  （分段/分频错落涨落） instead of one uniform band.
     *  Integer cycle counts keep it continuous across the
     *  wrap and around every corner; the cyclic band gain
     *  adds the music's own staggered frequencies. v2.45
     *  (user: 一整块没有一块块起伏、起伏有点小): contrast
     *  widened hard — range roughly 0.05..1.65 while
     *  playing so blocks clearly rise and rest, gentler
     *  paused, always finite and smooth in t01/tSec. */
    public static float atomGlowSegment01(float t01,
            float tSec, float amp, float sensScale) {
        float t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0f : tSec;
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        double x = Float.isNaN(t01) || Float.isInfinite(t01)
                ? 0.0 : t01 - Math.floor(t01);
        double wave = 0.42 * Math.sin(2 * Math.PI * 3 * x
                        - t * 1.35)
                + 0.30 * Math.sin(2 * Math.PI * 7 * x
                        + t * 2.05 + 1.7)
                + 0.17 * Math.sin(2 * Math.PI * 12 * x
                        - t * 3.1 + 0.6);
        float band = bandGainCyclic((float) x, t, a);
        double drive = (0.38 + 0.62 * a)
                * (0.65 + 0.35 * Math.min(1.6f, sens));
        // v2.51 (user: 起伏一样、没有分频): contrast much
        // wider — resting segments near-dark, risen ones
        // well past the old cap, so simulated bands read
        // as clearly different blocks, not one uniform rise
        double v = 0.48 + wave * drive * 2.35
                + (band - 0.90) * 1.15 * drive;
        return v < 0.03 ? 0.03f
                : v > 1.90 ? 1.90f : (float) v;
    }
    /** v2.43 segment glow depth (inset fraction of
     *  min(w,h)/2): the perimeter diffuse reaches deeper
     *  where its segment is up, shallower where it rests,
     *  never past the drum-frame boundary SONIC_GLOW_MAX01. */
    public static float atomGlowSegmentDepth01(float t01,
            float tSec, float amp, float sensScale) {
        float base = sonicGlowDepth01(tSec, amp, sensScale);
        float seg = atomGlowSegment01(t01, tSec, amp,
                sensScale);
        float d = base * (0.20f + 0.92f * seg);
        return d < 0.04f ? 0.04f
                : Math.min(d, SONIC_GLOW_MAX01);
    }
    /** v2.43 光晕律动 corner radius: rounder than the
     *  original frame （四个角更圆一些） and stays round as
     *  the glow/frame travels inward instead of squaring
     *  off. minDim = min(w,h), insetPx = current inset. */
    public static float atomGlowCornerRadius(float minDim,
            float insetPx) {
        float md = minDim > 0f && !Float.isNaN(minDim)
                ? minDim : 0f;
        float inset = insetPx > 0f && !Float.isNaN(insetPx)
                ? insetPx : 0f;
        // v2.44: same canonical corner as tunnel/drum frames
        // (DashMath.FRAME_CORNER_FRAC of the short side,
        // scaled with the frame) so glow, drum wave and
        // tunnel corners line up; still rounder than the
        // pre-v2.43 original frame (0.085) and stays round
        // travelling inward instead of squaring off.
        float k = md > 0f
                ? Math.max(0.35f, 1f - inset / (md * 0.5f))
                : 1f;
        return md * 0.115f * k;
    }
    /** v2.42 signed tunnel phase step: normally frames expand
     *  outward (positive); when sonic is selected AND the
     *  隧道向里收缩 option is on, the music tunnel contracts
     *  inward, same direction as the drum wave. */
    public static float tunnelPhaseStep(float dtSec, float rate,
            boolean sonicSelected, boolean inwardOption) {
        float dt = dtSec < 0f || Float.isNaN(dtSec) ? 0f
                : Math.min(dtSec, 0.1f);
        float r = rate < 0f || Float.isNaN(rate) ? 0f : rate;
        return dt * r * (sonicSelected && inwardOption ? -1f : 1f);
    }
    /** v2.39 glow zone max reach (inset fraction of
     *  min(w,h)/2): the diffuse halo band inside the border
     *  floats with the music up to this depth, and a drum
     *  frame wave travels in only to this boundary, fading
     *  out there — never deeper toward the centre （进到光晕
     *  最大能到的区域就消失，要不然太混乱）. */
    public static final float SONIC_GLOW_MAX01 = 0.36f;

    /** v2.39 halo depth (inset fraction of min(w,h)/2):
     *  the diffuse glow band hugging the inside of the
     *  border, floating/breathing with the music between
     *  ~0.22 and SONIC_GLOW_MAX01. Paused: shallow faint
     *  band; playing: deeper with amplitude. */
    public static float sonicGlowDepth01(float tSec, float amp,
            float sensScale) {
        float t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0f : tSec;
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        double breathe = 0.5 + 0.5 * Math.sin(t * 1.7)
                * Math.sin(t * 0.63 + 0.8);
        float d = 0.24f + 0.07f * a
                + (float) breathe * 0.05f
                * (0.55f + 0.45f * Math.min(1.6f, sens));
        return d < 0.18f ? 0.18f
                : Math.min(d, SONIC_GLOW_MAX01);
    }
    /** v2.41: each drum wave plays to completion （鼓的波动
     *  能让它放完吗，一直在跳，不能只同时存在一个） — a
     *  new hit spawns its OWN frame and never restarts the
     *  previous one; up to 4 coexist, each advancing and
     *  fading on its own. Only when all 4 slots are busy
     *  does a hit recycle the OLDEST (nearly finished) one,
     *  so it stays smooth without unbounded stacking. */
    public static final int SONIC_MAX_RINGS = 4;
    /** v2.40 音波移动速度 slider 0..100 default: faster than
     *  the old fixed 1.7s travel （把音波移动速度做快点）. */
    public static final int SONIC_SPEED_DEFAULT = 65;
    /** Slider 0..100 -> frame travel speed multiplier:
     *  0 = 0.50x (slow), 65 (default) = ~1.61x (~1.06s
     *  travel), 100 = 2.20x. Always sane. */
    public static float sonicSpeedScale(int slider) {
        int v = slider < 0 ? 0 : Math.min(slider, 100);
        return 0.50f + 1.70f * v / 100f;
    }
    // simulated beat pattern (multipliers of the base interval):
    // steady hits with occasional double-time, like a drum groove
    private static final float[] SONIC_BEAT_PATTERN =
            {1f, 1f, 0.5f, 1f, 1f, 1f, 0.5f, 0.5f, 1f, 1f};

    /** Base simulated-beat interval (sec): livelier with higher
     *  音波灵敏度, calmer at low sensitivity. Always sane. */
    public static float sonicBeatInterval(float sensScale) {
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        return 0.62f / (0.55f + 0.45f * sens);
    }

    /** Ring progress 0..1 -> inset fraction of min(w,h)/2:
     *  starts OUTSIDE the screen (-0.10) and rolls inward to
     *  0.78 (deep inside), easing out as it travels. */
    public static float sonicRingInset01(float progress) {
        float p = progress < 0f ? 0f : progress > 1f ? 1f : progress;
        float e = 1f - (1f - p) * (1f - p); // ease-out travel
        return -0.10f + 0.88f * e;
    }

    /** Ring alpha envelope: quick swell in, gradual fade out
     *  to nothing by the end of its life. */
    public static float sonicRingAlpha(float progress) {
        float p = progress < 0f ? 0f : progress > 1f ? 1f : progress;
        float in = Math.min(1f, p / 0.10f);
        float out = 1f - p;
        return in * out * out * (3f - 2f * out) / 1.0f
                * (p >= 1f ? 0f : 1f);
    }

    /** v2.38 regular border-frame wave: inset fraction of
     *  min(w,h)/2 for a rounded-rect frame the SAME shape as
     *  the screen border. Starts on the border, travels
     *  inward easing out, with a damped vibration jitter
     *  (像手机边框在敲鼓中振动) that dies as it fades.
     *  Perfectly regular — no undulation. */
    public static float sonicFrameInset01(float progress,
            float strength) {
        // v2.44: derived from the scale so inset and shape
        // can never disagree (inset = 1 - scale, vertical)
        return 1f - sonicFrameScale(progress, strength);
    }

    /** v2.44 drum-frame SCALE (1 = screen border): the wave
     *  is the canonical frame (DashMath.frameShape) shrunk
     *  toward the screen centre — same centre, same aspect,
     *  same corner as every tunnel frame, so drum wave and
     *  tunnel line up exactly （中心点和形状对齐）. Starts
     *  just outside the border, travels inward easing out
     *  with a damped vibration jitter, stops at the glow
     *  zone's max reach (scale 1 - SONIC_GLOW_MAX01) and
     *  fades there; never deeper toward the centre. */
    public static float sonicFrameScale(float progress,
            float strength) {
        float p = !(progress > 0f) ? 0f
                : progress > 1f ? 1f : progress;
        float st = !(strength > 0.3f) ? 0.3f
                : Math.min(strength, 1.4f);
        float e = 1f - (1f - p) * (1f - p);
        float vib = (float) Math.sin(p * 30.0)
                * (1f - p) * (1f - p) * 0.014f * st;
        float kMin = 1f - SONIC_GLOW_MAX01;
        float k = 1.012f - (1.012f - kMin) * e - vib;
        return Math.max(k, kMin);
    }

    /** v2.38 base glow （底衬）: diffuse light floating with
     *  the music, like a flashlight shining from OFF-screen
     *  （屏幕外打手电）— centre drifts on an ellipse larger
     *  than the screen so the glow washes in from outside,
     *  radius/intensity breathe with amplitude. Returns
     *  {x01, y01, radius01, intensity}; centre is often
     *  outside 0..1. Small resident jumps, never harsh. */
    public static float[] sonicGlow(float tSec, float amp,
            float sensScale) {
        float t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0f : tSec;
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        double ang = t * 0.21 + 0.7 * Math.sin(t * 0.13 + 1.0);
        float x = 0.5f + (float) Math.cos(ang) * 0.64f;
        float y = 0.5f + (float) Math.sin(ang) * 0.72f;
        double breathe = 0.5 + 0.5 * Math.sin(t * 1.7)
                * Math.sin(t * 0.63 + 0.8);
        float radius = 0.62f + 0.22f * a
                + (float) breathe * 0.10f;
        float inten = (0.05f + 0.10f * a)
                * (0.65f + 0.35f * (float) breathe)
                * (0.55f + 0.45f * Math.min(1.6f, sens));
        return new float[]{x, y, radius, inten};
    }

    /** Ambient base glow （底衬常驻层）: 原子岛-style diffuse
     *  halo, clearly visible, gentle pulsing. It is the BASE
     *  layer under the beat rings: always present on the
     *  music page (faint when paused, small jumps while
     *  playing), beat waves stack on top of it. */
    public static float sonicAmbient(float tSec, float amp,
            float sensScale) {
        float a = amp < 0f ? 0f : amp > 1f ? 1f : amp;
        float sens = sensScale > 0.1f && sensScale < 4f
                ? sensScale : 1f;
        double pulse = 0.5 + 0.5 * Math.sin(tSec * 2.4)
                * Math.sin(tSec * 0.9 + 1.3);
        // v2.41: 原子岛 halo must be clearly visible — the
        // v2.40 values were so faint the user saw no halo at
        // all （之前视频里光晕效果没有）. ~2.4x stronger.
        return (float) ((0.35f + 0.65f * a) * (0.12 + 0.13 * pulse)
                * (0.5 + 0.5 * Math.min(1.6f, sens)));
    }

    /** v2.41 multi-frame sonic waves + SEPARATE glow clock
     *  （光晕单独波动，跟音波分开，模式还是用一个）: the
     *  halo phase advances on its own (playing faster,
     *  paused slow); each drum hit spawns its own frame
     *  that plays to completion — hits never restart a
     *  live frame （一直在跳） and never touch the glow
     *  phase. Paused: no new beats, live frames finish. */
    public static final class SonicFx {
        private final float[] ages = new float[SONIC_MAX_RINGS];
        private final float[] strengths = new float[SONIC_MAX_RINGS];
        private float beatAcc;
        private int beatIdx;
        private float glowTime; // v2.40 independent halo phase
        private float glowAmp; // v2.45 smoothed halo drive
        private final float[] bandLv = new float[GLOW_BANDS];
        // v2.51 per-band slow baseline: each band judged
        // against its OWN recent level, so a band that
        // rises above itself lights up even if another
        // band is permanently louder （没有分频感 root cause:
        // raw levels + mean ratio compressed every band
        // to nearly the same gain)
        private final float[] bandBase = new float[GLOW_BANDS];
        private final float[] bandGain = new float[GLOW_BANDS];
        private boolean bandsLive;
        // v2.69 silent-capture fallback (user: 音波没了，
        // 光晕也小了）: real sampling can be "active" yet
        // deliver an all-zero FFT (Visualizer session 0
        // muted by the OEM / another app) — every band gain
        // then sits on the 0.06 floor (glow small + dim),
        // the drum detector never fires, and simulated
        // beats stay suppressed because real mode is on.
        // Sustained near-zero / missing bands while playing
        // therefore fall back to the simulated rhythm +
        // simulated band gains (original glow size); the
        // moment real bands carry sound again, real mode
        // resumes on its own. Honest: fallback beats are
        // simulated, logged as such (sonic stats silent=).
        private float silentSec;
        public int spawnedTotal;
        public SonicFx() {
            java.util.Arrays.fill(ages, -1f);
            beatAcc = 0.18f; // first beat soon after play starts
        }
        /** Returns how many rings this step spawned
         *  (simulated-beat mode). */
        public int update(float dtSec, boolean playing,
                float amp, float sensScale) {
            return update(dtSec, playing, amp, sensScale, true);
        }
        /** simulateBeats=false when real Visualizer beats feed
         *  spawnBeat() instead — rings still advance/fade. */
        public int update(float dtSec, boolean playing,
                float amp, float sensScale, boolean simulateBeats) {
            return update(dtSec, playing, amp, sensScale,
                    simulateBeats,
                    sonicSpeedScale(SONIC_SPEED_DEFAULT));
        }
        /** speedScale = 音波移动速度 (sonicSpeedScale). */
        public int update(float dtSec, boolean playing,
                float amp, float sensScale, boolean simulateBeats,
                float speedScale) {
            float dt = dtSec < 0f ? 0f : Math.min(dtSec, 0.1f);
            float spd = speedScale > 0.1f && speedScale < 4f
                    ? speedScale : sonicSpeedScale(
                            SONIC_SPEED_DEFAULT);
            // glow floats on its OWN clock, beat or no beat
            glowTime += dt * (playing ? 1f : 0.35f);
            if (glowTime > 10000f) glowTime -= 10000f;
            // v2.45 flashlight-smooth halo （像手电筒一样的光晕，
            // 丝滑动效）: exponential smoothing of the drive
            // amp — rises in ~0.35s, falls in ~0.6s — so the
            // glow gradient breathes silkily and never steps
            // with raw amplitude jumps
            float target = playing
                    ? Math.max(0f, Math.min(1f, amp)) : 0f;
            float tau = target > glowAmp ? 0.35f : 0.60f;
            float kk = dt <= 0f ? 0f
                    : 1f - (float) Math.exp(-dt / tau);
            glowAmp += (target - glowAmp) * kk;
            for (int i = 0; i < ages.length; i++) {
                if (ages[i] < 0f) continue;
                ages[i] += dt * spd;
                if (ages[i] >= SONIC_RING_LIFE) ages[i] = -1f;
            }
            if (!simulateBeats || !playing || amp < 0.25f) {
                beatAcc = 0.18f; return 0;
            }
            beatAcc -= dt;
            int spawned = 0;
            while (beatAcc <= 0f) {
                spawnBeat(1f);
                spawned++;
                float mul = SONIC_BEAT_PATTERN[
                        beatIdx % SONIC_BEAT_PATTERN.length];
                beatIdx++;
                beatAcc += sonicBeatInterval(sensScale) * mul;
                if (spawned > 4) { beatAcc = 0.18f; break; }
            }
            return spawned;
        }
        /** One beat = one NEW frame from the border; live
         *  frames keep playing to completion (v2.41). Only
         *  if all slots are busy is the oldest frame (the
         *  one nearest done) recycled. strength ~0.6..1.3
         *  scales frame alpha (real hits vary; sim = 1). */
        public void spawnBeat(float strength) {
            int slot = -1;
            for (int i = 0; i < ages.length; i++)
                if (ages[i] < 0f) { slot = i; break; }
            if (slot < 0) {
                slot = 0;
                for (int i = 1; i < ages.length; i++)
                    if (ages[i] > ages[slot]) slot = i;
            }
            ages[slot] = 0f;
            strengths[slot] = strength < 0.3f ? 0.3f
                    : Math.min(strength, 1.4f);
            spawnedTotal++;
        }
        /** Independent halo phase (seconds, own clock). */
        public float glowTime() { return glowTime; }
        /** Smoothed halo drive amp 0..1 (silky motion). */
        public float glowAmp() { return glowAmp; }
        /** v2.69: seconds of near-zero/missing bands while
         *  playing before the simulated fallback engages
         *  (short song intros / quiet passages keep real
         *  mode; a muted capture engages in ~2s). */
        public static final float SILENT_FALLBACK_SEC = 2.0f;
        /** Band peak below this = capture carries no sound
         *  (a silent FFT is exactly 0; quiet music is well
         *  above this in at least one band). */
        public static final float SILENT_BAND_PEAK = 0.01f;
        /** True while the silent-capture fallback should
         *  drive beats/glow instead of the dead real feed. */
        public boolean silentFallback() {
            return silentSec >= SILENT_FALLBACK_SEC;
        }
        public float silentSeconds() { return silentSec; }
        /** Feed real spectrum bands (null = simulated):
         *  attack fast, release slow, so a band that rises
         *  lights its glow segment promptly and lets it
         *  settle silkily （那段频率起来了光就起来）. */
        public void feedBands(float[] bands, float dtSec) {
            feedBands(bands, dtSec, true);
        }
        public void feedBands(float[] bands, float dtSec,
                boolean playing) {
            float dt = dtSec < 0f ? 0f : Math.min(dtSec, 0.1f);
            float peak = 0f;
            if (bands != null && bands.length >= GLOW_BANDS)
                for (int i = 0; i < GLOW_BANDS; i++)
                    peak = Math.max(peak, bands[i]);
            if (peak >= SILENT_BAND_PEAK) {
                silentSec = 0f; // real sound: real mode
            } else if (playing) {
                // paused silence is legitimate — only a
                // playing song with a dead capture counts
                silentSec = Math.min(30f, silentSec + dt);
            }
            if (bands == null || bands.length < GLOW_BANDS
                    || silentFallback()) {
                // missing or proven-silent feed: simulated
                // segment gains keep the glow at full size
                bandsLive = false;
                return;
            }
            bandsLive = true;
            float mean = 0f;
            for (int i = 0; i < GLOW_BANDS; i++)
                mean += Math.max(0f, Math.min(1.2f, bands[i]));
            mean /= GLOW_BANDS;
            for (int i = 0; i < GLOW_BANDS; i++) {
                float target = Math.max(0f,
                        Math.min(1.2f, bands[i]));
                float tau = target > bandLv[i] ? 0.05f : 0.28f;
                float kk = dt <= 0f ? 1f
                        : 1f - (float) Math.exp(-dt / tau);
                bandLv[i] += (target - bandLv[i]) * kk;
                // slow own-baseline (~2.5s): rises above it
                // are this band's events
                float kb = dt <= 0f ? 0f
                        : 1f - (float) Math.exp(-dt / 2.5f);
                if (bandBase[i] <= 0f) bandBase[i] = target;
                else bandBase[i] += (target - bandBase[i]) * kb;
                // contrast: relative to other bands NOW and
                // to own baseline, power-curved so quiet
                // bands go near-dark and hot bands flare
                float rel = bandLv[i] / (mean + 0.04f);
                float own = bandLv[i] / (bandBase[i] + 0.03f);
                float hot = 0.62f * rel + 0.38f * own;
                float g = 0.06f + 1.84f * (float) Math.pow(
                        Math.min(1.6f, hot) / 1.6f, 2.2);
                float kg = dt <= 0f ? 1f
                        : 1f - (float) Math.exp(-dt
                                / (g > bandGain[i] ? 0.06f : 0.30f));
                bandGain[i] += (g - bandGain[i]) * kg;
            }
        }
        public boolean bandsLive() { return bandsLive; }
        /** Segment gain: real band level when live (cyclic
         *  cosine blend between neighbouring bands), else
         *  the simulated staggered segment function. */
        public float segmentGain(float t01, float tSec,
                float amp, float sensScale) {
            float sim = atomGlowSegment01(t01, tSec, amp,
                    sensScale);
            if (!bandsLive) return sim;
            // v2.51: nearest band only, NO cosine blend —
            // blending neighbours averaged every arc toward
            // the same gain （起伏一样）. Each arc takes its
            // own band's contrast gain outright; a whisper
            // of simulated sway keeps it alive between hits
            double x = t01 - Math.floor(t01);
            int i = (int) Math.floor(x * GLOW_BANDS)
                    % GLOW_BANDS;
            if (i < 0) i += GLOW_BANDS;
            float v = bandGain[i] * 0.92f + sim * 0.08f;
            return v < 0.03f ? 0.03f : Math.min(v, 1.90f);
        }
        /** v2.51 direction toward the hotter neighbouring
         *  band, -1..1 along the perimeter (user: 一个频低
         *  到没有旁边那个频高，光晕就会向那里移动): if the
         *  next band is higher, light slides that way; if
         *  the previous band is higher, it slides back.
         *  Simulated mode uses the simulated segment slope. */
        public float bandGradient(float t01, float tSec,
                float amp, float sensScale) {
            double x = t01 - Math.floor(t01);
            if (!bandsLive) {
                float ahead = atomGlowSegment01(
                        (float) x + 1f / 16f, tSec, amp, sensScale);
                float behind = atomGlowSegment01(
                        (float) x - 1f / 16f, tSec, amp, sensScale);
                float g = (ahead - behind) / 1.2f;
                return g < -1f ? -1f : Math.min(g, 1f);
            }
            int i = (int) Math.floor(x * GLOW_BANDS)
                    % GLOW_BANDS;
            if (i < 0) i += GLOW_BANDS;
            float prev = bandGain[(i + GLOW_BANDS - 1)
                    % GLOW_BANDS];
            float next = bandGain[(i + 1) % GLOW_BANDS];
            float g = (next - prev)
                    / (next + prev + 0.25f);
            return g < -1f ? -1f : Math.min(g, 1f);
        }
        /** v2.51 diagnostic: per-band level/gain snapshot. */
        public String bandDebug() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < GLOW_BANDS; i++) {
                if (i > 0) sb.append(',');
                sb.append(String.format(java.util.Locale.US,
                        "%.2f/%.2f", bandLv[i], bandGain[i]));
            }
            return sb.toString();
        }
        public int ringCount() {
            int n = 0;
            for (float a : ages) if (a >= 0f) n++;
            return n;
        }
        /** Progress 0..1 of live ring i (0 = just spawned at
         *  the screen edge), or -1 if that slot is empty. */
        public float ringProgress(int i) {
            if (i < 0 || i >= ages.length || ages[i] < 0f)
                return -1f;
            return ages[i] / SONIC_RING_LIFE;
        }
        public float ringStrength(int i) {
            if (i < 0 || i >= ages.length || ages[i] < 0f)
                return 0f;
            return strengths[i];
        }
        /** Drop the live frame + simulated-beat backlog
         *  (page re-enter: 重进不一股脑全放，只从当前开始）.
         *  Glow phase keeps floating — it is separate. */
        public void clear() {
            java.util.Arrays.fill(ages, -1f);
            beatAcc = 0.18f;
        }
    }

    /** Low-band (drum) energy 0..~1 from a Visualizer FFT
     *  capture: magnitudes of bins in ~40..180Hz. fft is
     *  interleaved re/im bytes; samplingRateHz from
     *  Visualizer.getSamplingRate()/1000. Pure/testable. */
    public static float lowBandEnergy(byte[] fft,
            int samplingRateHz) {
        if (fft == null || fft.length < 8 || samplingRateHz <= 0)
            return 0f;
        int bins = fft.length / 2;
        float binHz = samplingRateHz / (float) fft.length;
        int lo = Math.max(1, (int) (40f / binHz));
        int hi = Math.min(bins - 1, (int) (180f / binHz) + 1);
        if (hi < lo) hi = lo;
        double sum = 0, peak = 0;
        for (int b = lo; b <= hi; b++) {
            double re = fft[2 * b], im = fft[2 * b + 1];
            double mag = Math.sqrt(re * re + im * im) / 128.0;
            sum += mag;
            if (mag > peak) peak = mag;
        }
        // v2.40: mix peak in — a kick concentrated in one bin
        // was diluted by the bin average and missed （鼓点很多
        // 都采不上）.
        float e = (float) (0.55 * (sum / (hi - lo + 1))
                + 0.45 * peak);
        return e < 0f ? 0f : Math.min(e, 1.5f);
    }

    /** v2.42 per-band energies {low 40-180Hz, mid 180-2kHz,
     *  high 2kHz+} from one FFT capture, same scaling as
     *  lowBandEnergy. Pure/testable. */
    public static float[] bandEnergies(byte[] fft,
            int samplingRateHz) {
        float[] out = new float[3];
        if (fft == null || fft.length < 8 || samplingRateHz <= 0)
            return out;
        int bins = fft.length / 2;
        float binHz = samplingRateHz / (float) fft.length;
        double[][] acc = new double[3][2]; // sum, peak
        int[] cnt = new int[3];
        for (int b = 1; b < bins; b++) {
            float hz = b * binHz;
            int band = hz < 180f ? 0 : hz < 2000f ? 1 : 2;
            if (band == 0 && hz < 40f) continue;
            double re = fft[2 * b], im = fft[2 * b + 1];
            double mag = Math.sqrt(re * re + im * im) / 128.0;
            acc[band][0] += mag; cnt[band]++;
            if (mag > acc[band][1]) acc[band][1] = mag;
        }
        for (int i = 0; i < 3; i++) {
            if (cnt[i] == 0) continue;
            float e = (float) (0.55 * (acc[i][0] / cnt[i])
                    + 0.45 * acc[i][1]);
            out[i] = e < 0f ? 0f : Math.min(e, 1.5f);
        }
        return out;
    }

    /** v2.45 eight log-spaced spectrum bands 40Hz..12kHz
     *  from one FFT capture, each 0..~1.2 (user: 那段频率
     *  起来了，光就起来 — each glow segment is driven by
     *  its own frequency band). Pure/testable. */
    public static final int GLOW_BANDS = 8;
    public static float[] spectrumBands(byte[] fft,
            int samplingRateHz) {
        float[] out = new float[GLOW_BANDS];
        if (fft == null || fft.length < 8 || samplingRateHz <= 0)
            return out;
        int bins = fft.length / 2;
        float binHz = samplingRateHz / (float) fft.length;
        double[] acc = new double[GLOW_BANDS];
        double[] peak = new double[GLOW_BANDS];
        int[] cnt = new int[GLOW_BANDS];
        double lo = Math.log(40.0), hi = Math.log(12000.0);
        for (int b = 1; b < bins; b++) {
            float hz = b * binHz;
            if (hz < 40f || hz > 12000f) continue;
            int band = (int) ((Math.log(hz) - lo)
                    / (hi - lo) * GLOW_BANDS);
            if (band < 0) band = 0;
            if (band >= GLOW_BANDS) band = GLOW_BANDS - 1;
            double re = fft[2 * b], im = fft[2 * b + 1];
            double mag = Math.sqrt(re * re + im * im) / 128.0;
            acc[band] += mag; cnt[band]++;
            if (mag > peak[band]) peak[band] = mag;
        }
        for (int i = 0; i < GLOW_BANDS; i++) {
            if (cnt[i] == 0) continue;
            float e = (float) (0.5 * (acc[i] / cnt[i])
                    + 0.5 * peak[i]);
            out[i] = e < 0f ? 0f : Math.min(e, 1.2f);
        }
        return out;
    }

    /** v2.42 drum likeness 0..1 from spectral shape: a kick
     *  is low-band dominant; vocals/guitars/snare/other
     *  instruments carry most energy in mid/high, so their
     *  low-band bump alone must not fire a wave （其他乐器
     *  也踩）. share = low / (low+mid+high). */
    public static float drumLikeness(float low, float mid,
            float high) {
        float lo = Math.max(0f, low), md = Math.max(0f, mid),
                hi = Math.max(0f, high);
        float tot = lo + md + hi;
        if (tot < 0.004f) return 0f;
        float share = lo / tot;
        float v = (share - 0.30f) / 0.40f;
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    /** Adaptive low-band peak detector: a beat is a rising
     *  low-band energy well above its recent average, with a
     *  refractory gap so one drum hit = one wave. Returns
     *  strength ~0.6..1.3, or 0 for no beat. */
    public static final class BeatDetector {
        private float mean = -1f, prev;
        // v2.71 onset valley: recent low-water mark of the
        // low band. A drum hit is a fast rise FROM the valley
        // (flux), not merely a high absolute level — sustained
        // bass swells no longer fire, and a hit right after a
        // loud passage still counts if it jumps from its dip.
        private float valley = -1f;
        // v2.40 per-song calibration （每一首歌鼓都不一样）:
        // variance of THIS song's low-band energy, so the
        // threshold follows the song's own distribution —
        // quiet song: weak hits count; loud song: the bar
        // rises with its baseline. Reset on track change.
        private float var;
        private long lastBeatMs = -1000;
        // v2.40 hit-rate stats for the diagnostic log
        public int feeds, hits;
        /** v2.42 frames rejected as other-instrument shaped. */
        public int rejectedOther;
        public float peakEnergy;
        private float meanShare = -1f;
        /** v2.42 spectral-shape gated feed: only low-dominant
         *  transients (kick-like) can fire; a mid/high surge
         *  with a modest low bump (vocal/guitar/snare) is
         *  rejected so the wave steps on the drum, not on
         *  every instrument （太混乱）. Effective energy is
         *  scaled by likeness, keeping per-song adaptive
         *  thresholding on top. */
        public float feedFrame(float low, float mid, float high,
                long nowMs) {
            float lo = Math.max(0f, Math.min(low, 1.5f));
            float tot = lo + Math.max(0f, mid)
                    + Math.max(0f, high);
            float share = tot > 0.004f ? lo / tot : 0f;
            float like = drumLikeness(low, mid, high);
            if (meanShare < 0f) meanShare = share;
            // gate: clearly not low-dominant AND share well
            // under this song's own typical low share
            // v2.71: gate loosened (0.30 -> 0.22) — real kicks
            // with snare/hat layered on top were being rejected
            // as other-instrument shaped （漏踩）.
            boolean otherShaped = like < 0.22f
                    && share < meanShare * 0.80f
                    && tot > 0.02f;
            meanShare += (share - meanShare) * 0.02f;
            if (otherShaped) {
                rejectedOther++;
                // still learn the baseline with the scaled
                // energy so thresholds stay calibrated
                feed(lo * 0.25f, nowMs);
                return 0f;
            }
            // v2.71 gentler likeness scaling: the old 0.35 floor
            // shrank layered kicks below threshold.
            return feed(lo * (0.55f + 0.45f * like), nowMs);
        }
        public float feed(float energy, long nowMs) {
            float e = energy < 0f ? 0f : Math.min(energy, 1.5f);
            feeds++;
            if (e > peakEnergy) peakEnergy = e;
            if (mean < 0f) { mean = e; prev = e; valley = e; return 0f; }
            // v2.71 onset-flux detection （鼓点踩不准）: bar is
            // per-song adaptive as before but a touch lower, and
            // firing also needs a real rise from the recent
            // valley — catches hits the absolute bar swallowed
            // after loud passages, rejects slow bass swells.
            float sd = (float) Math.sqrt(Math.max(0f, var));
            float threshold = Math.max(mean * 1.16f,
                    mean + 1.0f * sd) + 0.005f;
            float flux = e - valley;
            float strength = 0f;
            boolean hit = e > threshold
                    && flux >= Math.max(0.008f, 0.35f * e)
                    && (e > prev * 1.01f || flux >= 0.5f * e)
                    && nowMs - lastBeatMs >= 120;
            if (hit) {
                strength = 0.6f + Math.min(0.7f,
                        (e / threshold - 1f) * 0.9f);
                lastBeatMs = nowMs;
                hits++;
            }
            // v2.71: hit frames do NOT teach the baseline —
            // learning from peaks raised mean/var and swallowed
            // the following hits in dense patterns.
            if (!hit) {
                float dev = e - mean;
                mean += dev * (e > mean ? 0.02f : 0.08f);
                var += (dev * dev - var) * 0.03f;
            }
            // valley: drop instantly to dips, creep up slowly
            if (e < valley) valley = e;
            else valley += (e - valley) * 0.05f;
            prev = e;
            return strength;
        }
        public void reset() {
            mean = -1f; prev = 0f; var = 0f; meanShare = -1f;
            valley = -1f; lastBeatMs = -1000;
            feeds = 0; hits = 0; rejectedOther = 0;
            peakEnergy = 0f;
        }
        /** Track changed: relearn this song's drum baseline
         *  from scratch （切歌重置基线）. */
        public void songReset() { reset(); }
    }

    /** v2.17: rateScale from effect sensitivity. */
    public static float waveAmpStep(float amp, boolean playing,
                                    float dtSec, float rateScale) {
        float target = playing ? 1f : 0f;
        float scale = rateScale > 0.1f && rateScale < 4f ? rateScale : 1f;
        float rate = (playing ? 2.2f : 1.4f) * scale;
        float next = amp + (target - amp)
                * Math.min(1f, rate * Math.max(0f, dtSec));
        return next < 0f ? 0f : next > 1f ? 1f : next;
    }

    /** Height 0..1 of waveform bar i at time tSec: layered sines
     *  with a centre-weighted profile, scaled by the envelope.
     *  Deterministic and smooth so bars dance without jitter. */
    public static float waveBarHeight(int i, int count, float tSec,
                                      float amp) {
        if (count <= 0 || amp <= 0f) return 0.04f;
        float x = count == 1 ? 0.5f : i / (float) (count - 1);
        float profile = 0.45f + 0.55f
                * (float) Math.sin(Math.PI * (0.08f + 0.84f * x));
        double v = 0.52
                + 0.30 * Math.sin(tSec * 5.1 + i * 0.55)
                + 0.22 * Math.sin(tSec * 8.7 - i * 0.31)
                + 0.14 * Math.sin(tSec * 13.3 + i * 1.13);
        // v2.29 分频跳： each bar rides its band's own rhythm
        float h = (float) v * profile * amp
                * bandGain(x, tSec, amp);
        return h < 0.04f ? 0.04f : h > 1f ? 1f : h;
    }

    /** v2.28 lyric persistence: within one song a lyric line
     *  must NOT vanish on a single empty update (notification
     *  throttling / session rebuild / tail-of-song field changes
     *  all produce transient nulls — user: 歌词又没有了 at
     *  2:44/2:46). Keep the last real line until a new line
     *  arrives or the song/app really changes. A title-field
     *  flicker with no candidate (汽水 puts the lyric in the
     *  title field, so resolved title can wobble) is NOT a song
     *  change. Pure + desktop-tested. */
    public static final class LyricKeeper {
        /** Same line while the position advances past this is
         *  a pinned static line, not a current lyric. */
        public static final long STALE_MS = 15000;

        private String pkg = "", title = "", artist = "";
        private String lyric, source = "";
        private int emptyUpdates;
        private String status = "暂无歌词（尚未收到）";
        // v2.33 stale-line guard; v2.34: stale alone never
        // clears (see update)
        private long lyricSincePos = -1, lyricSinceWall = -1;
        private long lastPos = -1;
        private boolean staleNotified;
        private String event;

        /** Feed one parse result; returns the line to display. */
        public String update(String pkg, String title,
                             String artist, String candidate,
                             String candidateSource) {
            return update(pkg, title, artist, candidate,
                    candidateSource, -1, false, 0);
        }

        /** v2.33: position/playing-aware update.
         *  - A deep-scan candidate never overwrites a line that
         *    came from the title field (the changing current
         *    line): source flip-flopping in the log meant the
         *    static deep-scan line kept winning the gaps.
         *  - Stale handling (v2.34, user log): the deep-scan
         *    stamped line was the ONLY source; v2.33 cleared
         *    it as stale and banned re-feeds, leaving 暂无歌词
         *    in a loop. Now a stale line is only replaced
         *    when a different candidate actually arrives (or
         *    the song/app changes) — with no replacement it
         *    stays on screen: showing the deep-scan line
         *    beats no lyric, and the same text being re-fed
         *    means it IS the current line. */
        public String update(String pkg, String title,
                             String artist, String candidate,
                             String candidateSource,
                             long positionMs, boolean playing,
                             long nowMs) {
            String p = pkg == null ? "" : pkg.trim();
            String ti = title == null ? "" : title.trim();
            String ar = artist == null ? "" : artist.trim();
            String cand = candidate == null
                    || candidate.trim().isEmpty()
                    ? null : candidate.trim();
            String candSrc = candidateSource == null ? ""
                    : candidateSource;
            boolean pkgChanged = !p.isEmpty() && !this.pkg.isEmpty()
                    && !p.equals(this.pkg);
            boolean songChanged = pkgChanged
                    || (cand != null && !ti.isEmpty()
                            && !this.title.isEmpty()
                            && !ti.equals(this.title))
                    // v2.60: title changed and the kept line is
                    // just the OLD song/artist name (lagging
                    // title field posed as lyric) — clear it
                    // even with no replacement candidate, else
                    // the previous song name stays on screen
                    || (lyric != null && !ti.isEmpty()
                            && !this.title.isEmpty()
                            && !ti.equals(this.title)
                            && (isEcho(lyric, this.title,
                                    this.artist)
                                || isComboMetadata(lyric,
                                        this.title,
                                        this.artist)));
            if (songChanged) {
                lyric = null; source = ""; emptyUpdates = 0;
                lyricSincePos = lyricSinceWall = -1;
                staleNotified = false;
            }
            if (!p.isEmpty()) this.pkg = p;
            // only learn title/artist from updates that carry a
            // candidate or match what we know (flicker guard)
            if (!ti.isEmpty() && (cand != null
                    || this.title.isEmpty() || ti.equals(this.title)))
                this.title = ti;
            if (!ar.isEmpty()) this.artist = ar;
            // seek back / replay: re-arm the stale clock
            if (positionMs >= 0 && lastPos >= 0
                    && positionMs < lastPos - 3000) {
                staleNotified = false;
                if (lyric != null) lyricSincePos = positionMs;
            }
            boolean suppressed = false;
            if (cand != null && lyric != null
                    && !cand.equals(lyric)
                    && candSrc.contains("深挖")
                    && source.contains("标题字段")
                    && !staleNotified
                    && !isStale(positionMs, playing, nowMs)) {
                // deep-scan static line must not cover the
                // title-field current line
                cand = null;
                suppressed = true;
                event = "深挖候选被标题字段歌词句挡下";
                status = "有歌词 · 来源 " + source
                        + "（深挖候选已挡下）";
            }
            if (cand != null) {
                if (!cand.equals(lyric)) {
                    lyricSincePos = positionMs;
                    lyricSinceWall = nowMs;
                    staleNotified = false;
                } else if (lyricSincePos < 0) {
                    lyricSincePos = positionMs;
                    lyricSinceWall = nowMs;
                }
                lyric = cand;
                source = candSrc;
                emptyUpdates = 0;
                status = "有歌词 · 来源 " + source;
            } else if (!suppressed) {
                emptyUpdates++;
                status = lyric != null
                        ? "空更新保留上一句（连续 " + emptyUpdates
                                + " 次）· 来源 " + source
                        : "暂无歌词（连续 " + emptyUpdates
                                + " 次空更新）";
            } else if (lyric == null) {
                emptyUpdates++;
            }
            if (lyric != null
                    && isStale(positionMs, playing, nowMs)) {
                // v2.34: no replacement candidate arrived, so
                // keep showing this line (only source) and
                // re-arm; a different candidate or a song
                // change is what replaces/clears it.
                if (!staleNotified) {
                    staleNotified = true;
                    event = "歌词同句久未更新但无替代，保留显示";
                }
                status = "有歌词 · 来源 " + source
                        + "（同句久未更新，无替代保留）";
                lyricSincePos = positionMs;
                lyricSinceWall = nowMs;
            }
            if (positionMs >= 0) lastPos = positionMs;
            return lyric;
        }

        private boolean isStale(long positionMs, boolean playing,
                                long nowMs) {
            if (!playing || lyric == null) return false;
            if (positionMs >= 0 && lyricSincePos >= 0) {
                if (positionMs - lyricSincePos <= STALE_MS)
                    return false;
                // v2.52: a position-base correction (first read
                // before PlaybackState lands, stale-position
                // report ignored) jumps the position forward
                // in one update — that is not the line being
                // shown too long. Require real elapsed time too
                // (user log: stale fired the same second the
                // lyric first appeared).
                if (nowMs > 0 && lyricSinceWall > 0
                        && nowMs - lyricSinceWall <= STALE_MS)
                    return false;
                return true;
            }
            // no usable position: wall-clock fallback, looser
            return nowMs > 0 && lyricSinceWall > 0
                    && nowMs - lyricSinceWall > STALE_MS + 5000;
        }

        public String lyric() { return lyric; }
        public String source() { return source; }
        public String status() { return status; }
        public int emptyUpdates() { return emptyUpdates; }
        /** One-shot diagnostic event (stale-kept / deep-scan
         *  blocked); null when nothing happened. No content. */
        public String consumeEvent() {
            String e = event; event = null; return e;
        }
    }

    // ---------- v2.64 网易云联网歌词 ----------
    /** v2.64 evidence (user log 2026-12-23 22:47): NetEase
     *  exposes NO current lyric line in any readable channel
     *  — notification title=song, text=artist-album combo,
     *  sub/big/info/summary/lines empty, ticker=banner,
     *  metadata LYRICS empty, hicar extras=style only. The
     *  line vivo's island shows never reaches us. But
     *  MEDIA_ID is the NetEase song id, so fetch the real
     *  timed lyric for that id from NetEase's lyric endpoint
     *  and pick by playback position. Only the song id is
     *  sent; failure = 暂无歌词, never fabricated. */
    public static String neteaseSongId(String pkg, String mediaId) {
        if (!"com.netease.cloudmusic".equals(pkg)) return null;
        if (mediaId == null) return null;
        String id = mediaId.trim();
        return id.matches("[0-9]{5,12}") ? id : null;
    }

    /** Extract lrc.lyric from the lyric endpoint JSON.
     *  Returns null for nolyric/uncollected/malformed. */
    public static String extractNeteaseLrc(String json) {
        if (json == null) return null;
        if (json.contains("\"nolyric\":true")
                || json.contains("\"uncollected\":true"))
            return null;
        int lrc = json.indexOf("\"lrc\"");
        if (lrc < 0) return null;
        int key = json.indexOf("\"lyric\"", lrc);
        if (key < 0) return null;
        int colon = json.indexOf(':', key);
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length()
                && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length() || json.charAt(i) != '"')
            return null;
        StringBuilder out = new StringBuilder();
        for (i++; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') break;
            if (c == '\\' && i + 1 < json.length()) {
                char e = json.charAt(++i);
                switch (e) {
                    case 'n': out.append('\n'); break;
                    case 'r': out.append('\r'); break;
                    case 't': out.append('\t'); break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            try {
                                out.append((char) Integer.parseInt(
                                        json.substring(i + 1, i + 5),
                                        16));
                                i += 4;
                            } catch (NumberFormatException ex) {
                                out.append('u');
                            }
                        }
                        break;
                    default: out.append(e); break;
                }
            } else out.append(c);
        }
        String r = out.toString().trim();
        return r.isEmpty() ? null : r;
    }

    // ---------- v2.14 multi-line lyrics (real text only) ----------
    /** Parse a full lyric text (LRC with [mm:ss.xx] stamps, or
     *  plain multi-line) into display lines. Header tags and
     *  title/artist echo lines are dropped. Returns empty when
     *  the text holds no real lyric lines — the caller then
     *  falls back to the single current line, never inventing. */
    public static String[] parseLyricLines(String raw, String title,
                                           String artist) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null) return new String[0];
        for (String part : normalizeLrcText(raw).split("\\r?\\n")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            if (t.matches("^\\[(ti|ar|al|by|offset|length):.*\\]$"))
                continue;
            t = t.replaceAll("(\\[\\d{1,2}:\\d{2}([.,]\\d{1,3})?\\])+", "")
                    .trim();
            if (t.length() < 2) continue;
            if (isNonLyricText(t)) continue;
            if (isEcho(t, title, artist)) continue;
            if (isBannerText(t)) continue;
            out.add(t.length() > 80 ? t.substring(0, 80) : t);
            if (out.size() >= 400) break;
        }
        // a single line is the current-line case, not full lyrics
        if (out.size() < 2) return new String[0];
        return out.toArray(new String[0]);
    }

    /** Millisecond stamps parallel to parseLyricLines output;
     *  -1 for lines without an LRC stamp. Same filtering/order. */
    public static long[] parseLyricTimes(String raw, String title,
                                         String artist) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        if (raw == null) return new long[0];
        java.util.regex.Pattern stamp = java.util.regex.Pattern
                .compile("\\[(\\d{1,2}):(\\d{2})(?:[.,](\\d{1,3}))?\\]");
        for (String part : normalizeLrcText(raw).split("\\r?\\n")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            if (t.matches("^\\[(ti|ar|al|by|offset|length):.*\\]$"))
                continue;
            java.util.regex.Matcher m = stamp.matcher(t);
            long ms = -1;
            if (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                long frac = 0;
                if (m.group(3) != null) {
                    String f = (m.group(3) + "000").substring(0, 3);
                    frac = Long.parseLong(f);
                }
                ms = (min * 60 + sec) * 1000 + frac;
            }
            String text = t.replaceAll(
                    "(\\[\\d{1,2}:\\d{2}(\\.\\d{1,3})?\\])+", "").trim();
            if (text.length() < 2) continue;
            if (isNonLyricText(text)) continue;
            if (isEcho(text, title, artist)) continue;
            if (isBannerText(text)) continue;
            out.add(ms);
            if (out.size() >= 400) break;
        }
        if (out.size() < 2) return new long[0];
        long[] r = new long[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /** Index of the lyric line current at posMs (last stamp
     *  <= pos), -1 when no usable stamps. */
    public static int lyricIndexAt(long[] timesMs, long posMs) {
        if (timesMs == null || timesMs.length == 0) return -1;
        // v2.52: scan all stamps (no early break) — a blob
        // whose stamps are not perfectly sorted (credits /
        // duplicate / out-of-order lines) used to stop at the
        // first future stamp and pin an early line forever
        int idx = -1;
        long best = -1;
        for (int i = 0; i < timesMs.length; i++) {
            if (timesMs[i] >= 0 && timesMs[i] <= posMs
                    && timesMs[i] >= best) {
                best = timesMs[i];
                idx = i;
            }
        }
        return idx;
    }

    /** Why one already-trimmed line is rejected, or null when
     *  it is a usable lyric line. Categories are the REJECT_*
     *  constants (diagnostic counts only, no content logged). */
    static String lineRejectReason(String line, String songTitle,
                                   String artist, String album) {
        return lineRejectReason(line, songTitle, artist, album,
                null);
    }

    static String lineRejectReason(String line, String songTitle,
                                   String artist, String album,
                                   String[] extraNames) {
        String r = nonLyricReason(line); // v2.25 ID/URL guard
        if (r != null) return r;
        // a "Song — Artist" combo line is metadata, not a lyric
        // (checked before echo so diagnostics classify it as
        // combo, not plain echo); v2.61 also the PREVIOUS
        // track's combo (lagging notification text)
        String[] combo = splitCombo(line);
        if (combo != null && (isEcho(combo[0], songTitle, artist)
                || isEcho(combo[1], songTitle, artist)
                || comboVsNames(line, songTitle, artist,
                        extraNames)))
            return REJECT_COMBO;
        if (isEcho(line, songTitle, artist, album)
                || (extraNames != null
                    && isEcho(line, extraNames)))
            return REJECT_ECHO;
        if (isBannerText(line)) return REJECT_BANNER;
        return null;
    }

    /** Clean one candidate: first USABLE line (v2.29: echo / ID /
     *  banner lines are skipped instead of rejecting the whole
     *  multi-line field — a big-text field holding
     *  "Song（降调版）\\n<lyric line>" used to lose the lyric),
     *  trimmed, length capped; rejects title/artist/album
     *  echoes and obvious non-lyrics (app names, "正在播放"
     *  banners, bare timestamps). Never fabricates. */
    public static String cleanLyric(String raw, String songTitle,
                                    String artist) {
        return cleanLyric(raw, songTitle, artist, null);
    }

    public static String cleanLyric(String raw, String songTitle,
                                    String artist, String album) {
        return firstLyricLine(raw, songTitle, artist, album, null,
                null);
    }

    public static String cleanLyric(String raw, String songTitle,
                                    String artist, String album,
                                    String[] extraNames) {
        return firstLyricLine(raw, songTitle, artist, album, null,
                extraNames);
    }

    /** Shared scan behind cleanLyric / lyricRejectReason.
     *  reasonOut (nullable) receives the first reject category
     *  seen when no usable line exists. */
    private static String firstLyricLine(String raw,
            String songTitle, String artist, String album,
            StringBuilder reasonOut, String[] extraNames) {
        if (raw == null) {
            if (reasonOut != null) reasonOut.append(REJECT_EMPTY);
            return null;
        }
        String firstReason = null;
        for (String part : normalizeLrcText(raw).split("\\r?\\n")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            // skip LRC header tags ([ti:..] [ar:..] [offset:..])
            if (t.matches("^\\[(ti|ar|al|by|offset|length):.*\\]$"))
                continue;
            // v2.33: strip [mm:ss.xx] LRC stamps ANYWHERE —
            // trailing stamps ("…sacred [00:11]") used to leak
            // into the UI verbatim
            t = stripLyricStamps(t);
            if (t.length() < 2) {
                if (firstReason == null) firstReason = REJECT_SHORT;
                continue;
            }
            String r = lineRejectReason(t, songTitle, artist,
                    album, extraNames);
            if (r != null) {
                if (firstReason == null) firstReason = r;
                continue;
            }
            return t.length() > 60 ? t.substring(0, 60) : t;
        }
        if (reasonOut != null)
            reasonOut.append(firstReason != null
                    ? firstReason : REJECT_EMPTY);
        return null;
    }

    /** v2.29 diagnostic: reject category for a candidate, or
     *  null when cleanLyric would accept it. Category only —
     *  callers log counts, never the candidate text. */
    public static String lyricRejectReason(String candidate,
            String songTitle, String artist, String album) {
        return lyricRejectReason(candidate, songTitle, artist,
                album, null);
    }

    public static String lyricRejectReason(String candidate,
            String songTitle, String artist, String album,
            String[] extraNames) {
        StringBuilder reason = new StringBuilder();
        String v = firstLyricLine(candidate, songTitle, artist,
                album, reason, extraNames);
        return v != null ? null : reason.toString();
    }

    /** v2.29 diagnostic summary over a candidate set: field
     *  NAMES (as supplied, never values), candidate/usable
     *  counts, best score and reject-category counts, e.g.
     *  "字段[android.media.metadata.TITLE …] 候选12 可用1
     *  最高分59 被拒：回声4 数字ID2 太短1". No lyric content. */
    public static String lyricDiagSummary(
            java.util.List<String> fieldNames,
            java.util.List<String> candidates, String songTitle,
            String artist, String album) {
        String[] cats = {REJECT_ECHO, REJECT_ID, REJECT_SHORT,
                REJECT_NO_LETTER, REJECT_URL_PKG, REJECT_COMBO,
                REJECT_BANNER, REJECT_EMPTY};
        int[] counts = new int[cats.length];
        int total = 0, usable = 0, best = -1;
        if (candidates != null) {
            for (String c : candidates) {
                if (c == null || c.trim().isEmpty()) continue;
                total++;
                String r = lyricRejectReason(c, songTitle,
                        artist, album);
                if (r == null) {
                    usable++;
                    String v = cleanLyric(c, songTitle, artist,
                            album);
                    if (v != null) best = Math.max(best,
                            lyricScore(v));
                } else {
                    for (int i = 0; i < cats.length; i++)
                        if (cats[i].equals(r)) { counts[i]++; break; }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        if (fieldNames != null && !fieldNames.isEmpty()) {
            sb.append("字段[");
            int len = 0;
            for (String f : fieldNames) {
                if (f == null) continue;
                if (len > 0) sb.append(' ');
                sb.append(f);
                len += f.length() + 1;
                if (len > 260) { sb.append(" …"); break; }
            }
            sb.append("] ");
        }
        sb.append("候选").append(total)
                .append(" 可用").append(usable)
                .append(" 最高分").append(best)
                .append(" 被拒：");
        boolean any = false;
        for (int i = 0; i < cats.length; i++) {
            if (counts[i] == 0) continue;
            if (any) sb.append(' ');
            sb.append(cats[i]).append(counts[i]);
            any = true;
        }
        if (!any) sb.append("无");
        return sb.toString();
    }


    // ---------- v2.60 candidate-level diagnostics + guard ----
    /** Privacy-safe fingerprint of a candidate: length, a
     *  short hash (so the same/different line can be told
     *  apart across log lines) and a coarse shape. Never the
     *  text itself. */
    public static String lyricFingerprint(String s) {
        if (s == null || s.trim().isEmpty()) return "空";
        String t = s.trim();
        int h = 0x811c9dc5;
        for (int i = 0; i < t.length(); i++) {
            h ^= t.charAt(i);
            h *= 0x01000193;
        }
        int cjk = 0, latin = 0, digit = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
            else if (Character.isLetter(c)) latin++;
            else if (Character.isDigit(c)) digit++;
        }
        String shape = cjk > 0 && latin > 0 ? "中英混合"
                : cjk > 0 ? "中文"
                : latin > 0 ? "英文"
                : digit > 0 ? "数字" : "符号";
        return "len=" + t.length()
                + " hash=" + String.format("%08x", h)
                + " 形=" + shape
                + (hasLyricStamp(t) ? " 带戳" : "");
    }

    /** One candidate's diagnostic record: source, field name,
     *  fingerprint, score and verdict/reason. No content. */
    public static String lyricCandidateDiag(String source,
            String field, String raw, String cleaned,
            int score, String verdict) {
        return source + "[" + (field == null ? "?" : field)
                + " " + lyricFingerprint(raw)
                + " 分=" + score
                + " 判定=" + (verdict == null ? "?" : verdict)
                + (cleaned != null && raw != null
                        && !cleaned.trim().equals(raw.trim())
                        ? " 清洗后" + lyricFingerprint(cleaned)
                        : "")
                + "]";
    }

    /** v2.60: title-field lyric guard. User video/log
     *  2026-12-23 (v2.59): lyric area kept showing the
     *  PREVIOUS song's title (Last Christmas -> How long
     *  love u -> 夏日漱石) while the notification text
     *  carried the real current line. Source was always
     *  标题字段歌词句： on track change the metadata title
     *  field lags one song, resolveTitleArtist sees a
     *  title field that echoes neither half of the new
     *  notification combo and returns it as a lyric
     *  candidate, and strict priority let it beat the
     *  notification text forever. Two tells separate a
     *  lagging name from 汽水's real title-field line
     *  (which changes every line): it echoes the previous
     *  song's title/artist, or it stays identical while
     *  playing and the notification text offers a
     *  different valid line. Either blocks it for this
     *  song; the notification line then wins. */
    public static final class TitleLyricGuard {
        public static final long STATIC_MS = 12000;
        private String pkg = "", lastTitle = "", lastArtist = "";
        // v2.61: previous DISTINCT track (lastTitle is
        // overwritten every call, losing the previous pair
        // after the first read of the new track)
        private String prevTitle = "", prevArtist = "";
        private String candNorm = "";
        private long candSinceMs = -1;
        private String blockedNorm = "", blockedForTitle = "";
        private String reason = "";

        /** True when the title-field candidate may compete. */
        public boolean accept(String pkg, String title,
                String artist, String titleCand,
                String notiCand, boolean playing, long nowMs) {
            String p = pkg == null ? "" : pkg.trim();
            String ti = title == null ? "" : title.trim();
            String ar = artist == null ? "" : artist.trim();
            if (!p.isEmpty() && !this.pkg.isEmpty()
                    && !p.equals(this.pkg)) {
                lastTitle = lastArtist = candNorm = "";
                prevTitle = prevArtist = "";
                blockedNorm = blockedForTitle = "";
                candSinceMs = -1;
            }
            if (!ti.isEmpty() && !lastTitle.isEmpty()
                    && !isEcho(ti, lastTitle)) {
                prevTitle = lastTitle;
                prevArtist = lastArtist;
            }
            if (!p.isEmpty()) this.pkg = p;
            boolean ok = true;
            reason = "通过";
            if (titleCand == null || titleCand.trim().isEmpty()) {
                ok = false; reason = "无候选";
            } else {
                String cn = normEcho(titleCand);
                if (!cn.equals(candNorm)) {
                    candNorm = cn;
                    candSinceMs = nowMs;
                }
                if (cn.equals(blockedNorm)
                        && normEcho(ti).equals(blockedForTitle)) {
                    ok = false;
                    reason = "已判定为歌名(本首内屏蔽)";
                } else if (isComboMetadata(titleCand, ti, ar,
                        prevTitle, prevArtist)) {
                    ok = false;
                    reason = "上一首歌手-歌名组合串(非歌词)";
                    blockedNorm = cn;
                    blockedForTitle = normEcho(ti);
                } else if (!prevTitle.isEmpty() && !ti.isEmpty()
                        && !isEcho(ti, prevTitle)
                        && isEcho(titleCand, prevTitle,
                                prevArtist)) {
                    ok = false;
                    reason = "上一首歌名/歌手回声(标题字段滞后)";
                    blockedNorm = cn;
                    blockedForTitle = normEcho(ti);
                } else if (playing && candSinceMs >= 0
                        && nowMs - candSinceMs >= STATIC_MS
                        && notiCand != null
                        && !notiCand.trim().isEmpty()
                        && !isEcho(notiCand, titleCand)
                        && !isEcho(titleCand, ti, ar)) {
                    ok = false;
                    reason = "标题候选静态>=12秒且通知正文有不同句";
                    blockedNorm = cn;
                    blockedForTitle = normEcho(ti);
                }
            }
            if (!ti.isEmpty()) lastTitle = ti;
            if (!ar.isEmpty()) lastArtist = ar;
            return ok;
        }

        public String reason() { return reason; }
        public String prevTitle() { return prevTitle; }
        public String prevArtist() { return prevArtist; }
    }


    /** v2.60: find a whole-LRC blob among candidates for the
     *  multi-line scrolling view, regardless of which source
     *  won the single current line. Regression: lines were
     *  only harvested when the deep scan itself won, so once
     *  the title-field line won （汽水） the 上下句 vanished
     *  and only one line showed. A blob must parse to >=2
     *  lines and, when the current line is known, contain it
     *  (else it may be the previous song's blob). Returns
     *  {raw, lineCount} or null. */
    public static String[] pickLyricBlob(
            java.util.List<String> candidates, String songTitle,
            String artist, String currentLine) {
        if (candidates == null) return null;
        String best = null;
        int bestLines = 0;
        for (String c : candidates) {
            if (c == null || lyricStampCount(c) < 2) continue;
            String[] lines = parseLyricLines(c, songTitle, artist);
            if (lines.length < 2 || lines.length <= bestLines)
                continue;
            if (currentLine != null
                    && !currentLine.trim().isEmpty()
                    && lyricIndexForLine(lines, currentLine) < 0)
                continue;
            best = c;
            bestLines = lines.length;
        }
        return best == null ? null
                : new String[]{best, String.valueOf(bestLines)};
    }

    /** v2.65: 汽水音乐 (com.luna.music) puts the CURRENT
     *  lyric line in metadata TITLE (it changes every line —
     *  user log 2026-12-24: title fingerprint changed every
     *  few seconds) and the whole timed LRC in a session
     *  extra (vivomusicmix.extra.key.lyric). Before the
     *  notification listener connected, the deep scan won
     *  with that blob and lyrics scrolled. Once it connected,
     *  the notification text — the constant song name — was
     *  adopted as the "title-field lyric candidate" with top
     *  priority, so the song name pinned as the lyric and
     *  the blob was rejected as foreign (candidate not in
     *  it), lines dropping to 0. When a timed blob contains
     *  the title-field text (proving the title field carries
     *  a lyric line of THIS song) but not the winning
     *  candidate, the blob line at the play position wins.
     *  Returns {line, rawBlob} or null. NetEase has no such
     *  blob in readable channels, so its online path and
     *  real notification lines are untouched. */
    public static String[] blobLineOverridingCandidate(
            java.util.List<String> candidates,
            String titleFieldText, String artist,
            String candidate, long posMs) {
        if (candidates == null || titleFieldText == null
                || titleFieldText.trim().length() < 2
                || candidate == null
                || candidate.trim().isEmpty()) return null;
        String best = null;
        String[] bestLines = null;
        for (String c : candidates) {
            if (c == null || lyricStampCount(c) < 2) continue;
            // parse without title: the title-field text IS a
            // lyric line here and must not be dropped as echo
            String[] lines = parseLyricLines(c, null, artist);
            if (lines.length < 4) continue;
            if (bestLines != null
                    && lines.length <= bestLines.length) continue;
            if (lyricIndexForLine(lines, titleFieldText) < 0)
                continue;
            if (lyricIndexForLine(lines, candidate) >= 0)
                continue;
            best = c;
            bestLines = lines;
        }
        if (best == null) return null;
        long[] times = parseLyricTimes(best, null, artist);
        int idx = lyricIndexAt(times, posMs);
        if (idx < 0 || idx >= bestLines.length)
            idx = lyricIndexForLine(bestLines, titleFieldText);
        if (idx < 0 || idx >= bestLines.length) return null;
        return new String[]{bestLines[idx], best};
    }

    /** v2.66: final display-name fix. User video/log
     *  2026-12-24 (v2.65): lyrics scrolled correctly, but the
     *  big title showed the current lyric line and the
     *  subtitle showed the whole "Song — Artist" combo —
     *  metadata shapes alternate between reads, so the combo
     *  can land in the artist slot while TITLE carries a
     *  lyric line, and resolve-time splitting misses it.
     *  When the displayed title is provably a lyric line (it
     *  is inside the timed blob lines) and a Song-Artist
     *  combo is available — in the artist slot itself, or
     *  anywhere in the candidate pool with its artist half
     *  echoing the known artist — the combo names the song:
     *  title = left half, artist = right half. A real song
     *  title (not in the blob) is never replaced, so an
     *  Artist-Album combo in the artist slot (网易云） cannot
     *  hijack it. Returns {title, artist}. */
    public static boolean isLyricLine(String title,String[] lines){
        return title!=null&&!title.trim().isEmpty()&&lines!=null&&lines.length>=2&&lyricIndexForLine(lines,title.trim())>=0;
    }
    /** v2.67 split at LAST separator: long song names containing
     *  " - " were truncated at first sep, remainder+artist landed
     *  in artist slot (user 2026-12-24). */
    static String[] splitComboLast(String s){
        if(s==null)return null;String t=s.trim();String[]seps={" \u2014 "," \u2013 "," - "," \u00b7 "," | "," / "};
        String[]best=null;int bestI=-1;
        for(String sep:seps){int i=t.lastIndexOf(sep);if(i>bestI&&i>0&&i+sep.length()<t.length()){String l=t.substring(0,i).trim(),r=t.substring(i+sep.length()).trim();if(!l.isEmpty()&&!r.isEmpty()){best=new String[]{l,r};bestI=i;}}}
        return best;
    }
    public static String[] fixDisplayNames(String title,
            String artist, java.util.List<String> pool,
            String[] lyricLines) {
        String t = title == null ? "" : title.trim();
        String a = artist == null ? "" : artist.trim();
        boolean titleIsLyric = isLyricLine(t,lyricLines);
        String[] ac = splitComboLast(a);
        if (ac != null) {
            if (isEcho(ac[0], t)) return new String[]{t, ac[1]};
            if (titleIsLyric && ac[0].length() <= 96
                    && ac[1].length() <= 64)
                return new String[]{ac[0], ac[1]};
            return new String[]{t, a};
        }
        if (titleIsLyric && pool != null) {
            for (String c : pool) {
                String[] cc = splitComboLast(c);
                if (cc == null) continue;
                if ((a.isEmpty()||isEcho(cc[1], a)) && !isEcho(cc[0], t, a)
                        && cc[0].length() <= 96 && !isLyricLine(cc[0],lyricLines))
                    return new String[]{cc[0], cc[1]};
            }
        }
        return new String[]{t, a};
    }

    /** Index of the current line inside parsed lines, tolerant
     *  of cleaning differences (stamps stripped, truncation,
     *  punctuation): normalised equality/containment. -1 when
     *  absent. Untimed lines used to fall back to single-line
     *  display on any mismatch, losing 上下句. */
    public static int lyricIndexForLine(String[] lines,
                                        String currentLine) {
        if (lines == null || currentLine == null) return -1;
        String nc = normEcho(stripLyricStamps(currentLine.trim()));
        if (nc.isEmpty()) return -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i] == null) continue;
            String nl = normEcho(lines[i]);
            if (nl.equals(nc)) return i;
        }
        for (int i = 0; i < lines.length; i++) {
            if (lines[i] == null) continue;
            String nl = normEcho(lines[i]);
            if (nl.length() >= 4 && nc.length() >= 4
                    && (nl.contains(nc) || nc.contains(nl)))
                return i;
        }
        return -1;
    }

    // ---------- v2.15 glowing wave line (state-driven) ----------
    /** Beat pulse 0..1 at time tSec: a soft ~1.9 Hz thump so the
     *  line visibly breathes with the music while playing. This
     *  is a playback-state animation, not audio sampling. */
    public static float waveBeat(float tSec) {
        double s = 0.5 + 0.5 * Math.sin(tSec * 2.0 * Math.PI * 1.9);
        return (float) (s * s * s);
    }

    /** Vertical offset -1..1 of the wave LINE at x01 (0..1 across
     *  the strip) and time tSec, scaled by the amplitude envelope:
     *  layered travelling sines, beat-modulated, tapered to a
     *  near-straight line at both ends and when paused (amp 0). */
    public static float waveLineOffset(float x01, float tSec,
                                       float amp) {
        if (amp <= 0f) return 0f;
        float x = x01 < 0f ? 0f : x01 > 1f ? 1f : x01;
        double taper = Math.pow(Math.sin(Math.PI * x), 0.65);
        // v2.29: gentler global beat — the per-band gains below
        // carry the rhythm so segments don't jump together
        double beat = 0.55 + 0.45 * waveBeat(tSec);
        double v = 0.55 * Math.sin(x * 9.4 - tSec * 4.6)
                + 0.30 * Math.sin(x * 17.3 + tSec * 7.1)
                + 0.18 * Math.sin(x * 29.0 - tSec * 11.3)
                + 0.22 * Math.sin(x * 4.2 - tSec * 2.3);
        double o = v * taper * beat * amp
                * bandGain(x, tSec, amp); // v2.29 分频跳
        return (float) (o < -1 ? -1 : o > 1 ? 1 : o);
    }

    // ---------- v2.22 perimeter wave (music page edges) ----------
    /** Wave offset -1..1 at perimeter parameter t01 (0..1 around
     *  the whole rectangle). Integer cycle counts make the wave
     *  continuous across the wrap and around every corner — the
     *  four edges read as ONE travelling ripple, not four lines.
     *  Beat-modulated like the bottom line; amp 0 (paused) rests
     *  flat. Playback-state animation only, no audio sampling. */
    public static float perimeterWaveOffset(float t01, float tSec,
                                            float amp) {
        if (amp <= 0f) return 0f;
        double t = t01 - Math.floor(t01);
        double beat = 0.55 + 0.45 * waveBeat(tSec);
        double v = 0.52 * Math.sin(2 * Math.PI * (9 * t) - tSec * 4.6)
                + 0.28 * Math.sin(2 * Math.PI * (17 * t) + tSec * 7.1)
                + 0.16 * Math.sin(2 * Math.PI * (29 * t) - tSec * 11.3)
                + 0.20 * Math.sin(2 * Math.PI * (4 * t) - tSec * 2.3);
        // v2.29 分频跳 around the perimeter (cyclic bands)
        double o = v * beat * amp
                * bandGainCyclic((float) t, tSec, amp);
        return (float) (o < -1 ? -1 : o > 1 ? 1 : o);
    }

    /**
     * Point on the wave path around a ROUNDED rectangle (v2.23:
     * corners are smooth quarter arcs, never right-angle folds).
     * t01 walks clockwise starting at the top edge's left end;
     * the point is displaced along the inward normal (radial on
     * corner arcs) by perimeterWaveOffset * ampPx. Continuous
     * everywhere including the wrap. Returns {x, y} px.
     */
    public static float[] perimeterWavePoint(float t01, float left,
            float top, float right, float bottom, float tSec,
            float amp, float ampPx) {
        float r = Math.min(right - left, bottom - top) * 0.10f;
        return perimeterWavePoint(t01, left, top, right, bottom,
                tSec, amp, ampPx, r);
    }

    /** Base point + inward normal on the rounded-rect perimeter
     *  (no wave displacement): {x, y, nx, ny}. v2.28 hill border
     *  uses it with the rect expanded past the screen edge so the
     *  baseline sits off-screen and only crests enter. */
    public static float[] perimeterBasePoint(float t01, float left,
            float top, float right, float bottom, float cornerR) {
        float wdt = Math.max(2f, right - left);
        float hgt = Math.max(2f, bottom - top);
        float r = Math.max(0f, Math.min(cornerR,
                Math.min(wdt, hgt) / 2f - 1f));
        float straightX = Math.max(0f, wdt - 2f * r);
        float straightY = Math.max(0f, hgt - 2f * r);
        float arc = (float) (Math.PI / 2.0 * r);
        float per = 2f * (straightX + straightY) + 4f * arc;
        double tt = t01 - Math.floor(t01);
        float d = (float) (tt * per);
        float x, y, nx, ny; // base point + inward normal
        if (d < straightX) {                 // top edge L->R
            x = left + r + d; y = top; nx = 0f; ny = 1f;
        } else if ((d -= straightX) < arc) { // top-right arc
            double a = -Math.PI / 2 + (r > 0 ? d / r : 0);
            x = right - r + r * (float) Math.cos(a);
            y = top + r + r * (float) Math.sin(a);
            nx = -(float) Math.cos(a); ny = -(float) Math.sin(a);
        } else if ((d -= arc) < straightY) { // right edge T->B
            x = right; y = top + r + d; nx = -1f; ny = 0f;
        } else if ((d -= straightY) < arc) { // bottom-right arc
            double a = r > 0 ? d / r : 0;
            x = right - r + r * (float) Math.cos(a);
            y = bottom - r + r * (float) Math.sin(a);
            nx = -(float) Math.cos(a); ny = -(float) Math.sin(a);
        } else if ((d -= arc) < straightX) { // bottom edge R->L
            x = right - r - d; y = bottom; nx = 0f; ny = -1f;
        } else if ((d -= straightX) < arc) { // bottom-left arc
            double a = Math.PI / 2 + (r > 0 ? d / r : 0);
            x = left + r + r * (float) Math.cos(a);
            y = bottom - r + r * (float) Math.sin(a);
            nx = -(float) Math.cos(a); ny = -(float) Math.sin(a);
        } else if ((d -= arc) < straightY) { // left edge B->T
            x = left; y = bottom - r - d; nx = 1f; ny = 0f;
        } else {                             // top-left arc
            d -= straightY;
            double a = Math.PI + (r > 0 ? d / r : 0);
            x = left + r + r * (float) Math.cos(a);
            y = top + r + r * (float) Math.sin(a);
            nx = -(float) Math.cos(a); ny = -(float) Math.sin(a);
        }
        return new float[]{x, y, nx, ny};
    }

    public static float[] perimeterWavePoint(float t01, float left,
            float top, float right, float bottom, float tSec,
            float amp, float ampPx, float cornerR) {
        float[] b = perimeterBasePoint(t01, left, top, right,
                bottom, cornerR);
        double tt = t01 - Math.floor(t01);
        float off = perimeterWaveOffset((float) tt, tSec, amp) * ampPx;
        return new float[]{b[0] + b[2] * off, b[1] + b[3] * off};
    }

    // ---------- layered ocean waves （海浪一层一层） ----------
    /** v2.28: FOUR filled translucent layers stacked from the
     *  edge inward (the video's 一层层 mound stack), clearly
     *  distinct from the single-line hill border. */
    public static final int WAVE_LAYERS = 4;

    /**
     * Layer parameters for the ocean-wave stack: layer 0 is the
     * outermost crest line; inner layers sit further in with
     * SHRINKING gaps (inset steps 0 / 1.00 / 1.62 — outer gap
     * wide, inner gap narrow, 外疏内密）, lag in phase (crests
     * roll inward like surf), and fade in amplitude, alpha,
     * colour (see waveLayerColor) and core width. Returns
     * {insetSteps, ampScale, alphaScale, phaseLagSec, widthScale}
     * where insetSteps multiplies the view's layer spacing.
     */
    private static final float[] WAVE_INSETS = {0f, 1.00f, 1.62f, 2.08f};
    public static float[] waveLayerParams(int layer) {
        int l = layer < 0 ? 0 : Math.min(layer, WAVE_LAYERS - 1);
        return new float[]{
                WAVE_INSETS[l],                 // shrinking gaps
                1f - 0.16f * l,                 // amplitude decay
                (float) Math.pow(0.62, l),      // alpha: paler inward
                0.18f * l,                      // phase lag (rolls in)
                1f - 0.15f * l};                // core width decay
    }

    /** Layer colour: each inner layer blends further toward
     *  white/pale （颜色越来越淡） on top of its alpha decay.
     *  Returns opaque ARGB; the view applies alpha. */
    public static int waveLayerColor(int baseArgb, int layer) {
        int l = layer < 0 ? 0 : Math.min(layer, WAVE_LAYERS - 1);
        float pale = 0.22f * l; // paler toward white per layer
        int r = (baseArgb >> 16) & 0xFF;
        int g = (baseArgb >> 8) & 0xFF;
        int b = baseArgb & 0xFF;
        r += (int) ((255 - r) * pale);
        g += (int) ((255 - g) * pale);
        b += (int) ((255 - b) * pale);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Fill alpha of one ocean layer's translucent band (v2.28):
     *  stacked bands accumulate toward the edge, each inner
     *  layer fainter — the video's layered-mound look. */
    public static float oceanFillAlpha(int layer) {
        int l = layer < 0 ? 0 : Math.min(layer, WAVE_LAYERS - 1);
        return new float[]{0.38f, 0.30f, 0.23f, 0.16f}[l]; // v2.35 fuller, still translucent
    }

    /** Gradient alpha along one wave line (v2.23): brightness
     *  flows around the perimeter / across the bottom line —
     *  two soft swells per lap, phase-lagged per layer, scaled
     *  by the layer's alpha decay. Range within (0, 1]. */
    public static float waveGradientAlpha(int layer, float t01,
                                          float tSec) {
        float base = waveLayerParams(layer)[2];
        double t = t01 - Math.floor(t01);
        double swell = 0.72 + 0.28 * Math.sin(
                2 * Math.PI * (2 * t) - tSec * 1.7
                        - layer * 0.9);
        return (float) (base * swell);
    }

    /** Perimeter point for one ocean layer: same continuous
     *  perimeter walk, time shifted by the layer's phase lag so
     *  the stack reads as waves surging inward in sequence. */
    public static float[] perimeterWavePointLayer(float t01, float left,
            float top, float right, float bottom, float tSec,
            float amp, float ampPx, int layer) {
        float lag = waveLayerParams(layer)[3];
        return perimeterWavePoint(t01, left, top, right, bottom,
                tSec - lag, amp, ampPx);
    }

    /** Bottom-edge ocean layer offset: wave line with the layer's
     *  phase lag, so bottom layers also roll in sequence. */
    public static float waveLineOffsetLayer(float x01, float tSec,
                                            float amp, int layer) {
        float lag = waveLayerParams(layer)[3];
        return waveLineOffset(x01, tSec - lag, amp);
    }

    // ---------- v2.26 music effect switches (pure) ----------
    // v2.26: bead-ring effect removed per user; ids compacted.
    // Stored ids stay stable: old beads 2/3 migrate to ocean
    // in Prefs; FX_OFF keeps its v2.25 id 4.
    public static final int FX_OCEAN = 0, FX_HILL = 1,
            FX_SONIC = 2, FX_OFF = 4; // v2.39 sonic = 3rd border fx
    public static final int PROG_HILL = 0, PROG_STRAIGHT = 1;

    /** v2.26 音波灵敏度 slider 0..100 (default 75, lively) ->
     *  amplitude/motion scale for edge waves + hill progress. */
    public static float waveSensScale(int sens) {
        int v = sens < 0 ? 0 : Math.min(sens, 100);
        return 0.35f + v / 100f * 1.65f; // 0->0.35 75->1.59 100->2
    }

    // ---------- v2.25 wave-hill progress + border ----------
    /** v2.28 edge-border insets (view units s): HILL baseline
     *  sits just OUTSIDE the screen edge (negative inset — user:
     *  边界正好在屏幕外）, only the crests探进屏内； OCEAN
     *  outermost crest starts just inside, layers stack inward.
     *  v2.29: the hill border is no longer a single line — it
     *  uses the SAME layered filled mounds as the hill progress
     *  bar (hillLayerParams): tallest/faintest behind,
     *  shorter/stronger in front. v2.35: baseline ON the
     *  screen edge (was 14s off-screen: median crest never
     *  entered the screen, 显示不全） + height floor + fuller
     *  alpha; drawn over content, translucent, band thinner
     *  than the content inset so nothing is covered. Ocean stays distinct: filled bands inset from
     *  the edge, crests rolling inward, paler inward. */
    public static final float HILL_EDGE_INSET_S = 0f; // v2.35 baseline ON the edge
    // v2.30: ocean crest starts almost ON the edge and both
    // borders use a tight corner radius so the wave reaches
    // into the four screen corners with no empty gap
    // (v2.29 cornerR ~70s left the corners bare).
    public static final float OCEAN_EDGE_INSET_S = 2f;
    public static final float HILL_CORNER_R_S = 30f;
    public static final float OCEAN_CORNER_R_S = 30f;
    /** Extra alpha multiplier for the bottom hill strip so
     *  the bottom edge reads as strong as the other three. */
    public static final float HILL_BOTTOM_BOOST = 1.15f; // v2.35 base already visible

    /** v2.30 hill band thickness cap: scaled by sensitivity
     *  but never more than 8.5% of screen height, so the
     *  layered mounds hug the edge without covering content
     *  on any screen size （贴边但不挡）. */
    public static float hillBandMaxPx(float h, float s,
                                      float sensScale) {
        return Math.min((20f + 11f * sensScale) * s, h * 0.085f); // v2.35 full band
    }

    /** v2.30 corner taper 0.30..1: wave height thins toward
     *  the four corners so corners stay贴边 but do not pile
     *  up over corner content (close button, titles). */
    public static float cornerTaper(float x, float y,
                                    float w, float h) {
        float d = Math.min(
                Math.min((float) Math.hypot(x, y),
                        (float) Math.hypot(w - x, y)),
                Math.min((float) Math.hypot(x, h - y),
                        (float) Math.hypot(w - x, h - y)));
        float t = d / Math.max(1f, 0.22f * Math.min(w, h));
        t = t < 0f ? 0f : t > 1f ? 1f : t;
        t = t * t * (3f - 2f * t);
        return 0.62f + 0.38f * t; // v2.35 corners stay visible
    }

    /** v2.29 layered hill mounds, shared by progress + border. */
    public static final int HILL_LAYERS = 4;

    /** Layer parameters {heightScale, fillAlphaFar,
     *  fillAlphaNear, phaseLagSec}: layer 0 tallest/faintest,
     *  front layers shorter but stronger, phase-lagged so the
     *  mounds undulate through each other. Progress uses
     *  far=unplayed / near=played alpha; the border uses
     *  hillBorderFillAlpha. */
    public static float[] hillLayerParams(int layer) {
        int l = layer < 0 ? 0 : Math.min(layer, HILL_LAYERS - 1);
        return new float[][]{
                {1.00f, 0.08f, 0.32f, 0.00f},
                {0.78f, 0.12f, 0.42f, 0.28f},
                {0.56f, 0.17f, 0.54f, 0.56f},
                {0.36f, 0.23f, 0.66f, 0.84f}}[l].clone();
    }

    /** Border fill alpha per hill layer: stacked same-baseline
     *  mounds accumulate toward the edge, front layer strongest
     *  (unlike ocean, whose bands fade inward). */
    public static float hillBorderFillAlpha(int layer) {
        int l = layer < 0 ? 0 : Math.min(layer, HILL_LAYERS - 1);
        return new float[]{0.26f, 0.30f, 0.34f, 0.40f}[l]; // v2.35 visible again
    }

    /**
     * Hill height 0..1 at x01 along the progress bar (video
     * reference: a thin line with soft filled hill bumps above
     * it). v2.27: the WHOLE bar undulates evenly (layered
     * travelling waves, scaled by 音波灵敏度) with NO linkage
     * to the playhead at all (frac ignored) — v2.25/2.26 made
     * the biggest bump ride the playhead and slam into the top
     * as a flat line; amplitude is soft-capped below the top.
     * Paused (amp 0) rests low and calm.
     * Playback-state animation only.
     */
    public static float hillHeight(float x01, float frac,
                                   float tSec, float amp) {
        return hillHeight(x01, frac, tSec, amp, 1.59f);
    }

    public static float hillHeight(float x01, float frac,
                                   float tSec, float amp,
                                   float sensScale) {
        float x = x01 < 0f ? 0f : x01 > 1f ? 1f : x01;
        float f = frac < 0f ? 0f : frac > 1f ? 1f : frac;
        float a01 = Math.max(0f, Math.min(1f, amp));
        double sens = Math.max(0.2, Math.min(2.2, sensScale));
        double a = 0.22 + 0.78 * a01;
        double beat = 0.72 + 0.28 * waveBeat(tSec);
        // even undulation across the whole bar: three travelling
        // wave trains, none of them tied to the playhead
        double h = 0.30
                + 0.34 * Math.pow(0.5 + 0.5 * Math.sin(
                        2 * Math.PI * 6 * x - tSec * 1.9), 1.6)
                + 0.24 * Math.pow(0.5 + 0.5 * Math.sin(
                        2 * Math.PI * 11 * x + tSec * 2.7 + 1.7), 2.0)
                + 0.12 * (0.5 + 0.5 * Math.sin(
                        2 * Math.PI * 17 * x - tSec * 3.6));
        // no playhead linkage: frac deliberately unused (f kept
        // for API compatibility with the border variant)
        // v2.29 分频跳： progress hills rise/fall per band
        double v = h * a * beat * (0.70 + 0.13 * sens)
                * bandGain(x, tSec, a01);
        // soft cap: crests round off well below the top instead
        // of clipping flat against it
        v = 0.88 * (1.0 - Math.exp(-v / 0.88));
        return (float) (v < 0 ? 0 : v > 0.88 ? 0.88 : v);
    }


    /** v2.35 border-mound height floor: raw 0..1 undulation
     *  mapped to 0.36..1 so every point of the ring stands
     *  visibly inside the edge, crests still rise above. */
    public static float hillBorderHeight01(float raw) {
        float r = raw < 0f ? 0f : raw > 1f ? 1f : raw;
        return 0.36f + 0.64f * r;
    }

    /** Perimeter hill offset 0..1 (border effect, four edges or
     *  bottom): same hill language wrapped around the rounded
     *  rect — integer cycles keep corners continuous, hills
     *  bulge inward from the edge line. */
    public static float perimeterHillHeight(float t01, float tSec,
                                            float amp) {
        double t = t01 - Math.floor(t01);
        float amp01 = Math.max(0f, Math.min(1f, amp));
        double a = 0.18 + 0.82 * amp01;
        double beat = 0.75 + 0.25 * waveBeat(tSec);
        double h = 0.62 * Math.pow(0.5 + 0.5 * Math.sin(
                        2 * Math.PI * (11 * t) - tSec * 1.1), 2.2)
                + 0.38 * Math.pow(0.5 + 0.5 * Math.sin(
                        2 * Math.PI * (19 * t) + tSec * 1.7 + 1.3), 2.6);
        // v2.29 分频跳 around the border (cyclic bands)
        double v = h * a * beat
                * bandGainCyclic((float) t, tSec, amp01);
        // v2.35 floor: the mound ring is ALWAYS on screen —
        // v2.34's off-screen baseline + no floor left the
        // median crest ~17px off-screen, only rare peaks
        // showed （显示不全）. Paused rests at the floor.
        v = hillBorderHeight01((float) v);
        return (float) (v < 0 ? 0 : v > 1 ? 1 : v);
    }

    // ---------- v2.29 full music page title layout ----------
    /** Geometry of the full music page left column, shared by
     *  MusicFullView and the desktop tests: {pad, leftW, artCx,
     *  rx, titleMaxW} in px for view width w and unit s.
     *  titleMaxW caps the centred title/artist width so a long
     *  song name ellipsizes instead of running under the
     *  volume- button, whose left edge sits at rx (v2.28
     *  screenshot: "I don't wanna see u anymore（降调版）"
     *  covered the − button). Left side keeps a 24s margin
     *  clear of the edge waves; right side keeps 10s clear of
     *  the volume button. */
    public static float[] fullMusicLayout(float w, float s) {
        float pad = 50f * s;
        float leftW = w * 0.42f;
        float artCx = pad + leftW / 2f - 6f * s;
        float rx = w * 0.46f;
        float half = Math.min(artCx - 24f * s, rx - 10f * s - artCx);
        float titleMaxW = Math.max(0f, 2f * half);
        return new float[]{pad, leftW, artCx, rx, titleMaxW};
    }

    /** v2.68 music control-row geometry (heart removed at
     *  user request, back to the pre-v2.61 five buttons):
     *  音量- / 上一首 / 播放 / 下一首 / 音量+, symmetric —
     *  play at centre, vol- at left edge, vol+ at right
     *  edge, buttons shrink by one common factor k only as
     *  much as the narrower side needs. Returns
     *  {volDnCx, prevCx, playCx, nextCx, volUpCx, playR,
     *  sideR, smallR, k} px — radii are [5]=play, [6]=prev/
     *  next, [7]=volume, k=[8] (v2.68 views read [5] for
     *  all + [9]: buttons enlarged, mini card crashed).
     *  Invariants: every button inside [left,right], edge
     *  gaps >= 10*k*s. */
    public static float[] musicControlLayout(float left,
            float right, float centreCx, float s,
            float playR0, float sideR0, float smallR0,
            float transportGap0) {
        float unit = Math.max(0.2f, s);
        float lo = Math.min(left, right), hi = Math.max(left, right);
        float cx = Math.max(lo, Math.min(hi, centreCx));
        float minGap = 10f;
        float extent = playR0 + transportGap0 + 2f * sideR0
                + minGap + 2f * smallR0;
        float k = Math.min(1f, Math.min(
                (hi - cx) / (extent * unit),
                (cx - lo) / (extent * unit)));
        if (!(k > 0.2f)) k = 0.2f;
        float playR = playR0 * unit * k;
        float sideR = sideR0 * unit * k;
        float smallR = smallR0 * unit * k;
        float gap = transportGap0 * unit * k;
        float prevCx = cx - gap - sideR - playR;
        float nextCx = cx + gap + sideR + playR;
        float volDnCx = lo + smallR;
        float volUpCx = hi - smallR;
        return new float[]{volDnCx, prevCx, cx, nextCx,
                volUpCx, playR, sideR, smallR, k};
    }

    /** Title/artist max width on the full music page (px). */
    public static float fullTitleMaxWidth(float w, float s) {
        return fullMusicLayout(w, s)[4];
    }

    /** v2.53: tallest the wave-hill progress crest can rise
     *  above its baseline, in design units (multiply by s):
     *  hillHeight caps at 0.88 and MusicFx scales it by
     *  (20 + 11 * sensScale). Lyrics must stay clear of this,
     *  not just of the baseline — v2.52 let the last scrolling
     *  line sit right on the bar (user screenshot). */
    public static float hillProgressCrestMax(float sensScale) {
        float sens = sensScale < 0.35f ? 0.35f
                : Math.min(sensScale, 2.0f);
        return 0.88f * (20f + 11f * sens);
    }

    /** v2.53: lowest y (px) lyric glyphs may reach on the full
     *  music page: above the progress crest (hill style) or
     *  above the plain bar, with a small gap either way. */
    public static float fullLyricBottomY(float progY, float s,
                                         float sensScale,
                                         boolean hillStyle) {
        float clear = hillStyle
                ? hillProgressCrestMax(sensScale) + 4f : 16f;
        return progY - clear * s;
    }

    /** v2.53: fade factor 0..1 for a scrolling lyric line whose
     *  glyph bottom is glyphBottomY, approaching the lyric
     *  area bottom: full at the boundary, fading out over the
     *  next half line-height (descender tips only — the line
     *  body stays above the crest), so the incoming line
     *  rises clear of the progress bar instead of landing on
     *  it at full strength mid-scroll. */
    public static float lyricBottomFade(float glyphBottomY,
                                        float lyricBottomY,
                                        float lineH) {
        if (lineH <= 0f) return glyphBottomY <= lyricBottomY
                ? 1f : 0f;
        float f = (lyricBottomY - glyphBottomY) / (0.5f * lineH)
                + 1f;
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    // ---------- v2.15 album-art dominant colour ----------
    public static final int WAVE_FALLBACK = 0xFF22E6A8;

    /**
     * Dominant colour of sampled album-art pixels (ARGB), for the
     * wave glow: hue-bucketed by saturation/value weight so a
     * vivid cover colour wins over grey/black/white areas, then
     * brightened so the glow stays visible on a dark page.
     * Falls back to teal when nothing usable is sampled.
     */
    public static int dominantColor(int[] argbPixels) {
        int c = dominantColorOrNull(argbPixels);
        return c != 0 ? c : WAVE_FALLBACK;
    }

    /** v2.32: like dominantColor but returns 0 when nothing
     *  usable is sampled, so callers can KEEP the previous
     *  track's colour instead of jumping to fallback grey/teal
     *  whenever sampling momentarily fails. */
    // v2.36 sample kinds (logged, no image content)
    public static final int SAMPLE_FAIL = 0, SAMPLE_VIVID = 1,
            SAMPLE_LOWSAT = 2, SAMPLE_MONO_COOL = 3,
            SAMPLE_MONO_WARM = 4, SAMPLE_MONO_NEUTRAL = 5;
    public static String sampleKindName(int k) {
        switch (k) {
            case SAMPLE_VIVID: return "鲜艳主色";
            case SAMPLE_LOWSAT: return "低饱和倾向色";
            case SAMPLE_MONO_COOL: return "黑白封面冷银色";
            case SAMPLE_MONO_WARM: return "黑白封面暖灰色";
            case SAMPLE_MONO_NEUTRAL: return "黑白封面月光银";
            default: return "采样失败";
        }
    }
    /** v2.36: {color, kind}. Black/white/low-saturation covers
     *  still yield a sensible tint (channel bias / luminance)
     *  instead of failing to the green fallback. */
    public static int[] sampleColorDetailed(int[] px) {
        int c = dominantColorOrNull(px);
        if (c != 0) return new int[]{c, lastSampleKind};
        return new int[]{0, SAMPLE_FAIL};
    }
    private static int lastSampleKind = SAMPLE_FAIL;

    public static int dominantColorOrNull(int[] argbPixels) {
        lastSampleKind = SAMPLE_FAIL;
        if (argbPixels == null || argbPixels.length == 0)
            return 0;
        final int bins = 24;
        double[] weight = new double[bins];
        double[] sumR = new double[bins], sumG = new double[bins],
                sumB = new double[bins];
        double greyW = 0, greyR = 0, greyG = 0, greyB = 0;
        long nAll = 0, nDark = 0; double biasSum = 0; long biasN = 0;
        for (int px : argbPixels) {
            int a = (px >>> 24) & 0xFF;
            if (a < 128) continue;
            int r = (px >> 16) & 0xFF, g = (px >> 8) & 0xFF,
                    b = px & 0xFF;
            int mx = Math.max(r, Math.max(g, b));
            int mn = Math.min(r, Math.min(g, b));
            nAll++; if (mx < 60) nDark++;
            if (mx >= 40 && mx <= 240) { biasSum += (b - r); biasN++; }
            if (mx < 18) continue;               // near-black (v2.32: dark covers still sample)
            double sat = mx == 0 ? 0 : (mx - mn) / (double) mx;
            double val = mx / 255.0;
            if (sat < 0.22) {                    // grey/white area
                double w = val * 0.25;
                greyW += w; greyR += r * w; greyG += g * w;
                greyB += b * w;
                continue;
            }
            double hue;
            if (mx == r) hue = ((g - b) / (double) (mx - mn)) % 6;
            else if (mx == g) hue = (b - r) / (double) (mx - mn) + 2;
            else hue = (r - g) / (double) (mx - mn) + 4;
            hue *= 60;
            if (hue < 0) hue += 360;
            int bin = (int) (hue / 360.0 * bins) % bins;
            double w = sat * sat * (0.35 + 0.65 * val);
            weight[bin] += w;
            sumR[bin] += r * w; sumG[bin] += g * w; sumB[bin] += b * w;
        }
        int best = -1;
        double bestW = 0;
        for (int i = 0; i < bins; i++)
            if (weight[i] > bestW) { bestW = weight[i]; best = i; }
        double r, g, b;
        if (best >= 0 && bestW > greyW * 0.22) { // v2.32: small vivid logo on white cover wins
            lastSampleKind = SAMPLE_VIVID;
            r = sumR[best] / bestW; g = sumG[best] / bestW;
            b = sumB[best] / bestW;
        } else if (greyW > 0) {
            r = greyR / greyW; g = greyG / greyW; b = greyB / greyW;
            int mx = (int) Math.max(r, Math.max(g, b));
            int mn = (int) Math.min(r, Math.min(g, b));
            if (mx - mn >= 12) {
                // v2.36 low-saturation tint: amplify the bias
                lastSampleKind = SAMPLE_LOWSAT;
                double avg0 = (r + g + b) / 3.0;
                r = avg0 + (r - avg0) * 2.4;
                g = avg0 + (g - avg0) * 2.4;
                b = avg0 + (b - avg0) * 2.4;
            } else {
                // v2.36 black/white cover: derive from luminance
                // + cool/warm channel bias, never green fallback
                double bias = biasN > 0 ? biasSum / biasN : 0;
                boolean dark = nAll > 0 && nDark * 2 > nAll;
                int mono;
                if (bias > 4) { mono = 0xFFAFCBDE; lastSampleKind = SAMPLE_MONO_COOL; }
                else if (bias < -4) { mono = 0xFFE3C9A8; lastSampleKind = SAMPLE_MONO_WARM; }
                else if (dark) { mono = 0xFFB9C9D6; lastSampleKind = SAMPLE_MONO_NEUTRAL; }
                else { mono = 0xFFD8CFC0; lastSampleKind = SAMPLE_MONO_WARM; }
                return mono;
            }
        } else {
            return 0;
        }
        // boost saturation a little, then brighten for visibility
        double avg = (r + g + b) / 3.0;
        r = avg + (r - avg) * 1.35;
        g = avg + (g - avg) * 1.35;
        b = avg + (b - avg) * 1.35;
        double mx = Math.max(r, Math.max(g, b));
        if (mx < 205 && mx > 0) {
            double k = 205 / mx;
            r *= k; g *= k; b *= k;
        }
        return 0xFF000000 | (clamp255(r) << 16)
                | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(double v) {
        int i = (int) Math.round(v);
        return i < 0 ? 0 : i > 255 ? 255 : i;
    }

    /** v2.36 lyric colour bound to the sampled wave colour,
     *  lifted toward white so it stays readable on dark. */
    public static int lyricColor(int waveColor) {
        int r = (waveColor >> 16) & 0xFF, g = (waveColor >> 8) & 0xFF,
                b = waveColor & 0xFF;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        float t = lum >= 170 ? 0.12f : lum >= 120 ? 0.30f : 0.48f;
        return lightenColor(waveColor, t);
    }

    /** Smooth colour transition when the track/art changes. */
    public static int lerpColor(int from, int to, float t) {
        float k = t < 0f ? 0f : t > 1f ? 1f : t;
        int a = 0xFF;
        int r = Math.round(((from >> 16) & 0xFF)
                + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * k);
        int g = Math.round(((from >> 8) & 0xFF)
                + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * k);
        int b = Math.round((from & 0xFF)
                + ((to & 0xFF) - (from & 0xFF)) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }


    /** v2.45 multi-colour glow palette (user: 颜色只有一种、
     *  没有渐变、颜色太重): five colours derived from the
     *  sampled album colour — hue neighbours either side,
     *  saturation pulled down and value lifted so the glow
     *  is translucent, never one heavy solid block. Mono
     *  covers vary by lightness instead. Pure HSV maths. */
    public static int[] glowPalette(int color) {
        float[] hsv = rgbToHsv(color);
        float[] dh = {-36f, -17f, 0f, 19f, 38f};
        float[] ks = {0.42f, 0.58f, 0.70f, 0.58f, 0.42f};
        float[] kv = {0.92f, 1.0f, 1.06f, 1.0f, 0.92f};
        int[] out = new int[5];
        for (int i = 0; i < 5; i++) {
            float sat = Math.min(0.62f, hsv[1] * ks[i]);
            float val = Math.min(1f,
                    Math.max(0.45f, hsv[2] * kv[i] + 0.08f));
            out[i] = hsvToRgb(hsv[0] + dh[i], sat, val);
        }
        return out;
    }
    /** Position 0..5 along the palette for a perimeter
     *  point, drifting slowly with the glow clock so colours
     *  flow around the screen instead of sitting static. */
    public static float glowPalettePos(float t01, float tSec) {
        double x = Float.isNaN(t01) || Float.isInfinite(t01)
                ? 0.0 : t01 - Math.floor(t01);
        double t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0.0 : tSec;
        double pos = x * 5.0 + t * 0.11;
        pos -= Math.floor(pos / 5.0) * 5.0;
        return (float) pos;
    }
    /** Palette colour at a fractional position, smoothly
     *  interpolated (cyclic) — gradient, not banding. */
    public static int glowPaletteAt(int[] palette, float pos) {
        if (palette == null || palette.length == 0)
            return 0xFF808080;
        int n = palette.length;
        double pp = Float.isNaN(pos) || Float.isInfinite(pos)
                ? 0.0 : pos - Math.floor(pos / n) * n;
        int i = (int) Math.floor(pp) % n;
        float f = (float) (pp - Math.floor(pp));
        float sm = f * f * (3f - 2f * f); // smoothstep
        return lerpColor(palette[i], palette[(i + 1) % n], sm);
    }
    /** v2.46 光晕律动独立光团 (user: 一个个光晕、会动、
     *  不是连在一块，相遇时像两个手电照的光重叠一样连
     *  在一块): discrete flashlight blobs around the edge,
     *  each driven by its frequency segment; neighbours
     *  only fuse (additive overlap) when both are up. */
    public static final int GLOW_BLOB_COUNT = 14;
    /** Blob centre position 0..1 around perimeter: base slot
     *  plus slow silky drift so blobs move （会动）, never
     *  crossing into the next slot. */
    public static float glowBlobT(int i, float tSec) {
        double t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0.0 : tSec;
        int idx = ((i % GLOW_BLOB_COUNT) + GLOW_BLOB_COUNT)
                % GLOW_BLOB_COUNT;
        double base = (idx + 0.5) / (double) GLOW_BLOB_COUNT;
        double drift = 0.014 * Math.sin(t * 0.55 + idx * 2.39)
                + 0.006 * Math.sin(t * 1.13 + idx * 5.1);
        double v = base + drift;
        return (float) (v - Math.floor(v));
    }
    /** Blob radius as fraction of min(w,h)/2 from segment
     *  gain: resting blob small/independent, risen blob big
     *  enough to meet neighbours and fuse. */
    public static float glowBlobRadius01(float gain) {
        float g = Float.isNaN(gain) ? 0f
                : Math.max(0f, Math.min(1.65f, gain));
        // v2.50 (user red-arc screenshot: 光晕要这么排列，
        // 只露出一部分，跟原子岛那个视频一样): big arcs in
        // a chain along every edge — even a resting arc is
        // wide enough to overlap its neighbours, a risen
        // one overlaps them a lot; centre off-screen so
        // only the cap shows
        // v2.51: resting arc clearly smaller, risen arc
        // much bigger — size itself shows the band
        return 0.30f + 0.68f * (Math.min(g, 1.90f) / 1.90f);
    }
    /** Blob centre pushed outward by this fraction of its
     *  radius (v2.49 user: 每个光晕只露出上面一部分，中心
     *  不漏出来): > 0.5 puts the centre itself off-screen,
     *  only the top cap (< half the disc) shows inside as
     *  an edge arc; inward reach stays in the edge band. */
    public static final float GLOW_BLOB_OUTWARD = 0.68f;
    /** Inward reach (fraction of min(w,h)/2) of a blob. */
    public static float glowBlobReach01(float gain) {
        return glowBlobRadius01(gain)
                * (1f - GLOW_BLOB_OUTWARD);
    }
    /** v2.50 arc-chain layout (user red lines): rows of
     *  big overlapping arcs along all four edges, like the
     *  atom-island video — top/bottom get a row across the
     *  width, left/right a column down the height, spacing
     *  ~0.92*half so neighbouring discs (diameter >=
     *  1.16*half even at rest) always overlap into a
     *  scalloped chain, corners included. Each entry:
     *  {x01, y01, inwardNx, inwardNy, t01} with the base
     *  point ON the edge; the centre is pushed outward
     *  (against the inward normal) off-screen in the
     *  drawing code, so only part of each arc shows. */
    public static float[][] glowArcLayout(float w, float h) {
        // v2.51 (user: 光晕数量可以少点，有几个频就有几个
        // 光晕): exactly GLOW_BANDS arcs, one per frequency
        // band — top row 3, right 1, bottom row 3, left 1,
        // in perimeter order, t01 = its band centre so each
        // arc is driven by exactly one band: band gone ->
        // arc falls and disappears, new band -> arc rises.
        float[][] out = new float[GLOW_BANDS][5];
        float[][] pos = {
            {0.22f, 0f, 0f, 1f}, {0.50f, 0f, 0f, 1f},
            {0.78f, 0f, 0f, 1f}, {1f, 0.50f, -1f, 0f},
            {0.78f, 1f, 0f, -1f}, {0.50f, 1f, 0f, -1f},
            {0.22f, 1f, 0f, -1f}, {0f, 0.50f, 1f, 0f}};
        for (int i = 0; i < GLOW_BANDS; i++) {
            out[i] = new float[]{pos[i][0], pos[i][1],
                    pos[i][2], pos[i][3],
                    (i + 0.5f) / GLOW_BANDS};
        }
        return out;
    }
    /** Neighbour spacing (fraction of half) of the arc
     *  chain on the long edge — always below the resting
     *  diameter, so arcs overlap even when quiet. */
    public static float glowArcSpacing01(float w, float h) {
        float ww = Float.isNaN(w) || w < 2f ? 2f : w;
        float hh = Float.isNaN(h) || h < 2f ? 2f : h;
        float half = Math.min(ww, hh) / 2f;
        int nx = Math.max(2,
                (int) Math.ceil(ww / (0.92f * half)));
        return (ww / nx) / half;
    }
    /** v2.51 arc travel along its edge (fraction of
     *  min(w,h)/2): big slow wander — each arc slides
     *  well over half its spacing back and forth at its
     *  own pace （不会到处移动 root cause: drift was
     *  0.035*half, invisible). Neighbours move out of
     *  step, so the chain visibly rearranges. */
    public static float glowArcDrift01(int i, float tSec) {
        double t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0.0 : tSec;
        return (float) (0.34 * Math.sin(t * 0.62 + i * 2.39)
                + 0.17 * Math.sin(t * 1.27 + i * 5.13 + 0.8));
    }
    /** v2.51 arc bob toward/away from edge: outward
     *  factor wobbles so arcs breathe in and out as
     *  they travel, centre always off-screen. */
    public static float glowArcOutward01(int i, float tSec) {
        double t = Float.isNaN(tSec) || Float.isInfinite(tSec)
                ? 0.0 : tSec;
        return GLOW_BLOB_OUTWARD
                + 0.11f * (float) Math.sin(t * 0.91 + i * 3.71);
    }
    /** Edge-band depth (fraction of min(w,h)/2): glow is
     *  clipped inside this band, buttons/content stay clear. */
    public static final float GLOW_BAND01 = 0.34f;
    /** v2.49 光晕亮度 slider 0..100 default: brighter than
     *  v2.48 out of the box （每个光晕再亮一点）, adjustable
     *  in 设置 → 音乐 when 光晕律动 is selected. */
    public static final int GLOW_BRIGHT_DEFAULT = 65;
    /** Slider 0..100 -> blob brightness multiplier:
     *  0 = 0.35x (dim), 65 (default) = ~1.36x, 100 = 1.90x. */
    public static float glowBrightScale(int slider) {
        int v = slider < 0 ? 0 : Math.min(slider, 100);
        return 0.35f + 1.55f * v / 100f;
    }
    /** Blob peak alpha: resting keeps base light, risen
     *  much brighter; brightScale = 光晕亮度. */
    public static float glowBlobAlpha01(float gain,
            float wash) {
        return glowBlobAlpha01(gain, wash, 1f);
    }
    public static float glowBlobAlpha01(float gain,
            float wash, float brightScale) {
        float g = Float.isNaN(gain) ? 0f
                : Math.max(0f, Math.min(1.90f, gain));
        float w = Float.isNaN(wash) ? 0f
                : Math.max(0f, Math.min(1f, wash));
        float b = Float.isNaN(brightScale)
                || brightScale <= 0f ? 1f
                : Math.min(brightScale, 2.5f);
        // v2.47 底光持续可见 + v2.49 再亮一点
        // v2.51: low floor, steep rise — quiet arcs dim,
        // hot arcs flare (was saturating all alike)
        float v = w * (0.02f + 1.40f * (g / 1.90f)) * b; // band gone -> disappears
        return Math.min(1f, v);
    }
    /** v2.46 镜面反射恢复视频里金色分层镜面：layer count
     *  and per-layer frame scale/alpha — many concentric
     *  frame lines, spacing shrinking inward, fading. */
    public static final int MIRROR_LAYERS = 16;
    public static float mirrorLayerScale(int layer,
            float depth01) {
        int i = Math.max(0, Math.min(MIRROR_LAYERS - 1, layer));
        float d = Float.isNaN(depth01) ? 0.3f
                : Math.max(0.12f, Math.min(0.42f, depth01));
        double u = i / (double) (MIRROR_LAYERS - 1);
        // ease: gaps shrink toward inside like video
        return (float) (1.012 - d * 0.62 * Math.pow(u, 0.78));
    }
    /** Uniform inset fraction (of min(w,h)/2) for mirror
     *  layer: same px inset on all sides like the video,
     *  not aspect-scaled (which crowds left/right). */
    public static float mirrorLayerInset01(int layer,
            float depth01) {
        int i = Math.max(0, Math.min(MIRROR_LAYERS - 1, layer));
        float d = Float.isNaN(depth01) ? 0.3f
                : Math.max(0.12f, Math.min(0.42f, depth01));
        double u = i / (double) (MIRROR_LAYERS - 1);
        return (float) (d * 0.62 * Math.pow(u, 0.78));
    }
    public static float mirrorLayerAlpha01(int layer,
            float amb) {
        int i = Math.max(0, Math.min(MIRROR_LAYERS - 1, layer));
        float a = Float.isNaN(amb) ? 0f
                : Math.max(0f, Math.min(1f, amb));
        double u = i / (double) (MIRROR_LAYERS - 1);
        float v = (0.16f + 0.55f * a)
                * (float) Math.pow(1.0 - u, 0.65);
        return Math.min(0.72f, v);
    }
    /** Soften a colour for border/drum lines: desaturate +
     *  lighten so lines sit in the glow, not on top of it. */
    public static int softenColor(int color) {
        float[] hsv = rgbToHsv(color);
        return hsvToRgb(hsv[0], Math.min(0.55f, hsv[1] * 0.62f),
                Math.min(1f, Math.max(0.55f, hsv[2] + 0.10f)));
    }
    static float[] rgbToHsv(int color) {
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        float mx = Math.max(r, Math.max(g, b));
        float mn = Math.min(r, Math.min(g, b));
        float d = mx - mn;
        float hue = 0f;
        if (d > 0.0001f) {
            if (mx == r) hue = 60f * (((g - b) / d) % 6f);
            else if (mx == g) hue = 60f * ((b - r) / d + 2f);
            else hue = 60f * ((r - g) / d + 4f);
        }
        if (hue < 0f) hue += 360f;
        return new float[]{hue, mx <= 0f ? 0f : d / mx, mx};
    }
    static int hsvToRgb(float hue, float sat, float val) {
        float hh = ((hue % 360f) + 360f) % 360f;
        float ss = sat < 0f ? 0f : Math.min(sat, 1f);
        float vv = val < 0f ? 0f : Math.min(val, 1f);
        float c = vv * ss;
        float x = c * (1f - Math.abs((hh / 60f) % 2f - 1f));
        float m = vv - c;
        float r, g, b;
        if (hh < 60f) { r = c; g = x; b = 0f; }
        else if (hh < 120f) { r = x; g = c; b = 0f; }
        else if (hh < 180f) { r = 0f; g = c; b = x; }
        else if (hh < 240f) { r = 0f; g = x; b = c; }
        else if (hh < 300f) { r = x; g = 0f; b = c; }
        else { r = c; g = 0f; b = x; }
        return 0xFF000000 | (clamp255((r + m) * 255) << 16)
                | (clamp255((g + m) * 255) << 8)
                | clamp255((b + m) * 255);
    }

    /** Whiten a colour toward the bright core of the glow line. */
    public static int lightenColor(int color, float t) {
        return lerpColor(color, 0xFFFFFFFF, t);
    }
}
