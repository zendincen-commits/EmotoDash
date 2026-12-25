import com.xiaonongxingchen.emotodash.MapLayoutState;
import com.xiaonongxingchen.emotodash.MusicState;

/** Desktop JVM checks for the v2.11 music mini-page pure logic:
 *  swipe classification, lyric extraction (real text only),
 *  progress extrapolation, and music page state transitions.
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/MapLayoutState.java app/src/main/java/com/xiaonongxingchen/emotodash/MusicState.java tests/MusicStateTest.java
 *  java -cp /tmp/tm MusicStateTest */
public class MusicStateTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }
    static void eq(Object a, Object b, String what) {
        checks++;
        if (a == null ? b != null : !a.equals(b))
            throw new AssertionError(what + ": " + a + " != " + b);
    }

    public static void main(String[] args) {
        float dp = 2.6f; // px per dp on the user's phone class

        // ---- swipe classification ----
        ok(MusicState.classifySwipe(-200, 10, 250, dp)
                == MusicState.SWIPE_LEFT, "decisive left swipe opens");
        ok(MusicState.classifySwipe(200, -10, 250, dp)
                == MusicState.SWIPE_RIGHT, "decisive right swipe closes");
        ok(MusicState.classifySwipe(-100, 5, 250, dp)
                == MusicState.SWIPE_NONE, "too short (<40dp) no swipe");
        ok(MusicState.classifySwipe(-200, 180, 250, dp)
                == MusicState.SWIPE_NONE, "diagonal drag no swipe");
        ok(MusicState.classifySwipe(-20, 300, 250, dp)
                == MusicState.SWIPE_NONE, "vertical drag no swipe");
        ok(MusicState.classifySwipe(-300, 0, 900, dp)
                == MusicState.SWIPE_NONE, "slow drag is not a swipe");
        ok(MusicState.classifySwipe(-120, 5, 250, dp)
                == MusicState.SWIPE_LEFT, "46dp swipe opens (v2.12)");
        ok(MusicState.classifySwipe(-150, 100, 300, dp)
                == MusicState.SWIPE_NONE,
                "just under dominance factor no swipe");
        ok(MusicState.classifySwipe(-170, 100, 300, dp)
                == MusicState.SWIPE_LEFT, "dominant horizontal swipes");
        ok(MusicState.classifySwipe(0, 0, 100, dp)
                == MusicState.SWIPE_NONE, "tap is not a swipe");

        // ---- progress ----
        ok(MusicState.positionAt(60000, 1f, 1000, 11000, 240000)
                == 70000, "position extrapolates while playing");
        ok(MusicState.positionAt(60000, 0f, 1000, 11000, 240000)
                == 60000, "paused position frozen");
        ok(MusicState.positionAt(239000, 1f, 0, 5000, 240000)
                == 240000, "position clamps to duration");
        ok(MusicState.positionAt(-5, 0f, 0, 0, -1) == 0,
                "negative position clamps to 0");
        ok(Math.abs(MusicState.progressFrac(60000, 240000) - 0.25f)
                < 0.001f, "progress fraction");
        ok(MusicState.progressFrac(60000, -1) == -1f,
                "unknown duration -> -1");
        eq(MusicState.fmtTime(65000), "1:05", "fmt m:ss");
        eq(MusicState.fmtTime(3661000), "1:01:01", "fmt h:mm:ss");
        eq(MusicState.fmtTime(-1), "--:--", "fmt unknown");
        eq(MusicState.fmtTime(0), "0:00", "fmt zero");

        // ---- lyric extraction: real text only ----
        eq(MusicState.pickLyric("[00:12.30]风吹过山岗", null, null, null,
                        "山岗", "某歌手"),
                "风吹过山岗", "metadata LRC line, timestamp stripped");
        eq(MusicState.pickLyric("[ti:山岗]\n[ar:某歌手]\n[00:01.00]第一句歌词",
                        null, null, null, "山岗", "某歌手"),
                "第一句歌词", "LRC header tags skipped");
        eq(MusicState.pickLyric(null, "山岗", "风吹过山岗", "某歌手",
                        "山岗", "某歌手"),
                "风吹过山岗", "notification text lyric line");
        eq(MusicState.pickLyric(null, "山岗", "某歌手", null,
                        "山岗", "某歌手"),
                null, "title/artist echo is not a lyric");
        eq(MusicState.pickLyric(null, "山岗 - 某歌手", null, null,
                        "山岗", "某歌手"),
                null, "title-artist combo is not a lyric");
        eq(MusicState.pickLyric(null, "正在播放", "山岗", null,
                        "山岗", "某歌手"),
                null, "banner + title is not a lyric");
        eq(MusicState.pickLyric(null, null, null, null, "山岗", "某歌手"),
                null, "no real text -> no lyric (UI shows 暂无歌词）");
        eq(MusicState.pickLyric("", "  ", null, null, "山岗", "某歌手"),
                null, "blank candidates -> no lyric");
        eq(MusicState.pickLyric(null, "山岗", "1:23", null,
                        "山岗", "某歌手"),
                null, "bare timestamp is not a lyric");
        String longLine = MusicState.cleanLyric(
                "这是一句非常非常长的歌词".repeat(10), "山岗", "某歌手");
        ok(longLine != null && longLine.length() == 60,
                "lyric length capped at 60");

        // ---- music page state transitions ----
        MapLayoutState s = new MapLayoutState();
        ok(s.musicEnabled() && !s.musicOpen(), "music on, closed");
        ok(s.swipeLeftMusic() && s.musicOpen(), "swipe left opens");
        ok(!s.swipeLeftMusic(), "already open no-op");
        ok(s.swipeRightMusic() && !s.musicOpen(), "swipe right closes");
        ok(!s.swipeRightMusic(), "already closed no-op");
        // hidden tier closes and blocks
        s.swipeLeftMusic();
        s.setTier(MapLayoutState.TIER_MINIMAL);
        s.tapBlank(); // -> hidden
        ok(s.isHidden() && !s.musicOpen(), "hidden tier closes music");
        ok(!s.swipeLeftMusic(), "hidden tier blocks music open");
        s.tapBlank(); // -> full
        ok(s.swipeLeftMusic(), "full tier can open music");
        // demo closes music
        s.beginDemo();
        ok(!s.musicOpen(), "demo start closes music");
        s.endDemo();
        // switch off closes + blocks
        s.swipeLeftMusic();
        s.setMusicEnabled(false);
        ok(!s.musicOpen() && !s.swipeLeftMusic(),
                "switch off closes and blocks");
        s.setMusicEnabled(true);
        ok(s.swipeLeftMusic(), "switch back on re-enables");
        // layout/tier untouched by music open/close
        int layout = s.layout(), tier = s.tier();
        s.swipeRightMusic();
        s.swipeLeftMusic();
        ok(s.layout() == layout && s.tier() == tier,
                "music page never changes layout/tier");
        ok(s.closeMusic() && !s.musicOpen(), "force close");
        ok(!s.closeMusic(), "force close when closed no-op");

        // ---- v2.12 follow-finger page drag ----
        ok(!MusicState.isPageDragStart(-20, 2, dp),
                "under 10dp is still a tap/long-press");
        ok(MusicState.isPageDragStart(-40, 10, dp),
                "horizontal travel starts page drag");
        ok(!MusicState.isPageDragStart(-40, 60, dp),
                "vertical-dominant never starts page drag");
        ok(MusicState.isPageDragStart(-300, 0, dp),
                "slow long drag still follows finger (no time cap)");
        ok(Math.abs(MusicState.dragFraction(false, -150, 300) - 0.5f)
                < 0.001f, "opening drag halfway = 0.5");
        ok(MusicState.dragFraction(false, 80, 300) == 0f,
                "dragging right while closed clamps at 0");
        ok(MusicState.dragFraction(true, 300, 300) == 0f,
                "closing drag full travel = 0");
        ok(MusicState.dragFraction(true, -80, 300) == 1f,
                "dragging left while open clamps at 1");
        // release decisions: commit >=40dp, half-open, or flick
        ok(MusicState.dragDecision(false, -120, 600, dp, 0.3f)
                == MusicState.DECIDE_OPEN, "46dp slow drag commits open");
        ok(MusicState.dragDecision(false, -80, 900, dp, 0.2f)
                == MusicState.DECIDE_CLOSE,
                "slow drag under 40dp bounces back closed");
        ok(MusicState.dragDecision(false, -80, 200, dp, 0.2f)
                == MusicState.DECIDE_OPEN, "quick flick commits open");
        ok(MusicState.dragDecision(false, -60, 900, dp, 0.55f)
                == MusicState.DECIDE_OPEN, "past half-open commits");
        ok(MusicState.dragDecision(true, 120, 600, dp, 0.7f)
                == MusicState.DECIDE_CLOSE, "46dp right drag closes");
        ok(MusicState.dragDecision(true, 80, 900, dp, 0.8f)
                == MusicState.DECIDE_OPEN,
                "slow short right drag bounces back open");
        ok(MusicState.dragDecision(true, 80, 200, dp, 0.8f)
                == MusicState.DECIDE_CLOSE, "quick right flick closes");
        // touch ownership: essential zone consumed, map never sees it
        ok(MusicState.consumeZoneTouch(true, false),
                "cabin/disc/arc/music touch consumed by app");
        ok(!MusicState.consumeZoneTouch(true, true),
                "music button press dispatches to music view");
        ok(!MusicState.consumeZoneTouch(false, false),
                "blank map touch goes to the map");
        // secondary modules hidden while music open/dragging/animating
        ok(MusicState.secondaryHiddenForMusic(true, false, 1f),
                "music open hides secondary modules");
        ok(MusicState.secondaryHiddenForMusic(false, true, 0.3f),
                "dragging hides secondary modules");
        ok(MusicState.secondaryHiddenForMusic(false, false, 0.4f),
                "animating out still hides secondary modules");
        ok(!MusicState.secondaryHiddenForMusic(false, false, 0f),
                "music fully closed restores secondary modules");
        // music open hides scatter secondary capsules too
        MapLayoutState ms = new MapLayoutState();
        ms.setTier(MapLayoutState.TIER_FULL);
        ok(ms.secondaryVisible(MapLayoutState.MOD_TIME),
                "full tier capsule visible before music");
        ms.swipeLeftMusic();
        ok(!ms.secondaryVisible(MapLayoutState.MOD_TIME)
                && !ms.secondaryVisible(MapLayoutState.MOD_CHIPS),
                "music open hides secondary capsules/chips");
        ms.swipeRightMusic();
        ok(ms.secondaryVisible(MapLayoutState.MOD_TIME),
                "closing music restores capsules");


        // ---- v2.14 pure swipe-up / full page gestures ----
        float H = 930f;
        ok(MusicState.isSwipeUpOpen(H * 0.8f, -200, 20, H, dp),
                "swipe up from lower area opens pure music");
        ok(!MusicState.isSwipeUpOpen(H * 0.2f, -200, 20, H, dp),
                "swipe up from top does not open");
        ok(!MusicState.isSwipeUpOpen(H * 0.8f, -80, 20, H, dp),
                "short upward move does not open");
        ok(!MusicState.isSwipeUpOpen(H * 0.8f, -200, 200, H, dp),
                "diagonal move does not open");
        ok(!MusicState.isSwipeUpOpen(H * 0.8f, 200, 20, H, dp),
                "swipe down does not open");
        ok(MusicState.isSwipeDownClose(200, 20, dp),
                "swipe down closes full music");
        ok(!MusicState.isSwipeDownClose(-200, 20, dp),
                "swipe up does not close");
        ok(Math.abs(MusicState.fullDragFraction(false, -310, 620)
                - 0.5f) < 0.001f, "full drag fraction follows finger");
        ok(MusicState.fullDragFraction(false, -9999, 620) == 1f,
                "full drag fraction clamps open");
        ok(MusicState.fullDragCommitsOpen(false, 0.4f, -100, dp),
                "drag past 35% commits open");
        ok(!MusicState.fullDragCommitsOpen(false, 0.2f, -100, dp),
                "small drag bounces back closed");
        ok(MusicState.fullDragCommitsOpen(false, 0.1f, -300, dp),
                "decisive swipe commits open");
        ok(!MusicState.fullDragCommitsOpen(true, 0.5f, 100, dp),
                "drag down past 65% commits closed");
        ok(MusicState.fullDragCommitsOpen(true, 0.8f, 60, dp),
                "small drag down bounces back open");

        // ---- v2.14 waveform envelope ----
        float amp = 0f;
        for (int i = 0; i < 60; i++)
            amp = MusicState.waveAmpStep(amp, true, 1f / 60f);
        ok(amp > 0.85f, "wave amp rises while playing");
        for (int i = 0; i < 120; i++)
            amp = MusicState.waveAmpStep(amp, false, 1f / 60f);
        ok(amp < 0.1f, "wave amp decays when paused");
        ok(MusicState.waveBarHeight(10, 72, 1.5f, 0f) <= 0.05f,
                "paused wave is nearly flat");
        boolean varied = false;
        float prev = -1f;
        for (int i = 0; i < 72; i++) {
            float hh = MusicState.waveBarHeight(i, 72, 2.0f, 1f);
            ok(hh >= 0.04f && hh <= 1f, "wave bar height in range");
            if (prev >= 0 && Math.abs(hh - prev) > 0.05f) varied = true;
            prev = hh;
        }
        ok(varied, "wave bars vary across the strip");

        // ---- v2.14 multi-line lyrics (real text only) ----
        String lrc = "[ti:Song]\n[ar:Artist]\n"
                + "[00:01.00]First line here\n"
                + "[00:05.50]Second line here\n"
                + "[01:02.25]Third line here";
        String[] lines = MusicState.parseLyricLines(lrc, "Song", "Artist");
        ok(lines.length == 3, "LRC parses 3 lines");
        eq(lines[0], "First line here", "LRC first line text");
        long[] times = MusicState.parseLyricTimes(lrc, "Song", "Artist");
        ok(times.length == 3 && times[0] == 1000 && times[1] == 5500
                && times[2] == 62250, "LRC stamps parse to ms");
        ok(MusicState.lyricIndexAt(times, 6000) == 1,
                "current lyric index by position");
        ok(MusicState.lyricIndexAt(times, 500) == -1,
                "before first stamp no current line");
        ok(MusicState.parseLyricLines("only one line", "S", "A").length == 0,
                "single line is not full lyrics");
        ok(MusicState.parseLyricLines(null, "S", "A").length == 0,
                "null lyrics parse empty");
        String plain = "Line one of song\nLine two of song\nLine three";
        ok(MusicState.parseLyricLines(plain, "S", "A").length == 3,
                "plain multi-line lyrics parse");
        ok(MusicState.lyricIndexAt(
                MusicState.parseLyricTimes(plain, "S", "A"), 99999) == -1,
                "untimed lyrics have no timed index");


        // ---- v2.15 lyric echo filtering + title/artist resolve ----
        // notification title is the song name, never a lyric
        eq(MusicState.pickLyric(null, "Airplane Mode",
                        "Limbo", null, "Airplane Mode", "Limbo"),
                null, "noti title=song, text=artist -> no lyric");
        eq(MusicState.pickLyric(null, "Airplane Mode",
                        "I'll go straight to airplane mode", null,
                        "Airplane Mode", "Limbo"),
                "I'll go straight to airplane mode",
                "noti text real lyric line picked");
        eq(MusicState.pickLyric(null, "山岗", "山岗", null,
                        "山岗", "某歌手"),
                null, "noti text = song name rejected");
        eq(MusicState.pickLyric(null, "山岗", "山岗 — 某歌手", null,
                        "山岗", "某歌手"),
                null, "noti text = song-artist combo rejected");
        eq(MusicState.pickLyric(null, "山岗", "某歌手 - 山岗", null,
                        "山岗", "某歌手"),
                null, "noti text = artist-song combo rejected");
        eq(MusicState.pickLyric(null, "Airplane Mode",
                        "Airplane Mode — Limbo", null,
                        "Airplane Mode", "Limbo"),
                null, "em-dash combo rejected");
        eq(MusicState.pickLyric("Limbo", "Airplane Mode", null, null,
                        "Airplane Mode", "Limbo", "Airplane Mode"),
                null, "metadata lyric = artist rejected");
        eq(MusicState.pickLyric(null, "山岗", "风吹过山岗的夜晚", null,
                        "山岗", "某歌手"),
                "风吹过山岗的夜晚",
                "lyric containing song name as substring kept");
        // 汽水音乐 shape: lyric in title field, combo in subtitle
        String[] r1 = MusicState.resolveTitleArtist(
                "I'll go straight to airplane mode", null,
                null, null, "Airplane Mode — Limbo", "Airplane Mode");
        eq(r1[0], "Airplane Mode", "combo song wins over lyric title");
        eq(r1[1], "Limbo", "combo artist resolved, no duplicate");
        eq(r1[2], "I'll go straight to airplane mode",
                "title field recovered as lyric candidate");
        // normal shape: plain title/artist untouched
        String[] r2 = MusicState.resolveTitleArtist(
                "山岗", "山岗", "某歌手", null, "某歌手", "山岗");
        eq(r2[0], "山岗", "normal title kept");
        eq(r2[1], "某歌手", "normal artist kept");
        eq(r2[2], null, "normal shape no lyric candidate");
        // artist field carrying the combo de-duplicates
        String[] r3 = MusicState.resolveTitleArtist(
                "Airplane Mode", null, "Airplane Mode — Limbo",
                null, null, null);
        eq(r3[0], "Airplane Mode", "combo in artist: title");
        eq(r3[1], "Limbo", "combo in artist: singer only");
        // display title disagrees, notification names the song
        String[] r4 = MusicState.resolveTitleArtist(
                "current lyric line here", "Real Song", "Singer",
                null, null, "Real Song");
        eq(r4[0], "Real Song", "noti title disambiguates song");
        eq(r4[2], "current lyric line here",
                "other title field is the lyric");

        // ---- v2.15 glowing wave line ----
        ok(MusicState.waveLineOffset(0.5f, 1.0f, 0f) == 0f,
                "paused wave line is straight");
        ok(Math.abs(MusicState.waveLineOffset(0.0f, 1.0f, 1f)) < 0.02f
                && Math.abs(MusicState.waveLineOffset(1.0f, 1.0f, 1f))
                        < 0.02f,
                "wave line tapers to baseline at both ends");
        float maxOff = 0f;
        for (int i = 0; i <= 100; i++) {
            float o = MusicState.waveLineOffset(i / 100f, 1.3f, 1f);
            ok(o >= -1f && o <= 1f, "wave offset in range");
            maxOff = Math.max(maxOff, Math.abs(o));
        }
        ok(maxOff > 0.25f, "playing wave line undulates");
        ok(MusicState.waveBeat(0.13f) > MusicState.waveBeat(0.39f),
                "beat pulse rises and falls");
        float prevO = MusicState.waveLineOffset(0f, 2.0f, 1f);
        for (int i = 1; i <= 200; i++) {
            float o = MusicState.waveLineOffset(i / 200f, 2.0f, 1f);
            ok(Math.abs(o - prevO) < 0.12f, "wave line is smooth");
            prevO = o;
        }

        // ---- v2.15 album dominant colour ----
        int[] pink = new int[64];
        java.util.Arrays.fill(pink, 0xFFF2C9D8);
        int pc = MusicState.dominantColor(pink);
        ok(((pc >> 16) & 0xFF) > ((pc >> 8) & 0xFF)
                && ((pc >> 16) & 0xFF) >= 200,
                "pink cover -> bright pink glow");
        int[] mix = new int[100];
        java.util.Arrays.fill(mix, 0, 70, 0xFF101018);
        java.util.Arrays.fill(mix, 70, 100, 0xFF2060E0);
        int mc = MusicState.dominantColor(mix);
        ok((mc & 0xFF) > ((mc >> 16) & 0xFF),
                "vivid blue wins over dark background");
        int[] grey = new int[16];
        java.util.Arrays.fill(grey, 0xFF808080);
        ok(MusicState.dominantColor(grey) != MusicState.WAVE_FALLBACK,
                "v2.36 grey cover -> mono tint, not green fallback");
        ok(MusicState.dominantColor(null) == MusicState.WAVE_FALLBACK
                && MusicState.dominantColor(new int[0])
                        == MusicState.WAVE_FALLBACK,
                "no pixels -> fallback teal");
        ok(MusicState.dominantColorOrNull(grey) != 0
                && MusicState.dominantColorOrNull(null) == 0
                && MusicState.dominantColorOrNull(pink) != 0,
                "v2.36 mono art samples a tint; no pixels returns 0");
        // v2.36 black/white crow cover: mostly black + white disc
        int[] bw = new int[100];
        java.util.Arrays.fill(bw, 0xFF050505);
        java.util.Arrays.fill(bw, 60, 100, 0xFFF2F2F2);
        int[] bwRes = MusicState.sampleColorDetailed(bw);
        ok(bwRes[0] != 0 && bwRes[0] != MusicState.WAVE_FALLBACK
                && bwRes[1] >= MusicState.SAMPLE_MONO_COOL,
                "v2.36 B/W cover -> mono tint kind logged");
        // low-saturation slate cover keeps its cool bias
        int[] slate = new int[64];
        java.util.Arrays.fill(slate, 0xFF5A6672);
        int[] slRes = MusicState.sampleColorDetailed(slate);
        ok(slRes[0] != 0 && (slRes[0] & 0xFF) > ((slRes[0] >> 16) & 0xFF),
                "v2.36 low-sat cover -> amplified cool tint");
        ok(MusicState.sampleColorDetailed(null)[1] == MusicState.SAMPLE_FAIL,
                "v2.36 no art -> fail kind for log");
        int lc = MusicState.lyricColor(0xFF204060);
        ok(((lc >> 16) & 0xFF) > 0x20 && (lc & 0xFF) > ((lc >> 16) & 0xFF),
                "v2.36 lyric colour bound to wave colour, lifted");
        int[] whiteLogo = new int[100];
        java.util.Arrays.fill(whiteLogo, 0xFFF5F5F5);
        java.util.Arrays.fill(whiteLogo, 90, 100, 0xFFE02040);
        int wl = MusicState.dominantColorOrNull(whiteLogo);
        ok(wl != 0 && ((wl >> 16) & 0xFF) > (wl & 0xFF),
                "v2.32 small vivid logo on white cover samples");
        ok(MusicState.lerpColor(0xFF000000, 0xFFFFFFFF, 0.5f)
                == 0xFF808080, "colour lerp midpoint");
        ok(MusicState.lerpColor(0xFF102030, 0xFF405060, 0f)
                == 0xFF102030, "colour lerp t=0 keeps source");


        // ---- v2.22 perimeter ocean waves ----
        // wrap continuity: t=0 and t=1 are the same point
        float[] p0 = MusicState.perimeterWavePoint(0f, 30, 30, 1970, 870, 2.3f, 1f, 16f);
        float[] p1 = MusicState.perimeterWavePoint(1f, 30, 30, 1970, 870, 2.3f, 1f, 16f);
        ok(Math.abs(p0[0] - p1[0]) < 0.01f && Math.abs(p0[1] - p1[1]) < 0.01f,
                "perimeter wave wraps continuously");
        // offset itself is periodic (integer cycles)
        ok(Math.abs(MusicState.perimeterWaveOffset(0.13f, 1.7f, 1f)
                - MusicState.perimeterWaveOffset(1.13f, 1.7f, 1f)) < 0.001f,
                "perimeter offset periodic");
        // paused: flat rectangle, points on the edges
        float[] pf = MusicState.perimeterWavePoint(0.25f, 30, 30, 1970, 870, 5f, 0f, 16f);
        ok(pf[1] == 30f || pf[0] == 1970f || pf[1] == 870f || pf[0] == 30f,
                "paused perimeter rests on the edge");
        // displacement bounded by ampPx on every edge
        for (int i = 0; i <= 200; i++) {
            float[] pt = MusicState.perimeterWavePoint(i / 200f,
                    30, 30, 1970, 870, 3.1f, 1f, 16f);
            ok(pt[0] >= 30 - 16.01f && pt[0] <= 1970 + 16.01f
                    && pt[1] >= 30 - 16.01f && pt[1] <= 870 + 16.01f,
                    "perimeter displacement bounded");
        }
        // ocean layers: inward, decaying, phase-lagged in order
        float prevAmp = 2f, prevAlpha = 2f, prevLag = -1f, prevW = 2f, prevInset = -1f;
        for (int l = 0; l < MusicState.WAVE_LAYERS; l++) {
            float[] lp = MusicState.waveLayerParams(l);
            ok(l == 0 ? lp[0] == 0f : lp[0] > prevInset, "layer inset steps inward");
            ok(lp[1] < prevAmp && lp[2] < prevAlpha && lp[4] < prevW,
                    "layer amp/alpha/width decay");
            ok(lp[3] > prevLag, "layer phase lag increases (rolls in)");
            prevAmp = lp[1]; prevAlpha = lp[2]; prevLag = lp[3]; prevW = lp[4]; prevInset = lp[0];
        }
        // lagged layer differs from crest at same t (not a copy)
        boolean differs = false;
        for (int i = 0; i < 50 && !differs; i++) {
            float tt = i / 50f;
            float[] a = MusicState.perimeterWavePointLayer(tt,
                    30, 30, 1970, 870, 2.0f, 1f, 16f, 0);
            float[] b = MusicState.perimeterWavePointLayer(tt,
                    60, 60, 1940, 840, 2.0f, 1f, 13f, 2);
            if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) > 20f)
                differs = true;
        }
        ok(differs, "inner ocean layer is phase-shifted, not duplicated");
        ok(MusicState.waveLineOffsetLayer(0.5f, 1.0f, 0f, 2) == 0f,
                "bottom ocean layer flat when paused");


        // ---- v2.23 lyric shape variants (汽水音乐 regression) ----
        // lyric in notification title, song in metadata
        eq(MusicState.pickLyric(null, "风吹过山岗的夜晚", "某歌手",
                        null, "山岗", "某歌手"),
                "风吹过山岗的夜晚",
                "noti title lyric recovered, artist text rejected");
        // combo in notification text, lyric in metadata title
        String[] r5 = MusicState.resolveTitleArtist(
                "风吹过山岗的夜晚", null, null, null, null,
                "山岗", "山岗 — 某歌手");
        eq(r5[0], "山岗", "combo in noti text: song");
        eq(r5[1], "某歌手", "combo in noti text: singer");
        eq(r5[2], "风吹过山岗的夜晚", "combo in noti text: lyric kept");
        // lyric in display subtitle, plain artist present
        String[] r6 = MusicState.resolveTitleArtist(
                "山岗", null, "某歌手", null, "风吹过山岗的夜晚",
                "山岗", "某歌手");
        eq(r6[0], "山岗", "subtitle lyric: song kept");
        eq(r6[2], "风吹过山岗的夜晚", "subtitle lyric recovered");
        // lyric in notification title only
        String[] r7 = MusicState.resolveTitleArtist(
                "山岗", null, "某歌手", null, null,
                "风吹过山岗的夜晚", "某歌手");
        eq(r7[2], "风吹过山岗的夜晚", "noti title lyric recovered");
        // still no fabrication: everything echoes -> null
        eq(MusicState.pickLyric(null, "山岗", "某歌手", "山岗",
                        "山岗", "某歌手"),
                null, "all echo -> 暂无歌词, never song name");
        // lyric mentioning artist inside a longer line survives
        eq(MusicState.pickLyric(null, "山岗",
                        "某歌手唱起那年山岗上的风", null,
                        "山岗", "某歌手"),
                "某歌手唱起那年山岗上的风",
                "long lyric mentioning names kept");

        // ---- v2.28 ocean: 4 filled layers, shrinking gaps ----
        ok(MusicState.WAVE_LAYERS == 4, "four filled wave layers");
        float g1 = MusicState.waveLayerParams(1)[0]
                - MusicState.waveLayerParams(0)[0];
        float g2 = MusicState.waveLayerParams(2)[0]
                - MusicState.waveLayerParams(1)[0];
        float g3 = MusicState.waveLayerParams(3)[0]
                - MusicState.waveLayerParams(2)[0];
        ok(g1 > g2 && g2 > g3 && g3 > 0,
                "layer gaps shrink inward");
        ok(MusicState.oceanFillAlpha(0)
                        > MusicState.oceanFillAlpha(1)
                && MusicState.oceanFillAlpha(1)
                        > MusicState.oceanFillAlpha(2)
                && MusicState.oceanFillAlpha(2)
                        > MusicState.oceanFillAlpha(3)
                && MusicState.oceanFillAlpha(3) > 0f,
                "ocean fill alpha fades inward");
        int base = 0xFF2288CC;
        int c0 = MusicState.waveLayerColor(base, 0);
        int c1 = MusicState.waveLayerColor(base, 1);
        int c2 = MusicState.waveLayerColor(base, 2);
        ok(((c1 >> 16) & 0xFF) > ((c0 >> 16) & 0xFF)
                && ((c2 >> 16) & 0xFF) > ((c1 >> 16) & 0xFF),
                "layer colour paler inward");
        ok(MusicState.waveGradientAlpha(0, 0.1f, 1f)
                != MusicState.waveGradientAlpha(0, 0.35f, 1f),
                "gradient alpha varies along the line");
        ok(MusicState.waveGradientAlpha(2, 0.1f, 1f)
                < MusicState.waveGradientAlpha(0, 0.1f, 1f),
                "inner layer gradient fainter");
        // rounded corners: paused points never sit in the sharp
        // corner square cut-off; path stays smooth (small steps)
        float[] prevPt = MusicState.perimeterWavePoint(0f,
                30, 30, 1970, 870, 2f, 0f, 16f, 120f);
        float maxStep = 0f;
        for (int i = 1; i <= 400; i++) {
            float[] pt = MusicState.perimeterWavePoint(i / 400f,
                    30, 30, 1970, 870, 2f, 0f, 16f, 120f);
            maxStep = Math.max(maxStep, (float) Math.hypot(
                    pt[0] - prevPt[0], pt[1] - prevPt[1]));
            ok(Math.hypot(pt[0] - 30, pt[1] - 30) > 40f,
                    "rounded corner cuts the sharp corner");
            prevPt = pt;
        }
        ok(maxStep < 30f, "rounded perimeter steps smooth");


        // ---- v2.24 app name + deep lyric candidates ----
        ok("汽水音乐".equals(MusicState.appDisplayName(
                "com.luna.music", "com.luna.music")),
                "luna package maps to 汽水音乐, never raw package");
        ok("汽水音乐".equals(MusicState.appDisplayName(
                "com.luna.music", null)), "luna null label");
        ok("网易云音乐".equals(MusicState.appDisplayName(
                "com.netease.cloudmusic", null)), "netease name");
        ok("Some Player".equals(MusicState.appDisplayName(
                "com.example.player", "Some Player")),
                "real label kept");
        ok("音乐应用".equals(MusicState.appDisplayName(
                "com.example.player", "com.example.player")),
                "package-looking label never shown");
        java.util.List<String> cands = java.util.Arrays.asList(
                "Forever Kisses", "7u7", "Forever Kisses — 7u7",
                "we were kissing under the neon rain");
        ok("we were kissing under the neon rain".equals(
                MusicState.pickLyricFromCandidates(cands,
                        "Forever Kisses", "7u7", null)),
                "deep candidate scan finds real lyric, echoes skipped");
        ok(MusicState.pickLyricFromCandidates(
                java.util.Arrays.asList("Forever Kisses", "7u7"),
                "Forever Kisses", "7u7", null) == null,
                "echoes only => 暂无歌词, never fabricated");
        ok(MusicState.pickLyricFromCandidates(null,
                "Forever Kisses", "7u7", null) == null,
                "null candidates safe");

        // ---- v2.25 lyric ID guard + scored candidates ----
        ok(MusicState.isNonLyricText("6734013088778946561"),
                "19-digit media id is not a lyric");
        ok(MusicState.isNonLyricText("12345678"), "pure digits rejected");
        ok(MusicState.isNonLyricText("com.luna.music"),
                "package name rejected");
        ok(MusicState.isNonLyricText("https://example.com/x"),
                "url rejected");
        ok(MusicState.isNonLyricText("a3f9c1e8b7d64f2a9c0e"),
                "long hex id rejected");
        ok(!MusicState.isNonLyricText("风吹过山岗"),
                "chinese lyric line accepted");
        ok(!MusicState.isNonLyricText("we were kissing in the rain"),
                "spaced english lyric accepted");
        ok(MusicState.cleanLyric("6734013088778946561",
                "Landslide", "Oh Wonder", null) == null,
                "id never cleaned into a lyric");
        // scored: ID first in list must not beat real sentence
        ok("I know the landslide brought it down".equals(
                MusicState.pickLyricFromCandidates(
                        java.util.Arrays.asList(
                                "6734013088778946561", "Landslide",
                                "Oh Wonder",
                                "I know the landslide brought it down"),
                        "Landslide", "Oh Wonder", null)),
                "scored candidates: real lyric beats id/echoes");
        ok(MusicState.pickLyricFromCandidates(
                java.util.Arrays.asList("6734013088778946561"),
                "Landslide", "Oh Wonder", null) == null,
                "id only => 暂无歌词");
        // 汽水 shape: lyric in title field, combo in subtitle
        String[] qishui = MusicState.resolveTitleArtist(
                "飞过城市的灯火，风在耳边唱歌", null, null, null,
                "Airplane Mode — Limbo", null, null);
        eq(qishui[0], "Airplane Mode", "qishui title from combo");
        eq(qishui[2], "飞过城市的灯火，风在耳边唱歌",
                "qishui title-field lyric candidate kept");
        // 网易云 shape: title/artist plain, lyric in noti text
        eq(MusicState.pickLyric(null, "山岗", "风吹过山岗的夜",
                "某歌手", "山岗", "某歌手"),
                "风吹过山岗的夜", "netease noti-text lyric");
        // lyric mentioning song name in longer sentence survives
        ok(MusicState.cleanLyric("oh landslide, take me home tonight",
                "Landslide", "Oh Wonder", null) != null,
                "longer lyric mentioning title survives");

        // ---- v2.25 hill progress / border / beads ----
        // v2.27: NO playhead linkage, soft-capped below the top
        float hAtHead = MusicState.hillHeight(0.5f, 0.5f, 1f, 1f);
        ok(hAtHead <= 0.88f && hAtHead >= 0f,
                "hill height capped below top");
        for (int i = 0; i <= 40; i++) {
            float x = i / 40f;
            ok(MusicState.hillHeight(x, 0.1f, 3.7f, 1f)
                    == MusicState.hillHeight(x, 0.9f, 3.7f, 1f),
                    "hill independent of playhead frac");
            for (int k = 0; k <= 12; k++)
                ok(MusicState.hillHeight(x, 0.5f, k * 0.37f, 1f,
                        MusicState.waveSensScale(100)) <= 0.88f,
                        "hill never slams the top, any sens");
        }
        // even undulation: mean height left vs right comparable
        double meanL = 0, meanR = 0;
        for (int i = 0; i < 50; i++) {
            meanL += MusicState.hillHeight(i / 100f, 0.5f, 2f, 1f);
            meanR += MusicState.hillHeight(0.5f + i / 100f, 0.5f,
                    2f, 1f);
        }
        ok(Math.abs(meanL - meanR) / 50.0 < 0.12,
                "hill undulates evenly across the bar");
        // v2.35 hill baseline ON the edge (off-screen baseline
        // hid the median crest: 显示不全), ocean crest inside
        ok(MusicState.HILL_EDGE_INSET_S >= 0f
                && MusicState.HILL_EDGE_INSET_S <= 4f
                && MusicState.OCEAN_EDGE_INSET_S > 0
                && MusicState.OCEAN_EDGE_INSET_S <= 14f,
                "hill baseline on edge, ocean stacked inside");
        // v2.35 mound ring always visibly inside the edge:
        // height floor at every perimeter point, any amp/time
        float minH = 9f;
        for (int i = 0; i <= 400; i++)
            for (float ampV : new float[]{0f, 0.5f, 1f})
                minH = Math.min(minH,
                        MusicState.perimeterHillHeight(
                                i / 400f, 1.3f, ampV));
        ok(minH >= 0.35f, "hill ring floor visible: " + minH);
        ok(MusicState.hillBorderHeight01(0f) >= 0.35f
                && MusicState.hillBorderHeight01(1f) == 1f
                && MusicState.hillBorderHeight01(-2f)
                        == MusicState.hillBorderHeight01(0f),
                "hill border height floor mapping");
        // typical crest well inside screen: band 8.5% of 930
        float band = MusicState.hillBandMaxPx(930, 2.58f, 1.59f);
        ok(band * minH > 930 * 0.025f && band <= 930 * 0.085f,
                "hill band full but inset-safe: " + band);
        // dense fine hills: many crests around the perimeter
        int crests = 0;
        float prevH = MusicState.perimeterHillHeight(0f, 2f, 1f);
        float prevD = 0f;
        for (int i = 1; i <= 400; i++) {
            float hh = MusicState.perimeterHillHeight(i / 400f, 2f, 1f);
            float d = hh - prevH;
            if (prevD > 0 && d < 0) crests++;
            if (d != 0) prevD = d;
            prevH = hh;
        }
        ok(crests >= 8, "hill crests dense, not long flat runs: "
                + crests);
        // perimeter base point: expanded rect = off-screen base,
        // inward normal points into the screen
        float[] bp = MusicState.perimeterBasePoint(0.5f,
                -36, -36, 2084, 966, 200);
        ok(bp[1] > 900 && bp[3] < 0,
                "bottom base off-screen, normal inward");
        ok(MusicState.hillHeight(0.5f, 0.5f, 1f, 0f)
                < hAtHead, "paused hill settles lower");
        for (int i = 0; i <= 20; i++) {
            float hh = MusicState.perimeterHillHeight(i / 20f, 2f, 1f);
            ok(hh >= 0f && hh <= 1f, "perimeter hill bounded");
        }
        ok(Math.abs(MusicState.perimeterHillHeight(0f, 2f, 1f)
                - MusicState.perimeterHillHeight(1f, 2f, 1f)) < 1e-4f,
                "perimeter hill wraps continuously");
        // v2.26: beads removed; sens scale + hill pulsing
        ok(MusicState.FX_OFF == 4 && MusicState.FX_OCEAN == 0
                && MusicState.FX_HILL == 1
                && MusicState.FX_SONIC == 2,
                "fx ids stable, sonic third border fx");
        ok(Math.abs(MusicState.waveSensScale(75) - 1.5875f) < 0.01f
                && MusicState.waveSensScale(0) < 0.4f
                && MusicState.waveSensScale(100) > 1.99f
                && MusicState.waveSensScale(50)
                        < MusicState.waveSensScale(75),
                "wave sens scale monotonic, default lively");
        float hMin = 9f, hMax = -9f;
        for (int i = 0; i <= 40; i++) {
            float hh = MusicState.hillHeight(0.5f, 0.5f,
                    i * 0.09f, 1f, MusicState.waveSensScale(75));
            hMin = Math.min(hMin, hh); hMax = Math.max(hMax, hh);
        }
        ok(hMax - hMin > 0.08f,
                "hill visibly undulates while playing");
        float pMin = 9f, pMax = -9f;
        for (int i = 0; i <= 40; i++) {
            float hh = MusicState.hillHeight(0.5f, 0.5f,
                    i * 0.09f, 0f, MusicState.waveSensScale(75));
            pMin = Math.min(pMin, hh); pMax = Math.max(pMax, hh);
        }
        ok(pMax - pMin < hMax - hMin,
                "paused hill calmer than playing");

        // ---- v2.28 lyric keeper: empty updates keep, song clears ----
        MusicState.LyricKeeper k = new MusicState.LyricKeeper();
        eq(k.update("com.luna.music", "雪 Distance", "Capper",
                "风吹过山岗的夜晚", "标题字段歌词句"),
                "风吹过山岗的夜晚", "keeper accepts first line");
        eq(k.update("com.luna.music", "雪 Distance", "Capper",
                null, ""), "风吹过山岗的夜晚",
                "empty update keeps last line (tail/throttle)");
        eq(k.update("com.luna.music", "歌词句冒充标题", "Capper",
                null, ""), "风吹过山岗的夜晚",
                "title flicker with no candidate keeps line");
        ok(k.emptyUpdates() == 2, "keeper counts empty updates");
        eq(k.update("com.luna.music", "雪 Distance", "Capper",
                "下一句歌词来了", "通知当前句"), "下一句歌词来了",
                "new line replaces kept line");
        eq(k.update("com.netease.cloudmusic", "别的歌", "歌手",
                null, ""), null, "app change clears lyric");
        eq(k.update("com.netease.cloudmusic", "别的歌", "歌手",
                "新歌的歌词句", "通知当前句"), "新歌的歌词句",
                "new app line accepted");
        eq(k.update("com.netease.cloudmusic", "下一首歌", "歌手",
                "下一首的歌词", "通知当前句"), "下一首的歌词",
                "song change with candidate swaps line");
        ok(k.status().contains("通知当前句"),
                "keeper status records source");

        // ---- v2.29 分频跳 band gains: segments independent ----
        ok(MusicState.BAND_COUNT == 8, "eight frequency bands");
        for (int b = 0; b < MusicState.BAND_COUNT - 1; b++) {
            float[] bandA = MusicState.bandParams(b);
            float[] bandB = MusicState.bandParams(b + 1);
            ok(bandA[0] != bandB[0] && bandA[1] != bandB[1] && bandA[2] != bandB[2],
                    "adjacent bands differ freq/phase/amp " + b);
        }
        // same instant, adjacent band centres move at clearly
        // different rates (not one synchronised jump)
        for (float tt : new float[]{0.4f, 1.0f, 2.0f, 3.0f}) {
            float[] deriv = new float[MusicState.BAND_COUNT];
            for (int b = 0; b < MusicState.BAND_COUNT; b++) {
                float x = (b + 0.5f) / MusicState.BAND_COUNT;
                float e = 0.01f;
                deriv[b] = (MusicState.bandGain(x, tt + e, 1f)
                        - MusicState.bandGain(x, tt - e, 1f))
                        / (2 * e);
            }
            int differ = 0;
            for (int b = 0; b < MusicState.BAND_COUNT - 1; b++)
                if (Math.abs(deriv[b] - deriv[b + 1]) > 0.5f)
                    differ++;
            ok(differ >= 5,
                    "adjacent bands not synchronised t=" + tt
                            + " differ=" + differ);
        }
        // paused: uniform calm gain everywhere; playing: spread
        ok(MusicState.bandGain(0.13f, 2f, 0f)
                        == MusicState.bandGain(0.87f, 5f, 0f),
                "paused band gain uniform (calm)");
        float gMin = 9f, gMax = -9f;
        for (int b = 0; b < MusicState.BAND_COUNT; b++) {
            float g = MusicState.bandGain(
                    (b + 0.5f) / MusicState.BAND_COUNT, 1.0f, 1f);
            gMin = Math.min(gMin, g); gMax = Math.max(gMax, g);
            ok(g > 0.3f && g < 1.5f, "band gain in range");
        }
        ok(gMax - gMin > 0.25f, "playing bands spread apart");
        ok(Math.abs(MusicState.bandGainCyclic(0f, 1.7f, 1f)
                - MusicState.bandGainCyclic(1f, 1.7f, 1f)) < 1e-4f,
                "cyclic band gain wraps continuously");
        // integration: hill progress + perimeter hill segment
        // height-change rates differ across bands at one instant
        for (int kind = 0; kind < 2; kind++) {
            float dMin = 9f, dMax = -9f;
            for (int b = 0; b < MusicState.BAND_COUNT; b++) {
                float x = (b + 0.5f) / MusicState.BAND_COUNT;
                float e = 0.01f, tt = 1.3f;
                float d = kind == 0
                        ? (MusicState.hillHeight(x, 0.5f, tt + e, 1f)
                                - MusicState.hillHeight(x, 0.5f,
                                        tt - e, 1f)) / (2 * e)
                        : (MusicState.perimeterHillHeight(x, tt + e, 1f)
                                - MusicState.perimeterHillHeight(x,
                                        tt - e, 1f)) / (2 * e);
                dMin = Math.min(dMin, d); dMax = Math.max(dMax, d);
            }
            ok(dMax - dMin > 0.1f,
                    (kind == 0 ? "progress hill" : "perimeter hill")
                            + " segments move independently");
        }
        ok(MusicState.waveLineOffset(0.5f, 1f, 0f) == 0f
                && MusicState.perimeterWaveOffset(0.3f, 1f, 0f) == 0f,
                "paused ocean waves rest flat (band gain calm)");

        // ---- v2.29 layered hill mounds (border = progress) ----
        ok(MusicState.HILL_LAYERS == 4, "four hill mound layers");
        float prevHs = 2f, prevFar = -1f, prevNear = -1f;
        float prevHillLag = -1f, prevBorderA = -1f;
        for (int l = 0; l < MusicState.HILL_LAYERS; l++) {
            float[] lp = MusicState.hillLayerParams(l);
            ok(lp[0] < prevHs, "hill layer shorter in front");
            ok(lp[1] > prevFar && lp[2] > prevNear,
                    "hill layer stronger in front");
            ok(lp[3] > prevHillLag, "hill layer phase-lagged");
            ok(MusicState.hillBorderFillAlpha(l) > prevBorderA,
                    "hill border fill accumulates to front layer");
            prevHs = lp[0]; prevFar = lp[1]; prevNear = lp[2];
            prevHillLag = lp[3];
            prevBorderA = MusicState.hillBorderFillAlpha(l);
        }
        ok(MusicState.hillLayerParams(0)[0] == 1f,
                "tallest hill layer full height");
        // distinct from ocean: ocean fill fades inward, hill
        // border fill strengthens toward the front layer
        ok(MusicState.oceanFillAlpha(0) > MusicState.oceanFillAlpha(3)
                && MusicState.hillBorderFillAlpha(0)
                        < MusicState.hillBorderFillAlpha(3),
                "hill vs ocean layer alpha run opposite ways");

        // ---- v2.29 long title never covers volume- ----
        float[][] sizes = {{2048, 930}, {2400, 1080},
                {1920, 800}, {1280, 600}};
        for (float[] wh : sizes) {
            float w = wh[0], unitS = wh[1] / 360f;
            float[] lay = MusicState.fullMusicLayout(w, unitS);
            float artCx = lay[2], rx = lay[3], maxW = lay[4];
            ok(maxW > 0, "title max width positive");
            ok(artCx + maxW / 2f <= rx - 10f * unitS + 0.01f,
                    "title right edge clear of volume- w=" + w);
            ok(artCx - maxW / 2f >= 24f * unitS - 0.01f,
                    "title left edge clear of edge waves w=" + w);
            ok(Math.abs(MusicState.fullTitleMaxWidth(w, unitS) - maxW)
                    < 0.01f, "title max width helper agrees");
        }
        // screenshot geometry: cap is tighter than the old
        // leftW+10s that let the title cover the - button
        float sShot = 930f / 360f;
        ok(MusicState.fullTitleMaxWidth(2048, sShot)
                        < 2048 * 0.42f + 10f * sShot,
                "v2.29 title cap tighter than v2.28");

        // ---- v2.29 English lyrics recognised ----
        String enTitle = "I don't wanna see u anymore（降调版）";
        String enArtist = "李逍遥";
        // score parity: English sentence no longer loses to a
        // comparable Chinese sentence / fragment
        int enScore = MusicState.lyricScore(
                "I don't wanna see u anymore tonight");
        int zhScore = MusicState.lyricScore("风吹过山岗的夜晚我们一起走");
        ok(enScore > 40 && Math.abs(enScore - zhScore) < 25,
                "english/chinese lyric scores comparable: "
                        + enScore + "/" + zhScore);
        ok(enScore > MusicState.lyricScore("降调版"),
                "english lyric beats version fragment");
        ok("I don't wanna see u anymore tonight".equals(
                MusicState.pickLyricFromCandidates(
                        java.util.Arrays.asList("汽水音乐为你推荐",
                                "I don't wanna see u anymore tonight"),
                        enTitle, enArtist, null)),
                "english lyric beats chinese promo fragment");
        // chorus fragment contained in the long title survives;
        // the bare song name (version suffix stripped) is echo
        eq(MusicState.cleanLyric("see u anymore", enTitle,
                        enArtist, null),
                "see u anymore", "title-phrase chorus fragment kept");
        eq(MusicState.cleanLyric("I don't wanna see u anymore",
                        enTitle, enArtist, null),
                null, "bare song name is echo, not lyric");
        eq(MusicState.cleanLyric("山岗某歌手", "山岗", "某歌手", null),
                null, "title+artist concatenation is echo");
        // multi-line field: echo first line no longer kills the
        // lyric line after it
        eq(MusicState.cleanLyric(enTitle
                        + "\nbut I still hear your voice tonight",
                        enTitle, enArtist, null),
                "but I still hear your voice tonight",
                "lyric after echo line in big text recovered");
        // dash-bearing English lyric is not a Song-Artist combo
        String[] rd = MusicState.resolveTitleArtist(enTitle, null,
                enArtist, null, null, enTitle,
                "I don't wanna - see u anymore tonight");
        eq(rd[0], enTitle, "dash lyric: song title kept");
        eq(rd[2], "I don't wanna - see u anymore tonight",
                "dash lyric recovered as candidate");
        // scored noti pick: fragment in text, lyric in title
        eq(MusicState.pickLyric(null,
                        "I don't wanna see u anymore tonight",
                        "为你推荐", null, enTitle, enArtist, null),
                "I don't wanna see u anymore tonight",
                "scored pick: english lyric beats fragment");
        // spaceless long English word is not an ID; IDs still are
        ok(!MusicState.isNonLyricText("unforgettablemoments"),
                "long spaceless english word accepted");
        ok(MusicState.isNonLyricText("AbCdEfGhIjKlMnOp"),
                "mixed-case spaceless id rejected");
        ok(MusicState.isNonLyricText("6734013088778946561"),
                "numeric id still rejected (v2.29)");
        eq(MusicState.cleanLyric("汽水音乐", enTitle, enArtist, null),
                null, "app name banner is not a lyric");

        // ---- v2.29 reject reasons + diag summary (no content) ----
        eq(MusicState.lyricRejectReason("6734013088778946561",
                        enTitle, enArtist, null),
                MusicState.REJECT_ID, "reason: numeric id");
        eq(MusicState.lyricRejectReason(enTitle, enTitle,
                        enArtist, null),
                MusicState.REJECT_ECHO, "reason: echo");
        eq(MusicState.lyricRejectReason("a", enTitle, enArtist,
                        null),
                MusicState.REJECT_SHORT, "reason: too short");
        eq(MusicState.lyricRejectReason("！！！", enTitle, enArtist,
                        null),
                MusicState.REJECT_NO_LETTER, "reason: no letters");
        eq(MusicState.lyricRejectReason("https://example.com/x",
                        enTitle, enArtist, null),
                MusicState.REJECT_URL_PKG, "reason: url");
        eq(MusicState.lyricRejectReason("山岗 — 某歌手", "山岗",
                        "某歌手", null),
                MusicState.REJECT_COMBO, "reason: combo metadata");
        eq(MusicState.lyricRejectReason("汽水音乐", enTitle,
                        enArtist, null),
                MusicState.REJECT_BANNER, "reason: banner");
        eq(MusicState.lyricRejectReason(
                        "but I still hear your voice tonight",
                        enTitle, enArtist, null),
                null, "reason: usable english lyric");
        String diag = MusicState.lyricDiagSummary(
                java.util.Arrays.asList(
                        "meta:android.media.metadata.TITLE",
                        "noti:android.title"),
                java.util.Arrays.asList("6734013088778946561",
                        enTitle,
                        "but I still hear your voice tonight",
                        "a", "！！！"),
                enTitle, enArtist, null);
        ok(diag.contains("meta:android.media.metadata.TITLE")
                && diag.contains("noti:android.title"),
                "diag carries field names");
        ok(diag.contains("候选5") && diag.contains("可用1"),
                "diag counts candidates/usable: " + diag);
        ok(diag.contains("回声1") && diag.contains("数字ID1")
                && diag.contains("太短1") && diag.contains("无字母1"),
                "diag reject category counts: " + diag);
        ok(!diag.contains("anymore")
                && !diag.contains("6734013088778946561"),
                "diag never contains lyric/id content");
        // keeper regression on the English-title song shape
        MusicState.LyricKeeper k2 = new MusicState.LyricKeeper();
        eq(k2.update("com.luna.music", enTitle, enArtist,
                        "see u anymore", "通知当前句"),
                "see u anymore", "keeper accepts english line");
        eq(k2.update("com.luna.music", enTitle, enArtist,
                        null, ""),
                "see u anymore",
                "keeper retains english line on empty update");

        // ---- v2.30 corners hug edge + bottom hill stronger ----
        ok(MusicState.OCEAN_EDGE_INSET_S <= 4f
                && MusicState.HILL_CORNER_R_S <= 34f
                && MusicState.OCEAN_CORNER_R_S <= 34f,
                "wave corners tight to screen edge");
        // corner arc midpoint (45 deg) near the screen corner:
        // hill baseline off-screen so arc point is off-screen
        // (fill covers corner); ocean within ~14 units
        float hs = 2.58f, W = 2048, Hh = 930;
        float hin = MusicState.HILL_EDGE_INSET_S * hs;
        float hr = MusicState.HILL_CORNER_R_S * hs;
        // t at top-left arc midpoint: walk perimeter fractions
        float bestD = 1e9f;
        for (int i = 0; i <= 2000; i++) {
            float[] b = MusicState.perimeterBasePoint(i / 2000f,
                    hin, hin, W - hin, Hh - hin, hr);
            float d = (float) Math.hypot(b[0], b[1]);
            if (d < bestD) bestD = d;
        }
        ok(bestD < 20f * hs, "hill wave reaches corner: " + bestD);
        float oin = MusicState.OCEAN_EDGE_INSET_S * hs;
        float orr = MusicState.OCEAN_CORNER_R_S * hs;
        bestD = 1e9f;
        for (int i = 0; i <= 2000; i++) {
            float[] b = MusicState.perimeterBasePoint(i / 2000f,
                    oin, oin, W - oin, Hh - oin, orr);
            float d = (float) Math.hypot(b[0], b[1]);
            if (d < bestD) bestD = d;
        }
        ok(bestD < 16f * hs, "ocean wave reaches corner: " + bestD);
        ok(MusicState.HILL_BOTTOM_BOOST > 1.05f
                && MusicState.hillBorderFillAlpha(3) >= 0.36f
                && MusicState.hillBorderFillAlpha(0) >= 0.22f
                && MusicState.hillBorderFillAlpha(3) <= 0.45f
                && MusicState.oceanFillAlpha(0) >= 0.34f,
                "v2.35 hill/ocean fill visible, still translucent");

        ok(MusicState.hillBandMaxPx(930, 2.58f, 2f) <= 930 * 0.085f + 0.01f
                && MusicState.hillBandMaxPx(600, 1.67f, 2f) <= 600 * 0.085f + 0.01f
                && MusicState.hillBandMaxPx(930, 2.58f, 0.35f)
                        < MusicState.hillBandMaxPx(930, 2.58f, 1.59f),
                "hill band capped by screen height");
        ok(MusicState.cornerTaper(0, 0, 2048, 930) >= 0.60f
                && MusicState.cornerTaper(1024, 0, 2048, 930) > 0.95f
                && MusicState.cornerTaper(2048, 930, 2048, 930) >= 0.60f
                && MusicState.cornerTaper(120, 60, 2048, 930)
                        < MusicState.cornerTaper(600, 60, 2048, 930),
                "v2.35 corners stay visible, edge centres full");

        // ---- v2.31 music rect tunnel rate ----
        float paused = MusicState.musicTunnelRate(false, 0f, 1.59f);
        float playingCalm = MusicState.musicTunnelRate(true, 0f, 1.59f);
        float playingLoud = MusicState.musicTunnelRate(true, 1f, 1.59f);
        ok(paused > 0f && paused < playingCalm
                && playingCalm < playingLoud,
                "tunnel: paused creeps, playing streams faster");
        ok(MusicState.musicTunnelRate(true, 1f, 0.35f)
                < MusicState.musicTunnelRate(true, 1f, 2f),
                "tunnel rate follows 音波灵敏度");
        ok(MusicState.musicTunnelRate(false, 5f, 99f) > 0f
                && MusicState.musicTunnelRate(true, -1f, 0f) > 0f,
                "tunnel rate finite for bad inputs");

        // ---- v2.33 stamped LRC line pinned on screen ----
        // trailing stamp stripped (the screenshot bug)
        eq(MusicState.cleanLyric(
                "The way you felt in my arms, our chemistry"
                        + " was sacred [00:11]",
                "The Way You Felt", "Alec Benjamin", null),
                "The way you felt in my arms, our chemistry"
                        + " was sacred",
                "trailing [00:11] stamp stripped");
        eq(MusicState.cleanLyric("[00:11.23]风吹过山岗的夜晚",
                "山岗", "某歌手", null),
                "风吹过山岗的夜晚", "leading stamp stripped");
        eq(MusicState.stripLyricStamps("a [01:02] b [01:05.5]"),
                "a b", "embedded stamps stripped");
        ok(MusicState.lyricStampMs("line [00:11]") == 11000
                && MusicState.hasLyricStamp("[02:03.45]x")
                && !MusicState.hasLyricStamp("no stamp here"),
                "stamp detection");
        ok(MusicState.stampNearPosition(11000, 13000)
                && !MusicState.stampNearPosition(11000, 30000)
                && !MusicState.stampNearPosition(11000, 5000),
                "stamped line only near its stamp");
        // deep scan (v2.34): stamped line demoted below an
        // unstamped sentence, but as the ONLY source it must
        // still show (stamp stripped) even far from its stamp
        // — v2.33 rejected it and the user got 暂无歌词 looping
        String stamped = "The way you felt in my arms [00:11]";
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(stamped),
                "The Way You Felt", "Alec Benjamin", null,
                30000)[0],
                "The way you felt in my arms",
                "deep: only-source stamped line at 0:30 still shows");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(stamped),
                "The Way You Felt", "Alec Benjamin", null,
                13000)[0],
                "The way you felt in my arms",
                "deep: stamped line near stamp, stamp stripped");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(stamped,
                        "and now the chorus is singing loud"),
                "The Way You Felt", "Alec Benjamin", null,
                13000)[0],
                "and now the chorus is singing loud",
                "deep: unstamped sentence beats stamped line");
        // deep scan: full LRC text yields the line AT position,
        // never its first line
        String lrc233 = "[ti:The Way You Felt]\n"
                + "[00:11.00]first line of the song\n"
                + "[00:17.00]second line comes around\n"
                + "[00:23.00]third line singing now\n";
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(lrc233),
                "The Way You Felt", "Alec Benjamin", null,
                24000)[0],
                "third line singing now",
                "deep LRC: line at position, not first line");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(lrc233),
                "The Way You Felt", "Alec Benjamin", null,
                5000)[0],
                "first line of the song",
                "deep LRC: intro shows nearest (first) line");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(lrc233),
                "The Way You Felt", "Alec Benjamin", null,
                60000)[0],
                "third line singing now",
                "deep LRC: long gap keeps last line, not nothing");
        // keeper: deep-scan line cannot cover title-field line
        MusicState.LyricKeeper k3 = new MusicState.LyricKeeper();
        eq(k3.update("com.luna.music", "The Way You Felt",
                "Alec Benjamin", "current title line here",
                "标题字段歌词句", 20000, true, 100000),
                "current title line here", "keeper title line");
        eq(k3.update("com.luna.music", "The Way You Felt",
                "Alec Benjamin", "static deep scan line",
                "字段深挖（通知+元数据+会话）", 22000, true, 102000),
                "current title line here",
                "deep line blocked by title-field line");
        ok(k3.consumeEvent() != null
                && k3.consumeEvent() == null,
                "deep-blocked event logged once");
        eq(k3.update("com.luna.music", "The Way You Felt",
                "Alec Benjamin", "next title line arrives",
                "标题字段歌词句", 24000, true, 104000),
                "next title line arrives",
                "title line still updates after deep block");
        // keeper stale (v2.34): only-source deep line is NEVER
        // cleared into 暂无歌词 — user log loop was candidate
        // -> disappears -> stale-clear -> no lyric -> repeat
        MusicState.LyricKeeper k4 = new MusicState.LyricKeeper();
        eq(k4.update("com.luna.music", "Song", "Singer",
                "pinned static line", "字段深挖（通知+元数据+会话）",
                11000, true, 0),
                "pinned static line", "only-source: line first shown");
        eq(k4.update("com.luna.music", "Song", "Singer",
                "pinned static line", "字段深挖（通知+元数据+会话）",
                20000, true, 9000),
                "pinned static line", "only-source: 9s in, still shown");
        eq(k4.update("com.luna.music", "Song", "Singer",
                null, "", 27000, true, 16000),
                "pinned static line",
                "only-source: candidate gone + stale, still shown");
        ok(k4.consumeEvent() != null, "stale-kept event logged");
        eq(k4.update("com.luna.music", "Song", "Singer",
                "pinned static line", "字段深挖（通知+元数据+会话）",
                60000, true, 49000),
                "pinned static line",
                "only-source: same text re-fed long after, shown");
        eq(k4.update("com.luna.music", "Song", "Singer",
                null, "", 120000, true, 109000),
                "pinned static line",
                "only-source: never cleared without replacement");
        eq(k4.update("com.luna.music", "Song", "Singer",
                "a genuinely new line", "标题字段歌词句",
                121000, true, 110000),
                "a genuinely new line",
                "only-source: new candidate replaces stale line");
        // stale title line yields to a different deep candidate;
        // paused never stale; song change still clears
        MusicState.LyricKeeper k5 = new MusicState.LyricKeeper();
        k5.update("com.luna.music", "Song", "Singer",
                "held line", "标题字段歌词句", 10000, true, 0);
        eq(k5.update("com.luna.music", "Song", "Singer",
                "held line", "标题字段歌词句", 10000, false, 60000),
                "held line", "paused line never stale");
        eq(k5.update("com.luna.music", "Song", "Singer",
                null, "", 26000, true, 70000),
                "held line", "stale title line kept, no replacement");
        eq(k5.update("com.luna.music", "Song", "Singer",
                "deep replacement line", "字段深挖（通知+元数据+会话）",
                27000, true, 71000),
                "deep replacement line",
                "stale title line replaced by deep candidate");
        eq(k5.update("com.luna.music", "Other Song", "Singer",
                "next song line", "标题字段歌词句",
                3000, true, 72000),
                "next song line", "song change takes new line");

        // ---- v2.37 sonic-wave layer ----
        // ring travels from off-screen inward, alpha fades out
        ok(MusicState.sonicRingInset01(0f) < 0f,
                "sonic ring starts outside the screen");
        ok(MusicState.sonicRingInset01(0.5f)
                > MusicState.sonicRingInset01(0.1f)
                && MusicState.sonicRingInset01(1f)
                > MusicState.sonicRingInset01(0.5f),
                "sonic ring rolls inward");
        ok(MusicState.sonicRingAlpha(0f) == 0f
                && MusicState.sonicRingAlpha(0.15f) > 0.5f
                && MusicState.sonicRingAlpha(0.9f)
                < MusicState.sonicRingAlpha(0.4f)
                && MusicState.sonicRingAlpha(1f) == 0f,
                "sonic ring swells then fades to nothing");
        // ambient base: small, permanent (paused faint, playing
        // small jumps), never big
        float ambPaused = MusicState.sonicAmbient(1.0f, 0f, 1.59f);
        float ambPlay = 0f;
        for (float ts = 0; ts < 6f; ts += 0.1f)
            ambPlay = Math.max(ambPlay,
                    MusicState.sonicAmbient(ts, 1f, 1.59f));
        ok(ambPaused > 0f && ambPaused < ambPlay && ambPlay > 0.18f && ambPlay < 0.40f,
                "sonic ambient halo clearly visible + permanent");
        // beat queue: one ring per simulated beat, independent
        MusicState.SonicFx fx = new MusicState.SonicFx();
        int spawned = 0;
        for (int i = 0; i < 200; i++)
            spawned += fx.update(0.016f, true, 1f, 1.59f);
        ok(spawned >= 4 && fx.spawnedTotal == spawned,
                "sonic beats spawn rings while playing");
        ok(fx.ringCount() >= 1
                && fx.ringCount() <= MusicState.SONIC_MAX_RINGS,
                "sonic ring queue bounded, rings alive");
        // paused: no new beats, live rings finish fading
        int before = fx.spawnedTotal;
        for (int i = 0; i < 200; i++)
            fx.update(0.016f, false, 0f, 1.59f);
        ok(fx.spawnedTotal == before && fx.ringCount() == 0,
                "sonic paused: no beats, rings fade out");
        // sensitivity: higher -> shorter beat interval
        ok(MusicState.sonicBeatInterval(2f)
                < MusicState.sonicBeatInterval(0.35f),
                "sonic beat interval follows sensitivity");
        ok(MusicState.sonicBeatInterval(99f) > 0f
                && MusicState.sonicAmbient(0f, 5f, 99f) >= 0f,
                "sonic finite for bad inputs");

        // v2.37 real beat detection (Visualizer low-band peaks)
        MusicState.BeatDetector bd = new MusicState.BeatDetector();
        float hit = 0f;
        for (int i = 0; i < 40; i++)
            bd.feed(0.05f, i * 23L); // steady low energy
        hit = bd.feed(0.30f, 1000L); // drum hit: peak
        ok(hit >= 0.6f, "beat detector fires on low-band peak");
        ok(bd.feed(0.32f, 1050L) == 0f,
                "beat refractory: one hit one wave");
        for (int i = 0; i < 40; i++) bd.feed(0.05f, 1100 + i * 23L);
        ok(bd.feed(0.28f, 2200L) >= 0.6f,
                "beat detector fires again after gap");
        ok(bd.feed(0.01f, 3000L) == 0f,
                "beat detector quiet on silence");
        // lowBandEnergy: strong low bin vs silent fft
        byte[] fft = new byte[1024];
        ok(MusicState.lowBandEnergy(fft, 44100) == 0f,
                "lowBandEnergy silent = 0");
        fft[2 * 3] = 100; fft[2 * 3 + 1] = 60; // ~129Hz bin
        ok(MusicState.lowBandEnergy(fft, 44100) > 0.05f,
                "lowBandEnergy hears drum bin");
        byte[] hi = new byte[1024];
        hi[2 * 300] = 120; // high freq only
        ok(MusicState.lowBandEnergy(hi, 44100) == 0f,
                "lowBandEnergy ignores high freq");
        // external beats: spawnBeat strength, no simulation
        MusicState.SonicFx fx2 = new MusicState.SonicFx();
        fx2.update(0.016f, true, 1f, 1.59f, false);
        ok(fx2.ringCount() == 0,
                "sonic real mode: no simulated beats");
        fx2.spawnBeat(1.2f); fx2.spawnBeat(0.7f);
        // v2.41: each wave plays to completion — hits coexist,
        // a new hit never restarts a live frame （一直在跳）
        ok(fx2.ringCount() == 2 && fx2.spawnedTotal == 2
                && MusicState.SONIC_MAX_RINGS == 4,
                "sonic waves coexist, hit does not restart");
        for (int i = 0; i < 30; i++)
            fx2.update(0.016f, true, 1f, 1.59f, false);
        float progBefore = fx2.ringProgress(0);
        fx2.spawnBeat(1f);
        ok(progBefore > 0.1f
                && fx2.ringProgress(0) >= progBefore
                && fx2.ringCount() == 3,
                "sonic old wave keeps playing, new wave added");
        // cap: flooding hits never exceeds max, oldest recycled
        for (int i = 0; i < 12; i++) fx2.spawnBeat(1f);
        ok(fx2.ringCount() == MusicState.SONIC_MAX_RINGS,
                "sonic wave count capped at max");
        // all waves eventually finish on their own
        for (int i = 0; i < 300; i++)
            fx2.update(0.016f, true, 1f, 1.59f, false);
        ok(fx2.ringCount() == 0,
                "sonic every wave plays to completion");
        // v2.40 speed slider: monotonic, default faster than
        // the old fixed 1.7s, high speed finishes sooner
        ok(MusicState.sonicSpeedScale(0)
                < MusicState.sonicSpeedScale(65)
                && MusicState.sonicSpeedScale(65)
                < MusicState.sonicSpeedScale(100)
                && MusicState.sonicSpeedScale(
                        MusicState.SONIC_SPEED_DEFAULT) > 1.4f
                && MusicState.sonicSpeedScale(-9) > 0f
                && MusicState.sonicSpeedScale(999) < 4f,
                "sonic speed scale monotonic + sane");
        MusicState.SonicFx fxSlow = new MusicState.SonicFx();
        MusicState.SonicFx fxFast = new MusicState.SonicFx();
        fxSlow.spawnBeat(1f); fxFast.spawnBeat(1f);
        for (int i = 0; i < 60; i++) {
            fxSlow.update(0.016f, true, 1f, 1.59f, false,
                    MusicState.sonicSpeedScale(0));
            fxFast.update(0.016f, true, 1f, 1.59f, false,
                    MusicState.sonicSpeedScale(100));
        }
        ok(fxFast.ringCount() == 0 && fxSlow.ringCount() == 1,
                "sonic speed slider: fast frame done, slow alive");
        // v2.40 glow separate clock: advances with no beats,
        // beat restart + clear never reset it, paused slower
        MusicState.SonicFx fxG = new MusicState.SonicFx();
        for (int i = 0; i < 60; i++)
            fxG.update(0.016f, true, 1f, 1.59f, false);
        float gt1 = fxG.glowTime();
        fxG.spawnBeat(1f);
        ok(gt1 > 0.8f && fxG.glowTime() == gt1,
                "sonic glow own clock, beat does not reset it");
        fxG.clear();
        ok(fxG.ringCount() == 0 && fxG.glowTime() == gt1,
                "sonic clear drops frame, glow keeps floating");
        float gt2 = fxG.glowTime();
        for (int i = 0; i < 60; i++)
            fxG.update(0.016f, false, 0f, 1.59f, false);
        ok(fxG.glowTime() > gt2
                && fxG.glowTime() - gt2 < gt1,
                "sonic glow paused floats slower, still separate");
        // v2.40 detector more sensitive: weaker hit fires,
        // stats counted
        MusicState.BeatDetector bd2 = new MusicState.BeatDetector();
        for (int i = 0; i < 40; i++) bd2.feed(0.05f, i * 23L);
        ok(bd2.feed(0.085f, 1000L) >= 0.6f,
                "beat detector catches weaker drum hit");
        ok(bd2.hits == 1 && bd2.feeds == 41
                && bd2.peakEnergy >= 0.085f,
                "beat detector hit-rate stats counted");
        // v2.40 per-song adaptive: loud song baseline raises
        // the bar (same absolute bump no longer fires), a
        // proportionally bigger hit still does; songReset
        // relearns a quiet song's weak hits
        MusicState.BeatDetector bdLoud =
                new MusicState.BeatDetector();
        for (int i = 0; i < 80; i++)
            bdLoud.feed(0.40f + (i % 3) * 0.02f, i * 23L);
        ok(bdLoud.feed(0.47f, 3000L) == 0f,
                "loud song: small bump under its own bar");
        ok(bdLoud.feed(0.75f, 3400L) >= 0.6f,
                "loud song: real hit over its own bar fires");
        bdLoud.songReset();
        for (int i = 0; i < 40; i++) bdLoud.feed(0.05f, 4000 + i * 23L);
        ok(bdLoud.feed(0.085f, 5200L) >= 0.6f
                && bdLoud.hits == 1,
                "songReset relearns quiet song weak hit");

        // ---- v2.38 regular border frame + flashlight glow ----
        ok(MusicState.sonicFrameInset01(0f, 1f) < 0.02f
                && MusicState.sonicFrameInset01(0f, 1f) > -0.05f,
                "sonic frame starts on the border");
        ok(MusicState.sonicFrameInset01(0.6f, 1f)
                > MusicState.sonicFrameInset01(0.2f, 1f)
                && MusicState.sonicFrameInset01(1f, 1f)
                > MusicState.sonicFrameInset01(0.6f, 1f),
                "sonic frame travels inward");
        // vibration: early inset oscillates around travel,
        // late vibration damped to near zero
        float vEarly = 0f, vLate = 0f;
        for (float p = 0.02f; p < 0.3f; p += 0.01f) {
            float e = 1f - (1f - p) * (1f - p);
            vEarly = Math.max(vEarly, Math.abs(
                    MusicState.sonicFrameInset01(p, 1.2f)
                    - (-0.012f + (MusicState.SONIC_GLOW_MAX01 + 0.012f) * e)));
        }
        for (float p = 0.8f; p < 1f; p += 0.01f) {
            float e = 1f - (1f - p) * (1f - p);
            vLate = Math.max(vLate, Math.abs(
                    MusicState.sonicFrameInset01(p, 1.2f)
                    - (-0.012f + (MusicState.SONIC_GLOW_MAX01 + 0.012f) * e)));
        }
        ok(vEarly > 0.004f && vLate < vEarly * 0.35f,
                "sonic frame vibration damped");
        // flashlight glow: centre drifts (often off-screen),
        // intensity small + follows amp, finite bad inputs
        boolean offScreen = false, moved = false;
        float[] g0 = MusicState.sonicGlow(0f, 1f, 1.59f);
        for (float ts = 0; ts < 30f; ts += 0.25f) {
            float[] g = MusicState.sonicGlow(ts, 1f, 1.59f);
            if (g[0] < 0f || g[0] > 1f || g[1] < 0f || g[1] > 1f)
                offScreen = true;
            if (Math.abs(g[0] - g0[0]) + Math.abs(g[1] - g0[1])
                    > 0.3f) moved = true;
            ok(g[2] > 0.4f && g[3] > 0f && g[3] < 0.25f,
                    "sonic glow small diffuse");
        }
        ok(offScreen && moved,
                "sonic glow floats from off-screen");
        // v2.39: frame stops at glow max reach, alpha 0 there;
        // glow depth floats but never exceeds max
        ok(Math.abs(MusicState.sonicFrameInset01(1f, 1.4f)
                        - MusicState.SONIC_GLOW_MAX01) < 0.001f
                && MusicState.sonicRingAlpha(1f) == 0f,
                "sonic frame vanishes at glow max reach");
        boolean capped = true, depthFloats = false;
        float dMin = 9f, dMax = 0f;
        for (float pp = 0f; pp <= 1f; pp += 0.02f)
            if (MusicState.sonicFrameInset01(pp, 1.4f)
                    > MusicState.SONIC_GLOW_MAX01 + 0.0001f)
                capped = false;
        for (float ts = 0; ts < 20f; ts += 0.2f) {
            float d = MusicState.sonicGlowDepth01(ts, 1f, 1.59f);
            dMin = Math.min(dMin, d); dMax = Math.max(dMax, d);
            if (d > MusicState.SONIC_GLOW_MAX01) capped = false;
        }
        depthFloats = dMax - dMin > 0.02f;
        ok(capped && depthFloats,
                "sonic glow depth floats within max, frame capped");
        ok(MusicState.sonicGlowDepth01(1f, 0f, 1.59f)
                < MusicState.SONIC_GLOW_MAX01
                && !Float.isNaN(MusicState.sonicGlowDepth01(
                        Float.NaN, 9f, 99f)),
                "sonic glow depth paused shallow + finite");
        float[] gBad = MusicState.sonicGlow(Float.NaN, 9f, 99f);
        ok(!Float.isNaN(gBad[0]) && !Float.isNaN(gBad[3]),
                "sonic glow finite bad inputs");

        // ---- v2.43 corrected sonic sub-styles ----
        // 镜面反射 = original effect (default), 光晕律动 =
        // atom-island perimeter glow; stored ids unchanged
        ok(MusicState.sonicStyleValid(0)
                        == MusicState.SONIC_STYLE_MIRROR
                && MusicState.sonicStyleValid(1)
                        == MusicState.SONIC_STYLE_GLOW
                && MusicState.sonicStyleValid(9)
                        == MusicState.SONIC_STYLE_MIRROR
                && MusicState.sonicStyleValid(-3)
                        == MusicState.SONIC_STYLE_MIRROR,
                "sonic style ids, mirror(original) default");
        float gwPlay = 0f;
        for (float ts = 0; ts < 6f; ts += 0.1f)
            gwPlay = Math.max(gwPlay,
                    MusicState.atomGlowAlpha(ts, 1f, 1.59f));
        ok(gwPlay > 0.55f && gwPlay <= 0.82f
                && MusicState.atomGlowAlpha(1f, 0f, 1.59f) > 0.25f
                && MusicState.atomGlowAlpha(1f, 0f, 1.59f)
                        < gwPlay
                && !Float.isNaN(MusicState.atomGlowAlpha(
                        Float.NaN, 9f, 99f)),
                "atom glow clearly visible, base light, breathing, finite");
        // staggered segments: around the perimeter at one
        // instant values rise/fall out of step, and a fixed
        // segment changes over time; depth stays in bounds
        float segMin = 9f, segMax = 0f;
        boolean depthOk = true;
        for (float x = 0; x < 1f; x += 0.01f) {
            float sg = MusicState.atomGlowSegment01(
                    x, 2.3f, 1f, 1.59f);
            segMin = Math.min(segMin, sg);
            segMax = Math.max(segMax, sg);
            float dd = MusicState.atomGlowSegmentDepth01(
                    x, 2.3f, 1f, 1.59f);
            if (dd < 0.04f
                    || dd > MusicState.SONIC_GLOW_MAX01 + 0.0001f
                    || Float.isNaN(dd)) depthOk = false;
        }
        float segT0 = MusicState.atomGlowSegment01(
                0.2f, 0f, 1f, 1.59f);
        boolean segMoves = false;
        for (float ts = 0; ts < 8f; ts += 0.25f)
            if (Math.abs(MusicState.atomGlowSegment01(
                    0.2f, ts, 1f, 1.59f) - segT0) > 0.15f)
                segMoves = true;
        ok(segMax - segMin > 0.85f && depthOk && segMoves
                && !Float.isNaN(MusicState.atomGlowSegment01(
                        Float.NaN, Float.NaN, 9f, 99f)),
                "atom glow blocks rise/rest wide contrast, depth capped");
        // v2.45 multi-colour translucent palette: hue
        // neighbours, desaturated vs sampled colour, smooth
        // cyclic interpolation, flowing position
        int[] pal = MusicState.glowPalette(0xFF00C8E8);
        boolean palDistinct = pal.length == 5;
        for (int i = 0; i < 5; i++)
            for (int j = i + 1; j < 5; j++)
                if (pal[i] == pal[j]) palDistinct = false;
        int cMid = MusicState.glowPaletteAt(pal, 2.5f);
        ok(palDistinct
                && MusicState.glowPaletteAt(pal, 0f) == pal[0]
                && MusicState.glowPaletteAt(pal, 5f) == pal[0]
                && cMid != pal[2] && cMid != pal[3]
                && MusicState.glowPalettePos(0.9f, 0f)
                        != MusicState.glowPalettePos(0.9f, 4f)
                && MusicState.softenColor(0xFF00C8E8)
                        != 0xFF00C8E8
                && MusicState.glowPalette(0xFF808080).length == 5,
                "glow palette multi-colour gradient, softened");
        // v2.45 silky halo drive: smoothed amp rises/falls
        // gradually, never steps with raw amp
        MusicState.SonicFx fxS = new MusicState.SonicFx();
        fxS.update(0.016f, true, 1f, 1f, false);
        float ga1 = fxS.glowAmp();
        for (int i = 0; i < 120; i++)
            fxS.update(0.016f, true, 1f, 1f, false);
        float ga2 = fxS.glowAmp();
        fxS.update(0.016f, false, 0f, 1f, false);
        ok(ga1 > 0f && ga1 < 0.2f && ga2 > 0.9f
                && fxS.glowAmp() > 0.85f,
                "halo amp smoothed silky rise/fall");
        // v2.45 frequency-band glow: band that rises lights
        // its segment; spectrum bands from synthetic FFT
        byte[] fftC = new byte[1024];
        fftC[2 * 4] = 100; // ~187Hz bin at 48k/1024
        float[] sb = MusicState.spectrumBands(fftC, 48000);
        MusicState.SonicFx fxB = new MusicState.SonicFx();
        float[] lv = new float[MusicState.GLOW_BANDS];
        lv[2] = 1.0f;
        for (int i = 0; i < 60; i++) fxB.feedBands(lv, 0.016f);
        float segHot = fxB.segmentGain(2.5f / 8f, 1f, 1f, 1f);
        float segCold = fxB.segmentGain(6.5f / 8f, 1f, 1f, 1f);
        fxB.feedBands(null, 0.016f);
        ok(sb.length == 8 && sb[2] > 0.1f && fxB.bandsLive() == false
                && segHot > segCold + 0.5f,
                "frequency band rises -> its glow segment rises");
        // corners rounder than the original frame, and stay
        // round travelling inward
        float md = 930f;
        // v2.44: corner = canonical frame corner (0.115 of
        // short side, scaled with the frame) — rounder than
        // the original 0.085 frame, same as tunnel/drum
        ok(Math.abs(MusicState.atomGlowCornerRadius(md, 0f)
                        - md * 0.115f) < 0.01f
                && MusicState.atomGlowCornerRadius(md, 0f)
                        > md * 0.085f
                && MusicState.atomGlowCornerRadius(md, 160f)
                        > Math.max(10f, md * 0.085f - 160f * 0.55f)
                && MusicState.atomGlowCornerRadius(md, 9999f)
                        > 0f
                && !Float.isNaN(MusicState
                        .atomGlowCornerRadius(Float.NaN, -5f)),
                "atom glow corner = canonical, rounder, stays round");
        // v2.44 drum frame scale: border -> glow boundary,
        // inset derived from scale (shape never disagrees)
        ok(MusicState.sonicFrameScale(0f, 1f) > 1f
                && Math.abs(MusicState.sonicFrameScale(1f, 1f)
                        - (1f - MusicState.SONIC_GLOW_MAX01))
                        < 0.001f
                && MusicState.sonicFrameScale(0.6f, 1f)
                        < MusicState.sonicFrameScale(0.2f, 1f)
                && Math.abs(MusicState.sonicFrameInset01(0.5f, 1f)
                        - (1f - MusicState.sonicFrameScale(
                                0.5f, 1f))) < 0.0001f
                && !Float.isNaN(MusicState.sonicFrameScale(
                        Float.NaN, Float.NaN)),
                "sonic frame scale border to glow boundary");
        ok(MusicState.tunnelPhaseStep(0.016f, 0.1f, true, true) < 0f
                && MusicState.tunnelPhaseStep(0.016f, 0.1f,
                        true, false) > 0f
                && MusicState.tunnelPhaseStep(0.016f, 0.1f,
                        false, true) > 0f
                && MusicState.tunnelPhaseStep(-1f, 0.1f,
                        true, true) == 0f,
                "tunnel inward only when sonic + option on");
        // drum likeness: kick low-dominant, vocal mid-dominant
        ok(MusicState.drumLikeness(0.30f, 0.05f, 0.03f) > 0.8f
                && MusicState.drumLikeness(0.08f, 0.35f, 0.10f)
                        == 0f
                && MusicState.drumLikeness(0f, 0f, 0f) == 0f,
                "drum likeness spectral shape");
        // band energies split low/mid/high
        byte[] fftB = new byte[1024];
        fftB[2 * 3] = 100; fftB[2 * 3 + 1] = 60;   // low
        fftB[2 * 40] = 90;                          // ~1.7kHz mid
        fftB[2 * 300] = 80;                         // high
        float[] bands = MusicState.bandEnergies(fftB, 44100);
        ok(bands[0] > 0.05f && bands[1] > 0.03f
                && bands[2] > 0.02f
                && MusicState.bandEnergies(null, 44100)[0] == 0f,
                "band energies low/mid/high split");
        // gated detector: kick fires, other-instrument surge
        // with same low bump does not, weak kick still fires
        MusicState.BeatDetector bdG = new MusicState.BeatDetector();
        for (int i = 0; i < 60; i++)
            bdG.feedFrame(0.05f, 0.04f, 0.02f, i * 23L);
        ok(bdG.feedFrame(0.30f, 0.06f, 0.03f, 2000L) >= 0.6f,
                "gated detector: kick fires");
        for (int i = 0; i < 60; i++)
            bdG.feedFrame(0.05f, 0.04f, 0.02f, 2100 + i * 23L);
        ok(bdG.feedFrame(0.16f, 0.45f, 0.20f, 4000L) == 0f
                && bdG.rejectedOther >= 1,
                "gated detector: vocal/guitar surge rejected");
        for (int i = 0; i < 60; i++)
            bdG.feedFrame(0.05f, 0.04f, 0.02f, 4100 + i * 23L);
        ok(bdG.feedFrame(0.14f, 0.05f, 0.02f, 6000L) >= 0.6f,
                "gated detector: weak kick still fires");
        // sustained bassline: no repeated firing
        MusicState.BeatDetector bdB = new MusicState.BeatDetector();
        int bassHits = 0;
        for (int i = 0; i < 120; i++)
            if (bdB.feedFrame(0.28f, 0.05f, 0.02f, i * 23L) > 0)
                bassHits++;
        ok(bassHits <= 1,
                "gated detector: sustained bass no machine gun");
        // v2.71 onset-flux: dense hits all counted (hit frames
        // no longer raise the baseline), slow swell no fire
        MusicState.BeatDetector bdD = new MusicState.BeatDetector();
        for (int i = 0; i < 60; i++)
            bdD.feedFrame(0.05f, 0.04f, 0.02f, i * 23L);
        int dense = 0;
        for (int kk = 0; kk < 8; kk++) {
            if (bdD.feedFrame(0.30f, 0.06f, 0.03f,
                    2000 + kk * 250L) > 0) dense++;
            for (int i = 1; i <= 4; i++)
                bdD.feedFrame(0.06f, 0.04f, 0.02f,
                        2000 + kk * 250L + i * 50L);
        }
        ok(dense >= 7, "v2.71 dense kicks counted " + dense);
        MusicState.BeatDetector bdS = new MusicState.BeatDetector();
        int swell = 0;
        for (int i = 0; i < 200; i++)
            if (bdS.feedFrame(0.05f + i * 0.0012f, 0.04f, 0.02f,
                    i * 50L) > 0) swell++;
        ok(swell <= 1, "v2.71 slow bass swell no fire " + swell);

        // v2.46 independent flashlight blobs + mirror layers
        boolean blobMove=false, blobSlots=true;
        for(int i=0;i<MusicState.GLOW_BLOB_COUNT;i++){
            float a=MusicState.glowBlobT(i,0f), b=MusicState.glowBlobT(i,3.7f);
            if(Math.abs(a-b)>0.002f) blobMove=true;
            float blobBase=(i+0.5f)/MusicState.GLOW_BLOB_COUNT;
            float d=Math.abs(a-blobBase); d=Math.min(d,1-d);
            if(d>0.03f||a<0f||a>=1f) blobSlots=false;
        }
        ok(blobMove&&blobSlots
            &&MusicState.glowBlobRadius01(1.65f)>MusicState.glowBlobRadius01(0.05f)*1.4f
            &&MusicState.glowBlobRadius01(0.05f)>0.28f
            &&MusicState.glowBlobReach01(1.65f)<0.32f
            &&MusicState.GLOW_BAND01<=0.34f
            &&MusicState.glowBlobAlpha01(1.65f,0.6f)>MusicState.glowBlobAlpha01(0.05f,0.6f)*2f
            &&MusicState.glowBlobAlpha01(0.05f,0.6f)<0.08f
            &&!Float.isNaN(MusicState.glowBlobT(3,Float.NaN)),
            "v2.46 blobs move in slots, risen big/bright resting small/dim");
        // v2.49 centre off-screen, only top cap; brighter +
        // 光晕亮度 slider scale
        ok(MusicState.GLOW_BLOB_OUTWARD>0.5f
            &&MusicState.GLOW_BLOB_OUTWARD<1f
            &&MusicState.glowBlobReach01(1.65f)<=0.32f
            &&MusicState.glowBlobReach01(1.65f)
                <MusicState.glowBlobRadius01(1.65f)*0.5f
            &&MusicState.glowBrightScale(0)
                <MusicState.glowBrightScale(
                    MusicState.GLOW_BRIGHT_DEFAULT)
            &&MusicState.glowBrightScale(
                    MusicState.GLOW_BRIGHT_DEFAULT)>1.2f
            &&MusicState.glowBrightScale(100)
                >MusicState.glowBrightScale(
                    MusicState.GLOW_BRIGHT_DEFAULT)
            &&MusicState.glowBlobAlpha01(1f,0.6f,
                    MusicState.glowBrightScale(100))
                >MusicState.glowBlobAlpha01(1f,0.6f,
                    MusicState.glowBrightScale(0))
            &&MusicState.glowBlobAlpha01(1f,0.6f,
                    MusicState.glowBrightScale(
                        MusicState.GLOW_BRIGHT_DEFAULT))
                >MusicState.glowBlobAlpha01(1f,0.6f)
            &&!Float.isNaN(MusicState.glowBlobAlpha01(
                Float.NaN,Float.NaN,Float.NaN)),
            "v2.49 blob centre off-screen cap only, brightness slider brighter");
        // v2.50 arc chain along all four edges (red lines):
        // rows top/bottom + columns left/right, neighbours
        // overlap even at rest, centres off-screen
        float[][] arcs=MusicState.glowArcLayout(2048f,930f);
        int top=0,bottom=0,left=0,right=0; boolean arcOk=true;
        for(float[] a:arcs){
            if(a[1]==0f)top++; if(a[1]==1f)bottom++;
            if(a[0]==0f)left++; if(a[0]==1f)right++;
            float cx=a[0]*2048f-a[2]*300f*MusicState.GLOW_BLOB_OUTWARD;
            float cy=a[1]*930f-a[3]*300f*MusicState.GLOW_BLOB_OUTWARD;
            if(!(cx<0f||cx>2048f||cy<0f||cy>930f))arcOk=false;
            if(a[4]<0f||a[4]>=1f)arcOk=false;
        }
        ok(arcOk&&top==3&&bottom==3&&left==1&&right==1
            &&arcs.length==MusicState.GLOW_BANDS
            &&MusicState.glowArcSpacing01(2048f,930f)
                <2f*MusicState.glowBlobRadius01(1.90f)
            &&MusicState.glowArcLayout(Float.NaN,0f).length==MusicState.GLOW_BANDS
            &&MusicState.glowBlobAlpha01(0.03f,0.6f)<0.05f,
            "v2.50 glow arcs chain all four edges, overlap, centre off-screen");
        boolean mono=true; float prevS=2f,prevA=2f;
        for(int i=0;i<MusicState.MIRROR_LAYERS;i++){
            float sc=MusicState.mirrorLayerScale(i,0.32f);
            float al=MusicState.mirrorLayerAlpha01(i,0.7f);
            if(sc>=prevS||al>prevA) mono=false;
            prevS=sc;prevA=al;
        }
        ok(mono&&MusicState.MIRROR_LAYERS>=12
            &&MusicState.mirrorLayerScale(0,0.32f)>1f
            &&MusicState.mirrorLayerScale(15,0.32f)<0.9f
            &&!Float.isNaN(MusicState.mirrorLayerScale(3,Float.NaN)),
            "v2.46 mirror golden layers shrink/fade inward");
        // v2.51 分频对比 + 移动: hot band far above cold,
        // simulated segments wide range, arcs travel far
        MusicState.SonicFx fx51=new MusicState.SonicFx();
        float[] lv51=new float[MusicState.GLOW_BANDS];
        for(int i=0;i<lv51.length;i++)lv51[i]=0.30f;
        lv51[2]=1.0f; lv51[6]=0.02f;
        for(int i=0;i<90;i++)fx51.feedBands(lv51,0.016f);
        float hot51=fx51.segmentGain(2.5f/8f,1f,1f,1f);
        float cold51=fx51.segmentGain(6.5f/8f,1f,1f,1f);
        float simMin=9f,simMax=0f;
        for(float x=0;x<1f;x+=0.01f){
            float v=MusicState.atomGlowSegment01(x,2.3f,1f,1.59f);
            simMin=Math.min(simMin,v);simMax=Math.max(simMax,v);
        }
        float driftRange=0f;
        for(int i=0;i<16;i++){
            float mn=9f,mx=-9f;
            for(float t=0;t<20f;t+=0.1f){
                float d=MusicState.glowArcDrift01(i,t);
                mn=Math.min(mn,d);mx=Math.max(mx,d);
            }
            driftRange=Math.max(driftRange,mx-mn);
        }
        ok(hot51>cold51+0.9f&&cold51<0.45f&&hot51>1.2f
            &&simMax-simMin>1.2f&&driftRange>0.7f
            &&MusicState.glowArcOutward01(3,1f)>0.5f
            &&fx51.bandDebug().contains("/")
            &&MusicState.glowBlobRadius01(1.90f)
                >MusicState.glowBlobRadius01(0.05f)*1.9f,
            "v2.51 band contrast wide, sim staggered, arcs travel");
        // v2.69 silent-capture fallback (user: 音波没了，
        // 光晕小了）: real sampling active but FFT all-zero
        // -> after ~2s playing, simulated gains/beats take
        // over at original glow size; real sound resumes
        // real mode; paused silence never engages it
        {
            MusicState.SonicFx fxQ = new MusicState.SonicFx();
            float[] zero = new float[MusicState.GLOW_BANDS];
            for (int i = 0; i < 60; i++)
                fxQ.feedBands(zero, 0.016f, true);
            ok(!fxQ.silentFallback(),
                    "v2.69 brief silence keeps real mode");
            for (int i = 0; i < 120; i++)
                fxQ.feedBands(zero, 0.016f, true);
            float simSeg = fxQ.segmentGain(0.3f, 2.3f, 1f,
                    1.59f);
            ok(fxQ.silentFallback() && !fxQ.bandsLive()
                    && simSeg > 0.2f,
                    "v2.69 silent capture -> simulated glow full size");
            int spawnedQ = 0;
            for (int i = 0; i < 200; i++)
                spawnedQ += fxQ.update(0.016f, true, 1f, 1.59f,
                        fxQ.silentFallback());
            ok(spawnedQ >= 4 && fxQ.ringCount() >= 1,
                    "v2.69 silent capture -> simulated drum waves back");
            float[] loud = new float[MusicState.GLOW_BANDS];
            loud[2] = 0.8f;
            fxQ.feedBands(loud, 0.016f, true);
            ok(!fxQ.silentFallback() && fxQ.bandsLive()
                    && fxQ.silentSeconds() == 0f,
                    "v2.69 real sound resumes real mode");
            MusicState.SonicFx fxP = new MusicState.SonicFx();
            for (int i = 0; i < 400; i++)
                fxP.feedBands(zero, 0.016f, false);
            ok(!fxP.silentFallback(),
                    "v2.69 paused silence no fallback");
            MusicState.SonicFx fxN = new MusicState.SonicFx();
            for (int i = 0; i < 200; i++)
                fxN.feedBands(null, 0.016f, true);
            ok(fxN.silentFallback() && !fxN.bandsLive(),
                    "v2.69 missing bands while playing -> fallback");
        }
        ok(fx51.bandGradient(1.5f/8f,1f,1f,1f)>0.15f
            &&fx51.bandGradient(3.5f/8f,1f,1f,1f)<-0.15f
            &&!Float.isNaN(new MusicState.SonicFx()
                .bandGradient(0.3f,2f,1f,1f)),
            "v2.51 glow slides toward hotter neighbour band");
        // ---- v2.52 lyric stuck fix (user log 2026-12-22:
        // deep-scan stamped source, same line stale) ----
        // inline LRC blob with NO newlines parses per stamp
        String blob = "[00:11.00]first line of the song"
                + "[00:17.00]second line comes around"
                + "[00:23,50]third line singing now";
        ok(MusicState.lyricStampCount(blob) == 3
                && MusicState.parseLyricLines(blob,
                        "Song", "Singer").length == 3,
                "v2.52 inline LRC blob splits at stamps");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(blob), "Song", "Singer",
                null, 24000)[0], "third line singing now",
                "v2.52 inline blob: line at position advances");
        eq(MusicState.pickLyricFromCandidatesRaw(
                java.util.Arrays.asList(blob), "Song", "Singer",
                null, 12000)[0], "first line of the song",
                "v2.52 inline blob: early position first line");
        // literal backslash-n escapes also split
        String esc = "[00:11]alpha line here\\n"
                + "[00:17]bravo line here\\n"
                + "[00:23]charlie line here";
        eq(MusicState.lrcLineAt(esc, "Song", "Singer", 18000),
                "bravo line here",
                "v2.52 escaped-newline LRC line at position");
        // out-of-order stamps do not pin an early line
        ok(MusicState.lyricIndexAt(
                new long[]{11000, 99000, 17000, 23000}, 24000) == 3,
                "v2.52 lyricIndexAt scans past future stamp");
        // notification blob does not pin first line via pickLyric
        ok(MusicState.pickLyric(null, "Song", blob, null,
                "Song", "Singer", null) == null,
                "v2.52 pickLyric skips LRC blob for deep scan");
        // stale position report ignored, real seek accepted
        long[] rb = MusicState.resolvePlaybackBase(
                60000, 1f, 100000, 0, true, 105000, 240000,
                false);
        ok(rb[2] == 1 && rb[0] == 65000,
                "v2.52 stale rewind report ignored");
        long[] rb2 = MusicState.resolvePlaybackBase(
                60000, 1f, 100000, 0, true, 105000, 240000,
                true);
        ok(rb2[2] == 0 && rb2[0] == 0,
                "v2.52 confirmed rewind accepted");
        long[] rb3 = MusicState.resolvePlaybackBase(
                60000, 0f, 100000, 5000, false, 105000, 240000,
                false);
        ok(rb3[2] == 0 && rb3[0] == 5000,
                "v2.52 paused seek accepted");
        long[] rb4 = MusicState.resolvePlaybackBase(
                60000, 1f, 100000, 63000, true, 105000, 240000,
                false);
        ok(rb4[2] == 0 && rb4[0] == 63000,
                "v2.52 normal report accepted");
        // keeper: position-base jump alone is not stale
        MusicState.LyricKeeper k6 = new MusicState.LyricKeeper();
        k6.update("com.luna.music", "Song", "Singer",
                "line shown here", "字段深挖（通知+元数据+会话）",
                0, true, 500000);
        eq(k6.update("com.luna.music", "Song", "Singer",
                "line shown here", "字段深挖（通知+元数据+会话）",
                90000, true, 500500),
                "line shown here",
                "v2.52 base jump keeps line");
        ok(k6.consumeEvent() == null,
                "v2.52 no instant stale event on base jump");
        k6.update("com.luna.music", "Song", "Singer",
                "line shown here", "字段深挖（通知+元数据+会话）",
                110000, true, 521000);
        ok(k6.consumeEvent() != null,
                "v2.52 real stale still logged after 15s+");
        // v2.53: lyrics clear of the progress bar / hill crest
        // design space s=1: waveTop=296, progY=212, lyrTop=92
        float progY = 212f;
        float crest = MusicState.hillProgressCrestMax(1.59f);
        ok(crest > 32f && crest < 34f,
                "v2.53 hill crest max at default sens");
        ok(MusicState.hillProgressCrestMax(99f)
                        == MusicState.hillProgressCrestMax(2.0f)
                && MusicState.hillProgressCrestMax(-1f)
                        == MusicState.hillProgressCrestMax(0.35f),
                "v2.53 crest sens clamped");
        float lyrBottom = MusicState.fullLyricBottomY(
                progY, 1f, 1.59f, true);
        ok(lyrBottom <= progY - crest - 4f + 0.001f,
                "v2.53 lyric bottom above hill crest + gap");
        ok(MusicState.fullLyricBottomY(progY, 1f, 1.59f, false)
                        == progY - 16f,
                "v2.53 plain bar lyric clearance");
        ok(MusicState.fullLyricBottomY(progY, 2f, 1.59f, true)
                        == progY - 2f * (crest + 4f),
                "v2.53 lyric clearance scales with s");
        // scrolling lines: lineH=32, mid centred in the window;
        // the line below current stays clear, the next one
        // (which used to land on the bar) is fully faded out
        float lineH = 32f;
        float midY = (92f + lyrBottom) / 2f;
        ok(MusicState.lyricBottomFade(midY + lineH + 11f,
                        lyrBottom, lineH) > 0.9f,
                "v2.53 line below current fully visible");
        ok(MusicState.lyricBottomFade(midY + 2f * lineH + 11f,
                        lyrBottom, lineH) == 0f,
                "v2.53 second line below never reaches bar");
        ok(midY + 2f * lineH + 7f > progY - crest,
                "v2.53 old layout indeed overlapped crest");
        // mid-scroll: incoming line fades in only once clear
        float fIn = MusicState.lyricBottomFade(
                lyrBottom + 4f, lyrBottom, lineH);
        ok(fIn > 0f && fIn < 1f,
                "v2.53 incoming line partial fade near boundary");
        ok(MusicState.lyricBottomFade(lyrBottom + 16f,
                        lyrBottom, lineH) == 0f
                && MusicState.lyricBottomFade(lyrBottom,
                        lyrBottom, lineH) == 1f,
                "v2.53 fade endpoints");
        // max sensitivity: crest taller, window shrinks, the
        // line below current still mostly visible
        float lyrBottomMax = MusicState.fullLyricBottomY(
                progY, 1f, 2.0f, true);
        float midMax = (92f + lyrBottomMax) / 2f;
        ok(lyrBottomMax < lyrBottom
                && MusicState.lyricBottomFade(
                        midMax + lineH + 11f, lyrBottomMax,
                        lineH) > 0.6f
                && MusicState.lyricBottomFade(
                        midMax + 2f * lineH + 11f, lyrBottomMax,
                        lineH) == 0f,
                "v2.53 max sens still separated");
        // v2.54 网易云: notification title tight combo
        // 「歌名-歌手」, text = current lyric line
        {
            String[] r = MusicState.resolveTitleArtist(
                    "Take Me (To The Moon)", "Take Me (To The Moon)",
                    "Ian Asher/D A N N Y", null, "Ian Asher/D A N N Y",
                    "Take Me (To The Moon)-Ian Asher/D A N N Y",
                    "Where we both fell in love");
            eq(r[0], "Take Me (To The Moon)", "v2.54 netease title");
            eq(r[1], "Ian Asher/D A N N Y", "v2.54 netease artist");
            eq(MusicState.pickLyric(null,
                    "Take Me (To The Moon)-Ian Asher/D A N N Y",
                    "Where we both fell in love", null,
                    r[0], r[1]),
                    "Where we both fell in love",
                    "v2.54 netease noti lyric picked");
            eq(MusicState.pickLyric(null,
                    "Lonely Day (孤寂的日子)-Jurrivh",
                    "纯音乐，请欣赏", null,
                    "Lonely Day (孤寂的日子)", "Jurrivh"),
                    "纯音乐，请欣赏",
                    "v2.54 netease instrumental line shown as-is");
            ok(MusicState.notiTitleMatchesSong(
                    "Take Me (To The Moon)-Ian Asher/D A N N Y",
                    "Take Me (To The Moon)", "Ian Asher/D A N N Y"),
                    "v2.54 media noti title matches song");
            ok(!MusicState.notiTitleMatchesSong(
                    "别的歌-别人", "Take Me (To The Moon)",
                    "Ian Asher/D A N N Y"),
                    "v2.54 other song noti rejected");
            ok(!MusicState.notiTitleMatchesSong(null, "x", "y"),
                    "v2.54 null noti title rejected");
            // hyphenated real title must not split without proof
            String[] r54b = MusicState.resolveTitleArtist(
                    "Spider-Man Theme", null, "某歌手", null, null,
                    "Spider-Man Theme", "风吹过山岗");
            eq(r54b[0], "Spider-Man Theme",
                    "v2.54 hyphen title intact");
            // 汽水 regression: title-field lyric still wins
            String[] r54d = MusicState.resolveTitleArtist(
                    "风吹过山岗", null, null, null, "山岗 — 某歌手",
                    "山岗 — 某歌手", null);
            eq(r54d[0], "山岗", "v2.54 luna title intact");
            eq(r54d[2], "风吹过山岗", "v2.54 luna title lyric intact");
            // v2.55: cache survives island removal, guarded
            ok(MusicState.notiCacheUsable(true, 10*60*1000),
                    "v2.55 matched cache usable 10min");
            ok(!MusicState.notiCacheUsable(true, 31*60*1000),
                    "v2.55 matched cache expires 30min");
            ok(MusicState.notiCacheUsable(false, 60*1000),
                    "v2.55 unmatched cache brief grace");
            ok(!MusicState.notiCacheUsable(false, 3*60*1000),
                    "v2.55 unmatched cache rejected stale");
            ok(MusicState.isKnownMusicPkg("com.netease.cloudmusic"),
                    "v2.55 netease known music pkg");
            ok(MusicState.isKnownMusicPkg("com.luna.music"),
                    "v2.55 luna known music pkg");
            ok(!MusicState.isKnownMusicPkg("com.example.chat"),
                    "v2.55 chat pkg not music");
            ok(!MusicState.isKnownMusicPkg(null),
                    "v2.55 null pkg not music");
            // screenshot case: Moments tight combo + line
            ok(MusicState.notiTitleMatchesSong(
                    "Moments (时光)-Leo Stannard/Kidnap",
                    "Moments (时光)", "Leo Stannard/Kidnap"),
                    "v2.55 Moments noti title matches");
            eq(MusicState.pickLyric(null,
                    "Moments (时光)-Leo Stannard/Kidnap",
                    "纯音乐，请欣赏", null,
                    "Moments (时光)", "Leo Stannard/Kidnap"),
                    "纯音乐，请欣赏",
                    "v2.55 Moments noti line picked");
            // v2.56: rebind escalation (log: granted but
            // listener never bound, requestRebind no-op)
            ok(MusicState.listenerRebindAction(true, true,
                    0, 0, 0, 100000) == MusicState.REBIND_NONE,
                    "v2.56 connected no rebind");
            ok(MusicState.listenerRebindAction(false, false,
                    1000, 0, 0, 100000) == MusicState.REBIND_NONE,
                    "v2.56 ungranted never toggles");
            ok(MusicState.listenerRebindAction(false, true,
                    100000, 0, 0, 100000)
                    == MusicState.REBIND_REQUEST,
                    "v2.56 first unbound requests rebind");
            ok(MusicState.listenerRebindAction(false, true,
                    103000, 100000, 0, 104000)
                    == MusicState.REBIND_NONE,
                    "v2.57 request throttled before toggle window");
            ok(MusicState.listenerRebindAction(false, true,
                    100000, 100000, 0, 104000)
                    == MusicState.REBIND_NONE,
                    "v2.57 unbound 4s not yet toggle");
            ok(MusicState.listenerRebindAction(false, true,
                    100000, 100000, 0, 105000)
                    == MusicState.REBIND_TOGGLE,
                    "v2.57 still unbound 5s toggles component");
            ok(MusicState.listenerRebindAction(false, true,
                    100000, 121000, 121000, 150000)
                    == MusicState.REBIND_NONE,
                    "v2.56 toggle throttled 2min");
            ok(MusicState.listenerRebindAction(false, true,
                    100000, 121000, 121000, 242000)
                    == MusicState.REBIND_TOGGLE,
                    "v2.56 toggle again after 2min");
            // 汽水 regression again after v2.56 changes
            String[] r56 = MusicState.resolveTitleArtist(
                    "风吹过山岗", null, null, null, "山岗 — 某歌手",
                    null, null);
            eq(r56[2], "风吹过山岗",
                    "v2.56 luna title lyric intact");
            // v2.58: system class name / title echo grabbed
            // as lyric (video: MediaStyle, 夢灯籠（梦灯笼）)
            ok(MusicState.isNonLyricText(
                    "android.app.Notification$MediaStyle"),
                    "v2.58 MediaStyle class rejected");
            ok(MusicState.pickLyricFromCandidates(
                    java.util.Arrays.asList(
                            "android.app.Notification$MediaStyle",
                            "夢灯籠（梦灯笼）",
                            "灯笼在夜里轻轻摇晃"),
                    "夢灯籠", "", null) != null
                    && MusicState.pickLyricFromCandidates(
                    java.util.Arrays.asList(
                            "android.app.Notification$MediaStyle",
                            "夢灯籠（梦灯笼）",
                            "灯笼在夜里轻轻摇晃"),
                    "夢灯籠", "", null).contains("灯笼在夜里"),
                    "v2.58 deep scan picks real line");
            eq(MusicState.pickLyric(null,
                    "夢灯籠（梦灯笼）-RADWIMPS",
                    "灯笼在夜里轻轻摇晃", null,
                    "夢灯籠", ""),
                    "灯笼在夜里轻轻摇晃",
                    "v2.58 noti text line wins");
            String[] r58 = MusicState.resolveTitleArtist(
                    "夢灯籠", null, null, null, null,
                    "夢灯籠（梦灯笼）-RADWIMPS",
                    "灯笼在夜里轻轻摇晃");
            eq(r58[1], "RADWIMPS", "v2.58 artist from tight combo");
            ok(r58[2] == null || !r58[2].contains("夢灯籠"),
                    "v2.58 title echo not lyric candidate");
            String[] r58b = MusicState.resolveTitleArtist(
                    "风吹过山岗", null, null, null, "山岗 — 某歌手",
                    null, null);
            eq(r58b[2], "风吹过山岗",
                    "v2.58 luna title lyric intact");
            // v2.59: 网易云 video — artist as title, song
            // title as lyric, singer unknown, noti title
            // 「歌名-歌手」 + text current line
            String[] r59 = MusicState.resolveTitleArtist(
                    "Strangerboi24/Nightcore",
                    "Wasted (Murkish Remix)", null, null,
                    "Strangerboi24/Nightcore",
                    "Wasted (Murkish Remix)-Strangerboi24/Nightcore",
                    "I don't want the money, I just want the molly");
            eq(r59[0], "Wasted (Murkish Remix)",
                    "v2.59 swapped fields: song title");
            eq(r59[1], "Strangerboi24/Nightcore",
                    "v2.59 swapped fields: singer");
            ok(r59[2] == null,
                    "v2.59 song name not lyric candidate");
            eq(MusicState.pickLyric(null,
                    "Wasted (Murkish Remix)-Strangerboi24/Nightcore",
                    "I don't want the money, I just want the molly",
                    null, r59[0], r59[1]),
                    "I don't want the money, I just want the molly",
                    "v2.59 noti text current line picked");
            String[] r59b = MusicState.resolveTitleArtist(
                    "Christopher", "Waterfall", null, null,
                    "Christopher", "Waterfall-Christopher",
                    "Tell you anything");
            eq(r59b[0], "Waterfall", "v2.59 Waterfall title");
            eq(r59b[1], "Christopher", "v2.59 Waterfall singer");
            ok(r59b[2] == null, "v2.59 Waterfall no fake lyric");
            // same-name combo must not hijack
            String[] r59c = MusicState.resolveTitleArtist(
                    "山岗", null, "某歌手", null, "某歌手 — 某歌手",
                    null, null);
            eq(r59c[0], "山岗", "v2.59 same-name combo title kept");
            eq(r59c[1], "某歌手", "v2.59 same-name combo singer kept");
            // reversed Artist-Song combo swapped back
            String[] r59d = MusicState.resolveTitleArtist(
                    "山岗", null, "某歌手", null, "某歌手 - 山岗",
                    null, null);
            eq(r59d[0], "山岗", "v2.59 reversed combo title");
            eq(r59d[1], "某歌手", "v2.59 reversed combo singer");
            ok(MusicState.isNotiComboHalf("Wasted (Murkish Remix)",
                    "Wasted (Murkish Remix)-Strangerboi24/Nightcore",
                    "Strangerboi24/Nightcore", ""),
                    "v2.59 song half detected");
            ok(!MusicState.isNotiComboHalf(
                    "I don't want the money",
                    "Wasted (Murkish Remix)-Strangerboi24/Nightcore",
                    "Wasted (Murkish Remix)",
                    "Strangerboi24/Nightcore"),
                    "v2.59 real line not combo half");
            // 汽水 regression: title-field lyric still wins
            String[] r59e = MusicState.resolveTitleArtist(
                    "风吹过山岗的夜晚", null, null, null,
                    "山岗 — 某歌手", "山岗 — 某歌手", null);
            eq(r59e[0], "山岗", "v2.59 luna title intact");
            eq(r59e[1], "某歌手", "v2.59 luna singer intact");
            eq(r59e[2], "风吹过山岗的夜晚",
                    "v2.59 luna title lyric intact");
        }

        // ---- v2.60 previous-song title as lyric + candDiag60 + 上下句 ----
        {
            String pkg = "com.netease.cloudmusic";
            MusicState.TitleLyricGuard g =
                    new MusicState.TitleLyricGuard();
            // song A playing, title field = its name (echo, but
            // guard alone does not know yet)
            g.accept(pkg, "Last Christmas", "Wham!",
                    null, "Someone special", true, 1000);
            // track change: resolved title new, title field
            // lags with previous song name -> reject at once
            ok(!g.accept(pkg, "How long love u", "Singer",
                    "Last Christmas", "Someone", true, 2000),
                    "v2.60 previous title rejected as lyric");
            ok(g.reason().contains("上一首"),
                    "v2.60 guard reason previous song");
            ok(!g.accept(pkg, "How long love u", "Singer",
                    "Last Christmas", "Someone", true, 3000),
                    "v2.60 blocked for this song");
            // next track, lagging again
            ok(!g.accept(pkg, "夏日漱石", "橘子海",
                    "How long love u", "Into the dust", true, 4000),
                    "v2.60 lagging title rejected again");
            // 汽水： title-field line changes every line, passes
            MusicState.TitleLyricGuard guardLuna =
                    new MusicState.TitleLyricGuard();
            ok(guardLuna.accept("com.luna.music", "记念", "雷雨心",
                    "时间一转眼就过去了三年", null, true, 1000),
                    "v2.60 luna title line passes");
            ok(guardLuna.accept("com.luna.music", "记念", "雷雨心",
                    "一切在我心里开得好皎洁", null, true, 5000),
                    "v2.60 luna next line passes");
            // static title candidate + different noti line
            MusicState.TitleLyricGuard guardStatic =
                    new MusicState.TitleLyricGuard();
            ok(guardStatic.accept(pkg, "Song", "Singer", "Static Name",
                    "real line one", true, 0),
                    "v2.60 static candidate initially passes");
            ok(!guardStatic.accept(pkg, "Song", "Singer", "Static Name",
                    "real line two", true, 13000),
                    "v2.60 static candidate yields to noti text");
            // fingerprint: no content, stable, distinguishes
            String fp = MusicState.lyricFingerprint("Someone");
            ok(fp.contains("len=7") && fp.contains("hash=")
                    && !fp.contains("Someone"),
                    "v2.60 fingerprint has no content");
            ok(fp.equals(MusicState.lyricFingerprint("Someone"))
                    && !fp.equals(MusicState
                            .lyricFingerprint("Someonf")),
                    "v2.60 fingerprint stable/distinct");
            String candDiag60 = MusicState.lyricCandidateDiag("通知正文",
                    "noti:android.text", "Someone", "Someone",
                    42, "选中");
            ok(candDiag60.contains("noti:android.text")
                    && candDiag60.contains("分=42")
                    && candDiag60.contains("判定=选中")
                    && !candDiag60.contains("Someone"),
                    "v2.60 candidate candDiag60 complete, no content");
            // keeper clears old-name lyric on title change
            MusicState.LyricKeeper k7 =
                    new MusicState.LyricKeeper();
            eq(k7.update(pkg, "Last Christmas", "Wham!",
                    "Last Christmas", "标题字段歌词句",
                    1000, true, 1000),
                    "Last Christmas", "v2.60 keeper setup");
            ok(k7.update(pkg, "How long love u", "Singer",
                    null, "", 0, true, 2000) == null,
                    "v2.60 keeper clears old name on song change");
            // 上下句 blob60 harvested regardless of winner
            String blob60 = "[00:01.00]时间一转眼就过去了三年\n"
                    + "[00:05.00]一切在我心里开得好皎洁\n"
                    + "[00:09.00]现在倒计时也不剩几天";
            String[] bl = MusicState.pickLyricBlob(
                    java.util.Arrays.asList("记念", blob60),
                    "记念", "雷雨心", "一切在我心里开得好皎洁");
            ok(bl != null && "3".equals(bl[1]),
                    "v2.60 blob60 picked for multi-line");
            ok(MusicState.pickLyricBlob(
                    java.util.Arrays.asList(blob60), "记念", "雷雨心",
                    "完全无关的一句歌词啊") == null,
                    "v2.60 foreign blob60 rejected");
            String[] lines60 = MusicState.parseLyricLines(blob60,
                    "记念", "雷雨心");
            ok(MusicState.lyricIndexForLine(lines60,
                    "一切在我心里开得好皎洁") == 1,
                    "v2.60 index for current line");
            ok(MusicState.lyricIndexForLine(lines60,
                    "一切在我心里开得好皎") == 1,
                    "v2.60 truncated line still indexes");
        }
        // ---- v2.61 previous-track combo + heart ----
        {
            String prevCombo = "漂移的人 (Drifting Man) - Love Me Anymore";
            String[] extra = {"Love Me Anymore",
                    "漂移的人 (Drifting Man)"};
            ok(MusicState.isComboMetadata(prevCombo,
                    "No need to retain", "Shuyuan Garden",
                    extra[0], extra[1]),
                    "v2.61 prev combo is metadata");
            ok(MusicState.isComboMetadata(
                    "江上青山JasonYama - 江上青山JasonYama",
                    "Love Me Anymore", "漂移的人",
                    "江上青山", "JasonYama"),
                    "v2.61 same-half concat combo is metadata");
            ok(!MusicState.isComboMetadata(
                    "I don't wanna - see u anymore",
                    "Song", "Singer", "Prev Song", "Prev Singer"),
                    "v2.61 dash lyric stays usable");
            // notification route: prev combo in text must not
            // beat / pose as the current line
            eq(MusicState.pickLyric(null, "Love Me Anymore",
                    prevCombo, "Can you feel the pressure",
                    "No need to retain", "Shuyuan Garden", null,
                    extra),
                    "Can you feel the pressure",
                    "v2.61 noti prev combo rejected, sub wins");
            ok(MusicState.pickLyric(null, "Love Me Anymore",
                    prevCombo, null, "No need to retain",
                    "Shuyuan Garden", null, extra) == null,
                    "v2.61 noti prev combo alone yields null");
            // resolve route: dash allowance must not adopt it
            String[] rr = MusicState.resolveTitleArtist(
                    "No need to retain", null, "Shuyuan Garden",
                    null, null, "Love Me Anymore", prevCombo,
                    "Love Me Anymore", "漂移的人 (Drifting Man)");
            eq(rr[0], "No need to retain", "v2.61 resolve title");
            ok(rr[2] == null,
                    "v2.61 resolve does not adopt prev combo");
            // deep route
            String[] deep = MusicState
                    .pickLyricFromCandidatesRaw(
                            java.util.Arrays.asList(prevCombo,
                                    "风吹过山岗的夜晚"),
                            "No need to retain", "Shuyuan Garden",
                            null, 1000, extra);
            ok(deep != null && "风吹过山岗的夜晚".equals(deep[0]),
                    "v2.61 deep scan skips prev combo");
            // guard: prev pair retained across reads, combo blocked
            MusicState.TitleLyricGuard g61 =
                    new MusicState.TitleLyricGuard();
            ok(!g61.accept("com.netease.cloudmusic",
                    "Love Me Anymore", "漂移的人 (Drifting Man)",
                    null, null, true, 0), "v2.61 guard setup");
            ok(!g61.accept("com.netease.cloudmusic",
                    "No need to retain", "Shuyuan Garden",
                    prevCombo, null, true, 1000),
                    "v2.61 guard blocks prev combo");
            ok(!g61.accept("com.netease.cloudmusic",
                    "No need to retain", "Shuyuan Garden",
                    prevCombo, null, true, 5000),
                    "v2.61 guard still blocks on later reads");
            eq(g61.prevTitle(), "Love Me Anymore",
                    "v2.61 guard retains prev title");
            // 汽水 regression: changing title-field line passes
            MusicState.TitleLyricGuard gq =
                    new MusicState.TitleLyricGuard();
            ok(gq.accept("com.luna.music", "记念", "雷雨心",
                    "时间一转眼就过去了三年", null, true, 0),
                    "v2.61 qishui line 1 passes");
            ok(gq.accept("com.luna.music", "记念", "雷雨心",
                    "一切在我心里开得好皎洁", null, true, 4000),
                    "v2.61 qishui line 2 passes");
            // keeper clears prev combo on song change
            MusicState.LyricKeeper k61 =
                    new MusicState.LyricKeeper();
            eq(k61.update("com.netease.cloudmusic",
                    "Love Me Anymore", "漂移的人 (Drifting Man)",
                    prevCombo, "标题字段歌词句", 0, true, 0),
                    prevCombo, "v2.61 keeper setup");
            ok(k61.update("com.netease.cloudmusic",
                    "No need to retain", "Shuyuan Garden",
                    null, "", 0, true, 1000) == null,
                    "v2.61 keeper clears prev combo");
        }
        // ---- v2.62 notification extended fields + heart ----
        {
            // 网易云 log shape: title=echo, text=combo, sub empty;
            // current line rides ONE extended field at a time
            String line = "风吹过山岗的夜晚啊";
            String[] labels = {"通知标题", "通知正文", "通知副文本",
                    "通知大文本", "通知信息文本", "通知摘要文本",
                    "通知多行文本", "通知滚动文本"};
            String[] fields = {"noti:android.title",
                    "noti:android.text", "noti:android.subText",
                    "noti:android.bigText", "noti:android.infoText",
                    "noti:android.summaryText",
                    "noti:android.textLines[0]", "noti:tickerText"};
            int[] bonus = {0, 6, 3, 5, 4, 2, 2, 1};
            for (int win = 3; win < 8; win++) {
                String[] vals = {"山岗", "山岗 - 某歌手", null,
                        null, null, null, null, null};
                vals[win] = line;
                String[] pick = MusicState
                        .pickNotificationLyricRaw(vals, bonus,
                                "山岗", "某歌手", null, null);
                ok(pick != null && line.equals(pick[0])
                        && String.valueOf(win).equals(pick[2]),
                        "v2.62 line wins from " + fields[win]);
                // per-field diag verdicts, no content
                for (int i = 0; i < vals.length; i++) {
                    String rej = MusicState
                            .notificationRejectReason(vals[i],
                                    "山岗", "某歌手", null, null);
                    String diag62 = MusicState.lyricCandidateDiag(
                            labels[i], fields[i], vals[i],
                            MusicState.cleanLyric(vals[i], "山岗",
                                    "某歌手", null),
                            rej != null ? -1 : 42,
                            rej != null ? "拒绝:" + rej
                                    : i == win ? "通知组胜出"
                                            : "可用未选");
                    ok(diag62.contains(fields[i])
                            && !diag62.contains(line)
                            && !diag62.contains("山岗 - 某歌手"),
                            "v2.62 diag line " + fields[i]);
                }
                eq(MusicState.notificationRejectReason(vals[0],
                        "山岗", "某歌手", null, null),
                        MusicState.REJECT_ECHO,
                        "v2.62 title echo rejected");
                eq(MusicState.notificationRejectReason(vals[1],
                        "山岗", "某歌手", null, null),
                        MusicState.REJECT_COMBO,
                        "v2.62 text combo rejected");
                eq(MusicState.notificationRejectReason(null,
                        "山岗", "某歌手", null, null),
                        MusicState.REJECT_EMPTY,
                        "v2.62 absent field verdict empty");
            }
            // echo/combo/class-name in extended fields never pose
            String[] bad = {"山岗", "山岗 - 某歌手", null,
                    "山岗 - 某歌手", "某歌手",
                    "android.app.Notification$MediaStyle",
                    "山岗某歌手", "正在播放 山岗"};
            ok(MusicState.pickNotificationLyricRaw(bad, bonus,
                    "山岗", "某歌手", null, null) == null,
                    "v2.62 extended echo/combo/class rejected");
            // previous-track combo in bigText rejected too
            String[] prevBad = {"No need to retain",
                    "No need to retain - Shuyuan Garden", null,
                    "漂移的人 (Drifting Man) - Love Me Anymore",
                    null, null, null, null};
            ok(MusicState.pickNotificationLyricRaw(prevBad, bonus,
                    "No need to retain", "Shuyuan Garden", null,
                    new String[]{"Love Me Anymore",
                            "漂移的人 (Drifting Man)"}) == null,
                    "v2.62 prev combo in bigText rejected");
            // 汽水 shape: notification fields echo/combo only,
            // title-field line untouched (guard passes, no noti)
            String[] luna = {"记念", "记念 - 雷雨心", "雷雨心",
                    "记念 - 雷雨心", null, null, null,
                    "记念 - 雷雨心"};
            ok(MusicState.pickNotificationLyricRaw(luna, bonus,
                    "记念", "雷雨心", null, null) == null,
                    "v2.62 qishui noti fields yield no rival line");
            MusicState.TitleLyricGuard g62 =
                    new MusicState.TitleLyricGuard();
            ok(g62.accept("com.luna.music", "记念", "雷雨心",
                    "时间一转眼就过去了三年", null, true, 1000)
                    && g62.accept("com.luna.music", "记念",
                            "雷雨心", "一切在我心里开得好皎洁",
                            null, true, 5000),
                    "v2.62 qishui title line still passes");
            // textLines: usable line among echoes picked
            String[] lines62 = {"山岗", "山岗 - 某歌手", null,
                    null, null, null, line, null};
            String[] lp = MusicState.pickNotificationLyricRaw(
                    lines62, bonus, "山岗", "某歌手", null, null);
            ok(lp != null && line.equals(lp[0]),
                    "v2.62 textLines line picked");
            // v2.68 five-button row, no overlap, both pages/sizes
            for (float[] cfg : new float[][]{
                    // left,right,centre,s,play,side,small,gap
                    {52, 970, 511, 2.58f, 30, 24, 17, 30},
                    {40, 760, 400, 2.58f, 30, 24, 17, 30},
                    {942, 1919, 1430, 2.58f, 31, 25, 18, 34},
                    {590, 1230, 910, 2.0f, 31, 25, 18, 34},
                    {30, 560, 295, 1.8f, 30, 24, 17, 30}}) {
                float[] c = MusicState.musicControlLayout(
                        cfg[0], cfg[1], cfg[2], cfg[3], cfg[4],
                        cfg[5], cfg[6], cfg[7]);
                float[] centres = {c[0], c[1], c[2], c[3],
                        c[4]};
                float[] radii = {c[7], c[6], c[5], c[6],
                        c[7]};
                ok(c[4] > c[3] && c[3] > c[2],
                        "v2.68 five buttons, vol+ rightmost");
                for (int i = 0; i < 5; i++) {
                    ok(centres[i] - radii[i] >= cfg[0] - 0.01f
                            && centres[i] + radii[i]
                                    <= cfg[1] + 0.01f,
                            "v2.62 control inside row i=" + i);
                    if (i > 0)
                        ok(centres[i] - radii[i]
                                - (centres[i - 1] + radii[i - 1])
                                 >= 9f * cfg[3] * c[8] - 0.01f,
                                "v2.62 control gap clear i=" + i);
                }
                // narrow scatter panel shrinks like v2.61 did;
                // wide rows stay full size
                ok(c[8] > 0.7f,
                        "v2.68 buttons usable size k=" + c[8]);
                // v2.69 original sizes: play > prev/next >
                // volume, exact design radii when k == 1
                // (v2.68 views used play radius for all)
                ok(c[5] > c[6] && c[6] > c[7]
                        && Math.abs(c[5] - cfg[4] * cfg[3] * c[8]) < 0.01f
                        && Math.abs(c[6] - cfg[5] * cfg[3] * c[8]) < 0.01f
                        && Math.abs(c[7] - cfg[6] * cfg[3] * c[8]) < 0.01f
                        && c.length == 9,
                        "v2.69 buttons original radii play/side/vol");
            }
        }
        // ---- v2.63 网易云「歌手 - 专辑」combo hijack ----
        {
            // log/video shape: title+noti title agree on the
            // song, noti text = Artist - Album combo
            String[] r63 = MusicState.resolveTitleArtist(
                    "Let Me Love You", "Let Me Love You",
                    "DJ Snake/Justin Bieber", null,
                    "Running Trax 2017 - Ministry of Sound",
                    "Let Me Love You",
                    "DJ Snake/Justin Bieber - Running Trax 2017"
                            + " - Ministry of Sound",
                    null, null,
                    "Running Trax 2017 - Ministry of Sound");
            eq(r63[0], "Let Me Love You",
                    "v2.63 artist-album combo: song title");
            eq(r63[1], "DJ Snake/Justin Bieber",
                    "v2.63 artist-album combo: singer");
            ok(r63[2] == null,
                    "v2.63 song title not lyric candidate");
            // same shape, subtitle = artist, album unknown
            String[] r63b = MusicState.resolveTitleArtist(
                    "Let Me Love You", null, "wsyuxing", null,
                    "wsyuxing", "Let Me Love You",
                    "wsyuxing - this is what ___ feels like",
                    null, null, null);
            eq(r63b[0], "Let Me Love You",
                    "v2.63 artist-other combo rejected (title)");
            eq(r63b[1], "wsyuxing",
                    "v2.63 artist-other combo rejected (singer)");
            ok(r63b[2] == null,
                    "v2.63 no fake lyric from title field");
            // reversed Artist-Song still swaps back
            String[] r63c = MusicState.resolveTitleArtist(
                    "山岗", null, "某歌手", null, "某歌手 - 山岗",
                    null, null, null, null, "某专辑");
            eq(r63c[0], "山岗", "v2.63 reversed combo title");
            eq(r63c[1], "某歌手", "v2.63 reversed combo singer");
            // 汽水 regression: lyric in title, combo subtitle
            String[] r63d = MusicState.resolveTitleArtist(
                    "时间一转眼就过去了三年", null, "雷雨心", null,
                    "记念 — 雷雨心", "记念 — 雷雨心", null,
                    null, null, "记念专辑");
            eq(r63d[0], "记念", "v2.63 qishui title intact");
            eq(r63d[1], "雷雨心", "v2.63 qishui singer intact");
            eq(r63d[2], "时间一转眼就过去了三年",
                    "v2.63 qishui title lyric intact");
            // 网易云 tight combo + noti line still works
            String[] r63e = MusicState.resolveTitleArtist(
                    "Moments (时光)", "Moments (时光)",
                    "Leo Stannard/Kidnap", null,
                    "Leo Stannard/Kidnap",
                    "Moments (时光)-Leo Stannard/Kidnap",
                    "纯音乐，请欣赏", null, null, "Moments");
            eq(r63e[0], "Moments (时光)",
                    "v2.63 netease tight combo title");
            eq(MusicState.pickLyric(null,
                    "Moments (时光)-Leo Stannard/Kidnap",
                    "纯音乐，请欣赏", null, r63e[0], r63e[1]),
                    "纯音乐，请欣赏",
                    "v2.63 netease noti line still picked");
        }
        {
            // v2.64 NetEase online lyric by song id
            eq(MusicState.neteaseSongId(
                    "com.netease.cloudmusic", "123456789"),
                    "123456789", "v2.64 netease id ok");
            ok(MusicState.neteaseSongId(
                    "com.luna.music", "123456789") == null,
                    "v2.64 qishui no online fetch");
            ok(MusicState.neteaseSongId(
                    "com.netease.cloudmusic", "abc") == null,
                    "v2.64 non-numeric id rejected");
            ok(MusicState.neteaseSongId(
                    "com.netease.cloudmusic", null) == null,
                    "v2.64 null id rejected");
            String json = "{\"lrc\":{\"version\":1,\"lyric\":"
                    + "\"[00:01.00]第一句\\n[00:05.50]第二句"
                    + "\\u4e2d\\n[00:09.00]第三句\"},"
                    + "\"code\":200}";
            String lrc264 = MusicState.extractNeteaseLrc(json);
            ok(lrc264 != null && lrc264.contains("第一句")
                    && lrc264.contains("\n"),
                    "v2.64 lrc extracted unescaped");
            String[] lines264 = MusicState.parseLyricLines(
                    lrc264, "某歌", "某歌手");
            ok(lines264.length == 3, "v2.64 lrc lines parsed");
            long[] times264 = MusicState.parseLyricTimes(
                    lrc264, "某歌", "某歌手");
            ok(MusicState.lyricIndexAt(times264, 6000) == 1,
                    "v2.64 line by position");
            ok(MusicState.extractNeteaseLrc(
                    "{\"nolyric\":true,\"code\":200}") == null,
                    "v2.64 nolyric null");
            ok(MusicState.extractNeteaseLrc(
                    "{\"uncollected\":true}") == null,
                    "v2.64 uncollected null");
            ok(MusicState.extractNeteaseLrc("not json") == null,
                    "v2.64 malformed null");
            ok(MusicState.extractNeteaseLrc(null) == null,
                    "v2.64 null json null");
        }
        // ---- v2.65 qishui song name pinned as lyric ----
        {
            // log shape: TITLE = current line (changes),
            // session extra = whole timed LRC, notification
            // text = constant song name adopted as candidate
            String blob265 = "[00:01.00]first line here\n"
                    + "[00:05.00]second line here\n"
                    + "[00:09.00]third line here\n"
                    + "[00:13.00]fourth line here\n"
                    + "[00:17.00]fifth line here";
            String[] win = MusicState
                    .blobLineOverridingCandidate(
                            java.util.Arrays.asList(
                                    "SongNameX", blob265),
                            "second line here", "Singer",
                            "SongNameX", 10000);
            ok(win != null && "third line here".equals(win[0]),
                    "v2.65 blob line by position beats song name");
            ok(win != null && blob265.equals(win[1]),
                    "v2.65 blob raw returned for lines");
            // candidate already a real line in blob: no override
            ok(MusicState.blobLineOverridingCandidate(
                    java.util.Arrays.asList(blob265),
                    "second line here", "Singer",
                    "third line here", 10000) == null,
                    "v2.65 real line candidate not overridden");
            // title field not in blob (foreign/previous blob)
            ok(MusicState.blobLineOverridingCandidate(
                    java.util.Arrays.asList(blob265),
                    "Unrelated Song", "Singer",
                    "SongNameX", 10000) == null,
                    "v2.65 foreign blob rejected");
            // no blob at all (netease shape): untouched
            ok(MusicState.blobLineOverridingCandidate(
                    java.util.Arrays.asList("SongNameX"),
                    "SongNameX", "Singer",
                    "real current line", 10000) == null,
                    "v2.65 no blob no override");
            // position before first stamp: title-field line
            String[] win0 = MusicState
                    .blobLineOverridingCandidate(
                            java.util.Arrays.asList(blob265),
                            "second line here", "Singer",
                            "SongNameX", 0);
            ok(win0 != null
                    && "second line here".equals(win0[0]),
                    "v2.65 early position uses title-field line");
        }
        // ---- v2.66 display title/artist mapping ----
        {
            String[] lines266 = {"first line here",
                    "I cannot explain, but I think about it",
                    "third line here"};
            // video shape: big title = lyric line, subtitle
            // = whole Song-Artist combo
            String[] f1 = MusicState.fixDisplayNames(
                    "I cannot explain, but I think about it",
                    "pink lemonade \u2014 maxtaylor",
                    null, lines266);
            eq(f1[0], "pink lemonade",
                    "v2.66 song name to big title");
            eq(f1[1], "maxtaylor",
                    "v2.66 singer to subtitle");
            // combo only in pool, artist plain
            String[] f2 = MusicState.fixDisplayNames(
                    "I cannot explain, but I think about it",
                    "maxtaylor",
                    java.util.Arrays.asList(
                            "pink lemonade \u2014 maxtaylor"),
                    lines266);
            eq(f2[0], "pink lemonade",
                    "v2.66 pool combo names song");
            eq(f2[1], "maxtaylor", "v2.66 pool combo singer");
            // real title + Artist-Album combo: no hijack
            String[] f3 = MusicState.fixDisplayNames(
                    "Let Me Love You",
                    "DJ Snake - Running Trax 2017",
                    null, lines266);
            eq(f3[0], "Let Me Love You",
                    "v2.66 netease title not hijacked");
            // title already song, artist combo collapses
            String[] f4 = MusicState.fixDisplayNames(
                    "pink lemonade",
                    "pink lemonade \u2014 maxtaylor",
                    null, lines266);
            eq(f4[0], "pink lemonade", "v2.66 title kept");
            eq(f4[1], "maxtaylor",
                    "v2.66 combo artist collapsed");
            // no blob proof: untouched
            String[] f5 = MusicState.fixDisplayNames(
                    "Some Long Title Here",
                    "pink lemonade \u2014 maxtaylor",
                    null, new String[0]);
            eq(f5[0], "Some Long Title Here",
                    "v2.66 no blob no rename");
            // v2.67 long title with separator: last-sep split
            String[] f6 = MusicState.fixDisplayNames(
                    "I cannot explain, but I think about it",
                    "A Very Long Song Name - Part Two \u2014 Some Singer",
                    null, lines266);
            eq(f6[0], "A Very Long Song Name - Part Two", "v2.67 long title whole");
            eq(f6[1], "Some Singer", "v2.67 artist not remainder");
            String[] f7 = MusicState.fixDisplayNames(
                    "I cannot explain, but I think about it", "",
                    java.util.Arrays.asList("pink lemonade \u2014 maxtaylor"), lines266);
            eq(f7[0], "pink lemonade", "v2.67 pool combo no artist");
            eq(f7[1], "maxtaylor", "v2.67 pool singer no artist");
        }
        System.out.println("MusicStateTest OK (" + checks + " checks)");
    }
}
