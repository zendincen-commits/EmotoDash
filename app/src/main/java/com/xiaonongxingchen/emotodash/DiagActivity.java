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
        addRow(card, Icons.INFO, "版本", "电摩仪表 EmotoDash v2.24 (versionCode 28)");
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
