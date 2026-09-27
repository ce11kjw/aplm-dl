package com.aplm123.dl;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.WatermarkProbe;
import com.aplm123.dl.hooks.SaveFlowProbe;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.HostVersions;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.hooks.MiMemFix;
import com.aplm123.dl.hooks.NetProbe;
import com.aplm123.dl.hooks.UrlSwap;
import com.aplm123.dl.hooks.SysFix;
import com.aplm123.dl.hooks.DownloadProtocolHook;
import com.aplm123.dl.hooks.AccountFeature;
import com.aplm123.dl.hooks.QualityFeature;
import com.aplm123.dl.hooks.AdFeature;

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
 *
 * v1.80 起多了一条 system_server 通路：MIUI 内存调度缺陷会在每次滑动时
 * 抛异常刷屏（详见 MiMemFix），修它必须挂系统进程。两条通路互不影响：
 * 宿主通路照旧，系统通路只在 system_server 且开关打开时生效。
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
        // --- system_server 通路：与宿主无关，单独分发 ---
        if ("android".equals(lpp.packageName)
                && "android".equals(lpp.processName)) {
            try {
                if (SysFix.enabled()) {
                    MiMemFix.install(lpp.classLoader);
                } else {
                    XposedBridge.log(TAG + "/mimem: 开关关闭，跳过");
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "/mimem: install failed " + t);
            }
            return;
        }

        // --- 宿主通路 ---
        if (!lpp.packageName.equals(lpp.processName)) return;
        if (!Hosts.supported(lpp.packageName)) return;

        Hosts.bind(lpp.packageName);
        Diag.host = lpp.packageName;
        try {
            AwemeHook.install(lpp);
            SaveFlowProbe.install(lpp);   // v1.42 只观测
            WatermarkProbe.install(lpp.classLoader);  // v4.8 无水印链路探针
            com.aplm123.dl.hooks.WatermarkSwap.loader = lpp.classLoader;   // v1.48 方案 A
            NetProbe.install(lpp.classLoader);                            // v1.78 下载链路探测
            UrlSwap.install(lpp.classLoader);                             // v5.0 下载瞬间换地址
            com.aplm123.dl.hooks.DownloadGate.install(lpp.classLoader);    // v5.1 下载收口换地址（唯一的正确注入点）
            com.aplm123.dl.hooks.CopyProbe.install(lpp.classLoader);      // v4.9 拷贝循环注入点探测
            // --- v4.11 新增 ---
            com.aplm123.dl.hooks.AccountFeature.install(lpp.classLoader);   // 账号显示
            com.aplm123.dl.hooks.QualityFeature.install(lpp.classLoader);   // 画质自动/最高
            com.aplm123.dl.hooks.AdFeature.install(lpp.classLoader);        // 去广告
            // ★ 权威注入点：DownloadAbilityProtocol.LJFF() 对象身份绑定
            com.aplm123.dl.hooks.DownloadProtocolHook.install(lpp.classLoader);
            // ★ v4.19 原生下载出口：字节自研下载器的 IDownloadNetworkHandler.handle()
            com.aplm123.dl.hooks.NativeDownloadHook.install(lpp.classLoader);
            com.aplm123.dl.hooks.DownloadFieldHook.install(lpp.classLoader);      // v4.20 原生下载字段注入
            XposedBridge.log(TAG + ": ready " + lpp.packageName);
        } catch (Throwable t) {
            Diag.error("install", t);
            XposedBridge.log(TAG + ": install failed " + t);
        }
    }
}
