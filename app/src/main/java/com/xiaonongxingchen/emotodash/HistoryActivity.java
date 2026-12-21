package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Ride history (v2.16): richer list cards with track thumbnails and a
 * full detail page — speed-coloured track plot, complete stats grid,
 * speed/lean curves, share / GPX export / delete. Old records without
 * lean/max-G data show "--" honestly instead of invented numbers.
 */
public class HistoryActivity extends Activity {
    private List<RideStore.Ride> rides;
    private BaseAdapter adapter;
    private RideStore.Ride pendingExport;
    private boolean showingDetail;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { buildList(); }
        catch (Throwable t) {
            Toast.makeText(this, "页面打开失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (showingDetail) buildList();
        else super.onBackPressed();
    }

    // ================= list =================
    private void buildList() {
        showingDetail = false;
        Ui.resolveAndApply(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(root, Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        root.addView(Ui.pageHeader(this, "历史骑行", v -> finish()));

        rides = RideStore.get(this).listRides();
        if (rides.isEmpty()) {
            TextView empty = Ui.text(this,
                    "还没有记录。\n在主页点「开始记录」，骑完点「结束」即可保存轨迹。\n"
                            + "记录会保存轨迹、速度与倾角曲线，可在这里回看和导出 GPX。",
                    17, Ui.SUB, false);
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(Ui.dp(this, 5), 1f);
            root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            // totals strip
            double totalM = 0; long totalMs = 0;
            for (RideStore.Ride r : rides) { totalM += r.distanceM; totalMs += r.durationMs; }
            TextView strip = Ui.text(this, String.format(Locale.CHINA,
                    "共 %d 次骑行 · 累计 %s · 总时长 %s",
                    rides.size(), Util.fmtKm(totalM), Util.fmtDuration(totalMs)),
                    14.5f, Ui.ACCENT, true);
            strip.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), 0, Ui.dp(this, 10));
            root.addView(strip);

            ListView list = new ListView(this);
            list.setDividerHeight(Ui.dp(this, 10));
            list.setDivider(null);
            list.setSelector(new android.graphics.drawable.ColorDrawable(0));
            adapter = new BaseAdapter() {
                @Override public int getCount() { return rides.size(); }
                @Override public Object getItem(int i) { return rides.get(i); }
                @Override public long getItemId(int i) { return rides.get(i).id; }
                @Override public View getView(int i, View convert, ViewGroup parent) {
                    return rideCard(rides.get(i));
                }
            };
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, view, pos, id) -> showDetail(rides.get(pos)));
            root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        setContentView(root);
    }

    private View rideCard(RideStore.Ride r) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.pressable(this, 18, Ui.glass(this, 18)));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, Util.fmtDateTime(r.startMs), 17, Ui.TEXT, true));
        TextView dist = Ui.text(this, Util.fmtKm(r.distanceM), 26, Ui.ACCENT, true);
        dist.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        texts.addView(dist);
        texts.addView(Ui.text(this, String.format(Locale.CHINA,
                "时长 %s · 均速 %.0f km/h · 最高 %.0f km/h · 最大倾角 左%.0f°/右%.0f°",
                Util.fmtDuration(r.durationMs), r.avgKmh, r.maxKmh,
                LeanMath.sanitizeMaxLean((float) r.maxLeanL),
                LeanMath.sanitizeMaxLean((float) r.maxLeanR)), 13.5f, Ui.SUB, false));
        card.addView(texts, Ui.weight(1, -2));

        RideCharts.TrackView thumb = new RideCharts.TrackView(this);
        thumb.setPoints(RideStore.get(this).points(r.id), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, 150), Ui.dp(this, 92));
        lp.leftMargin = Ui.dp(this, 14);
        card.addView(thumb, lp);
        TextView chev = Ui.text(this, "›", 26, Ui.SUB, false);
        chev.setGravity(Gravity.CENTER);
        card.addView(chev, new LinearLayout.LayoutParams(Ui.dp(this, 30), -2));
        return card;
    }

    // ================= detail =================
    private void showDetail(RideStore.Ride r) {
        showingDetail = true;
        List<RideStore.Pt> pts = RideStore.get(this).points(r.id);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(root, Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        root.addView(Ui.pageHeader(this,
                "骑行详情 · " + Util.fmtDateTime(r.startMs), v -> buildList()));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);

        // left: track plot
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        RideCharts.TrackView track = new RideCharts.TrackView(this);
        track.setPoints(pts, false);
        left.addView(track, new LinearLayout.LayoutParams(-1, 0, 1f));
        body.addView(left, Ui.weight(1.15f, -1));

        // right: stats + curves + actions (scrollable)
        ScrollView scroll = new ScrollView(this);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 2), 0);

        right.addView(statsGrid(r, pts));
        right.addView(curveCard("速度曲线", pts, true));
        RideCharts.CurveView leanCurve = curveView(pts, false);
        if (leanCurve.hasData()) {
            right.addView(curveCard("倾角曲线（左负 / 右正）", leanCurve));
        } else {
            right.addView(noteCard("倾角曲线",
                    "这条记录没有倾角采样（v2.16 起新记录会自动保存），旧记录只显示最大倾角。"));
        }
        right.addView(actionRow(r, pts));
        scroll.addView(right);
        LinearLayout.LayoutParams slp = Ui.weight(1f, -1);
        body.addView(scroll, slp);

        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    private View statsGrid(RideStore.Ride r, List<RideStore.Pt> pts) {
        double[] alt = new double[pts.size()];
        for (int i = 0; i < pts.size(); i++) alt[i] = pts.get(i).alt;
        double[] as = TrackMath.altitudeStats(alt);
        String altText = Double.isNaN(as[0]) ? "--"
                : String.format(Locale.CHINA, "%.0f–%.0f m 爬升%.0f", as[0], as[1], as[2]);
        double startEnd = pts.size() > 1
                ? TrackMath.haversineM(pts.get(0).lat, pts.get(0).lon,
                        pts.get(pts.size() - 1).lat, pts.get(pts.size() - 1).lon)
                : Double.NaN;
        String[][] cells = {
                {"里程", Util.fmtKm(r.distanceM)},
                {"总时长", Util.fmtDuration(r.durationMs)},
                {"移动时长", Util.fmtDuration(r.movingMs)},
                {"平均速度", String.format(Locale.CHINA, "%.1f km/h", r.avgKmh)},
                {"最高速度", String.format(Locale.CHINA, "%.0f km/h", r.maxKmh)},
                {"最大倾角", String.format(Locale.CHINA, "左 %.0f° / 右 %.0f°",
                        LeanMath.sanitizeMaxLean((float) r.maxLeanL),
                        LeanMath.sanitizeMaxLean((float) r.maxLeanR))},
                {"最大 G 值", Double.isNaN(r.maxG) ? "--"
                        : String.format(Locale.CHINA, "%.2f g", r.maxG)},
                {"海拔", altText},
                {"开始", Util.fmtDateTime(r.startMs)},
                {"结束", r.endMs > 0 ? Util.fmtDateTime(r.endMs) : "--"},
                {"轨迹点", pts.size() + " 个"},
                {"起终点直线", Double.isNaN(startEnd) ? "--" : Util.fmtKm(startEnd)},
        };
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        for (int i = 0; i < cells.length; i += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 3, cells.length); j++) {
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
                cell.addView(Ui.text(this, cells[j][0], 12, Ui.SUB, false));
                TextView v = Ui.text(this, cells[j][1], 16.5f, Ui.TEXT, true);
                v.setSingleLine(true);
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                if (android.os.Build.VERSION.SDK_INT >= 26)
                    v.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1,
                            android.util.TypedValue.COMPLEX_UNIT_SP);
                cell.addView(v);
                row.addView(cell, Ui.weight(1, -2));
            }
            card.addView(row);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 12);
        card.setLayoutParams(lp);
        return card;
    }

    private RideCharts.CurveView curveView(List<RideStore.Pt> pts, boolean speed) {
        int n = pts.size();
        double[] v = new double[n];
        long[] t = new long[n];
        for (int i = 0; i < n; i++) {
            v[i] = speed ? pts.get(i).speedKmh : pts.get(i).lean;
            t[i] = pts.get(i).timeMs;
        }
        RideCharts.CurveView cv = new RideCharts.CurveView(this);
        cv.setData(v, t, speed ? Ui.ACCENT : 0xFFFFB020, !speed,
                speed ? "km/h" : "°");
        return cv;
    }

    private View curveCard(String title, List<RideStore.Pt> pts, boolean speed) {
        return curveCard(title, curveView(pts, speed));
    }

    private View curveCard(String title, RideCharts.CurveView curve) {
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 8));
        card.addView(Ui.text(this, title, 14.5f, Ui.TEXT, true));
        card.addView(curve, new LinearLayout.LayoutParams(-1, Ui.dp(this, 104)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 12);
        card.setLayoutParams(lp);
        return card;
    }

    private View noteCard(String title, String body) {
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 12));
        card.addView(Ui.text(this, title, 14.5f, Ui.TEXT, true));
        TextView b = Ui.text(this, body, 13.5f, Ui.SUB, false);
        b.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 12);
        card.setLayoutParams(lp);
        return card;
    }

    private View actionRow(RideStore.Ride r, List<RideStore.Pt> pts) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button share = Ui.button(this, "分享摘要", 15.5f);
        share.setOnClickListener(v -> {
            String summary = summaryText(r, pts);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, "电摩骑行 " + summary.replace("\n", "；"));
            try { startActivity(Intent.createChooser(intent, "分享骑行摘要")); }
            catch (Throwable ignored) {}
        });
        Button gpx = Ui.accentButton(this, "导出 GPX", 15.5f, Ui.ACCENT);
        gpx.setOnClickListener(v -> exportGpx(r));
        Button del = Ui.button(this, "删除", 15.5f);
        del.setTextColor(Ui.DANGER);
        del.setOnClickListener(v -> GlassDialog.confirm(this,
                "删除这条记录？", "轨迹与曲线将一并删除，不可恢复。",
                "删除", true, () -> {
                    RideStore.get(this).deleteRide(r.id);
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                    buildList();
                }));
        row.addView(share, Ui.weight(1, Ui.dp(this, 52)));
        LinearLayout.LayoutParams glp = Ui.weight(1, Ui.dp(this, 52));
        glp.leftMargin = Ui.dp(this, 10);
        row.addView(gpx, glp);
        LinearLayout.LayoutParams dlp = Ui.weight(0.7f, Ui.dp(this, 52));
        dlp.leftMargin = Ui.dp(this, 10);
        row.addView(del, dlp);
        return row;
    }

    private String summaryText(RideStore.Ride r, List<RideStore.Pt> pts) {
        return String.format(Locale.CHINA,
                "开始：%s\n里程：%s\n时长：%s（移动 %s）\n平均速度：%.1f km/h\n"
                        + "最高速度：%.0f km/h\n最大倾角：左 %.0f° / 右 %.0f°\n轨迹点：%d",
                Util.fmtDateTime(r.startMs), Util.fmtKm(r.distanceM),
                Util.fmtDuration(r.durationMs), Util.fmtDuration(r.movingMs),
                r.avgKmh, r.maxKmh,
                LeanMath.sanitizeMaxLean((float) r.maxLeanL),
                LeanMath.sanitizeMaxLean((float) r.maxLeanR), pts.size());
    }

    private void exportGpx(RideStore.Ride r) {
        pendingExport = r;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/gpx+xml");
        String name = "emotodash-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
                .format(new Date(r.startMs)) + ".gpx";
        intent.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(intent, 77);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开文件保存界面", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 77 || resultCode != RESULT_OK || data == null || pendingExport == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            os.write(buildGpx(pendingExport).getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, "GPX 已导出", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        pendingExport = null;
    }

    private String buildGpx(RideStore.Ride r) {
        List<RideStore.Pt> pts = RideStore.get(this).points(r.id);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<gpx version=\"1.1\" creator=\"EmotoDash\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
        sb.append("<trk><name>电摩骑行 ").append(Util.escapeXml(Util.fmtDateTime(r.startMs))).append("</name><trkseg>\n");
        for (RideStore.Pt p : pts) {
            sb.append(String.format(Locale.US,
                    "<trkpt lat=\"%.7f\" lon=\"%.7f\"><ele>%.1f</ele><time>%s</time>"
                            + "<extensions><speed_kmh>%.1f</speed_kmh></extensions></trkpt>\n",
                    p.lat, p.lon, p.alt, iso.format(new Date(p.timeMs)), p.speedKmh));
        }
        sb.append("</trkseg></trk>\n</gpx>\n");
        return sb.toString();
    }
}
