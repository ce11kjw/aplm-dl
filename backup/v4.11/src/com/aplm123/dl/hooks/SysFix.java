package com.aplm123.dl.hooks;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;

/**
 * system_server 侧的开关读取。
 *
 * 难点：宿主 hook 用的是 SharedPreferences，但 system_server 进程拿不到
 * 宿主或模块的 Context，也读不到 /sdcard（SELinux 限制）。所以这里走两条
 * 独立通路，按可靠性排序：
 *
 *   1. 系统属性 —— 最可靠，system_server 天然可读。由设置面板在 root 下
 *      写入（setprop）。注意 android.os.SystemProperties 是隐藏 API，
 *      公开 SDK 里没有，因此用反射调用，避免编译期依赖。
 *   2. 配置落盘文件 —— 兜底，读 root 可写目录下的标记文件。
 *
 * 默认值取 true：这个修复只消除异常洪泛、不改变任何正常功能，
 * 没配置时开启比关闭对用户更有利。
 */
public final class SysFix {

    /** 属性名：persist 前缀保证跨重启保留。 */
    private static final String PROP = "persist.aplm.mimem_fix";

    /** 兜底标记文件（root 面板可写）。 */
    private static final String[] FLAG_FILES = {
            "/data/adb/aplm_mimem_fix",
            "/data/local/tmp/aplm_mimem_fix",
    };

    private static volatile Boolean cached;

    private SysFix() {}

    public static boolean enabled() {
        Boolean c = cached;
        if (c != null) return c;

        boolean v = true;   // 默认开

        String prop = prop(PROP);
        if ("0".equals(prop) || "false".equalsIgnoreCase(prop)) {
            v = false;
        } else if ("1".equals(prop) || "true".equalsIgnoreCase(prop)) {
            v = true;
        } else {
            // 属性未设置，看标记文件
            v = flagFilePresent();
        }

        cached = v;
        return v;
    }

    /** 反射读系统属性；隐藏 API 不可用时返回 null，交给下游兜底。 */
    private static String prop(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object r = get.invoke(null, key, "");
            return r == null ? null : r.toString().trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 标记文件存在即视为开启；都不存在则用默认值。 */
    private static boolean flagFilePresent() {
        for (String p : FLAG_FILES) {
            try {
                File f = new File(p);
                if (!f.exists()) continue;
                BufferedReader r = new BufferedReader(new FileReader(f));
                try {
                    String line = r.readLine();
                    if (line == null) return true;
                    line = line.trim();
                    if ("0".equals(line) || "false".equalsIgnoreCase(line)) return false;
                    return true;
                } finally {
                    r.close();
                }
            } catch (Throwable ignored) { }
        }
        return true;
    }

    /** 设置面板改开关后清缓存，让下次读取生效（需重启手机才真正重挂）。 */
    public static void invalidate() {
        cached = null;
    }
}
