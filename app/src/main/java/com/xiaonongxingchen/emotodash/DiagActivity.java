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

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        Ui.applySafePadding(col, Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 24));
        scroll.addView(col);
        setContentView(scroll);
        col.addView(Ui.pageHeader(this, "诊断日志", v -> finish()));

        Engine e = Engine.get(this);
        String gps;
        if (!e.hasLocationPermission()) gps = "未授予定位权限";
        else if (e.lastLoc == null) gps = "搜星中（暂无定位）";
        else gps = String.format(Locale.US, "已定位 ±%.0fm · 卫星 %d/%d · 速度 %.0f km/h",
                e.accuracyM, e.satsUsed, e.satsTotal, e.speedKmh);

        LinearLayout card = Ui.card(this);
        addRow(card, Icons.INFO, "版本", "电摩仪表 EmotoDash v2.30 (versionCode 34)");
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

        LinearLayout ebtns = new LinearLayout(this);
        ebtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.topMargin = Ui.dp(this, 12);
        Button ecopy = Ui.accentButton(this, "复制错误日志", 15, Ui.ACCENT);
        ecopy.setOnClickListener(v -> {
            String s = ErrorLog.dump();
            if (s.isEmpty()) Toast.makeText(this, "暂无错误日志", Toast.LENGTH_SHORT).show();
            else Util.copy(this, "错误日志", "电摩仪表错误日志\n" + s);
        });
        Button eshare = Ui.button(this, "分享日志", 15);
        eshare.setOnClickListener(v -> {
            String s = ErrorLog.dump();
            if (s.isEmpty()) {
                Toast.makeText(this, "暂无错误日志", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                android.content.Intent send = new android.content.Intent(
                        android.content.Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(android.content.Intent.EXTRA_SUBJECT, "电摩仪表错误日志");
                send.putExtra(android.content.Intent.EXTRA_TEXT,
                        "电摩仪表错误日志\n" + s);
                startActivity(android.content.Intent.createChooser(send, "分享错误日志"));
            } catch (Throwable t) {
                Util.copy(this, "错误日志", "电摩仪表错误日志\n" + s);
            }
        });
        Button eclear = Ui.button(this, "清除", 15);
        eclear.setOnClickListener(v -> {
            ErrorLog.clear();
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show();
            recreate();
        });
        ebtns.addView(ecopy, Ui.weight(1, Ui.dp(this, 50)));
        LinearLayout.LayoutParams slp = Ui.weight(1, Ui.dp(this, 50));
        slp.leftMargin = Ui.dp(this, 10);
        ebtns.addView(eshare, slp);
        LinearLayout.LayoutParams xlp = Ui.weight(1, Ui.dp(this, 50));
        xlp.leftMargin = Ui.dp(this, 10);
        ebtns.addView(eclear, xlp);
        col.addView(ebtns, elp);

        col.addView(Ui.sectionHeader(this, "崩溃日志"));
        String crash = Diag.readCrash(this);
        LinearLayout crashCard = Ui.card(this);
        TextView tv = Ui.text(this,
                crash.isEmpty() ? "暂无崩溃记录。" : crash, 12, Ui.SUB, false);
        tv.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        tv.setTextIsSelectable(true);
        crashCard.addView(tv);
        col.addView(crashCard);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(this, 12);
        Button copy = Ui.accentButton(this, "复制崩溃日志", 15, Ui.ACCENT);
        copy.setOnClickListener(v -> {
            String c = Diag.readCrash(this);
            if (c.isEmpty()) Toast.makeText(this, "暂无崩溃日志", Toast.LENGTH_SHORT).show();
            else Util.copy(this, "崩溃日志", c);
        });
        Button clear = Ui.button(this, "清除日志", 15);
        clear.setOnClickListener(v -> {
            Diag.clearCrash(this);
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show();
            recreate();
        });
        btns.addView(copy, Ui.weight(1, Ui.dp(this, 50)));
        LinearLayout.LayoutParams clp = Ui.weight(1, Ui.dp(this, 50));
        clp.leftMargin = Ui.dp(this, 10);
        btns.addView(clear, clp);
        col.addView(btns, blp);
    }

    private void addRow(LinearLayout card, int icon, String title, String subtitle) {
        card.addView(Ui.iconRow(this, icon, title, subtitle, null, null));
    }
}
