package com.aplm123.dl;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Hosts;

/**
 * 模块入口：按包名绑定宿主档案后分发。
 *
 * 抖音系与 TikTok 系共用同一份实现（同属字节 aweme 代码库，模型类名一致），
 * 差异集中在 Hosts.Profile 里（Referer、去水印策略、文件名前缀）。
 */
public class MainHook implements IXposedHookLoadPackage {
    static final String TAG = "aplm-dl";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        String pkg = lpp.packageName;
        // 只在主进程干活。宿主会起 :minigame0 / :sandboxed_process0 等子进程，
        // 那里没有作品数据，注入纯属浪费。
        if (!pkg.equals(lpp.processName)) return;
        if (!Hosts.supported(pkg)) return;

        Hosts.bind(pkg);
        try {
            AwemeHook.init(lpp);
            XposedBridge.log(TAG + ": hooked " + pkg + " (" + Hosts.current().name + ")");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": " + pkg + " hook failed: " + t);
        }
    }
}
