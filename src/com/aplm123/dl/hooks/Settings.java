package com.aplm123.dl.hooks;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 宿主侧配置。
 *
 * 存在宿主自己的 SharedPreferences 里 —— hook 跑在宿主进程，读写自己的私有目录
 * 不需要任何权限，也不涉及跨进程。代价是模块 APP 那边改不了，所以开关都放在
 * 分享面板长按菜单里。
 *
 * ★ v1.61：从原来的 2 个开关扩展到「净化 / 伪装 / 播放 / 界面」四组。
 * 键名沿用参考实现（com.seepd.toki / com.tiktok.unlocker）的命名习惯，
 * 便于两边对照 —— 那些模块用的是同一批 hook 点，命名一致少一层翻译。
 * 但**值都放在我们自己的 prefs 文件里**，不读它们的，互不干扰。
 */
public final class Settings {
    private static final String PREFS = "aplm_dl_cfg";

    // ---- 原有 ----
    private static final String KEY_PREFER_SMALL = "prefer_small";
    private static final String KEY_DIAG_BALL = "diag_ball";

    /**
     * ★ v6.5：分享面板按钮主开关。
     *
     * 为什么现在才加：这个键原先只存在于 Config（独立 App 侧），而 Config 写的是
     * App 进程自己的 prefs —— 宿主进程永远读不到，于是 SharePanelHook 里
     * **没有任何地方按它判断**，开关拨了也不会拦。键名沿用 Config 的 "panel_row"，
     * 让两边的存量数据能对上。
     */
    public static final String K_PANEL_ROW = "panel_row";

    /** 保存行在分享面板里的落点（与 Config.POS_* 同值同义）。 */
    public static final String K_ROW_POSITION = "row_position";
    public static final int POS_FOLLOW = 0;
    public static final int POS_BOTTOM = 1;
    public static final int POS_TOP    = 2;

    // ---- 信息流净化（内容类）----
    public static final String K_HIDE_FEED_ADS = "hide_feed_ads";
    public static final String K_HIDE_LIVE = "hide_live";
    public static final String K_HIDE_IMAGES = "hide_images";
    public static final String K_HIDE_AI = "hide_ai_generated";
    public static final String K_HIDE_TRENDING = "hide_trending_topics";
    public static final String K_HIDE_LONG_POSTS = "hide_long_posts";
    public static final String K_HIDE_AUTHOR_INFO = "hide_author_info";
    public static final String K_HIDE_DESC = "hide_video_description";
    public static final String K_HIDE_MUSIC = "hide_music_title";
    public static final String K_HIDE_PROGRESS = "hide_video_progress_bar";

    // ---- 信息流净化（按钮类）----
    public static final String K_HIDE_LIKE = "hide_like_button";
    public static final String K_HIDE_COMMENT = "hide_comment_button";
    public static final String K_HIDE_FAVORITE = "hide_favorite_button";
    public static final String K_HIDE_SHARE = "hide_share_button";

    // ---- 信息流净化（导航类）----
    public static final String K_HIDE_TOP_NAV = "hide_top_navigation";
    public static final String K_HIDE_BOTTOM_NAV = "hide_bottom_navigation";
    public static final String K_HIDE_SEARCH = "hide_search_entry";

    // ---- 页面净化（unlocker 那套）----
    public static final String K_PURIFY_LOGO = "purify_logo";
    public static final String K_PURIFY_MUSIC = "purify_music";
    public static final String K_PURIFY_PAYWALL = "purify_paywall";
    public static final String K_PURIFY_SIDEBTN = "purify_sidebtn";
    public static final String K_PURIFY_TRANSLATE = "purify_translate";

    // ---- 地区伪装 ----
    public static final String K_REGION_SPOOF = "region_spoof";
    public static final String K_REGION = "region";                 // 如 US / JP / GB
    public static final String K_CARRIER = "carrier_name";          // 如 T-Mobile
    public static final String K_MCC = "carrier_mcc";               // 如 310
    public static final String K_MNC = "carrier_mnc";               // 如 260
    public static final String K_LANGUAGE_SPOOF = "language_spoof";
    public static final String K_LANGUAGE = "language";             // 如 en / ja
    public static final String K_TIMEZONE_SPOOF = "timezone_spoof";
    public static final String K_TIMEZONE = "timezone";             // 如 America/New_York

    // ---- 设备指纹 ----
    public static final String K_DEVICE_SPOOF = "device_spoof";
    public static final String K_DEVICE_PROFILE = "device_profile"; // 预设机型 key

    // ---- 位置模拟 ----
    public static final String K_GPS_SPOOF = "gps_spoof";
    public static final String K_GPS_LAT = "gps_lat";
    public static final String K_GPS_LON = "gps_lon";
    public static final String K_GPS_DRIFT = "gps_drift";           // 微漂移半径（米）

    // ---- 界面 / 其他 ----
    public static final String K_FULLSCREEN = "fullscreen";
    public static final String K_SKIP_LOGIN = "skip_startup_login";
    public static final String K_DISABLE_LOOP = "disable_loop";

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
     * ★ v6.5：把底层 prefs 透出去，只给 {@link com.aplm123.dl.store.ConfigBus} 用。
     *
     * 跨进程同步要做的是「整表快照 / 整表回填」，逐键调具名方法实现不了；
     * 但**业务代码仍应走下面的具名方法**，别绕过默认值语义。
     * 本方法不改变任何读写行为，只是把私有字段开了一个只读口子（Editor 由调用方负责）。
     */
    public static SharedPreferences raw(Context ctx) {
        return of(ctx);
    }

    // ══════════════════ 通用读写 ══════════════════

    /** 读布尔开关。默认全 false（除个别在下面单独覆盖）。 */
    public static boolean bool(Context ctx, String key) {
        SharedPreferences p = of(ctx);
        return p != null && p.getBoolean(key, false);
    }

    public static boolean toggle(Context ctx, String key) {
        SharedPreferences p = of(ctx);
        if (p == null) return false;
        boolean next = !p.getBoolean(key, false);
        p.edit().putBoolean(key, next).apply();
        return next;
    }

    /**
     * 显式设值（★ v6.6）。
     *
     * toggle 只能取反，而「选了一个地区预设就该把地区/语言/时区三个开关一起打开」
     * 这类写入需要的是"设为某个值"，不是"翻转" —— 翻转两次等于没动，且中间态
     * 会被 ConfigBus 推出去。
     */
    public static void setBool(Context ctx, String key, boolean v) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putBoolean(key, v).apply();
    }

    public static String str(Context ctx, String key, String def) {
        SharedPreferences p = of(ctx);
        if (p == null) return def;
        String v = p.getString(key, def);
        return (v == null || v.isEmpty()) ? def : v;
    }

    public static void putStr(Context ctx, String key, String v) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putString(key, v).apply();
    }

    public static float f(Context ctx, String key, float def) {
        SharedPreferences p = of(ctx);
        return p == null ? def : p.getFloat(key, def);
    }

    public static void putF(Context ctx, String key, float v) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putFloat(key, v).apply();
    }

    // ══════════════════ 原有开关 ══════════════════

    /**
     * ★ v6.3（C2）：画质三档，并记住上次选择。
     *
     * 原实现只有一个 boolean（省流/高清），且靠 toggle 切换 ——
     * 每次都得重新点一遍，且无法表达「中等」。
     * 现在存整数档位，且附带一个 「本次下载不询问」的语义。
     */
    public static final int Q_AUTO  = 0;   // 自动：优先最高码率，失败逐档回退
    public static final int Q_HIGH  = 1;   // 高清（1080p）
    public static final int Q_MID   = 2;   // 中等（720p 左右）
    public static final int Q_SMALL = 3;   // 省流（540p）

    private static final String KEY_QUALITY = "quality_level";

    /** 当前画质档位（默认自动）。 */
    public static int qualityLevel(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null ? Q_AUTO : p.getInt(KEY_QUALITY, Q_AUTO);
    }

    public static void setQualityLevel(Context ctx, int level) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putInt(KEY_QUALITY, level).apply();
    }

    /** 档位中文名，UI 与 toast 共用。 */
    public static String qualityName(int level) {
        switch (level) {
            case Q_HIGH:  return "高清";
            case Q_MID:   return "中等";
            case Q_SMALL: return "省流";
            default:      return "自动";
        }
    }

    /** 档位下一档（循环），返回切换后的值。 */
    public static int cycleQuality(Context ctx) {
        int next = (qualityLevel(ctx) + 1) % 4;
        setQualityLevel(ctx, next);
        return next;
    }

    /**
     * 是否只要小文件。供传统路径（UrlFinder）使用 ——
     * 它只认 boolean，所以 Q_AUTO/Q_HIGH 都归为高清、Q_MID/Q_SMALL 归为省流。
     */
    public static boolean preferSmall(Context ctx) {
        int q = qualityLevel(ctx);
        // 旧开关仍作为兼容读取：之前用过省流的人升级后不被静默改回高清
        if (q == Q_AUTO && bool(ctx, KEY_PREFER_SMALL)) return true;
        return q == Q_MID || q == Q_SMALL;
    }

    /** 兼容旧调用：切换「省流 / 高清」两档，返回切换后是否省流。 */
    public static boolean togglePreferSmall(Context ctx) {
        boolean next = !preferSmall(ctx);
        setQualityLevel(ctx, next ? Q_SMALL : Q_HIGH);
        // 同时写回旧键，保证回退到旧版本也能读到
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putBoolean(KEY_PREFER_SMALL, next).apply();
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

    /** 切换诊断悬浮球，返回切换后的值。 */
    public static boolean toggleDiagBall(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return true;
        boolean next = !p.getBoolean(KEY_DIAG_BALL, true);
        p.edit().putBoolean(KEY_DIAG_BALL, next).apply();
        return next;
    }

    // ══════════════════ 分享面板（v6.5 从 Config 迁入）══════════════════

    /**
     * 分享面板功能横排总开关。默认开。
     *
     * 关掉后 SharePanelHook 在注入前直接返回 —— 用户拿到的就是**原生面板**，
     * 不带我们那一排圆圈。这是"模块整体静默"和"只用原生下载"两种诉求的开关。
     */
    public static boolean panelRow(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null || p.getBoolean(K_PANEL_ROW, true);
    }

    public static void setPanelRow(Context ctx, boolean on) {
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putBoolean(K_PANEL_ROW, on).apply();
    }

    public static boolean togglePanelRow(Context ctx) {
        SharedPreferences p = of(ctx);
        if (p == null) return true;
        boolean next = !p.getBoolean(K_PANEL_ROW, true);
        p.edit().putBoolean(K_PANEL_ROW, next).apply();
        return next;
    }

    /** 保存行落点。位置好不好只有用户看得到，所以做成可切。 */
    public static int rowPosition(Context ctx) {
        SharedPreferences p = of(ctx);
        return p == null ? POS_FOLLOW : p.getInt(K_ROW_POSITION, POS_FOLLOW);
    }

    /** 三档循环，返回切换后的值。 */
    public static int cycleRowPosition(Context ctx) {
        int next = (rowPosition(ctx) + 1) % 3;
        SharedPreferences p = of(ctx);
        if (p != null) p.edit().putInt(K_ROW_POSITION, next).apply();
        return next;
    }

    public static String rowPositionText(int pos) {
        switch (pos) {
            case POS_BOTTOM: return "钉在面板底部";
            case POS_TOP:    return "插在面板顶部";
            default:         return "跟随最后一行";
        }
    }

    // ══════════════════ 便捷判定（供 hook 内高频调用）══════════════════

    /** 净化类开关是否任一开启 —— 用于跳过整块 hook 安装。 */
    public static boolean anyPurify(Context ctx) {
        for (String k : new String[]{
                K_HIDE_FEED_ADS, K_HIDE_LIVE, K_HIDE_IMAGES, K_HIDE_AI, K_HIDE_TRENDING,
                K_HIDE_LONG_POSTS, K_HIDE_AUTHOR_INFO, K_HIDE_DESC, K_HIDE_MUSIC,
                K_HIDE_PROGRESS, K_HIDE_LIKE, K_HIDE_COMMENT, K_HIDE_FAVORITE,
                K_HIDE_SHARE, K_HIDE_TOP_NAV, K_HIDE_BOTTOM_NAV, K_HIDE_SEARCH,
                K_PURIFY_LOGO, K_PURIFY_MUSIC, K_PURIFY_PAYWALL, K_PURIFY_SIDEBTN,
                K_PURIFY_TRANSLATE}) {
            if (bool(ctx, k)) return true;
        }
        return false;
    }

    /** 是否有任何伪装开启。 */
    public static boolean anySpoof(Context ctx) {
        return bool(ctx, K_REGION_SPOOF) || bool(ctx, K_LANGUAGE_SPOOF)
                || bool(ctx, K_TIMEZONE_SPOOF) || bool(ctx, K_DEVICE_SPOOF)
                || bool(ctx, K_GPS_SPOOF);
    }

    /** 全部开关的键 → 中文名，供设置界面遍历生成。 */
    public static String[][] allToggles() {
        return new String[][]{
                // {key, 分组, 名称}
                {K_HIDE_FEED_ADS,    "信息流净化", "隐藏广告"},
                {K_HIDE_LIVE,        "信息流净化", "隐藏直播"},
                {K_HIDE_IMAGES,      "信息流净化", "隐藏图片帖"},
                {K_HIDE_AI,          "信息流净化", "隐藏 AI 生成标记"},
                {K_HIDE_TRENDING,    "信息流净化", "隐藏热门话题"},
                {K_HIDE_LONG_POSTS,  "信息流净化", "隐藏长文帖"},
                {K_HIDE_AUTHOR_INFO, "信息流净化", "隐藏作者信息"},
                {K_HIDE_DESC,        "信息流净化", "隐藏视频描述"},
                {K_HIDE_MUSIC,       "信息流净化", "隐藏音乐标题"},
                {K_HIDE_PROGRESS,    "信息流净化", "隐藏进度条"},
                {K_HIDE_LIKE,        "信息流净化", "隐藏点赞按钮"},
                {K_HIDE_COMMENT,     "信息流净化", "隐藏评论按钮"},
                {K_HIDE_FAVORITE,    "信息流净化", "隐藏收藏按钮"},
                {K_HIDE_SHARE,       "信息流净化", "隐藏分享按钮"},
                {K_HIDE_TOP_NAV,     "信息流净化", "隐藏顶部导航"},
                {K_HIDE_BOTTOM_NAV,  "信息流净化", "隐藏底部导航"},
                {K_HIDE_SEARCH,      "信息流净化", "隐藏搜索入口"},

                {K_PURIFY_LOGO,      "页面净化",   "隐藏顶部 Logo"},
                {K_PURIFY_MUSIC,     "页面净化",   "隐藏音乐版权提示"},
                {K_PURIFY_PAYWALL,   "页面净化",   "隐藏付费墙"},
                {K_PURIFY_SIDEBTN,   "页面净化",   "隐藏右侧功能按钮"},
                {K_PURIFY_TRANSLATE, "页面净化",   "隐藏翻译横幅"},

                {K_REGION_SPOOF,     "地区伪装",   "启用地区伪装"},
                {K_LANGUAGE_SPOOF,   "地区伪装",   "启用语言伪装"},
                {K_TIMEZONE_SPOOF,   "地区伪装",   "启用时区伪装"},
                {K_DEVICE_SPOOF,     "地区伪装",   "启用设备指纹伪装"},
                {K_GPS_SPOOF,        "地区伪装",   "启用位置模拟"},

                {K_FULLSCREEN,       "界面",       "沉浸式全屏"},
                {K_SKIP_LOGIN,       "界面",       "跳过开屏登录"},
                {K_DISABLE_LOOP,     "界面",       "禁止循环播放"},
        };
    }
}
