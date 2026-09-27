package com.aplm123.dl;

import android.content.Context;
import android.content.pm.PackageManager;
import com.aplm123.dl.hooks.Hosts;
import java.util.ArrayList;
import java.util.List;

/** 宿主清单。唯一来源是 Hosts.ALL，避免作用域与实际适配脱节。 */
public final class PlatformRegistry {
    private PlatformRegistry() {}

    public static Hosts.Profile[] all() { return Hosts.all(); }

    public static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    public static List<Hosts.Profile> installedHosts(Context c) {
        List<Hosts.Profile> out = new ArrayList<>();
        for (Hosts.Profile p : Hosts.all()) if (installed(c, p.pkg)) out.add(p);
        return out;
    }

    /** 宿主版本号，未安装或读不到时返回 null。 */
    public static String version(Context c, String pkg) {
        try {
            android.content.pm.PackageInfo i = c.getPackageManager().getPackageInfo(pkg, 0);
            return i.versionName + " / " + i.versionCode;
        } catch (Throwable t) { return null; }
    }
}
