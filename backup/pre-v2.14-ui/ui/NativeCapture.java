package com.aplm123.dl.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * 注入前量原生面板：行文案、图标尺寸/字号/字色、图标描边色。
 *
 * v1.41 减量：原来把面板里 12 个图标逐个 view.draw() 成位图再逐像素采样，
 * 全跑在主线程序列化绘制上 —— 打开分享面板掉帧。按钮自绘后不再需要
 * 原生位图，这里只保留：读文本（零绘制）+ 渲一个图标测色。
 */
public final class NativeCapture {

    /** 从原生行量出的尺寸与配色。ok=false 表示没量到，用默认值。 */
    public static final class Style {
        public int iconSizePx;
        public int labelPx;
        public int labelColor;
        public boolean ok;
    }

    private NativeCapture() {}

    /** 面板里的行文案，顿号连接（最多 12 条）。不渲染任何东西。 */
    public static String rowTexts(ViewGroup panel) {
        StringBuilder b = new StringBuilder();
        collectTexts(panel, b, 0);
        return b.length() == 0 ? "（无）" : b.toString();
    }

    private static void collectTexts(ViewGroup g, StringBuilder b, int depth) {
        if (depth > 7 || b.length() > 120) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof TextView) {
                String t = String.valueOf(((TextView) c).getText()).trim();
                if (t.length() > 0) {
                    if (b.length() > 0) b.append("、");
                    b.append(t);
                }
            } else if (c instanceof ViewGroup) {
                collectTexts((ViewGroup) c, b, depth + 1);
            }
        }
    }

    /** 第一个像图标的子 View 渲成位图，取平均不透明色作描边色。 */
    public static int tintFromFirstIcon(ViewGroup panel) {
        View icon = firstIcon(panel, 0);
        Bitmap b = icon == null ? null : render(icon);
        if (b == null) return 0;
        try {
            long sr = 0, sg = 0, sb = 0, cnt = 0;
            int w = b.getWidth(), h = b.getHeight();
            int step = Math.max(2, w / 20);
            for (int y = 0; y < h && cnt < 400; y += step) {
                for (int x = 0; x < w && cnt < 400; x += step) {
                    int c = b.getPixel(x, y);
                    if (Color.alpha(c) < 200) continue;
                    sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c); cnt++;
                }
            }
            if (cnt == 0) return 0;
            return 0xff000000 | ((int) (sr / cnt) << 16) | ((int) (sg / cnt) << 8) | (int) (sb / cnt);
        } catch (Throwable t) {
            return 0;
        } finally {
            b.recycle();
        }
    }

    private static View firstIcon(ViewGroup g, int depth) {
        if (depth > 7) return null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            if (!(c instanceof TextView) && c.getWidth() > 8 && c.getHeight() > 8
                    && c.getWidth() <= 200 && c.getHeight() <= 200) return c;
            if (c instanceof ViewGroup) {
                View v = firstIcon((ViewGroup) c, depth + 1);
                if (v != null) return v;
            }
        }
        return null;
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

    /** 量第一个像样的原生行：图标尺寸、标签字号字色。 */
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
