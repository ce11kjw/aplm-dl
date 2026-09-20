package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * 玻璃拟态背板（v2.16：科技高级感）。
 *
 * 设计目标：科技感 = 冷色 + 强层次 + 精准光斑。
 *
 * 层次（自下而上）：
 *   1) 基渐变   对角，冷调（浅色也带蓝，不是中性灰）
 *   2) 冷色光池 蓝紫大光斑 —— 科技感的主要来源
 *   3) 提亮/压暗 制造景深，让玻璃有东西可透
 *   4) 主色点缀 TikTok 红，只在右上角一小片，克制
 *
 * 与 Blur 配合：模糊半径 14dp，色块半径 0.3w~0.8w，
 * 只糊边缘、保住结构。
 */
final class GlassBg extends View {

    private final AppPalette p;

    private final Paint pBase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBlob = new Paint(Paint.ANTI_ALIAS_FLAG);

    GlassBg(Context ctx, AppPalette palette) {
        super(ctx);
        this.p = palette;
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas c) {
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        final float dl = (float) Math.sqrt(w * w + h * h);

        // ---------- 1) 基渐变（冷调）----------
        pBase.setShader(new LinearGradient(
                0f, 0f, w * 0.65f, h,
                new int[]{p.bgLift(), p.bgBase(), p.bgSink()},
                new float[]{0f, 0.42f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, pBase);

        // ---------- 2) 冷色光池（科技感核心）----------
        if (p.dark) {
            // 深色：左上一片蓝紫冷光，右下一片更深的冷
            blob(c, w * 0.10f, h * 0.06f, dl * 0.46f, p.cool, 0.30f);
            blob(c, w * 0.98f, h * 0.30f, dl * 0.40f, 0xff7a3fd8, 0.20f);
            blob(c, w * 0.30f, h * 1.02f, dl * 0.44f, 0xff2a3a80, 0.26f);
        } else {
            // 浅色：冷光要淡但要能看出来，撑起"科技"而非"办公"
            blob(c, w * 0.08f, h * 0.04f, dl * 0.50f, p.cool, 0.16f);
            blob(c, w * 1.00f, h * 0.26f, dl * 0.42f, 0xff8a5cf0, 0.11f);
            blob(c, w * 0.36f, h * 1.02f, dl * 0.48f, p.cool, 0.13f);
        }

        // ---------- 3) 明暗结构（景深）----------
        blob(c, w * 0.22f, h * 0.12f, w * 0.62f,
                p.dark ? 0xffffffff : 0xffffffff, p.dark ? 0.06f : 0.62f);
        blob(c, w * 1.00f, h * 0.90f, w * 0.66f,
                p.dark ? 0xff000000 : 0xffc2c8dd, p.dark ? 0.40f : 0.36f);

        // ---------- 4) 主色点缀（克制）----------
        blob(c, w * 0.98f, h * 0.01f, w * 0.42f,
                p.accent(), p.dark ? 0.16f : 0.07f);
    }

    private void blob(Canvas c, float cx, float cy, float r, int rgb, float peak) {
        if (peak <= 0.001f) return;
        int in  = AppPalette.alpha(rgb, Math.min(1f, peak));
        int mid = AppPalette.alpha(rgb, Math.min(1f, peak * 0.5f));
        int out = AppPalette.alpha(rgb, 0f);
        pBlob.setShader(new RadialGradient(cx, cy, r,
                new int[]{in, mid, out},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, pBlob);
    }

    static GlassBg attach(Context ctx, AppPalette palette) {
        return new GlassBg(ctx, palette);
    }
}
