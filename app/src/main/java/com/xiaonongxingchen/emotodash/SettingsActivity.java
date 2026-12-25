package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Settings, regrouped in v1.2 as Material-style icon cards
 * （地图 / 仪表 / 记录 / 显示 / 数据 / 关于）, inspired by the reference
 * GPS Speed app's icon-row settings. Every section is built inside its
 * own try/catch: a failure in one section can never blank/crash the
 * whole page (v1.1 user report: tapping 设置 crashed).
 */
public class SettingsActivity extends Activity {
    private LinearLayout col;
    private ScrollView scroll;
    private final java.util.Map<String, View> anchors = new java.util.HashMap<>();
    private final java.util.List<Button> navBtns = new java.util.ArrayList<>();
    private final java.util.List<String> navTitles = new java.util.ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Ui.resolveAndApply(this);
            build();
        } catch (Throwable t) {
            Toast.makeText(this, "设置页打开失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
            try {
                TextView tv = new TextView(this);
                tv.setText("设置页加载失败，请返回重试。\n" + t);
                tv.setPadding(40, 40, 40, 40);
                setContentView(tv);
            } catch (Throwable ignored) { finish(); }
        }
    }

    private interface Section { void build(); }

    private void section(String title, Section s) {
        try {
            TextView head = Ui.sectionHeader(this, title);
            anchors.put(title, head);
            col.addView(head);
            s.build();
        } catch (Throwable t) {
            TextView err = Ui.text(this, title + " 加载失败：" + t.getMessage(), 13, Ui.DANGER, false);
            col.addView(err);
        }
    }

    private void build() {
        // Left category rail + right scrolling content (landscape car UI).
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BG);
        Ui.applySafePadding(root, 0, 0, 0, 0);

        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setBackground(Ui.glass(this, 0));
        rail.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        Button back = Ui.button(this, "← 返回", 14.5f);
        back.setOnClickListener(v -> finish());
        rail.addView(back, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        TextView title = Ui.text(this, "设置", 26, Ui.TEXT, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = Ui.dp(this, 14);
        rail.addView(title, titleLp);
        TextView sub = Ui.text(this, "电摩仪表 " + Ui.versionLabel(this), 12, Ui.SUB, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = Ui.dp(this, 3);
        subLp.bottomMargin = Ui.dp(this, 14);
        rail.addView(sub, subLp);

        // v2.30 finer categories; 音乐 split out of 地图
        String[] cats = {"仪表", "地图", "音乐", "显示", "记录", "数据", "关于"};
        for (String cat : cats) {
            Button nav = Ui.button(this, cat, 15);
            nav.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            nav.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 8), 0);
            nav.setOnClickListener(v -> scrollToSection(cat));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 40));
            nlp.topMargin = Ui.dp(this, 6);
            rail.addView(nav, nlp);
            navBtns.add(nav);
            navTitles.add(cat);
        }
        styleNav("仪表");
        // v2.30: rail scrolls — on short landscape screens only
        // ~3 categories fit, the rest were unreachable below
        ScrollView railScroll = new ScrollView(this);
        railScroll.setBackground(Ui.glass(this, 0));
        railScroll.addView(rail);
        root.addView(railScroll, new LinearLayout.LayoutParams(
                Ui.dp(this, widthDp > 900 ? 188 : 148), -1));

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 24));
        scroll.addView(col);
        root.addView(scroll, Ui.weight(1, -1));
        setContentView(root);

        section("仪表", this::buildGaugeSection);
        section("地图", this::buildMapSection);
        section("音乐", this::buildMusicSection);
        section("显示", this::buildDisplaySection);
        section("记录", this::buildRecordSection);
        section("数据", this::buildDataSection);
        section("关于", this::buildAboutSection);
    }

    private void styleNav(String active) {
        for (int i = 0; i < navBtns.size(); i++) {
            boolean on = navTitles.get(i).equals(active);
            Button b = navBtns.get(i);
            if (on) {
                b.setBackground(Ui.glassAccent(this, 14, Ui.ACCENT));
                b.setTextColor(Ui.ACCENT);
                b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            } else {
                b.setBackground(Ui.pressable(this, 14,
                        Ui.rounded(0x00000000, 0, 14, this)));
                b.setTextColor(Ui.SUB);
                b.setTypeface(android.graphics.Typeface.DEFAULT);
            }
        }
    }

    private void scrollToSection(String title) {
        styleNav(title);
        View anchor = anchors.get(title);
        if (anchor == null || scroll == null) return;
        scroll.post(() -> scroll.smoothScrollTo(0,
                Math.max(0, anchor.getTop() - Ui.dp(this, 6))));
    }

    // ---------------- 地图 ----------------
    private void buildMapSection() {
        LinearLayout card = Ui.card(this);

        TextView info = Ui.text(this,
                "填高德 Key 后启用高德地图；无 Key 用备用地图。详细申请步骤见说明书/GitHub。",
                13, Ui.SUB, false);
        info.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 4));
        card.addView(info);
        card.addView(copyRow(Icons.PHONE, "包名", getPackageName()));
        card.addView(Ui.divider(this));
        String sha1 = "";
        try { sha1 = Util.signingSha1(this); } catch (Throwable ignored) {}
        card.addView(copyRow(Icons.KEY, "SHA1", sha1.isEmpty() ? "（读取失败）" : sha1));

        EditText keyInput = new EditText(this);
        keyInput.setHint("粘贴高德 Android Key");
        keyInput.setText(Prefs.amapKey(this));
        keyInput.setTextColor(Ui.TEXT);
        keyInput.setHintTextColor(Ui.SUB);
        keyInput.setSingleLine(true);
        keyInput.setBackground(Ui.rounded(Ui.BG, Ui.TILE_EDGE, 10, this));
        keyInput.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams keyLp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 50));
        keyLp.setMargins(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), 0);
        card.addView(keyInput, keyLp);

        LinearLayout keyBtns = new LinearLayout(this);
        keyBtns.setOrientation(LinearLayout.HORIZONTAL);
        keyBtns.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        Button saveKey = Ui.accentButton(this, "保存 Key 并启用地图", 15, Ui.ACCENT);
        saveKey.setOnClickListener(v -> {
            String k = keyInput.getText().toString().trim();
            Prefs.setAmapKey(this, k);
            // event only — never the Key value or its length
            ErrorLog.log("map", k.isEmpty()
                    ? "gaode key cleared" : "gaode key saved");
            Toast.makeText(this, k.isEmpty() ? "已清除 Key，将使用备用地图"
                    : (!Prefs.privacyConsent(this)
                            ? "已保存。还需在主页同意隐私说明后地图才会启用"
                            : "已保存，返回主页后地图自动加载"), Toast.LENGTH_LONG).show();
            finish();
        });
        Button console = Ui.button(this, "打开高德控制台", 15);
        console.setOnClickListener(v -> openUrl("https://lbs.amap.com/dev/key/app"));
        keyBtns.addView(saveKey, Ui.weight(1, Ui.dp(this, 50)));
        LinearLayout.LayoutParams clp = Ui.weight(1, Ui.dp(this, 50));
        clp.leftMargin = Ui.dp(this, 10);
        keyBtns.addView(console, clp);
        card.addView(keyBtns);
        card.addView(Ui.divider(this));

        TextView modeVal = Ui.valueText(this, mapSourceName());
        card.addView(Ui.iconRow(this, Icons.MAP, "地图来源",
                "自动：有高德 Key 用高德，无 Key 用备用地图", modeVal, v -> {
            int mode = (Prefs.mapSourceMode(this) + 1) % 3;
            Prefs.get(this).edit().putInt("map_source_mode", mode).apply();
            ErrorLog.log("map", "map source mode setting -> " + mode);
            modeVal.setText(mapSourceName());
            Toast.makeText(this, "返回主页后生效", Toast.LENGTH_SHORT).show();
        }));
        card.addView(Ui.divider(this));

        TextView srcVal = Ui.valueText(this, TileMath.SOURCE_NAMES[Prefs.tileSource(this)]);
        card.addView(Ui.iconRow(this, Icons.LAYERS, "备用地图图源",
                "点按切换；加载失败/占位图会自动换源并记住", srcVal, v -> {
            int next = TileMath.nextSource(Prefs.tileSource(this),
                    TileMath.isValidCustomTemplate(Prefs.customTileUrl(this)));
            Prefs.setTileSource(this, next);
            ErrorLog.log("tile", "tile source setting -> "
                    + TileMath.SOURCE_NAMES[next]);
            srcVal.setText(TileMath.SOURCE_NAMES[next]);
            Toast.makeText(this, "图源：" + TileMath.SOURCE_NAMES[next]
                    + "，返回主页生效", Toast.LENGTH_SHORT).show();
        }));
        card.addView(Ui.divider(this));

        String custom = Prefs.customTileUrl(this);
        TextView customVal = Ui.valueText(this, custom.isEmpty() ? "未设置" : "已设置");
        card.addView(Ui.iconRow(this, Icons.ROUTE, "自定义图源",
                "XYZ 瓦片地址模板，含 {z}/{x}/{y}", customVal,
                v -> editCustomTileUrl(customVal)));
        card.addView(Ui.divider(this));

        card.addView(switchRow(Icons.SEARCH, "随速度自动缩放",
                "跟随模式下速度越快地图越缩小", Prefs.mapAutoZoom(this),
                on -> Prefs.get(this).edit().putBoolean("map_auto_zoom", on).apply()));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.MOON, "夜间变暗",
                "夜间压暗备用地图防眩光", Prefs.fallbackNightDim(this),
                on -> Prefs.get(this).edit().putBoolean("fallback_night_dim", on).apply()));
        card.addView(Ui.divider(this));

        // v2.6/v2.7 map-page layouts + visibility tiers
        card.addView(switchRow(Icons.LAYERS, "点按仪表舱分散数据",
                "点仪表舱分散数据，点速度盘/竖弧收回。",
                Prefs.scatterTap(this),
                on -> Prefs.setScatterTap(this, on)));
        card.addView(Ui.divider(this));
        // v2.29 map module-box transparency (all map modules,
        // incl. zoom +/- and the green 回到我/路况/夜间 buttons;
        // text/icons stay opaque)
        card.addView(sliderRow(Icons.EYE, "模块透明度",
                "越大底框越淡，文字不变；默认 45。",
                0, 100, 5, Prefs.moduleTransparency(this), "",
                v -> Prefs.setModuleTransparency(this, v)));
        card.addView(Ui.divider(this));
        TextView hiddenVal = Ui.valueText(this, hiddenModulesLabel());
        card.addView(Ui.iconRow(this, Icons.EYE, "恢复被隐藏的模块",
                "长按地图页次要模块可单独隐藏它，这里一键全部恢复",
                hiddenVal, v -> {
                    int n = hiddenModuleCount();
                    Prefs.setHiddenModules(this, "");
                    hiddenVal.setText(hiddenModulesLabel());
                    Toast.makeText(this, n > 0
                            ? "已恢复 " + n + " 个模块，返回主页生效"
                            : "没有被隐藏的模块", Toast.LENGTH_SHORT).show();
                }));
        card.addView(Ui.divider(this));
        TextView layoutInfo = Ui.text(this,
                "点空白循环全显→精简→全隐；长按模块隐藏。详细手势见说明书/GitHub。",
                12.5f, Ui.SUB, false);
        layoutInfo.setPadding(Ui.dp(this, 10), Ui.dp(this, 6),
                Ui.dp(this, 10), Ui.dp(this, 8));
        card.addView(layoutInfo);
        card.addView(Ui.divider(this));

        // v2.5 traffic-light countdown: real data only, from the Gaode
        // app's own navigation notification / broadcast.
        card.addView(switchRow(Icons.BELL, "红绿灯倒计时",
                "有真实数据才显示灯色+秒数，没数据不显示、不估算",
                Prefs.trafficLight(this),
                on -> Prefs.setTrafficLight(this, on)));
        card.addView(Ui.divider(this));
        TextView notiVal = Ui.valueText(this,
                notificationAccessGranted() ? "已开启" : "未开启");
        card.addView(Ui.iconRow(this, Icons.EYE, "开启通知使用权",
                "红绿灯与音乐页需要；不保存其他应用内容。",
                notiVal, v -> {
                    try {
                        startActivity(new Intent(
                                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                    } catch (Throwable t) {
                        Toast.makeText(this, "无法打开系统设置，请手动到"
                                + "「设置 → 通知使用权」开启", Toast.LENGTH_LONG).show();
                    }
                }));
        TextView tlInfo = Ui.text(this,
                "需高德 App 导航中且通知带倒计时才显示，无数据不显示。",
                12.5f, Ui.SUB, false);
        tlInfo.setPadding(Ui.dp(this, 10), Ui.dp(this, 6),
                Ui.dp(this, 10), Ui.dp(this, 8));
        card.addView(tlInfo);
        card.addView(Ui.divider(this));

        TextView cacheVal = Ui.valueText(this, "计算中…");
        LinearLayout clearRow = Ui.iconRow(this, Icons.TRASH, "清除地图缓存",
                "删除已缓存的备用地图瓦片", cacheVal, v -> {
            cacheVal.setText("清除中…");
            new Thread(() -> {
                try { OsmMapView.clearCache(this); } catch (Throwable ignored) {}
                runOnUiThread(() -> {
                    cacheVal.setText("0 MB");
                    Toast.makeText(this, "地图缓存已清除", Toast.LENGTH_SHORT).show();
                });
            }).start();
        });
        card.addView(clearRow);
        new Thread(() -> {
            long bytes = 0;
            try { bytes = OsmMapView.cacheSizeBytes(this); } catch (Throwable ignored) {}
            final long b = bytes;
            runOnUiThread(() -> {
                if (!isFinishing()) cacheVal.setText(
                        String.format(Locale.US, "%.1f MB", b / 1048576.0));
            });
        }).start();
        col.addView(card);
    }

    private int hiddenModuleCount() {
        MapLayoutState st = new MapLayoutState();
        st.deserializeHidden(Prefs.hiddenModules(this));
        return st.hiddenModuleCount();
    }

    private String hiddenModulesLabel() {
        int n = hiddenModuleCount();
        return n > 0 ? "已隐藏 " + n + " 个" : "无";
    }

    private boolean notificationAccessGranted() {
        try {
            String enabled = android.provider.Settings.Secure.getString(
                    getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(getPackageName());
        } catch (Throwable t) { return false; }
    }

    private String mapSourceName() {
        int m = Prefs.mapSourceMode(this);
        return m == 0 ? "自动" : m == 1 ? "仅高德" : "仅备用";
    }

    private void editCustomTileUrl(TextView val) {
        EditText input = new EditText(this);
        input.setHint("https://example.com/tiles/{z}/{x}/{y}.png");
        input.setText(Prefs.customTileUrl(this));
        input.setSingleLine(true);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.SUB);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        input.setBackground(Ui.rounded(Ui.withAlpha(Ui.BTN, 0xCC), Ui.GLASS_EDGE, 12, this));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        new GlassDialog(this).title("自定义图源")
                .message("填写 XYZ 瓦片地址模板，必须包含 {z}、{x}、{y}。留空保存则清除。坐标系按 WGS-84 处理。")
                .view(input)
                .positive("保存", () -> {
                    String u = input.getText().toString().trim();
                    if (!u.isEmpty() && !TileMath.isValidCustomTemplate(u)) {
                        Toast.makeText(this, "地址无效：需 http(s) 开头且包含 {z}/{x}/{y}",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    Prefs.setCustomTileUrl(this, u);
                    if (!u.isEmpty()) Prefs.setTileSource(this, TileMath.SRC_CUSTOM);
                    val.setText(u.isEmpty() ? "未设置" : "已设置");
                    Toast.makeText(this, u.isEmpty() ? "已清除自定义图源"
                            : "已保存并切换为自定义图源，返回主页生效", Toast.LENGTH_LONG).show();
                })
                .negative("取消", null)
                .show();
    }

    // ---------------- 仪表 ----------------
    private void buildGaugeSection() {
        LinearLayout card = Ui.card(this);

        // visual style preview cards
        TextView styleLab = Ui.text(this, "仪表风格", 15, Ui.TEXT, true);
        styleLab.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 2));
        card.addView(styleLab);
        TextView styleSub = Ui.text(this,
                "外太空陨石带+流星 · 极速减速余韵缓慢退 · 经典隧道光圈扩散",
                12, Ui.SUB, false);
        styleSub.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 10));
        card.addView(styleSub);
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 10));
        final LinearLayout[] styleCards = new LinearLayout[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout sc = new LinearLayout(this);
            sc.setOrientation(LinearLayout.VERTICAL);
            sc.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
            Ui.StylePreviewView preview = new Ui.StylePreviewView(this, i);
            sc.addView(preview, new LinearLayout.LayoutParams(-1, Ui.dp(this, 92)));
            TextView name = Ui.text(this, DashMath.STYLE_NAMES[i], 15, Ui.TEXT, true);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = Ui.dp(this, 8);
            sc.addView(name, nlp);
            TextView dsub = Ui.text(this, DashMath.STYLE_SUBS[i], 11, Ui.SUB, false);
            dsub.setGravity(Gravity.CENTER);
            dsub.setMaxLines(2);
            dsub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sc.addView(dsub, new LinearLayout.LayoutParams(-1, -2));
            sc.setClickable(true);
            sc.setOnClickListener(v -> {
                Prefs.setDashStyle(this, idx);
                styleStyleCards(styleCards);
                Toast.makeText(this, DashMath.STYLE_NAMES[idx] + "风格，返回主页生效",
                        Toast.LENGTH_SHORT).show();
            });
            styleCards[i] = sc;
            LinearLayout.LayoutParams lp = Ui.weight(1, -2);
            if (i > 0) lp.leftMargin = Ui.dp(this, 10);
            cards.addView(sc, lp);
        }
        styleStyleCards(styleCards);
        card.addView(cards);
        card.addView(Ui.divider(this));

        // default mode segmented
        card.addView(segmentedRow("默认模式", "打开应用先显示哪种仪表",
                new String[]{"地图仪表", "纯仪表"}, Prefs.dashMode(this),
                idx -> Prefs.setDashMode(this, idx)));
        card.addView(Ui.divider(this));

        // v2.24 left-module multi-select: fewer modules, the
        // remaining group centres vertically (pure + map arc)
        TextView modLab = Ui.text(this, "左侧数据模块", 15, Ui.TEXT, true);
        modLab.setPadding(Ui.dp(this, 10), Ui.dp(this, 10),
                Ui.dp(this, 10), Ui.dp(this, 2));
        card.addView(modLab);
        TextView modSub = Ui.text(this,
                "关掉的隐藏，剩下的自动居中。",
                12, Ui.SUB, false);
        modSub.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10),
                Ui.dp(this, 6));
        card.addView(modSub);
        int[] modIcons = {Icons.ROUTE, Icons.GAUGE, Icons.BOLT,
                Icons.COMPASS, Icons.LAYERS, Icons.EYE, Icons.SUN,
                Icons.PIN, Icons.TIMER};
        for (int i = 0; i < DashMath.MODULE_COUNT; i++) {
            final int idx = i;
            card.addView(switchRow(modIcons[i],
                    DashMath.MODULE_NAMES[i], "显示" + DashMath.MODULE_NAMES[i],
                    DashMath.moduleOn(Prefs.moduleMask(this), idx), on -> {
                        int mask = Prefs.moduleMask(this);
                        mask = on ? mask | (1 << idx)
                                : mask & ~(1 << idx);
                        Prefs.setModuleMask(this, mask);
                    }));
            card.addView(Ui.divider(this));
        }

        // particle density segmented
        card.addView(segmentedRow("极速粒子强度",
                "粒子越多越震撼；卡顿发热时自动降载，也可手动调低",
                DashMath.PARTICLE_LEVEL_NAMES, Prefs.particleLevel(this),
                idx -> Prefs.setParticleLevel(this, idx)));
        card.addView(Ui.divider(this));

        // v2.17 responsiveness: presets + two sliders. Sliders save
        // immediately; long-press demo on the home page previews the
        // feel at the current setting.
        final SeekBar[] sensBars = new SeekBar[4];
        int presetSel = 1;
        for (int i = 0; i < Sensitivity.PRESETS.length; i++)
            if (Prefs.speedSensitivity(this) == Sensitivity.PRESETS[i]
                    && Prefs.fxSensitivity(this) == Sensitivity.PRESETS[i])
                presetSel = i;
        card.addView(segmentedRow("灵敏度预设",
                "点预设同时设置下面两个滑杆。",
                Sensitivity.PRESET_NAMES, presetSel, idx -> {
                    int v = Sensitivity.PRESETS[idx];
                    Prefs.setSpeedSensitivity(this, v);
                    Prefs.setFxSensitivity(this, v);
                    Prefs.setAccelFxSensitivity(this, v);
                    Prefs.setBrakeFxSensitivity(this, v);
                    for (SeekBar b : sensBars)
                        if (b != null) b.setProgress(v);
                    Toast.makeText(this, Sensitivity.PRESET_NAMES[idx]
                            + "灵敏度，返回主页生效；长按速度盘可演示预览",
                            Toast.LENGTH_SHORT).show();
                }));
        card.addView(Ui.divider(this));
        LinearLayout speedSensRow = sliderRow(Icons.GAUGE, "速度灵敏度",
                "越高数字跟得越紧，静止仍为 0。",
                0, 100, 5, Prefs.speedSensitivity(this), "",
                v -> Prefs.setSpeedSensitivity(this, v));
        sensBars[0] = findSeekBar(speedSensRow);
        card.addView(speedSensRow);
        card.addView(Ui.divider(this));
        LinearLayout fxSensRow = sliderRow(Icons.BOLT, "动效灵敏度",
                "越高动效响应越快。",
                0, 100, 5, Prefs.fxSensitivity(this), "",
                v -> Prefs.setFxSensitivity(this, v));
        sensBars[1] = findSeekBar(fxSensRow);
        card.addView(fxSensRow);
        card.addView(Ui.divider(this));
        LinearLayout accelSensRow = sliderRow(Icons.BOLT, "加速动画灵敏度",
                "越高轻拧油门动画越明显。",
                0, 100, 5, Prefs.accelFxSensitivity(this), "",
                v -> Prefs.setAccelFxSensitivity(this, v));
        sensBars[2] = findSeekBar(accelSensRow);
        card.addView(accelSensRow);
        card.addView(Ui.divider(this));
        LinearLayout brakeSensRow = sliderRow(Icons.GAUGE, "刹车动画灵敏度",
                "越高轻刹/滑行红效越明显。",
                0, 100, 5, Prefs.brakeFxSensitivity(this), "",
                v -> Prefs.setBrakeFxSensitivity(this, v));
        sensBars[3] = findSeekBar(brakeSensRow);
        card.addView(brakeSensRow);
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.MOON, "外太空背景",
                "月球风格的深空背景。",
                Prefs.spaceBg(this), on -> Prefs.setSpaceBg(this, on)));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.GAUGE, "陨石带",
                "斜贯画面的陨石带与前景岩石，缓慢漂移翻滚",
                Prefs.asteroidBelt(this), on -> Prefs.setAsteroidBelt(this, on)));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.SUN, "流星",
                "月球风格静止时偶有流星飞过（约每 6–14 秒）",
                Prefs.meteors(this), on -> Prefs.setMeteors(this, on)));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.EYE, "隧道光圈",
                "经典/极速的隧道扩散效果。",
                Prefs.tunnelRings(this), on -> Prefs.setTunnelRings(this, on)));
        card.addView(Ui.divider(this));
        card.addView(segmentedRow("隧道形态",
                "只影响经典风格。",
                new String[]{"长方形隧道", "圆形隧道"},
                Prefs.tunnelShape(this),
                idx -> Prefs.setTunnelShape(this, idx)));
        card.addView(Ui.divider(this));

        // sliders: overspeed + gauge max
        final int[] overVal = {Prefs.overspeedKmh(this)};
        final int[] gaugeVal = {Prefs.gaugeMaxKmh(this)};
        card.addView(sliderRow(Icons.BELL, "超速提醒阈值", "超过变色闪烁并语音提醒",
                10, 200, 5, overVal[0], "km/h", v -> overVal[0] = v));
        card.addView(Ui.divider(this));
        card.addView(sliderRow(Icons.GAUGE, "表盘满量程", "弧表最大刻度",
                40, 300, 10, gaugeVal[0], "km/h", v -> gaugeVal[0] = v));
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 10));
        Button save = Ui.accentButton(this, "保存阈值 / 量程", 15, Ui.ACCENT);
        save.setOnClickListener(v -> {
            Prefs.get(this).edit().putInt("overspeed_kmh", overVal[0])
                    .putInt("gauge_max_kmh", gaugeVal[0]).apply();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(save, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));
        card.addView(btnRow);
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.RULER, "速度单位 mph",
                "关 = km/h", Prefs.useMph(this),
                on -> Prefs.get(this).edit().putBoolean("use_mph", on).apply()));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.BELL, "超速语音提醒",
                "TTS 播报超速", Prefs.ttsEnabled(this),
                on -> Prefs.get(this).edit().putBoolean("tts", on).apply()));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.COMPASS, "倾角校准",
                "车身扶正、手机固定后点此校准为 0°", null, v -> calibrateLean()));
        col.addView(card);
    }

    private void styleStyleCards(LinearLayout[] cards) {
        int sel = Prefs.dashStyle(this);
        int[] accents = {0xFF9FD0FF, 0xFFFFC400, 0xFF22E6A8};
        for (int i = 0; i < cards.length; i++) {
            cards[i].setBackground(i == sel
                    ? Ui.glassAccent(this, 18, accents[i])
                    : Ui.glass(this, 18));
        }
    }

    private LinearLayout segmentedRow(String title, String sub, String[] labels,
                                      int selected, Ui.OnSegment cb) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 12));
        TextView t = Ui.text(this, title, 15, Ui.TEXT, true);
        wrap.addView(t);
        TextView st = Ui.text(this, sub, 12, Ui.SUB, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(this, 3);
        slp.bottomMargin = Ui.dp(this, 10);
        wrap.addView(st, slp);
        wrap.addView(Ui.segmented(this, labels, selected, cb),
                new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private interface OnSlider { void onValue(int v); }

    private static SeekBar findSeekBar(LinearLayout wrap) {
        for (int i = 0; i < wrap.getChildCount(); i++)
            if (wrap.getChildAt(i) instanceof SeekBar)
                return (SeekBar) wrap.getChildAt(i);
        return null;
    }

    private LinearLayout sliderRow(int icon, String title, String sub,
                                   int min, int max, int step, int value,
                                   String unit, OnSlider cb) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 6));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Icons.IconView iv = new Icons.IconView(this, icon, Ui.chipColor(icon * 7 + title.length()));
        head.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        texts.addView(Ui.text(this, title, 15.5f, Ui.TEXT, false));
        texts.addView(Ui.text(this, sub, 12, Ui.SUB, false));
        head.addView(texts, Ui.weight(1, -2));
        TextView val = Ui.valueText(this, value + " " + unit);
        head.addView(val);
        wrap.addView(head);
        SeekBar sb = new SeekBar(this);
        sb.setMax((max - min) / step);
        sb.setProgress(Math.max(0, Math.min(sb.getMax(), (value - min) / step)));
        Ui.styleSeekBar(this, sb);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int v = min + progress * step;
                val.setText(v + " " + unit);
                cb.onValue(v);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 44));
        sbLp.leftMargin = Ui.dp(this, 44);
        wrap.addView(sb, sbLp);
        return wrap;
    }


    // ---------------- 音乐 (v2.30 split out of 地图) ----------------
    private void buildMusicSection() {
        LinearLayout card = Ui.card(this);
        // v2.11 music mini-page
        card.addView(switchRow(Icons.BELL, "音乐小页",
                "左滑打开音乐页，需通知使用权。",
                Prefs.musicPage(this),
                on -> Prefs.setMusicPage(this, on)));
        card.addView(Ui.divider(this));
        // v2.64 NetEase online lyric by song id
        card.addView(switchRow(Icons.BELL, "网易云联网歌词",
                "网易云不给歌词句时按歌曲ID联网取歌词。",
                Prefs.musicNeteaseOnlineLyric(this),
                on -> Prefs.setMusicNeteaseOnlineLyric(this, on)));
        card.addView(Ui.divider(this));
        // v2.25 music border effect + range + progress style
        card.addView(switchRow(Icons.EYE, "长方形隧道",
                "音乐页背景的长方形透视隧道。",
                Prefs.musicRectTunnel(this),
                on -> Prefs.setMusicRectTunnel(this, on)));
        card.addView(Ui.divider(this));
        card.addView(segmentedRow("音波鼓点来源",
                "真实采样仅本地分析不录音；不用录音则模拟节拍。",
                new String[]{"真实采样", "不用录音"},
                Prefs.musicSonicRealAudio(this) ? 0 : 1,
                idx -> {
                    Prefs.setMusicSonicRealAudio(this, idx == 0);
                    if (idx == 0 && checkSelfPermission(
                            android.Manifest.permission.RECORD_AUDIO)
                            != android.content.pm.PackageManager
                                    .PERMISSION_GRANTED) {
                        Prefs.setSonicPermAsked(this);
                        requestPermissions(new String[]{
                                android.Manifest.permission
                                        .RECORD_AUDIO}, 101);
                    }
                }));
        card.addView(Ui.divider(this));
        // v2.43 sonic sub-options (corrected meanings), only
        // visible when 音波 is
        // the selected border effect （选择音波按钮后下面出来）
        LinearLayout sonicSub = new LinearLayout(this);
        sonicSub.setOrientation(LinearLayout.VERTICAL);
        // v2.49 光晕亮度: only appears when 光晕律动 selected
        LinearLayout glowBrightWrap = new LinearLayout(this);
        glowBrightWrap.setOrientation(LinearLayout.VERTICAL);
        glowBrightWrap.addView(Ui.divider(this));
        glowBrightWrap.addView(sliderRow(Icons.BOLT, "光晕亮度",
                "光晕律动每个光团的亮度，越大越亮。",
                0, 100, 5, Prefs.musicGlowBright(this), "",
                v -> Prefs.setMusicGlowBright(this, v)));
        glowBrightWrap.setVisibility(
                Prefs.musicSonicStyle(this)
                        == MusicState.SONIC_STYLE_GLOW
                        ? View.VISIBLE : View.GONE);
        sonicSub.addView(segmentedRow("音波样式",
                "镜面反射：金色分层镜面；光晕律动：分频圆弧光晕沿边移动。",
                new String[]{"镜面反射", "光晕律动"},
                Prefs.musicSonicStyle(this),
                idx -> {
                    Prefs.setMusicSonicStyle(this, idx);
                    glowBrightWrap.setVisibility(
                            idx == MusicState.SONIC_STYLE_GLOW
                                    ? View.VISIBLE : View.GONE);
                }));
        sonicSub.addView(glowBrightWrap);
        sonicSub.addView(Ui.divider(this));
        sonicSub.addView(switchRow(Icons.EYE, "音波时隧道向里收缩",
                "选音波时隧道向里收缩，与鼓波同向。",
                Prefs.musicSonicTunnelInward(this),
                on -> Prefs.setMusicSonicTunnelInward(this, on)));
        sonicSub.setVisibility(
                Prefs.musicBorderEffect(this) == 2
                        ? View.VISIBLE : View.GONE);
        card.addView(segmentedRow("音乐边框特效",
                "四选一不叠加；选音波后出现样式与隧道方向选项。",
                new String[]{"海浪", "山丘", "音波", "关"},
                Prefs.musicBorderEffect(this) == 4 ? 3
                        : Prefs.musicBorderEffect(this),
                idx -> {
                    Prefs.setMusicBorderEffect(this,
                            idx == 3 ? 4 : idx);
                    sonicSub.setVisibility(idx == 2
                            ? View.VISIBLE : View.GONE);
                }));
        card.addView(sonicSub);
        card.addView(Ui.divider(this));
        card.addView(segmentedRow("音乐波纹范围",
                "海浪/山丘绕四周或仅下方，音波固定四周。",
                new String[]{"四周", "仅下方"},
                Prefs.musicWavePerimeter(this) ? 0 : 1,
                idx -> Prefs.setMusicWavePerimeter(this, idx == 0)));
        card.addView(Ui.divider(this));
        card.addView(sliderRow(Icons.BOLT, "音波灵敏度",
                "边缘音波与进度条山丘的波幅/律动强度，越大起伏越明显",
                0, 100, 5, Prefs.musicWaveSens(this), "",
                v -> Prefs.setMusicWaveSens(this, v)));
        card.addView(Ui.divider(this));
        card.addView(sliderRow(Icons.BOLT, "音波移动速度",
                "音波框向内移动的速度，越大越快。",
                0, 100, 5, Prefs.musicSonicSpeed(this), "",
                v -> Prefs.setMusicSonicSpeed(this, v)));
        card.addView(Ui.divider(this));
        card.addView(segmentedRow("音乐进度条",
                "波浪山丘（默认）或普通直条。",
                new String[]{"波浪山丘", "普通直条"},
                Prefs.musicProgressStyle(this),
                idx -> Prefs.setMusicProgressStyle(this, idx)));
        card.addView(Ui.divider(this));
        TextView musicInfo = Ui.text(this,
                "歌词只显示音乐 App 给出的当前句，需通知使用权。",
                12.5f, Ui.SUB, false);
        musicInfo.setPadding(Ui.dp(this, 10), Ui.dp(this, 6),
                Ui.dp(this, 10), Ui.dp(this, 8));
        card.addView(musicInfo);
        col.addView(card);
    }

    // ---------------- 记录 ----------------
    private void buildRecordSection() {
        LinearLayout card = Ui.card(this);
        card.addView(switchRow(Icons.ROUTE, "记录自动暂停",
                "停车 10 秒自动暂停，起步自动继续", Prefs.autoPause(this),
                on -> Prefs.get(this).edit().putBoolean("auto_pause", on).apply()));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.HISTORY, "轨迹历史",
                "查看记录、导出 GPX", null,
                v -> safeStart(new Intent(this, HistoryActivity.class))));
        card.addView(Ui.divider(this));
        // v2.28 rail slimming: 周边/更多 live here now
        card.addView(Ui.iconRow(this, Icons.PIN, "周边搜索",
                "充电站、加油站、停车场、电动车维修、目的地", null,
                v -> returnAction("poi")));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.LAYERS, "更多功能",
                "0-50 计时、倾角校准、雨天锁定、演示模式等", null,
                v -> {
                    try {
                        startActivityForResult(new Intent(this,
                                MoreActivity.class), 43);
                    } catch (Throwable e) {
                        Toast.makeText(this, "无法打开：" + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                }));
        col.addView(card);
    }

    /** Hand an action back to MainActivity (周边 menu etc.). */
    private void returnAction(String action) {
        Intent i = new Intent();
        i.putExtra("action", action);
        setResult(RESULT_OK, i);
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 43 && resultCode == RESULT_OK
                && data != null) {
            // forward 更多 actions （雨天锁定/计时/校准/演示） to main
            setResult(RESULT_OK, data);
            finish();
        }
    }

    // ---------------- 显示 ----------------
    private void buildDisplaySection() {
        LinearLayout card = Ui.card(this);
        card.addView(switchRow(Icons.EYE, "点按显示菜单",
                "点按展开导航栏，自动收起；关=常驻。",
                Prefs.tapMenu(this), on -> Prefs.setTapMenu(this, on)));
        card.addView(Ui.divider(this));
        TextView navPosVal = Ui.valueText(this,
                DashMath.NAV_POS_NAMES[Prefs.navPosition(this)]);
        card.addView(Ui.iconRow(this, Icons.LAYERS, "导航栏位置",
                "上面点顶部中央展开，左边从左边缘滑出。",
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
        card.addView(Ui.divider(this));
        TextView themeVal = Ui.valueText(this,
                Prefs.themeMode(this) == 0 ? "自动" : Prefs.themeMode(this) == 1 ? "日间" : "夜间");
        card.addView(Ui.iconRow(this, Icons.MOON, "主题", "日间 / 夜间 / 自动（昼夜）",
                themeVal, v -> {
                    int mode = (Prefs.themeMode(this) + 1) % 3;
                    Prefs.get(this).edit().putInt("theme_mode", mode).apply();
                    recreate();
                }));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.SUN, "亮度增强",
                "主页屏幕最亮（更耗电）", Prefs.brightnessBoost(this),
                on -> Prefs.get(this).edit().putBoolean("brightness_boost", on).apply()));
        card.addView(Ui.divider(this));
        card.addView(switchRow(Icons.EYE, "HUD 镜像",
                "投射到风挡时镜像显示", Prefs.hudMirror(this),
                on -> Prefs.get(this).edit().putBoolean("hud_mirror", on).apply()));
        col.addView(card);
    }

    // ---------------- 数据 ----------------
    private void buildDataSection() {
        LinearLayout card = Ui.card(this);
        card.addView(switchRow(Icons.TIMER, "重进自动清零本次行程",
                "打开应用时本次行程清零，总里程保留。",
                Prefs.resetTripOnLaunch(this),
                on -> Prefs.setResetTripOnLaunch(this, on)));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.TRASH, "重置本次行程",
                "本次里程/均速/最高速清零，总里程不受影响", null,
                v -> confirm("重置本次行程？", "本次里程/均速/最高速清零，总里程不受影响。",
                        () -> { Engine.get(this).resetTrip();
                                Toast.makeText(this, "已重置", Toast.LENGTH_SHORT).show(); })));
        card.addView(Ui.divider(this));
        double odoKm = 0;
        try { odoKm = Engine.get(this).odoM / 1000.0; } catch (Throwable ignored) {}
        card.addView(Ui.iconRow(this, Icons.DATABASE, "重置总里程",
                String.format(Locale.US, "当前 %.1f km，清零不可恢复（本次行程同步清零）", odoKm), null,
                v -> confirm("重置总里程？", "总里程将清零，此操作不可恢复。",
                        () -> { Engine.get(this).resetOdo();
                                Toast.makeText(this, "总里程已清零", Toast.LENGTH_SHORT).show();
                                recreate(); })));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.CHART, "诊断日志",
                "图源、瓦片统计、GPS、崩溃日志", null,
                v -> safeStart(new Intent(this, DiagActivity.class))));
        col.addView(card);
    }

    // ---------------- 关于 ----------------
    private void buildAboutSection() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.iconRow(this, Icons.INFO, "电摩仪表 EmotoDash " + Ui.versionLabel(this),
                "仅供参考，不能替代法定仪表；骑行中勿操作手机。",
                null, null));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.BOOK, "使用说明书",
                "详细说明见说明书或 GitHub。",
                null, v -> safeStart(new android.content.Intent(this, ManualActivity.class))));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.INFO, "GitHub 详细说明",
                "设置里只留简短说明，详细看 GitHub README。",
                null, v -> openUrl("https://github.com/zendincen-commits/EmotoDash")));
        card.addView(Ui.divider(this));
        card.addView(Ui.iconRow(this, Icons.SHIELD, "隐私",
                "数据保存在本机；地图请求会发送位置/大致区域。",
                null, null));
        col.addView(card);
    }

    // ---------------- helpers ----------------
    private interface OnToggle { void apply(boolean on); }

    private LinearLayout switchRow(int icon, String title, String sub,
                                   boolean initial, OnToggle cb) {
        Ui.ToggleView sw = new Ui.ToggleView(this, initial);
        sw.setOnClickListener(v -> {
            boolean on = !sw.isOn();
            sw.setOn(on);
            try { cb.apply(on); } catch (Throwable ignored) {}
        });
        return Ui.iconRow(this, icon, title, sub, sw, null);
    }

    private LinearLayout copyRow(int icon, String label, String value) {
        Button copy = Ui.button(this, "复制", 14);
        copy.setOnClickListener(v -> Util.copy(this, label, value));
        return Ui.iconRow(this, icon, label, value, copy, null);
    }

    private void confirm(String title, String msg, Runnable action) {
        GlassDialog.confirm(this, title, msg, "确定", false, () -> {
            try { action.run(); } catch (Throwable ignored) {}
        });
    }

    private void safeStart(Intent i) {
        try { startActivity(i); }
        catch (Throwable t) { Toast.makeText(this, "无法打开：" + t.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Throwable t) { Toast.makeText(this, "无法打开浏览器", Toast.LENGTH_SHORT).show(); }
    }

    /** Calibrate using Engine's latest raw lean/pitch (fed by MainActivity's
     *  rotation-vector sensor). No separate sensor registration here. */
    private void calibrateLean() {
        try {
            Engine e = Engine.get(this);
            if (!e.leanValid) {
                Toast.makeText(this, "传感器未就绪：请先回主页等倾角显示正常，车身扶正后再校准",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Prefs.setLeanCal(this, e.rawLeanDeg, e.rawPitchDeg);
            e.maxLeanL = 0; e.maxLeanR = 0;
            Toast.makeText(this, "倾角已校准为 0°", Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, "校准失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
