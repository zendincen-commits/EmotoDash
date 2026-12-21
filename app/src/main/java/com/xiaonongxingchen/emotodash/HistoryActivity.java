package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class HistoryActivity extends Activity {
    private List<RideStore.Ride> rides;
    private BaseAdapter adapter;
    private RideStore.Ride pendingExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { buildUi(savedInstanceState); }
        catch (Throwable t) {
            Toast.makeText(this, "页面打开失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void buildUi(Bundle savedInstanceState) {
        Ui.resolveAndApply(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(root, Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Button back = Ui.button(this, "← 返回", 16);
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 48)));
        head.addView(Ui.text(this, "  历史骑行", 24, Ui.TEXT, true));
        root.addView(head);

        rides = RideStore.get(this).listRides();
        if (rides.isEmpty()) {
            TextView empty = Ui.text(this, "还没有记录。\n在主页点「开始记录」，骑完点「结束」即可保存轨迹。",
                    17, Ui.SUB, false);
            empty.setGravity(Gravity.CENTER);
            root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            ListView list = new ListView(this);
            list.setDividerHeight(Ui.dp(this, 8));
            list.setDivider(null);
            adapter = new BaseAdapter() {
                @Override public int getCount() { return rides.size(); }
                @Override public Object getItem(int i) { return rides.get(i); }
                @Override public long getItemId(int i) { return rides.get(i).id; }
                @Override public View getView(int i, View convert, ViewGroup parent) {
                    RideStore.Ride r = rides.get(i);
                    LinearLayout card = new LinearLayout(HistoryActivity.this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(Ui.glass(HistoryActivity.this, 16));
                    card.setPadding(Ui.dp(HistoryActivity.this, 16), Ui.dp(HistoryActivity.this, 10),
                            Ui.dp(HistoryActivity.this, 16), Ui.dp(HistoryActivity.this, 10));
                    card.addView(Ui.text(HistoryActivity.this,
                            Util.fmtDateTime(r.startMs) + "  ·  " + Util.fmtKm(r.distanceM),
                            18, Ui.TEXT, true));
                    card.addView(Ui.text(HistoryActivity.this, String.format(Locale.CHINA,
                            "时长 %s（移动 %s）· 均速 %.0f km/h · 最高 %.0f km/h · 最大倾角 左%.0f°/右%.0f°",
                            Util.fmtDuration(r.durationMs), Util.fmtDuration(r.movingMs),
                            r.avgKmh, r.maxKmh, LeanMath.sanitizeMaxLean((float) r.maxLeanL),
                            LeanMath.sanitizeMaxLean((float) r.maxLeanR)), 14, Ui.SUB, false));
                    return card;
                }
            };
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, view, pos, id) -> showRide(rides.get(pos)));
            root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        setContentView(root);
    }

    private void showRide(RideStore.Ride r) {
        String summary = String.format(Locale.CHINA,
                "开始：%s\n里程：%s\n时长：%s（移动 %s）\n平均速度：%.1f km/h\n最高速度：%.0f km/h\n最大倾角：左 %.0f° / 右 %.0f°\n轨迹点：%d",
                Util.fmtDateTime(r.startMs), Util.fmtKm(r.distanceM),
                Util.fmtDuration(r.durationMs), Util.fmtDuration(r.movingMs),
                r.avgKmh, r.maxKmh, r.maxLeanL, r.maxLeanR,
                RideStore.get(this).points(r.id).size());
        new AlertDialog.Builder(this)
                .setTitle("骑行详情")
                .setMessage(summary)
                .setPositiveButton("导出 GPX", (d, w) -> exportGpx(r))
                .setNeutralButton("分享摘要", (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_TEXT, "电摩骑行 " + summary.replace("\n", "；"));
                    try { startActivity(Intent.createChooser(share, "分享骑行摘要")); } catch (Throwable ignored) {}
                })
                .setNegativeButton("删除", (d, w) -> new AlertDialog.Builder(this)
                        .setTitle("删除这条记录？")
                        .setMessage("轨迹将一并删除，不可恢复。")
                        .setPositiveButton("删除", (dd, ww) -> {
                            RideStore.get(this).deleteRide(r.id);
                            rides.remove(r);
                            if (adapter != null) adapter.notifyDataSetChanged();
                            Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("取消", null).show())
                .show();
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
