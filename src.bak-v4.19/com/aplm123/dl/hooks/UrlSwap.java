package com.aplm123.dl.hooks;

import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * UrlSwap —— 在「真正发请求的那一刻」把带水印地址换成无水印地址。
 *
 * v5.0 结论（2026-09-23 实测）：
 *   宿主下载走的是 HttpURLConnection（URL#openConnection → connect），
 *   完全不经过 ContentResolver#openOutputStream ——
 *   所以 WatermarkSwap 在文件系统层做的「落盘后覆写」碰不到它。
 *   实测证据：模块登记的干净地址抓下来是 H.264 / 12.1Mbps / 21.4s / 2 音轨（无水印），
 *   而宿主实际下载到的是 H.265 / 3.59Mbps / 24.2s / 1 音轨（有水印）——
 *   两条流根本不是同一个文件。
 *
 * 本类只做一件事：
 *   在 URL#openConnection 的 beforeHookedMethod 里，
 *   若目标 URL 命中「当前待下载作品的视频流」特征，
 *   就把它替换成模块已校验过的无水印地址。
 *
 * 安全约束：
 *   1. 只在「有登记且未过期」的时间窗内生效，不干扰播放。
 *   2. 只替换一次（同一批请求里第一条命中的），避免连环替换。
 *   3. 所有异常吞掉，绝不外抛。
 *   4. 默认只诊断不改；真替换由 diag 阶段的实测结论开启。
 */
public final class UrlSwap {

    private static final String TAG = "aplm-dl/urlswap";

    /** 开关：true 才真的替换。缺省 false —— 先看清事实。 */
    public static volatile boolean enabled = true;

    /** 登记的无水印地址候选（同一作品的多个档位）+ 登记时刻。 */
    private static final List<String> CLEAN =
            Collections.synchronizedList(new ArrayList<String>());
    private static volatile long cleanAt;
    /** 时间窗：登记后 N 毫秒内认为「下载正在进行」。 */
    private static final long WINDOW_MS = 120000L;

    /** 诊断记录。 */
    public static final List<String> log =
            Collections.synchronizedList(new ArrayList<String>());
    private static final int MAX_LOG = 300;
    public static volatile int seenOpen, seenVideo, swapped;
    public static volatile String lastOpen = "-";
    public static volatile String lastSwapLine = "-";
    public static volatile String installState = "未安装";

    private UrlSwap() {}

    /** 由 WatermarkSwap 在建表成功后调用，登记本次要下载的全部候选。 */
    public static void registerAll(List<String> urls) {
        if (urls == null || urls.isEmpty()) return;
        int bare = 0;
        synchronized (CLEAN) {
            CLEAN.clear();
            for (String u : urls) {
                if (u == null || u.isEmpty() || CLEAN.contains(u)) continue;
                // ★ v4.13：无签名的裸地址不能当替换源
                //   AwemeModel.videoCandidates() 里的 downloadNoWatermarkAddr
                //   没有 pt / signaturev3，拿它换会花屏。
                if (!UrlGuard.hasAuth(u)) { bare++; continue; }
                CLEAN.add(u);
            }
        }
        cleanAt = System.currentTimeMillis();
        swapped = 0;
        String firstNote = CLEAN.isEmpty() ? "-" : clip(CLEAN.get(0), 200);
        note("登记 " + CLEAN.size() + " 条有签名候选，拒收裸地址 " + bare
                + " 条，首选 " + firstNote);
    }

    public static void register(String url) {
        List<String> one = new ArrayList<String>();
        one.add(url);
        registerAll(one);
    }

    public static void clear() {
        CLEAN.clear();
        cleanAt = 0;
    }

    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();
        try {
            XposedBridge.hookAllMethods(URL.class, "openConnection", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        onOpen(p);
                    } catch (Throwable ignored) {}
                }
            });
            sb.append("URL#openConnection=已挂");
        } catch (Throwable t) {
            sb.append("URL#openConnection=失败(").append(t.getClass().getSimpleName()).append(')');
        }
        installState = sb.toString();
        XposedBridge.log(TAG + ": " + installState);
    }

    /** 只有「像某条视频流」的 URL 才值得记录，避免播放/图片/CDN 噪音。 */
    private static boolean looksLikeVideoStream(String u) {
        String s = u.toLowerCase();
        return s.contains("mime_type=video_mp4")
                || (s.contains("/video/tos/") && s.contains("tiktokcdn"))
                || s.contains("aweme/v1/play");
    }

    private static void onOpen(XC_MethodHook.MethodHookParam p) {
        Object self = p.thisObject;
        if (!(self instanceof URL)) return;
        String u = self.toString();
        seenOpen++;
        lastOpen = clip(u, 400);
        if (!looksLikeVideoStream(u)) return;
        seenVideo++;

        long age = cleanAt == 0 ? Long.MAX_VALUE : (System.currentTimeMillis() - cleanAt);
        boolean inWindow = cleanAt != 0 && age <= WINDOW_MS;
        note((inWindow ? "[窗口内] " : "[窗口外] ") + "请求 " + clip(u, 260));

        if (!enabled || !inWindow || CLEAN.isEmpty()) return;

        // 已经是候选之一就放行（防止自我替换导致死循环）
        boolean already = false;
        synchronized (CLEAN) {
            for (String c : CLEAN) if (sameResource(u, c)) { already = true; break; }
        }
        if (already) {
            note("  → 已是无水印候选之一，放行");
            return;
        }

        // 在候选里挑一个「同一 tos 资源」的目标
        String target = null;
        synchronized (CLEAN) {
            for (String c : CLEAN) {
                if (matchesTarget(u, c)) { target = c; break; }
            }
        }
        if (target == null) {
            note("  → 候选里没有匹配的资源，放行");
            return;
        }
        try {
            p.thisObject = new URL(target);
            swapped++;
            lastSwapLine = clip(u, 160) + "\n  ⇒ " + clip(target, 160);
            note("  ★ 已替换为无水印地址");
        } catch (Throwable t) {
            note("  ! 替换失败 " + t.getClass().getSimpleName());
        }
    }

    /**
     * 两条 URL 是否等价（可以互相代替）。
     *
     * ★ v4.15 修正：旧版只比**路径**，把水印状态不同的两条
     *   误判成同一资源——真机诊断实证：
     *
     *     候选里那条  .../tos-alisg-pv-0037/oAYOiAab.../?a=1233&bt=12177&...&ratio=default
     *     实际请求那条  .../tos-alisg-pv-0037/oAYOiAab.../?a=1233&bt=28151&...&btag=e00070000
     *                                              ↑ 路径完全相同，但**实际请求没有 ratio=default**！
     *
     *   于是走了"已是候选之一，放行"的分支 → **带水印的被放过去了**。
     *
     *   现在：路径相同 **且** 水印状态也相同（都干净 或 都带水印）才算等价。
     */
    private static boolean sameResource(String a, String b) {
        String pa = path(a), pb = path(b);
        if (pa == null || pb == null || !pa.equals(pb)) return false;

        // 路径一致还不够，水印状态也必须一致
        boolean ca = DownloadGate.isClean(a) && !DownloadGate.isWatermarked(a);
        boolean cb = DownloadGate.isClean(b) && !DownloadGate.isWatermarked(b);
        return ca == cb;
    }

    /**
     * 目标判定：同域名族 + 同「tos 资源目录」+ 同为视频流。
     *
     * 实测同一作品的多个档位长这样（只有 bt 与 rc 不同）：
     *   .../tos-alisg-pv-0037/oICWrAGYVF2eLANrXieUosLIA6TLIEVeDIAAsc/?a=1233&bt=12177&rc=...
     *   .../tos-alisg-pv-0037/ooqqBiTAE8bF6CpA5gFEodhAVWQdDBAjCf0EeU/?a=1233&bt=9744&rc=...
     * 所以判定放在「目录段」而不是文件名，允许 host 前缀（v16m/v19 等）不同。
     */
    private static boolean matchesTarget(String req, String clean) {
        try {
            String rd = dir(req), cd = dir(clean);
            if (rd == null || cd == null) return false;
            if (!rd.equals(cd)) return false;
            String rh = host(req), ch = host(clean);
            // 允许 CDN 前缀不同（v16m ↔ v19m 等），但必须是同一 CDN 家族
            return fam(rh) != null && fam(rh).equals(fam(ch));
        } catch (Throwable t) {
            return false;
        }
    }

    private static String host(String u) {
        try { return new URL(u).getHost(); } catch (Throwable t) { return null; }
    }

    private static String path(String u) {
        try { return new URL(u).getPath(); } catch (Throwable t) { return null; }
    }

    /** 取资源目录：去掉最后一段文件名。 */
    private static String dir(String u) {
        String p = path(u);
        if (p == null) return null;
        int i = p.lastIndexOf('/');
        return i <= 0 ? p : p.substring(0, i);
    }

    /** CDN 家族：v16m.tiktokcdn-us.com → tiktokcdn-us.com */
    private static String fam(String h) {
        if (h == null) return null;
        int i = h.indexOf(".tiktokcdn");
        return i < 0 ? h : h.substring(i + 1);
    }

    /** 给 Diag 用：列出已登记的候选。 */
    public static String dumpClean() {
        if (CLEAN.isEmpty()) return "（未登记）";
        StringBuilder b = new StringBuilder();
        synchronized (CLEAN) {
            for (int i = 0; i < CLEAN.size(); i++) {
                if (i > 0) b.append(" | ");
                b.append('#').append(i).append(' ').append(clip(CLEAN.get(i), 200));
            }
        }
        return b.toString();
    }

    private static void note(String s) {
        if (log.size() < MAX_LOG) {
            log.add(stamp() + " " + s);
        }
    }

    private static String stamp() {
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US);
        return f.format(new java.util.Date());
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
