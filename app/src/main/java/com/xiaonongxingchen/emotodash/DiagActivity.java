package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Diagnostics: version, map source, tile stats, GPS, last crash log. */
public class DiagActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Ui.resolveAndApply(this);
            build();
        } catch (Throwable t) {
            Toast.makeText(this, "诊断页打开失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private String allLogText() {
        String e = ErrorLog.dump(), c = Diag.readCrash(this);
        StringBuilder sb = new StringBuilder("电摩仪表日志 " + Ui.versionLabel(this) + "\n");
        sb.append("== 错误日志 ==\n").append(e.isEmpty() ? "（暂无）" : e);
        sb.append("\n\n== 崩溃日志 ==\n").append(c.isEmpty() ? "（暂无）" : c);
        return sb.toString();
    }

    /** v2.36: save log to Downloads (MediaStore on API 29+). */
    private void downloadLog() {
        String name = "EmotoDash-日志-" + new java.text.SimpleDateFormat(
                "yyyyMMdd-HHmmss", Locale.US).format(new java.util.Date()) + ".txt";
        try {
            java.io.OutputStream out;
            String where;
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                android.net.Uri uri = getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new java.io.IOException("insert null");
                out = getContentResolver().openOutputStream(uri);
                where = "下载/" + name;
            } else {
                java.io.File f = new java.io.File(getExternalFilesDir(null), name);
                out = new java.io.FileOutputStream(f);
                where = f.getAbsolutePath();
            }
            out.write(allLogText().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.close();
            Toast.makeText(this, "已保存到 " + where, Toast.LENGTH_LONG).show();
        } catch (Throwable ex) {
            Toast.makeText(this, "保存失败：" + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void build() {
        // v2.36: fixed top action bar — no scrolling to the bottom
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(root, Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), 0);
        root.addView(Ui.pageHeader(this, "诊断日志", v -> finish()));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        Button bCopy = Ui.accentButton(this, "复制日志", 15, Ui.ACCENT);
        bCopy.setOnClickListener(v -> Util.copy(this, "日志", allLogText()));
        Button bDl = Ui.button(this, "下载日志", 15);
        bDl.setOnClickListener(v -> downloadLog());
        Button bShare = Ui.button(this, "分享", 15);
        bShare.setOnClickListener(v -> {
            try {
                android.content.Intent send = new android.content.Intent(
                        android.content.Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(android.content.Intent.EXTRA_SUBJECT, "电摩仪表日志");
                send.putExtra(android.content.Intent.EXTRA_TEXT, allLogText());
                startActivity(android.content.Intent.createChooser(send, "分享日志"));
            } catch (Throwable ex) { Util.copy(this, "日志", allLogText()); }
        });
        Button bClear = Ui.button(this, "清除", 15);
        bClear.setOnClickListener(v -> {
            ErrorLog.clear(); Diag.clearCrash(this);
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show();
            recreate();
        });
        bar.addView(bCopy, Ui.weight(1, Ui.dp(this, 50)));
        for (Button b : new Button[]{bDl, bShare, bClear}) {
            LinearLayout.LayoutParams lp = Ui.weight(1, Ui.dp(this, 50));
            lp.leftMargin = Ui.dp(this, 8);
            bar.addView(b, lp);
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, -2);
        barLp.bottomMargin = Ui.dp(this, 10);
        root.addView(bar, barLp);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, Ui.dp(this, 24));
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        Engine e = Engine.get(this);
        String gps;
        if (!e.hasLocationPermission()) gps = "未授予定位权限";
        else if (e.lastLoc == null) gps = "搜星中（暂无定位）";
        else gps = String.format(Locale.US, "已定位 ±%.0fm · 卫星 %d/%d · 速度 %.0f km/h",
                e.accuracyM, e.satsUsed, e.satsTotal, e.speedKmh);

        LinearLayout card = Ui.card(this);
        addRow(card, Icons.INFO, "版本", "电摩仪表 EmotoDash " + Ui.versionLabel(this) + " (versionCode " + Ui.versionCode(this) + ")");
        card.addView(Ui.divider(this));
        addRow(card, Icons.MAP, "地图模式",
                Prefs.useGaode(this) ? "高德地图（已填 Key）"
                        : Prefs.useFallback(this) ? "备用地图（无高德 Key）" : "地图未启用");
        card.addView(Ui.divider(this));
        addRow(card, Icons.LAYERS, "当前图源",
                Diag.currentSourceName.isEmpty()
                        ? TileMath.SOURCE_NAMES[Prefs.tileSource(this)]
                        : Diag.currentSourceName);
        card.addView(Ui.divider(this));
        addRow(card, Icons.CHART, "瓦片统计（本次运行）",
                String.format(Locale.US, "成功 %d · 失败 %d · 占位图拦截 %d%s",
                        Diag.tileOk, Diag.tileFail, Diag.tilePlaceholder,
                        Diag.lastTileError.isEmpty() ? "" : "\n最近错误：" + Diag.lastTileError));
        card.addView(Ui.divider(this));
        addRow(card, Icons.COMPASS, "GPS 状态", gps);
        card.addView(Ui.divider(this));
        addRow(card, Icons.GAUGE, "倾角",
                e.leanValid
                        ? String.format(Locale.US, "当前 %.0f° · 最大左 %.0f° / 右 %.0f°",
                                e.leanDeg, e.maxLeanL, e.maxLeanR)
                        : "传感器未就绪或手机平放");
        card.addView(Ui.divider(this));
        addRow(card, Icons.MUSIC, "歌词字段（仅字段名）",
                Diag.lyricFieldNames.isEmpty()
                        ? "打开音乐页放一首歌后回来查看"
                        : Diag.lyricFieldNames);
        card.addView(Ui.divider(this));
        addRow(card, Icons.MUSIC, "歌词状态",
                Diag.lyricStatus.isEmpty()
                        ? "打开音乐页放一首歌后回来查看"
                        : Diag.lyricStatus);
        col.addView(card);

        // v2.29 error/event log: view + copy/share for troubleshooting.
        // Sanitized on write — no Key, precise location or lyric text.
        col.addView(Ui.sectionHeader(this, "错误日志（排查用）"));
        String elog = ErrorLog.dump();
        LinearLayout elogCard = Ui.card(this);
        TextView etv = Ui.text(this,
                elog.isEmpty() ? "暂无日志。复现问题后回来复制发给开发者排查。"
                        : elog, 12, Ui.SUB, false);
        etv.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        etv.setTextIsSelectable(true);
        elogCard.addView(etv);
        col.addView(elogCard);


        col.addView(Ui.sectionHeader(this, "崩溃日志"));
        String crash = Diag.readCrash(this);
        LinearLayout crashCard = Ui.card(this);
        TextView tv = Ui.text(this,
                crash.isEmpty() ? "暂无崩溃记录。" : crash, 12, Ui.SUB, false);
        tv.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        tv.setTextIsSelectable(true);
        crashCard.addView(tv);
        col.addView(crashCard);

    }

    private void addRow(LinearLayout card, int icon, String title, String subtitle) {
        card.addView(Ui.iconRow(this, icon, title, subtitle, null, null));
    }
}
