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
 * Music mini-page (v2.11): swipe left on the speed card/disc.
 * Album art (slowly rotating while playing), title/artist, the
 * current lyric line when the playing app actually provides one,
 * progress, and glove-sized prev/play-pause/next buttons that drive
 * the real playing app via MusicController. Page dots show this is
 * page 2 of the speed card; swipe right returns.
 */
public class MusicView extends View {
    public interface Actions {
        void onPrev();
        void onPlayPause();
        void onNext();
        void onVolume(int dir);
        void onGrantAccess();
    }

    public Actions actions;
    public int accent = 0xFF22E6A8;
    // snapshot fed from MusicController
    public boolean accessGranted = true;
    public boolean hasSession;
    public String title = "", artist = "", appLabel = "", lyric;
    public Bitmap art;
    public boolean playing;
    public int fxSens = Sensitivity.DEFAULT_FX; // v2.17
    public long durationMs = -1;
    public long positionMs;
    /** v2.14: tap album art -> big art fills THIS panel only
     *  (not full screen); tap again restores the round disc. */
    public boolean bigArt;
    public String[] lyricLines = new String[0];
    public long[] lyricTimes = new long[0];
    public boolean canSeek;
    // v2.15: wave glow colour sampled from the album art
    public int waveColorTarget = MusicState.WAVE_FALLBACK;
    /** v2.25: MusicFx.PROG_* / FX_* (mini panel: bottom range). */
    public int progressStyle = MusicFx.PROG_HILL;
    public int borderEffect = MusicFx.FX_OCEAN;
    public float waveSens = 1.59f; // v2.26 音波灵敏度 scale
    /** v2.30: same 四周/仅下方 range as the full page —
     *  the wave runs around the whole mini card. */
    public boolean wavePerimeter = true;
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
    private final TextPaint ellipPaint =
            new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clipPath = new Path();

    private float unit = 2f;
    private float artAngle;
    private long lastNs;
    private String shownLyric;
    private float lyricAlpha = 1f;
    private float pressScale = 1f;
    private int pressedBtn = -1;
    private float waveAmp, waveTime;
    private float bigT; // 0 disc, 1 big art (animated)

    // button ids / hit rects (recomputed each draw)
    private static final int B_PREV = 0, B_PLAY = 1, B_NEXT = 2,
            B_VOLDN = 3, B_VOLUP = 4, B_GRANT = 5;
    private final RectF[] btns = new RectF[6];
    // v2.14: album-art disc hit rect (tap -> full-screen big art)
    private final RectF artRect = new RectF();

    public MusicView(Context c) {
        super(c);
        for (int i = 0; i < btns.length; i++) btns[i] = new RectF();
        setClickable(true);
    }

    public void advance(long frameNs) {
        float dt = lastNs == 0 ? 0.016f : (frameNs - lastNs) / 1e9f;
        lastNs = frameNs;
        dt = DashMath.clamp(dt, 0.001f, 0.05f);
        if (playing) artAngle = (artAngle + dt * 14f) % 360f;
        if (lyricAlpha < 1f)
            lyricAlpha = Math.min(1f, lyricAlpha + dt * 3.2f);
        if (pressScale < 1f)
            pressScale = Math.min(1f, pressScale + dt * 6f);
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
        float bt = bigArt ? 1f : 0f;
        if (bigT != bt)
            bigT = bt > bigT ? Math.min(bt, bigT + dt / 0.32f)
                    : Math.max(bt, bigT - dt / 0.32f);
    }

    /** Mini-panel border (v2.30 around the whole card when
     *  wavePerimeter, else bottom only): same effect/range/
     *  sensitivity as the full music page, clipped to the
     *  card's rounded rect so it hugs the card edge. */
    void drawBorderFx(Canvas cv, int w, int h, float pad, float s,
                      float alpha) {
        if (borderEffect == MusicFx.FX_OFF) return;
        cv.save();
        clipPath.reset();
        rect.set(0, 0, w, h);
        clipPath.addRoundRect(rect, 24f * s, 24f * s,
                Path.Direction.CW);
        cv.clipPath(clipPath);
        if (borderEffect == MusicFx.FX_SONIC) {
            // v2.39 third border effect, not stacked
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
        cv.restore();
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
     *  over-long names ellipsize at full size instead of
     *  shrinking and spilling past the panel edges. */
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
        float alpha = getAlpha();

        // glass card
        rect.set(0, 0, w, h);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, 0, 0, h,
                a(Ui.day ? 0xE6EDF4F9 : 0xE60A1424, alpha),
                a(Ui.day ? 0xD9E2EDF5 : 0xD9060D1A, alpha),
                Shader.TileMode.CLAMP));
        cv.drawRoundRect(rect, 24f * s, 24f * s, fill);
        fill.setShader(null);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.2f * s);
        stroke.setColor(a(accent, 0.35f * alpha));
        cv.drawRoundRect(rect, 24f * s, 24f * s, stroke);
        // v2.31 rectangular tunnel background inside the card,
        // under all content (border wave still drawn last)
        if (rectTunnel) {
            cv.save();
            clipPath.reset();
            rect.set(0, 0, w, h);
            clipPath.addRoundRect(rect, 24f * s, 24f * s,
                    Path.Direction.CW);
            cv.clipPath(clipPath);
            MusicFx.drawRectTunnel(cv, stroke, w, h, tunnelPhase,
                    s, waveColor, alpha, waveAmp);
            cv.restore();
        }

        float cx = w / 2f;
        float pad = 20f * s;

        // header: 音乐 + source app
        fitText(cv, "音乐", pad, 30f * s, 15f * s, w * 0.4f,
                a(Ui.TEXT, alpha), true, Paint.Align.LEFT);
        if (hasSession && appLabel != null && !appLabel.isEmpty())
            fitText(cv, appLabel, w - pad, 30f * s, 11.5f * s, w * 0.45f,
                    a(Ui.SUB, alpha), false, Paint.Align.RIGHT);

        if (!accessGranted) {
            drawEmpty(cv, w, h, s, alpha,
                    "开启通知使用权后可控制音乐",
                    "与红绿灯共用同一个权限，只读正在播放的音乐信息");
            float bw = Math.min(w - 2 * pad, 220f * s);
            float bh = 46f * s;
            btns[B_GRANT].set(cx - bw / 2f, h * 0.58f,
                    cx + bw / 2f, h * 0.58f + bh);
            drawPillButton(cv, btns[B_GRANT], "开启通知使用权", s, alpha);
            drawDots(cv, w, h, s, alpha);
            return;
        }
        if (!hasSession) {
            drawEmpty(cv, w, h, s, alpha,
                    "未检测到正在播放的音乐",
                    "先在音乐 App 里播放一首歌，这里就能切歌了");
            drawDots(cv, w, h, s, alpha);
            return;
        }

        if (bigT > 0.01f) {
            drawBigArt(cv, w, h, s, alpha, cx, pad);
            if (bigT >= 0.99f) return;
            // crossfade: disc layout fades under the growing art
            alpha *= (1f - bigT);
        }

        // album art: rotating disc with breathing glow while playing
        float artR = Math.min(h * 0.155f, w * 0.30f);
        float artCy = 44f * s + artR;
        artRect.set(cx - artR, artCy - artR, cx + artR, artCy + artR);
        float glow = playing ? 0.30f + 0.10f
                * (float) Math.sin(artAngle * Math.PI / 90.0) : 0.16f;
        fill.setColor(a(accent, glow * alpha));
        cv.drawCircle(cx, artCy, artR + 7f * s, fill);
        cv.save();
        clipPath.reset();
        clipPath.addCircle(cx, artCy, artR, Path.Direction.CW);
        cv.clipPath(clipPath);
        if (art != null && !art.isRecycled()) {
            cv.save();
            cv.rotate(artAngle, cx, artCy);
            float d = artR * 2f;
            // cover-crop square into the disc
            int bw = art.getWidth(), bh = art.getHeight();
            float scale = Math.max(d / bw, d / bh);
            float dw = bw * scale, dh = bh * scale;
            rect.set(cx - dw / 2f, artCy - dh / 2f,
                    cx + dw / 2f, artCy + dh / 2f);
            artPaint.setAlpha((int) (255 * alpha));
            cv.drawBitmap(art, null, rect, artPaint);
            cv.restore();
        } else {
            // default art: self-drawn gradient disc + note
            fill.setShader(new LinearGradient(cx - artR, artCy - artR,
                    cx + artR, artCy + artR,
                    a(accent, alpha), a(0xFF7B5CFF, alpha),
                    Shader.TileMode.CLAMP));
            cv.drawCircle(cx, artCy, artR, fill);
            fill.setShader(null);
            drawNote(cv, cx, artCy, artR * 0.52f, a(0xFFFFFFFF, 0.92f * alpha));
        }
        cv.restore();
        // centre hole + ring, like a record
        fill.setColor(a(Ui.day ? 0xFFEDF4F9 : 0xFF0A1424, alpha));
        cv.drawCircle(cx, artCy, artR * 0.16f, fill);
        stroke.setStrokeWidth(1.4f * s);
        stroke.setColor(a(0xFFFFFFFF, 0.35f * alpha));
        cv.drawCircle(cx, artCy, artR, stroke);
        float y = artCy + artR + 28f * s;
        ellipsizeText(cv,
                title == null || title.isEmpty() ? "未知歌曲" : title,
                cx, y, 19f * s, w - 2 * pad,
                a(Ui.TEXT, alpha), true);
        y += 22f * s;
        ellipsizeText(cv,
                artist == null || artist.isEmpty() ? "未知歌手" : artist,
                cx, y, 13f * s, w - 2 * pad,
                a(Ui.SUB, alpha), false);

        // lyric line (real text only; fade on change)
        y += 24f * s;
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
        fitText(cv, lyr, cx, y, 14.5f * s, w - 2 * pad,
                a(lyric != null ? MusicState.lyricColor(waveColor) : Ui.SUB,
                        alpha * lyricAlpha),
                lyric != null, Paint.Align.CENTER);

        // progress
        float progY = h - 102f * s;
        float barL = pad + 38f * s, barR = w - pad - 38f * s;
        float frac = MusicState.progressFrac(positionMs, durationMs);
        if (progressStyle == MusicFx.PROG_HILL) {
            MusicFx.drawHillProgress(cv, fill, stroke, barL, barR,
                    progY, frac, waveTime, waveAmp, s,
                    waveColor, alpha, waveSens);
        } else {
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeWidth(4.5f * s);
            stroke.setColor(a(0xFFFFFFFF, 0.18f * alpha));
            cv.drawLine(barL, progY, barR, progY, stroke);
            if (frac >= 0f) {
                stroke.setColor(a(accent, alpha));
                cv.drawLine(barL, progY, barL + (barR - barL) * frac,
                        progY, stroke);
                fill.setColor(a(0xFFFFFFFF, alpha));
                cv.drawCircle(barL + (barR - barL) * frac, progY,
                        5.5f * s, fill);
            }
        }
        fitText(cv, MusicState.fmtTime(positionMs), barL - 6f * s,
                progY + 4.5f * s, 11f * s, 40f * s,
                a(Ui.SUB, alpha), false, Paint.Align.RIGHT);
        fitText(cv, MusicState.fmtTime(durationMs), barR + 6f * s,
                progY + 4.5f * s, 11f * s, 40f * s,
                a(Ui.SUB, alpha), false, Paint.Align.LEFT);

        // transport controls: glove-sized, scaled to panel width so
        // volume buttons never overlap prev/next on the narrower
        // scatter panel
        float btnCy = h - 54f * s;
        // v2.69: five buttons at their ORIGINAL sizes
        // (play 30 / prev-next 24 / volume 17, gap 30) —
        // v2.68 read ctl[5] for every button (all enlarged
        // to play size) and ctl[9] for k (out of bounds)
        float[] ctl = MusicState.musicControlLayout(pad,
                w - pad, cx, s, 30f, 24f, 17f, 30f);
        float k = ctl[8];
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
        fitText(cv, "−", btns[B_VOLDN].centerX(),
                btnCy + 7f * s * k, 20f * s * k, 34f * s * k,
                a(Ui.TEXT, alpha), true, Paint.Align.CENTER);
        drawRoundBtn(cv, B_VOLUP, s, alpha, false);
        fitText(cv, "+", btns[B_VOLUP].centerX(),
                btnCy + 7f * s * k, 18f * s * k, 34f * s * k,
                a(Ui.TEXT, alpha), true, Paint.Align.CENTER);

        drawBorderFx(cv, w, h, pad, s, alpha * 0.95f);
        drawDots(cv, w, h, s, alpha);
    }

    /** v2.14 big-art mode inside this panel only: square art
     *  fills the panel width, blurred art backdrop, title/lyric
     *  overlaid, controls + wave kept at the panel bottom.
     *  Tap the art again to restore the round disc. */
    private void drawBigArt(Canvas cv, int w, int h, float s,
                            float alpha, float cx, float pad) {
        float t = bigT;
        float a01 = alpha * t;
        // blurred/darkened art backdrop filling the panel
        cv.save();
        clipPath.reset();
        rect.set(0, 0, w, h);
        clipPath.addRoundRect(rect, 24f * s, 24f * s, Path.Direction.CW);
        cv.clipPath(clipPath);
        if (art != null && !art.isRecycled()) {
            float scale = Math.max(w / (float) art.getWidth(),
                    h / (float) art.getHeight()) * 1.15f;
            float dw = art.getWidth() * scale, dh = art.getHeight() * scale;
            rect.set(cx - dw / 2f, h / 2f - dh / 2f,
                    cx + dw / 2f, h / 2f + dh / 2f);
            artPaint.setAlpha((int) (110 * a01));
            cv.drawBitmap(art, null, rect, artPaint);
        }
        fill.setShader(new LinearGradient(0, 0, 0, h,
                a(0x66040A14, a01), a(0xD9040A14, a01),
                Shader.TileMode.CLAMP));
        rect.set(0, 0, w, h);
        cv.drawRect(rect, fill);
        fill.setShader(null);
        // v2.31 tunnel background over the art backdrop too
        if (rectTunnel)
            MusicFx.drawRectTunnel(cv, stroke, w, h, tunnelPhase,
                    s, waveColor, a01, waveAmp);
        cv.restore();

        // big square art, growing from disc size with bigT
        float side = Math.min(w - 2 * pad, h * 0.42f)
                * (0.55f + 0.45f * t);
        float artTop = 34f * s;
        float artCx = cx, artCy = artTop + side / 2f;
        artRect.set(artCx - side / 2f, artTop,
                artCx + side / 2f, artTop + side);
        fill.setColor(a(accent, 0.30f * a01));
        rect.set(artRect.left - 6f * s, artRect.top - 6f * s,
                artRect.right + 6f * s, artRect.bottom + 6f * s);
        cv.drawRoundRect(rect, 22f * s, 22f * s, fill);
        cv.save();
        clipPath.reset();
        clipPath.addRoundRect(artRect, 18f * s, 18f * s,
                Path.Direction.CW);
        cv.clipPath(clipPath);
        if (art != null && !art.isRecycled()) {
            float scale = Math.max(side / art.getWidth(),
                    side / art.getHeight());
            float dw = art.getWidth() * scale, dh = art.getHeight() * scale;
            rect.set(artCx - dw / 2f, artCy - dh / 2f,
                    artCx + dw / 2f, artCy + dh / 2f);
            artPaint.setAlpha((int) (255 * a01));
            cv.drawBitmap(art, null, rect, artPaint);
        } else {
            fill.setShader(new LinearGradient(artRect.left, artRect.top,
                    artRect.right, artRect.bottom,
                    a(accent, a01), a(0xFF7B5CFF, a01),
                    Shader.TileMode.CLAMP));
            cv.drawRect(artRect, fill);
            fill.setShader(null);
            drawNote(cv, artCx, artCy, side * 0.26f,
                    a(0xFFFFFFFF, 0.92f * a01));
        }
        cv.restore();

        float y = artTop + side + 30f * s;
        ellipsizeText(cv,
                title == null || title.isEmpty() ? "未知歌曲" : title,
                cx, y, 20f * s, w - 2 * pad,
                a(Ui.TEXT, a01), true);
        y += 23f * s;
        String sub = (artist == null || artist.isEmpty()
                ? "未知歌手" : artist)
                + (lyric != null ? "  ·  " + lyric : "");
        ellipsizeText(cv, sub, cx, y, 13.5f * s, w - 2 * pad,
                a(lyric != null ? MusicState.lyricColor(waveColor) : Ui.SUB, a01),
                lyric != null);

        // progress + controls stay at the panel bottom
        float progY = h - 102f * s;
        float barL = pad + 38f * s, barR = w - pad - 38f * s;
        float frac = MusicState.progressFrac(positionMs, durationMs);
        if (progressStyle == MusicFx.PROG_HILL) {
            MusicFx.drawHillProgress(cv, fill, stroke, barL, barR,
                    progY, frac, waveTime, waveAmp, s,
                    waveColor, a01, waveSens);
        } else {
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeWidth(4.5f * s);
            stroke.setColor(a(0xFFFFFFFF, 0.18f * a01));
            cv.drawLine(barL, progY, barR, progY, stroke);
            if (frac >= 0f) {
                stroke.setColor(a(accent, a01));
                cv.drawLine(barL, progY, barL + (barR - barL) * frac,
                        progY, stroke);
                fill.setColor(a(0xFFFFFFFF, a01));
                cv.drawCircle(barL + (barR - barL) * frac, progY,
                        5.5f * s, fill);
            }
        }
        fitText(cv, MusicState.fmtTime(positionMs), barL - 6f * s,
                progY + 4.5f * s, 11f * s, 40f * s,
                a(Ui.SUB, a01), false, Paint.Align.RIGHT);
        fitText(cv, MusicState.fmtTime(durationMs), barR + 6f * s,
                progY + 4.5f * s, 11f * s, 40f * s,
                a(Ui.SUB, a01), false, Paint.Align.LEFT);
        float btnCy = h - 54f * s;
        // v2.69: five buttons at their ORIGINAL sizes
        // (play 30 / prev-next 24 / volume 17, gap 30) —
        // v2.68 read ctl[5] for every button (all enlarged
        // to play size) and ctl[9] for k (out of bounds)
        float[] ctl = MusicState.musicControlLayout(pad,
                w - pad, cx, s, 30f, 24f, 17f, 30f);
        float k = ctl[8];
        float volR = ctl[7];
        setBtn(B_VOLDN, ctl[0], btnCy, volR);
        setBtn(B_PREV, ctl[1], btnCy, ctl[6]);
        setBtn(B_PLAY, ctl[2], btnCy, ctl[5]);
        setBtn(B_NEXT, ctl[3], btnCy, ctl[6]);
        setBtn(B_VOLUP, ctl[4], btnCy, volR);
        drawRoundBtn(cv, B_PREV, s, a01, false);
        drawPrevNext(cv, btns[B_PREV], true, s, a01);
        drawRoundBtn(cv, B_PLAY, s, a01, true);
        if (playing) drawPause(cv, btns[B_PLAY], s, a01);
        else drawPlay(cv, btns[B_PLAY], s, a01);
        drawRoundBtn(cv, B_NEXT, s, a01, false);
        drawPrevNext(cv, btns[B_NEXT], false, s, a01);
        drawRoundBtn(cv, B_VOLDN, s, a01, false);
        fitText(cv, "−", btns[B_VOLDN].centerX(),
                btnCy + 7f * s * k, 20f * s * k, 34f * s * k,
                a(Ui.TEXT, a01), true, Paint.Align.CENTER);
        drawRoundBtn(cv, B_VOLUP, s, a01, false);
        fitText(cv, "+", btns[B_VOLUP].centerX(),
                btnCy + 7f * s * k, 18f * s * k, 34f * s * k,
                a(Ui.TEXT, a01), true, Paint.Align.CENTER);
        drawBorderFx(cv, w, h, pad, s, a01 * 0.9f);
        drawDots(cv, w, h, s, a01);
    }

    private void setBtn(int id, float cx, float cy, float r) {
        btns[id].set(cx - r, cy - r, cx + r, cy + r);
    }

    private void drawEmpty(Canvas cv, int w, int h, float s,
                           float alpha, String line1, String line2) {
        float cx = w / 2f;
        float artR = Math.min(h * 0.16f, w * 0.26f);
        float artCy = h * 0.34f;
        fill.setShader(new LinearGradient(cx - artR, artCy - artR,
                cx + artR, artCy + artR,
                a(accent, 0.55f * alpha), a(0xFF7B5CFF, 0.55f * alpha),
                Shader.TileMode.CLAMP));
        cv.drawCircle(cx, artCy, artR, fill);
        fill.setShader(null);
        drawNote(cv, cx, artCy, artR * 0.52f, a(0xFFFFFFFF, 0.85f * alpha));
        fitText(cv, line1, cx, artCy + artR + 34f * s, 16f * s,
                w - 32f * s, a(Ui.TEXT, alpha), true, Paint.Align.CENTER);
        fitText(cv, line2, cx, artCy + artR + 58f * s, 12.5f * s,
                w - 32f * s, a(Ui.SUB, alpha), false, Paint.Align.CENTER);
    }

    private void drawNote(Canvas cv, float cx, float cy, float r,
                          int color) {
        fill.setColor(color);
        // note head + stem + flag (simple eighth note)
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

    private void drawPillButton(Canvas cv, RectF r, String label,
                                float s, float alpha) {
        fill.setColor(a(accent, alpha));
        cv.drawRoundRect(r, r.height() / 2f, r.height() / 2f, fill);
        fitText(cv, label, r.centerX(), r.centerY() + 5.5f * s,
                15f * s, r.width() - 20f * s,
                a(0xFF06231A, alpha), true, Paint.Align.CENTER);
    }

    private void drawRoundBtn(Canvas cv, int id, float s, float alpha,
                              boolean primary) {
        RectF r = btns[id];
        float scale = pressedBtn == id ? pressScale : 1f;
        cv.save();
        cv.scale(scale, scale, r.centerX(), r.centerY());
        fill.setColor(primary ? a(accent, alpha)
                : a(Ui.day ? 0xFFDCE8F2 : 0xFF16263D, alpha));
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
        // double triangle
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

    /** Page dots: speed page / music page (music active). */
    private void drawDots(Canvas cv, int w, int h, float s, float alpha) {
        float cy = h - 14f * s;
        float cx = w / 2f;
        fill.setColor(a(0xFFFFFFFF, 0.35f * alpha));
        cv.drawCircle(cx - 9f * s, cy, 3.2f * s, fill);
        fill.setColor(a(accent, alpha));
        rect.set(cx + 2f * s, cy - 3.2f * s, cx + 16f * s, cy + 3.2f * s);
        cv.drawRoundRect(rect, 3.2f * s, 3.2f * s, fill);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                pressedBtn = buttonAt(e.getX(), e.getY());
                if (pressedBtn >= 0) {
                    pressScale = 0.88f;
                    invalidate();
                    return true;
                }
                // v2.12: consume the whole page — touches here must
                // never fall through to the Gaode map underneath.
                // (Activity dispatch still sees the stream first
                // for swipe-right / tap handling.)
                return true;
            }
            case MotionEvent.ACTION_UP: {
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
                    }
                    return true;
                }
                return was >= 0;
            }
            case MotionEvent.ACTION_CANCEL:
                pressedBtn = -1;
                invalidate();
                return true;
            default:
                return true; // MOVE etc.: page owns the stream
        }
    }

    /** True if a view-local point is on a transport/volume/grant
     *  button (activity lets those presses dispatch normally;
     *  every other point on the page is activity-consumed so the
     *  map never pans under the music page). */
    public boolean hitButton(float x, float y) {
        return buttonAt(x, y) >= 0;
    }

    /** v2.14: view-local point on the album-art disc (tap opens
     *  the full-screen big-art mode). Only with a live session. */
    public boolean hitArt(float x, float y) {
        if (!accessGranted || !hasSession || artRect.width() <= 0)
            return false;
        float grow = 10f * unit;
        return x >= artRect.left - grow && x <= artRect.right + grow
                && y >= artRect.top - grow && y <= artRect.bottom + grow;
    }

    private int buttonAt(float x, float y) {
        float grow = 8f * unit;
        for (int i = 0; i < btns.length; i++) {
            RectF r = btns[i];
            if (r.width() <= 0) continue;
            if (!accessGranted && i != B_GRANT) continue;
            if (accessGranted && !hasSession) continue;
            if (hasSession && i == B_GRANT) continue;
            if (x >= r.left - grow && x <= r.right + grow
                    && y >= r.top - grow && y <= r.bottom + grow)
                return i;
        }
        return -1;
    }
}
