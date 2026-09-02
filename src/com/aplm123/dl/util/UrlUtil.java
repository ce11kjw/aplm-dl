package com.aplm123.dl.util;

import org.json.JSONArray;
import org.json.JSONObject;

/** 抖音地址处理：去水印 + 从 play_addr 结构里挑一条可用 URL。 */
public final class UrlUtil {
    private UrlUtil() {}

    /**
     * 抖音带水印地址路径含 /playwm/，替换为 /play/ 即无水印。
     * 非该形态的地址原样返回。
     */
    public static String dewatermark(String url) {
        if (url == null) return null;
        return url.replace("/playwm/", "/play/");
    }

    /**
     * play_addr 结构为 { url_list: [...] }，取第一条非空地址并去水印。
     * 抖音会给多个 CDN 候选，首条通常最快。
     */
    public static String firstUrl(JSONObject playAddr) {
        if (playAddr == null) return null;
        JSONArray list = playAddr.optJSONArray("url_list");
        if (list == null) return null;
        for (int i = 0; i < list.length(); i++) {
            String u = list.optString(i, null);
            if (u != null && !u.isEmpty()) return dewatermark(u);
        }
        return null;
    }

    /**
     * 按画质偏好选视频源。抖音同时给三路编码，越靠前体积越小画质越好，
     * 但 h264 兼容性最广，所以 HIGH 也先看 bytevc1（h265），失败回落 h264。
     */
    public static String pickVideo(JSONObject video, Quality q) {
        if (video == null) return null;
        String[] order = (q == Quality.SAVER)
                ? new String[]{"play_addr_h264", "play_addr", "play_addr_bytevc1"}
                : new String[]{"play_addr_bytevc1", "play_addr", "play_addr_h264"};
        for (String key : order) {
            String u = firstUrl(video.optJSONObject(key));
            if (u != null) return u;
        }
        return null;
    }

    public enum Quality { HIGH, SAVER }
}
