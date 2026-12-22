package com.xiaonongxingchen.emotodash;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Crash capture + lightweight diagnostics counters (tile success/fail). */
public final class Diag {
    private Diag() {}

    public static volatile int tileOk;
    public static volatile int tileFail;
    public static volatile int tilePlaceholder;
    public static volatile String lastTileError = "";
    public static volatile String currentSourceName = "";
    /** v2.24 lyric hunt: field NAMES only (never values), so a
     *  diagnostic log can show where 汽水音乐 hides the lyric
     *  line without recording any private content. */
    public static volatile String lyricFieldNames = "";
    /** v2.28 lyric source + keeper status (no lyric text). */
    public static volatile String lyricStatus = "";

    public static File crashFile(Context c) {
        return new File(c.getFilesDir(), "last_crash.txt");
    }

    public static void installCrashHandler(final Context appCtx) {
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            ErrorLog.logError("crash", ex);
            try {
                StringWriter sw = new StringWriter();
                ex.printStackTrace(new PrintWriter(sw));
                String text = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                        .format(new Date())
                        + "  thread=" + thread.getName() + "\n" + sw;
                FileOutputStream fos = new FileOutputStream(crashFile(appCtx));
                try { fos.write(text.getBytes(StandardCharsets.UTF_8)); }
                finally { fos.close(); }
                Prefs.get(appCtx).edit()
                        .putLong("crash_at", System.currentTimeMillis()).apply();
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(thread, ex);
        });
    }

    public static String readCrash(Context c) {
        try {
            File f = crashFile(c);
            if (!f.isFile()) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), 64 * 1024)];
            FileInputStream in = new FileInputStream(f);
            try {
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            } finally { in.close(); }
        } catch (Exception e) {
            return "";
        }
    }

    public static void clearCrash(Context c) {
        try { crashFile(c).delete(); } catch (Exception ignored) {}
        Prefs.get(c).edit().putLong("crash_seen_at", System.currentTimeMillis()).apply();
    }

    /** True if a crash was recorded since the user last saw/cleared it. */
    public static boolean hasUnseenCrash(Context c) {
        long at = Prefs.get(c).getLong("crash_at", 0);
        long seen = Prefs.get(c).getLong("crash_seen_at", 0);
        return at > seen && crashFile(c).isFile();
    }

    public static void markCrashSeen(Context c) {
        Prefs.get(c).edit().putLong("crash_seen_at", System.currentTimeMillis()).apply();
    }
}
