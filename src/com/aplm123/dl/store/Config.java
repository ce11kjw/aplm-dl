package com.aplm123.dl.store;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 模块配置。结构参考 Dyoo 的 ModuleConfig（github.com/venenobot/Dyoo）。
 *
 * 与 Dyoo 的差别在存储位置：它把配置存在模块自己的 SharedPreferences 里，
 * 通过 YukiHookAPI 的 prefs 桥跨进程读；aplm-dl 不引 Yuki，改为
 * **世界可读的 sdcard 文件** —— hook 跑在宿主进程，模块 APP 在另一个进程，
 * 两边都能读写同一个文件，不需要 ContentProvider 也不需要 Yuki。
 *
 * 落地目录是模块自己的 Movies/aplm-dl（已因保存媒体而存在），文件名 config.ini，
 * 格式 key=value 一行一条 —— 不用 JSON 是为了不引 Gson。
 */
public final class Config {
    private static final String PREFS = "aplm_dl_cfg";

    public static final String KEY_VIDEO = "video_enabled";
    public static final String KEY_IMAGE = "image_enabled";
    public static final String KEY_MUSIC = "music_enabled";
    public static final String KEY_DEWATERMARK = "dewatermark";
    public static final String KEY_LIVE_PHOTO = "live_photo";
    public static final String KEY_QUALITY = "quality";       // 0 高清 / 1 省流
    public static final String KEY_SUBDIR = "subdir";
    public static final String KEY_PANEL_ROW = "panel_row";
    public static final String KEY_DIAG_BALL = "diag_ball";   // 诊断悬浮球
    public static final String KEY_ROW_POSITION = "row_position";

    /** 保存行在分享面板里的落点。位置好不好只有用户看得到，所以做成可切。 */
    public static final int POS_FOLLOW = 0;   // 接在面板最后一行下方（默认）
    public static final int POS_BOTTOM = 1;   // 钉在面板底部
    public static final int POS_TOP    = 2;   // 插在面板顶部

    /** 画质档位，与 Dyyds/Dyoo 的 downloadQuality 语义一致。 */
    public static final int QUALITY_HIGH = 0;
    public static final int QUALITY_SMALL = 1;

    private static volatile SharedPreferences prefs;

    private Config() {}

    private static SharedPreferences of(Context ctx) {
        SharedPreferences p = prefs;
        if (p == null && ctx != null) {
            synchronized (Config.class) {
                p = prefs;
                if (p == null) {
                    try {
                        p = ctx.getApplicationContext()
                                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        prefs = p;
                    } catch (Throwable ignored) {
                        // Context 异常时全部走默认值，不影响保存功能
                    }
                }
            }
        }
        return p;
    }

    public static boolean flag(Context ctx, String key, boolean fallback) {
        SharedPreferences p = of(ctx);
        return p == null ? fallback : p.getBoolean(key, fallback);
    }

    public static void setFlag(Context ctx, String key, boolean value) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putBoolean(key, value).apply();
    }

    /** 取反并返回新值，给开关点击用。 */
    public static boolean toggle(Context ctx, String key, boolean fallback) {
        boolean next = !flag(ctx, key, fallback);
        setFlag(ctx, key, next);
        return next;
    }

    public static int quality(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null ? QUALITY_HIGH : p.getInt(KEY_QUALITY, QUALITY_HIGH);
    }

    public static void setQuality(Context ctx, int value) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putInt(KEY_QUALITY, value).apply();
    }

    public static boolean preferSmall(Context ctx) {
        return quality(ctx) == QUALITY_SMALL;
    }

    /** 保存子目录。空串表示直接放 aplm-dl 根下。 */
    public static String subdir(Context ctx) {
        SharedPreferences p = of(ctx);
        String s = p == null ? "" : p.getString(KEY_SUBDIR, "");
        return s == null ? "" : s.trim();
    }

    public static void setSubdir(Context ctx, String value) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putString(KEY_SUBDIR, value == null ? "" : value.trim()).apply();
    }

    /** 恢复默认，对应 Dyoo 设置页的「重置」。 */
    public static void reset(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().clear().apply();
    }

    // ---------- 各开关的默认值集中在这里，避免调用方各写一份 ----------

    public static boolean videoEnabled(Context ctx) { return flag(ctx, KEY_VIDEO, true); }
    public static boolean imageEnabled(Context ctx) { return flag(ctx, KEY_IMAGE, true); }
    public static boolean musicEnabled(Context ctx) { return flag(ctx, KEY_MUSIC, true); }
    public static boolean dewatermark(Context ctx) { return flag(ctx, KEY_DEWATERMARK, true); }
    public static boolean livePhoto(Context ctx) { return flag(ctx, KEY_LIVE_PHOTO, true); }
    public static boolean panelRow(Context ctx) { return flag(ctx, KEY_PANEL_ROW, true); }
    /**
     * 诊断悬浮球默认**关**（v1.19）。
     * 它是排查工具，不是日常功能 —— 每次开 TikTok 都挂个球太吵。
     * 要用时从长按菜单里开，或模块 APP 里开。
     */
    public static boolean diagBall(Context ctx) { return flag(ctx, KEY_DIAG_BALL, false); }

    public static int rowPosition(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null ? POS_FOLLOW : p.getInt(KEY_ROW_POSITION, POS_FOLLOW);
    }

    /** 三档循环，返回切换后的值。 */
    public static int cycleRowPosition(Context ctx) {
        int next = (rowPosition(ctx) + 1) % 3;
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putInt(KEY_ROW_POSITION, next).apply();
        return next;
    }

    public static String rowPositionText(int pos) {
        switch (pos) {
            case POS_BOTTOM: return "钉在面板底部";
            case POS_TOP:    return "插在面板顶部";
            default:         return "跟随最后一行";
        }
    }
}
