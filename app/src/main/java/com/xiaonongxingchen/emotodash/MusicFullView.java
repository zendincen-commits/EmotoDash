package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/**
 * Pure-dashboard music page (v2.14): swipe up from the bottom of
 * the pure dashboard. Left = big album art + title/artist,
 * right = lyrics (scrolling with the current line highlighted
 * only when the metadata really carries timed multi-line
 * lyrics; with a single current line — the 汽水音乐 case — it
 * shows that line big and does not scroll or invent lines),
 * transport controls under the lyrics, seekable progress when
 * the session supports it, and a playback-state-driven thin
 * glowing ripple around all four edges (v2.22, or bottom edge
 * only per Settings; animation only, no audio sampling). The
 * page is fully opaque — the dashboard never shows through.
 * Swipe down or tap ✕ to return.
 */
public class MusicFullView extends View {
    public interface Actions {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onVolume(int dir);
        void onGrantAccess();
        void onSeek(long posMs);
        void onClose();
    }

    public Actions actions;
    public int accent = 0xFF22E6A8;
    public boolean accessGranted = true;
    public boolean hasSession;
    public String title = "", artist = "", appLabel = "", lyric;
    public String[] lyricLines = new String[0];
    public long[] lyricTimes = new long[0];
    public Bitmap art;
    public boolean playing;
    public int fxSens = Sensitivity.DEFAULT_FX; // v2.17
    public boolean canSeek;
    public long durationMs = -1;
    public long positionMs;
    public float speedKmh;
    public int speedDigit = -1; // v2.18 anti-flicker digit (km/h)
    public boolean mph;
    // v2.15: wave glow colour sampled from the album art
    public int waveColorTarget = MusicState.WAVE_FALLBACK;
    /** v2.22: true = ripple around all four edges, false = bottom only. */
    public boolean wavePerimeter = true;
    /** v2.25: MusicFx.PROG_* (default wave-hill) / FX_* border. */
    public int progressStyle = MusicFx.PROG_HILL;
    public int borderEffect = MusicFx.FX_OCEAN;
    public float waveSens = 1.59f; // v2.26 音波灵敏度 scale
    /** v2.31 rectangular perspective tunnel background. */
    public boolean rectTunnel = true;
    /** v2.37 sonic-wave layer: ambient base glow + beat rings. */
    public boolean sonicFx; // v2.39 derived: border==FX_SONIC
    /** v2.37 true while real Visualizer beats feed the rings
     *  (simulated rhythm off); false = simulated / 不用录音. */
    public boolean sonicRealActive;
    public float[] sonicBands; // v2.45 real spectrum
    private int sonicBeatsQueued;
    private float sonicBeatStrength = 1f;
    /** v2.40 音波移动速度 scale (Prefs.musicSonicSpeed). */
    public float sonicSpeed = MusicState.sonicSpeedScale(
            MusicState.SONIC_SPEED_DEFAULT);
    /** v2.43 sonic sub-style (corrected meanings) + tunnel-inward. */
    public int sonicStyle = MusicState.SONIC_STYLE_MIRROR;
    /** v2.49 光晕亮度 scale (Prefs.musicGlowBright). */
    public float glowBright = MusicState.glowBrightScale(
            MusicState.GLOW_BRIGHT_DEFAULT);
    public boolean sonicTunnelInward;
    private final MusicState.SonicFx sonic = new MusicState.SonicFx();
    public void queueSonicBeats(int n, float strength) {
        // v2.40 collapse: at most ONE waiting beat, never a
        // backlog burst on re-enter （重进一股脑全放）
        if (n > 0) {
            sonicBeatsQueued = 1;
            sonicBeatStrength = strength;
        }
    }
    /** Page re-enter: drop live frame + waiting beat. */
    public void resetSonic() {
        sonic.clear();
        sonicBeatsQueued = 0;
    }
    private float tunnelPhase;
    private int waveColor = MusicState.WAVE_FALLBACK;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint ellipPaint =
            new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clipPath = new Path();

    private float unit = 2f;
    private long lastNs;
    private float waveAmp, waveTime;
    private float lyricScroll;      // animated line offset
    private String shownLyric;
    private float lyricAlpha = 1f;
    private float pressScale = 1f;
    private int pressedBtn = -1;
    private boolean seeking;
    private float seekFrac = -1f;

    private static final int B_PREV = 0, B_PLAY = 1, B_NEXT = 2,
            B_VOLDN = 3, B_VOLUP = 4, B_GRANT = 5, B_CLOSE = 6;
    private final RectF[] btns = new RectF[7];
    private final RectF progRect = new RectF();

    public MusicFullView(Context c) {
        super(c);
        for (int i = 0; i < btns.length; i++) btns[i] = new RectF();
        setClickable(true);
    }

    public void advance(long frameNs) {
        float dt = lastNs == 0 ? 0.016f : (frameNs - lastNs) / 1e9f;
        lastNs = frameNs;
        dt = DashMath.clamp(dt, 0.001f, 0.05f);
        waveAmp = MusicState.waveAmpStep(waveAmp, playing, dt,
                Sensitivity.waveRateScale(fxSens));
        waveTime += dt;
        sonicFx = borderEffect == MusicFx.FX_SONIC;
        // v2.42 optional: sonic selected -> tunnel contracts
        // inward, same direction as the drum wave
        tunnelPhase += MusicState.tunnelPhaseStep(dt,
                MusicState.musicTunnelRate(playing, waveAmp,
                        waveSens),
                sonicFx, sonicTunnelInward);
        if (sonicFx) {
            sonic.feedBands(sonicRealActive ? sonicBands
                    : null, dt, playing);
            // v2.69: real capture proven silent -> simulated
            // beats/glow take over so 音波/光晕 never vanish
            sonic.update(dt, playing, waveAmp, waveSens,
                    !sonicRealActive || sonic.silentFallback(),
                    sonicSpeed);
            if (sonicBeatsQueued > 0) {
                sonic.spawnBeat(sonicBeatStrength);
                sonicBeatsQueued = 0;
            }
        } else resetSonic();
        if (tunnelPhase > 1000f) tunnelPhase -= 1000f;
        if (tunnelPhase < -1000f) tunnelPhase += 1000f;
        waveColor = MusicState.lerpColor(waveColor, waveColorTarget,
                1f - (float) Math.exp(-dt * 3f));
        if (lyricAlpha < 1f)
            lyricAlpha = Math.min(1f, lyricAlpha + dt * 3.2f);
        if (pressScale < 1f)
            pressScale = Math.min(1f, pressScale + dt * 6f);
        int idx = currentLyricIndex();
        if (idx >= 0) {
            float diff = idx - lyricScroll;
            lyricScroll += diff * Math.min(1f, dt * 5f);
            if (Math.abs(diff) < 0.01f) lyricScroll = idx;
        }
    }

    private int currentLyricIndex() {
        if (lyricLines == null || lyricLines.length < 2) return -1;
        int idx = MusicState.lyricIndexAt(lyricTimes, positionMs);
        if (idx >= 0) return idx;
        // untimed multi-line: match the current line text if known
        // v2.60: tolerant match — exact equality failed on
        // cleaned/truncated lines and 上下句 collapsed to one
        return MusicState.lyricIndexForLine(lyricLines, lyric);
    }

    private int a(int color, float alpha01) {
        int base = (color >>> 24) & 0xFF;
        return Ui.withAlpha(color,
                (int) (base * DashMath.clamp(alpha01, 0f, 1f)));
    }

    private float fitText(Canvas cv, String str, float x, float y,
                          float size, float maxW, int color, boolean bold,
                          Paint.Align align) {
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        text.setTextAlign(align);
        text.setTextSize(size);
        float tw = text.measureText(str);
        if (tw > maxW && tw > 0)
            text.setTextSize(Math.max(size * 0.5f, size * maxW / tw));
        text.setColor(color);
        text.setShadowLayer(2f * unit, 0f, 1f * unit, 0xB3000000);
        cv.drawText(str, x, y, text);
        text.setShadowLayer(0f, 0f, 0f, 0);
        return tw;
    }

    /** v2.29 centred title/artist with a hard width cap:
     *  over-long names ellipsize ("I don't wanna see u anym…")
     *  at full size instead of shrinking to half size and
     *  still running under the volume- button. */
    private void ellipsizeText(Canvas cv, String str, float x,
                               float y, float size, float maxW,
                               int color, boolean bold) {
        ellipPaint.setTypeface(bold ? Typeface.DEFAULT_BOLD
                : Typeface.DEFAULT);
        ellipPaint.setTextAlign(Paint.Align.CENTER);
        ellipPaint.setTextSize(size);
        float tw0=ellipPaint.measureText(str); if(tw0>maxW&&tw0>0) ellipPaint.setTextSize(Math.max(size*0.62f,size*maxW/tw0)); // v2.67 long names shrink first
        ellipPaint.setColor(color);
        CharSequence shown = TextUtils.ellipsize(str, ellipPaint,
                Math.max(0f, maxW), TextUtils.TruncateAt.END);
        ellipPaint.setShadowLayer(2f * unit, 0f, 1f * unit,
                0xB3000000);
        cv.drawText(shown, 0, shown.length(), x, y, ellipPaint);
        ellipPaint.setShadowLayer(0f, 0f, 0f, 0);
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float s = unit = Math.max(1.6f, h / 360f);
        float alpha = 1f; // v2.22 opaque page, never see-through
        // v2.24: paint alpha left over from the wave pass used to
        // multiply the backdrop gradient -> dashboard ghosted
        // through. Reset every paint and lay a solid base first.
        fill.setAlpha(255);
        stroke.setAlpha(255);
        text.setAlpha(255);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setColor(0xFF050914);
        cv.drawRect(0, 0, w, h, fill);

        // backdrop: blurred/darkened art over deep gradient
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, 0, w, h,
                a(0xFF0A1424, alpha), a(0xFF050914, alpha),
                Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        if (art != null && !art.isRecycled() && hasSession) {
            float scale = Math.max(w / (float) art.getWidth(),
                    h / (float) art.getHeight()) * 1.2f;
            float dw = art.getWidth() * scale, dh = art.getHeight() * scale;
            rect.set(w / 2f - dw / 2f, h / 2f - dh / 2f,
                    w / 2f + dw / 2f, h / 2f + dh / 2f);
            artPaint.setAlpha((int) (70 * alpha));
            cv.drawBitmap(art, null, rect, artPaint);
            fill.setColor(a(0xFF040A14, 0.55f * alpha));
            cv.drawRect(0, 0, w, h, fill);
        }

        // v2.31 rectangular tunnel background, under the edge
        // wave and all content (user: 方框界面加到音乐页面)
        if (rectTunnel)
            MusicFx.drawRectTunnel(cv, stroke, w, h, tunnelPhase,
                    s, waveColor, alpha, waveAmp);
        // v2.35 edge wave drawn LAST (over content, translucent):
        // behind content it was压住/显示不全; band is thinner
        // than the content inset so text/buttons stay clear

        // v2.29 shared layout: pad/leftW/artCx/rx/titleMaxW
        // (titleMaxW keeps long titles off the volume- button)
        float[] layout = MusicState.fullMusicLayout(w, s);
        float pad = layout[0]; // v2.22 clear of layered edge waves
        // header: 音乐 + source + close
        fitText(cv, "音乐", pad, 62f * s, 16f * s, w * 0.3f,
                a(Ui.TEXT, alpha), true, Paint.Align.LEFT);
        if (hasSession && appLabel != null && !appLabel.isEmpty())
            fitText(cv, appLabel, w - pad - 52f * s, 62f * s, 12f * s,
                    w * 0.3f, a(Ui.SUB, alpha), false, Paint.Align.RIGHT);
        float closeR = 19f * s;
        btns[B_CLOSE].set(w - pad - closeR * 2, 40f * s,
                w - pad, 40f * s + closeR * 2);
        drawRoundBtn(cv, B_CLOSE, s, alpha, false);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(2.6f * s);
        stroke.setColor(a(Ui.TEXT, alpha));
        float ccx = btns[B_CLOSE].centerX(), ccy = btns[B_CLOSE].centerY();
        float cr = 7f * s;
        cv.drawLine(ccx - cr, ccy - cr, ccx + cr, ccy + cr, stroke);
        cv.drawLine(ccx + cr, ccy - cr, ccx - cr, ccy + cr, stroke);

        // small speed chip top-centre (riding context kept)
        String spd = Math.round(Util.kmhToDisplay(
                        speedDigit >= 0 ? speedDigit : speedKmh, mph))
                + " " + Util.speedUnit(mph);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(17f * s);
        float spdW = text.measureText(spd) + 34f * s;
        rect.set(w / 2f - spdW / 2f, 40f * s,
                w / 2f + spdW / 2f, 40f * s + 34f * s);
        fill.setColor(a(0xCC0A1424, alpha));
        cv.drawRoundRect(rect, 17f * s, 17f * s, fill);
        stroke.setStrokeWidth(1.2f * s);
        stroke.setColor(a(accent, 0.45f * alpha));
        cv.drawRoundRect(rect, 17f * s, 17f * s, stroke);
        fitText(cv, spd, w / 2f, 40f * s + 23f * s, 17f * s, spdW,
                a(Ui.TEXT, alpha), true, Paint.Align.CENTER);

        if (!accessGranted || !hasSession) {
            float cx = w / 2f, cy = h * 0.40f;
            float artR = Math.min(h * 0.17f, w * 0.14f);
            fill.setShader(new LinearGradient(cx - artR, cy - artR,
                    cx + artR, cy + artR,
                    a(accent, 0.55f * alpha), a(0xFF7B5CFF, 0.55f * alpha),
                    Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, artR, fill);
            fill.setShader(null);
            drawNote(cv, cx, cy, artR * 0.52f,
                    a(0xFFFFFFFF, 0.85f * alpha));
            fitText(cv, !accessGranted
                            ? "开启通知使用权后可控制音乐"
                            : "未检测到正在播放的音乐",
                    cx, cy + artR + 40f * s, 18f * s, w - 2 * pad,
                    a(Ui.TEXT, alpha), true, Paint.Align.CENTER);
            fitText(cv, !accessGranted
                            ? "与红绿灯共用同一个权限，只读正在播放的音乐信息"
                            : "先在音乐 App 里播放一首歌，这里就能切歌了",
                    cx, cy + artR + 66f * s, 13f * s, w - 2 * pad,
                    a(Ui.SUB, alpha), false, Paint.Align.CENTER);
            if (!accessGranted) {
                float bw = Math.min(w - 2 * pad, 240f * s);
                btns[B_GRANT].set(cx - bw / 2f, cy + artR + 86f * s,
                        cx + bw / 2f, cy + artR + 86f * s + 48f * s);
                fill.setColor(a(accent, alpha));
                cv.drawRoundRect(btns[B_GRANT], 24f * s, 24f * s, fill);
                fitText(cv, "开启通知使用权", cx,
                        btns[B_GRANT].centerY() + 6f * s, 16f * s,
                        bw - 20f * s, a(0xFF06231A, alpha), true,
                        Paint.Align.CENTER);
            }
            drawEdgeWave(cv, w, h, s, alpha);
            return;
        }

        // ---- left: big art + title/artist ----
        float waveTop = h - 64f * s;
        float leftW = layout[1];
        float side = Math.min(leftW - pad, h * 0.42f);
        float artCx = layout[2];
        float artTop = 88f * s;
        float artCy = artTop + side / 2f;
        fill.setColor(a(accent, (playing ? 0.34f : 0.18f) * alpha));
        rect.set(artCx - side / 2f - 7f * s, artTop - 7f * s,
                artCx + side / 2f + 7f * s, artTop + side + 7f * s);
        cv.drawRoundRect(rect, 26f * s, 26f * s, fill);
        cv.save();
        clipPath.reset();
        rect.set(artCx - side / 2f, artTop,
                artCx + side / 2f, artTop + side);
        clipPath.addRoundRect(rect, 20f * s, 20f * s,
                Path.Direction.CW);
        cv.clipPath(clipPath);
        if (art != null && !art.isRecycled()) {
            float scale = Math.max(side / art.getWidth(),
                    side / art.getHeight());
            float dw = art.getWidth() * scale, dh = art.getHeight() * scale;
            rect.set(artCx - dw / 2f, artCy - dh / 2f,
                    artCx + dw / 2f, artCy + dh / 2f);
            artPaint.setAlpha((int) (255 * alpha));
            cv.drawBitmap(art, null, rect, artPaint);
        } else {
            fill.setShader(new LinearGradient(artCx - side / 2f, artTop,
                    artCx + side / 2f, artTop + side,
                    a(accent, alpha), a(0xFF7B5CFF, alpha),
                    Shader.TileMode.CLAMP));
            rect.set(artCx - side / 2f, artTop,
                    artCx + side / 2f, artTop + side);
            cv.drawRect(rect, fill);
            fill.setShader(null);
            drawNote(cv, artCx, artCy, side * 0.24f,
                    a(0xFFFFFFFF, 0.92f * alpha));
        }
        cv.restore();
        float ty = artTop + side + 30f * s;
        // v2.29: hard width cap + ellipsis, never under 音量−
        ellipsizeText(cv,
                title == null || title.isEmpty() ? "未知歌曲" : title,
                artCx, ty, 21f * s, layout[4],
                a(Ui.TEXT, alpha), true);
        ellipsizeText(cv,
                artist == null || artist.isEmpty() ? "未知歌手" : artist,
                artCx, ty + 24f * s, 14.5f * s, layout[4],
                a(Ui.SUB, alpha), false);

        // ---- right: lyrics ----
        float rx = layout[3], rRight = w - pad;
        float rcx = (rx + rRight) / 2f;
        float progY = waveTop - 84f * s;
        float lyrTop = 92f * s;
        // v2.53: lyric glyphs stop above the progress crest —
        // the old lyrBottom + lineH cull let the last scrolling
        // line land exactly on the bar (user screenshot:
        // 歌词和进度条重叠了）
        float lyrBottom = MusicState.fullLyricBottomY(progY, s,
                waveSens, progressStyle == MusicFx.PROG_HILL);
        int idx = currentLyricIndex();
        if (idx >= 0 && lyricLines.length >= 2) {
            // timed multi-line: scroll, current highlighted
            float lineH = 32f * s;
            float midY = (lyrTop + lyrBottom) / 2f;
            for (int i = 0; i < lyricLines.length; i++) {
                float y = midY + (i - lyricScroll) * lineH;
                if (y < lyrTop - lineH) continue;
                // baseline is y + 7s, descenders reach ~y + 11s
                float fade = MusicState.lyricBottomFade(
                        y + 11f * s, lyrBottom, lineH);
                if (fade <= 0.02f) continue;
                float dist = Math.abs(i - lyricScroll);
                float la = alpha * fade * DashMath.clamp(
                        1f - dist * 0.28f, 0.12f, 1f);
                boolean cur = i == idx;
                fitText(cv, lyricLines[i], rcx, y + 7f * s,
                        cur ? 21f * s : 16f * s, rRight - rx,
                        a(cur ? MusicState.lyricColor(waveColor) : Ui.TEXT, la), cur,
                        Paint.Align.CENTER);
            }
        } else {
            // single current line only (汽水音乐）: big, no scroll
            String lyr = lyric != null ? lyric
                    : NaviNotificationListener.isConnected()
                        ? "暂无歌词"
                        : NaviNotificationListener.accessGranted()
                            ? "暂无歌词（通知监听重连中）"
                            : "暂无歌词（需开启通知使用权）";
            if (!lyr.equals(shownLyric)) {
                shownLyric = lyr;
                lyricAlpha = 0.15f;
            }
            float midY = (lyrTop + lyrBottom) / 2f;
            fitText(cv, lyr, rcx, midY, 24f * s, rRight - rx,
                    a(lyric != null ? MusicState.lyricColor(waveColor) : Ui.SUB,
                            alpha * lyricAlpha),
                    lyric != null, Paint.Align.CENTER);
            // v2.59: no 「当前歌词句」 caption under the line —
            // it read as a placeholder lyric to the user
        }

        // ---- progress (seekable when the session supports it) ----
        float barL = rx + 44f * s, barR = rRight - 44f * s;
        progRect.set(barL, progY - 16f * s, barR, progY + 16f * s);
        float frac = seeking && seekFrac >= 0f ? seekFrac
                : MusicState.progressFrac(positionMs, durationMs);
        if (progressStyle == MusicFx.PROG_HILL) {
            // v2.25 default: wave-hill progress (video look)
            MusicFx.drawHillProgress(cv, fill, stroke, barL, barR,
                    progY, frac, waveTime, waveAmp, s,
                    waveColor, alpha, waveSens);
        } else {
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeWidth(5f * s);
            stroke.setColor(a(0xFFFFFFFF, 0.18f * alpha));
            cv.drawLine(barL, progY, barR, progY, stroke);
            if (frac >= 0f) {
                stroke.setColor(a(accent, alpha));
                cv.drawLine(barL, progY, barL + (barR - barL) * frac,
                        progY, stroke);
                fill.setColor(a(0xFFFFFFFF, alpha));
                cv.drawCircle(barL + (barR - barL) * frac, progY,
                        (seeking ? 8f : 6f) * s, fill);
            }
        }
        long shownPos = seeking && seekFrac >= 0f && durationMs > 0
                ? (long) (seekFrac * durationMs) : positionMs;
        fitText(cv, MusicState.fmtTime(shownPos), barL - 8f * s,
                progY + 5f * s, 12f * s, 46f * s,
                a(Ui.SUB, alpha), false, Paint.Align.RIGHT);
        fitText(cv, MusicState.fmtTime(durationMs), barR + 8f * s,
                progY + 5f * s, 12f * s, 46f * s,
                a(Ui.SUB, alpha), false, Paint.Align.LEFT);

        // ---- transport controls under the lyrics ----
        float btnCy = waveTop - 34f * s;
        // v2.69: five buttons at their ORIGINAL sizes
        // (play 31 / prev-next 25 / volume 18, gap 34) —
        // v2.68 read ctl[5] (play radius) for every button,
        // enlarging prev/next/volume to play size
        float[] ctl = MusicState.musicControlLayout(rx,
                rRight, rcx, s, 31f, 25f, 18f, 34f);
        float volR = ctl[7];
        setBtn(B_VOLDN, ctl[0], btnCy, volR);
        setBtn(B_PREV, ctl[1], btnCy, ctl[6]);
        setBtn(B_PLAY, ctl[2], btnCy, ctl[5]);
        setBtn(B_NEXT, ctl[3], btnCy, ctl[6]);
        setBtn(B_VOLUP, ctl[4], btnCy, volR);
        drawRoundBtn(cv, B_PREV, s, alpha, false);
        drawPrevNext(cv, btns[B_PREV], true, s, alpha);
        drawRoundBtn(cv, B_PLAY, s, alpha, true);
        if (playing) drawPause(cv, btns[B_PLAY], s, alpha);
        else drawPlay(cv, btns[B_PLAY], s, alpha);
        drawRoundBtn(cv, B_NEXT, s, alpha, false);
        drawPrevNext(cv, btns[B_NEXT], false, s, alpha);
        drawRoundBtn(cv, B_VOLDN, s, alpha, false);
        fitText(cv, "−", btns[B_VOLDN].centerX(), btnCy + 7f * s,
                20f * s, 36f * s, a(Ui.TEXT, alpha), true,
                Paint.Align.CENTER);
        drawRoundBtn(cv, B_VOLUP, s, alpha, false);
        fitText(cv, "+", btns[B_VOLUP].centerX(), btnCy + 7f * s,
                18f * s, 36f * s, a(Ui.TEXT, alpha), true,
                Paint.Align.CENTER);

        drawEdgeWave(cv, w, h, s, alpha); // v2.35 over content
    }

    /** Border effects, unmistakable: OCEAN = filled translucent
     *  bands inset from the edge rolling inward （一层层）;
     *  HILL = layered filled mountain mounds on an off-screen
     *  baseline (v2.29, same language as the progress bar).
     *  Range 四周/仅下方 + 音波灵敏度 in settings. */
    private void drawEdgeWave(Canvas cv, int w, int h, float s,
                              float alpha) {
        if (borderEffect == MusicFx.FX_OFF) return;
        if (borderEffect == MusicFx.FX_SONIC) {
            MusicFx.drawSonicWaves(cv, stroke, w, h, sonic,
                    waveTime, waveAmp, s, waveColor, alpha,
                    waveSens, sonicStyle, glowBright);
        } else if (borderEffect == MusicFx.FX_HILL) {
            MusicFx.drawHillBorder(cv, fill, stroke, w, h, waveTime,
                    waveAmp, s, waveColor, alpha, wavePerimeter,
                    waveSens);
        } else {
            MusicFx.drawOceanBorder(cv, fill, stroke, w, h, waveTime,
                    waveAmp, s, waveColor, alpha, wavePerimeter,
                    waveSens);
        }
    }

    private void setBtn(int id, float cx, float cy, float r) {
        btns[id].set(cx - r, cy - r, cx + r, cy + r);
    }

    private void drawNote(Canvas cv, float cx, float cy, float r,
                          int color) {
        fill.setColor(color);
        cv.save();
        cv.rotate(-18f, cx, cy);
        rect.set(cx - r * 0.55f, cy + r * 0.25f,
                cx + r * 0.05f, cy + r * 0.72f);
        cv.drawOval(rect, fill);
        rect.set(cx - r * 0.02f, cy - r * 0.85f,
                cx + r * 0.10f, cy + r * 0.55f);
        cv.drawRect(rect, fill);
        Path flag = new Path();
        flag.moveTo(cx + r * 0.10f, cy - r * 0.85f);
        flag.quadTo(cx + r * 0.62f, cy - r * 0.70f,
                cx + r * 0.55f, cy - r * 0.25f);
        flag.quadTo(cx + r * 0.35f, cy - r * 0.45f,
                cx + r * 0.10f, cy - r * 0.48f);
        flag.close();
        cv.drawPath(flag, fill);
        cv.restore();
    }

    private void drawRoundBtn(Canvas cv, int id, float s, float alpha,
                              boolean primary) {
        RectF r = btns[id];
        float scale = pressedBtn == id ? pressScale : 1f;
        cv.save();
        cv.scale(scale, scale, r.centerX(), r.centerY());
        fill.setColor(primary ? a(accent, alpha)
                : a(0xCC16263D, alpha));
        cv.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, fill);
        if (!primary) {
            stroke.setStrokeWidth(1.2f * s);
            stroke.setColor(a(accent, 0.4f * alpha));
            cv.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, stroke);
        }
        cv.restore();
    }

    private void drawPlay(Canvas cv, RectF r, float s, float alpha) {
        float cx = r.centerX() + 2.5f * s, cy = r.centerY();
        float t = 11f * s;
        Path p = new Path();
        p.moveTo(cx - t * 0.75f, cy - t);
        p.lineTo(cx - t * 0.75f, cy + t);
        p.lineTo(cx + t, cy);
        p.close();
        fill.setColor(a(0xFF06231A, alpha));
        cv.drawPath(p, fill);
    }

    private void drawPause(Canvas cv, RectF r, float s, float alpha) {
        float cx = r.centerX(), cy = r.centerY();
        fill.setColor(a(0xFF06231A, alpha));
        rect.set(cx - 9f * s, cy - 11f * s, cx - 2.5f * s, cy + 11f * s);
        cv.drawRoundRect(rect, 2.5f * s, 2.5f * s, fill);
        rect.set(cx + 2.5f * s, cy - 11f * s, cx + 9f * s, cy + 11f * s);
        cv.drawRoundRect(rect, 2.5f * s, 2.5f * s, fill);
    }

    private void drawPrevNext(Canvas cv, RectF r, boolean prev,
                              float s, float alpha) {
        float cx = r.centerX(), cy = r.centerY();
        float dir = prev ? -1f : 1f;
        fill.setColor(a(Ui.TEXT, alpha));
        for (int i = 0; i < 2; i++) {
            float ox = cx + dir * (i * 10f - 5f) * s;
            Path p = new Path();
            p.moveTo(ox + dir * 6f * s, cy);
            p.lineTo(ox - dir * 5f * s, cy - 8.5f * s);
            p.lineTo(ox - dir * 5f * s, cy + 8.5f * s);
            p.close();
            cv.drawPath(p, fill);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (canSeek && durationMs > 0 && hasSession
                        && progRect.width() > 0
                        && e.getX() >= progRect.left - 10f * unit
                        && e.getX() <= progRect.right + 10f * unit
                        && e.getY() >= progRect.top - 10f * unit
                        && e.getY() <= progRect.bottom + 10f * unit) {
                    seeking = true;
                    seekFrac = fracAt(e.getX());
                    invalidate();
                    return true;
                }
                pressedBtn = buttonAt(e.getX(), e.getY());
                if (pressedBtn >= 0) {
                    pressScale = 0.88f;
                    invalidate();
                }
                return true; // page owns the stream
            }
            case MotionEvent.ACTION_MOVE:
                if (seeking) {
                    seekFrac = fracAt(e.getX());
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP: {
                if (seeking) {
                    seeking = false;
                    if (actions != null && durationMs > 0)
                        actions.onSeek((long) (seekFrac * durationMs));
                    seekFrac = -1f;
                    invalidate();
                    return true;
                }
                int id = buttonAt(e.getX(), e.getY());
                int was = pressedBtn;
                pressedBtn = -1;
                invalidate();
                if (id >= 0 && id == was && actions != null) {
                    performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    switch (id) {
                        case B_PREV: actions.onPrev(); break;
                        case B_PLAY: actions.onPlayPause(); break;
                        case B_NEXT: actions.onNext(); break;
                        case B_VOLDN: actions.onVolume(-1); break;
                        case B_VOLUP: actions.onVolume(1); break;
                        case B_GRANT: actions.onGrantAccess(); break;
                        case B_CLOSE: actions.onClose(); break;
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressedBtn = -1;
                seeking = false;
                seekFrac = -1f;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private float fracAt(float x) {
        if (progRect.width() <= 0) return 0f;
        float f = (x - progRect.left) / progRect.width();
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    public boolean hitButton(float x, float y) {
        return buttonAt(x, y) >= 0
                || (canSeek && hasSession && progRect.width() > 0
                && x >= progRect.left - 10f * unit
                && x <= progRect.right + 10f * unit
                && y >= progRect.top - 10f * unit
                && y <= progRect.bottom + 10f * unit);
    }

    private int buttonAt(float x, float y) {
        float grow = 8f * unit;
        for (int i = 0; i < btns.length; i++) {
            RectF r = btns[i];
            if (r.width() <= 0) continue;
            if (i == B_GRANT && (accessGranted || hasSession)) continue;
            if (i != B_GRANT && i != B_CLOSE
                    && (!accessGranted || !hasSession)) continue;
            if (x >= r.left - grow && x <= r.right + grow
                    && y >= r.top - grow && y <= r.bottom + grow)
                return i;
        }
        return -1;
    }
}
