package com.aplm123.dl;

import android.content.Context;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.List;

/** 只登记当前纳入开发的宿主平台；状态由独立 App 实时计算。 */
public final class PlatformRegistry {
    public static final class Platform {
        public final String packageName;
        public final String name;
        public final String group;
        public final boolean implemented;
        Platform(String packageName, String name, String group, boolean implemented) {
            this.packageName = packageName; this.name = name; this.group = group; this.implemented = implemented;
        }
    }

    private static final Platform[] ALL = {
        new Platform("com.ss.android.ugc.aweme", "抖音国内版", "抖音", true),
        new Platform("com.ss.android.ugc.aweme.lite", "抖音极速版", "抖音", true),
        new Platform("com.ss.android.ugc.aweme.mobile", "抖音 mobile", "抖音", true),
        new Platform("com.zhiliaoapp.musically", "TikTok", "TikTok", false),
        new Platform("com.ss.android.ugc.trill", "TikTok 分支", "TikTok", false),
        new Platform("com.smile.gifmaker", "快手", "快手", false),
        new Platform("com.kuaishou.nebula", "快手极速版", "快手", false),
        new Platform("com.kwai.thanos", "快手分支", "快手", false)
    };

    private PlatformRegistry() {}
    public static Platform[] all() { return ALL.clone(); }
    public static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }
    public static List<Platform> installedPlatforms(Context c) {
        List<Platform> out = new ArrayList<>();
        for (Platform p : ALL) if (installed(c, p.packageName)) out.add(p);
        return out;
    }
}
