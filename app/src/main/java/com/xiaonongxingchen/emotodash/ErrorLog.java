package com.xiaonongxingchen.emotodash;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * v2.29 in-app error/event log for troubleshooting.
 *
 * Records key events (crash, lyric-parse state, location/map load,
 * media session) so the user can copy/share them back. Privacy:
 * messages are sanitized before storing — long hex/ID runs, decimal
 * coordinate-like numbers and key-like tokens are masked, entries
 * are length-capped, and callers must never pass lyric text, the
 * Gaode Key or precise coordinates (field names / status only).
 * Stored as a small ring file in internal storage (not shared).
 */
public final class ErrorLog {
    private ErrorLog() {}

    static final int MAX_ENTRIES = 300;
    static final int MAX_MSG = 300;
    private static final ArrayDeque<String> RING = new ArrayDeque<>();
    private static volatile Context appCtx;
    private static boolean loaded;
    // v2.68: persist off the calling thread, coalesced.
    // Every log() used to rewrite the whole ring file
    // synchronously; the v2.60 candidate diagnostics emit
    // ~15 lines per lyric change, so entering the music
    // page burst ~15 file writes on the UI thread during
    // the slide animation （进歌词页卡一下）. The ring stays
    // authoritative in memory; disk catches up debounced.
    private static final java.util.concurrent.ExecutorService
            PERSIST = java.util.concurrent.Executors
                    .newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "errorlog");
                        t.setDaemon(true);
                        return t;
                    });
    private static final java.util.concurrent.atomic
            .AtomicBoolean persistQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static volatile boolean persistDirty;

    public static void init(Context ctx) {
        if (ctx == null) return;
        appCtx = ctx.getApplicationContext();
        synchronized (RING) {
            if (!loaded) {
                loaded = true;
                String old = readFile();
                if (!old.isEmpty()) {
                    for (String line : old.split("\n")) {
                        if (!line.trim().isEmpty()) RING.addLast(line);
                    }
                    while (RING.size() > MAX_ENTRIES) RING.removeFirst();
                }
            }
        }
    }

    public static void log(String tag, String msg) {
        try {
            String line = stamp() + " [" + safeTag(tag) + "] " + sanitize(msg);
            synchronized (RING) {
                // Collapse immediate repeats (e.g. per-frame states).
                if (!RING.isEmpty()) {
                    String last = RING.peekLast();
                    if (last != null && last.length() > 20
                            && last.substring(20).equals(line.substring(20))) return;
                }
                RING.addLast(line);
                while (RING.size() > MAX_ENTRIES) RING.removeFirst();
            }
            schedulePersist();
        } catch (Throwable ignored) {}
    }

    public static void logError(String tag, Throwable t) {
        if (t == null) { log(tag, "未知错误"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append(t.getClass().getSimpleName());
        if (t.getMessage() != null) sb.append(": ").append(t.getMessage());
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(4, st.length); i++) {
            sb.append(" @").append(st[i].getClassName())
              .append('.').append(st[i].getMethodName())
              .append(':').append(st[i].getLineNumber());
        }
        log(tag, sb.toString());
    }

    /** Full log text for viewing / copy / share. Never contains
     *  Key, precise location or lyric content (sanitized on write). */
    public static String dump() {
        synchronized (RING) {
            if (RING.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (String line : RING) sb.append(line).append('\n');
            return sb.toString().trim();
        }
    }

    public static int size() {
        synchronized (RING) { return RING.size(); }
    }

    public static void clear() {
        synchronized (RING) { RING.clear(); }
        schedulePersist();
    }

    // ---- internals ----

    private static String stamp() {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
    }

    private static String safeTag(String tag) {
        if (tag == null || tag.trim().isEmpty()) return "app";
        String t = tag.trim();
        return t.length() > 24 ? t.substring(0, 24) : t;
    }

    /**
     * Mask anything that could be a secret or precise location:
     * long digit/hex runs (IDs, keys), coordinate-like decimals
     * (38.053212), and key=/token= style values. Pure + testable.
     */
    public static String sanitize(String msg) {
        if (msg == null) return "";
        String s = msg.replace('\n', ' ').replace('\r', ' ').trim();
        s = s.replaceAll("(?i)(key|token|secret|password)\\s*[=:]\\s*\\S+", "$1=***");
        s = s.replaceAll("-?\\d{1,3}\\.\\d{4,}", "***");       // coordinates
        s = s.replaceAll("[0-9a-fA-F]{16,}", "***");           // hex keys/IDs
        s = s.replaceAll("\\d{10,}", "***");                   // long numeric IDs
        if (s.length() > MAX_MSG) s = s.substring(0, MAX_MSG) + "…";
        return s;
    }

    private static File file() {
        Context c = appCtx;
        return c == null ? null : new File(c.getFilesDir(), "error_log.txt");
    }

    private static String readFile() {
        try {
            File f = file();
            if (f == null || !f.isFile()) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), 256 * 1024)];
            FileInputStream in = new FileInputStream(f);
            try {
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            } finally { in.close(); }
        } catch (Exception e) {
            return "";
        }
    }

    private static void schedulePersist() {
        persistDirty = true;
        if (!persistQueued.compareAndSet(false, true)) return;
        PERSIST.execute(() -> {
            try { Thread.sleep(400); }
            catch (InterruptedException ignored) {}
            persistQueued.set(false);
            if (!persistDirty) return;
            persistDirty = false;
            String snapshot;
            synchronized (RING) {
                StringBuilder sb = new StringBuilder();
                for (String line : RING)
                    sb.append(line).append('\n');
                snapshot = sb.toString();
            }
            try {
                File f = file();
                if (f == null) return;
                FileOutputStream fos = new FileOutputStream(f);
                try {
                    fos.write(snapshot.getBytes(
                            StandardCharsets.UTF_8));
                } finally { fos.close(); }
            } catch (Throwable ignored) {}
            if (persistDirty) schedulePersist();
        });
    }
}
