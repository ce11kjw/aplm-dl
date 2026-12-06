package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 图集（照片）无水印 —— 移植自 v1 ImageWmSwap。
 *
 * ===== 反编译依据 =====
 *   PhotoModeImageUrlModel 字段：
 *     displayImageNoWatermark : UrlModel    ← 无水印（服务端已下发）
 *     userWatermarkImage      : UrlModel    ← 用户水印
 *     ownerWatermarkImage     : UrlModel    ← 作者水印
 *   宿主图集下载只读后两个，**从不读 displayImageNoWatermark**
 *   ⇒ 视频干净了图集仍带水印。
 *
 * 做法：PhotoModeImageInfo 的 getter 返回时，把两个带水印字段直接
 * 指向 displayImageNoWatermark，下游任何取址路径都拿到干净地址。
 *
 * 安全约束：displayImageNoWatermark 为 null 时整条跳过（维持原状）。
 */
public final class ImageWmSwap implements Feature {

    private static final String TAG = "imgwm";

    private static final String INFO_CLASS = "com.ss.android.ugc.aweme.feed.model.PhotoModeImageInfo";
    private static final String MODEL_CLASS = "com.ss.android.ugc.aweme.feed.model.PhotoModeImageUrlModel";

    private static final String F_NO_WM = "displayImageNoWatermark";
    private static final String[] F_WM = {"userWatermarkImage", "ownerWatermarkImage"};
    private static final String[] GETTERS = {"getImageList", "getPhotoModeImageList", "getImagePostCover"};

    public static volatile int calls, models, swapped, noNoWm, errors;

    private volatile static State state = State.IDLE;
    private volatile static String note = "未安装";

    @Override public String id() { return "image_wm_swap"; }
    @Override public String title() { return "图集无水印"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (cl == null) return false;
        try {
            Class<?> info = XposedHelpers.findClass(INFO_CLASS, cl);
            XposedHelpers.findClass(MODEL_CLASS, cl);   // 先确认模型存在，避免留半套 hook

            int hooked = 0;
            for (final String g : GETTERS) {
                try {
                    XposedBridge.hookAllMethods(info, g, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try { handle(p.getResult()); } catch (Throwable t) { errors++; }
                        }
                    });
                    hooked++;
                } catch (Throwable ignored) { }
            }
            if (hooked == 0) {
                state = State.NOT_FOUND;
                note = "未找到可挂的 getter";
                return false;
            }
            state = State.OK;
            note = "已挂 " + hooked + " 个图集 getter";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, "install", t);
            return false;
        }
    }

    /** 是否尝试提档（失败就是 403，可通过配置关闭）。 */
    public static volatile boolean upscale = false;

    /** 把 displayImageNoWatermark 的 urlList 里 q80 换成 q100。 */
    private static void upscale(Object urlModel) {
        try {
            Object ul = XposedHelpers.getObjectField(urlModel, "urlList");
            if (!(ul instanceof List)) return;
            List<?> old = (List<?>) ul;
            if (old.isEmpty()) return;
            List<String> neu = new java.util.ArrayList<String>(old.size());
            boolean changed = false;
            for (Object o : old) {
                if (o == null) continue;
                String src = String.valueOf(o);
                String dst = src.replace(":q80", ":q100");
                if (!dst.equals(src)) changed = true;
                neu.add(dst);
            }
            if (!changed) return;
            XposedHelpers.setObjectField(urlModel, "urlList", neu);
        } catch (Throwable ignored) { }
    }

    /** getter 返回值可能是 List，也可能是单个模型。 */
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

    private static void rewrite(Object model) {
        if (model == null) return;
        if (!MODEL_CLASS.equals(model.getClass().getName())) return;
        models++;
        try {
            if (models == 1) dumpModel(model);
            Object noWm = XposedHelpers.getObjectField(model, F_NO_WM);
            if (noWm == null) { noNoWm++; return; }
            // 试着把服务端模板参数提档：q80 -> q100（先只动质量，不动尺寸）
            if (upscale) upscale(noWm);
            for (String name : F_WM) {
                try {
                    Object cur = XposedHelpers.getObjectField(model, name);
                    if (cur == noWm) continue;
                    XposedHelpers.setObjectField(model, name, noWm);
                    swapped++;
                } catch (Throwable t) { errors++; }
            }
        } catch (Throwable t) {
            errors++;
        }
    }

    /** 首次遇到模型时，把所有 UrlModel 字段和 URL 打出来（找原图用）。 */
    private static void dumpModel(Object model) {
        try {
            for (java.lang.reflect.Field f : model.getClass().getFields()) {
                if (!f.getType().getName().endsWith("UrlModel")) continue;
                try {
                    Object v = f.get(model);
                    if (v == null) { L.i(TAG, "字段 " + f.getName() + " = null"); continue; }
                    Object ul = XposedHelpers.callMethod(v, "getUrlList");
                    String first = "空";
                    if (ul instanceof List && !((List<?>) ul).isEmpty()) {
                        first = String.valueOf(((List<?>) ul).get(0));
                    }
                    String tail = first;
                    int t = first.indexOf("~tplv");
                    if (t > 0) tail = first.substring(t);
                    else if (first.length() > 150) tail = "..." + first.substring(first.length() - 150);
                    L.i(TAG, "字段 " + f.getName() + " [" + first.length() + "] -> " + tail);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
    }

    public static String status() {
        return "调用 " + calls + " / 模型 " + models + " / 已改 " + swapped
                + " / 无干净源 " + noNoWm + " / 异常 " + errors;
    }
}
