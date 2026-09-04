package com.aplm123.dl.ui.dyyds;

import de.robv.android.xposed.XposedBridge;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Hosts;

/**
 * 1:1 对应 Dyyds 的 com.ss.android.ugc.awemes.ModuleMain。
 *
 * Dyyds 侧：
 *   Superclass    : com.ss.android.ugc.awemes.wrapper.ModuleMainWrapper
 *   loadNativeLibraries(String)      —— 从宿主 sourceDir 载 native
 *   getHostSourceDir()               —— 宿主 apk 路径
 *   onModuleLoaded(ModuleLoadedParam)—— 模块自身被加载
 *   packageLoaded(Lyyds/ᲀᛸᛴᛴ;)      —— 宿主包加载，主逻辑入口
 *
 * aplm-dl 侧同构：继承 ModuleMainWrapper，覆写 packageLoaded，
 * 只在主进程 + 支持的宿主上分发到 AwemeHook。
 * 不载 native（aplm-dl 的 hook 走 XposedBridge 反射，dexkit 的 so 由 APK lib/ 提供）。
 */
public class ModuleMain extends ModuleMainWrapper {
    static final String TAG = "aplm-dl/dy-mod";

    /** 宿主 apk 路径，对应 Dyyds getHostSourceDir()。 */
    private String hostSourceDir;

    public String getHostSourceDir() { return hostSourceDir; }

    @Override
    public void packageLoaded(PackageParam param) {
        String pkg = param.getPackageName();

        // 与 Dyyds 一致：只在首个（主）进程干活
        if (!param.isFirstPackage()) return;
        if (!Hosts.supported(pkg)) return;

        try {
            android.content.pm.ApplicationInfo ai = param.getApplicationInfo();
            hostSourceDir = ai == null ? null : ai.sourceDir;
        } catch (Throwable ignored) {}

        Hosts.bind(pkg);
        try {
            AwemeHook.init(param.raw());
            XposedBridge.log(TAG + ": hooked " + pkg + " (" + Hosts.current().name + ")"
                    + (hostSourceDir == null ? "" : " src=" + hostSourceDir));
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": " + pkg + " failed: " + t);
        }
    }
}
