package com.aplm123.dl;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.aplm123.dl.hooks.DouyinHook;

/**
 * 模块入口：按目标 App 包名分发到对应适配器。
 * 抖音系 4 个包（国内/极速/港澳/火山）共用一份实现，
 * hook 点靠运行时特征查找而非硬编码类名，以吃下版本差异。
 */
public class MainHook implements IXposedHookLoadPackage {
    static final String TAG = "aplm-dl";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        String pkg = lpp.packageName;
        // 只在主进程干活。抖音会起 :minigame0 / :sandboxed_process0 等子进程，
        // 那里没有作品数据，注入进去纯属浪费（还会多挂几个悬浮球）。
        if (!pkg.equals(lpp.processName)) return;

        if (isDouyinFamily(pkg)) {
            run(pkg, lpp);
        }
        // TODO 快手 / 小红书 / TikTok / B站 / 微博
    }

    /** 抖音系：国内版、极速版、港澳版、火山版 */
    private static boolean isDouyinFamily(String pkg) {
        return pkg.equals("com.ss.android.ugc.aweme")
            || pkg.equals("com.ss.android.ugc.aweme.lite")
            || pkg.equals("com.ss.android.ugc.aweme.mobile")
            || pkg.equals("com.ss.android.ugc.live");
    }

    private static void run(String pkg, XC_LoadPackage.LoadPackageParam lpp) {
        try {
            DouyinHook.init(lpp);
            XposedBridge.log(TAG + ": hooked " + pkg);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": " + pkg + " hook failed: " + t);
        }
    }
}
