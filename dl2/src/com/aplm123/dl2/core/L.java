package com.aplm123.dl2.core;

import android.util.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ★★ v2 日志：**必须在没有 Xposed 的环境下也能工作**。
 *
 * ===== 踩过的坑（第一次启动就崩）=====
 * 原来无条件调 XposedBridge.log(...)，结果在 App 进程里抛：
 *   NoClassDefFoundError: de.robv.android.xposed.XposedBridge
 * 因为 XposedBridge 只存在于**被注入的进程**里，模块自己的 App
 * 进程没有这个类。
 *
 * ⇒ 用反射探测一次，之后走 if 分支，零开销。
 */
public final class L {

    private static final String PREFIX = "aplm-dl2/";
    private static final Map<String, Boolean> VERBOSE = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

    /** XposedBridge.log 的 Method 引用；null = 不在注入环境。 */
    private static final java.lang.reflect.Method XP_LOG;
    private static final boolean HAS_XP;

    static {
        java.lang.reflect.Method m = null;
        try {
            Class<?> c = Class.forName("de.robv.android.xposed.XposedBridge");
            m = c.getMethod("log", String.class);
        } catch (Throwable ignored) {
            m = null;
        }
        XP_LOG = m;
        HAS_XP = m != null;
    }

    private L() {}

    /** 供诊断页显示：当前是否在注入环境。 */
    public static boolean hasXposed() { return HAS_XP; }

    private static void out(String s) {
        toFile(s);
        if (HAS_XP) {
            try { XP_LOG.invoke(null, s); return; } catch (Throwable ignored) { }
        }
        // 不在注入环境（模块 App 自己的进程）→ 写 logcat
        Log.i("aplm-dl2", s);
    }

    public static void i(String ch, String msg) {
        out(PREFIX + ch + ": " + msg);
    }

    public static void w(String ch, String msg) {
        out(PREFIX + ch + " [W]: " + msg);
    }

    public static void e(String ch, String msg, Throwable t) {
        out(PREFIX + ch + " [E]: " + msg
                + (t == null ? "" : (" | " + t.getClass().getSimpleName()
                    + ": " + t.getMessage())));
    }

    public static void v(String ch, String msg) {
        if (!Boolean.TRUE.equals(VERBOSE.get(ch))) return;
        i(ch, msg);
    }

    /** 限流：同一 key 每秒最多一条。 */
    public static void r(String ch, String key, String msg) {
        long now = System.currentTimeMillis();
        Long last = LAST.get(key);
        if (last != null && now - last < 1000L) return;
        LAST.put(key, now);
        i(ch, msg);
    }

    /** 依次尝试可写路径：宿主自己的 files 目录 > sdcard > /data/local/tmp。 */
    private static java.io.File pickFile() {
        if (LOG_FILE != null) return LOG_FILE;
        String[] cand = {
            "/data/data/com.zhiliaoapp.musically/files/aplm-dl2.log",
            "/data/data/com.ss.android.ugc.trill/files/aplm-dl2.log",
            "/storage/emulated/0/Android/data/com.zhiliaoapp.musically/files/aplm-dl2.log",
            "/data/local/tmp/aplm-dl2.log"
        };
        for (String c : cand) {
            try {
                java.io.File f = new java.io.File(c);
                java.io.File p = f.getParentFile();
                if (p != null && !p.exists()) continue;
                if (f.exists() || f.createNewFile()) { LOG_FILE = f; return f; }
            } catch (Throwable ignored) { }
        }
        LOG_FILE = new java.io.File(cand[cand.length - 1]);
        return LOG_FILE;
    }

    private static volatile java.io.File LOG_FILE;

    /** 落盘到 /data/local/tmp/aplm-dl2.log，避免 logcat 被冲掉。探针类日志不落盘。 */
    private static void toFile(String s) {
        if (s == null || s.contains("[探]")) return;
        try {
            java.io.File f = pickFile();
            if (f.length() > 1500000L) f.delete();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f, true);
            fo.write((System.currentTimeMillis() + " " + s + (char) 10).getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) { }
    }

    public static void setVerbose(String ch, boolean on) {
        VERBOSE.put(ch, on);
    }
}
