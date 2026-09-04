package com.aplm123.dl;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Minimal module entry. Host-specific work stays behind AwemeHook. */
public final class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "aplm-dl";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        if (!lpp.packageName.equals(lpp.processName)) return;
        if (!Hosts.supported(lpp.packageName)) return;

        Hosts.bind(lpp.packageName);
        Diag.host = lpp.packageName;
        try {
            AwemeHook.install(lpp);
            XposedBridge.log(TAG + ": ready " + lpp.packageName);
        } catch (Throwable t) {
            Diag.error("install", t);
            XposedBridge.log(TAG + ": install failed " + t);
        }
    }
}
