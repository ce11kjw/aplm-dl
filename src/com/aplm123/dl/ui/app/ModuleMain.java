package com.aplm123.dl.ui.dyyds;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Hosts;

/**
 * 1:1 仿 Dyyds ModuleMain：抖音进程加载时按 Hosts 档案分发到 AwemeHook。
 * 真实功能由 AwemeHook 承担；本类只负责入口分发。
 */
public class ModuleMain implements IXposedHookLoadPackage {
    static final String TAG = "aplm-dl/dy-mod";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        String pkg = lpp.packageName;
        if (!pkg.equals(lpp.processName)) return;
        if (!Hosts.supported(pkg)) return;
        Hosts.bind(pkg);
        try {
            AwemeHook.init(lpp);
            XposedBridge.log(TAG + ": hooked " + pkg);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": " + pkg + " failed: " + t);
        }
    }
}
