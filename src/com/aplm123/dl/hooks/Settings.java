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
    private static final String PROBE_FILE = "aplm_probe";
    /** 进程内缓存：探测模式是调试开关，一次启动内不会变，避免每次查面板都做 IO。 */
    private static volatile Boolean probeCached;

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

    /**
     * 探测模式（v1.43）。开启后**不注入、不接管**，让宿主完全按自己的
     * 逻辑跑，只留 SaveFlowProbe 观测。
     *
     * 为什么必须能整体关掉：原生「下载」按钮的点击已被我们换掉，
     * 点它走的是我们的代码 —— 那样探测到的入库全是我们自己发起的，
     * 原生选择照片弹窗也根本不出现，日志等于白采。
     *
     * 为什么用文件而不是面板里的开关：探测模式下面板不注入，
     * 面板里的开关就点不到 —— 入口依赖被诊断对象，正是 v1.10 修过的死锁。
     * 文件放宿主私有目录，宿主进程读它不需要任何权限，外部用 root 增删。
     */
    public static boolean probeMode(Context ctx) {
        Boolean c = probeCached;
        if (c != null) return c;
        boolean v = false;
        try {
            v = ctx == null ? false
                    : new java.io.File(ctx.getApplicationContext().getFilesDir(),
                            PROBE_FILE).exists();
        } catch (Throwable ignored) {
            // 读不了就按关闭处理
        }
        probeCached = v;
        return v;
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
