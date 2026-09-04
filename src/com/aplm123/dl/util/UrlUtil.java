package com.aplm123.dl.util;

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
        // 没动过就说明本来就不带水印，直接返回原串
        if (u.equals(url)) return url;

        return raiseRatio(u);
    }

    /**
     * 从播放地址里取 video_id，用来跟 Aweme 缓存对上。
     *
     * 播放器有时收到的是完整 URL 而非裸 id，形如
     *   https://.../play/?video_id=v0200fg10000dabt187og65kq1oskqt0&ratio=1080p
     */
    public static String videoIdFrom(String url) {
        if (url == null) return null;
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
}
