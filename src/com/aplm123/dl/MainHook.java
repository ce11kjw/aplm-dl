package com.aplm123.dl;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.SaveFlowProbe;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.HostVersions;
import com.aplm123.dl.hooks.Hosts;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 模块入口。宿主相关的活都在 AwemeHook 后面。
 *
 * 实现 IXposedHookZygoteInit 只为拿 modulePath ——
 * 宿主进程读不到模块的 assets（Android 11+ 包可见性 + 私有目录隔离），
 * createPackageContext 会抛异常。LSPosed 在 initZygote 时把模块 APK 的
 * 绝对路径交过来，直接当 zip 读才是可靠路径。
 */
public final class MainHook implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final String TAG = "aplm-dl";

    @Override
    public void initZygote(StartupParam startupParam) {
        try {
            HostVersions.setModulePath(startupParam.modulePath);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": initZygote failed " + t);
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        if (!lpp.packageName.equals(lpp.processName)) return;
        if (!Hosts.supported(lpp.packageName)) return;

        Hosts.bind(lpp.packageName);
        Diag.host = lpp.packageName;
        try {
            AwemeHook.install(lpp);
            SaveFlowProbe.install(lpp);   // v1.42 只观测
            com.aplm123.dl.hooks.WatermarkSwap.loader = lpp.classLoader;   // v1.48 方案 A
            XposedBridge.log(TAG + ": ready " + lpp.packageName);
        } catch (Throwable t) {
            Diag.error("install", t);
            XposedBridge.log(TAG + ": install failed " + t);
        }
    }
}
