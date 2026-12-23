package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * "更多" page: grouped icon-card rows (Material style, inspired by the
 * reference GPS Speed app's icon-row settings). Every row works; actions
 * that belong to MainActivity (rain lock, 0-50 timer, lean calibration)
 * return via setResult extras.
 */
public class MoreActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Ui.resolveAndApply(this);
            build();
        } catch (Throwable t) {
            Toast.makeText(this, "更多页面打开失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(scroll, 0, 0, 0, 0);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 24));
        scroll.addView(col);
        setContentView(scroll);
        col.addView(Ui.pageHeader(this, "更多", v -> finish()));

        // ---- riding ----
        col.addView(Ui.sectionHeader(this, "骑行"));
        LinearLayout ride = Ui.card(this);
        ride.addView(Ui.iconRow(this, Icons.HISTORY, "轨迹历史",
                "查看记录、导出 GPX、分享摘要", null,
                v -> safeStart(new Intent(this, HistoryActivity.class))));
        ride.addView(Ui.divider(this));
        ride.addView(Ui.iconRow(this, Icons.PIN, "周边搜索",
                Prefs.hasKey(this) ? "充电站、维修、停车场、目的地"
                        : "无高德 Key 时打开手机地图应用搜索", null,
                v -> returnAction("poi")));
        ride.addView(Ui.divider(this));
        String best = Prefs.best050(this) > 0
                ? String.format(Locale.US, "最佳 %.2f 秒，停车后点此就绪", Prefs.best050(this))
                : "停车后点此就绪，起步自动计时";
        ride.addView(Ui.iconRow(this, Icons.TIMER, "0-50 km/h 加速计时", best, null,
                v -> returnAction("timer050")));
        ride.addView(Ui.divider(this));
        ride.addView(Ui.iconRow(this, Icons.COMPASS, "倾角校准",
                "车身扶正、手机固定后点此校准为 0°", null,
                v -> returnAction("calibrate")));
        col.addView(ride);

        // ---- display ----
        col.addView(Ui.sectionHeader(this, "显示"));
        LinearLayout disp = Ui.card(this);
        TextView styleVal = Ui.valueText(this,
                DashMath.STYLE_NAMES[Prefs.dashStyle(this)]);
        disp.addView(Ui.iconRow(this, Icons.GAUGE, "仪表风格",
                "月球：随倾角摆动 · 极速：加速粒子 · 经典：简洁弧表",
                styleVal, v -> {
                    int next = (Prefs.dashStyle(this) + 1) % 3;
                    Prefs.setDashStyle(this, next);
                    styleVal.setText(DashMath.STYLE_NAMES[next]);
                    Toast.makeText(this, DashMath.STYLE_NAMES[next] + "风格："
                            + DashMath.STYLE_SUBS[next], Toast.LENGTH_SHORT).show();
                }));
        disp.addView(Ui.divider(this));
        TextView modeVal = Ui.valueText(this,
                Prefs.dashMode(this) == 1 ? "纯仪表" : "地图仪表");
        disp.addView(Ui.iconRow(this, Icons.MAP, "默认模式",
                "地图仪表（分屏）/ 纯仪表（无地图全屏）", modeVal, v -> {
                    int next = Prefs.dashMode(this) == 1 ? 0 : 1;
                    Prefs.setDashMode(this, next);
                    modeVal.setText(next == 1 ? "纯仪表" : "地图仪表");
                    Toast.makeText(this, "返回主页生效", Toast.LENGTH_SHORT).show();
                }));
        disp.addView(Ui.divider(this));
        disp.addView(Ui.iconRow(this, Icons.TIMER, "演示模式",
                "不用骑，模拟加速/压弯/制动看月球与朝前粒子动效", null,
                v -> returnAction("demo")));
        disp.addView(Ui.divider(this));
        Ui.ToggleView tapSw = toggleBtn(Prefs.tapMenu(this), "tap_menu");
        disp.addView(Ui.iconRow(this, Icons.EYE, "点按显示菜单",
                "点按展开导航栏；关 = 导航栏常驻", tapSw, null));
        disp.addView(Ui.divider(this));
        TextView navPosVal = Ui.valueText(this,
                DashMath.NAV_POS_NAMES[Prefs.navPosition(this)]);
        disp.addView(Ui.iconRow(this, Icons.LAYERS, "导航栏位置",
                "上面点顶部中央展开，左边从左边缘滑出",
                navPosVal, v -> {
                    int next = Prefs.navPosition(this)
                            == DashMath.NAV_POS_TOP
                            ? DashMath.NAV_POS_LEFT
                            : DashMath.NAV_POS_TOP;
                    Prefs.setNavPosition(this, next);
                    navPosVal.setText(DashMath.NAV_POS_NAMES[next]);
                    Toast.makeText(this, "导航栏位置："
                            + DashMath.NAV_POS_NAMES[next]
                            + "，返回主页生效",
                            Toast.LENGTH_SHORT).show();
                }));
        disp.addView(Ui.divider(this));
        TextView particleVal = Ui.valueText(this,
                DashMath.PARTICLE_LEVEL_NAMES[Prefs.particleLevel(this)]);
        disp.addView(Ui.iconRow(this, Icons.CHART, "极速粒子强度",
                "低 / 中 / 高 / 极致，点按切换", particleVal, v -> {
                    int next = (Prefs.particleLevel(this) + 1) % 4;
                    Prefs.setParticleLevel(this, next);
                    particleVal.setText(DashMath.PARTICLE_LEVEL_NAMES[next]);
                    Toast.makeText(this, "粒子强度：" + DashMath.PARTICLE_LEVEL_NAMES[next],
                            Toast.LENGTH_SHORT).show();
                }));
        disp.addView(Ui.divider(this));
        Ui.ToggleView hudSw = toggleBtn(Prefs.hudMirror(this), "hud_mirror");
        disp.addView(Ui.iconRow(this, Icons.EYE, "HUD 镜像",
                "投射到风挡时镜像显示", hudSw, null));
        disp.addView(Ui.divider(this));
        disp.addView(Ui.iconRow(this, Icons.RAIN, "雨天触摸锁定",
                "锁定屏幕防雨水误触，长按右下角 2 秒解锁", null,
                v -> returnAction("rainlock")));
        disp.addView(Ui.divider(this));
        Ui.ToggleView brightSw = toggleBtn(Prefs.brightnessBoost(this), "brightness_boost");
        disp.addView(Ui.iconRow(this, Icons.SUN, "亮度增强", "主页屏幕最亮（更耗电）", brightSw, null));
        disp.addView(Ui.divider(this));
        TextView themeVal = Ui.valueText(this, themeName());
        disp.addView(Ui.iconRow(this, Icons.MOON, "主题", "日间 / 夜间 / 自动", themeVal, v -> {
            int mode = (Prefs.themeMode(this) + 1) % 3;
            Prefs.get(this).edit().putInt("theme_mode", mode).apply();
            recreate();
        }));
        col.addView(disp);

        // ---- map ----
        col.addView(Ui.sectionHeader(this, "地图"));
        LinearLayout map = Ui.card(this);
        TextView srcVal = Ui.valueText(this, TileMath.SOURCE_NAMES[Prefs.tileSource(this)]);
        map.addView(Ui.iconRow(this, Icons.LAYERS, "备用地图图源",
                "点按切换；加载失败会自动换源并记住", srcVal, v -> {
            int next = TileMath.nextSource(Prefs.tileSource(this));
            Prefs.setTileSource(this, next);
            srcVal.setText(TileMath.SOURCE_NAMES[next]);
            Toast.makeText(this, "图源：" + TileMath.SOURCE_NAMES[next]
                    + "，返回主页生效", Toast.LENGTH_SHORT).show();
        }));
        map.addView(Ui.divider(this));
        map.addView(Ui.iconRow(this, Icons.MAP, "地图与高德 Key 设置",
                Prefs.hasKey(this) ? "已填写高德 Key" : "未填写 Key，当前用备用地图", null,
                v -> safeStart(new Intent(this, SettingsActivity.class))));
        col.addView(map);

        // ---- music ----
        col.addView(Ui.sectionHeader(this, "音乐"));
        LinearLayout music = Ui.card(this);
        music.addView(Ui.iconRow(this, Icons.MUSIC, "上一首", null, null,
                v -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)));
        music.addView(Ui.divider(this));
        music.addView(Ui.iconRow(this, Icons.MUSIC, "播放 / 暂停", null, null,
                v -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)));
        music.addView(Ui.divider(this));
        music.addView(Ui.iconRow(this, Icons.MUSIC, "下一首", null, null,
                v -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)));
        col.addView(music);

        // ---- system ----
        col.addView(Ui.sectionHeader(this, "系统"));
        LinearLayout sys = Ui.card(this);
        sys.addView(Ui.iconRow(this, Icons.CHART, "诊断日志",
                "版本、图源、瓦片成功/失败、GPS、崩溃日志", null,
                v -> safeStart(new Intent(this, DiagActivity.class))));
        sys.addView(Ui.divider(this));
        sys.addView(Ui.iconRow(this, Icons.GEAR, "全部设置",
                "地图、仪表、记录、显示、数据", null,
                v -> safeStart(new Intent(this, SettingsActivity.class))));
        sys.addView(Ui.divider(this));
        sys.addView(Ui.iconRow(this, Icons.INFO, "关于与安全说明",
                "电摩仪表 EmotoDash v2.3", null, v -> showAbout()));
        col.addView(sys);
    }

    private Ui.ToggleView toggleBtn(boolean initial, String prefKey) {
        Ui.ToggleView b = new Ui.ToggleView(this, initial);
        b.setOnClickListener(v -> {
            boolean on = !b.isOn();
            b.setOn(on);
            Prefs.get(this).edit().putBoolean(prefKey, on).apply();
        });
        return b;
    }

    private String themeName() {
        int m = Prefs.themeMode(this);
        return m == 0 ? "自动" : m == 1 ? "日间" : "夜间";
    }

    private void safeStart(Intent i) {
        try { startActivity(i); }
        catch (Throwable t) { Toast.makeText(this, "无法打开：" + t.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private void returnAction(String action) {
        Intent data = new Intent();
        data.putExtra("action", action);
        setResult(RESULT_OK, data);
        finish();
    }

    private void mediaKey(int code) {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) { Toast.makeText(this, "无音频服务", Toast.LENGTH_SHORT).show(); return; }
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        } catch (Throwable t) {
            Toast.makeText(this, "音乐控制失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void showAbout() {
        new GlassDialog(this).title("关于与安全说明")
                .message("电摩仪表 EmotoDash v2.16\n\n"
                        + "速度、倾角、G 值由手机 GPS 与传感器估算，仅供参考，"
                        + "不能替代车辆法定仪表。骑行中请勿操作手机，注意安全。\n\n"
                        + "轨迹与设置保存在本机。高德地图/地址/天气/周边搜索会向高德发送位置请求；"
                        + "无 Key 时备用地图瓦片来自所选图源，请求时会暴露大致区域与 IP。")
                .positive("知道了", null)
                .show();
    }
}
