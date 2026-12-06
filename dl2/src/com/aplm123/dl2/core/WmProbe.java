package com.aplm123.dl2.core;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;

import java.io.File;

/**
 * ★★★ v2 新增能力：**真的判断一条视频有没有水印**。
 *
 * ===== 为什么必须要它 =====
 * 调研发现：TikTok 的 playAddr / downloadAddr / downloadNoWatermarkAddr
 * **字段名与内容没有稳定映射**：
 *   - Downer 说 playAddr 干净、downloadAddr 带水印
 *   - curl-x 说 CDN 上有两份编码
 *   - DEV.to 说有时反过来
 * 用户实测也印证了：`downloadNoWatermarkAddr` 和 `downloadAddr` 的 URL
 * **hash 完全相同**（就是同一个文件）。
 *
 * ⇒ 结论：**不能猜字段，必须验证实际画面。**
 *
 * ===== 怎么判断 =====
 * TikTok 水印在画面**右下角**，是 @用户名 + logo 的组合。
 * 取视频第 1 秒的一帧，比对右下角区域与左上角区域的差异：
 *   - 有水印：右下角有明显的亮色高对比像素聚集
 *   - 无水印：两边统计特征接近
 *
 * 这个方法不依赖水印的**具体内容**，只依赖"右下角有额外叠加物"这一事实，
 * 所以 TikTok 改水印样式也不影响。
 */
public final class WmProbe {

    private static final String TAG = "probe";

    /** 检测结果。 */
    public static final class Result {
        public final boolean hasWatermark;
        /** 置信度 0~1，越高越确定。 */
        public final float confidence;
        /** 右下角与左上角的差异值原始数据，供诊断。 */
        public final float rightBottomScore;
        public final float leftTopScore;

        Result(boolean wm, float conf, float rb, float lt) {
            hasWatermark = wm; confidence = conf;
            rightBottomScore = rb; leftTopScore = lt;
        }

        @Override public String toString() {
            return (hasWatermark ? "有水印" : "干净")
                    + " (置信 " + String.format("%.2f", confidence)
                    + ", 右下=" + String.format("%.1f", rightBottomScore)
                    + ", 左上=" + String.format("%.1f", leftTopScore) + ")";
        }
    }

    private WmProbe() {}

    /**
     * 检测本地视频文件。
     * @return null 表示无法检测（文件坏、无解码器等）
     */
    public static Result check(File video) {
        if (video == null || !video.exists() || video.length() < 1024) return null;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(video.getAbsolutePath());
            // 取第 1 秒：避开片头可能的黑帧/纯色帧
            Bitmap f = r.getFrameAtTime(1000_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (f == null) {
                f = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            }
            if (f == null) return null;
            try {
                return analyze(f);
            } finally {
                f.recycle();
            }
        } catch (Throwable t) {
            L.e(TAG, "check failed", t);
            return null;
        } finally {
            try { r.release(); } catch (Throwable ignored) { }
        }
    }

    /**
     * 分析一帧：比较右下角与左上角的"高对比亮点密度"。
     *
     * 水印是白色描边文字，特征：局部亮度高、与背景反差大。
     * 我们统计该区域里"亮度显著高于邻域"的像素占比。
     */
    private static Result analyze(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 64 || h < 64) return null;

        // 水印区域：右下角 (宽 42% × 高 14%)，抖音/抖音国际版都在这一带
        int rw = (int) (w * 0.42f), rh = (int) (h * 0.14f);
        int rbX = w - rw, rbY = h - rh;
        // 对照区域：左上角同尺寸（通常无叠加物）
        int ltX = 0, ltY = 0;

        float rb = highContrastDensity(bmp, rbX, rbY, rw, rh);
        float lt = highContrastDensity(bmp, ltX, ltY, rw, rh);

        // 水印会让右下角的高对比像素明显多于左上角
        float diff = rb - lt;
        boolean wm = diff > 0.035f;      // 经验阈值，3.5 个百分点
        float conf = Math.min(1f, Math.abs(diff) / 0.12f);

        return new Result(wm, conf, rb * 100f, lt * 100f);
    }

    /**
     * 统计区域内"亮度显著高于同行邻域"的像素占比（‰→%）。
     * 用相邻像素亮度差，而不是绝对亮度 —— 这样深色视频上的白字也能抓到。
     */
    private static float highContrastDensity(Bitmap bmp, int x0, int y0, int w, int h) {
        int step = Math.max(2, w / 40);      // 抽样步长，控制耗时
        int total = 0, hits = 0;
        for (int y = y0; y < y0 + h && y < bmp.getHeight(); y += step) {
            for (int x = x0 + step; x < x0 + w && x < bmp.getWidth(); x += step) {
                int c = bmp.getPixel(x, y);
                int px = bmp.getPixel(x - step, y);
                int lum = lum(c), plum = lum(px);
                total++;
                // 亮于左邻 45 以上 → 判为高对比边缘（水印描边特征）
                if (lum - plum > 45) hits++;
            }
        }
        return total == 0 ? 0f : (hits * 100f / total);
    }

    private static int lum(int color) {
        int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }
}
