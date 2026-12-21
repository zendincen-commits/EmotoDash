import com.xiaonongxingchen.emotodash.MapLayoutState;

/** Desktop JVM checks for the map-page layout x visibility-tier
 *  state machine (v2.6 layouts, v2.7 tiers + long-press hides).
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/MapLayoutState.java tests/MapLayoutStateTest.java
 *  java -cp /tmp/tm MapLayoutStateTest */
public class MapLayoutStateTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        MapLayoutState s = new MapLayoutState();
        ok(s.isCabin() && s.geometryLayout() == MapLayoutState.CABIN,
                "starts in cabin layout");
        ok(s.isMinimal(), "v2.7: default tier is minimal （精简）");
        ok(s.scatterEnabled(), "scatter enabled by default");

        // tier cycle: minimal -> hidden -> full -> minimal
        ok(s.tapBlank() == MapLayoutState.TIER_HIDDEN && s.isHidden(),
                "tap blank: minimal -> hidden");
        ok(s.geometryLayout() == MapLayoutState.CABIN,
                "tier never changes geometry");
        ok(!s.tapCabin() && s.isCabin(), "tap cabin while hidden no-op");
        ok(s.tapBlank() == MapLayoutState.TIER_FULL && s.isFull(),
                "tap blank: hidden -> full");
        ok(s.tapBlank() == MapLayoutState.TIER_MINIMAL && s.isMinimal(),
                "tap blank: full -> minimal");

        // cabin -> scatter -> cabin (minimal tier)
        ok(s.tapCabin() && s.isScatter(), "tap cabin scatters");
        ok(s.geometryLayout() == MapLayoutState.SCATTER,
                "scatter geometry = screen centre");
        ok(s.isMinimal(), "scatter keeps minimal tier");
        ok(!s.tapCabin() && s.isScatter(),
                "tap cabin while scattered is a no-op");
        // tier cycle in scatter keeps scatter layout
        ok(s.tapBlank() == MapLayoutState.TIER_HIDDEN && s.isScatter(),
                "hide from scatter keeps layout");
        ok(s.geometryLayout() == MapLayoutState.SCATTER,
                "hidden scatter keeps screen-centre geometry");
        ok(!s.tapDataModule() && s.isScatter(),
                "tap module while hidden no-op");
        ok(s.tapBlank() == MapLayoutState.TIER_FULL && s.isScatter(),
                "hidden -> full restores scatter");
        ok(s.tapDataModule() && s.isCabin(),
                "tap speed disc/arc collects back to cabin");
        ok(s.isFull(), "collect keeps full tier");
        ok(!s.tapDataModule() && s.isCabin(),
                "tap data module in cabin layout is a no-op");

        // switch off: tap cabin keeps original behaviour (no scatter)
        s.setTier(MapLayoutState.TIER_MINIMAL);
        s.setScatterEnabled(false);
        ok(!s.tapCabin() && s.isCabin(),
                "switch off: tap cabin does not scatter");
        ok(s.tapBlank() == MapLayoutState.TIER_HIDDEN,
                "switch off: blank still cycles tiers");
        ok(s.tapBlank() == MapLayoutState.TIER_FULL && s.isCabin(),
                "switch off: cycle continues to full");

        // turning the switch off while scattered collects to cabin,
        // tier untouched
        s.setScatterEnabled(true);
        ok(s.tapCabin() && s.isScatter(), "switch back on: scatter works");
        s.setScatterEnabled(false);
        ok(s.isCabin() && s.isFull(),
                "switch off while scattered collects, tier kept");

        // restoreIfHidden (demo start) lands on minimal
        ok(!s.restoreIfHidden() && s.isFull(),
                "restoreIfHidden no-op when visible");
        s.tapBlank(); // full -> minimal
        s.tapBlank(); // minimal -> hidden
        ok(s.isHidden(), "hidden before demo restore");
        ok(s.restoreIfHidden() && s.isMinimal(),
                "restoreIfHidden lands on minimal");

        // ---- long-press individual module hides ----
        MapLayoutState m = new MapLayoutState();
        ok(m.hiddenModuleCount() == 0, "no modules hidden initially");
        ok(m.hideModule(MapLayoutState.MOD_CHIPS), "hide chips");
        ok(!m.hideModule(MapLayoutState.MOD_CHIPS), "hide twice no-op");
        ok(m.hideModule(MapLayoutState.MOD_ZOOM), "hide zoom column");
        ok(m.hideModule(MapLayoutState.MOD_TIME), "hide time capsule");
        ok(!m.hideModule(0) && !m.hideModule(999),
                "unknown module ids refused");
        ok(m.hiddenModuleCount() == 3, "three modules hidden");
        // secondary visibility: full tier only, minus hidden
        m.setTier(MapLayoutState.TIER_FULL);
        ok(!m.secondaryVisible(MapLayoutState.MOD_CHIPS),
                "hidden module stays hidden in full tier");
        ok(m.secondaryVisible(MapLayoutState.MOD_FOLLOW),
                "unhidden secondary shows in full tier");
        m.setTier(MapLayoutState.TIER_MINIMAL);
        ok(!m.secondaryVisible(MapLayoutState.MOD_FOLLOW),
                "minimal tier hides all secondary modules");
        m.setTier(MapLayoutState.TIER_HIDDEN);
        ok(!m.secondaryVisible(MapLayoutState.MOD_FOLLOW),
                "hidden tier hides all secondary modules");
        // persistence round-trip, sorted + garbage dropped
        String ser = m.serializeHidden();
        ok(ser.equals("1,3,8"), "serialize sorted ids: " + ser);
        MapLayoutState m2 = new MapLayoutState();
        m2.deserializeHidden(ser);
        ok(m2.hiddenModuleCount() == 3
                && m2.isModuleHidden(MapLayoutState.MOD_TIME),
                "deserialize round-trip");
        m2.deserializeHidden("2,abc,999,,7,");
        ok(m2.hiddenModuleCount() == 2
                && m2.isModuleHidden(MapLayoutState.MOD_FOLLOW)
                && m2.isModuleHidden(MapLayoutState.MOD_HEADING),
                "garbage ids dropped on load");
        m2.deserializeHidden(null);
        ok(m2.hiddenModuleCount() == 0, "null load clears");
        ok(m.restoreAllModules() == 3 && m.hiddenModuleCount() == 0,
                "restore all modules");
        ok(m.restoreAllModules() == 0, "restore again is empty");
        ok(m.serializeHidden().isEmpty(), "empty serialize");

        // ---- v2.8 demo respects tier + minimal entry gestures ----
        ok(MapLayoutState.demoTierFor(MapLayoutState.TIER_MINIMAL)
                == MapLayoutState.TIER_MINIMAL,
                "demo in minimal stays minimal");
        ok(MapLayoutState.demoTierFor(MapLayoutState.TIER_FULL)
                == MapLayoutState.TIER_FULL, "demo in full stays full");
        ok(MapLayoutState.demoTierFor(MapLayoutState.TIER_HIDDEN)
                == MapLayoutState.TIER_MINIMAL,
                "demo from hidden lifts to minimal");
        // begin/end demo round-trips every tier, layout untouched
        for (int tier : new int[]{MapLayoutState.TIER_FULL,
                MapLayoutState.TIER_MINIMAL, MapLayoutState.TIER_HIDDEN}) {
            MapLayoutState d = new MapLayoutState();
            d.tapCabin(); // scatter layout
            d.setTier(tier);
            int shown = d.beginDemo();
            ok(shown == MapLayoutState.demoTierFor(tier)
                    && d.tier() == shown, "beginDemo shows demo tier");
            ok(d.isScatter(), "demo never changes layout");
            ok(d.endDemo() == tier && d.tier() == tier,
                    "endDemo restores pre-demo tier " + tier);
            ok(d.endDemo() == -1, "endDemo without snapshot is -1");
        }
        // long-press essential module starts demo only in minimal
        ok(MapLayoutState.canLongPressDemo(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.CABIN, MapLayoutState.HIT_CABIN),
                "minimal cabin long-press = demo");
        ok(MapLayoutState.canLongPressDemo(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.SCATTER, MapLayoutState.HIT_DATA),
                "minimal disc/arc long-press = demo");
        ok(!MapLayoutState.canLongPressDemo(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.CABIN, MapLayoutState.HIT_DATA),
                "cabin layout data hit is not demo entry");
        ok(!MapLayoutState.canLongPressDemo(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.SCATTER, MapLayoutState.HIT_BLANK),
                "blank long-press is not demo entry");
        ok(!MapLayoutState.canLongPressDemo(MapLayoutState.TIER_FULL,
                MapLayoutState.CABIN, MapLayoutState.HIT_CABIN),
                "full tier long-press stays module-hide, not demo");
        ok(!MapLayoutState.canLongPressDemo(MapLayoutState.TIER_HIDDEN,
                MapLayoutState.SCATTER, MapLayoutState.HIT_DATA),
                "hidden tier long-press is not demo entry");
        // double-tap blank peeks dock only in minimal, in window
        ok(MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_MINIMAL, 200),
                "minimal double-tap in window peeks dock");
        ok(MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.DOUBLE_TAP_WINDOW_MS),
                "double-tap at window edge counts");
        ok(!MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.DOUBLE_TAP_WINDOW_MS + 1),
                "slow second tap is a single tap, not double");
        ok(!MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_MINIMAL, 0),
                "no previous tap = not double");
        ok(!MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_FULL, 200),
                "full tier double-tap does not peek (dock already there)");
        ok(!MapLayoutState.isDoubleTapDock(MapLayoutState.TIER_HIDDEN, 200),
                "hidden tier double-tap does not peek");
        // single-tap delay only for minimal blank taps
        ok(MapLayoutState.singleTapDelayMs(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.HIT_BLANK)
                == MapLayoutState.SINGLE_TAP_DELAY_MS,
                "minimal blank tap waits out double-tap window");
        ok(MapLayoutState.singleTapDelayMs(MapLayoutState.TIER_MINIMAL,
                MapLayoutState.HIT_CABIN) == 0,
                "minimal cabin tap reacts immediately");
        ok(MapLayoutState.singleTapDelayMs(MapLayoutState.TIER_FULL,
                MapLayoutState.HIT_BLANK) == 0,
                "full blank tap reacts immediately");
        ok(MapLayoutState.SINGLE_TAP_DELAY_MS
                <= MapLayoutState.DOUBLE_TAP_WINDOW_MS,
                "single-tap delay within double-tap window");

        System.out.println("MapLayoutStateTest OK (" + checks + " checks)");
    }
}
