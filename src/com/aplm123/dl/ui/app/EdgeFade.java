package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

/**
 * 卡片流的边缘柔化（v2.18）。
 *
 * 与 v2.17 的 EdgeFade 的区别：
 *   旧版是把背景色渐变到透明，叠在卡片上 —— 卡片滑动时会被"涂"上一层
 *   半透明色，浅色模式下看起来像蒙了灰。而且它依赖玻璃背景的色调。
 *
 *   新版做的是**两端内收的柔和遮罩**：只在最外侧 18dp 处，把页面底色
 *   以极低 alpha 铺上去，让滑到边缘的卡片"淡出"而不是"被切"。
 *   因为底色现在是实色，这个遮罩不会产生浑浊感。
 */
final class EdgeFade extends View {

    private final AppPalette p;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float band = 0f;

    EdgeFade(Context ctx, AppPalette palette) {
        super(ctx);
        this.p = palette;
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
    }

    EdgeFade bandPx(float px) { this.band = px; invalidate(); return this; }

    @Override
    protected void onDraw(Canvas c) {
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        final float b = band > 0 ? band : w * 0.05f;
        final int solid = p.bg;

        // 左：从底色渐变到透明
        paint.setShader(new LinearGradient(
                0f, 0f, b, 0f,
                new int[]{
                        AppPalette.alpha(solid, p.dark ? 0.90f : 0.95f),
                        AppPalette.alpha(solid, 0f)
                },
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, b, h, paint);

        // 右：镜像
        paint.setShader(new LinearGradient(
                w - b, 0f, w, 0f,
                new int[]{
                        AppPalette.alpha(solid, 0f),
                        AppPalette.alpha(solid, p.dark ? 0.90f : 0.95f)
                },
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(w - b, 0f, w, h, paint);

        paint.setShader(null);
    }

    static EdgeFade attach(ViewGroup container, AppPalette palette, float bandPx) {
        EdgeFade f = new EdgeFade(container.getContext(), palette).bandPx(bandPx);
        container.addView(f, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        f.bringToFront();
        return f;
    }
}
