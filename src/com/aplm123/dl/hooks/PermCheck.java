package com.aplm123.dl.hooks;

import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 下载权限检测 —— 为"作者关闭下载时让原生按钮不消失"找**真字段**。
 *
 * 做法是把当前作品的对象树扫一遍（深度 2、上限 60 条），把所有名字里带
 * download / permission / allow / forbid / restrict / share / status 的字段
 * 连同取值列出来，再单独给一份"建议翻的字段"候选清单。
 * 之前吃过两次亏（playAddr 无水印、downloadNoWatermarkAddr 干净都是猜的），
 * 所以这里只报事实，不猜语义。
 */
public final class PermCheck {

    public static volatile String stamp = "未检测";
    private static final Map<String, String> ROWS = new LinkedHashMap<>();
    private static final List<String> CANDIDATES = new ArrayList<>();
    private static final String[] KEYWORDS = {
        "download", "permission", "allow", "forbid", "restrict", "share", "status", "watermark",
    };

    private PermCheck() {}

    /** 报告生成时同步扫一次（纯反射，无网络，上限 60 条，开销可忽略）。 */
    public static void syncNow(Object aweme) {
        if (aweme == null) return;
        try { scan(aweme); } catch (Throwable ignored) { }
    }

    public static Map<String, String> rows() { return ROWS; }
    public static List<String> candidates() { return CANDIDATES; }

    /** 后台线程扫描，完成后回主线程回调。 */
    public static void runAsync(final Object aweme, final Runnable done) {
        if (aweme == null) { stamp = "没有当前作品"; fire(done); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                try { scan(aweme); } catch (Throwable t) { stamp = "扫描异常 " + t; }
                fire(done);
            }
        }, "aplm-permcheck").start();
    }

    private static void fire(Runnable done) {
        if (done == null) return;
        new Handler(Looper.getMainLooper()).post(done);
    }

    private static void scan(Object aweme) {
        Map<String, String> rows = new LinkedHashMap<>();
        List<String> cand = new ArrayList<>();
        walk(aweme, "", rows, cand, 0, 1);
        // 视频地址三兄弟单独看：有没有、是不是同一个
        try {
            Object video = Refl0.field(aweme, "video");
            if (video != null) {
                rows.put("video.downloadAddr", Refl0.field(video, "downloadAddr") == null ? "null" : "有");
                rows.put("video.downloadNoWatermarkAddr",
                        Refl0.field(video, "downloadNoWatermarkAddr") == null ? "null" : "有");
                rows.put("video.playAddr", Refl0.field(video, "playAddr") == null ? "null" : "有");
                Object br = Refl0.field(video, "bitRate");
                rows.put("video.bitRate", br instanceof java.util.List
                        ? "List[" + ((java.util.List<?>) br).size() + "]" : String.valueOf(br));
            }
        } catch (Throwable ignored) { }
        synchronized (PermCheck.class) {
            ROWS.clear(); ROWS.putAll(rows);
            CANDIDATES.clear(); CANDIDATES.addAll(cand);
            stamp = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                    .format(new java.util.Date()) + " · " + rows.size() + " 项 · 候选 " + cand.size();
        }
    }

    private static void walk(Object o, String path, Map<String, String> rows,
                             List<String> cand, int depth, int budget) {
        if (o == null || depth > 2 || rows.size() > 60) return;
        Class<?> c = o.getClass();
        Field[] fs;
        try { fs = c.getDeclaredFields(); } catch (Throwable t) { return; }
        for (Field f : fs) {
            if (rows.size() > 60) return;
            int mod = f.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(mod) || java.lang.reflect.Modifier.isTransient(mod)) continue;
            String name = f.getName();
            Class<?> type = f.getType();
            String p = path.isEmpty() ? name : path + "." + name;
            boolean interesting = false;
            String low = name.toLowerCase(java.util.Locale.ROOT);
            for (String k : KEYWORDS) if (low.contains(k)) { interesting = true; break; }
            try {
                if (type == boolean.class || type == Boolean.class) {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (interesting) {
                        rows.put(p, String.valueOf(v));
                        if ("false".equalsIgnoreCase(String.valueOf(v))) cand.add(p + " (boolean=false)");
                    }
                } else if (type == int.class || type == Integer.class) {
                    if (!interesting) continue;
                    f.setAccessible(true);
                    rows.put(p, String.valueOf(f.get(o)));
                    cand.add(p + " (int=" + f.get(o) + ")");
                } else if (interesting && (type == String.class)) {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    rows.put(p, v == null ? "null" : cut(String.valueOf(v)));
                } else if (!type.isPrimitive() && v2(type) && depth < 2 && interesting) {
                    f.setAccessible(true);
                    walk(f.get(o), p, rows, cand, depth + 1, budget);
                }
            } catch (Throwable ignored) { }
        }
    }

    /** 只走进我们的模型包，避免把 Android 框架对象全走一遍。 */
    private static boolean v2(Class<?> t) {
        String n = t.getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.")
                || n.startsWith("com.zhiliaoapp.") || n.startsWith("X.")
                || n.startsWith("kk.") || n.length() <= 3;
    }

    private static String cut(String s) {
        return s.length() > 70 ? s.substring(0, 70) + "…" : s;
    }

    /** 极简反射取值，失败返回 null（不依赖 util.Refl 的严格语义）。 */
    private static final class Refl0 {
        static Object field(Object o, String... names) {
            if (o == null) return null;
            for (String n : names) {
                try {
                    Field f = o.getClass().getDeclaredField(n);
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v != null) return v;
                } catch (Throwable ignored) { }
            }
            return null;
        }
    }
}
