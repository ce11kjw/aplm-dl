package com.aplm123.dl2.core;

import android.content.Context;

/**
 * 宿主版本适配判定（★ v2.7.1 新增）。
 *
 * ===== 为什么需要它 =====
 * 这个模块的每一处 hook 都吃宿主的**混淆名与资源 id**（`X/1Xez`、`qbw/wqm` 之类）。
 * 宿主一升级，那些名字整批换掉，hook 会静默失效 —— 但界面上看不出来：
 * 按钮还在、点下去也没报错，只是"什么都没发生"。
 * 用户的最常见误判就是把它当成模块坏了。
 *
 * 所以这里维护一个**明确的适配版本数组**：命中就在面板上标绿，没命中标红并写「未适配」。
 * 这是主动告知，不是事后解释。
 *
 * ===== 数组怎么维护 =====
 * 只有**实机验证过**的版本才准进来。加一个版本 = 加一行 + 真机跑一遍主要功能。
 * 光"看起来能用"不算 —— 净化项挂了两个不报错，但用户会发现广告又回来了。
 *
 * 版本来源记录：
 *   47.9.3  反编译依据（versionCode 2024709030），水印链路与下载协议都按它定位
 *   47.7.3  真机验证（2024707030）
 *   47.0.3  早期真机（2024703030）
 */
public final class Compat {

    /** TikTok 实机验证过的宿主版本。新增版本请连同 versionCode 一起记在类注释里。 */
    private static final String[] SUPPORTED = {
            "48.4.2",
            "48.3.3",
            "48.3.2",
            "48.2.4",
            "48.1.4",
            "47.9.3",
            "47.7.3",
            "47.0.3",
    };

    /**
     * X（Twitter）的适配版本。
     *
     * X 每版都会换最后一级类名与字段名，所以适配是按**具体版本**算的，
     * 不做"看起来能跑就算"。12.50.0-prod.01 是我们反编译定位 + 代码落地的那个构建
     * （versionCode 312500001）。
     */
    private static final String[] SUPPORTED_X = {
            "12.54.3-prod.01",
            "12.54.2-prod.01",
            "12.54.1-prod.01",
            "12.54.0-prod.01",
            "12.53.0-prod.01",
            "12.52.0-prod.01",
            "12.51.0-prod.01",
            "12.50.0-prod.01",
    };

    public static final int STATE_UNKNOWN = 0;   // 读不到宿主版本
    public static final int STATE_ADAPTED = 1;   // 在适配数组里
    public static final int STATE_NOT_ADAPTED = 2;

    private Compat() {}

    /**
     * 读指定包的版本名（versionName）。
     *
     * ⚠️ 两个进程的语义不同，别混用：
     *   · 注入在宿主进程里 → 传 ctx.getPackageName()（就是宿主自己）
     *   · 独立 App 进程里 → 必须传宿主的**字面包名**，因为 getPackageName()
     *     返回的是模块自己（com.aplm123.dl2）
     * App 侧能读到宿主，靠的是 AndroidManifest 里那段 <queries>；缺了它
     * Android 11+ 会直接抛 NameNotFoundException。
     */
    public static String versionOf(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return null;
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            return pi == null ? null : pi.versionName;
        } catch (Throwable t) {
            return null;
        }
    }

    public static int versionCodeOf(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return 0;
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            return pi == null ? 0 : pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 宿主版本名。只应在**注入进程**里调用（见 versionOf 的说明）。 */
    public static String hostVersion(Context ctx) {
        return ctx == null ? null : versionOf(ctx, ctx.getPackageName());
    }

    /** 宿主 versionCode，仅用于诊断显示。 */
    public static int hostVersionCode(Context ctx) {
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            return pi == null ? 0 : pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** TikTok 的适配判定（历史签名，等价于 adapted("com.zhiliaoapp.musically", v)）。 */
    public static boolean adapted(String version) {
        return adapted("com.zhiliaoapp.musically", version);
    }

    /** 按宿主包名选适配数组：TikTok 两个包共用一份，X 单独一份。 */
    public static boolean adapted(String pkg, String version) {
        if (version == null) return false;
        String v = version.trim();
        // Google 相册：伪装只改 Build 字段与 hasSystemFeature，不依赖混淆名 → 全版本可用
        if (isPhotos(pkg)) return true;
        // 最新这一档不靠写死类名：安装时按字符串找回钩子。补丁号变了也算这一档。
        if (isX(pkg) && v.startsWith("12.54.")) return true;
        if (!isX(pkg) && v.startsWith("48.4.")) return true;
        String[] list = isX(pkg) ? SUPPORTED_X : SUPPORTED;
        for (String s : list) {
            if (s.equalsIgnoreCase(v)) return true;
        }
        return false;
    }

    private static boolean isX(String pkg) {
        return pkg != null && pkg.startsWith("com.twitter");
    }

    private static boolean isPhotos(String pkg) {
        return pkg != null && "com.google.android.apps.photos".equals(pkg);
    }

    /** 某个宿主的适配版本清单，给界面脚注用。 */
    public static String supportedList(String pkg) {
        if (isPhotos(pkg)) return "全版本";
        String[] list = isX(pkg) ? SUPPORTED_X : SUPPORTED;
        StringBuilder b = new StringBuilder();
        for (String s : list) {
            if (b.length() > 0) b.append('、');
            b.append(s);
        }
        return b.toString();
    }

    public static int stateOf(Context ctx, String pkg) {
        String v = versionOf(ctx, pkg);
        if (v == null || v.length() == 0) return STATE_UNKNOWN;
        return adapted(v) ? STATE_ADAPTED : STATE_NOT_ADAPTED;
    }

    public static int state(Context ctx) {
        String v = hostVersion(ctx);
        if (v == null || v.length() == 0) return STATE_UNKNOWN;
        return adapted(v) ? STATE_ADAPTED : STATE_NOT_ADAPTED;
    }

    /** 适配数组快照，供诊断文本使用。 */
    public static String supportedList() {
        StringBuilder b = new StringBuilder();
        for (String s : SUPPORTED) {
            if (b.length() > 0) b.append('、');
            b.append(s);
        }
        return b.toString();
    }
}
