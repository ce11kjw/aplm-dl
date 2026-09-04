package com.aplm123.dl.test;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 落盘。上一版失败的根因有两个，这里都修掉：
 *
 * 1. Context 靠 Activity.onResume 的 hook 传进来，触发时机不保证，
 *    拿不到就 catch 掉，于是静默不写。改成从 ActivityThread 直接取，
 *    Application 初始化后立即可用。
 * 2. 写宿主内部私有目录，而 APP 内 UI 读的是自己的私有目录，
 *    两个 App 路径永不相交，所以界面永远显示 0 条。
 *    统一改成宿主外部私有目录，root 直接拉，不依赖 APP UI。
 *
 * 三路回落，选中哪条会打进 logcat（grep "aplm-dump: sink"）。
 * 写宿主自己的私有目录不需要任何存储权限（Android 4.4+），
 * 模块代码跑在宿主进程内，用的是宿主 UID。
 */
public final class Dump {
    static final String TAG = "aplm-dump";
    private static final long MAX_FILE = 24L * 1024 * 1024;

    private static volatile Context ctx;
    private static volatile File dir;
    private static volatile boolean sinkLogged;
    /** 同内容去重，避免 onGlobalLayout 把同一帧写几百遍。 */
    private static final Set<String> SEEN = new HashSet<>();

    private Dump() {}

    /** 宿主 Application 起来后随时可调，不依赖 Activity。 */
    static synchronized Context context() {
        if (ctx != null) return ctx;
        try {
            Class<?> at = XposedHelpers.findClass("android.app.ActivityThread", null);
            Object app = XposedHelpers.callStaticMethod(at, "currentApplication");
            if (app instanceof Context) ctx = (Context) app;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": currentApplication failed " + t);
        }
        return ctx;
    }

    /** 依次尝试外部私有目录、内部私有目录；都不行返回 null，走 logcat 兜底。 */
    private static synchronized File sink() {
        if (dir != null) return dir;
        Context c = context();
        if (c == null) return null;

        File[] bases = new File[2];
        try { bases[0] = c.getExternalFilesDir(null); } catch (Throwable ignored) {}
        try { bases[1] = c.getFilesDir(); } catch (Throwable ignored) {}

        for (File base : bases) {
            if (base == null) continue;
            File d = new File(base, "aplm-dump");
            if (d.isDirectory() || d.mkdirs()) {
                dir = d;
                if (!sinkLogged) {
                    sinkLogged = true;
                    XposedBridge.log(TAG + ": sink = " + d.getAbsolutePath());
                }
                return dir;
            }
        }
        if (!sinkLogged) {
            sinkLogged = true;
            XposedBridge.log(TAG + ": sink unavailable, falling back to logcat only");
        }
        return null;
    }

    /**
     * 写一条记录。kind 决定文件名。
     * dedupe 为 true 时按内容哈希去重（UI 树用），事件类必须传 false 不然会漏。
     */
    static void write(String kind, String json, boolean dedupe) {
        if (json == null || kind == null) return;
        if (dedupe) {
            String key = kind + '\u0000' + json.hashCode();
            synchronized (SEEN) {
                if (SEEN.size() > 4000) SEEN.clear();
                if (!SEEN.add(key)) return;
            }
        }
        String line = "{\"t\":\"" + stamp() + "\"," + json.substring(1);
        File d = sink();
        if (d == null) {
            XposedBridge.log(TAG + "/" + kind + ": " + line);
            return;
        }
        File f = new File(d, safe(kind) + ".jsonl");
        try {
            if (f.length() > MAX_FILE) return;   // 单文件封顶，防塞满用户存储
            FileOutputStream out = new FileOutputStream(f, true);
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": write " + kind + " failed " + t + " | " + line);
        }
    }

    static void write(String kind, String json) { write(kind, json, false); }

    private static String stamp() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static String safe(String s) { return s.replaceAll("[^A-Za-z0-9._-]", "_"); }
}
