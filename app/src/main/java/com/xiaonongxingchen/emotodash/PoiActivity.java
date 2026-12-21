package com.xiaonongxingchen.emotodash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.amap.api.maps.CoordinateConverter;
import com.amap.api.maps.model.LatLng;
import com.amap.api.services.core.LatLonPoint;
import com.amap.api.services.core.PoiItem;
import com.amap.api.services.help.Inputtips;
import com.amap.api.services.help.InputtipsQuery;
import com.amap.api.services.help.Tip;
import com.amap.api.services.poisearch.PoiResult;
import com.amap.api.services.poisearch.PoiSearch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Nearby POI + destination search (Gaode search SDK, needs key).
 * Tap a result: navigate with Gaode app (ride mode), web fallback,
 * or show it on the dashboard map.
 */
public class PoiActivity extends Activity {
    private EditText input;
    private TextView status;
    private ListView list;
    private final List<String[]> rows = new ArrayList<>(); // {title, sub, latGcj, lonGcj}
    private BaseAdapter adapter;
    private double myLatWgs, myLonWgs;
    private boolean hasMyLoc;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingTips;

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
        App.applyGaodePrivacyAndKey(this);
        String keyword = getIntent().getStringExtra("keyword");
        if (getIntent().hasExtra("lat")) {
            myLatWgs = getIntent().getDoubleExtra("lat", 0);
            myLonWgs = getIntent().getDoubleExtra("lon", 0);
            hasMyLoc = true;
        }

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
        head.addView(Ui.text(this, "  周边 / 目的地", 24, Ui.TEXT, true));
        root.addView(head);

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
        srLp.topMargin = Ui.dp(this, 10);
        input = new EditText(this);
        input.setHint("输入目的地或关键词，如：充电站");
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.SUB);
        input.setSingleLine(true);
        input.setBackground(Ui.rounded(Ui.TILE, Ui.TILE_EDGE, 10, this));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        if (keyword != null) input.setText(keyword);
        searchRow.addView(input, Ui.weight(1, Ui.dp(this, 52)));
        Button searchBtn = Ui.accentButton(this, "搜索", 16, Ui.ACCENT);
        searchBtn.setOnClickListener(v -> searchPoi(input.getText().toString().trim()));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 52));
        sbLp.leftMargin = Ui.dp(this, 8);
        searchRow.addView(searchBtn, sbLp);
        root.addView(searchRow, srLp);

        status = Ui.text(this, hasMyLoc ? "按距离排序（5 km 内）" : "未获取到当前位置，将按城市搜索", 14, Ui.SUB, false);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, -2);
        stLp.topMargin = Ui.dp(this, 8);
        root.addView(status, stLp);

        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, 8));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) {
                String[] r = rows.get(i);
                LinearLayout card = new LinearLayout(PoiActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Ui.glass(PoiActivity.this, 16));
                card.setPadding(Ui.dp(PoiActivity.this, 16), Ui.dp(PoiActivity.this, 10),
                        Ui.dp(PoiActivity.this, 16), Ui.dp(PoiActivity.this, 10));
                card.addView(Ui.text(PoiActivity.this, r[0], 18, Ui.TEXT, true));
                card.addView(Ui.text(PoiActivity.this, r[1], 14, Ui.SUB, false));
                return card;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> onRowTap(rows.get(pos)));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        listLp.topMargin = Ui.dp(this, 8);
        root.addView(list, listLp);
        setContentView(root);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (pendingTips != null) handler.removeCallbacks(pendingTips);
                String kw = s.toString().trim();
                if (kw.length() < 2) return;
                pendingTips = () -> requestTips(kw);
                handler.postDelayed(pendingTips, 450);
            }
        });

        if (keyword != null && !keyword.isEmpty()) searchPoi(keyword);
    }

    private LatLonPoint myGcjPoint() {
        if (!hasMyLoc) return null;
        try {
            LatLng ll = new CoordinateConverter(this)
                    .from(CoordinateConverter.CoordType.GPS)
                    .coord(new LatLng(myLatWgs, myLonWgs)).convert();
            return new LatLonPoint(ll.latitude, ll.longitude);
        } catch (Exception e) {
            return new LatLonPoint(myLatWgs, myLonWgs);
        }
    }

    private void searchPoi(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            Toast.makeText(this, "请输入关键词", Toast.LENGTH_SHORT).show();
            return;
        }
        status.setText("搜索中：" + keyword + " …");
        try {
            PoiSearch.Query query = new PoiSearch.Query(keyword, "", "");
            query.setPageSize(20);
            query.setPageNum(1);
            query.setDistanceSort(true);
            PoiSearch search = new PoiSearch(this, query);
            LatLonPoint center = myGcjPoint();
            if (center != null) search.setBound(new PoiSearch.SearchBound(center, 5000, true));
            search.setOnPoiSearchListener(new PoiSearch.OnPoiSearchListener() {
                @Override
                public void onPoiSearched(PoiResult result, int code) {
                    runOnUiThread(() -> {
                        rows.clear();
                        if (code == 1000 && result != null && result.getPois() != null) {
                            for (PoiItem poi : result.getPois()) {
                                LatLonPoint p = poi.getLatLonPoint();
                                if (p == null) continue;
                                String dist = poi.getDistance() > 0
                                        ? (poi.getDistance() < 1000 ? poi.getDistance() + " m"
                                                : String.format(Locale.US, "%.1f km", poi.getDistance() / 1000.0))
                                        : "";
                                String sub = (dist.isEmpty() ? "" : dist + " · ")
                                        + nullSafe(poi.getTypeDes()) + " " + nullSafe(poi.getSnippet());
                                rows.add(new String[]{poi.getTitle(), sub.trim(),
                                        String.valueOf(p.getLatitude()), String.valueOf(p.getLongitude())});
                            }
                        }
                        status.setText(rows.isEmpty()
                                ? "无结果（错误码 " + code + "，请检查 Key/网络/位置）"
                                : "找到 " + rows.size() + " 个结果，点按导航");
                        adapter.notifyDataSetChanged();
                    });
                }
                @Override public void onPoiItemSearched(PoiItem item, int code) {}
            });
            search.searchPOIAsyn();
        } catch (Exception e) {
            status.setText("搜索失败：" + e.getMessage());
        }
    }

    private void requestTips(String keyword) {
        try {
            InputtipsQuery q = new InputtipsQuery(keyword, "");
            LatLonPoint center = myGcjPoint();
            if (center != null) q.setLocation(center);
            Inputtips tips = new Inputtips(this, q);
            tips.setInputtipsListener(new Inputtips.InputtipsListener() {
                @Override
                public void onGetInputtips(List<Tip> tipList, int code) {
                    if (code != 1000 || tipList == null) return;
                    runOnUiThread(() -> {
                        // Only replace list if user hasn't run a POI search meanwhile:
                        // tips are suggestions while typing.
                        if (!input.getText().toString().trim().equals(keyword)) return;
                        rows.clear();
                        for (Tip t : tipList) {
                            LatLonPoint p = t.getPoint();
                            rows.add(new String[]{t.getName(),
                                    (nullSafe(t.getDistrict()) + " " + nullSafe(t.getAddress())).trim(),
                                    p == null ? "" : String.valueOf(p.getLatitude()),
                                    p == null ? "" : String.valueOf(p.getLongitude())});
                        }
                        status.setText("输入提示，点按导航或点「搜索」查周边");
                        adapter.notifyDataSetChanged();
                    });
                }
            });
            tips.requestInputtipsAsyn();
        } catch (Exception ignored) {}
    }

    private String nullSafe(String s) { return s == null ? "" : s; }

    private void onRowTap(String[] row) {
        if (row[2].isEmpty() || row[3].isEmpty()) {
            searchPoi(row[0]);
            return;
        }
        double lat, lon;
        try {
            lat = Double.parseDouble(row[2]);
            lon = Double.parseDouble(row[3]);
        } catch (Exception e) {
            Toast.makeText(this, "地点坐标无效", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(row[0])
                .setMessage(row[1])
                .setPositiveButton("高德导航（骑行）", (d, w) -> navigate(lat, lon, row[0]))
                .setNeutralButton("在仪表地图显示", (d, w) -> {
                    Intent result = new Intent();
                    result.putExtra("dest_lat", lat);
                    result.putExtra("dest_lon", lon);
                    result.putExtra("dest_name", row[0]);
                    setResult(RESULT_OK, result);
                    finish();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void navigate(double latGcj, double lonGcj, String name) {
        // Gaode app ride-route intent; dev=0 means destination is already GCJ-02, t=3 ride.
        String uri = "amapuri://route/plan/?sourceApplication=EmotoDash"
                + "&dlat=" + latGcj + "&dlon=" + lonGcj
                + "&dname=" + Uri.encode(name == null ? "" : name) + "&dev=0&t=3";
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
        } catch (Exception e) {
            String web = "https://uri.amap.com/navigation?to=" + lonGcj + "," + latGcj + ","
                    + Uri.encode(name == null ? "" : name) + "&mode=ride&src=EmotoDash&coordinate=gaode&callnative=0";
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(web)));
            } catch (Exception e2) {
                Toast.makeText(this, "未找到高德地图或浏览器", Toast.LENGTH_LONG).show();
            }
        }
    }
}
