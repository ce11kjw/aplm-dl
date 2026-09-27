package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * GlassHost —— 宿主内嵌 UI 的玻璃拟态工具箱。
 *
 * ===== 为什么不复用 ui/app 的 GlassKit =====
 * 那边是**独立 App 专用**：背景由我们自己画（PageGlowView），配色是固定的
 * 深色 + 薄荷绿。而这里的每一块 UI 都长在 **TikTok 的面板里**：
 *   ① 背景不是我们的 —— 半透明会透出宿主面板底色
 *   ② 深浅色由宿主决定 —— 同一套玻璃参数在浅色面板下会糊成一片
 * 所以宿主侧必须**按宿主当前深浅色分别生成两套参数**，不能照搬。
 *
 * ===== 与宿主原生质感的边界（血泪教训）=====
 * v1.35：抓来的原生图标本身带圆圈底，我们再套一层 → "双重底 + 太浅"
 * v1.37：复用原生图标会让"下载视频"在有/无原生按钮时长成两个样
 * 结论：**分享面板的圆钮保持原生质感，不上玻璃**。玻璃只用在
 * **我们自己创建的浮层**（作品信息 / 画质 / 插眼列表 / 下载进度），
 * 那里整个容器的背景都是我们画的，不存在透底问题。
 *
 * ===== 深浅两套参数 =====
 *   浅色宿主：玻璃 ≈ 白 8% + 描边 黑 6%，保证在浅底上仍是"浅玻璃"
 *   深色宿主：玻璃 ≈ 白 6% + 描边 白 8%，深底上浮起来
 * 两边的不透明度都刻意压得很低 —— 玻璃是"隐约的层"，不是"一块板"。
 *
 * ⚠️ 纯绘制，无状态、无业务逻辑。
 */
public final class GlassHost {

    private GlassHost() {}

    /** 缓动：强 ease-out（与独立 App 保持一致的手感）。 */
    public static final PathInterpolator EASE_OUT =
            new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    public static final long PRESS_MS = 120L;

    // ───────────── 玻璃参数（浅色宿主）─────────────
    // ★ v6.1：强调色从 Theme 取（原来是就地写死的 0xfffe2c55）。
    // 玻璃棱线/受光面仍保留各自 alpha —— 它们表达的是**光照**，
    // 与强调色的色相绑定，但明度由玻璃材质本身决定。
    private static final int L_TOP = 0x14ffffff;   // 顶面（受光）
    private static final int L_BOT = 0x08ffffff;   // 底面（背光）
    private static final int L_EDGE = 0x14000000;  // 棱线：浅底上用暗色
    private static final int L_TOP_ACC = 0x1f000000 | (Theme.ACCENT & 0xffffff);
    private static final int L_BOT_ACC = 0x0a000000 | (Theme.ACCENT & 0xffffff);
    private static final int L_EDGE_ACC = 0x33000000 | (Theme.ACCENT & 0xffffff);

    // ───────────── 玻璃参数（深色宿主）─────────────
    private static final int D_TOP = 0x1affffff;
    private static final int D_BOT = 0x0affffff;
    private static final int D_EDGE = 0x1fffffff;  // 深底上用亮色
    private static final int D_TOP_ACC = 0x26000000 | (Theme.ACCENT & 0xffffff);
    private static final int D_BOT_ACC = 0x0d000000 | (Theme.ACCENT & 0xffffff);
    private static final int D_EDGE_ACC = 0x40000000 | (Theme.ACCENT & 0xffffff);

    /** 强调色：沿用宿主自己的红，玻璃上更亮一档才拉得开对比。 */
    public static final int ACCENT = Theme.ACCENT;

    // ───────────── 玻璃面板 ─────────────

    /**
     * 玻璃卡面。
     *
     * @param dark  宿主当前是否深色（PanelKit.isDark 提供）
     * @param radiusPx 圆角
     */
    public static GradientDrawable glassPanel(boolean dark, float radiusPx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ dark ? D_TOP : L_TOP, dark ? D_BOT : L_BOT });
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radiusPx);
        g.setStroke(1, dark ? D_EDGE : L_EDGE);
        return g;
    }

    /** 强调态玻璃（选中/启用）。 */
    public static GradientDrawable glassPanelAccent(boolean dark, float radiusPx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ dark ? D_TOP_ACC : L_TOP_ACC, dark ? D_BOT_ACC : L_BOT_ACC });
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radiusPx);
        g.setStroke(1, dark ? D_EDGE_ACC : L_EDGE_ACC);
        return g;
    }

    /**
     * 玻璃面板的"实底 + 玻璃"双层底。
     *
     * 宿主面板背景不可控，纯半透明可能糊在任何颜色上。这里先铺一层
     * **接近宿主面板色**的实底（保证可读性），再在上面叠玻璃渐变。
     * LayerDrawable 实现，返回后可直接 setBackground。
     *
     * @param panelColor 宿主面板底色（浅色宿主给近白，深色给近黑）
     */
    public static android.graphics.drawable.LayerDrawable glassOverBase(
            boolean dark, float radiusPx, int panelColor) {
        GradientDrawable base = new GradientDrawable();
        base.setShape(GradientDrawable.RECTANGLE);
        base.setCornerRadius(radiusPx);
        base.setColor(panelColor);

        android.graphics.drawable.LayerDrawable ld =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{
                                base, glassPanel(dark, radiusPx) });
        return ld;
    }

    /** 把浮层容器直接装成玻璃卡（最常用的一行调用）。 */
    public static void applyGlass(View box, boolean dark, float radiusPx) {
        if (box == null) return;
        try {
            box.setBackground(glassPanel(dark, radiusPx));
        } catch (Throwable ignored) { }
    }

    /** 给浮层容器铺"实底 + 玻璃"。 */
    public static void applyGlassOverBase(View box, boolean dark, float radiusPx, int panelColor) {
        if (box == null) return;
        try {
            box.setBackground(glassOverBase(dark, radiusPx, panelColor));
        } catch (Throwable ignored) { }
    }

    // ───────────── 分割线 / 轨道 ─────────────

    /** 渐变分割线：中间亮、两端淡出（比 1px 实线柔和）。 */
    public static GradientDrawable divider(boolean dark) {
        int mid = dark ? 0x1fffffff : 0x14000000;
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ 0x00000000, mid, 0x00000000 });
        g.setShape(GradientDrawable.RECTANGLE);
        return g;
    }

    // ───────────── 顶边高光（自绘 View 用）─────────────

    /**
     * 在 Canvas 上画玻璃的顶边高光。
     * 给需要自绘的容器（如 DownloadPanel）调用。
     */
    public static void drawTopHighlight(Canvas c, float w, float h,
                                        float radius, boolean dark) {
        if (w <= 0 || h <= 0) return;
        try {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int hi = dark ? 0x26ffffff : 0x1affffff;
            p.setShader(new LinearGradient(0, 0, 0, h * 0.12f,
                    hi, 0x00000000, Shader.TileMode.CLAMP));
            Path path = new Path();
            RectF r = new RectF(0, 0, w, h * 0.12f + radius);
            path.addRoundRect(r, radius, radius, Path.Direction.CW);
            c.save();
            c.clipPath(path);
            c.drawRect(0, 0, w, h * 0.12f + radius, p);
            c.restore();
        } catch (Throwable ignored) { }
    }

    /** 径向光晕（浮层背景用，比独立 App 的更收敛）。 */
    public static void drawGlow(Canvas c, float cx, float cy, float radius,
                                boolean dark) {
        if (radius <= 0) return;
        try {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int center = dark ? (0x1a000000 | (Theme.ACCENT & 0xffffff))
                              : (0x0d000000 | (Theme.ACCENT & 0xffffff));
            p.setShader(new RadialGradient(cx, cy, radius,
                    center, 0x00000000, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, radius, p);
        } catch (Throwable ignored) { }
    }

    // ───────────── 交互 ─────────────

    /** 按压缩放 0.97（View.animate 可被中断，能从当前位置反向）。 */
    public static void press(View v, boolean down) {
        if (v == null) return;
        try {
            v.animate().scaleX(down ? 0.97f : 1f).scaleY(down ? 0.97f : 1f)
                    .setDuration(PRESS_MS).setInterpolator(EASE_OUT).start();
        } catch (Throwable ignored) { }
    }

    /** 进场：稍小 + 透明 + 上移 → 正常。 */
    public static void enter(View v, int index, float riseDp) {
        if (v == null) return;
        try {
            float density = v.getResources().getDisplayMetrics().density;
            v.setAlpha(0f);
            v.setScaleX(0.97f);
            v.setScaleY(0.97f);
            v.setTranslationY(riseDp * density);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(30L * Math.max(0, index))
                    .setDuration(180L).setInterpolator(EASE_OUT).start();
        } catch (Throwable ignored) { }
    }

    // ───────────── 颜色工具 ─────────────

    /** 按比例调 alpha。 */
    public static int withAlpha(int color, float factor) {
        float f = factor < 0f ? 0f : (factor > 1f ? 1f : factor);
        int a = Math.round(android.graphics.Color.alpha(color) * f);
        return (a << 24) | (color & 0x00ffffff);
    }

    /** 在 c1 与 c2 之间插值。 */
    public static int mix(int c1, int c2, float t) {
        float f = t < 0f ? 0f : (t > 1f ? 1f : t);
        int a = Math.round(android.graphics.Color.alpha(c1)
                + (android.graphics.Color.alpha(c2) - android.graphics.Color.alpha(c1)) * f);
        int r = Math.round(android.graphics.Color.red(c1)
                + (android.graphics.Color.red(c2) - android.graphics.Color.red(c1)) * f);
        int g = Math.round(android.graphics.Color.green(c1)
                + (android.graphics.Color.green(c2) - android.graphics.Color.green(c1)) * f);
        int b = Math.round(android.graphics.Color.blue(c1)
                + (android.graphics.Color.blue(c2) - android.graphics.Color.blue(c1)) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** 浅色宿主的面板底色（供 glassOverBase 用）。 */
    // v6.1：改走 Theme 的 surfaceAlt —— 与 PanelKit.card() 同源，
    // 避免"玻璃面板底色"与"普通卡片底色"各是一个灰。
    public static int panelColorLight() { return Theme.COUI_SURFACE_ALT_LIGHT; }
    /** 深色宿主的面板底色。 */
    public static int panelColorDark()  { return Theme.COUI_SURFACE_ALT_DARK; }
}
