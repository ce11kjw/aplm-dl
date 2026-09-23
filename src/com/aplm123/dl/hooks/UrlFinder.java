package com.aplm123.dl.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 不靠字段名找媒体地址。
 *
 * 为什么不能靠字段名：真机 dump 显示 Video 的字段被 R8 混淆成单字母 ——
 *   video.a / video.b / video.d : VideoUrlModel   uri='v0d00fg...' urlList.size()=1
 *   video.O                     : UrlModel        urlKey='..._h264_540p_1013069'
 *   video.A / video.n / video.v : UrlModel        urlList.size=3
 *   video.cover                 : UrlModel        （名字保住了，但那是封面）
 * _playAddr / playAddr / _h264PlayAddr / playAddrLowbr 这些名字在 40.2.0 上根本不存在，
 * 按名字取址 100% 落空，这就是「没找到视频地址」的根因。
 *
 * 但**类名没混淆**：VideoUrlModel、UrlModel、DashVideoInfo、BitRate 都是明文，
 * 因为 Gson TypeAdapter 需要它们可被反射构造。所以改成按类型 + 内容找：
 *   1. 遍历字段，认类型名以 UrlModel 结尾的
 *   2. 从其内部任意 List&lt;String&gt; 里取 http 项（urlList 这个名字也可能混淆）
 *   3. 按 URL 内容判定视频还是图片
 *   4. 按 urlKey 里的 _1080p_ / _540p_ / _bytevc1_ 打分选画质
 *
 * 自适应扫描的思路来自 参考实现（github.com/ldykxmm/参考实现）的 findVideoUrl，
 * 但它只按 URL 子串判断、取到第一个就返回；这里加了类型优先级与画质打分 ——
 * 否则 size=3 的封面 UrlModel 会先被取到，存下来是一张图。
 */
public final class UrlFinder {
    private UrlFinder() {}

    /** 递归深度上限。Video 的地址都在第 1 层，留 3 层给图集/实况的嵌套。 */
    private static final int MAX_DEPTH = 3;

    /** 一条候选地址及其打分依据。 */
    private static final class Candidate {
        final String url;
        final int score;
        Candidate(String url, int score) { this.url = url; this.score = score; }
    }

    // ---------- 对外接口 ----------

    /**
     * 找视频播放地址。
     * @param preferSmall true 时偏好省流（540p / h264），false 偏好高清（1080p / bytevc1）
     */
    public static String video(Object root, boolean preferSmall) {
        // 第一优先：按明确字段名取。盲扫会把 music.playUrl 之类的音频地址也扫进来，
        // 且不清楚哪个字段才是无水印源，所以先按已知字段名精准取。
        String hit = byFieldName(root, VIDEO_FIELDS);
        if (hit != null) return hit;

        List<Candidate> out = new ArrayList<>();
        scan(root, out, 0, true);
        return best(out, preferSmall);
    }

    /** 明确的视频源字段名，按优先级排列。 */
    private static final String[] VIDEO_FIELDS = {
            "downloadNoWatermarkAddr",   // 无水印下载源，最优
            "downloadAddr",              // 官方下载源
            "h264PlayAddr",              // 强制 H.264 播放源
            "playAddrH264",
            "originPlayAddr",
            "playAddrBytevc1",
            "playAddr",
    };

    /**
     * 按字段名从 root（以及它的 video 子对象）里精准取地址。
     * 取到 UrlModel 后调用其 getUrlList()，兼容未混淆的方法名；
     * 拿不到就退回读内部 List 字段。
     */
    private static String byFieldName(Object root, String[] names) {
        for (String name : names) {
            Object found = findField(root, name);
            if (found == null) continue;
            String u = urlFromModel(found);
            if (u != null && looksLikeUrl(u)) return u;
        }
        return null;
    }

    /** 在 root 及其 video / music 之外的一层子对象上按名字找字段。 */
    private static Object findField(Object root, String name) {
        Object direct = readField(root, name);
        if (direct != null) return direct;
        // 常见容器：root.video、root.music 等
        for (String holder : new String[]{"video", "Video"}) {
            Object o = readField(root, holder);
            if (o == null) continue;
            Object v = readField(o, name);
            if (v != null) return v;
        }
        return null;
    }

    private static Object readField(Object obj, String name) {
        if (obj == null) return null;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(obj);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 从 UrlModel 取第一个可用地址：优先 getUrlList()，退回内部 List 字段。 */
    private static String urlFromModel(Object model) {
        if (model == null) return null;
        if (model instanceof String) return (String) model;

        // 1) 未混淆的方法名
        for (String m : new String[]{"getUrlList", "getUrls", "getUrl"}) {
            try {
                Method mm = model.getClass().getMethod(m);
                Object r = mm.invoke(model);
                if (r instanceof List) {
                    for (Object o : (List<?>) r) {
                        if (o instanceof String && looksLikeUrl((String) o)) return (String) o;
                    }
                } else if (r instanceof String && looksLikeUrl((String) r)) {
                    return (String) r;
                }
            } catch (Throwable ignored) {
            }
        }

        // 2) 退回扫内部 List 字段（排除 audio 相关）
        for (Class<?> c = model.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fs;
            try {
                fs = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fs) {
                if (f.isSynthetic()) continue;
                String fn = f.getName().toLowerCase();
                if (fn.contains("audio")) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(model);
                } catch (Throwable t) {
                    continue;
                }
                if (v instanceof List) {
                    for (Object o : (List<?>) v) {
                        if (o instanceof String && looksLikeUrl((String) o)) return (String) o;
                    }
                } else if (v instanceof String && looksLikeUrl((String) v)) {
                    return (String) v;
                }
            }
        }
        return null;
    }

    /** 找图片地址（封面除外的第一张）。 */
    public static String image(Object root) {
        List<Candidate> out = new ArrayList<>();
        scan(root, out, 0, false);
        return best(out, false);
    }

    /** 找全部图片地址，按出现顺序去重。 */
    public static List<String> images(Object root) {
        List<Candidate> out = new ArrayList<>();
        scan(root, out, 0, false);
        List<String> urls = new ArrayList<>();
        for (Candidate c : out) {
            if (!urls.contains(c.url)) urls.add(c.url);
        }
        return urls;
    }

    /**
     * 视频标识。优先取 *UrlModel 的 uri 字段（未混淆），
     * 回落到从任意字符串里认 v0xxx 形态。
     */
    public static String videoId(Object root) {
        List<String> ids = new ArrayList<>();
        collectVideoIds(root, ids, 0);
        return ids.isEmpty() ? null : ids.get(0);
    }

    // ---------- 扫描 ----------

    /**
     * @param wantVideo true 收视频地址，false 收图片地址
     */
    private static void scan(Object obj, List<Candidate> out, int depth, boolean wantVideo) {
        if (obj == null || depth > MAX_DEPTH) return;

        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                if (f.isSynthetic()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(obj);
                } catch (Throwable t) {
                    continue;
                }
                if (v == null) continue;

                if (isUrlModel(v)) {
                    collectFromUrlModel(v, f.getName(), out, wantVideo);
                    continue;
                }
                if (v instanceof String) {
                    String s = (String) v;
                    if (looksLikeUrl(s) && matches(s, wantVideo)) {
                        out.add(new Candidate(s, scoreOf(s, null, f.getName(), wantVideo)));
                    }
                    continue;
                }
                if (v instanceof List) {
                    for (Object item : (List<?>) v) {
                        if (item == null) continue;
                        if (item instanceof String) {
                            String s = (String) item;
                            if (looksLikeUrl(s) && matches(s, wantVideo)) {
                                out.add(new Candidate(s, scoreOf(s, null, f.getName(), wantVideo)));
                            }
                        } else if (isHostObject(item)) {
                            scan(item, out, depth + 1, wantVideo);
                        }
                    }
                    continue;
                }
                if (isHostObject(v)) scan(v, out, depth + 1, wantVideo);
            }
        }
    }

    /**
     * 从 *UrlModel 里取地址。它内部装 URL 的 List 字段名也可能被混淆，
     * 所以不认名字，取第一个元素是 http 字符串的 List。
     * urlKey 字段名在实测中保住了，用它判画质。
     */
    private static void collectFromUrlModel(Object model, String fieldName,
                                            List<Candidate> out, boolean wantVideo) {
        String urlKey = null;
        List<String> urls = new ArrayList<>();

        for (Class<?> c = model.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                if (f.isSynthetic()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(model);
                } catch (Throwable t) {
                    continue;
                }
                if (v == null) continue;

                if (v instanceof String) {
                    String s = (String) v;
                    // urlKey 形如 v0d00fg..._h264_540p_1013069，本身不是地址
                    if (!looksLikeUrl(s) && s.contains("_") && urlKey == null) urlKey = s;
                    else if (looksLikeUrl(s)) urls.add(s);
                } else if (v instanceof List) {
                    for (Object item : (List<?>) v) {
                        if (item instanceof String && looksLikeUrl((String) item)) {
                            urls.add((String) item);
                        }
                    }
                }
            }
        }

        for (String u : urls) {
            if (!matches(u, wantVideo)) continue;
            int score = scoreOf(u, urlKey, fieldName, wantVideo);
            if (isVideoUrlModel(model)) score += 40;   // VideoUrlModel 比 UrlModel 更可能是播放地址
            out.add(new Candidate(u, score));
        }
    }

    private static void collectVideoIds(Object obj, List<String> out, int depth) {
        if (obj == null || depth > MAX_DEPTH || !out.isEmpty()) return;

        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                if (f.isSynthetic()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(obj);
                } catch (Throwable t) {
                    continue;
                }
                if (v == null) continue;

                if (v instanceof String) {
                    String s = (String) v;
                    if (looksLikeVideoId(s)) { out.add(s); return; }
                } else if (isHostObject(v)) {
                    collectVideoIds(v, out, depth + 1);
                    if (!out.isEmpty()) return;
                }
            }
        }
    }

    // ---------- 判定 ----------

    private static boolean isUrlModel(Object v) {
        return v != null && v.getClass().getSimpleName().endsWith("UrlModel");
    }

    private static boolean isVideoUrlModel(Object v) {
        return v != null && v.getClass().getSimpleName().startsWith("Video");
    }

    private static boolean isHostObject(Object v) {
        if (v == null) return false;
        String n = v.getClass().getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.");
    }

    private static boolean looksLikeUrl(String s) {
        return s != null && s.length() > 12 && s.startsWith("http");
    }

    /** videoId 形如 v0d00fg10000daba13fog65s0rgmr8g0 —— v + 数字 + 长串小写。 */
    private static boolean looksLikeVideoId(String s) {
        if (s == null || s.length() < 20 || s.length() > 64) return false;
        if (s.charAt(0) != 'v') return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
            if (!ok) return false;
        }
        return true;
    }

    /**
     * 视频特征。注意：**不能放 "tiktokcdn"** —— 图片与视频同域名，
     * 放进来会让所有图片 URL 同时命中 video。
     */
    private static final String[] VIDEO_HINTS = {
        "/play", ".mp4", "tos-cn-ve", "tos-ap", "aweme/v1/play", "/video/tos/",
        "mime_type=video", "/tos-alisg-ve-", "/tos-useast8-ve-"
    };
    /**
     * 图片特征。同样**不能放 "tiktokcdn"**。
     * v1.78 修复：原数组含 "tiktokcdn"，而实况项的动态部分与静态图同域名，
     * 导致 matches(u,false) 对 video_mp4 流也返回 true，
     * 「图N」被「图N动态」的地址顶替（三份真机日志 9/9 全部相同）。
     */
    private static final String[] IMAGE_HINTS = {
        ".jpeg", ".jpg", ".heic", ".webp", ".awebp", ".png",
        "/img/", "photomode-image", "tplv-", "/tos-alisg-i-", "/tos-maliva-"
    };

    /**
     * 视频流判据：mime_type=video_mp4 或 .mp4 后缀或 /video/tos/ 路径。
     * 单独抽出，供 matches() 双向排除。
     */
    private static boolean isVideoStream(String u) {
        return u.contains("mime_type=video")
                || u.contains(".mp4")
                || u.contains("/video/tos/")
                || u.contains("aweme/v1/play")
                || u.contains("/play?");
    }

    /** URL 属于视频还是图片，按内容判断而非字段名。 */
    private static boolean matches(String url, boolean wantVideo) {
        String u = url.toLowerCase(Locale.ROOT);
        boolean stream = isVideoStream(u);

        if (wantVideo) {
            // 要视频：必须像视频流，且不能是明确的静态图后缀
            if (!containsAny(u, VIDEO_HINTS) && !stream) return false;
            return !u.contains(".jpeg") && !u.contains(".heic") && !u.contains(".webp");
        }
        // 要图片：先硬性排除视频流 —— 这是 v1.78 的关键修复。
        // 实况项的静态图与动态视频同域名，仅靠域名无法区分。
        if (stream) return false;
        return containsAny(u, IMAGE_HINTS);
    }

    private static boolean containsAny(String s, String[] keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    /**
     * 打分。分越高越先用。
     * urlKey 里的编码与分辨率信息比字段名可靠 —— 实测 urlKey 形如
     * v0d00fg10000daba13fog65s0rgmr8g0_h264_540p_1013069
     */
    private static int scoreOf(String url, String urlKey, String fieldName, boolean wantVideo) {
        int score = 0;
        String key = (urlKey == null ? "" : urlKey.toLowerCase(Locale.ROOT));
        String u = url.toLowerCase(Locale.ROOT);
        String f = (fieldName == null ? "" : fieldName.toLowerCase(Locale.ROOT));

        // 分辨率
        if (key.contains("1080p") || u.contains("1080p")) score += 30;
        else if (key.contains("720p") || u.contains("720p")) score += 20;
        else if (key.contains("540p") || u.contains("540p")) score += 10;

        // 编码：bytevc1 是 h265，同画质体积更小
        if (key.contains("bytevc1") || u.contains("bytevc1")) score += 8;
        else if (key.contains("h264")) score += 4;

        // 名字侥幸没被混淆时的加成
        if (f.contains("playaddr") || f.contains("play_addr")) score += 25;
        // ❌ 旧版无条件 +5。对视频合理，但**图集的 downloadUrlList 恰恰是带水印那一路**，
        // urlList 才是干净的 —— 这个 +5 让选取器优先挑了带水印版本，就是"照片有水印"的根因。
        if (f.contains("download")) score += wantVideo ? 5 : -70;
        // 图片场景给 urlList 正分，明确偏向干净那路
        if (!wantVideo && (f.contains("urllist") || f.contains("url_list"))) score += 30;
        // 封面明确降权：cover 字段名实测未混淆
        if (f.contains("cover") || f.contains("thumb") || f.contains("dynamic")) score -= 60;
        return score;
    }

    /** 挑最优。preferSmall 时把分辨率打分取反。 */
    private static String best(List<Candidate> list, boolean preferSmall) {
        Candidate hit = null;
        for (Candidate c : list) {
            int score = preferSmall ? -c.score : c.score;
            if (hit == null || score > (preferSmall ? -hit.score : hit.score)) hit = c;
        }
        return hit == null ? null : hit.url;
    }
}
