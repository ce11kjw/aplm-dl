package com.aplm123.dl.hooks;

import java.lang.reflect.Field;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * ImageWmSwap —— 让图集（照片）也下到无水印版。
 *
 * ===== 反编译依据（47.0.15，逐行核对；与 46.8.3 结构一致）=====
 *
 * com.ss.android.ugc.aweme.feed.model.PhotoModeImageUrlModel 的字段：
 *   displayImageNoWatermark : UrlModel   ← ★ 无水印版（服务端已下发）
 *   userWatermarkImage      : UrlModel   ← 用户水印版
 *   ownerWatermarkImage     : UrlModel   ← 作者水印版
 *   dynamicImage / thumbnail / ...
 *   （注意：这三个字段**都没有 setter**，且都是 public，可直接反射改写）
 *
 * 图集下载的地址选择逻辑在 LX/14XN.LIZIZ(Aweme, int, 14XJ, Z)：
 *   ① model = aweme.getPhotoModeImageInfo().getImageList().get(idx)
 *   ② if (开关) model.ownerWatermarkImage.getUrlList()   ← 作者水印
 *      else      model.userWatermarkImage.getUrlList()    ← 用户水印
 *
 *   ★ 关键：宿主**从不读取** displayImageNoWatermark —— 图集必然带水印。
 *     这就是「视频已无水印、图集仍带水印」的根本原因。
 *
 * ===== 做法 =====
 * 在 PhotoModeImageInfo 的 getter 返回时，**原地改写**每个
 * PhotoModeImageUrlModel 的两个带水印字段，让它们直接指向
 * displayImageNoWatermark。这样无论下游走哪条取址路径
 * （14XN / 14Y9 / 15Q9 …），拿到的都是无水印地址。
 *
 * 与视频侧 VideoAddrSwap 同一思路：**让宿主自己拿到干净地址**，
 * 而不是等它下完再覆写文件。改地址内容，不改 URL 参数 ——
 * 签名天然有效，不会花屏，也不会写坏文件。
 *
 * ===== 安全约束 =====
 *   1. displayImageNoWatermark 为 null 时**整条跳过**（服务端没给就维持原状）
 *   2. 只改 userWatermarkImage / ownerWatermarkImage 两个字段
 *   3. 全程 try/catch，异常不影响宿主
 *   4. 用「类名 + 字段名」双校验，混淆名变化时自动失配而非误伤
 *
 * ⚠️ 本类只此一个职责：改写图集模型的带水印字段。
 */
public final class ImageWmSwap {

    private static final String TAG = "aplm-dl/imgwm";

    /** 图集信息容器（未混淆）。 */
    private static final String INFO_CLASS =
            "com.ss.android.ugc.aweme.feed.model.PhotoModeImageInfo";
    /** 单张图模型（未混淆）。 */
    private static final String MODEL_CLASS =
            "com.ss.android.ugc.aweme.feed.model.PhotoModeImageUrlModel";

    /** 无水印字段。 */
    private static final String F_NO_WM = "displayImageNoWatermark";
    /** 两个带水印字段 —— 改写目标。 */
    private static final String[] F_WM = { "userWatermarkImage", "ownerWatermarkImage" };

    /** 要 hook 的 getter（都是返回 List 或单模型）。 */
    private static final String[] GETTERS = {
        "getImageList", "getPhotoModeImageList", "getImagePostCover"
    };

    // ───────────── 诊断 ─────────────
    public static volatile int calls;      // getter 被调用次数
    public static volatile int models;     // 见过的模型数
    public static volatile int swapped;    // 成功改写的字段数
    public static volatile int noNoWm;     // displayImageNoWatermark 为 null 的模型数
    public static volatile int errors;
    public static volatile String state = "未尝试";

    private ImageWmSwap() {}

    /** 由 MainHook 调用。 */
    public static void install(ClassLoader cl) {
        if (cl == null) return;
        try {
            Class<?> info = XposedHelpers.findClass(INFO_CLASS, cl);
            // 先确认模型类存在（不存在就直接放弃，别留半套 hook）
            XposedHelpers.findClass(MODEL_CLASS, cl);

            int hooked = 0;
            for (final String g : GETTERS) {
                try {
                    XposedBridge.hookAllMethods(info, g, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try { handle(p.getResult()); } catch (Throwable t) { errors++; }
                        }
                    });
                    hooked++;
                } catch (Throwable ignored) {
                    // 该 getter 在本版本不存在，跳过
                }
            }
            state = hooked == 0 ? "未找到可挂的 getter" : ("已挂 " + hooked + " 个 getter");
        } catch (Throwable t) {
            state = "安装失败(" + t.getClass().getSimpleName() + ")";
        }
        XposedBridge.log(TAG + ": " + state);
    }

    /** 处理 getter 返回值：可能是 List，也可能是单个模型。 */
    private static void handle(Object res) {
        calls++;
        if (res == null) return;
        if (res instanceof List) {
            List<?> list = (List<?>) res;
            for (Object o : list) rewrite(o);
        } else {
            rewrite(res);
        }
    }

    /** 改写单个 PhotoModeImageUrlModel 的带水印字段。 */
    private static void rewrite(Object model) {
        if (model == null) return;
        if (!MODEL_CLASS.equals(model.getClass().getName())) return;   // 只认这个类
        models++;
        try {
            Object noWm = XposedHelpers.getObjectField(model, F_NO_WM);
            if (noWm == null) { noNoWm++; return; }                    // 服务端没给，维持原状

            Field fNoWm = model.getClass().getField(F_NO_WM);
            for (String name : F_WM) {
                try {
                    Object cur = XposedHelpers.getObjectField(model, name);
                    if (cur == noWm) continue;                          // 已经是干净地址
                    // 用字段自身的声明类型写入，避免类型不符
                    XposedHelpers.setObjectField(model, name, noWm);
                    swapped++;
                } catch (Throwable t) { errors++; }
            }
        } catch (Throwable t) {
            errors++;
        }
    }

    /** 诊断用。 */
    public static String status() {
        return state + " | 调用 " + calls + " / 模型 " + models + " / 已改 " + swapped
                + " / 无干净源 " + noNoWm + " / 异常 " + errors;
    }
}
