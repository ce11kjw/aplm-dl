package com.aplm123.dl.hooks;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * NetProbe —— 只做“记录事实”，不做任何修改。
 *
 * 目的：找到 TikTok 原生下载流程里“真正发出请求”的那一刻，
 *      为后续在最后一步把 URL 换成无水印地址提供依据。
 *
 * 设计约束：
 *   1. 不改变任何返回值，不拦截、不替换、不抛异常。
 *   2. 只记录与“下载/保存”相关的请求，避免百万级噪音。
 *   3. 单条记录上限 60 条，防止日志被刷爆。
 *   4. 任何钩子挂载失败都只记一行，绝不影响宿主启动。
 */
public final class NetProbe {

    private static final String TAG = "aplm-dl/netprobe";

    /** 判定“像下载”的关键词。命中其一才记录。 */
    private static final String[] DL_HINTS = {
            "download", "aweme/v1/play", "/video/tos/",
            "mime_type=video", "watermark",
            ".mp4", "video/tos", "tos-alisg", "tos-useast",
            "ratio=", "v26-web", "aweme/v1/play/"
    };

    /** 独立计数，避免与 Diag 既有字段冲突。 */
    public static volatile int probeRequests;
    public static volatile String probeLastUrl = "-";
    public static volatile String probeLastStack = "-";
    public static volatile String probeInstall = "-";
    public static final List<String> probeLog =
            Collections.synchronizedList(new ArrayList<String>());

    private static final int MAX_LOG = 200;

    private NetProbe() {}

    /** 供 Hook 安装流程调用。所有失败都被吞掉并记录。 */
    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();
        sb.append(installUrlConnection()).append(" / ");
        sb.append(installHttpConnection()).append(" / ");
        sb.append(installOkhttp(cl)).append(" / ");
        sb.append(installDownloadManager());
        probeInstall = sb.toString();
        XposedBridge.log(TAG + ": " + probeInstall);
    }

    /** URL#openConnection —— HttpURLConnection 的唯一入口。 */
    private static String installUrlConnection() {
        try {
            XposedBridge.hookAllMethods(URL.class, "openConnection", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        URL u = (URL) p.thisObject;
                        if (u != null) note("URL#openConnection", u.toString());
                    } catch (Throwable ignored) {}
                }
            });
            return "URL#openConnection=已挂";
        } catch (Throwable t) {
            return "URL#openConnection=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /** HttpURLConnection#connect —— 真正发请求的点。 */
    private static String installHttpConnection() {
        try {
            XposedBridge.hookAllMethods(HttpURLConnection.class, "connect", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        HttpURLConnection c = (HttpURLConnection) p.thisObject;
                        if (c != null) note("HttpURLConnection#connect", String.valueOf(c.getURL()));
                    } catch (Throwable ignored) {}
                }
            });
            return "HttpURLConnection#connect=已挂";
        } catch (Throwable t) {
            return "HttpURLConnection#connect=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /**
     * okhttp3 —— TikTok 可能重打包过，类名未必是 okhttp3.Request$Builder。
     * 这里按候选类名逐个尝试，只挂 url()，挂到就停。
     */
    private static String installOkhttp(ClassLoader cl) {
        String[] candidates = {
                "okhttp3.Request$Builder",
                "okhttp3.Request",
                "com.bytedance.retrofit2.OkHttpCall",
        };
        StringBuilder hit = new StringBuilder();
        for (final String cn : candidates) {
            try {
                Class<?> c = Class.forName(cn, false, cl);
                XposedBridge.hookAllMethods(c, "url", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            Object a0 = (p.args != null && p.args.length > 0) ? p.args[0] : null;
                            note("okhttp " + cn + "#url", a0 == null ? "null" : describe(a0));
                        } catch (Throwable ignored) {}
                    }
                });
                hit.append(cn).append("=已挂;");
            } catch (Throwable t) {
                hit.append(cn).append("=无;");
            }
        }
        return hit.length() == 0 ? "okhttp=无候选" : hit.toString();
    }

    /** DownloadManager —— 若宿主走系统下载器，这里是入口。 */
    private static String installDownloadManager() {
        try {
            Class<?> dm = Class.forName("android.app.DownloadManager");
            XposedBridge.hookAllMethods(dm, "enqueue", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Object req = (p.args != null && p.args.length > 0) ? p.args[0] : null;
                        note("DownloadManager#enqueue", describe(req));
                    } catch (Throwable ignored) {}
                }
            });
            return "DownloadManager#enqueue=已挂";
        } catch (Throwable t) {
            return "DownloadManager#enqueue=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /** okhttp 的 url() 参数可能是 String 或 HttpUrl 对象。 */
    private static String describe(Object o) {
        if (o == null) return "null";
        if (o instanceof CharSequence) return o.toString();
        try {
            return String.valueOf(o);
        } catch (Throwable t) {
            return o.getClass().getName();
        }
    }

    /** 只记录“像下载”的请求，并附带精简调用栈。 */
    private static void note(String where, String url) {
        if (url == null || url.isEmpty()) return;
        String lower = url.toLowerCase();
        boolean hit = false;
        for (String h : DL_HINTS) {
            if (lower.contains(h)) { hit = true; break; }
        }
        if (!hit) return;

        probeRequests++;
        probeLastUrl = clip(url, 1600);
        probeLastStack = stack(where);

        if (probeLog.size() < MAX_LOG) {
            probeLog.add(stamp() + " " + probeLastStack + "\n    → " + url);
        }
    }

    /** 取“宿主相关”的调用帧，过滤掉系统与模块自身，最多 8 层。 */
    private static String stack(String where) {
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            List<String> keep = new ArrayList<String>();
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn == null) continue;
                if (cn.startsWith("java.") || cn.startsWith("javax.")) continue;
                if (cn.startsWith("com.aplm123.dl")) continue;
                if (cn.startsWith("de.robv.android.xposed")) continue;
                if (cn.startsWith("android.os.") || cn.startsWith("android.app.")) continue;
                if (cn.startsWith("com.android.")) continue;
                keep.add(simple(cn) + "#" + e.getMethodName() + ":" + e.getLineNumber());
                if (keep.size() >= 8) break;
            }
            String body = keep.isEmpty() ? "(无宿主帧)" : join(keep);
            return where + " ← " + body;
        } catch (Throwable t) {
            return where + " ← (栈不可用)";
        }
    }

    private static String simple(String cn) {
        int i = cn.lastIndexOf('.');
        return i < 0 ? cn : cn.substring(i + 1);
    }

    private static String join(List<String> a) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.size(); i++) {
            if (i > 0) b.append(" ← ");
            b.append(a.get(i));
        }
        return b.toString();
    }

    private static String stamp() {
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
        return f.format(new java.util.Date());
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
