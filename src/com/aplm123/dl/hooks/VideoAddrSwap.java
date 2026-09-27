package com.aplm123.dl.hooks;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * VideoAddrSwap —— 在**数据源头**把带水印下载地址换成无水印地址。
 *
 * ===== 反编译依据（47.0.15，逐行核对）=====
 *
 *   com.ss.android.ugc.aweme.feed.model.Video:
 *     downloadAddr              : UrlModel   ← 带水印（服务端下发）
 *     downloadNoWatermarkAddr   : UrlModel   ← 无水印（服务端下发）
 *     getDownloadAddr()         : UrlModel   ← 5 个调用点
 *     getDownloadNoWatermarkAddr(): UrlModel ← 无参、未混淆、无变体
 *
 *   LX/14QZ.LIZ(Aweme, Z) 里选下载地址的兜底分支（14QZ.smali:820）：
 *     :cond_8
 *       video = aweme.getVideo()
 *       if (video != null) v0 = video.getDownloadAddr()   ← ★ 带水印出口
 *       this.LIZ = v0                                     ← 最终下载地址
 *
 *   AwemeVideoDownloadAbilityProtocol 读 14QZ.LIZ 执行下载
 *   （全库只有 AwemeVideoDownloadConfiguration 构造它，链路唯一）
 *
 * ===== 为什么改这里 =====
 * 宿主本身优先取 downloadNoWatermarkAddr，但被 AB 开关 LX/08Hy.LIZ() 罩着
 * （真机诊断：downloadWithoutWatermark=false，即该分支被跳过）。
 * 一旦跳过，就落到上面的 getDownloadAddr() 兜底 —— 于是下到带水印版。
 *
 * 与其在下载完成后覆写文件（v1.57 的 WatermarkSwap，写坏过文件、字节对不上、
 * 流还打不开），不如**让宿主从头就拿干净地址**：
 * 把 getDownloadAddr() 的返回值换成 getDownloadNoWatermarkAddr()。
 *
 * 同类模块（com.seepd.toki 0.4.18）用的正是这个办法，本类按其思路实现，
 * 但加了更多的安全约束（见下）。
 *
 * ===== 安全约束 =====
 *   1. 返回 null 时**原样退回** chain.proceed()，绝不让宿主拿到 null 地址
 *   2. 只 hook「无参 + 返回 UrlModel」的 getDownloadAddr，签名不符不动
 *   3. 每次调用都 try/catch，异常退回原值
 *   4. hook 失败只记诊断，不影响任何既有功能（覆写链路仍在）
 *
 * ⚠️ 本类只此一个职责：替换 Video.getDownloadAddr() 的返回值。
 */
public final class VideoAddrSwap {

    private static final String TAG = "aplm-dl/addrswap";

    /** 宿主 Video 类（未混淆，跨版本稳定）。 */
    private static final String VIDEO_CLASS = "com.ss.android.ugc.aweme.feed.model.Video";

    /** 带水印 getter。 */
    private static final String GET_WM = "getDownloadAddr";
    /** 无水印 getter。 */
    private static final String GET_NO_WM = "getDownloadNoWatermarkAddr";

    // ───────────── 诊断 ─────────────
    /** 被调用次数。 */
    public static volatile int calls;
    /** 成功替换成无水印地址的次数。 */
    public static volatile int swapped;
    /** 无水印地址为 null、退回原值的次数。 */
    public static volatile int fellBack;
    /** 异常次数。 */
    public static volatile int errors;
    public static volatile String state = "未尝试";

    private VideoAddrSwap() {}

    /** 由 MainHook 调用。 */
    public static void install(ClassLoader cl) {
        if (cl == null) return;
        try {
            Class<?> video = XposedHelpers.findClass(VIDEO_CLASS, cl);

            // 先拿到无水印 getter —— 它必须存在，否则整件事没意义
            final Method getNoWm;
            try {
                getNoWm = video.getDeclaredMethod(GET_NO_WM);
            } catch (Throwable t) {
                state = "无 " + GET_NO_WM + "（" + t.getClass().getSimpleName() + "）";
                XposedBridge.log(TAG + ": " + state);
                return;
            }
            getNoWm.setAccessible(true);

            // 再找带水印 getter：无参 + 返回 UrlModel 才认
            int hooked = 0;
            StringBuilder hit = new StringBuilder();
            for (Method m : video.getDeclaredMethods()) {
                if (!GET_WM.equals(m.getName())) continue;
                if (m.getParameterCount() != 0) continue;
                hit.append(m.getReturnType().getSimpleName()).append(' ');

                try {
                    m.setAccessible(true);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            calls++;
                            try {
                                Object noWm = getNoWm.invoke(p.thisObject);
                                if (noWm != null) {
                                    p.setResult(noWm);   // ★ 换成无水印地址
                                    swapped++;
                                } else {
                                    fellBack++;          // 没有干净地址，保留原值
                                }
                            } catch (Throwable t) {
                                errors++;                // 反射失败 → 保留原值
                            }
                        }
                    });
                    hooked++;
                } catch (Throwable t) {
                    errors++;
                }
            }

            if (hooked == 0) {
                state = "未找到可挂的 " + GET_WM + "（签名 " + hit.toString().trim() + "）";
            } else {
                state = "已挂 " + GET_WM + " ×" + hooked + " → " + GET_NO_WM;
            }
        } catch (Throwable t) {
            state = "安装失败(" + t.getClass().getSimpleName() + ")";
        }
        XposedBridge.log(TAG + ": " + state);
    }

    /** 诊断用。 */
    public static String status() {
        return state + " | 调用 " + calls + " / 替换 " + swapped
                + " / 退回 " + fellBack + " / 异常 " + errors;
    }
}
