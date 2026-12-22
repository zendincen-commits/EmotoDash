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
    private float beadAngle;
    private int waveColor = MusicState.WAVE_FALLBACK;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        if (playing) beadAngle = (beadAngle + dt * 9f) % 360f;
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
        if (lyric != null) {
            for (int i = 0; i < lyricLines.length; i++)
                if (lyric.equals(lyricLines[i])) return i;
        }
        return -1;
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

        float pad = 50f * s; // v2.22 clear of layered edge waves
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
        float leftW = w * 0.42f;
        float side = Math.min(leftW - pad, h * 0.42f);
        boolean beads = MusicFx.beadsOn(borderEffect);
        if (beads) side *= 0.82f; // ring room above the title
        float artCx = pad + leftW / 2f - 6f * s;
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
        if (beads) // v2.25 video look: circular art in bead ring
            clipPath.addCircle(artCx, artCy, side / 2f,
                    Path.Direction.CW);
        else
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
        if (beads) {
            float beadR = side * 0.085f;
            MusicFx.drawBeadRing(cv, fill, stroke, artCx, artCy,
                    side / 2f + beadR * 0.92f, beadR, beadAngle,
                    waveColor, alpha);
        }
        float ty = artTop + side + 30f * s
                + (beads ? side * 0.10f : 0f);
        fitText(cv, title == null || title.isEmpty() ? "未知歌曲" : title,
                artCx, ty, 21f * s, leftW + 10f * s,
                a(Ui.TEXT, alpha), true, Paint.Align.CENTER);
        fitText(cv, artist == null || artist.isEmpty() ? "未知歌手" : artist,
                artCx, ty + 24f * s, 14.5f * s, leftW + 10f * s,
                a(Ui.SUB, alpha), false, Paint.Align.CENTER);

        // ---- right: lyrics ----
        float rx = w * 0.46f, rRight = w - pad;
        float rcx = (rx + rRight) / 2f;
        float lyrTop = 96f * s;
        float lyrBottom = waveTop - 118f * s;
        int idx = currentLyricIndex();
        if (idx >= 0 && lyricLines.length >= 2) {
            // timed multi-line: scroll, current highlighted
            float lineH = 34f * s;
            float midY = (lyrTop + lyrBottom) / 2f;
            for (int i = 0; i < lyricLines.length; i++) {
                float y = midY + (i - lyricScroll) * lineH;
                if (y < lyrTop - lineH || y > lyrBottom + lineH) continue;
                float dist = Math.abs(i - lyricScroll);
                float la = alpha * DashMath.clamp(
                        1f - dist * 0.28f, 0.12f, 1f);
                boolean cur = i == idx;
                fitText(cv, lyricLines[i], rcx, y + 7f * s,
                        cur ? 21f * s : 16f * s, rRight - rx,
                        a(cur ? accent : Ui.TEXT, la), cur,
                        Paint.Align.CENTER);
            }
        } else {
            // single current line only (汽水音乐）: big, no scroll
            String lyr = lyric != null ? lyric : "暂无歌词";
            if (!lyr.equals(shownLyric)) {
                shownLyric = lyr;
                lyricAlpha = 0.15f;
            }
            float midY = (lyrTop + lyrBottom) / 2f;
            fitText(cv, lyr, rcx, midY, 24f * s, rRight - rx,
                    a(lyric != null ? accent : Ui.SUB,
                            alpha * lyricAlpha),
                    lyric != null, Paint.Align.CENTER);
            if (lyric != null)
                fitText(cv, "当前歌词句", rcx, midY + 30f * s, 12f * s,
                        rRight - rx, a(Ui.SUB, 0.8f * alpha), false,
                        Paint.Align.CENTER);
        }

        // ---- progress (seekable when the session supports it) ----
        float progY = waveTop - 84f * s;
        float barL = rx + 44f * s, barR = rRight - 44f * s;
        progRect.set(barL, progY - 16f * s, barR, progY + 16f * s);
        float frac = seeking && seekFrac >= 0f ? seekFrac
                : MusicState.progressFrac(positionMs, durationMs);
        if (progressStyle == MusicFx.PROG_HILL) {
            // v2.25 default: wave-hill progress (video look)
            MusicFx.drawHillProgress(cv, fill, stroke, barL, barR,
                    progY, frac, waveTime, waveAmp, s,
                    waveColor, alpha);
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
        float playR = 31f * s, sideR = 25f * s, gap = 34f * s;
        float volR = 18f * s;
        setBtn(B_PREV, rcx - gap - sideR - playR, btnCy, sideR);
        setBtn(B_PLAY, rcx, btnCy, playR);
        setBtn(B_NEXT, rcx + gap + sideR + playR, btnCy, sideR);
        setBtn(B_VOLDN, rx + volR, btnCy, volR);
        setBtn(B_VOLUP, rRight - volR, btnCy, volR);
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

        drawEdgeWave(cv, w, h, s, alpha);
    }

    /** v2.23 ocean edge waves: THREE thin glowing wave layers
     *  around all four edges with ROUNDED corners, shrinking
     *  layer gaps （外疏内密）, each inner layer paler in colour
     *  and alpha （越来越淡）, brightness gradient flowing along
     *  each line, crests phase-lagged rolling inward like surf.
     *  Bottom-edge-only when the setting says so. Colour sampled
     *  from album art; paused, the stack settles flat.
     *  Playback-state animation only — no audio sampling. */
    private void drawEdgeWave(Canvas cv, int w, int h, float s,
                              float alpha) {
        // v2.25 border effect switch (beads drawn around art)
        if (borderEffect == MusicFx.FX_OFF
                || borderEffect == MusicFx.FX_BEADS) return;
        if (borderEffect == MusicFx.FX_HILL) {
            MusicFx.drawHillBorder(cv, fill, stroke, w, h, waveTime,
                    waveAmp, s, waveColor, alpha, wavePerimeter);
            return;
        }
        if (!wavePerimeter) {
            drawWave(cv, 16f * s, w - 16f * s, h - 10f * s,
                    40f * s, s, alpha);
            return;
        }
        float glow = 0.25f + 0.75f * waveAmp;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        int n = 380;
        for (int layer = MusicState.WAVE_LAYERS - 1; layer >= 0; layer--) {
            float[] lp = MusicState.waveLayerParams(layer);
            float inset = (11f + lp[0] * 9f) * s;
            float cornerR = Math.max(16f * s, 56f * s - inset);
            float ampPx = 6.5f * s * lp[1];
            int col = MusicState.waveLayerColor(waveColor, layer);
            Path line = new Path();
            float[][] pts = new float[n + 1][];
            for (int i = 0; i <= n; i++) {
                pts[i] = MusicState.perimeterWavePoint(
                        i / (float) n, inset, inset, w - inset, h - inset,
                        waveTime - lp[3], waveAmp, ampPx, cornerR);
                if (i == 0) line.moveTo(pts[i][0], pts[i][1]);
                else line.lineTo(pts[i][0], pts[i][1]);
            }
            line.close();
            float la = alpha * lp[2];
            // water-light halo wash (whole rounded loop)
            stroke.setShadowLayer(11f * s, 0f, 0f,
                    a(col, la * 0.85f * glow));
            stroke.setStrokeWidth(7f * s * lp[4]);
            stroke.setColor(a(col, la * 0.14f * glow));
            cv.drawPath(line, stroke);
            stroke.setStrokeWidth(3.6f * s * lp[4]);
            stroke.setColor(a(col, la * 0.38f * glow));
            cv.drawPath(line, stroke);
            // gradient core: segmented, alpha flows along the line
            stroke.setStrokeWidth(1.8f * s * lp[4]);
            int seg = 76;
            for (int k = 0; k < seg; k++) {
                int i0 = k * n / seg, i1 = (k + 1) * n / seg;
                float ga = alpha * MusicState.waveGradientAlpha(
                        layer, (k + 0.5f) / seg, waveTime);
                stroke.setColor(a(col, ga * (0.55f + 0.45f * glow)));
                cv.drawLine(pts[i0][0], pts[i0][1],
                        pts[i1][0], pts[i1][1], stroke);
            }
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
    }

    /** Bottom wave: three layered thin glowing lines, shrinking
     *  gaps, paler inward, gradient alpha flowing along each
     *  line; colour sampled from album art. Animation only. */
    private void drawWave(Canvas cv, float left, float right,
                          float baseY, float maxH, float s, float alpha) {
        float glow = 0.25f + 0.75f * waveAmp;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        int n = 140;
        for (int layer = MusicState.WAVE_LAYERS - 1; layer >= 0; layer--) {
            float[] lp = MusicState.waveLayerParams(layer);
            float midY = baseY - maxH * 0.30f - lp[0] * 9f * s;
            float ampPx = maxH * 0.34f * lp[1];
            int col = MusicState.waveLayerColor(waveColor, layer);
            float[][] pts = new float[n + 1][];
            Path line = new Path();
            for (int i = 0; i <= n; i++) {
                float x01 = i / (float) n;
                float x = left + (right - left) * x01;
                float y = midY + MusicState.waveLineOffsetLayer(x01,
                        waveTime, waveAmp, layer) * ampPx;
                pts[i] = new float[]{x, y};
                if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
            }
            float la = alpha * lp[2];
            stroke.setShadowLayer(10f * s, 0f, 0f,
                    a(col, la * 0.85f * glow));
            stroke.setStrokeWidth(6f * s * lp[4]);
            stroke.setColor(a(col, la * 0.15f * glow));
            cv.drawPath(line, stroke);
            stroke.setStrokeWidth(3.2f * s * lp[4]);
            stroke.setColor(a(col, la * 0.40f * glow));
            cv.drawPath(line, stroke);
            stroke.setStrokeWidth(1.8f * s * lp[4]);
            int seg = 40;
            for (int k = 0; k < seg; k++) {
                int i0 = k * n / seg, i1 = (k + 1) * n / seg;
                float ga = alpha * MusicState.waveGradientAlpha(
                        layer, (k + 0.5f) / seg, waveTime);
                stroke.setColor(a(col, ga * (0.55f + 0.45f * glow)));
                cv.drawLine(pts[i0][0], pts[i0][1],
                        pts[i1][0], pts[i1][1], stroke);
            }
        }
        stroke.setShadowLayer(0f, 0f, 0f, 0);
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
