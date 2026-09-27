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
     * 下载时是否挂悬浮球。默认开。
     *
     * v1.88 语义变更：原来控制「诊断球常显」，但球已改为由下载状态驱动
     * （下载中出现、结束即收起），旧语义失效。现接到「下载期是否挂球」：
     *   开 = 下载时挂球，可点开进度卡片；
     *   关 = 下载时也不挂球，只看保存完成的 toast。
     *
     * 历史注记（保留以免重蹈）：曾用悬浮球解决「诊断入口自身依赖被诊断
     * 对象」的死锁 —— 面板没匹配上时那行长按也进不去。诊断入口现在仍在
     * 分享面板长按与独立 App 设置页，不再依赖常显的球。
     */
    public static boolean diagBall(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null || p.getBoolean(KEY_DIAG_BALL, true);
    }

    /** 切换诊断悬浮球，返回切换后的值。 */
    public static boolean toggleDiagBall(Context ctx) {
        SharedPreferences p = of(ctx);
        // v1.85：p 为空时原来直接 return true（既不写入也不翻转），
        // 表现为「开关点不动」。这里改为仍返回翻转后的值，让 UI 至少
        // 反映用户意图；写入失败的问题由 of() 的兜底路径解决。
        boolean cur = (p == null) || p.getBoolean(KEY_DIAG_BALL, true);
        boolean next = !cur;
        if (p != null) p.edit().putBoolean(KEY_DIAG_BALL, next).apply();
        return next;
    }
}
