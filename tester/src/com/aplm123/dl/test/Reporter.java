package com.aplm123.dl.test;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 直接写宿主自己的外部私有目录，不走广播。
 * Android 11+ 包可见性会让宿主看不到测试版包，显式广播被静默丢弃。
 * 宿主对 getExternalFilesDir() 永远有权限，无需任何运行时权限。
 */
final class Reporter {
    private static final Map<String,Long> LAST = new HashMap<>();
    private static Context context;
    private static File dir;
    private Reporter() {}

    static synchronized void setContext(Context c) {
        if (context != null || c == null) return;
        context = c;
        try {
            File base = c.getExternalFilesDir("aplm-report");
            if (base == null) base = new File(c.getFilesDir(), "aplm-report");
            base.mkdirs();
            dir = base;
        } catch (Throwable ignored) {}
    }

    static synchronized void send(Context ignored, String kind, String payload, long minGap) {
        if (dir == null || payload == null) return;
        long now = SystemClock.elapsedRealtime();
        Long last = LAST.get(kind);
        if (last != null && minGap > 0 && now - last < minGap) return;
        LAST.put(kind, now);
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(new File(dir, kind + ".jsonl"), true);
            out.write((payload + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored2) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored3) {}
        }
    }
}
