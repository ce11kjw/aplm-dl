package com.aplm123.dl2.feature.twitter;

import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * 从推文里取「最高码率的 mp4 直链」。
 *
 * ===== 为什么不用 X 自己的下载 =====
 * 反编译实证（12.50.0-prod.01 / versionCode 312500001，classes3+classes4+classes7）：
 *
 *   com.x.media.download.d#a(String,String,e) -> File
 *       落盘目录 = getCacheDir()/watermarked_video_download
 *       日志串   = "Failed to delete temp watermarked download file: "
 *   com.x.media.download.d#c(String url,String mime,e,r)   真正的网络下载（OkHttp）
 *   com.x.media.download.d#f(String,String,e) -> a         下载结果记录
 *
 * 即：原生链路本身就是「带水印的中间文件」，非 Premium 账号连入口都被
 * 跳转到 https://x.com/i/premium_sign_up（由 com.x.navigation.mo#t() 拼出）。
 * 所以正确做法是绕开它，自己按 variants 取最高码率 mp4。
 *
 * ===== 两条取址路径 =====
 * ① 应用内：拿到 media 的 variants 列表（List<Variant>），按 bitrate 取最高 mp4。
 * ② 兜底：只知道 statusId 时，走公开的 syndication 接口取同一份 variants
 *    （无需登录、无需 Premium、无签名），这是「拿到入口但没拿到模型」时的保险。
 */
public final class TwMedia {

    private static final String TAG = "twmedia";

    /** 只认这个域名的 mp4 直链，避免把 HLS 清单当文件下。 */
    private static final String CDN = "video.twimg.com";

    private TwMedia() {}

    public static final class Pick {
        public final String url;
        public final int bitrate;
        public Pick(String url, int bitrate) { this.url = url; this.bitrate = bitrate; }
        @Override public String toString() { return bitrate + "b " + url; }
    }

    // ── ① 应用内：variants 列表 ─────────────────────────────────────────────

    /**
     * ★ 最优先：直接借 X 自己的选择器，保证和原生下载同一档清晰度。
     *
     * 反编译依据（com.x.video.tab.k0#g）：
     *   D = com.google.firebase.crashlytics.internal.model.u1.D(u3.d())
     *   u1.D：先按码率降序排（comparator u2(10)），再取第一个 content_type 不是 "x-mpegURL" 的
     *   之后用 D.a 当 url、D.c 当 content_type 去下载
     *   —— com.x.models.media.d3 的字段就是 a=url / c=content_type（b 大概率是 bitrate）
     *
     * @param variantList u3.d() 的返回值（kotlinx.collections.immutable.c，本身是 List）
     */
    public static Pick pickBest(Object variantList, ClassLoader cl) {
        if (!(variantList instanceof List)) return null;
        List<?> list = (List<?>) variantList;
        if (list.isEmpty()) return null;
        int q = quality();
        if (q == 0) {
            Pick viaX = selectViaX(list, cl);
            if (viaX != null && viaX.url != null) return viaX;
        }
        return pick(list, q);
    }

    /** 0=最高（默认） 1=720p 2=最低；读 Store 的 dl_quality。 */
    private static int quality() {
        try {
            return Math.max(0, Math.min(2, Integer.parseInt(Store.getStr(Store.K_QUALITY, "0"))));
        } catch (Throwable t) {
            return 0;
        }
    }

    private static Pick selectViaX(List<?> list, ClassLoader cl) {
        // 12.52：com.x.main.largescreen.r#u(immutableList) -> d3
        // 12.51：com.x.promoted.o0#s(immutableList) -> d3
        // 12.50：com.google.firebase.crashlytics.internal.model.u1#D(list) -> d3
        String[][] cands = {
                { "com.android.billingclient.ktx.a", "J" },               // 12.53
                { "com.x.main.largescreen.r", "u" },                      // 12.52
                { "com.x.promoted.o0", "s" },                             // 12.51
                { "com.google.firebase.crashlytics.internal.model.u1", "D" }, // 12.50
        };
        for (String[] cand : cands) {
            try {
                Class<?> c = Class.forName(cand[0], false, cl);
                for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                    if (!cand[1].equals(m.getName()) || m.getParameterTypes().length != 1) continue;
                    String ret = m.getReturnType().getName();
                    if (!ret.startsWith("com.x.models.media.")) continue;
                    m.setAccessible(true);
                    Object d3 = m.invoke(null, list);
                    if (d3 == null) continue;
                    String url = str(d3, "a", "url", "getUrl");
                    if (url == null) continue;
                    String ctype = str(d3, "c", "getContent_type", "getContentType");
                    int br = num(d3, "b", "bitrate", "getBitrate");
                    if (ctype != null && ctype.toLowerCase().contains("mpegurl")) {
                        L.i(TAG, "X 选择器给出的是 HLS，先记下: " + url);
                        return new Pick(url, br);
                    }
                    return new Pick(url, br);
                }
            } catch (Throwable t) {
                L.w(TAG, "X 选择器 " + cand[0] + " 反射失败，试下一个: " + t);
            }
        }
        return null;
    }

    /**
     * 从任意形态的 variants 列表里挑最高码率 mp4。
     *
     * 用反射按「值的形状」取，而不是按类名：
     *   - 类名/字段名会随 X 版本变（R8 混淆），
     *   - 但 url 恒是 https://video.twimg.com/....mp4，bitrate 恒是整数。
     * 与 aplm-dl 根线 UrlFinder「按类型取址，不按字段名」是同一思路。
     */
    public static Pick pick(List<?> variants) { return pick(variants, 0); }

    /** 按清晰度选一档：0 最高码率 / 1 最接近 720p / 2 最低码率。 */
    public static Pick pick(List<?> variants, int q) {
        if (variants == null || variants.isEmpty()) return null;
        Pick best = null;
        List<Pick> mp4s = new ArrayList<>();
        for (Object v : variants) {
            if (v == null) continue;
            String url = str(v, "url", "getUrl", "getUrlStr", "a", "c");
            if (url == null) continue;
            if (!url.contains(CDN)) continue;
            if (url.contains(".m3u8")) continue;          // HLS 清单，跳过
            if (!url.contains(".mp4")) continue;          // 只收 mp4
            int br = num(v, "bitrate", "getBitrate", "getBit_rate", "b");
            mp4s.add(new Pick(url, br));
            if (best == null || br > best.bitrate) best = new Pick(url, br);
        }
        if (best == null) {
            // 没有 .mp4 结尾时，退一步：任何非 m3u8 的 CDN 直链
            for (Object v : variants) {
                String url = str(v, "url", "getUrl", "a");
                if (url != null && url.contains(CDN) && !url.contains(".m3u8")) {
                    return new Pick(url, num(v, "bitrate", "getBitrate"));
                }
            }
            return null;
        }
        if (q != 0 && mp4s.size() > 1) {
            Pick chosen = best;
            if (q == 2) {
                for (Pick p : mp4s) if (p.bitrate < chosen.bitrate) chosen = p;
            } else {
                // 720p：优先看 URL 里的分辨率（/720x1280/ 或 /1280x720/），没有就按码率靠近 2.17Mbps
                int bestScore = Integer.MAX_VALUE;
                for (Pick p : mp4s) {
                    int h = heightOf(p.url);
                    int score = h > 0 ? Math.abs(h - 720) : 1000 + Math.abs(p.bitrate - 2176000) / 10000;
                    if (score < bestScore) { bestScore = score; chosen = p; }
                }
            }
            L.i(TAG, "variants=" + variants.size() + " mp4=" + mp4s.size() + " q=" + q + " pick=" + chosen);
            return chosen;
        }
        L.i(TAG, "variants=" + variants.size() + " mp4=" + mp4s.size() + " best=" + best);
        return best;
    }

    /** 从 URL 里的 `/720x1280/` 取短边（分辨率档位），取不到返回 0。 */
    private static int heightOf(String url) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("/(\\d+)x(\\d+)/").matcher(url);
            if (m.find()) {
                int a = Integer.parseInt(m.group(1));
                int b = Integer.parseInt(m.group(2));
                return Math.min(a, b);
            }
        } catch (Throwable ignored) { }
        return 0;
    }

    // ── ② 兜底：公开 syndication 接口 ──────────────────────────────────────

    /**
     * 用 statusId 取 variants。返回 null 表示取不到（网络/接口变更）。
     *
     * GET https://cdn.syndication.twimg.com/tweet-result?id=<statusId>&token=a
     * 返回 JSON 里 video.variants[] = {content_type, bitrate, url}
     */
    public static Pick fetchByStatusId(String statusId) {
        if (statusId == null || statusId.length() == 0) return null;
        HttpURLConnection c = null;
        try {
            URL u = new URL("https://cdn.syndication.twimg.com/tweet-result?id=" + statusId + "&token=a");
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) aplm-dl");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != 200) {
                L.w(TAG, "syndication http " + code + " for " + statusId);
                return null;
            }
            String body = read(c.getInputStream());
            JSONObject root = new JSONObject(body);
            JSONObject video = root.optJSONObject("video");
            JSONArray arr = video == null ? null : video.optJSONArray("variants");
            if (arr == null) return null;
            Pick best = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String type = o.optString("content_type", "");
                String url = o.optString("url", "");
                if (!type.contains("mp4")) continue;
                if (!url.contains(".mp4")) continue;
                int br = o.optInt("bitrate", 0);
                if (best == null || br > best.bitrate) best = new Pick(url, br);
            }
            L.i(TAG, "syndication id=" + statusId + " -> " + best);
            return best;
        } catch (Throwable t) {
            L.w(TAG, "syndication 失败 " + t);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 从 https://x.com/<user>/status/<id> 这类链接里抠 statusId。 */
    public static String statusIdOf(String link) {
        if (link == null) return null;
        int i = link.indexOf("/status/");
        if (i < 0) return null;
        int s = i + 8;
        int e = s;
        while (e < link.length() && Character.isDigit(link.charAt(e))) e++;
        return e > s ? link.substring(s, e) : null;
    }

    // ── 小工具 ────────────────────────────────────────────────────────────

    private static String str(Object o, String... names) {
        for (String n : names) {
            try {
                if (n.startsWith("get")) {
                    Method m = o.getClass().getMethod(n);
                    Object r = m.invoke(o);
                    if (r instanceof String) return (String) r;
                } else {
                    Field f = findField(o.getClass(), n);
                    if (f != null) {
                        f.setAccessible(true);
                        Object r = f.get(o);
                        if (r instanceof String) return (String) r;
                    }
                }
            } catch (Throwable ignored) { }
        }
        // 最后手段：类里任何看着像 twimg 直链的 String 字段
        for (Field f : o.getClass().getDeclaredFields()) {
            if (f.getType() != String.class) continue;
            try {
                f.setAccessible(true);
                String v = (String) f.get(o);
                if (v != null && v.contains(CDN)) return v;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static int num(Object o, String... names) {
        for (String n : names) {
            try {
                if (n.startsWith("get")) {
                    Object r = o.getClass().getMethod(n).invoke(o);
                    if (r instanceof Number) return ((Number) r).intValue();
                } else {
                    Field f = findField(o.getClass(), n);
                    if (f != null) {
                        f.setAccessible(true);
                        Object r = f.get(o);
                        if (r instanceof Number) return ((Number) r).intValue();
                    }
                }
            } catch (Throwable ignored) { }
        }
        return 0;
    }

    private static Field findField(Class<?> c, String name) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            try { return k.getDeclaredField(name); } catch (NoSuchFieldException ignored) { }
        }
        return null;
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }
}
