package com.xiaonongxingchen.emotodash;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Map-page layout state machine (pure Java, desktop-tested).
 *
 * Two orthogonal axes (v2.7):
 *
 * Layout (geometry):
 *  - CABIN:   right-side instrument cabin; map follow centre is offset
 *             to the centre of the visible area left of the cabin.
 *  - SCATTER: cabin data dispersed — big speed disc left, vertical
 *             arc data module at the right edge (v2.7; v2.6 had seven
 *             edge modules); map follow centre is the screen centre.
 *
 * Visibility tier (tap blank map to cycle 全显 -> 精简 -> 全隐）:
 *  - TIER_FULL:    every module shows (subject to long-press hides).
 *  - TIER_MINIMAL: only what riding needs — cabin layout keeps just
 *                  the instrument cabin; scattered layout keeps just
 *                  the speed disc + right arc module. The traffic-
 *                  light card still shows in both (real data only).
 *                  Default tier on entering the map page.
 *  - TIER_HIDDEN:  only full-screen map + self marker (Gaode logo /
 *                  tile attribution stay — licence, not modules).
 *
 * Long-press a secondary module to hide just that one (persisted via
 * serializeHidden/deserializeHidden); Settings -> 地图 restores all.
 * Essential modules (cabin, speed disc, arc module, dock) can never
 * be individually hidden, so the rider can always get back.
 *
 * Transitions:
 *  - tapCabin():       CABIN -> SCATTER when the settings switch
 *                      ("点按仪表舱分散数据") is on, else no-op.
 *  - tapDataModule():  SCATTER -> CABIN (tap speed disc / arc module).
 *  - tapBlank():       cycles the visibility tier.
 *  - setScatterEnabled(false) while scattered collects back to CABIN.
 */
public final class MapLayoutState {
    public static final int CABIN = 0;
    public static final int SCATTER = 1;
    /** v2.6 compat alias: the all-hidden state is now a tier. */
    public static final int HIDDEN = 2;

    public static final int TIER_FULL = 0;
    public static final int TIER_MINIMAL = 1;
    public static final int TIER_HIDDEN = 2;

    // Secondary modules that can be long-press hidden individually.
    public static final int MOD_CHIPS = 1;    // 路况/卫星/夜间 (Gaode)
    public static final int MOD_FOLLOW = 2;   // 跟随 button
    public static final int MOD_ZOOM = 3;     // 缩放 + 回到我 column
    public static final int MOD_SOURCE = 4;   // fallback 图源 chip
    public static final int MOD_BANNER = 5;   // fallback banner row
    public static final int MOD_NIGHT = 6;    // fallback 夜暗 button
    public static final int MOD_HEADING = 7;  // scattered 航向 capsule
    public static final int MOD_TIME = 8;     // scattered clock capsule
    public static final int MOD_BATTERY = 9;  // scattered 电量/GPS capsule
    public static final int MOD_ADDRESS = 10; // scattered address capsule

    public static final int[] HIDEABLE_MODULES = {
            MOD_CHIPS, MOD_FOLLOW, MOD_ZOOM, MOD_SOURCE, MOD_BANNER,
            MOD_NIGHT, MOD_HEADING, MOD_TIME, MOD_BATTERY, MOD_ADDRESS};

    public static String moduleName(int id) {
        switch (id) {
            case MOD_CHIPS: return "路况/卫星/夜间";
            case MOD_FOLLOW: return "跟随按钮";
            case MOD_ZOOM: return "缩放/回到我";
            case MOD_SOURCE: return "图源按钮";
            case MOD_BANNER: return "备用地图横幅";
            case MOD_NIGHT: return "夜暗按钮";
            case MOD_HEADING: return "航向模块";
            case MOD_TIME: return "时间模块";
            case MOD_BATTERY: return "电量模块";
            case MOD_ADDRESS: return "地址天气模块";
            default: return "模块";
        }
    }

    public static boolean isHideable(int id) {
        for (int m : HIDEABLE_MODULES) if (m == id) return true;
        return false;
    }

    private int layout = CABIN;
    private int tier = TIER_MINIMAL;
    private boolean scatterEnabled = true;
    // v2.11 music mini-page: swipe left on the speed card/disc opens
    // it over the cabin (cabin layout) / right arc (scatter layout);
    // swipe right returns. Orthogonal to layout + tier, except the
    // hidden tier and demo always close it.
    private boolean musicEnabled = true;
    private boolean musicOpen;
    private final Set<Integer> hiddenModules = new HashSet<>();

    public int layout() { return layout; }
    public boolean isCabin() { return layout == CABIN; }
    public boolean isScatter() { return layout == SCATTER; }
    public int tier() { return tier; }
    public boolean isFull() { return tier == TIER_FULL; }
    public boolean isMinimal() { return tier == TIER_MINIMAL; }
    public boolean isHidden() { return tier == TIER_HIDDEN; }
    public boolean scatterEnabled() { return scatterEnabled; }

    /** Layout whose geometry (map centre etc.) should be on screen;
     *  the tier never changes geometry, only module visibility. */
    public int geometryLayout() { return layout; }

    public void setScatterEnabled(boolean on) {
        scatterEnabled = on;
        if (!on && layout == SCATTER) layout = CABIN;
    }

    // ---------- v2.11 music mini-page ----------
    public boolean musicEnabled() { return musicEnabled; }
    public boolean musicOpen() { return musicOpen; }

    public void setMusicEnabled(boolean on) {
        musicEnabled = on;
        if (!on) musicOpen = false;
    }

    /** Swipe left on the speed card (cabin) / speed disc (scatter):
     *  open the music page. @return true if it opened. */
    public boolean swipeLeftMusic() {
        if (!musicEnabled || musicOpen || tier == TIER_HIDDEN)
            return false;
        musicOpen = true;
        return true;
    }

    /** Swipe right on the music page: back to the speed page.
     *  @return true if it closed. */
    public boolean swipeRightMusic() {
        if (!musicOpen) return false;
        musicOpen = false;
        return true;
    }

    /** Force-close (tier -> hidden, demo start, page switch).
     *  @return true if it was open. */
    public boolean closeMusic() {
        boolean was = musicOpen;
        musicOpen = false;
        return was;
    }

    /** @return true if the layout changed. */
    public boolean tapCabin() {
        if (layout == CABIN && tier != TIER_HIDDEN && scatterEnabled) {
            layout = SCATTER;
            return true;
        }
        return false;
    }

    /** @return true if the layout changed. */
    public boolean tapDataModule() {
        if (layout == SCATTER && tier != TIER_HIDDEN) {
            layout = CABIN;
            return true;
        }
        return false;
    }

    /** Tap blank map: cycle 全显 -> 精简 -> 全隐 -> 全显.
     *  @return the new tier. */
    public int tapBlank() {
        tier = tier == TIER_FULL ? TIER_MINIMAL
                : tier == TIER_MINIMAL ? TIER_HIDDEN : TIER_FULL;
        if (tier == TIER_HIDDEN) musicOpen = false;
        return tier;
    }

    public void setTier(int t) {
        tier = Math.max(TIER_FULL, Math.min(TIER_HIDDEN, t));
    }

    /** Force back to a visible tier (demo start). Lands on 精简 so
     *  the demo banner + essential modules show without clutter.
     *  @return true if the tier changed. */
    public boolean restoreIfHidden() {
        if (tier != TIER_HIDDEN) return false;
        tier = TIER_MINIMAL;
        return true;
    }

    // ---------- v2.8 demo respects the current tier + entry gestures --
    /** Tap classification shared with the activity's hit-testing. */
    public static final int HIT_BLANK = 0, HIT_CABIN = 1, HIT_DATA = 2;
    /** Second blank tap within this window = double-tap (dock peek). */
    public static final long DOUBLE_TAP_WINDOW_MS = 340;
    /** How long a minimal-tier blank tap waits for a possible second
     *  tap before cycling the tier (kept short so single taps still
     *  feel responsive). */
    public static final long SINGLE_TAP_DELAY_MS = 300;

    private int preDemoTier = -1;

    /** Tier the demo runs in when started from {@code fromTier}:
     *  full stays full, minimal stays minimal (the rider's v2.7
     *  complaint was demo only working in the full interface),
     *  hidden lifts to minimal so the banner + essentials show. */
    public static int demoTierFor(int fromTier) {
        return fromTier == TIER_HIDDEN ? TIER_MINIMAL
                : Math.max(TIER_FULL, Math.min(TIER_HIDDEN, fromTier));
    }

    /** Begin demo: snapshot the tier, move to the demo tier.
     *  @return the tier to display during the demo. */
    public int beginDemo() {
        preDemoTier = tier;
        tier = demoTierFor(tier);
        musicOpen = false;
        return tier;
    }

    /** End demo: restore the exact pre-demo tier (layout is never
     *  touched by demo). @return restored tier, or -1 if no demo
     *  snapshot exists. */
    public int endDemo() {
        if (preDemoTier < 0) return -1;
        tier = preDemoTier;
        preDemoTier = -1;
        return tier;
    }

    public boolean demoSnapshotActive() { return preDemoTier >= 0; }

    /** Minimal tier has no dock/settings entry, so long-pressing an
     *  essential module (cabin in cabin layout, speed disc / arc
     *  module in scatter) starts the demo in place. Full tier keeps
     *  long-press for hiding secondary modules instead. */
    public static boolean canLongPressDemo(int tier, int layout, int hit) {
        if (tier != TIER_MINIMAL) return false;
        return (layout == CABIN && hit == HIT_CABIN)
                || (layout == SCATTER && hit == HIT_DATA);
    }

    /** Double-tap blank in minimal tier peeks the dock (settings /
     *  more entry) without leaving the tier. */
    public static boolean isDoubleTapDock(int tier, long msSinceLastBlankTap) {
        return tier == TIER_MINIMAL && msSinceLastBlankTap > 0
                && msSinceLastBlankTap <= DOUBLE_TAP_WINDOW_MS;
    }

    /** Delay before a blank tap cycles the tier: only minimal-tier
     *  blank taps wait (to tell single from double); everything else
     *  reacts immediately. */
    public static long singleTapDelayMs(int tier, int hit) {
        return tier == TIER_MINIMAL && hit == HIT_BLANK
                ? SINGLE_TAP_DELAY_MS : 0;
    }

    // ---------- long-press individual module hides ----------
    public boolean isModuleHidden(int id) {
        return hiddenModules.contains(id);
    }

    /** Live view of the hidden set (views read it every frame). */
    public Set<Integer> hiddenModules() { return hiddenModules; }

    public int hiddenModuleCount() { return hiddenModules.size(); }

    /** Hide one secondary module. @return true if newly hidden. */
    public boolean hideModule(int id) {
        if (!isHideable(id)) return false;
        return hiddenModules.add(id);
    }

    /** Restore every long-press-hidden module. @return how many. */
    public int restoreAllModules() {
        int n = hiddenModules.size();
        hiddenModules.clear();
        return n;
    }

    /** Should a secondary module be drawn right now? Only in the
     *  full tier, and only if not individually hidden. Essential
     *  modules (cabin/disc/arc/traffic card) are handled by callers. */
    public boolean secondaryVisible(int id) {
        // v2.12: music page open -> secondary modules all hide so
        // nothing overlaps the page / top speed pill
        return tier == TIER_FULL && !musicOpen
                && !hiddenModules.contains(id);
    }

    /** Persisted form: sorted comma-separated ids, "" when none. */
    public String serializeHidden() {
        StringBuilder sb = new StringBuilder();
        for (int id : new TreeSet<>(hiddenModules)) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    /** Load persisted hides; unknown/garbage ids are dropped. */
    public void deserializeHidden(String s) {
        hiddenModules.clear();
        if (s == null) return;
        for (String part : s.split(",")) {
            try {
                int id = Integer.parseInt(part.trim());
                if (isHideable(id)) hiddenModules.add(id);
            } catch (NumberFormatException ignored) {}
        }
    }
}
