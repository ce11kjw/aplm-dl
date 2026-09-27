package com.aplm123.dl.util;

import java.util.ArrayList;
import java.util.List;

/**
 * 媒体地址处理：清晰度提升与图片原图还原。
 *
 * TikTok 的 playAddr 本身不带水印，带水印的是 downloadAddr，
 * 路径上没有水印标记 —— 去水印靠"不取 downloadAddr"实现，
 * 在 AwemeModel / UrlFinder 的取址打分里控制。
 */
public final class UrlUtil {
    private UrlUtil() {}


    /** 删掉一个 query 参数（连其前导 & 一起）。 */
    private static String dropParam(String url, String key) {
        int i = url.indexOf("&" + key + "=");
        if (i >= 0) {
            int end = url.indexOf('&', i + 1);
            return (end < 0) ? url.substring(0, i) : url.substring(0, i) + url.substring(end);
        }
        i = url.indexOf("?" + key + "=");
        if (i >= 0) {
            int end = url.indexOf('&', i + 1);
            // 首个参数：保留 '?'，把后面的接上
            return (end < 0) ? url.substring(0, i + 1)
                             : url.substring(0, i + 1) + url.substring(end + 1);
        }
        return url;
    }

    /**
     * 图片去水印。与视频完全不同的一条通路。
     *
     * 图片 CDN 用**模板参数**做服务端图片处理，水印是它贴的：
     *   https://p16-sign.tiktokcdn.com/tos-cn-i-xxx/oQyyy~tplv-tiktokx-aweme-images:q75.webp?x-expires=...
     *                                                    ^^^^^^^^^^^^^^^^^^^^^^^^^^^^
     * 剥掉 ~tplv-* 段就是原图。
     * 对图片是空操作 —— 这是"照片有水印"的第二层原因。
     *
     * ⚠️ 签名 CDN（p*-sign.tiktokcdn*）的 x-signature 覆盖路径，
     * 剥模板后签名可能失效。所以这里返回**候选列表**而非单值，
     * 调用方按序试，失败回落原址，不做单向改写。
     *
     * @return 候选地址，第一个是剥模板的，最后一个总是原址
     */
    public static java.util.List<String> imageCandidates(String url) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (url == null || url.isEmpty()) return out;

        int t = url.indexOf("~tplv-");
        if (t > 0) {
            int q = url.indexOf('?', t);
            int dot = url.lastIndexOf('.', q < 0 ? url.length() - 1 : q);
            // 保留扩展名：~tplv-xxx:q75.webp → .webp
            String ext = (dot > t) ? url.substring(dot, q < 0 ? url.length() : q) : "";
            String tail = (q < 0) ? "" : url.substring(q);
            String stripped = url.substring(0, t) + ext + tail;
            if (!stripped.equals(url)) out.add(stripped);
        }
        if (!out.contains(url)) out.add(url);
        return out;
    }

    /**
     * 从播放地址里取 video_id，用来跟 Aweme 缓存对上。
     *
     * 播放器有时收到的是完整 URL 而非裸 id，形如
     *   https://.../play/?video_id=v0200fg10000dabt187og65kq1oskqt0&ratio=1080p
     */
    public static String videoIdFrom(String url) {
        if (url == null) return null;
        // mdl:// 先走专用解析：它的 videoId 在 k 参数里，没有 video_id=
        if (isMdl(url)) {
            String id = mdlVideoId(url);
            if (id != null) return id;
        }
        int i = url.indexOf("video_id=");
        if (i < 0) return null;
        int start = i + "video_id=".length();
        int end = url.indexOf('&', start);
        String id = (end < 0) ? url.substring(start) : url.substring(start, end);
        return id.isEmpty() ? null : id;
    }

    /**
     * 带水印链接的 ratio 常被压到 540p，去水印后提到 1080p。
     * 只在确实含清晰度参数的地址上做，避免影响其他链接。
     */
    private static String raiseRatio(String url) {
        int i = url.indexOf("ratio=");
        if (i < 0) return url;
        int end = url.indexOf('&', i);
        String val = (end < 0) ? url.substring(i + 6) : url.substring(i + 6, end);
        if ("1080p".equals(val)) return url;   // 已经是最高，不用改
        return url.substring(0, i + 6) + "1080p" + (end < 0 ? "" : url.substring(end));
    }

    // ---------- mdl:// 解析 ----------
    //
    // 字节自研的 MDL（Media Data Loader）代理层会把真实 CDN 地址包成一个本地 URL
     // 交给播放器，形如：
    //   mdl://id1/?rk=<数字>&k=<videoId>_<codec>_<画质>_<码率>&u0=<urlencode 的真实地址>&u1=...&ah=...
    //
    // 旧版 PlayerTracker.record() 只判 startsWith("http")，mdl:// 不匹配，
    // 于是整串 mdl 地址被当成 videoId 存进 playingId，
    // 导致 CACHE.get(playingId) 永远未命中 —— “按正在播的 id 精确取作品”这一步彻底失效，
    // 一直在走“退回最后见到的”路径，而那可能是预加载的下一条。

    public static boolean isMdl(String url) {
        return url != null && url.startsWith("mdl://");
    }

    /**
     * 从 mdl 地址的 k 参数取 videoId。
     * k 的格式是 <videoId>_<codec>_<画质>_<码率>，videoId 本身不含下划线。
     */
    public static String mdlVideoId(String mdl) {
        String k = param(mdl, "k");
        if (k == null) return null;
        int us = k.indexOf('_');
        String id = (us > 0) ? k.substring(0, us) : k;
        // v1.91：加形状校验。
        // 真机日志出现过 k=7669539365831461639…（首位是 item_id 而非
        // video_id），原来只看非空就返回，于是假 id 进了 playingId。
        // 合法 videoId：v 开头 + 20~64 位字母数字（实测 32 位）。
        return looksLikeVideoId(id) ? id : null;
    }

    /** videoId 形状：v 开头，其余全字母数字，长度 20~64（实测 32）。 */
    public static boolean looksLikeVideoId(String s) {
        if (s == null || s.length() < 20 || s.length() > 64) return false;
        if (s.charAt(0) != 'v') return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 解出 mdl 里包的全部真实 CDN 地址（u0/u1/u2/…）。
     * 反射取址全部落空时这是现成的兵家 —— 它们就是宿主正在用的地址。
     * 按出现顺序返回，u0 通常是宿主选定的优先线。
     */
    /**
     * 从 mdl 代理地址取 **item_id**（rk 参数）。
     *
     * ★ v4.17：这是判定"正在播哪个作品"最可靠的依据。
     *
     *   mdl 是**播放器实际去请求**的地址，形如：
     *     mdl://v1/id22/?rk=<item_id>&k=<videoId>_<codec>_<画质>_<码率>&rst=1&tid=...
     *
     *   对比其他信号：
     *     playingId / lastSeen —— 都是"最近被写入/渲染"，
     *       预加载下一条时会被覆盖 → 导致作品认错。
     *     rk —— 是**播放器当下真正要拉的那个作品**，
     *       预加载不会发起真实 mdl 请求。
     *
     *   真机诊断（diag 21:56:58）实证两者不一致：
     *     正在播 id  v29025g50000daju6bvog65nejo72lg0  (item 7685361474990017813)
     *     mdl.rk      7684269469404859670
     *                  k=v24044gl0000dai04o7og65v124d69jg
     *   两条是不同作品 —— playingId 指向预加载的那条。
     */
    public static String mdlItemId(String mdl) {
        if (!isMdl(mdl)) return null;
        String rk = param(mdl, "rk");
        if (rk == null || rk.isEmpty()) return null;
        for (int i = 0; i < rk.length(); i++) {
            if (!Character.isDigit(rk.charAt(i))) return null;
        }
        return rk.length() >= 10 ? rk : null;
    }

    public static List<String> mdlUrls(String mdl) {
        List<String> out = new ArrayList<>();
        if (!isMdl(mdl)) return out;
        // u0..u9 已足够；实测真机 40.2.0 只给到 u3
        for (int i = 0; i < 10; i++) {
            String v = param(mdl, "u" + i);
            if (v == null) continue;
            String dec = decode(v);
            if (dec != null && dec.startsWith("http") && !out.contains(dec)) out.add(dec);
        }
        return out;
    }

    /**
     * 取 query 参数。不用 Uri.parse —— mdl:// 不是标准 hierarchical scheme，
     * Uri 会把整串归为 opaque，getQueryParameter() 直接返回 null。
     */
    public static String param(String url, String key) {
        if (url == null) return null;
        String needle = "?" + key + "=";
        int i = url.indexOf(needle);
        if (i < 0) {
            needle = "&" + key + "=";
            i = url.indexOf(needle);
            if (i < 0) return null;
        }
        int start = i + needle.length();
        int end = url.indexOf('&', start);
        String v = (end < 0) ? url.substring(start) : url.substring(start, end);
        return v.isEmpty() ? null : v;
    }

    private static String decode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Throwable t) {
            return s;   // 解不开就用原串，至少不丢信息
        }
    }

    /**
     * 取 URL 的稳定比对键：主机 + 路径，丢掉 query。
     *
     * 为什么要丢 query：CDN 地址带大量时效参数（bt / l / rc / x-expires /
     * btag 等），同一条视频在不同时刻取到的完整串不同，全等比对永远失败。
     * 而主机与路径段在一次会话内稳定，足以判定「是不是同一个资源」。
     *
     * @return 形如 host/path 的键；入参不可用时返回 null
     */
    public static String pathKey(String url) {
        if (url == null) return null;
        String s = url.trim();
        if (s.length() < 12) return null;

        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int h = s.indexOf('#');
        if (h >= 0) s = s.substring(0, h);

        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);

        // 去掉末尾斜杠，避免同资源两种写法被当成两个
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.length() < 8 ? null : s;
    }

}
