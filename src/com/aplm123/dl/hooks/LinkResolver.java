package com.aplm123.dl.hooks;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * ★ v6.3（C6）：从分享链接解析作品 id。
 *
 * 用途：用户从别处（微信/浏览器/剪贴板）拿到一条 TikTok 链接，
 * 不必先回到 TikTok 打开那条作品再点我们按钮 —— 直接粘链接就能下。
 *
 * 只做「拿到 awemeId」这一步。真正的取地址仍走宿主的 Aweme 对象
 * （UrlFinder 那套按类型+内容特征打分），因为链接里的地址字段名
 * 每版都在变，而且直连下载会被 region/签名拦掉。
 *
 * 短链（vm.tiktok.com / vt.tiktok.com）需要跟随一次 302：
 * 用 HEAD 先试，部分 CDN 不支持 HEAD 时回落 GET（只读响应头就断）。
 */
public final class LinkResolver {

    private static final String TAG = "aplm-dl/link";
    private static final int TIMEOUT = 8000;

    private static final Pattern P_ID = Pattern.compile(
            "/(?:video|photo|v)/(\\d{6,})");
    private static final Pattern P_LONG = Pattern.compile("(\\d{18,20})");
    private static final Pattern P_HOST = Pattern.compile(
            "(?:vm|vt)\\.tiktok\\.com|tiktok\\.com", Pattern.CASE_INSENSITIVE);
    /** 短链本身就带在 URL 尾部，如 /t/ZTxxxx/ 。 */
    private static final Pattern P_SHORT_CODE = Pattern.compile("/t/([A-Za-z0-9]+)");

    private LinkResolver() {}

    /** 是否看起来是 TikTok 链接。 */
    public static boolean looksLikeTikTok(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        return P_HOST.matcher(t).find() || t.contains("douyin.com");
    }

    /**
     * 解析出作品 id。失败返回 null，不抛。
     * 注意：跟随短链需要联网，调用方应在后台线程。
     */
    public static String resolveId(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;

        // 1) 长链里直接带 id
        String id = firstGroup(P_ID, s);
        if (id != null) return id;

        // 2) 短链：跟随跳转后再试
        String expanded = expand(s);
        if (expanded != null && !expanded.equals(s)) {
            id = firstGroup(P_ID, expanded);
            if (id != null) return id;
        }

        // 3) 兜底：任何 18~20 位纯数字（部分分享文案只留 id）
        id = firstGroup(P_LONG, expanded == null ? s : expanded);
        if (id != null) return id;
        id = firstGroup(P_LONG, s);
        if (id != null) return id;

        XposedBridge.log(TAG + ": 无法解析作品 id: " + s);
        return null;
    }

    /** 跟随跳转拿最终 URL。失败返回 null。 */
    private static String expand(String url) {
        HttpURLConnection c = null;
        try {
            String u = url;
            if (!u.startsWith("http")) u = "https://" + u;
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestProperty("User-Agent", Media_UA);
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestMethod("GET");
            // 只要跳转后的最终地址，不读正文
            c.getResponseCode();
            String finalUrl = c.getURL().toString();
            return finalUrl;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": expand failed " + t);
            return null;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }

    private static String firstGroup(Pattern p, String s) {
        if (s == null) return null;
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static final String Media_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
}
