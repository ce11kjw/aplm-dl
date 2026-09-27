package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 宿主浮层卡底（v3.8 重新设计：实色 + 顶边强调）。
 *
 * ═══ 为什么推倒重来 ═══
 * v2.12 起这里是"玻璃拟态"：半透明体 + 竖直渐变 + 径向聚光 +
 * 上下棱线 + 内描，五层叠加。当时被用户否决（"什么玻璃就不要了"），
 * 但**只改了独立 APP，宿主浮层一直留着这层装饰没回滚**。
 *
 * 后果在真机上很明确（用户截图）：
 *   - 浮层半透明，TikTok 内容直接透上来，文字压在视频画面上读不清
 *   - 顶部棱线是一条画在上半圈的弧，浮层越大弧越长，
 *     最后变成横穿整块的一大道白弧
 *   - 五个浮层全部中招：作品信息 / 画质诊断 最严重，
 *     设置浮层因为底色接近白才勉强能看
 *
 * ═══ 新设计（方案 2：实色 + 顶边强调）═══
 * 只做三件事，全部是静态的，零每帧开销：
 *
 *   1. 实色面：完全不透明。深色下不纯黑、浅色下不纯白 ——
 *      纯色块在视频画面上会像"挖了个洞"，略偏一点才嵌得进去。
 *   2. 顶边强调条：2dp，品牌色从左侧浓到右侧淡出。
 *      这是整个模块的视觉记号，也让浮层有明确的"顶"。
 *   3. 1px 描边：跟宿主背景分层，替代投影
 *      （宿主浮层里投影不可靠，且用户否决过"投影灰框"）。
 *
 * 深浅跟随宿主：dark 由底色亮度反推，不信调用方传的值。
 * ═══════════════════════════════════════
 */
public final class CardBg extends Drawable {

    /** 顶边强调条高度（dp）。 */
    private static final float BAR_DP = 2f;
    /** 强调条占卡片宽度的比例，之后淡出。 */
    private static final float BAR_RATIO = 0.62f;

    private final Context ctx;
    private final float radiusDp;
    private final int color;

    private final Paint surf  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path  clip  = new Path();
    private final RectF r     = new RectF();
    private final RectF barR  = new RectF();

    private final boolean dark;
    private final int base;

    public CardBg(Context ctx, int color, float radiusDp) {
        this.ctx = ctx;
        this.color = color;
        this.radiusDp = radiusDp;
        this.dark = luminance(color) < 0.5f;

        // 实色面，不掺色相。玻璃那套"掺主色"的逻辑在实色面上会显脏。
        this.base = color;

        surf.setStyle(Paint.Style.FILL);

        bar.setStyle(Paint.Style.FILL);

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, dp(1f)));
        edge.setColor(dark ? Theme.COUI_HAIR_DARK : Theme.COUI_HAIR_LIGHT);
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    private static float luminance(int c) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    /** 替换 RGB 的 alpha 通道。 */
    private static int withAlpha(int c, int a) {
        return ((a & 0xff) << 24) | (c & 0x00ffffff);
    }

    /**
     * 光照偏移接口。
     *
     * v2.12 用它做"卡片随倾斜改变受光面"。新设计里没有聚光了，
     * 但**保留这个方法**：五个浮层都在调它，删掉要散弹式改五处，
     * 而它现在只是空实现，没有成本。
     */
    public void setLightShift(float cx, float cy, float dim, float lift) {
        // 实色面不做光照，留空。
    }

    @Override
    public void draw(Canvas c) {
        r.set(getBounds());
        if (r.width() <= 0 || r.height() <= 0) return;

        final float rad = dp(radiusDp);
        final int save = c.save();

        clip.reset();
        clip.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.clipPath(clip);

        // ---- 1. 实色面 ----
        // 完全不透明。浮层压在视频画面上，半透明等于让内容穿过来，
        // 这是用户截图里最直接的问题。
        surf.setColor(base);
        c.drawRect(r, surf);

        // ---- 2. 顶边强调条 ----
        // 从左侧浓起，到 BAR_RATIO 处淡出到透明。
        // 不做满宽：满宽会读成"分隔条"；做一半再淡出才像"记号"。
        final float barH = Math.max(1f, dp(BAR_DP));
        barR.set(r.left, r.top, r.left + r.width() * BAR_RATIO, r.top + barH);
        bar.setShader(new LinearGradient(
                barR.left, 0f, barR.right, 0f,
                Theme.ACCENT,
                withAlpha(Theme.ACCENT, 0),
                Shader.TileMode.CLAMP));
        c.drawRect(barR, bar);
        bar.setShader(null);

        // ---- 3. 描边 ----
        // 跟宿主背景分层。宿主浮层里投影不可靠（且"投影灰框"被否决过），
        // 1px 描边是更稳的做法。
        edge.setStrokeWidth(Math.max(1f, dp(1f)));
        c.drawRoundRect(r, rad, rad, edge);

        c.restoreToCount(save);
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
    @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
}
