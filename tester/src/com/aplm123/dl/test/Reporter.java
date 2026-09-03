package com.aplm123.dl.test;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 双写：宿主自身外部目录（root 可直接取，最可靠）+ 广播给测试版 UI。
 * ponytail: 广播路径仅为方便 App 内查看；分析一律用外部目录文件。
 */
final class Reporter {
    private static final String TOKEN = "aplm-test-report-v1-8hosts";
    private static final Map<String,Long> LAST = new HashMap<>();
    private static Context context;
    private Reporter() {}

    static synchronized void setContext(Context c) { context = c; }

    static synchronized void send(Context ignored, String kind, String payload, long minGap) {
        Context c = context;
        if (c == null || payload == null || kind == null) return;
        long now = SystemClock.elapsedRealtime();
        String key = kind;
        Long last = LAST.get(key);
        if (last != null && minGap > 0 && now - last < minGap) return;
        LAST.put(key, now);
        writeLocal(c, kind, payload);
        broadcast(c, kind, payload);
    }

    private static void writeLocal(Context c, String kind, String payload) {
        try {
            File base = c.getExternalFilesDir(null);
            if (base == null) return;
            File dir = new File(base, "aplm-dl-report");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            File f = new File(dir, safe(kind) + ".jsonl");
            FileOutputStream out = new FileOutputStream(f, true);
            out.write((payload + "\n").getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable ignored) {}
    }

    private static void broadcast(Context c, String kind, String payload) {
        try {
            Intent i = new Intent("com.aplm123.dl.test.REPORT");
            i.setComponent(new ComponentName("com.aplm123.dl.test", "com.aplm123.dl.test.ReportReceiver"));
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            i.putExtra("token", TOKEN);
            i.putExtra("host", c.getPackageName());
            i.putExtra("kind", kind);
            i.putExtra("payload", payload);
            c.sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    private static String safe(String s) { return s.replaceAll("[^A-Za-z0-9._-]", "_"); }
}
