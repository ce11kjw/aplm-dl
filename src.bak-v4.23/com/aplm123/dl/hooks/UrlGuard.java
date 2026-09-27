package com.aplm123.dl.hooks;

import java.util.ArrayList;
import java.util.List;

/**
 * UrlGuard —— URL 换源时的**鉴权参数保护**（v4.13）
 *
 * ===== 真机故障（v4.11/v4.12）=====
 *
 *   现象：下载下来的视频**全部花屏、无法播放**。
 *
 *   诊断实证（diag 20:45:14）：
 *
 *     原始地址（可正常播放，签名完整）
 *       .../aweme/v1/play/?faid=1233&file_id=v29025g50000dan0difog65t4d1dnvs0
 *         &is_play_url=1&item_id=7687089212159544597&line=0
 *         &pt=dGlrdG9rLmZlZWQuZnlwX2FwaSYvYXdlbWUvdjIvZmVlZC8m...    ← base64 票据
 *         &signaturev3=dmlkZW9faWQ7ZmlsZV9pZDtpdGVtX2lkLjM4ZDA0Yzk0... ← 签名
 *         &source=FEED&video_id=v24025gl0000d9j09t7og65gpqk07ug0
 *
 *     模块改写后（花屏）
 *       .../aweme/v1/play/?video_id=v29025g50000dan0difog65t4d1dnvs0
 *         &line=0&watermark=0&logo_name=tiktok_m&source=FEED
 *         &file_id=v29025g50000dan0difog65t4d1dnvs0&item_id=7687...
 *         ↑↑ pt 没了、signaturev3 没了
 *
 *   根因：`AwemeModel.videoCandidates()` 首条取的是
 *   `video.downloadNoWatermarkAddr` —— **宿主存的裸地址，天生不带播放签名**。
 *   我们拿这条裸地址去顶替原本**签名完整**的地址
 *   → 播放器侧签名校验失败 → 按不可用流处理 → **花屏**。
 *
 * ===== v4.13 修法：先原地改参数，万不得已才换源 =====
 *
 *   策略优先级（越靠前越安全）：
 *
 *     ①【原地改参数】★ 首选
 *        原地址本身带完整签名，只是 watermark=1 / ratio≠default。
 *        那就**只改这一个参数值**，URL 其余部分（含 pt / signaturev3）一字不动。
 *        → 签名保持有效，零风险。
 *
 *     ②【换源 + 移植签名】
 *        必须换 host 时，把原地址的鉴权参数整体搬到新地址上，
 *        拼出一份"签名完整的无水印地址"。
 *
 *     ③【拒绝替换】
 *        既改不了参数、又移植不了签名 → 返回 null，调用方**原样放行**。
 *        ★ 宁可留水印（用户能看），也绝不交出花屏文件。
 *
 * ===== 教训 =====
 *   无鉴权签名的"无水印裸地址"不能直接拿来用。
 *   字节的 play 接口是要验签的，签名一丢，文件下载能完成但内容不可播。
 */
public final class UrlGuard {

    /** 参与搬运的鉴权类参数。 */
    private static final String[] AUTH_KEYS = {
            "pt", "signaturev3", "signature", "sig", "sk",
            "x-expires", "x-signature", "expire", "expires", "token"
    };

    /** 统计。 */
    public static volatile int inplaceHit;      // ① 原地改参数成功
    public static volatile int swapHit;         // ② 换源+移植签名成功
    public static volatile int rejected;        // ③ 拒绝替换
    public static volatile String lastNote = "-";

    private UrlGuard() {}

    /* ================= 鉴权判定 ================= */

    /**
     * 是否自带播放鉴权签名。
     *
     * ★ v4.13 修正：不能只认 query 参数！
     *
     *   真机实测换来的教训：
     *     旧版只看 pt= / signature= 这些 query 参数，
     *     但**CDN 系地址的鉴权在 URL 路径段里**，
     *     结果把正常可播放地址全判成"裸地址"拒收了
     *     —— 诊断实证："登记 0 条有签名候选，拒收裸地址 7 条"。
     *
     *   现在分三种情况都算有鉴权：
     *     ① query 里有 pt= / signature=
     *     ② CDN 路径里有签名段（urlList 里的 uri 本身就是签名后的）
     *     ③ 域名属于字节 CDN 白名单（tiktokcdn / tiktokv 等）
     */
    public static boolean hasAuth(String url) {
        if (url == null || url.isEmpty()) return false;

        // ① query 里的签名参数
        for (String k : AUTH_KEYS) {
            String v = DownloadGate.param(url, k);
            if (v != null && v.length() >= 8) return true;
        }

        String lower = url.toLowerCase(java.util.Locale.ROOT);

        // ② 路径里的签名段：aweme/v1/play 这类在 URL 上就带鉴权
        if (lower.contains("aweme/v1/play") || lower.contains("aweme/v2/play")) return true;

        // ③ 字节 CDN 白名单：这些 host 下的 /video/tos/ 路径本身就是签名过的
        if (lower.contains("tiktokcdn") || lower.contains("tiktokv.")
                || lower.contains("byteoversea") || lower.contains("ibytedtos")
                || lower.contains("muscdn") || lower.contains("tiktokcdn-us")) {
            if (lower.contains("/video/tos/") || lower.contains("/tos/")) return true;
        }

        return false;
    }

    /** 原地址里有哪些鉴权参数（用于日志）。 */
    public static String authKeys(String url) {
        StringBuilder sb = new StringBuilder();
        for (String k : AUTH_KEYS) {
            if (DownloadGate.param(url, k) != null) {
                if (sb.length() > 0) sb.append(',');
                sb.append(k);
            }
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    /* ================= ① 原地改参数 ================= */

    /**
     * ★ 只替换 URL 里某个参数的**值**，其余字节一字不动。
     * 保签名、保顺序、保编码。找不到该参数返回 null。
     */
    public static String setParam(String url, String key, String value) {
        if (url == null) return null;
        int i = url.indexOf(key + "=");
        if (i < 0) return null;
        // 确保是参数名边界（不是 xxwatermark=）
        if (i > 0) {
            char prev = url.charAt(i - 1);
            if (prev != '?' && prev != '&') return null;
        }
        int vs = i + key.length() + 1;
        int ve = vs;
        while (ve < url.length() && url.charAt(ve) != '&' && url.charAt(ve) != '#') ve++;
        String old = url.substring(vs, ve);
        if (old.equals(value)) return null;             // 本来就对，不用改
        return url.substring(0, vs) + value + url.substring(ve);
    }

    /**
     * ★ 总入口：把原地址变成无水印地址，**尽量不动 URL 结构**。
     *
     * @param original 宿主交下来的原始地址（签名完整）
     * @param clean    我们找到的"无水印参考地址"（可能是裸地址）
     * @return 可用的无水印地址；null = 无法安全替换，调用方原样放行
     */
    public static String resolve(String original, String clean) {
        if (original == null || original.isEmpty()) return null;

        // 已经干净 → 不动
        if (DownloadGate.isClean(original) && !DownloadGate.isWatermarked(original)) {
            lastNote = "原地址已无水印";
            return null;
        }

        // ---------- ① 原地改参数（首选） ----------
        String wm = DownloadGate.param(original, "watermark");
        if (wm != null && wm.indexOf('1') >= 0) {
            String r = setParam(original, "watermark", "0");
            if (r != null) {
                inplaceHit++;
                lastNote = "原地 watermark " + wm + "->0（签名保留）";
                return r;
            }
        }
        String ratio = DownloadGate.param(original, "ratio");
        if (ratio != null && !"default".equals(ratio)) {
            String r = setParam(original, "ratio", "default");
            if (r != null) {
                inplaceHit++;
                lastNote = "原地 ratio " + ratio + "->default（签名保留）";
                return r;
            }
        }

        // ---------- ② 换源 + 移植签名 ----------
        if (clean != null && !clean.isEmpty() && !clean.equals(original)) {
            if (hasAuth(clean)) {
                swapHit++;
                lastNote = "换源（clean 自带签名）";
                return clean;
            }
            // clean 是裸地址 → 把原地址的签名搬过去
            String grafted = graft(original, clean);
            if (hasAuth(grafted)) {
                swapHit++;
                lastNote = "换源+移植签名 " + authKeys(original);
                return grafted;
            }
        }

        // ---------- ③ 拒绝替换 ----------
        rejected++;
        lastNote = "无安全替换方案，原样放行（防花屏）";
        return null;
    }

    /* ================= ② 签名移植 ================= */

    private static String graft(String from, String to) {
        if (from == null || to == null) return to;
        if (!hasAuth(from)) return to;

        List<String> add = new ArrayList<String>();
        for (String k : AUTH_KEYS) {
            if (DownloadGate.param(to, k) != null) continue;      // 新地址已有 → 不覆盖
            String v = DownloadGate.param(from, k);
            if (v != null && !v.isEmpty()) add.add(k + "=" + v);
        }
        if (add.isEmpty()) return to;

        StringBuilder sb = new StringBuilder(to);
        char sep = to.indexOf('?') < 0 ? '?' : '&';
        for (String kv : add) {
            char last = sb.charAt(sb.length() - 1);
            if (last != '?' && last != '&') sb.append(sep);
            sb.append(kv);
            sep = '&';
        }
        return sb.toString();
    }

    public static String dump() {
        return "原地改参数 " + inplaceHit + " | 换源移植 " + swapHit
                + " | 拒绝替换 " + rejected + " | " + lastNote;
    }
}
