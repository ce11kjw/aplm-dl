package com.aplm123.dl.hooks;

/**
 * 宿主档案。作用域 1:1 对齐 Dyyds 的 META-INF/xposed/scope.list（9 个字节系宿主）。
 *
 * 字节系这 9 个包共用 aweme 代码库：模型类名、字段名基本一致
 * （Aweme / Video / Music / User / Comment / CommentImageStruct 均未混淆，
 * 因为 Gson 序列化要求 keep）。差别集中在三处：
 *
 *   1. Referer —— CDN 校验来源
 *   2. 去水印策略 —— 抖音系靠 /playwm/ → /play/ 改写
 *   3. 文件名前缀 —— 便于在相册里区分来源
 *
 * TikTok 系（musically / trill）不在 Dyyds 作用域内，但 aplm-dl 保留：
 * 模型同源，只是 downloadAddr 带水印而 playAddr 不带，故 avoidDownloadAddr=true。
 */
public final class Hosts {
    public static final String FAMILY_DOUYIN = "douyin";
    public static final String FAMILY_TIKTOK = "tiktok";

    public static final class Profile {
        public final String pkg;
        public final String name;
        public final String family;
        public final String referer;
        public final String filePrefix;
        /** 抖音：把 /playwm/ 改写成 /play/ 即去水印。 */
        public final boolean rewritePlaywm;
        /** TikTok：downloadAddr 带水印，playAddr 不带，取址时不回落到 downloadAddr。 */
        public final boolean avoidDownloadAddr;

        Profile(String pkg, String name, String family, String referer,
                String filePrefix, boolean rewritePlaywm, boolean avoidDownloadAddr) {
            this.pkg = pkg;
            this.name = name;
            this.family = family;
            this.referer = referer;
            this.filePrefix = filePrefix;
            this.rewritePlaywm = rewritePlaywm;
            this.avoidDownloadAddr = avoidDownloadAddr;
        }

        public boolean isDouyin() { return FAMILY_DOUYIN.equals(family); }
        public boolean isTikTok() { return FAMILY_TIKTOK.equals(family); }
    }

    private static final String DY_REFERER = "https://www.douyin.com/";
    private static final String TT_REFERER = "https://www.tiktok.com/";

    /** 顺序与 Dyyds scope.list 一致，尾部追加 TikTok 两个分支。 */
    private static final Profile[] ALL = {
        new Profile("com.ss.android.ugc.aweme",        "抖音",       FAMILY_DOUYIN, DY_REFERER, "dy_",     true,  false),
        new Profile("com.ss.android.ugc.aweme.mobile", "抖音",       FAMILY_DOUYIN, DY_REFERER, "dym_",    true,  false),
        new Profile("com.ss.android.ugc.aweme.lite",   "抖音极速版", FAMILY_DOUYIN, DY_REFERER, "dylite_", true,  false),
        new Profile("com.ss.android.spark",            "随变",       FAMILY_DOUYIN, DY_REFERER, "spark_",  true,  false),
        new Profile("com.ss.android.yumme.video",      "抖音精选",   FAMILY_DOUYIN, DY_REFERER, "yumme_",  true,  false),
        new Profile("com.ss.android.ugc.live",         "抖音火山版", FAMILY_DOUYIN, DY_REFERER, "dylive_", true,  false),
        new Profile("com.ss.android.ugc.aweme.hubble", "AI抖音",     FAMILY_DOUYIN, DY_REFERER, "hubble_", true,  false),
        new Profile("my.maya.android",                 "多闪",       FAMILY_DOUYIN, DY_REFERER, "maya_",   true,  false),
        new Profile("com.ss.android.ugc.livelite",     "抖音商城",   FAMILY_DOUYIN, DY_REFERER, "mall_",   true,  false),
        new Profile("com.zhiliaoapp.musically",        "TikTok",     FAMILY_TIKTOK, TT_REFERER, "tt_",     false, true),
        new Profile("com.ss.android.ugc.trill",        "TikTok 分支", FAMILY_TIKTOK, TT_REFERER, "tt_",    false, true),
    };

    /** 每个宿主进程只加载一次模块，静态字段足够；不同进程互不干扰。 */
    private static volatile Profile current;

    private Hosts() {}

    public static Profile of(String pkg) {
        if (pkg == null) return null;
        for (Profile p : ALL) if (p.pkg.equals(pkg)) return p;
        return null;
    }

    public static boolean supported(String pkg) { return of(pkg) != null; }

    /** 注入时绑定当前宿主，后续模型层直接读 current()。 */
    public static void bind(String pkg) {
        Profile p = of(pkg);
        if (p != null) current = p;
    }

    /** 绑定失败时退回抖音国内版档案，保证取址逻辑仍可用。 */
    public static Profile current() {
        Profile p = current;
        return p != null ? p : ALL[0];
    }

    public static Profile[] all() { return ALL.clone(); }
}
