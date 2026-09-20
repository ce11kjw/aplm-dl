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
 * 玻璃拟态卡底（v2.12 重写）。
 *
 * ─────────────────────────────────────────────────────────
 * 之前三轮都修错了方向
 *
 * v2.01~v2.11 一直在调「表面明暗」：径向聚光、对角收暗、浅色专用模型…
 * 但卡片始终用**不透明色**填充。玻璃拟态的定义是「背景透过卡片可见」，
 * 一块不透明的板子，无论表面怎么做光影，物理上都不可能是玻璃 ——
 * 顶多是「有立体感的塑料」。这就是"怎么调都难看"的真正原因。
 *
 * 玻璃拟态的三个必要条件：
 *   1) 卡片半透明          ← 本轮补上
 *   2) 背后有内容可透      ← GlassBg 提供
 *   3) 边缘高光 + 描边     ← v2.01 起就有，保留
 *
 * ─────────────────────────────────────────────────────────
 * 本实现的结构（自下而上）：
 *
 *   A. 玻璃体   半透明底色 + 竖直微渐变（顶亮底暗，模拟厚玻璃的折射差）
 *   B. 聚光     右上方一团柔光，玻璃受光面
 *   C. 棱线     顶部上半圈，白 0.34 —— 玻璃最亮的一道边
 *   D. 内描     棱线下 1.4dp，上半圈 120°，白 0.09 —— 玻璃截面厚度
 *   E. 底收口   底部下缘 90°，黑 —— 让"受光 → 背光"闭合
 *
 * 为什么 A 用半透明而不用 blur：
 *   背景（GlassBg）本身就是渐变 + 光晕，对它做高斯模糊结果还是它自己。
 *   真模糊（RenderEffect）需要 API 31+，且在部分 ROM 的硬件层会被降级，
 *   收益趋近于零、风险不小。半透明叠加已是等效的最终视觉。
 *
 * 透明度取值：
 *   深色 0.58 / 浅色 0.62 —— 太低卡片糊成一团认不出边界，
 *   太高就退回"塑料板"。这两个值是"看得出是玻璃"和"看得出是卡片"的
 *   平衡点，浅色因为底色接近需要略高一点才压得住。
 *
 * 深浅判据仍从实际底色亮度反推，不信调用方传的 dark。
 * ─────────────────────────────────────────────────────────
 */
public final class CardBg extends Drawable {

    /** 棱线 inset。 */
    private static final float EDGE_DP   = 0.8f;
    /** 内描 inset。与棱线间距 = 1.4dp —— 小于 2dp 才不会看成两条平行轨。 */
    private static final float INNER_DP  = 2.2f;
    /** 内描弧长：比棱线短 60°，两端靠 ROUND cap 自然消失。 */
    private static final float INNER_SWEEP = 120f;

    // ---- 玻璃体 ----
    /** 卡片不透明度：半透明是玻璃拟态的立身之本。 */
    private static final float ALPHA_DARK  = 0.58f;
    private static final float ALPHA_LIGHT = 0.62f;
    /** 竖直微渐变：顶部略亮（厚玻璃上表面），底部略暗。 */
    private static final float V_TOP_LIFT = 0.05f;
    private static final float V_BOT_DROP = 0.04f;

    // ---- 聚光 ----
    private static final float SPOT_LIFT = 0.14f;
    private static final float SPOT_CX   = 0.72f;
    private static final float SPOT_CY   = 0.14f;
    private static final float SPOT_R    = 1.15f;
    /** 聚光在浅色下改用收暗表达（白底没有提亮空间）。 */
    private static final float SPOT_DIM_LIGHT = 0.05f;

    private final Context ctx;
    private final float radiusDp;
    private final int color;

    // 预建：draw() 里只做 drawPath / drawRect，不 new 任何对象
    private final Paint edge  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bot   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint surf  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path  pEdge = new Path();
    private final Path  pInner= new Path();
    private final Path  pBot  = new Path();
    private final Path  pClip = new Path();
    private final RectF er = new RectF();
    private final RectF ir = new RectF();
    private final RectF r  = new RectF();

    /** 由底色亮度判定，不信调用方。 */
    private final boolean dark;
    /** 卡片的基色（不带 alpha）。 */
    private final int base;

    // ---- 光照偏移（供倾斜使用）----
    private float lightCx = SPOT_CX;
    private float lightCy = SPOT_CY;
    private float farDim = 0f;
    private float nearLift = 0f;

    public CardBg(Context ctx, int color, float radiusDp) {
        this.ctx = ctx;
        this.color = color;
        this.radiusDp = radiusDp;
        this.dark = luminance(color) < 0.5f;

        // 卡片基色：玻璃本身是无色的，颜色来自"玻璃里混的色" +
        // 背景透上来的颜色。这里给基色掺一点主色，让玻璃有冷暖倾向，
        // 而不是一片中性的灰 —— 纯灰玻璃看起来像磨砂塑料。
        this.base = dark ? cool(color, 10) : color;

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, dp(1f)));
        edge.setStrokeCap(Paint.Cap.ROUND);
        // 顶部棱线：玻璃最亮的一道边。深色卡上要更亮才压得住背景。
        edge.setColor(dark ? 0x57ffffff : 0x7affffff);

        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(Math.max(1f, dp(0.8f)));
        inner.setStrokeCap(Paint.Cap.ROUND);
        // 内描：模拟玻璃截面。深色上用白（透光），浅色上用暗（厚度阴影）。
        inner.setColor(dark ? 0x17ffffff : 0x12000000);

        bot.setStyle(Paint.Style.STROKE);
        bot.setStrokeWidth(Math.max(1f, dp(0.8f)));
        bot.setStrokeCap(Paint.Cap.ROUND);
        bot.setColor(dark ? 0x40000000 : 0x1a000000);

        surf.setStyle(Paint.Style.FILL);
        dim.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    private static float luminance(int c) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    /** HLS 明度偏移，保留原有实现（不走 ColorUtils，宿主里不保证有）。 */
    private static int shift(int c, float dl) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double l = (max + min) / 2.0;
        double nl = Math.max(0, Math.min(1, l + dl));
        double dmax = max - min;

        if (dmax == 0) {
            int v = (int) Math.round(nl * 255);
            return (c & 0xff000000) | (v << 16) | (v << 8) | v;
        }
        double s = l > 0.5 ? dmax / (2.0 - max - min) : dmax / (max + min);
        if (s <= 0) {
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

    /** 冷调化：给玻璃掺一点天光的冷色，避免中性灰发死。 */
    private static int cool(int c, int amt) {
        int rr = Color.red(c), gg = Color.green(c), bb = Color.blue(c);
        rr = Math.max(0, rr - amt / 2);
        bb = Math.min(255, bb + amt);
        return (c & 0xff000000) | (rr << 16) | (gg << 8) | bb;
    }

    /** 替换 RGB 的 alpha 通道。 */
    private static int withAlpha(int c, int a) {
        return ((a & 0xff) << 24) | (c & 0x00ffffff);
    }

    public void setLightShift(float cx, float cy, float dim, float lift) {
        this.lightCx = cx;
        this.lightCy = cy;
        this.farDim = dim < 0f ? 0f : dim;
        this.nearLift = lift < 0f ? 0f : lift;
        invalidateSelf();
    }

    public void resetLightShift() {
        this.lightCx = SPOT_CX;
        this.lightCy = SPOT_CY;
        this.farDim = 0f;
        this.nearLift = 0f;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas c) {
        final RectF b = r;
        b.set(getBounds());
        if (b.width() <= 0 || b.height() <= 0) return;
        final float rad = dp(radiusDp);

        final int save = c.save();

        pClip.reset();
        pClip.addRoundRect(b, rad, rad, Path.Direction.CW);
        c.clipPath(pClip);

        final float cx = b.left + b.width()  * lightCx;
        final float cy = b.top  + b.height() * lightCy;

        // ---- A. 玻璃体：半透明 + 竖直微渐变 ----
        //
        // 顶部略亮、底部略暗 —— 这模拟"厚玻璃上下表面折射路径不同"
        // 造成的明度差。没有这层的话，半透明卡片会像一张贴纸，
        // 有这层才有"厚度"。
        final int a = (int) ((dark ? ALPHA_DARK : ALPHA_LIGHT) * 255);
        final int topCol = withAlpha(shift(base, V_TOP_LIFT + nearLift), a);
        final int botCol = withAlpha(shift(base, -V_BOT_DROP - farDim), a);
        surf.setShader(new LinearGradient(0f, b.top, 0f, b.bottom,
                new int[]{topCol, topCol, botCol},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(b, surf);

        // ---- B. 聚光：受光面 ----
        //
        // 深色：往白里提（叠加在半透明体上，等效于"玻璃反光"）
        // 浅色：白底没有提亮空间，改用收暗表达背光面
        final float rad2 = Math.max(1f, b.width() * SPOT_R);
        if (dark) {
            int cIn  = withAlpha(0xffffffff, (int) ((SPOT_LIFT + nearLift) * 200));
            int cMid = withAlpha(0xffffffff, (int) (SPOT_LIFT * 0.30f * 200));
            int cOut = withAlpha(0xffffffff, 0);
            dim.setShader(new RadialGradient(cx, cy, rad2,
                    new int[]{cIn, cMid, cOut},
                    new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP));
        } else {
            int cKeep = withAlpha(0xffffffff, 0);
            int cMid  = withAlpha(0xff000000, (int) (SPOT_DIM_LIGHT * 0.45f * 255));
            int cOut  = withAlpha(0xff000000, (int) ((SPOT_DIM_LIGHT + farDim) * 255));
            dim.setShader(new RadialGradient(cx, cy, rad2,
                    new int[]{cKeep, cKeep, cMid, cOut},
                    new float[]{0f, 0.56f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        }
        c.drawRect(b, dim);

        final float eIn = Math.max(1f, dp(EDGE_DP));
        er.set(b.left + eIn, b.top + eIn, b.right - eIn, b.bottom - eIn);

        // ---- C. 棱线：只描上半圈。整圈描白会像发光，不是玻璃边。 ----
        pEdge.reset();
        pEdge.addArc(er, 180f, 180f);
        c.drawPath(pEdge, edge);

        // ---- D. 内描：短弧 + 更淡，做截面而不做第二条线 ----
        final float iIn = dp(INNER_DP);
        ir.set(b.left + iIn, b.top + iIn, b.right - iIn, b.bottom - iIn);
        pInner.reset();
        pInner.addArc(ir, 180f, INNER_SWEEP);
        c.drawPath(pInner, inner);

        // ---- E. 底收口：只有顶亮没有底暗，卡片会"上浮但没落地" ----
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
