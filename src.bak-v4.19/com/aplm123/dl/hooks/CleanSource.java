package com.aplm123.dl.hooks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CleanSource —— 无水印地址的来源与匹配（v5.2）
 *
 * ===== 真机实测的两套 URL 体系 =====
 *
 *   ① CDN 系（候选列表里）
 *      https://v16m.tiktokcdn-us.com/<hash>/<hash>/video/tos/alisg/tos-alisg-pv-0037/<obj>/?a=1233&bt=12177&…&mime_type=video_mp4
 *      区分水印靠 **ratio 参数**：ratio=default 无水印
 *
 *   ② API 系（下载收口收到的）
 *      https://api16-normal-useast8.tiktokv.us/aweme/v1/play/?video_id=v14044g50000…&line=0&watermark=1&logo_name=tiktok_end_sonic&source=FEED&file_id=…&item_id=…
 *      区分水印靠 **watermark 参数**：watermark=0 无水印
 *
 * 实测候选列表里同时存在 watermark=0 与 watermark=1 两条
 * → 宿主自己就用 watermark 做判据，这是主判据。
 *
 * ===== 匹配策略（按可信度）=====
 *
 *   1. video_id 精确匹配：API 系 URL 带 video_id=，直接换同 id 但 watermark=0 的
 *      —— 最可靠，不依赖网络
 *   2. item_id 匹配：API 系 URL 带 item_id=，同上
 *   3. 资源身份匹配：CDN 系之间靠「CDN 家族 + 目录段」对上
 *   4. 参数改写派生：把 watermark 改 0 / ratio 改 default
 *      —— 兜底，实测宿主自己就是这么干的
 *
 * 找不到就返回 null，调用方原样放行，绝不猜。
 */
public final class CleanSource {

    /** 已知的无水印地址（宿主算出来的那条优先）。 */
    private static final List<String> KNOWN =
            Collections.synchronizedList(new ArrayList<String>());

    private static volatile long knownAt;

    public static volatile int picks, misses;
    public static volatile String lastNote = "-";
    public static volatile String matchBy = "-";

    private CleanSource() {}

    /* ---------- 登记 ---------- */

    public static void register(String url) {
        if (url == null || url.isEmpty()) return;
        synchronized (KNOWN) {
            // 换作品就换一批：资源目录不同就清空
            if (!KNOWN.isEmpty() && !sameWork(KNOWN.get(0), url)) {
                KNOWN.clear();
            }
            if (!KNOWN.contains(url)) KNOWN.add(url);
        }
        knownAt = System.currentTimeMillis();
    }

    public static void clear() {
        synchronized (KNOWN) {
            KNOWN.clear();
        }
        knownAt = 0;
    }

    public static boolean hasKnown() {
        return !KNOWN.isEmpty();
    }

    /**
     * 给一个「可能是带水印的」地址，找出对应的无水印地址。
     * 返回 null 表示找不到 —— 调用方必须原样放行。
     */
    public static String pick(String url) {
        if (url == null || url.isEmpty()) return null;
        if (DownloadGate.isClean(url)) return url;

        // ① video_id 精确匹配（API 系最可靠）
        String vid = param(url, "video_id=");
        if (vid != null) {
            String hit = findKnown("video_id=" + vid);
            if (hit != null) return finish(hit, "video_id 匹配");
        }

        // ② item_id 匹配
        String iid = param(url, "item_id=");
        if (iid != null) {
            String hit = findKnown("item_id=" + iid);
            if (hit != null) return finish(hit, "item_id 匹配");
        }

        // ③ 资源身份匹配（CDN 系之间）
        synchronized (KNOWN) {
            for (String k : KNOWN) {
                if (DownloadGate.isClean(k) && sameResource(url, k)) {
                    return finish(k, "资源身份匹配");
                }
            }
        }

        // ④ 参数改写派生（兜底 —— 与宿主自己的做法等价）
        String derived = derive(url);
        if (derived != null && !derived.equals(url)) {
            return finish(derived, "参数改写");
        }

        misses++;
        lastNote = "未命中";
        return null;
    }

    private static String finish(String url, String how) {
        picks++;
        lastNote = "命中";
        matchBy = how;
        return url;
    }

    /** 在已知表里找含该子串且确实无水印的那条。 */
    private static String findKnown(String needle) {
        synchronized (KNOWN) {
            for (String k : KNOWN) {
                if (k.contains(needle) && DownloadGate.isClean(k)) return k;
            }
            // 已知表里没有完全无水印的，退一步：含该 id 的任何条目
            for (String k : KNOWN) {
                if (k.contains(needle)) return k;
            }
        }
        return null;
    }

    /**
     * 参数改写派生 —— 与宿主自身逻辑等价。
     *
     *   API 系：watermark=1 → watermark=0
     *   CDN 系：ratio=xxx   → ratio=default（没有就追加）
     *
     * 只在确实像视频流时才派生，避免给音频/封面瞎加参数。
     */
    private static String derive(String url) {
        if (!looksLikeVideo(url)) return null;

        // API 系：watermark 参数
        //
        // ★ v4.12 修：原先只判断 watermark= 后**一位**，遇到 `watermark=01`
        //   这类多字符值判不出来（第一位是 0，条件 charAt=='1' 不成立，
        //   于是不派生干净地址 → 跳过覆写 → 水印保留）。
        //   现在取完整值，只要含 '1' 就改写为 watermark=0。
        String wm = com.aplm123.dl.hooks.DownloadGate.param(url, "watermark");
        if (wm != null && wm.indexOf('1') >= 0) {
            int wi = url.indexOf("watermark=");
            int end = wi + "watermark=".length();
            while (end < url.length() && url.charAt(end) != '&' && url.charAt(end) != '#') end++;
            return url.substring(0, wi) + "watermark=0" + url.substring(end);
        }

        // CDN 系：ratio 参数
        int ri = url.indexOf("ratio=");
        if (ri >= 0) {
            int j = url.indexOf('&', ri);
            String head = url.substring(0, ri);
            String tail = (j < 0) ? "" : url.substring(j);
            String out = head + "ratio=default" + tail;
            return out.equals(url) ? null : out;
        }

        // 都没有：如果是 API 系 play 地址就补 watermark=0，否则补 ratio=default
        if (url.contains("aweme/v1/play")) {
            char sep = url.indexOf('?') < 0 ? '?' : '&';
            return url + sep + "watermark=0";
        }
        char sep = url.indexOf('?') < 0 ? '?' : '&';
        return url + sep + "ratio=default";
    }

    private static boolean looksLikeVideo(String u) {
        if (u == null) return false;
        String s = u.toLowerCase(java.util.Locale.ROOT);
        if (s.contains(".mp3") || s.contains(".m4a") || s.contains(".aac")
                || s.contains(".opus") || s.contains(".weba")
                || s.contains(".jpeg") || s.contains(".jpg") || s.contains(".webp")) {
            return false;
        }
        return s.contains("/video/tos/") || s.contains("aweme/v1/play")
                || s.contains("mime_type=video_mp4") || s.contains(".mp4");
    }

    /* ---------- 工具 ---------- */

    /** 取 URL 里某个参数的值（到 & 或串尾为止）。 */
    private static String param(String url, String key) {
        int i = url.indexOf(key);
        if (i < 0) return null;
        int s = i + key.length();
        int e = url.indexOf('&', s);
        if (e < 0) e = url.length();
        return s < e ? url.substring(s, e) : null;
    }

    private static boolean sameWork(String a, String b) {
        String ia = param(a, "item_id=");
        String ib = param(b, "item_id=");
        if (ia != null && ia.equals(ib)) return true;
        String va = param(a, "video_id=");
        String vb = param(b, "video_id=");
        if (va != null && va.equals(vb)) return true;
        return sameResource(a, b);
    }

    static boolean sameResource(String a, String b) {
        String pa = path(a), pb = path(b);
        if (pa == null || pb == null) return false;
        String da = dir(pa), db = dir(pb);
        if (da == null || db == null || !da.equals(db)) return false;
        String ha = fam(host(a)), hb = fam(host(b));
        return ha != null && ha.equals(hb);
    }

    private static String host(String u) {
        try { return new java.net.URL(u).getHost(); } catch (Throwable t) { return null; }
    }

    private static String path(String u) {
        try { return new java.net.URL(u).getPath(); } catch (Throwable t) { return null; }
    }

    private static String dir(String p) {
        if (p == null) return null;
        int i = p.lastIndexOf('/');
        return i <= 0 ? p : p.substring(0, i);
    }

    private static String fam(String h) {
        if (h == null) return null;
        int i = h.indexOf(".tiktokcdn");
        return i < 0 ? h : h.substring(i + 1);
    }

    public static String dump() {
        StringBuilder b = new StringBuilder("无水印源: ");
        if (KNOWN.isEmpty()) {
            b.append("（未登记）");
        } else {
            long age = knownAt == 0 ? -1 : (System.currentTimeMillis() - knownAt);
            b.append(KNOWN.size()).append(" 条，").append(age).append("ms 前");
            synchronized (KNOWN) {
                for (int i = 0; i < KNOWN.size() && i < 3; i++) {
                    b.append("\n    #").append(i).append(' ')
                     .append(clip(KNOWN.get(i), 180));
                }
            }
        }
        b.append(" | pick ").append(picks).append(" 次/落空 ").append(misses)
         .append(" | ").append(lastNote).append(" | 方式 ").append(matchBy);
        return b.toString();
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
