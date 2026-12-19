package com.aplm123.dl2.core;

/**
 * 宿主族判定 —— 一个模块服务多个 App，但每个族的能力只装在自己的进程里。
 *
 * 现状：模块只有 TikTok 一族（两个包共用字节 aweme 代码库）。
 * 新增 X 族（com.twitter.android）后，TikTok 的 Aweme 那套 hook
 * 在 X 进程里一个都装不上（类名完全不同），必须按族分流，
 * 否则日志里全是「NOT_FOUND」，且 TikTok 的 Feature 会白跑一遍。
 */
public final class Hosts {

    public static final String F_TIKTOK = "tiktok";
    public static final String F_X = "x";
    public static final String F_PHOTOS = "photos";

    /** X（Twitter）。版本 12.50.0-prod.01 = versionCode 312500001。 */
    public static final String X_PKG = "com.twitter.android";
    public static final String X_NAME = "X";
    public static final String X_PREFIX = "x_";

    /** Google 相册（机型伪装）。 */
    public static final String PHOTOS_PKG = "com.google.android.apps.photos";
    public static final String PHOTOS_NAME = "相册";
    public static final String PHOTOS_PREFIX = "gp_";

    private static final String[] TIKTOK_PKGS = {
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
    };

    private Hosts() {}

    /** 返回族名；不支持返回 null。 */
    public static String family(String pkg) {
        if (pkg == null) return null;
        if (X_PKG.equals(pkg)) return F_X;
        if (PHOTOS_PKG.equals(pkg)) return F_PHOTOS;
        for (String p : TIKTOK_PKGS) if (p.equals(pkg)) return F_TIKTOK;
        return null;
    }

    public static boolean isX(String pkg) { return F_X.equals(family(pkg)); }

    public static boolean isPhotos(String pkg) { return F_PHOTOS.equals(family(pkg)); }

    public static boolean isTikTok(String pkg) { return F_TIKTOK.equals(family(pkg)); }

    /** 取直链时的 Referer：TikTok 的 CDN 校验来源；X 的 video.twimg.com 不校验，留空即可。 */
    public static String referer(String pkg) {
        return isX(pkg) ? "https://x.com/" : "https://www.tiktok.com/";
    }

    /** 相册文件名前缀，便于区分来源。 */
    public static String prefix(String pkg) {
        if (isX(pkg)) return X_PREFIX;
        if (isPhotos(pkg)) return PHOTOS_PREFIX;
        return "tt_";
    }
}
