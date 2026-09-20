package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * v2.12 玻璃拟态背景。
 *
 * 为什么需要它：玻璃拟态的成立条件是「卡片半透明 + 背后有东西可透」。
 * 之前 bg 是 0xff000000 纯黑（浅色 0xffffffff），卡片再怎么做棱线内描，
 * 透出来也还是同一个纯色 —— 看上去永远是一块实心板子贴了条亮边。
 *
 * 这层背景提供「可透的内容」：
 *   1) 对角基渐变  深灰 → 带蓝紫的深灰 → 更深的灰
 *   2) 主色渗透    TikTok 红 #fe2c55 从右上角以极低透明度晕开
 *   3) 冷调补偿    左下角一点蓝紫，避免整屏往红里偏
 *
 * 主色渗透刻意压得很低（peak 0.10）：背景是"氛围"不是"主角"，
 * 一眼看得见红色就过了 —— 卡片才是视觉重心。
 *
 * 浅色同构：
 *   基渐变   近白 → 极浅灰（拉开层次，卡片才有东西可透）
 *   主色渗透 同样的 #fe2c55，peak 0.06（白底上红色更显眼，要更克制）
 *
 * 实现取舍：
 *   用 Drawable 自绘而不是 LayerDrawable 叠两个 GradientDrawable ——
 *   后者每个都要独立 shader，且 XML/代码构造都更绕。这里一次 draw
 *   三个 shader，零额外对象。
 */
final class GlassBg extends Drawable {

    /** 主色渗透的峰值不透明度。深色能压得住，浅色要更淡。 */
    private static final float SPOT_DARK  = 0.10f;
    private static final float SPOT_LIGHT = 0.06f;

    /** 右上角主色光晕的圆心（相对宽度/高度的比例）。 */
    private static final float CX = 0.88f;
    private static final float CY = 0.06f;
    /** 光晕半径相对屏幕对角线的倍数。 */
    private static final float CR = 0.85f;

    /** 左下角冷调的峰值不透明度。 */
    private static final float COOL_DARK  = 0.05f;
    private static final float COOL_LIGHT = 0.04f;

    private final boolean dark;

    private final Paint pBase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSpot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pCool = new Paint(Paint.ANTI_ALIAS_FLAG);

    GlassBg(Context ctx, boolean dark) {
        this.dark = dark;
    }

    @Override
    public void draw(Canvas c) {
        final float w = getBounds().width(), h = getBounds().height();
        if (w <= 0 || h <= 0) return;
        final float dl = (float) Math.sqrt(w * w + h * h);

        // ---- 1) 对角基渐变 ----
        final int c0, c1, c2;
        if (dark) {
            c0 = 0xff141428;   // 左上：带蓝紫
            c1 = 0xff1a1a2e;   // 中段
            c2 = 0xff0d0d14;   // 右下：压深，给卡片留浮起空间
        } else {
            c0 = 0xffffffff;   // 左上：纯白
            c1 = 0xfff4f4f8;   // 中段
            c2 = 0xffe9e9f0;   // 右下：微灰，卡片透出来才有边界
        }
        pBase.setShader(new LinearGradient(0f, 0f, w * 0.72f, h,
                new int[]{c0, c1, c2},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, pBase);

        // ---- 2) 主色渗透（右上）----
        final float peak = dark ? SPOT_DARK : SPOT_LIGHT;
        final int accent = 0xfffe2c55;
        final int aIn  = ((int) (peak * 255) << 24) | (accent & 0x00ffffff);
        final int aMid = ((int) (peak * 0.42f * 255) << 24) | (accent & 0x00ffffff);
        final int aOut = accent & 0x00ffffff;   // alpha 0
        pSpot.setShader(new RadialGradient(w * CX, h * CY, dl * CR,
                new int[]{aIn, aMid, aOut},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, pSpot);

        // ---- 3) 冷调补偿（左下）----
        final float cool = dark ? COOL_DARK : COOL_LIGHT;
        final int blu = 0xff3b2fd4;
        final int bIn  = ((int) (cool * 255) << 24) | (blu & 0x00ffffff);
        final int bOut = blu & 0x00ffffff;
        pCool.setShader(new RadialGradient(w * 0.12f, h * 0.94f, dl * 0.60f,
                new int[]{bIn, bOut},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, pCool);
    }

    /** 供 CardBg 参考的背景基调色 —— 玻璃卡片要"透"的就是它。 */
    static int baseOf(boolean dark) {
        return dark ? 0xff16162a : 0xfff2f2f7;
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }

    /** 便捷：给任意 View 铺这层背景。 */
    static GlassBg of(Context ctx, boolean dark) {
        return new GlassBg(ctx, dark);
    }

    static int argb(int alpha, int rgb) {
        return (Color.alpha(alpha) << 24) | (rgb & 0x00ffffff);
    }
}
