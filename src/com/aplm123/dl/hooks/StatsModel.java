package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 作品统计与元信息。对应 参考实现「视频信息」面板要显示的那几项：
 * 发布地址 / 发布时间 / 视频时长 / 点赞 / 评论 / 收藏 / 分享。
 *
 * ⚠️ 字段名**尚未经真机实证**。这些不像 playAddr 那样有 dump 依据，
 * 所以全部走多候选名 + 取不到返回 null，由 UI 显示「-」。
 * v1.8 已在诊断报告里加了「作品字段转储」节，拿到真机日志后
 * 把这里的候选名收敛成确定值 —— 在那之前不写死任何一个。
 *
 * 命名规律沿用其他模型：Java 字段 camelCase，@SerializedName snake_case，
 * 反射读的是字段名，故 camelCase 排在前面。
 */
public final class StatsModel {
    private StatsModel() {}

    /** Aweme.statistics，统计数都挂在它下面。 */
    private static Object stats(Object aweme) {
        return Refl.field(aweme, "statistics", "statis");
    }

    /** -1 表示读不到，UI 据此显示「-」而不是「0」——两者含义完全不同。 */
    private static long num(Object obj, String... names) {
        Object v = Refl.field(obj, names);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong((String) v); } catch (Throwable ignored) { }
        }
        return -1L;
    }

    public static long diggCount(Object aweme) {
        return num(stats(aweme), "diggCount", "digg_count");
    }

    public static long commentCount(Object aweme) {
        return num(stats(aweme), "commentCount", "comment_count");
    }

    /** 收藏。新版叫 collect，老版可能是 favorite。 */
    public static long collectCount(Object aweme) {
        long n = num(stats(aweme), "collectCount", "collect_count");
        return n >= 0 ? n : num(stats(aweme), "favoriteCount", "favorite_count");
    }

    public static long shareCount(Object aweme) {
        return num(stats(aweme), "shareCount", "share_count");
    }

    public static long playCount(Object aweme) {
        return num(stats(aweme), "playCount", "play_count");
    }

    /**
     * 视频时长，毫秒。两处都试：
     *   Aweme.duration      —— 部分分支直接挂在顶层
     *   Aweme.video.duration
     */
    public static long durationMs(Object aweme) {
        long d = num(aweme, "duration");
        if (d > 0) return d;
        return num(Refl.field(aweme, "video"), "duration", "videoLength");
    }

    /**
     * 发布时间。用**秒**级 epoch（createTime），不是毫秒 ——
     * 直接当毫秒用会算出 1970 年。
     */
    public static long createTimeMs(Object aweme) {
        long t = num(aweme, "createTime", "create_time");
        if (t <= 0) return -1L;
        // 10 位是秒，13 位是毫秒；按量级判断而不是猜
        return t < 100000000000L ? t * 1000L : t;
    }

    /**
     * 发布地址（IP 归属地）。
     *
     * ⚠️ 这一项最不确定。归属地是较新加的功能，字段名可能是
     * ipAttribution / distributeCityName / cityName / district 之一，
     * 也可能挂在某个子对象上。这里按候选名逐个试，全落空返回 null。
     * 真机字段转储日志出来后收敛。
     */
    public static String ipLocation(Object aweme) {
        String s = Refl.string(aweme,
                // 中文展示字段优先：宿主若已本地化，直接显示“湖南 长沙”等文本。
                "ipAttributionChinese", "ip_attribution_chinese",
                "ipAttributionCn", "ip_attribution_cn",
                "locationText", "location_text", "locationDesc", "location_desc",
                "distributeCityName", "distribute_city_name",
                "ipAttribution", "ip_attribution",
                "cityName", "city_name",
                "district", "region", "locationName", "location_name");
        if (s != null) return s;
        // 有些分支把它塞在 anchorInfo / extra 之类的子对象里
        for (String holder : new String[]{"anchorInfo", "extra", "aiRelatedInfo", "textExtra"}) {
            String v = Refl.string(Refl.field(aweme, holder),
                    "ipAttributionChinese", "ip_attribution_chinese",
                    "ipAttributionCn", "ip_attribution_cn",
                    "locationText", "location_text", "locationDesc", "location_desc",
                    "ipAttribution", "ip_attribution",
                    "cityName", "city_name", "district", "region");
            if (v != null) return v;
        }
        return null;
    }

    // ---------- 格式化 ----------

    /** 统计数。-1 显示「-」，与真实的 0 区分开。 */
    public static String countText(long n) {
        if (n < 0) return "-";
        if (n < 10000) return String.valueOf(n);
        if (n < 100000000L) return String.format(Locale.US, "%.1f万", n / 10000d);
        return String.format(Locale.US, "%.1f亿", n / 100000000d);
    }

    /** 时长：9分50秒 / 50秒。 */
    public static String durationText(Object aweme) {
        long ms = durationMs(aweme);
        if (ms <= 0) return "-";
        long sec = ms / 1000;
        if (sec < 60) return sec + "秒";
        return (sec / 60) + "分" + (sec % 60) + "秒";
    }

    public static String createTimeText(Object aweme) {
        long ms = createTimeMs(aweme);
        if (ms <= 0) return "-";
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ms));
        } catch (Throwable t) {
            return "-";
        }
    }

    public static String ipLocationText(Object aweme) {
        String s = ipLocation(aweme);
        return (s == null || s.isEmpty()) ? "-" : s;
    }
}
