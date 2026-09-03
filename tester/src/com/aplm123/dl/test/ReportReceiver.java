package com.aplm123.dl.test;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public final class ReportReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!"com.aplm123.dl.test.REPORT".equals(i.getAction()) || !"aplm-test-report-v1-8hosts".equals(i.getStringExtra("token"))) return;
        String host = safe(i.getStringExtra("host"));
        String kind = safe(i.getStringExtra("kind"));
        String payload = i.getStringExtra("payload");
        if (host.length() == 0 || kind.length() == 0 || payload == null) return;
        if (payload.length() > 220000) payload = payload.substring(0, 220000);
        try {
            File dir = new File(c.getFilesDir(), "reports"); dir.mkdirs();
            File f = new File(dir, host + "__" + kind + ".jsonl");
            FileOutputStream out = new FileOutputStream(f, true);
            out.write((payload + "\n").getBytes(StandardCharsets.UTF_8)); out.close();
        } catch (Throwable ignored) {}
    }
    private static String safe(String s) { return s == null ? "" : s.replaceAll("[^A-Za-z0-9._-]", "_"); }
}
