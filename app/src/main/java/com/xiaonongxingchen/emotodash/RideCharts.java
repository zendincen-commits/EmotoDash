package com.xiaonongxingchen.emotodash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;
import java.util.Locale;

/**
 * Self-drawn ride-history visuals (v2.16): speed-coloured track plot
 * with start/end markers, direction arrows and a scale bar, plus a
 * simple time-series curve (speed / lean). No map tiles needed, so
 * history works fully offline.
 */
public final class RideCharts {
    private RideCharts() {}

    static final int[] BAND_COLORS = {0xFF35B6FF, 0xFF22E6A8, 0xFFFF7A1A};

    public static class TrackView extends View {
        private List<RideStore.Pt> pts;
        private boolean thumbnail;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        public TrackView(Context c) {
            super(c);
            text.setTypeface(Typeface.DEFAULT_BOLD);
        }

        public void setPoints(List<RideStore.Pt> p, boolean thumb) {
            pts = p;
            thumbnail = thumb;
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float rad = Ui.dp(getContext(), thumbnail ? 12 : 18);
            // panel backdrop + faint grid
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.day ? 0xFFF2F7FB : 0xFF081120);
            oval.set(0, 0, w, h);
            cv.drawRoundRect(oval, rad, rad, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(Ui.withAlpha(Ui.GLASS_EDGE, 0x55));
            int grid = thumbnail ? 4 : 6;
            for (int i = 1; i < grid; i++) {
                cv.drawLine(w * i / (float) grid, 0, w * i / (float) grid, h, paint);
                cv.drawLine(0, h * i / (float) grid, w, h * i / (float) grid, paint);
            }
            paint.setColor(Ui.withAlpha(Ui.GLASS_EDGE, 0xCC));
            cv.drawRoundRect(oval, rad, rad, paint);

            if (pts == null || pts.isEmpty()) {
                text.setColor(Ui.SUB);
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(Ui.dp(getContext(), thumbnail ? 11 : 15));
                cv.drawText(thumbnail ? "无轨迹" : "这条记录没有轨迹点",
                        w / 2f, h / 2f, text);
                if (!thumbnail) {
                    text.setTextSize(Ui.dp(getContext(), 12));
                    cv.drawText("记录时需保持定位，移动中才会保存轨迹",
                            w / 2f, h / 2f + Ui.dp(getContext(), 24), text);
                }
                return;
            }

            int n = pts.size();
            double[] lat = new double[n], lon = new double[n];
            for (int i = 0; i < n; i++) { lat[i] = pts.get(i).lat; lon[i] = pts.get(i).lon; }
            float[][] xy = TrackMath.normalize(lat, lon, thumbnail ? 0.14 : 0.10);
            float[] px = new float[n], py = new float[n];
            for (int i = 0; i < n; i++) { px[i] = xy[i][0] * w; py[i] = xy[i][1] * h; }

            // glow underlay, then speed-coloured segments
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            if (n > 1) {
                paint.setColor(Ui.withAlpha(0xFF35B6FF, 0x33));
                paint.setStrokeWidth(Ui.dp(getContext(), thumbnail ? 5 : 9));
                Path all = new Path();
                all.moveTo(px[0], py[0]);
                for (int i = 1; i < n; i++) all.lineTo(px[i], py[i]);
                cv.drawPath(all, paint);
                paint.setStrokeWidth(Ui.dp(getContext(), thumbnail ? 2.6f : 4.2f));
                for (int i = 1; i < n; i++) {
                    paint.setColor(BAND_COLORS[TrackMath.speedBand(pts.get(i).speedKmh)]);
                    cv.drawLine(px[i - 1], py[i - 1], px[i], py[i], paint);
                }
                // direction arrows along the track
                if (!thumbnail && n > 4) {
                    int arrows = Math.min(6, Math.max(1, n / 12));
                    paint.setStyle(Paint.Style.FILL);
                    for (int a = 1; a <= arrows; a++) {
                        int i = Math.min(n - 1, a * n / (arrows + 1));
                        double ang = Math.atan2(py[i] - py[i - 1], px[i] - px[i - 1]);
                        float s = Ui.dp(getContext(), 7);
                        Path tri = new Path();
                        tri.moveTo(px[i] + (float) Math.cos(ang) * s,
                                py[i] + (float) Math.sin(ang) * s);
                        tri.lineTo(px[i] + (float) Math.cos(ang + 2.5) * s,
                                py[i] + (float) Math.sin(ang + 2.5) * s);
                        tri.lineTo(px[i] + (float) Math.cos(ang - 2.5) * s,
                                py[i] + (float) Math.sin(ang - 2.5) * s);
                        tri.close();
                        paint.setColor(0xFFFFFFFF);
                        cv.drawPath(tri, paint);
                    }
                }
            }
            // start (green) / end (red flag dot)
            float mr = Ui.dp(getContext(), thumbnail ? 4 : 7);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF22E6A8);
            cv.drawCircle(px[0], py[0], mr, paint);
            paint.setColor(0xFFFFFFFF);
            cv.drawCircle(px[0], py[0], mr * 0.45f, paint);
            if (n > 1) {
                paint.setColor(0xFFFF5252);
                cv.drawCircle(px[n - 1], py[n - 1], mr, paint);
                paint.setColor(0xFFFFFFFF);
                cv.drawCircle(px[n - 1], py[n - 1], mr * 0.45f, paint);
            }
            if (thumbnail) return;

            // labels + legend + scale bar
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(Ui.dp(getContext(), 12));
            text.setColor(Ui.TEXT);
            cv.drawText("起", px[0] + mr + 4, py[0] + 4, text);
            if (n > 1) cv.drawText("终", px[n - 1] + mr + 4, py[n - 1] + 4, text);

            float lx = Ui.dp(getContext(), 14), ly = h - Ui.dp(getContext(), 16);
            String[] names = {"慢 <25", "中 25–45", "快 ≥45"};
            text.setTextSize(Ui.dp(getContext(), 11));
            for (int b = 0; b < 3; b++) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dp(getContext(), 3.5f));
                paint.setColor(BAND_COLORS[b]);
                cv.drawLine(lx, ly - Ui.dp(getContext(), 4),
                        lx + Ui.dp(getContext(), 22), ly - Ui.dp(getContext(), 4), paint);
                text.setColor(Ui.SUB);
                cv.drawText(names[b] + " km/h", lx + Ui.dp(getContext(), 27), ly, text);
                lx += Ui.dp(getContext(), 27) + text.measureText(names[b] + " km/h")
                        + Ui.dp(getContext(), 16);
            }
            // scale bar from the track's real span
            double spanM = 0;
            for (int i = 1; i < n; i++)
                spanM = Math.max(spanM, TrackMath.haversineM(
                        pts.get(0).lat, pts.get(0).lon, pts.get(i).lat, pts.get(i).lon));
            double bar = TrackMath.scaleBarM(spanM);
            if (bar > 0 && spanM > 0) {
                float frac = (float) (bar / (spanM * 2.2));
                float bw = Math.min(w * 0.3f, Math.max(Ui.dp(getContext(), 36), w * frac));
                float bx = w - Ui.dp(getContext(), 14) - bw;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dp(getContext(), 3));
                paint.setColor(Ui.TEXT);
                cv.drawLine(bx, ly - Ui.dp(getContext(), 4), bx + bw,
                        ly - Ui.dp(getContext(), 4), paint);
                text.setColor(Ui.SUB);
                text.setTextAlign(Paint.Align.RIGHT);
                cv.drawText(bar >= 1000
                                ? String.format(Locale.CHINA, "%.0f km", bar / 1000)
                                : String.format(Locale.CHINA, "%.0f m", bar),
                        w - Ui.dp(getContext(), 14), ly - Ui.dp(getContext(), 12), text);
                text.setTextAlign(Paint.Align.LEFT);
            }
        }
    }

    /** Time-series curve with area fill; symmetric mode for lean. */
    public static class CurveView extends View {
        private double[] values;      // per-sample value
        private long[] timesMs;       // per-sample time
        private int color = 0xFF22E6A8;
        private boolean symmetric;
        private String unit = "";
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

        public CurveView(Context c) {
            super(c);
            text.setTypeface(Typeface.DEFAULT_BOLD);
        }

        public void setData(double[] v, long[] t, int col, boolean sym, String unit) {
            values = v; timesMs = t; color = col; symmetric = sym; this.unit = unit;
            invalidate();
        }

        public boolean hasData() {
            if (values == null) return false;
            int ok = 0;
            for (double v : values) if (!Double.isNaN(v)) ok++;
            return ok >= 2;
        }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float padL = Ui.dp(getContext(), 8), padR = Ui.dp(getContext(), 8);
            float padT = Ui.dp(getContext(), 16), padB = Ui.dp(getContext(), 8);
            if (!hasData()) {
                text.setColor(Ui.SUB);
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(Ui.dp(getContext(), 12));
                cv.drawText("暂无曲线数据", w / 2f, h / 2f, text);
                return;
            }
            double max = 0, min = symmetric ? 0 : Double.MAX_VALUE;
            for (double v : values) {
                if (Double.isNaN(v)) continue;
                max = Math.max(max, Math.abs(v));
                if (!symmetric) min = Math.min(min, v);
            }
            if (max <= 0) max = 1;
            if (!symmetric && min == Double.MAX_VALUE) min = 0;
            double lo = symmetric ? -max : Math.min(0, min);
            double hi = max;
            if (hi - lo <= 0) hi = lo + 1;
            long t0 = timesMs != null && timesMs.length > 0 ? timesMs[0] : 0;
            long t1 = timesMs != null && timesMs.length > 0
                    ? timesMs[timesMs.length - 1] : values.length;
            if (t1 <= t0) t1 = t0 + 1;

            int[] idx = TrackMath.downsampleIndices(values.length, 240, values);
            Path line = new Path(), area = new Path();
            boolean started = false;
            float zeroY = (float) (padT + (hi - 0) / (hi - lo) * (h - padT - padB));
            for (int i : idx) {
                double v = values[i];
                if (Double.isNaN(v)) { started = false; continue; }
                long t = timesMs != null && i < timesMs.length ? timesMs[i] : i;
                float x = padL + (float) ((t - t0) / (double) (t1 - t0)) * (w - padL - padR);
                float y = (float) (padT + (hi - v) / (hi - lo) * (h - padT - padB));
                if (!started) {
                    line.moveTo(x, y);
                    area.moveTo(x, zeroY);
                    area.lineTo(x, y);
                    started = true;
                } else {
                    line.lineTo(x, y);
                    area.lineTo(x, y);
                }
            }
            area.lineTo(w - padR, zeroY);
            area.close();
            // zero / baseline
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(Ui.withAlpha(Ui.GLASS_EDGE, 0x88));
            cv.drawLine(padL, zeroY, w - padR, zeroY, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.withAlpha(color, 0x2E));
            cv.drawPath(area, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Ui.dp(getContext(), 2.4f));
            paint.setColor(color);
            cv.drawPath(line, paint);
            // peak label
            text.setColor(color);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(Ui.dp(getContext(), 11.5f));
            cv.drawText(String.format(Locale.CHINA, "峰值 %.0f %s", max, unit),
                    padL + 2, Ui.dp(getContext(), 12), text);
        }
    }
}
