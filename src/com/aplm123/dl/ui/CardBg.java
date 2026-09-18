package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * v2.03 悬浮卡底：磨砂玻璃 + 左上方聚光。
 *
 * 层结构（自上而下）：
 *   1) 棱线   顶边上半圈，主光，最亮
 *   2) 内描   棱线下 1.4dp，上半圈 120°，模拟玻璃截面
 *   3) 表面   径向聚光（左上光源）+ 竖直微渐变，给卡面"受光"体积感
 *   4) 底收口 底边下缘 90°，把"受光 → 背光"闭合
 *
 * 为什么 v2.03 把线性渐变换成径向聚光（用户反馈"渐变色不好看"）：
 *   v2.02 的竖直 LinearGradient 在近黑底（#161823，HLS 明度仅 0.11）上，
 *   本质是"深灰 → 更深的灰"来回，色相差为零、对比微弱，观感发"脏"。
 *   近黑底做**整体**明度渐变物理上就出不了效果 —— 任何幅度都只是让整块
 *   均匀地变亮/变暗，没有方向性，人眼读不出体积。
 *   改用**局部**亮度差（RadialGradient 从左上角衰减）后，靠"一小块亮、
 *   其余回落"造出空间层次，这才是 iOS/macOS 玻璃质感的做法。
 *   光色掺一点冷调（蓝紫），模拟天光而不是纯灰。
 *
 * 关于阴影的历史（保留）：
 *   Theme 原注释写「不用阴影（宿主浮层阴影不可靠）」，那条针对 View.setElevation。
 *   v2.00 试过自绘 setShadowLayer，但：a) 硬件加速下只对文字生效，必须
 *   saveLayer 开离屏缓冲；b) Dialog 窗口宽 0.84f，投影 10dp 往外扩会被窗口
 *   边界切出硬直边。收益不抵成本，v2.01 起删掉，改用表面明暗表达"浮起"。
 *
 * 深浅判据：
 *   不信调用方传的 dark —— DiagUi 传的是 Theme.forDark(dark) 另造的实例，
 *   而 QualitySheet/VideoInfoSheet 传的 cBg/sBg 也是局部变量，三者可能不一致。
 *   这里直接从实际底色 color 的亮度反推，保证渐变方向永远正确。
 */
public final class CardBg extends Drawable {

    /** 棱线 inset。 */
    private static final float EDGE_DP   = 0.8f;
    /** 内描 inset。与棱线间距 = 1.4dp —— 小于 2dp 才不会看成两条平行轨。 */
    private static final float INNER_DP  = 2.2f;
    /** 内描弧长：比棱线短 60°，两端靠 ROUND cap 自然消失。 */
    private static final float INNER_SWEEP = 120f;

    /**
     * 聚光幅度（HLS 明度**绝对**偏移）。
     *
     * 暗色底 #161823 的 L 只有 0.11，这里 GRA_LIFT 是绝对加值不是比例。
     * 但径向聚光不吃满整块卡 —— 亮部集中在左上角，衰减很快，
     * 所以峰值可以给得比线性渐变大，整体看仍然克制。
     */
    private static final float SPOT_LIFT       = 0.17f;   // 聚光中心提亮
    private static final float VGRA_LIFT       = 0.04f;   // 竖直辅助：顶微亮
    private static final float VGRA_DROP       = 0.05f;   // 竖直辅助：底压暗
    private static final float SPOT_LIFT_LIGHT = 0.0f;    // 浅色主题顶部已到白
    private static final float VGRA_DROP_LIGHT = 0.05f;

    /** 聚光中心位置（相对卡宽/高的比例）。左上偏内，不是正角落。 */
    private static final float SPOT_CX = 0.24f;
    private static final float SPOT_CY = 0.10f;
    /** 聚光半径相对卡宽的倍数。大于 1 让衰减出卡外，边缘不至于骤断。 */
    private static final float SPOT_R  = 1.15f;

    private final Context ctx;
    private final float radiusDp;
    private final int color;

    // 预建：draw() 里只做 drawPath / drawRect，不 new 任何对象
    private final Paint edge  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bot   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint surf  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path  pEdge = new Path();
    private final Path  pInner= new Path();
    private final Path  pBot  = new Path();
    private final Path  pClip = new Path();
    private final RectF er = new RectF();
    private final RectF ir = new RectF();
    private final RectF r  = new RectF();

    /** 由底色亮度判定，不信调用方。 */
    private final boolean dark;

    public CardBg(Context ctx, int color, float radiusDp) {
        this.ctx = ctx;
        this.color = color;
        this.radiusDp = radiusDp;
        this.dark = luminance(color) < 0.5f;

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, dp(1f)));
        edge.setStrokeCap(Paint.Cap.ROUND);
        // 主光：深色卡靠白提亮；浅色卡本来就在白上，白要更强才看得出来
        edge.setColor(dark ? 0x2effffff : 0x6bffffff);

        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(Math.max(1f, dp(0.8f)));
        inner.setStrokeCap(Paint.Cap.ROUND);
        // 关键：浅色卡上白色内描不可见，改用暗色画"厚度阴影"，视觉等价
        inner.setColor(dark ? 0x0fffffff : 0x12000000);

        bot.setStyle(Paint.Style.STROKE);
        bot.setStrokeWidth(Math.max(1f, dp(0.8f)));
        bot.setStrokeCap(Paint.Cap.ROUND);
        bot.setColor(dark ? 0x38000000 : 0x1a000000);

        surf.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    /** WCAG 相对亮度，用于深浅判据。 */
    private static float luminance(int c) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    /**
     * 明度偏移。不走 ColorUtils（宿主里不保证有），手写 HLS 的 L 通道。
     *
     * 为什么不用 HSV 的 V：V = max(r,g,b)，而 #161823 这种偏青暗色
     * 的 V 只有 0.14，压 5% 几乎看不出；HLS 的 L = (max+min)/2，
     * 对这种低饱和暗色线性得多。直接对 RGB 加减则会偏色（灰阶尤其明显）。
     */
    private static int shift(int c, float dl) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double l = (max + min) / 2.0;
        double nl = Math.max(0, Math.min(1, l + dl));
        double dmax = max - min;

        if (dmax == 0) {   // 灰阶：三通道等比缩放到新亮度
            int v = (int) Math.round(nl * 255);
            return (c & 0xff000000) | (v << 16) | (v << 8) | v;
        }

        double s = l > 0.5 ? dmax / (2.0 - max - min) : dmax / (max + min);
        if (s <= 0) {      // 退化成灰
            int v = (int) Math.round(nl * 255);
            return (c & 0xff000000) | (v << 16) | (v << 8) | v;
        }

        double h;
        if (max == r)      h = ((g - b) / dmax + (g < b ? 6 : 0)) / 6.0;
        else if (max == g) h = ((b - r) / dmax + 2) / 6.0;
        else               h = ((r - g) / dmax + 4) / 6.0;

        double q = nl > 0.5 ? nl + s - nl * s : nl * (1 + s);
        double p = 2 * nl - q;
        int nr = (int) Math.round(hue2rgb(p, q, h + 1.0 / 3) * 255);
        int ng = (int) Math.round(hue2rgb(p, q, h) * 255);
        int nb = (int) Math.round(hue2rgb(p, q, h - 1.0 / 3) * 255);
        return (c & 0xff000000) | (nr << 16) | (ng << 8) | nb;
    }

    private static double hue2rgb(double p, double q, double t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1.0 / 6) return p + (q - p) * 6 * t;
        if (t < 1.0 / 2) return q;
        if (t < 2.0 / 3) return p + (q - p) * (2.0 / 3 - t) * 6;
        return p;
    }

    /**
     * 冷调化：把颜色往蓝紫方向拉一点点（只动 B，微动 R）。
     *
     * 聚光如果只是"更白的灰"，看起来像蒙了层塑料膜。给亮部掺一点
     * 冷色（模拟天光/屏幕侧光），玻璃感才出来。幅度必须很小 ——
     * 超过 ~8 个通道值就会明显偏色，变成"蓝卡片"。
     */
    private static int cool(int c, int amt) {
        int rr = Color.red(c), gg = Color.green(c), bb = Color.blue(c);
        rr = Math.max(0, rr - amt / 2);
        bb = Math.min(255, bb + amt);
        return (c & 0xff000000) | (rr << 16) | (gg << 8) | bb;
    }

    @Override
    public void draw(Canvas c) {
        final RectF b = r;
        b.set(getBounds());
        if (b.width() <= 0 || b.height() <= 0) return;
        final float rad = dp(radiusDp);

        final int save = c.save();

        // 圆角裁切。v2.01 靠 base.draw() 的不透明填充来"表现"圆角，
        // 但那会盖掉渐变；改用 clipPath 裁切，不需要 base 也不需要 saveLayer。
        pClip.reset();
        pClip.addRoundRect(b, rad, rad, Path.Direction.CW);
        c.clipPath(pClip);

        // ---- 3) 表面：径向聚光 ----
        //
        // 亮部中心色的算法：
        //   基准色 → 竖直微提亮（VGra）→ 聚光提亮（Spot）→ 冷调
        // 竖直那层是"托底"，保证即使聚光边缘也能看出上下差；
        // 聚光层是主体积来源。两者叠加而不是二选一 —— 只有聚光的话
        // 卡的下半部分会显得"没接住"，太平。
        int base     = dark ? shift(color, VGRA_LIFT) : color;
        int spotCol  = dark ? shift(base, SPOT_LIFT) : base;
        if (dark) spotCol = cool(spotCol, 6);
        int farCol   = dark ? shift(color, -VGRA_DROP) : shift(color, -VGRA_DROP_LIGHT);

        float cx = b.left + b.width()  * SPOT_CX;
        float cy = b.top  + b.height() * SPOT_CY;
        float rad2 = Math.max(1f, b.width() * SPOT_R);

        // 三档停靠：中心亮 → 中段已有竖直托底 → 远端最低。
        // 中间那档用 base（纯竖直提亮、未冷调），让聚光衰减有个"肩膀"，
        // 否则中心到边缘是线性斜坡，看起来像灯泡而不是玻璃。
        surf.setShader(new RadialGradient(cx, cy, rad2,
                new int[]{spotCol, base, farCol},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(b, surf);

        final float eIn = Math.max(1f, dp(EDGE_DP));
        er.set(b.left + eIn, b.top + eIn, b.right - eIn, b.bottom - eIn);

        // 1) 棱线：只描上半圈。整圈描白会像发光，不是玻璃边。
        pEdge.reset();
        pEdge.addArc(er, 180f, 180f);
        c.drawPath(pEdge, edge);

        // 2) 内描：短弧 + 更淡，做截面而不做第二条线
        final float iIn = dp(INNER_DP);
        ir.set(b.left + iIn, b.top + iIn, b.right - iIn, b.bottom - iIn);
        pInner.reset();
        pInner.addArc(ir, 180f, INNER_SWEEP);
        c.drawPath(pInner, inner);

        // 4) 底收口：只有顶亮没有底暗，卡片会"上浮但没落地"
        pBot.reset();
        pBot.addArc(er, 0f, 90f);
        c.drawPath(pBot, bot);

        c.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
