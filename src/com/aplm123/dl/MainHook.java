package com.aplm123.dl;

/**
 * 模块入口。
 *
 * 1:1 对齐 Dyyds：它的 META-INF/xposed/java_init.list 只写一个入口类
 * com.ss.android.ugc.awemes.ModuleMain，该类继承 wrapper.ModuleMainWrapper。
 *
 * aplm-dl 侧同构 —— 真正逻辑在 ui.dyyds.ModuleMain（继承 ui.dyyds.ModuleMainWrapper）。
 * 本类只作为 assets/xposed_init 声明的稳定入口名，避免改包名影响已装模块。
 */
public class MainHook extends com.aplm123.dl.ui.dyyds.ModuleMain {
}
