package com.aplm123.dl.hooks;

import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 屏蔽 MIUI/HyperOS 内存调度缺陷导致的异常洪泛。
 *
 * 现象：每次屏幕滑动（DisplayPolicy$1.onScroll）都会走
 *   UnfairMemoryAllocationStubImpl.doBoostSceneMemBegin
 * 该实现尝试写 /proc/mi_mem_engine/scene_tid，但内核没有提供这个节点，
 * 于是抛 FileNotFoundException 并打印约 30 行堆栈。
 *
 * 实测：一次滑动 3 秒内产生 98 条 System.err，其中 4 条直接指向 mi_mem_engine。
 * TikTok 是全屏滑动流，滑动频率远高于其他应用，因此该缺陷在刷视频时最明显：
 * CPU 被异常构造与日志输出占用，system_server 与 logd 长期高负载。
 *
 * 修法：把整个 doBoostSceneMemBegin 换成直接 return。该内存加速本来就没生效
 * （节点不存在），屏蔽它不损失任何正常功能，只消除异常构造与日志开销。
 *
 * 注意：本 hook 跑在 system_server 进程，作用域与宿主 hook 完全不同，
 * 由 MainHook 按进程名单独分发。
 */
public final class MiMemFix {

    private static final String STUB_IMPL =
            "com.android.server.am.UnfairMemoryAllocationStubImpl";

    /** 已挂载标记：system_server 内可能有多次 handleLoadPackage 回调。 */
    private static volatile boolean installed;

    private MiMemFix() {}

    /** 只在 system_server 进程调用。 */
    public static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;

        final String[] targets = {
                "doBoostSceneMemBegin",
                "doBoostSceneMemEnd",
        };

        for (String name : targets) {
            try {
                XposedHelpers.findAndHookMethod(STUB_IMPL, cl, name,
                        XC_MethodReplacement.DO_NOTHING);
                XposedBridge.log("aplm-dl/mimem: " + name + " 已屏蔽");
            } catch (Throwable t) {
                // 不同 MIUI 版本签名不同（有的带参、有的返回类型不同），
                // 逐个尝试，失败不影响其他目标，也不影响模块其余功能。
                try {
                    Class<?> c = XposedHelpers.findClass(STUB_IMPL, cl);
                    int n = hookAllByName(c, name);
                    XposedBridge.log("aplm-dl/mimem: " + name + " 按方法名挂 " + n + " 个");
                } catch (Throwable t2) {
                    XposedBridge.log("aplm-dl/mimem: " + name + " 挂失败 " + t2);
                }
            }
        }
    }

    /** 方法名唯一但签名未知时，按名字挂所有同名重载。 */
    private static int hookAllByName(Class<?> cls, String methodName) {
        int count = 0;
        for (java.lang.reflect.Method m : cls.getDeclaredMethods()) {
            if (!m.getName().equals(methodName)) continue;
            try {
                XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING);
                count++;
            } catch (Throwable ignored) { }
        }
        return count;
    }
}
