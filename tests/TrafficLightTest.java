import com.xiaonongxingchen.emotodash.TrafficLight;

/** Desktop JVM checks for v2.5 traffic-light parsing/state.
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/TrafficLight.java tests/TrafficLightTest.java
 *  java -cp /tmp/tm TrafficLightTest */
public class TrafficLightTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }
    static void parsed(String text, int color, int sec) {
        int[] r = TrafficLight.parseText(text);
        ok(r != null && r[0] == color && r[1] == sec,
                "parse: " + text + " -> " + (r == null ? "null" : r[0] + "/" + r[1]));
    }
    static void noParse(String text) {
        ok(TrafficLight.parseText(text) == null, "no parse: " + text);
    }

    public static void main(String[] args) {
        // notification text formats
        parsed("红灯 23秒", TrafficLight.RED, 23);
        parsed("前方红灯，还剩23秒", TrafficLight.RED, 23);
        parsed("绿灯 8秒", TrafficLight.GREEN, 8);
        parsed("黄灯3秒", TrafficLight.YELLOW, 3);
        parsed("红灯还剩 45 s", TrafficLight.RED, 45);
        parsed("23秒后变绿", TrafficLight.RED, 23);
        parsed("还剩12秒变红灯", TrafficLight.GREEN, 12);
        // must not fabricate from unrelated numbers
        noParse("前方300米右转，预计12分钟到达");
        noParse("当前速度 23 km/h");
        noParse("红绿灯路口直行");
        noParse("");
        noParse(null);
        noParse("红灯 999秒"); // out of range

        // broadcast fields (KEY_TYPE 60073)
        int[] r = TrafficLight.parseBroadcast(null, 23, null);
        ok(r != null && r[0] == TrafficLight.RED && r[1] == 23,
                "redLightCountDownSeconds implies red");
        r = TrafficLight.parseBroadcast("green", "9", null);
        ok(r != null && r[0] == TrafficLight.GREEN && r[1] == 9,
                "status word wins");
        r = TrafficLight.parseBroadcast(2, 17, null);
        ok(r != null && r[0] == TrafficLight.RED && r[1] == 17,
                "numeric status not guessed, countdown implies red");
        r = TrafficLight.parseBroadcast(null, null,
                "[{\"dir\":1,\"redLightCountDownSeconds\":31}]");
        ok(r != null && r[0] == TrafficLight.RED && r[1] == 31,
                "lightsData JSON countdown");
        ok(TrafficLight.parseBroadcast(null, null, null) == null,
                "empty broadcast -> null");
        ok(TrafficLight.parseBroadcast("red", null, null) == null,
                "colour without seconds -> null (no fabrication)");

        // live state: counts down, hides when stale
        TrafficLight.clear();
        ok(TrafficLight.current(100000) == null, "no data -> hidden");
        TrafficLight.update(TrafficLight.RED, 23, 100000);
        int[] cur = TrafficLight.current(100000);
        ok(cur != null && cur[0] == TrafficLight.RED && cur[1] == 23,
                "fresh data shown");
        cur = TrafficLight.current(103400);
        ok(cur != null && cur[1] == 20, "counts down per second: "
                + (cur == null ? -1 : cur[1]));
        ok(TrafficLight.current(105001) == null,
                "stale >5s -> hidden");
        TrafficLight.update(TrafficLight.GREEN, 2, 200000);
        ok(TrafficLight.current(203000) == null,
                "countdown exhausted -> hidden");
        TrafficLight.clear();
        ok(TrafficLight.current(200000) == null, "clear hides");

        System.out.println("TrafficLightTest OK (" + checks + " checks)");
    }
}
