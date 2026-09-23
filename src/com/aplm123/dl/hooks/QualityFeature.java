package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * QualityFeature —— 画质自动选最高 / 强制 H.264（v4.11 新功能）
 *
 * ===== 反编译依据（46.8.3 <=> 47.0.15 双版本核对）=====
 *
 *   VideoUrlModel.getBitRate() : List<BitRate>     // 两版本一致
 *
 *   BitRate（feed/model，字段未混淆，两版本完全一致）：
 *     public int      bitRate       // 码率 bps  <- 排序取最大
 *     public int      isBytevc1     // 0=H.264, 1=H.265
 *     public int      qualityType   // 画质档位
 *     public String   gearName      // 档位名
 *     public UrlModel playAddr      // ★该档位自带播放地址
 *     public String   format / fps
 *
 *   Video.getPlayAddrH264() : VideoUrlModel   // 46: 行187985 / 47: 行2330
 *   Video.getH264PlayAddr() : VideoUrlModel   // 服务端直供 h264 字段
 *
 * ===== 策略 =====
 *   画质自动最高：从 bitRateList 里按 bitRate 降序，取第一条有地址的。
 *   强制 H.264  ：优先选 isBytevc1==0 的档位；再不行用 getH264PlayAddr()。
 *
 * 注意：本类只**提供选择**，真正的替换由 DownloadProtocolHook 消费。
 */
public final class QualityFeature {

    private static final String TAG = "aplm-dl/qual";

    /** 画质偏好：0=自动最高（默认）, 1=省流最小, 2=只 H.264 */
    public static final int MODE_BEST   = 0;
    public static final int MODE_SMALL  = 1;
    public static final int MODE_H264   = 2;

    public static volatile int mode = MODE_BEST;
    public static volatile String lastNote = "-";

    private QualityFeature() {}

    public static void install(ClassLoader cl) {
        lastNote = "已安装（mode=" + mode + "）";
        XposedBridge.log(TAG + ": " + lastNote);
    }

    /**
     * 按当前 mode 从作品的 bitRateList 里挑一条。
     * 返回 null 表示没有可用档位（调用方回落到原有逻辑）。
     */
    public static String pick(Object aweme) {
        try {
            Object video = Refl.field(aweme, "video");
            if (video == null) { lastNote = "无 video"; return null; }

            // 强制 H.264 模式：先试服务端直供的 h264 字段
            if (mode == MODE_H264) {
                String h = fromGetter(video, "getH264PlayAddr");
                if (h != null) { lastNote = "H264: h264PlayAddr 字段"; return h; }
            }

            List<?> brs = Refl.list(video, "bitRate", "bit_rate");
            if (brs == null || brs.isEmpty()) {
                lastNote = "无 bitRateList";
                return null;
            }

            Object best = null;
            int bestRate = -1;
            int bestSmall = Integer.MAX_VALUE;

            for (Object b : brs) {
                if (b == null) continue;

                // 强制 H.264：跳过 bytevc1==1 的档
                if (mode == MODE_H264) {
                    Object bc = Refl.field(b, "isBytevc1", "is_bytevc1");
                    if (bc instanceof Integer && ((Integer) bc) == 1) continue;
                }

                Object u = Refl.field(b, "playAddr", "play_addr");
                String url = (u == null) ? null : UrlFinder.video(u, false);
                if (url == null) continue;

                Object rateObj = Refl.field(b, "bitRate", "bit_rate");
                int rate = (rateObj instanceof Integer) ? (Integer) rateObj
                         : (rateObj instanceof Long) ? ((Long) rateObj).intValue() : 0;

                if (mode == MODE_SMALL) {
                    if (rate > 0 && rate < bestSmall) { bestSmall = rate; best = b; }
                } else {
                    if (rate > bestRate) { bestRate = rate; best = b; }
                }
            }

            if (best == null) { lastNote = "档位均无可用地址"; return null; }

            Object u = Refl.field(best, "playAddr", "play_addr");
            String url = UrlFinder.video(u, false);
            Object g = Refl.field(best, "gearName", "gear_name");
            Object bc = Refl.field(best, "isBytevc1", "is_bytevc1");
            String gear = (g instanceof String) ? (String) g : "?";
            int codec = (bc instanceof Integer) ? (Integer) bc : -1;
            lastNote = "选中 " + gear + " " + bestRate + "bps codec=" + (codec == 0 ? "H264" : codec == 1 ? "H265" : "?");
            return url;
        } catch (Throwable t) {
            lastNote = "异常 " + t.getClass().getSimpleName();
            return null;
        }
    }

    /** 调 Video 上的无参 getter，返回其 UrlModel 里的地址。 */
    private static String fromGetter(Object video, String name) {
        try {
            java.lang.reflect.Method m = null;
            for (Class<?> c = video.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                try { m = c.getDeclaredMethod(name); break; }
                catch (NoSuchMethodException ignored) { }
            }
            if (m == null) return null;
            m.setAccessible(true);
            Object v = m.invoke(video);
            return (v == null) ? null : UrlFinder.video(v, false);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String dump() {
        String m = mode == MODE_BEST ? "自动最高" : mode == MODE_SMALL ? "省流最小" : "仅H.264";
        return "画质 mode=" + m + " | " + lastNote;
    }
}
