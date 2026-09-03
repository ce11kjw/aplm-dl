package com.aplm123.dl.test;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 报告落盘：直接写宿主自己的 files/aplm-dl-test/ 目录。
 * 不走广播 —— 广播无法投递给 stopped 状态的接收方包，实测全部被丢弃。
 */
final class Reporter {
    private static final Map<String,Long> LAST = new HashMap<>();
    private static final Map<String,Integer> HASH = new HashMap<>();
    private static final long MAX_FILE = 12L * 1024 * 1024;
    private static Context context;
    private static File dir;
    private Reporter() {}

    static synchronized void setContext(Context c) {
        if (context != null || c == null) return;
        context = c;
        try { dir = new File(c.getFilesDir(), "aplm-dl-test"); dir.mkdirs(); } catch (Throwable ignored) {}
    }

    /** minGap>0 时按时间节流；相同内容一律跳过。 */
    static synchronized void send(Context ignored, String kind, String payload, long minGap) {
        if (payload == null || dir == null) return;
        long now = SystemClock.elapsedRealtime();
        Long last = LAST.get(kind);
        if (last != null && minGap > 0 && now - last < minGap) return;
        Integer prev = HASH.get(kind);
        int h = payload.hashCode();
        if (prev != null && prev == h) return;
        LAST.put(kind, now); HASH.put(kind, h);
        try {
            File f = new File(dir, kind + ".jsonl");
            if (f.length() > MAX_FILE) return;
            FileOutputStream out = new FileOutputStream(f, true);
            out.write((payload + "\n").getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable ignored2) {}
    }
}
