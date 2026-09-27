package com.aplm123.dl.hooks;

import android.util.Log;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * NativeWmSwitch —— 强制打开 TikTok **自带的**无水印下载开关。
 *
 * ===== 反编译依据（47.0.15，smali_classes33）=====
 *
 *   ShareExtServiceImpl:4651
 *     invoke-static {}, LX/08Hy;->LIZ()Z          // ★ AB 开关
 *     move-result v0
 *     if-eqz v0, :cond_1                           // 开关为 false → 整段跳过
 *
 *     invoke-virtual {v4}, Aweme;->getVideo()
 *     invoke-virtual {v0}, Video;->getDownloadNoWatermarkAddr()
 *     move-result-object v0
 *     if-nez v0, :cond_1                           // 地址为空 → 也跳过
 *
 *   :cond_0
 *     const-string v2, "save"
 *     const-string v0, "long_press"                // ← 原生"下载"按钮的入口
 *
 *   LX/08Hy.smali:
 *     public static LIZ()Z
 *       sget-object v0, LX/08Hy;->LIZIZ:LX/0BKF;
 *       invoke-interface {v0}, LX/0BKF;->getValue()Ljava/lang/Object;
 *       ... booleanValue()Z
 *
 * ===== 结论 =====
 * **TikTok 原生下载本来就会用 downloadNoWatermarkAddr 下无水印版**，
 * 只是这条分支被 AB 开关 LX/08Hy.LIZ() 罩着。开关为 false 时就退回
 * 带水印的 downloadAddr —— 这正是"原生下载有水印"的直接原因。
 *
 * 所以最干净的修法不是我们去覆写文件（那是治标），而是**让宿主的
 * 无水印分支生效**。这与 v1.57「下载全交还原主、我们只做兜底」的
 * 设计意图完全一致。
 *
 * 兜底：开关 hook 失败（类名随版本变化）不影响任何功能 ——
 * 覆写链路仍在，只是回到原状。
 */
public final class NativeWmSwitch {

    private static final String TAG = "aplm-dl/nativewm";

    /**
     * 开关类的候选名。TikTok 每次发版会重排混淆名，所以多备几个，
     * 逐个试；任何一个挂上就够。
     *
     * 注意：只 hook **静态无参** 的 LIZ()Z，签名不符会自动跳过，
     * 绝不会误伤同名方法。
     */
    private static final String[] SWITCH_CLASSES = {
        "X.08Hy",
    };

    public static volatile String state = "未尝试";
    public static volatile int installed;

    private NativeWmSwitch() {}

    /** 由 MainHook 调用。任何异常都吞掉 —— 这只是优化，不是必需路径。 */
    public static void install(ClassLoader cl) {
        if (cl == null) return;
        StringBuilder st = new StringBuilder();
        for (String name : SWITCH_CLASSES) {
            String r = tryHook(cl, name);
            st.append(r).append("; ");
            if (installed > 0) break;
        }
        state = st.toString().trim();
        XposedBridge.log(TAG + ": " + state);
    }

    private static String tryHook(ClassLoader cl, String name) {
        try {
            Class<?> c = XposedHelpers.findClass(name, cl);
            // 只认「静态 + 无参 + 返回 boolean」的 LIZ —— 签名是天然的过滤器，
            // 混淆名变了也不会误 hook 到别的同名方法。
            java.lang.reflect.Method m = null;
            try {
                m = c.getDeclaredMethod("LIZ");
            } catch (Throwable ignored) { }
            if (m == null) return name + " 无 LIZ()";
            if (m.getReturnType() != boolean.class) return name + " LIZ 非 boolean";
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) return name + " LIZ 非静态";

            m.setAccessible(true);
            final java.lang.reflect.Method target = m;
            XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    // 强制返回 true：启用宿主自己的 downloadNoWatermarkAddr 分支
                    return Boolean.TRUE;
                }
            });
            installed++;
            return name + "#LIZ → 强制 true";
        } catch (Throwable t) {
            return name + " 挂失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /** 诊断用。 */
    public static String status() {
        return (installed > 0 ? "已强制开(" + installed + ")" : "未挂上") + " | " + state;
    }
}
