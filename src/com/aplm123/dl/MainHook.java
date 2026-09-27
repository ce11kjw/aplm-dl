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

            // ── ★ 原生下载无水印：源头替换（本版新增）──────────────
            //
            // 反编译实证（47.0.15）：
            //   LX/14QZ.LIZ() 选下载地址时，优先取 downloadNoWatermarkAddr，
            //   但该分支被 AB 开关 LX/08Hy.LIZ() 罩着（真机诊断：
            //   downloadWithoutWatermark=false，分支被跳过）；
            //   跳过之后就落到 getDownloadAddr() 兜底 —— 下到带水印版。
            //
            //   AwemeVideoDownloadAbilityProtocol 读 14QZ.LIZ 执行下载，
            //   全库只有 AwemeVideoDownloadConfiguration 构造它，链路唯一。
            //
            // 两条腿一起走：
            //   ① NativeWmSwitch —— 把宿主自己的开关扳到 true，让它走正路
            //   ② VideoAddrSwap  —— 直接在 getter 层替换返回值（同类模块
            //                       com.seepd.toki 用的就是这个办法）
            // 二者互不冲突，任一成功即可下到无水印；都失败也只是回到原状
            // （覆写链路 WatermarkSwap 仍在兜底）。
            com.aplm123.dl.hooks.NativeWmSwitch.install(lpp.classLoader);   // ① 开关
            com.aplm123.dl.hooks.VideoAddrSwap.install(lpp.classLoader);    // ② 视频源头替换
            // ③ 图集（照片）源头替换。
            //    反编译实证（47.0.15）：图集下载的取址逻辑在 LX/14XN.LIZIZ，
            //    它只从 ownerWatermarkImage / userWatermarkImage 取地址，
            //    **从不读** PhotoModeImageUrlModel.displayImageNoWatermark
            //    ——所以视频干净了图集仍带水印。这里把两个带水印字段
            //    直接指向无水印字段，下游任何取址路径都受益。
            com.aplm123.dl.hooks.ImageWmSwap.install(lpp.classLoader);      // ③ 图集源头替换

            XposedBridge.log(TAG + ": ready " + lpp.packageName);
        } catch (Throwable t) {
            Diag.error("install", t);
            XposedBridge.log(TAG + ": install failed " + t);
        }
    }
}
