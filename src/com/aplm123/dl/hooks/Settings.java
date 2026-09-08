package com.aplm123.dl.hooks;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 宿主侧配置。
 *
 * 存在宿主自己的 SharedPreferences 里 —— hook 跑在宿主进程，读写自己的私有目录
 * 不需要任何权限，也不涉及跨进程。代价是模块 APP 那边改不了，所以开关都放在
 * 分享面板长按菜单里。
 */
public final class Settings {
    private static final String PREFS = "aplm_dl_cfg";
    private static final String KEY_PREFER_SMALL = "prefer_small";
    private static final String KEY_DIAG_BALL = "diag_ball";
    private static final String KEY_OVERWRITE = "overwrite_enabled";
    private static final String KEY_SWAP_DEBUG = "swap_debug";
    private static final String KEY_DIAG_REPORT = "diag_report";

    private static volatile SharedPreferences prefs;

    private Settings() {}

    private static SharedPreferences of(Context ctx) {
        SharedPreferences p = prefs;
        if (p == null && ctx != null) {
            synchronized (Settings.class) {
                p = prefs;
                if (p == null) {
                    try {
                        p = ctx.getApplicationContext()
                                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        prefs = p;
                    } catch (Throwable ignored) {
                        // 宿主 Context 异常时退化为默认值，不影响保存功能
                    }
                }
            }
        }
        return p;
    }

    /**
     * 省流模式。true 时取址优先 playAddrLowbr（540p h264），
     * false 取 _playAddr（1080p bytevc1）。默认 false。
     */
    public static boolean preferSmall(Context ctx) {
        SharedPreferences p = of(ctx);
        return p != null && p.getBoolean(KEY_PREFER_SMALL, false);
    }

    /** 切换省流模式，返回切换后的值。 */
    public static boolean togglePreferSmall(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return false;
        boolean next = !p.getBoolean(KEY_PREFER_SMALL, false);
        p.edit().putBoolean(KEY_PREFER_SMALL, next).apply();
        return next;
    }

    /**
     * 诊断悬浮球。默认开。
     *
     * 为什么默认开：诊断原先只能从分享面板那行长按进入，而“面板没匹配上、
     * 那行根本没出现”恰好是最需要看诊断的场景 —— 入口自身依赖被诊断的对象，
     * 构成死锁。悬浮球挂在 DecorView 上，不依赖任何宿主容器匹配。
     */
    public static boolean diagBall(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null || p.getBoolean(KEY_DIAG_BALL, true);
    }

    /** 无水印覆写总开关，默认开。设置面板里可关（v1.58）。 */
    public static boolean overwrite(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null || p.getBoolean(KEY_OVERWRITE, true);
    }

    public static boolean toggleOverwrite(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return false;
        boolean next = !p.getBoolean(KEY_OVERWRITE, true);
        p.edit().putBoolean(KEY_OVERWRITE, next).apply();
        return next;
    }

    /** 覆写调试明细（候选大小、哈希距离）。默认关，省 IO。 */
    public static boolean swapDebug(Context ctx) {
        SharedPreferences p = of(ctx);
        return p != null && p.getBoolean(KEY_SWAP_DEBUG, false);
    }

    public static boolean toggleSwapDebug(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return false;
        boolean next = !p.getBoolean(KEY_SWAP_DEBUG, false);
        p.edit().putBoolean(KEY_SWAP_DEBUG, next).apply();
        return next;
    }

    /** 诊断报告：开=悬浮球单击出报告、保存后自动落盘；关=只留日志文件。 */
    public static boolean diagReport(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null || p.getBoolean(KEY_DIAG_REPORT, true);
    }

    public static boolean toggleDiagReport(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return false;
        boolean next = !p.getBoolean(KEY_DIAG_REPORT, true);
        p.edit().putBoolean(KEY_DIAG_REPORT, next).apply();
        return next;
    }

    /** 切换诊断悬浮球，返回切换后的值。 */
    public static boolean toggleDiagBall(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return true;
        boolean next = !p.getBoolean(KEY_DIAG_BALL, true);
        p.edit().putBoolean(KEY_DIAG_BALL, next).apply();
        return next;
    }
}
