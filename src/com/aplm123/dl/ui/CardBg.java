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
 * v2.00 悬浮卡底：纯色 + 投影 + 内高光。
 *
 * 做成 Drawable 装饰器而不是改 Theme.card() 签名 —— 后者被五处调用
 * （SettingsSheet / VideoInfoSheet / DownloadPanel / QualitySheet / DiagUi），
 * 改签名会散弹式波及。这里调用侧只换一行 setBackground。
 *
 * 关于阴影，Theme 原注释写「不用阴影（宿主浮层阴影不可靠）」。那条结论
 * 针对的是 View.setElevation —— 宿主窗口不保证走 Outline 裁剪通路，
 * elevation 常整个不画。自绘 Drawable 里的 Paint.setShadowLayer 是我们
 * 自己在 Canvas 上画的，不经过 RenderNode Outline，因此不受限。
 *
 * setShadowLayer 在硬件加速下只对**文字**生效，图形阴影被忽略，
 * 所以 draw 里用 saveLayer 开离屏缓冲。代价是这一层走软件合成，
 * 但卡片静态无动画，可接受。
 */
final class CardBg extends Drawable {

    private static final int HILIGHT_DARK  = 0x1f;   // 12%
    private static final int HILIGHT_LIGHT = 0x14;   // 8%
    private static final float SHADOW_DP   = 10f;

    private final Drawable base;
    private final Context ctx;
    private final float radiusDp;
    private final boolean dark;
    private final int hair;

    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hi     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    CardBg(Context ctx, Drawable base, float radiusDp, boolean dark, int hair) {
        this.ctx = ctx;
        this.base = base;
        this.radiusDp = radiusDp;
        this.dark = dark;
        this.hair = hair;

        shadow.setStyle(Paint.Style.FILL);
        shadow.setColor(Color.BLACK);
        shadow.setShadowLayer(dp(SHADOW_DP), 0f, dp(2.5f),
                dark ? 0x66000000 : 0x33000000);

        hi.setStyle(Paint.Style.STROKE);
        hi.setStrokeWidth(Math.max(1f, dp(1f)));
        hi.setStrokeCap(Paint.Cap.ROUND);

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, dp(0.6f)));
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    @Override
    public void draw(Canvas c) {
        final RectF b = r;
        b.set(getBounds());
        final float rad = dp(radiusDp);
        final int save = c.saveLayer(null, null);

        // 1) 投影：shadowLayer 画在形状外围，形状本体被稍后的 base 覆盖。
        c.drawRoundRect(b, rad, rad, shadow);

        // 2) 本体
        base.setBounds((int) b.left, (int) b.top, (int) b.right, (int) b.bottom);
        base.draw(c);

        // 3) 外圈 hairline
        edge.setColor(hair);
        c.drawRoundRect(b, rad, rad, edge);

        // 4) 顶边内高光：只描上半圈。整圈描白会像发光，不是玻璃边。
        float inset = Math.max(1f, dp(0.8f));
        RectF ir = new RectF(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        int a = (dark ? HILIGHT_DARK : HILIGHT_LIGHT) << 24;
        hi.setShader(new LinearGradient(ir.left, ir.top, ir.left, ir.centerY(),
                a | 0x00ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        Path p = new Path();
        p.addArc(ir, 180f, 180f);
        c.drawPath(p, hi);

        c.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { base.setAlpha(alpha); }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { base.setColorFilter(cf); }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
