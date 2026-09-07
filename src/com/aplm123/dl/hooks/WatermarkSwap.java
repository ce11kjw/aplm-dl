package com.aplm123.dl.hooks;

import android.content.Context;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 方案 A：只偷换地址，其余全交还给原生流程。
 *
 * 用户诉求：保留原生「选择照片」与全部交互，只把带水印的下载换成无水印。
 * 接线点选 okhttp3.Request$Builder.url(String) —— 在它构造请求的那一刻把
 * URL 换成我们缓存里的干净地址，进度、写盘、入库、命名都还是 TikTok 自己的。
 *
 * 匹配按 CDN 对象键：砍掉 ?query 与 ~模板段，只留 /tos-cn-i-xxx/对象id。
 * 带水印与无水印一般只差模板段，砍掉后相等 → 命中即换。
 * 换不上就原样放行，绝不改坏请求。
 *
 * 开关是独立标记文件 aplm_swap（与探测模式分开），便于单独回退。
 */
public final class WatermarkSwap {

    private static final String TAG = "aplm-dl/swap";
    private static final String SWAP_FILE = "aplm_swap";

    public static volatile boolean enabled;
    public static volatile int swaps;
    public static volatile int seen;
    public static volatile String lastSwap = "-";
    public static volatile String lastMiss = "-";
    public static volatile String hookState = "未安装";

    /** 干净地址表：对象键 → 完整地址。跟着当前作品重建。 */
    private static final Map<String, String> CLEAN = new HashMap<>();
    private static WeakReference<Object> cleanOwner;

    private WatermarkSwap() {}

    /** 由 MainHook 存下，onResume 时才有 Context 可装钩。 */
    public static volatile ClassLoader loader;
    private static volatile boolean installed;

    /**
     * 首次 onResume 调用。**钩子始终挂上**（要拿"下载走不走 Java 网络栈"这个事实），
     * 标记文件只决定要不要真的替换地址。
     */
    public static void installOnce(Context ctx) {
        if (installed || loader == null || ctx == null) return;
        installed = true;
        try {
            enabled = new java.io.File(ctx.getApplicationContext().getFilesDir(),
                    SWAP_FILE).exists();
        } catch (Throwable t) {
            enabled = false;
        }
        StringBuilder st = new StringBuilder();
        st.append(enabled ? "开关开; " : "开关关（只观测不替换）; ");
        // 主接线点：OkHttp 请求构造。TikTok 若把 okhttp 重打包，这里会失败并如实记进日志。
        st.append(hookOne(loader, "okhttp3.Request$Builder", "url", String.class));
        st.append(" / ");
        st.append(hookOne(loader, "okhttp3.Request$Builder", "url", "okhttp3.HttpUrl"));
        hookState = st.toString();
        XposedBridge.log(TAG + ": " + hookState);
    }

    private static String hookOne(ClassLoader cl, String cls, String method, Object... params) {
        try {
            Object[] sig = new Object[params.length + 1];
            for (int i = 0; i < params.length; i++) {
                sig[i] = (params[i] instanceof String)
                        ? XposedHelpers.findClass((String) params[i], cl)
                        : params[i];
            }
            sig[sig.length - 1] = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try { onUrl(p); } catch (Throwable ignored) { }
                }
            };
            XposedHelpers.findAndHookMethod(cls, cl, method, sig);
            return cls + "#" + method + " 已挂";
        } catch (Throwable t) {
            return cls + "#" + method + " 挂失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    private static void onUrl(XC_MethodHook.MethodHookParam p) {
        // 只有 String 重载能就地改参数；HttpUrl 重载只用于观测
        Object arg = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (!(arg instanceof String)) return;
        String url = (String) arg;
        if (!isMedia(url)) return;
        seen++;
        rebuildIfNeeded();
        String key = objKey(url);
        String clean = key == null ? null : CLEAN.get(key);
        if (!enabled) {
            if (clean != null && !clean.equals(url)) {
                lastSwap = "（开关关，本可替换）" + key;
            }
            return;
        }
        if (clean != null && !clean.equals(url)) {
            p.args[0] = clean;
            swaps++;
            lastSwap = key + "\n    原 " + cut(url) + "\n    换 " + cut(clean);
            XposedBridge.log(TAG + ": swapped " + cut(url) + " -> " + cut(clean));
        } else if (clean == null) {
            lastMiss = key == null ? "(取不到键) " + cut(url)
                    : key + " 不在干净表(" + CLEAN.size() + " 项) " + cut(url);
        }
    }

    private static boolean isMedia(String u) {
        return u.contains("tos-cn-") || u.contains("tiktokcdn") || u.contains("aweme");
    }

    /** 对象键：host 之后、遇到 ? 或 ~ 之前那一段。 */
    private static String objKey(String url) {
        try {
            int s = url.indexOf("//");
            if (s < 0) return null;
            int p = url.indexOf('/', s + 2);
            if (p < 0) return null;
            int q = url.indexOf('?', p);
            int t = url.indexOf('~', p);
            int end = url.length();
            if (q >= 0) end = Math.min(end, q);
            if (t >= 0) end = Math.min(end, t);
            String k = url.substring(p, end);
            return k.length() > 8 ? k : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String cut(String s) {
        return s == null ? "-" : (s.length() > 110 ? s.substring(0, 110) + "…" : s);
    }

    /** 当前作品变了才重建干净地址表。 */
    private static synchronized void rebuildIfNeeded() {
        Object cur = AwemeHook.currentForSwap();
        if (cur == null) return;
        if (cleanOwner != null && cleanOwner.get() == cur) return;
        cleanOwner = new WeakReference<>(cur);
        CLEAN.clear();
        try {
            List<AwemeModel.Item> items = AwemeModel.images(cur);
            for (AwemeModel.Item it : items) {
                String k = objKey(it.image);
                if (k != null) CLEAN.put(k, it.image);
            }
            String v = AwemeModel.videoUrl(cur, false);
            String vk = objKey(v);
            if (v != null && vk != null) CLEAN.put(vk, v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": rebuild failed " + t);
        }
    }

    public static Map<String, String> rows() {
        Map<String, String> r = new java.util.LinkedHashMap<>();
        r.put("接线状态", hookState);
        r.put("媒体请求", seen + " 次");
        r.put("已替换", swaps + " 次");
        r.put("干净表", CLEAN.size() + " 项");
        r.put("最近替换", lastSwap);
        r.put("最近未命中", lastMiss);
        return r;
    }
}
