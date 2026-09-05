package com.aplm123.dl.util;

import java.util.ArrayList;
import java.util.List;

/**
 * 媒体地址处理：去水印与提清晰度。
 *
 * 抖音：同一视频有多种地址形态，水印规律在路径上
 *   .../aweme/v1/playwm/?video_id=xxx   带水印（wm = watermark）
 *   .../aweme/v1/play/?video_id=xxx     无水印
 * 把 playwm 换成 play 即可；带水印链接常被限制在 540p，顺带提到 1080p。
 *
 * TikTok：playAddr 本身不带水印，带水印的是 downloadAddr，
 * 路径上没有 playwm 这种标记，所以改写在 TikTok 上是空操作（见 Hosts.rewritePlaywm）。
 * TikTok 侧的去水印靠"不取 downloadAddr"实现，在 AwemeModel 里控制。
 */
public final class UrlUtil {
    private UrlUtil() {}

    /**
     * 去水印。非抖音形态的地址原样返回，不做无谓改动。
     *
     * 处理两种写法：路径 /playwm/ 和 URL 编码后的 %2Fplaywm%2F
     * （地址被当作 query 参数嵌套时会出现后者）。
     */
    public static String dewatermark(String url) {
        if (url == null || url.isEmpty()) return url;

        String u = url;
        if (u.contains("/playwm/")) {
            u = u.replace("/playwm/", "/play/");
        }
        if (u.contains("%2Fplaywm%2F")) {
            u = u.replace("%2Fplaywm%2F", "%2Fplay%2F");
        }

        // 新版抖音改用 query 参数控水印，路径本身已经是 /play/。
        // v1.6 真机日志里省流档地址带：
        //   ...&ratio=540p&watermark=1&media_type=4&logo_name=aweme_search_suffix
        // 旧版只改路径，对这种地址是空操作 —— 切省流会存下带水印的视频。
        if (u.contains("watermark=1")) {
            u = u.replace("watermark=1", "watermark=0");
        }
        if (u.contains("%26watermark%3D1")) {
            u = u.replace("%26watermark%3D1", "%26watermark%3D0");
        }
        // logo_name 是水印图案名，留着可能仍被服务端重新贴上
        u = dropParam(u, "logo_name");

        // 没动过就说明本来就不带水印，直接返回原串
        if (u.equals(url)) return url;

        return raiseRatio(u);
    }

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
     * 抖音图片 CDN 用**模板参数**做服务端图片处理，水印是它贴的：
     *   https://p26-sign.douyinpic.com/tos-cn-i-xxx/oQyyy~tplv-dy-aweme-images:q75.webp?x-expires=...
     *                                                    ^^^^^^^^^^^^^^^^^^^^^^^^^^^^
     * 剥掉 ~tplv-* 段就是原图。dewatermark() 只处理视频的 /playwm/ 与 watermark=1，
     * 对图片是空操作 —— 这是"照片有水印"的第二层原因。
     *
     * ⚠️ 签名 CDN（p*-sign.douyinpic.com）的 x-signature 覆盖路径，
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
     * 只在确实改过 playwm 的地址上做，避免影响其他链接。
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
        return id.isEmpty() ? null : id;
    }

    /**
     * 解出 mdl 里包的全部真实 CDN 地址（u0/u1/u2/…）。
     * 反射取址全部落空时这是现成的兵家 —— 它们就是宿主正在用的地址。
     * 按出现顺序返回，u0 通常是宿主选定的优先线。
     */
    public static List<String> mdlUrls(String mdl) {
        List<String> out = new ArrayList<>();
        if (!isMdl(mdl)) return out;
        // u0..u9 已足够；实测抖音 40.2.0 只给到 u3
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
}
