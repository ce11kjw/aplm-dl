package com.aplm123.dl.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * v1.34：注入时把原生图标 View 渲染成 Bitmap 复用 —— 质感与原生像素一致。
 *
 * 为什么不用 getDrawable：真机诊断子树显示原生图标是 TuxIconView（自定义 View），
 * 不是 ImageView，取不到 Drawable。但任何 View 都能 draw(Canvas) 画进 Bitmap，
 * 注入那一刻面板就在屏幕上，尺寸/配色/主题都是现成的。
 *
 * 风险：硬件层 View 可能画空 —— blank() 采样判掉，交调用方回落手绘。
 */
public final class NativeCapture {

    /** 从原生行量出的尺寸与配色。ok=false 表示没量到，用默认值。 */
    public static final class Style {
        public int iconSizePx;
        public int labelPx;
        public int labelColor;
        public int rowPadL, rowPadT, rowPadR, rowPadB;
        public int rowMinHeightPx;
        public boolean ok;
    }

    private NativeCapture() {}

    /** 文本 → 该行图标位图。上限 20，空白不收。 */
    public static Map<String, Bitmap> grabIcons(ViewGroup panel) {
        Map<String, Bitmap> out = new HashMap<>();
        walk(panel, out, 0);
        return out;
    }

    private static void walk(ViewGroup g, Map<String, Bitmap> out, int depth) {
        if (depth > 7 || out.size() >= 20) return;
        recordRow(g, out);
        for (int i = 0; i < g.getChildCount() && out.size() < 20; i++) {
            View c = g.getChildAt(i);
            if (c instanceof ViewGroup) walk((ViewGroup) c, out, depth + 1);
        }
    }

    /** 一行 = 一个非空 TextView + 一个 8~200px 的非文本可视子 View。 */
    private static void recordRow(ViewGroup row, Map<String, Bitmap> out) {
        String text = null;
        View icon = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (c instanceof TextView) {
                String t = String.valueOf(((TextView) c).getText()).trim();
                if (t.length() > 0 && text == null) text = t;
            } else if (icon == null && c.getWidth() > 8 && c.getHeight() > 8
                    && c.getWidth() <= 200 && c.getHeight() <= 200) {
                icon = c;
            }
        }
        if (text == null || icon == null || out.containsKey(text)) return;
        Bitmap b = render(icon);
        if (b != null && !blank(b)) out.put(text, b);
    }

    /** 把 View 画进 Bitmap。 */
    public static Bitmap render(View v) {
        try {
            int w = v.getWidth(), h = v.getHeight();
            if (w <= 0 || h <= 0 || w > 512 || h > 512) return null;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 五点采样全透明 → 判空白（硬件层画不出）。 */
    private static boolean blank(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] xs = {w / 2, 2, w - 3, w / 2, 2};
        int[] ys = {h / 2, 2, 2, h - 3, h - 3};
        for (int i = 0; i < xs.length; i++) {
            int x = Math.min(Math.max(xs[i], 0), w - 1);
            int y = Math.min(Math.max(ys[i], 0), h - 1);
            try {
                if (Color.alpha(b.getPixel(x, y)) > 8) return false;
            } catch (Throwable ignored) {
                return false;
            }
        }
        return true;
    }

    /**
     * 原生图标的平均不透明色 —— 我们自绘图标的描边色用它，
     * 保证深浅与原生一致（v1.36 用了纯黑 #ff000000，比原生深，用户反馈"别扭"）。
     * 抓不到时返回 0，调用方用默认灰。
     */
    public static int tintOf(java.util.Map<String, Bitmap> icons) {
        long sr = 0, sg = 0, sb = 0, cnt = 0;
        for (Bitmap b : icons.values()) {
            if (b == null || b.isRecycled()) continue;
            int w = b.getWidth(), h = b.getHeight();
            for (int y = 0; y < h; y += 3) {
                for (int x = 0; x < w; x += 3) {
                    try {
                        int c = b.getPixel(x, y);
                        if (Color.alpha(c) < 200) continue;
                        sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c); cnt++;
                    } catch (Throwable ignored) { }
                }
            }
            if (cnt > 4000) break;
        }
        if (cnt == 0) return 0;
        return 0xff000000 | ((int) (sr / cnt) << 16) | ((int) (sg / cnt) << 8) | (int) (sb / cnt);
    }

    /** 量第一个像样的原生行：图标尺寸、标签字号字色、行内边距。 */
    public static Style sample(ViewGroup panel) {
        Style[] hold = new Style[1];
        findStyle(panel, hold, 0);
        return hold[0] != null ? hold[0] : new Style();
    }

    private static void findStyle(ViewGroup g, Style[] hold, int depth) {
        if (hold[0] != null || depth > 7) return;
        TextView tv = null;
        View icon = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (c instanceof TextView) {
                if (tv == null && ((TextView) c).getText().length() > 0) tv = (TextView) c;
            } else if (icon == null && c.getWidth() > 8 && c.getHeight() > 8) {
                icon = c;
            }
        }
        if (tv != null && icon != null) {
            Style s = new Style();
            s.iconSizePx = Math.max(icon.getWidth(), icon.getHeight());
            s.labelPx = (int) tv.getTextSize();
            s.labelColor = tv.getCurrentTextColor();
            s.rowPadL = g.getPaddingLeft();
            s.rowPadT = g.getPaddingTop();
            s.rowPadR = g.getPaddingRight();
            s.rowPadB = g.getPaddingBottom();
            s.rowMinHeightPx = g.getMinimumHeight();
            s.ok = true;
            hold[0] = s;
            return;
        }
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof ViewGroup) findStyle((ViewGroup) c, hold, depth + 1);
        }
    }
}
