package com.aplm123.dl.ui.dyyds;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 1:1 对应 Dyyds 的 com.ss.android.ugc.awemes.wrapper.ModuleMainWrapper。
 *
 * Dyyds 侧：
 *   Superclass        : io.github.libxposed.api.XposedModule
 *   onPackageLoaded(PackageLoadedParam)  —— 把框架参数包成 Lyyds/ᲀᛸᛴᛴ; 再转发
 *   packageLoaded(Lyyds/ᲀᛸᛴᛴ;)          —— 空实现，交子类 ModuleMain 覆写
 *   e([B)[B                              —— native，解字符串用
 *
 * aplm-dl 侧同构：
 *   实现 IXposedHookLoadPackage（旧 API 对应 XposedModule）
 *   handleLoadPackage → 包成 PackageParam → packageLoaded(PackageParam)
 *   packageLoaded 空实现，交 ModuleMain 覆写
 *   不做 native 字符串解密（aplm-dl 无混淆需求）
 */
public class ModuleMainWrapper implements IXposedHookLoadPackage {

    /** 框架入口：只做参数包装与转发，与 Dyyds onPackageLoaded 一致。 */
    @Override
    public final void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        packageLoaded(new PackageParam(lpp));
    }

    /** 子类覆写点，对应 Dyyds 的 packageLoaded(Lyyds/ᲀᛸᛴᛴ;)V —— 基类空实现。 */
    public void packageLoaded(PackageParam param) {
        // Dyyds 基类同样为空，实际逻辑在 ModuleMain
    }
}
