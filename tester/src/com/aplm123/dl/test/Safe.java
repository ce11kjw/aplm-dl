package com.aplm123.dl.test;

import java.util.Locale;

/**
 * 脱敏。目标是留下"能用来适配"的信息，去掉"能用来定位到人"的信息。
 *
 * URL 保留 host + path 形状，因为适配需要判断是哪个 CDN、路径里有没有
 * playwm 这类水印标记；query 全部丢掉，那里才是 token 和签名。
 */
public final class Safe {
    private Safe() {}

    /** 文本：截断 + 去掉长串 id 和完整 URL。 */
    static String text(String s) {
        if (s == null) return "";
        s = url(s);
        s = s.replaceAll("[A-Za-z0-9_-]{28,}", "<id>");
        s = s.replaceAll("\\d{9,}", "<num>");
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    /**
     * URL：只留 scheme://host/path 形状，query 丢掉。
     * 保留 path 是刻意的 —— /playwm/ 与 /play/ 的区别是去水印的判据。
     */
    static String url(String s) {
        if (s == null) return "";
        return s.replaceAll("(https?://[^/\\s]+)([^?\\s]*)\\?[^\\s]*", "$1$2?<q>");
    }

    /** 字段名是否与媒体适配有关。用来给 model dump 排序，不做过滤。 */
    static boolean interesting(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("url") || n.contains("addr") || n.contains("video")
            || n.contains("image") || n.contains("music") || n.contains("audio")
            || n.contains("cover") || n.contains("photo") || n.contains("live")
            || n.contains("author") || n.contains("user") || n.contains("comment")
            || n.contains("aid") || n.contains("id") || n.contains("desc")
            || n.contains("duration") || n.contains("width") || n.contains("height")
            || n.contains("download") || n.contains("play");
    }
}
