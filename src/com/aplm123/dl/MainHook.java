package com.aplm123.dl;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import com.aplm123.dl.hooks.DouyinHook;

public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "aplm-dl";

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpp) {
        if (lpp.packageName.equals("com.ss.android.ugc.aweme")
                || lpp.packageName.equals("com.ss.android.ugc.aweme.lite")) {
            try {
                DouyinHook.init(lpp);
                XposedBridge.log(TAG + ": hooked " + lpp.packageName);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": " + lpp.packageName + " failed " + t);
            }
        }
        // 后续平台逐个接入：快手/小红书/TikTok/B站/微博
    }
}
