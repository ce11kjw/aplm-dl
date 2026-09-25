package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * GlassKit —— 玻璃拟态绘制工具箱（v1.57-UI 重写）。
 *
 * 设计原则：
 *   1. **纯绘制层**，不持有任何状态、不引用 hooks 包 —— 与下载系统零耦合。
 *   2. 分层叠加模拟玻璃：底色 → 纵向渐变 → 顶部高光 → 棱线 → 光晕。
 *      Android 没有原生毛玻璃，靠这五层叠出通透感。
 *   3. 模糊（RenderEffect）只在 API 31+ 用，低版本自动降到"纯渐变"，
 *      绝不因为版本差异抛异常。
 *
 * 为什么单独成类：MainActivity 已经 698 行，再塞绘制细节会难维护；
 * 且 GlassKit 是纯函数式的（入参出参，无副作用），改它不会影响任何业务逻辑。
 */
public final class GlassKit {

    private GlassKit() {}

    /** 缓动：强 ease-out，进场动画一律用它（绝不用 ease-in）。 */
    public static final PathInterpolator EASE_OUT =
            new PathInterpolator(0.23f, 1f, 0.32f, 1f);

    /** 按压/切换时长（ms）。全部压在 300ms 以内，保证"跟手"。 */
    public static final long PRESS_MS = 120L;
    public static final long STATE_MS = 180L;

    /** 是否支持真正的背景模糊。 */
    public static boolean canBlur() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;   // API 31
    }

    // ───────────────────────── 背景 ─────────────────────────

    /**
     * 整页背景：深底 + 主色光晕。
     *
     * 玻璃拟态需要"背后有东西"才透得出来。这里在左上角铺一团极淡的主色
     * 径向光晕，让上方卡片看起来是浮在光上的，而不是贴在纯黑上。
     */
    public static GradientDrawable pageBackground(int w, int h) {
        if (w <= 0 || h <= 0) {
            GradientDrawable g = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{ Palette.BG, Palette.BG_DEEP });
            return g;
        }
        // 用径向渐变：光晕中心在左上 30%/12% 处
        RadialGradient glow = new RadialGradient(
                w * 0.30f, h * 0.12f,
                Math.max(w, h) * 0.75f,
                new int[]{ Palette.BG_GLOW, 0x00000000 },
                new float[]{ 0f, 1f },
                Shader.TileMode.CLAMP);
        GradientDrawable g = new GradientDrawable();
        g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        g.setColors(new int[]{ Palette.BG, Palette.BG_DEEP });
        // GradientDrawable 不能直接叠 shader，改用 setGradientType 不支持径向，
        // 所以光晕由下面的 PageGlowView 单独画一层。
        return g;
    }

    // ───────────────────────── 玻璃卡面 ─────────────────────────

    /**
     * 玻璃卡面 drawable。
     *
     * 五层叠加（自下而上）：
     *   ① 底色 GLASS_BASE  —— 半透明，透出背后的背景
     *   ② 纵向渐变        —— 上亮下暗，模拟"光从上方来"
     *   ③ 圆角 + 描边     —— 极淡的白色描边勾出玻璃边缘
     *
     * @param radius 圆角半径（px）
     */
    public static GradientDrawable glassPanel(float radius) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Palette.GLASS_TOP, Palette.GLASS_BOT });
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        g.setStroke(1, Palette.EDGE_HI);      // 1px 棱线
        return g;
    }

    /** 玻璃卡面（带强调色，用于"已启用"态）。 */
    public static GradientDrawable glassPanelAccent(float radius) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Palette.GLASS_TOP_ACC, Palette.GLASS_BOT_ACC });
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        g.setStroke(1, Palette.EDGE_HI_ACC);
        return g;
    }

    /**
     * 顶边高光：模拟玻璃上沿的反光。
     * 半透明白 → 透明，高度约 1.5px，让卡片顶部"亮一线"。
     */
    public static GradientDrawable topEdgeHighlight(float radius) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ 0x40ffffff, 0x00ffffff });
        g.setCornerRadius(radius);
        return g;
    }

    // ───────────────────────── 分割线 ─────────────────────────

    /**
     * 渐变分割线：中间亮、两端淡出。
     * 比 1px 实线更柔和，也是玻璃语言的一部分。
     */
    public static GradientDrawable divider() {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ 0x00ffffff, Palette.DIVIDER, 0x00ffffff });
        g.setShape(GradientDrawable.RECTANGLE);
        return g;
    }

    // ───────────────────────── 进度环 / 粒子底座 ─────────────────────────

    /** 进度条轨道：半透明，让进度填充浮在上面。 */
    public static GradientDrawable track(float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Palette.TRACK);
        g.setCornerRadius(radius);
        return g;
    }

    // ───────────────────────── 光晕层（独立 View 用）─────────────────────────

    /**
     * 画一团径向光晕。给 PageGlowView 用 —— GradientDrawable 表达不了径向渐变，
     * 只能自己在 Canvas 上画。
     */
    public static void drawGlow(Canvas c, float cx, float cy, float radius,
                               int colorCenter, int colorEdge) {
        if (radius <= 0) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(cx, cy, radius,
                colorCenter, colorEdge, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, radius, p);
    }

    /**
     * 在给定 View 的 Canvas 上画玻璃卡片的"内阴影感"。
     *
     * 做法：沿卡片内缘画一圈极淡的深色，制造厚度感；
     * 再在顶部画一条白色高光。两者叠加 = 玻璃的立体感。
     */
    public static void drawGlassOverlay(Canvas c, float w, float h, float radius) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // 顶部高光带：高约 1/6 卡高，白 10% → 0
        p.setShader(new LinearGradient(0, 0, 0, h * 0.16f,
                0x1affffff, 0x00ffffff, Shader.TileMode.CLAMP));
        Path top = new Path();
        RectF r = new RectF(0, 0, w, h * 0.16f + radius);
        top.addRoundRect(r, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(top);
        c.drawRect(0, 0, w, h * 0.16f + radius, p);
        c.restore();
    }

    // ───────────────────────── 颜色工具 ─────────────────────────

    /** 按比例调整 alpha。 */
    public static int withAlpha(int color, float factor) {
        int a = Math.round(Color.alpha(color) * clamp01(factor));
        return (a << 24) | (color & 0x00ffffff);
    }

    /** 按比例提亮/压暗（简单 scaling，不做 gamma 校正 —— 够用且快）。 */
    public static int scale(int color, float factor) {
        int r = Math.min(255, Math.round(Color.red(color) * factor));
        int g = Math.min(255, Math.round(Color.green(color) * factor));
        int b = Math.min(255, Math.round(Color.blue(color) * factor));
        return (color & 0xff000000) | (r << 16) | (g << 8) | b;
    }

    /** 在 c1 与 c2 之间线性插值，t∈[0,1]。 */
    public static int mix(int c1, int c2, float t) {
        t = clamp01(t);
        int a = Math.round(Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
        int r = Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
        int g = Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
        int b = Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /**
     * 按压反馈：缩放 0.97。
     *
     * 为什么是 0.97：再小会显得"抖动"，再大用户感觉不到。
     * 用 View.animate() 而非 Animation —— 前者可被中断、能从当前位置反向，
     * 后者一旦开始就不可打断。
     */
    public static void press(View v, boolean down) {
        if (v == null) return;
        v.animate()
                .scaleX(down ? 0.97f : 1f)
                .scaleY(down ? 0.97f : 1f)
                .setDuration(PRESS_MS)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * 进场：从"稍小 + 透明 + 下移"到正常。
     *
     * 起点用 scale(0.96) 而非 scale(0)：世上没有东西从虚无里长出来，
     * 从 0 开始会显得突兀。
     */
    public static void enter(View v, int index, float riseDp) {
        if (v == null) return;
        float density = v.getResources().getDisplayMetrics().density;
        v.setAlpha(0f);
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.setTranslationY(riseDp * density);
        v.animate()
                .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setStartDelay(40L * Math.max(0, index))
                .setDuration(200L)
                .setInterpolator(EASE_OUT)
                .start();
    }
}
