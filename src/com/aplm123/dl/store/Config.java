package com.aplm123.dl.store;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 模块配置（★ v6.5 重构：从"第二套配置系统"退化为 {@link com.aplm123.dl.hooks.Settings} 的门面）。
 *
 * ===== 为什么要改 =====
 * 这个类原来自己维护一套键：quality / panel_row / diag_ball / row_position …，
 * 而宿主侧 hooks 用的 Settings 维护另一套：quality_level / diag_ball / …。
 * 两者**同名 prefs 文件（aplm_dl_cfg）却不同键空间**，后果是：
 *
 *   · 独立 App 写 "quality"（0/1 两档），宿主读 "quality_level"（0~3 四档）→ 互不可见；
 *   · 独立 App 写 "panel_row"，宿主**根本没有代码读它**（只在诊断里被显示成一行字）；
 *   · 语义还相反：App 认为 0=高清、1=省流；宿主认为 0=自动、1=高清、2=中等、3=省流。
 *
 * 用户看到的就是"开关拨了、画质切了，行为一点没变"。
 *
 * 现在把有对应关系的项全部委托给 Settings（同进程内两者本就是同一个 prefs 文件实例，
 * 跨进程下发由 ConfigBus 负责），Config 只保留 Settings 没有、且确实是 App 侧独有的项。
 *
 * ⚠️ 跨进程事实（别试图在这里读宿主的值）：
 *   hook 跑在宿主进程，App 在另一个进程，各自的 SharedPreferences 是不同文件。
 *   本类在宿主进程里读到的永远是**宿主自己的副本**，反之亦然。
 */
public final class Config {

    private static final String PREFS = "aplm_dl_cfg";

    // ---- 仅 App 侧有的项（Settings 无对应语义，保留在本类）----
    public static final String KEY_VIDEO = "video_enabled";
    public static final String KEY_IMAGE = "image_enabled";
    public static final String KEY_MUSIC = "music_enabled";
    public static final String KEY_DEWATERMARK = "dewatermark";
    public static final String KEY_LIVE_PHOTO = "live_photo";
    public static final String KEY_SUBDIR = "subdir";

    /**
     * 旧画质键。v6.5 起统一用 Settings 的 quality_level，这里只用于一次性迁移。
     * 值与 Settings.KEY_QUALITY 必须保持一致（那边是 private，故此处重述）。
     */
    private static final String KEY_QUALITY_LEGACY = "quality";
    private static final String KEY_QUALITY_LEVEL = "quality_level";

    // 迁移目标值，与 Settings.Q_* 对齐
    private static final int Q_HIGH = 1;
    private static final int Q_SMALL = 3;

    private static volatile SharedPreferences prefs;
    private static volatile boolean migrated;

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

    // ══════════════════ 通用读写（仅剩 App 独有项在用）══════════════════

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

    /** 保存子目录。空串表示直接放 aplm-dl 根下。 */
    public static String subdir(Context ctx) {
        SharedPreferences p = of(ctx);
        String s = p == null ? "" : p.getString(KEY_SUBDIR, "");
        // 读的时候也清一遍：历史版本或手改 prefs 可能留下 "a/b"、"../x" 这类脏值，
        // 直接拼进 MediaStore.RELATIVE_PATH 会 insert 失败（整次保存挂掉）。
        return sanitize(s);
    }

    public static void setSubdir(Context ctx, String value) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putString(KEY_SUBDIR, sanitize(value)).apply();
    }

    /**
     * 清洗子目录名（★ v6.6 新增）。
     *
     * 这个值最终会拼进 `MediaStore.MediaColumns.RELATIVE_PATH`，也就是**文件系统路径**。
     * 不做清洗会出两类事：
     *   · `a/b`  → RELATIVE_PATH 变成三段，MediaStore 校验不过，insert 抛异常，
     *              用户看到的是"保存失败"而不是"名字不合法"；
     *   · `../..` → 目录穿越。MediaStore 会拦，但依赖它拦不是好习惯。
     *
     * 规则：去掉路径分隔符与所有 `.`（防 `..` 组合）、控制字符，限长 32，
     * 其余（中文、空格、下划线、连字符、数字字母）都保留 —— 中文目录名是正常需求。
     */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), 32));
        for (int i = 0; i < s.length() && b.length() < 32; i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '\\' || c == '.' || c < 0x20 || c == 0x7f) continue;
            b.append(c);
        }
        return b.toString().trim();
    }

    // ══════════════════ 委托给 Settings（单一语义）══════════════════

    /**
     * 旧画质键的一次性迁移。
     *
     * 旧版只存 0=高清 / 1=省流；新版四档是 0=自动 / 1=高清 / 2=中等 / 3=省流。
     * 只改键名会把"省流"读成"高清"——正好读反，所以必须做值映射。
     */
    private static void migrate(Context ctx) {
        if (migrated) return;
        synchronized (Config.class) {
            if (migrated) return;
            migrated = true;
            try {
                SharedPreferences p = of(ctx);
                if (p == null || !p.contains(KEY_QUALITY_LEGACY)) return;
                // 已有新键就以新键为准，旧键直接丢弃
                if (!p.contains(KEY_QUALITY_LEVEL)) {
                    int legacy = p.getInt(KEY_QUALITY_LEGACY, 0);
                    int mapped = legacy == 1 ? Q_SMALL : Q_HIGH;
                    p.edit().putInt(KEY_QUALITY_LEVEL, mapped).apply();
                }
                p.edit().remove(KEY_QUALITY_LEGACY).apply();
            } catch (Throwable ignored) {
                // 迁移失败只影响一次读值，不影响保存功能
            }
        }
    }

    public static boolean preferSmall(Context ctx) {
        migrate(ctx);
        return com.aplm123.dl.hooks.Settings.preferSmall(ctx);
    }

    /**
     * 主动跑一次迁移。
     *
     * 迁移原本只在 {@link #preferSmall} 里懒触发，而 v6.5 起画质显示改读
     * {@code Settings.qualityLevel}，这条懒路径就不一定被走到了 ——
     * App 启动时显式调一次，保证「旧键已清、新键已写」再开始推送配置。
     */
    public static void ensureMigrated(Context ctx) {
        migrate(ctx);
    }

    public static boolean panelRow(Context ctx) {
        return com.aplm123.dl.hooks.Settings.panelRow(ctx);
    }

    public static boolean diagBall(Context ctx) {
        return com.aplm123.dl.hooks.Settings.diagBall(ctx);
    }

    public static int rowPosition(Context ctx) {
        return com.aplm123.dl.hooks.Settings.rowPosition(ctx);
    }

    public static String rowPositionText(int pos) {
        return com.aplm123.dl.hooks.Settings.rowPositionText(pos);
    }

    // ══════════════════ 各开关默认值集中在这里 ══════════════════

    public static boolean videoEnabled(Context ctx) { return flag(ctx, KEY_VIDEO, true); }
    public static boolean imageEnabled(Context ctx) { return flag(ctx, KEY_IMAGE, true); }
    public static boolean musicEnabled(Context ctx) { return flag(ctx, KEY_MUSIC, true); }
    public static boolean dewatermark(Context ctx) { return flag(ctx, KEY_DEWATERMARK, true); }
    public static boolean livePhoto(Context ctx) { return flag(ctx, KEY_LIVE_PHOTO, true); }

    /** 恢复默认。只清 App 侧独有的键，不碰宿主配置。 */
    public static void reset(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p != null) {
            p.edit()
                    .remove(KEY_VIDEO).remove(KEY_IMAGE).remove(KEY_MUSIC)
                    .remove(KEY_DEWATERMARK).remove(KEY_LIVE_PHOTO).remove(KEY_SUBDIR)
                    .apply();
        }
    }
}
