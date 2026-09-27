package com.aplm123.dl.hooks;

/**
 * 宿主档案 —— 本模块只服务 TikTok。
 *
 * TikTok 的模型类沿用字节 aweme 代码库的命名（Aweme / Video / Music /
 * User / Comment 等未混淆，Gson 序列化要求 keep），因此取址与字段读取
 * 直接按这套类名走。宿主间差异只剩两处：
 *
 *   1. Referer —— CDN 校验来源
 *   2. 文件名前缀 —— 便于在相册里区分来源
 *
 * TikTok 的 downloadAddr 带水印而 playAddr 不带，故 avoidDownloadAddr=true。
 */
public final class Hosts {
    public static final String FAMILY_TIKTOK = "tiktok";

    public static final class Profile {
        public final String pkg;
        public final String name;
        public final String family;
        public final String referer;
        public final String filePrefix;
        /** TikTok：downloadAddr 带水印，playAddr 不带，取址时不回落到 downloadAddr。 */
        public final boolean avoidDownloadAddr;

        Profile(String pkg, String name, String family, String referer,
                String filePrefix, boolean avoidDownloadAddr) {
            this.pkg = pkg;
            this.name = name;
            this.family = family;
            this.referer = referer;
            this.filePrefix = filePrefix;
            this.avoidDownloadAddr = avoidDownloadAddr;
        }

        public boolean isTikTok() { return FAMILY_TIKTOK.equals(family); }
    }

    private static final String TT_REFERER = "https://www.tiktok.com/";

    /** TikTok 主包与分支包（com.ss.android.ugc.trill）。 */
    private static final Profile[] ALL = {
        new Profile("com.zhiliaoapp.musically", "TikTok",      FAMILY_TIKTOK, TT_REFERER, "tt_", true),
        new Profile("com.ss.android.ugc.trill", "TikTok 分支", FAMILY_TIKTOK, TT_REFERER, "tt_", true),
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

    /** 未绑定时退回 TikTok 主包档案，保证取址逻辑仍可用。 */
    public static Profile current() {
        Profile p = current;
        return p != null ? p : ALL[0];
    }

    public static Profile[] all() { return ALL.clone(); }
}
