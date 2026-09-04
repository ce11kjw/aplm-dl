package com.aplm123.dl.hooks;

/**
 * 宿主档案。
 *
 * 抖音系与 TikTok 系共用字节跳动 aweme 代码库：模型类名、字段名基本一致
 * （Aweme / Video / Music / User / Comment / CommentImageStruct 均未混淆，
 * 因为 Gson 序列化要求 keep）。两者差别只有三处：
 *
 *   1. Referer —— CDN 校验来源，抖音要 douyin.com，TikTok 要 tiktok.com
 *   2. 去水印策略 —— 抖音靠 /playwm/ → /play/ 改写；
 *      TikTok 的 playAddr 本身无水印，downloadAddr 才带，跳过后者即可
 *   3. 文件名前缀 —— 便于在相册里区分来源
 *
 * 所以模型层完全复用，只在取址顺序和 Referer 上按档案分流。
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

    private static final Profile[] ALL = {
        new Profile("com.ss.android.ugc.aweme",        "抖音",         FAMILY_DOUYIN, "https://www.douyin.com/", "dy_",    true,  false),
        new Profile("com.ss.android.ugc.aweme.lite",   "抖音极速版",   FAMILY_DOUYIN, "https://www.douyin.com/", "dylite_", true,  false),
        new Profile("com.ss.android.ugc.aweme.mobile", "抖音 mobile",  FAMILY_DOUYIN, "https://www.douyin.com/", "dym_",   true,  false),
        new Profile("com.zhiliaoapp.musically",        "TikTok",       FAMILY_TIKTOK, "https://www.tiktok.com/", "tt_",    false, true),
        new Profile("com.ss.android.ugc.trill",        "TikTok 分支",  FAMILY_TIKTOK, "https://www.tiktok.com/", "tt_",    false, true),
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
