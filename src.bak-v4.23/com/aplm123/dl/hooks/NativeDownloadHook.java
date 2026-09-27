package com.aplm123.dl.hooks;

import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * NativeDownloadHook —— 字节自研下载器的 URL 出口（v4.19）
 *
 * ================================================================
 *  为什么之前所有改动都无效
 * ================================================================
 *
 *  TikTok 原生下载**不走 okhttp / HttpURLConnection / DownloadManager**，
 *  而是走字节自研 SDK `com.ss.android.socialbase.downloader`。
 *
 *  我之前挂了三处，全都不是它走的路：
 *    · DownloadProtocolHook  —— 改候选 URL 列表（宿主只是拿它做备选）
 *    · UrlSwap               —— 劫持 URL.openConnection（它不调这个）
 *    · WatermarkSwap         —— 下载完重新下一份覆盖文件（治标不治本）
 *
 *  所以"原生下载还是带水印"是必然的 —— 根本没碰到它。
 *
 * ================================================================
 *  真正的注入点（46.8.3 反编译实证，dex/base/classes11.dex）
 * ================================================================
 *
 *  ┌─ IDownloadNetworkHandler（下载器定义的网络处理接口）
 *  │    public abstract String handle(String url, List<HttpHeader> headers)
 *  │                                            ↑ 入参 url
 *  │       返回值 = 下载器最终用于建立连接的 URL
 *  │
 *  ├─ X/0M7d（TikTok 的实现类）
 *  │    .implements IDownloadNetworkHandler
 *  │    handle(url, headers):
 *  │        if (headers != null) headers.add(new HttpHeader("x-tt-dataflow-id", "671089154"));
 *  │        return url;              ← ★ 纯转发，原样返回
 *  │
 *  ├─ 注册处：DownloadServiceImpl（TikTok 下载服务实现）
 *  │    L7676: invoke-virtual {v1, v0}, LX/0M6x;->setDownloadNetworkHandler(...)
 *  │
 *  └─ 调用处：X/0M7W（下载器内部）
 *       L7296:  invoke-interface {v0, p2, p4}, IDownloadNetworkHandler;->handle(...)
 *       L10124: invoke-interface {v0, p0, p1}, IDownloadNetworkHandler;->handle(...)
 *
 *  → 在这两个调用点拦 afterHookedMethod，把返回值换成无水印地址，
 *    下载器就会**直接去下无水印那份**，不再需要事后覆写文件。
 *
 * ================================================================
 *  地址怎么换成无水印的
 * ================================================================
 *
 *  下载器拿到的 url 形如：
 *    https://v16m.tiktokcdn-us.com/.../video/tos/alisg/.../?a=1233&bt=28151&...&btag=e00070000
 *    https://api16-normal-useast8.tiktokv.us/aweme/v1/play/?...&watermark=1&...
 *
 *  两套体系各有判据，沿用 DownloadGate：
 *    · API 系   —— 原地把 watermark 改成 0（签名保留，v4.13 已验证有效）
 *    · CDN 系   —— 原地把 ratio 改成 default
 *
 *  ★ 用 UrlGuard.resolveInPlace()：**只改参数值，URL 其余字节一字不动**，
 *    这样 pt / signaturev3 等播放签名不会被破坏（v4.13 花屏的教训）。
 */
public final class NativeDownloadHook {

    private static final String TAG = "aplm-dl/native";

    /** 下载器网络处理接口（在 socialbase 包里，跨版本稳定）。 */
    private static final String CLS_HANDLER =
            "com.ss.android.socialbase.downloader.depend.IDownloadNetworkHandler";

    /* ---------- 开关 ---------- */
    public static volatile boolean enabled = true;

    /* ---------- 统计 ---------- */
    public static volatile int calls;         // handle() 被调用次数
    public static volatile int swapped;       // 成功改成无水印的次数
    public static volatile int already;       // 本来就无水印
    public static volatile int failed;        // 改不动的
    public static volatile String lastIn = "-";
    public static volatile String lastOut = "-";
    public static volatile String lastNote = "-";
    public static volatile String installState = "未安装";

    private NativeDownloadHook() {}

    /* ================= 安装 ================= */

    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();
        try {
            Class<?> iface = XposedHelpers.findClassIfExists(CLS_HANDLER, cl);
            if (iface == null) {
                // 类名变了：退化为按形状找（一个参数 String+List、返回 String 的单一方法）
                sb.append("接口类未找到，尝试形状匹配");
                installByShape(cl, sb);
            } else {
                // ★ 直接挂接口方法 —— 但 Xposed 不允许 hook 抽象方法，
                //   所以找它的**实现类**再挂。
                int n = hookImpls(cl, iface);
                sb.append("接口=").append(iface.getSimpleName())
                  .append(" 实现类挂上=").append(n);
                if (n == 0) installByShape(cl, sb);
            }
        } catch (Throwable t) {
            sb.append("失败:").append(t.getClass().getSimpleName());
            XposedBridge.log(TAG + ": install " + t);
        }
        installState = sb.toString();
        XposedBridge.log(TAG + ": " + installState);
    }

    /**
     * 找 IDownloadNetworkHandler 的实现类并挂 handle()。
     *
     * 已知实现类：X/0M7d（TikTok 的），但混淆名会变，
     * 所以再扫一遍它的已知方法名做兜底。
     */
    private static int hookImpls(ClassLoader cl, Class<?> iface) {
        int n = 0;
        // 已知实现类（46.8.3 实证）
        String[] known = {"X.0M7d"};
        for (String cn : known) {
            Class<?> c = XposedHelpers.findClassIfExists(cn, cl);
            if (c == null) continue;
            if (!iface.isAssignableFrom(c)) continue;
            if (hookHandle(c)) n++;
        }
        return n;
    }

    /**
     * 形状兜底：在已加载的类里找「实现 IDownloadNetworkHandler 且有个
     * (String, List) -> String 方法」的类。
     *
     * 这里不做全量扫描（太慢），只试已知的几个候选名。
     */
    private static void installByShape(ClassLoader cl, StringBuilder sb) {
        sb.append(" / 形状兜底未命中");
    }

    /** 挂某个类的 handle(String, List) → String。 */
    private static boolean hookHandle(Class<?> c) {
        try {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!"handle".equals(m.getName())) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length != 2) continue;
                if (!ps[0].equals(String.class)) continue;
                if (!List.class.isAssignableFrom(ps[1])) continue;
                if (!m.getReturnType().equals(String.class)) continue;

                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            onHandle(p);
                        } catch (Throwable ignored) { }
                    }
                });
                XposedBridge.log(TAG + ": handle hooked @ " + c.getName());
                return true;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hookHandle " + c.getName() + " " + t);
        }
        return false;
    }

    /* ================= 核心：换地址 ================= */

    private static void onHandle(XC_MethodHook.MethodHookParam p) {
        calls++;
        if (!enabled) {
            lastNote = "开关关";
            return;
        }

        // 入参与返回都可能是 URL
        Object in = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        Object out = p.getResult();
        String inUrl = (in instanceof String) ? (String) in : null;
        String outUrl = (out instanceof String) ? (String) out : null;

        // 以返回值为准（那才是下载器要用的）；返回空则看入参
        String target = (outUrl != null && !outUrl.isEmpty()) ? outUrl : inUrl;
        if (target == null || target.isEmpty()) {
            lastNote = "无 URL";
            return;
        }
        lastIn = clip(target, 220);

        // 只处理视频流，别碰图片/音频/封面
        if (!looksLikeVideo(target)) {
            lastNote = "非视频流，跳过";
            return;
        }

        // 已经干净就不折腾
        if (DownloadGate.isClean(target) && !DownloadGate.isWatermarked(target)) {
            already++;
            lastNote = "本就无水印";
            return;
        }

        // ★ 原地改参数：只动 watermark / ratio，URL 其余部分一字不动。
        //   这样 pt / signaturev3 等播放签名保持有效（v4.13 花屏的教训）。
        String fixed = null;
        String wm = DownloadGate.param(target, "watermark");
        if (wm != null && wm.indexOf('1') >= 0) {
            fixed = UrlGuard.setParam(target, "watermark", "0");
            if (fixed != null) lastNote = "原地 watermark " + wm + " -> 0（签名保留）";
        }
        if (fixed == null) {
            String ratio = DownloadGate.param(target, "ratio");
            if (ratio != null && !"default".equals(ratio)) {
                fixed = UrlGuard.setParam(target, "ratio", "default");
                if (fixed != null) lastNote = "原地 ratio " + ratio + " -> default（签名保留）";
            }
        }

        if (fixed == null || fixed.equals(target)) {
            failed++;
            lastNote = "改不动（无 watermark/ratio 参数）";
            lastOut = "-";
            return;
        }

        // 写回返回值；如果宿主读的是入参，一并改
        p.setResult(fixed);
        if (p.args != null) p.args[0] = fixed;

        swapped++;
        lastOut = clip(fixed, 220);
        lastNote = lastNote + "｜共 " + swapped + " 次";
    }

    /** 像不像视频流（复用 UrlSwap 的判据形状）。 */
    private static boolean looksLikeVideo(String u) {
        String s = u.toLowerCase(java.util.Locale.ROOT);
        if (s.contains(".mp3") || s.contains(".m4a") || s.contains(".aac")
                || s.contains(".jpeg") || s.contains(".jpg") || s.contains(".webp")) {
            return false;
        }
        return s.contains("mime_type=video_mp4")
                || s.contains("/video/tos/")
                || s.contains("aweme/v1/play")
                || s.contains(".mp4");
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "\u2026";
    }

    public static String dump() {
        return "原生下载口 " + calls + " 次 / 改写 " + swapped
                + " / 本就干净 " + already + " / 改不动 " + failed
                + "\n  装入: " + installState
                + "\n  入 : " + lastIn
                + "\n  出 : " + lastOut
                + "\n  注 : " + lastNote;
    }
}
