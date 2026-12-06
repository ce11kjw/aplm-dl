package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.L;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 抓取 TikTok 下载视频时请求的 CDN 地址。
 *
 * ===== 为什么需要它 =====
 * 实测发现：TikTok 点下载时，请求的是 **0068c003**（服务端无水印版），
 * 但落盘的文件**有水印** —— 说明水印是下载后**本地合成**再写盘的。
 *
 * \u21d2 \u6240\u4ee5\u53ea\u8981\uff1a
 *   \u2460 \u5728\u4e0b\u8f7d\u65f6\u8bb0\u4e0b\u8fd9\u4e2a\u5e72\u51c0 URL
 *   \u2461 \u5728\u6700\u540e\u5199\u76d8\u65f6\u7528\u5b83\u91cd\u65b0\u4e0b\u4e00\u4efd\u65e0\u6c34\u5370\u7684\u8986\u76d6\u6389
 *
 * \u8fd9\u6837 TikTok \u7684\u5168\u90e8\u6d41\u7a0b\uff08\u8fdb\u5ea6/\u547d\u540d/\u5165\u5e93/\u901a\u77e5\uff09\u4e00\u6a21\u4e00\u6837\uff0c\u53ea\u6700\u540e\u4e00\u6b65\u6362\u4e86\u5185\u5bb9\u3002
 */
public final class NetCapture {

    private static final String TAG = "net";

    /** \u6700\u8fd1\u4e00\u6761\u5f69\u89c6\u9891 CDN \u5730\u5740\uff08\u4f18\u5148 c003 = \u65e0\u6c34\u5370\uff09\u3002 */
    private static volatile String lastVideoUrl;
    private static volatile long lastAt;

    /**
     * ★★★ 下载期间边刷视频的关键：
     * 记录「每条彩视频 URL」的快照序列，
     * 供下载任务在**开始那一刻**绑定，而不是写完再去问「现在是哪个」。
     */
    public static final class Snap {
        public final String url;
        public final long at;
        Snap(String u, long t) { url = u; at = t; }
        @Override public String toString() { return at + " " + shortUrl(url); }
    }

    private static final java.util.List<Snap> HISTORY =
            java.util.Collections.synchronizedList(new java.util.ArrayList<Snap>());
    private static final int HIST_MAX = 30;

    /** \u6293\u5230\u7684\u5bf9\u8c61\u6570\u3002 */
    public static volatile int captured;

    private NetCapture() {}

    public static void install(ClassLoader cl) {
        try {
            XposedBridge.hookAllConstructors(java.net.URL.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        String u = String.valueOf(p.thisObject);
                        record(u);
                    } catch (Throwable ignored) { }
                }
            });
            // okhttp \u8def\u5f84\uff08\u90e8\u5206\u7248\u672c\u8d70\u8fd9\u91cc\uff09
            try {
                Class<?> rb = com.aplm123.dl2.core.L.class.getClassLoader()
                        .loadClass("okhttp3.Request$Builder");
                XposedBridge.hookAllMethods(rb, "url", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (p.args != null && p.args.length > 0 && p.args[0] != null) {
                            record(String.valueOf(p.args[0]));
                        }
                    }
                });
            } catch (Throwable ignored) { }
            L.i(TAG, "URL \u6355\u83b7\u5df2\u5b89\u88c5");
        } catch (Throwable t) {
            L.e(TAG, "install failed", t);
        }
    }

    private static void record(String u) {
        if (u == null || !u.contains("tiktokcdn")) return;
        if (!u.contains("/video/tos/")) return;
        // \u53ea\u8981\u771f\u6b63\u7684\u89c6\u9891\uff08\u6392\u9664\u97f3\u9891 .mp3 / \u56fe\u7247\uff09
        if (u.contains(".mp3") || u.contains(".jpeg") || u.contains(".webp")) return;

        boolean clean = u.contains("c003");
        String prev = lastVideoUrl;
        // \u5df2\u6709 c003 \u5c31\u4e0d\u88ab c001/c002 \u8986\u76d6
        if (prev != null && prev.contains("c003") && !clean) return;
        lastVideoUrl = u;
        lastAt = System.currentTimeMillis();
        synchronized (HISTORY) {
            HISTORY.add(new Snap(u, lastAt));
            while (HISTORY.size() > HIST_MAX) HISTORY.remove(0);
        }
        captured++;
        if (captured <= 5 || captured % 10 == 0) {
            L.i(TAG, "capture#" + captured + (clean ? " [C003]" : "") + " " + shortUrl(u));
        }
    }

    /** \u53d6\u6700\u8fd1\u6355\u83b7\u7684\u5e72\u51c0\u5730\u5740\uff08\u592a\u65e7\u5c31\u4e0d\u7b97\uff09\u3002 */
    public static String recentVideoUrl(long maxAgeMs) {
        String u = lastVideoUrl;
        if (u == null) return null;
        if (System.currentTimeMillis() - lastAt > maxAgeMs) return null;
        return u;
    }

    /** 取最近 N 毫秒内的快照列表（新→旧）。 */
    public static java.util.List<Snap> recentSnaps(long maxAgeMs) {
        java.util.List<Snap> out = new java.util.ArrayList<Snap>();
        long now = System.currentTimeMillis();
        synchronized (HISTORY) {
            for (int i = HISTORY.size() - 1; i >= 0; i--) {
                Snap s2 = HISTORY.get(i);
                if (now - s2.at > maxAgeMs) break;
                out.add(s2);
            }
        }
        return out;
    }

    public static String stats() {
        return "\u6355\u83b7 " + captured + " \u6761 | \u5f53\u524d " + (lastVideoUrl == null ? "-" : shortUrl(lastVideoUrl));
    }

    static String shortUrl(String u) {
        int i = u.indexOf("tos-");
        if (i < 0) return u.substring(0, Math.min(80, u.length()));
        return u.substring(0, Math.min(u.length(), i + 30)) + "...";
    }
}
