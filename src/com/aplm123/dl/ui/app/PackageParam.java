package com.aplm123.dl.ui.dyyds;

import android.content.pm.ApplicationInfo;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 1:1 对应 Dyyds 的 Lyyds/ᲀᛸᛴᛴ;（PackageLoadedParam 包装器）。
 *
 * Dyyds 侧结构：
 *   Instance fields  : ᲇᛵᛲᛸ : XposedModuleInterface$PackageLoadedParam
 *   <init>(PackageLoadedParam)
 *   getApplicationInfo()   : ApplicationInfo
 *   getDefaultClassLoader() : ClassLoader
 *   getPackageName()       : String
 *   isFirstPackage()       : boolean
 *
 * Dyyds 用 libxposed（新 API），aplm-dl 用 XposedBridge（旧 API），
 * 因此这里包装 XC_LoadPackage.LoadPackageParam，四个取值方法一一对应。
 */
public final class PackageParam {
    private final XC_LoadPackage.LoadPackageParam param;

    public PackageParam(XC_LoadPackage.LoadPackageParam param) {
        this.param = param;
    }

    public ApplicationInfo getApplicationInfo() {
        return param.appInfo;
    }

    public ClassLoader getDefaultClassLoader() {
        return param.classLoader;
    }

    public String getPackageName() {
        return param.packageName;
    }

    /** 与 Dyyds 一致：主进程即首个包，子进程不算。 */
    public boolean isFirstPackage() {
        return param.packageName != null && param.packageName.equals(param.processName);
    }

    public String getProcessName() {
        return param.processName;
    }

    public XC_LoadPackage.LoadPackageParam raw() {
        return param;
    }
}
