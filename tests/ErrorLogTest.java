import com.xiaonongxingchen.emotodash.ErrorLog;

/** Desktop checks for ErrorLog sanitization (privacy masking).
 *  javac -encoding UTF-8 -cp ~/workspace/tools/android-sdk/platforms/android-34/android.jar
 *    -d /tmp/te app/src/main/java/com/xiaonongxingchen/emotodash/ErrorLog.java tests/ErrorLogTest.java
 *  java -cp /tmp/te ErrorLogTest */
public class ErrorLogTest {
    static int checks;
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        ok(!ErrorLog.sanitize("pos 38.053212,114.535494").contains("38.053"),
                "coordinates masked");
        ok(!ErrorLog.sanitize("id 6734013088778946561").contains("6734013"),
                "long numeric id masked");
        ok(!ErrorLog.sanitize("key=abcdef0123456789abcdef").contains("abcdef"),
                "key= value masked");
        ok(!ErrorLog.sanitize("hash a1b2c3d4e5f6a7b8c9d0").contains("a1b2c3"),
                "hex run masked");
        ok(ErrorLog.sanitize("歌词来源 title 字段").contains("歌词来源"),
                "normal text kept");
        ok(ErrorLog.sanitize("精度 ±37m 卫星 0/41").contains("37m"),
                "accuracy kept");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) sb.append('x');
        ok(ErrorLog.sanitize(sb.toString()).length() <= 302, "length capped");
        ok(ErrorLog.sanitize(null).isEmpty(), "null safe");
        ok(!ErrorLog.sanitize("a\nb").contains("\n"), "newlines flattened");
        System.out.println("ErrorLogTest OK " + checks);
    }
}
