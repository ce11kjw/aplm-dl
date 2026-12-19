package com.aplm123.dl2.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

/**
 * 纯 Canvas 的装饰件，无图片资源。
 *   Aura：整页背景 —— 近黑底 + 三团环境光晕（翠绿右上 / 星蓝左侧 / 琥珀右下）
 *   Ring：Hero 卡片右侧的渐变圆环，当视觉锚点
 */
public final class Art {

    private Art() { }

    /** 背景光晕层，放在 ScrollView 下面，不拦截触摸。 */
    public static final class Aura extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Aura(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            canvas.drawColor(Tokens.BG);
            if (w <= 0 || h <= 0) return;
            glow(canvas, w * 0.95f, h * 0.04f, w * 1.10f, Tokens.GLOW_A);
            glow(canvas, w * 0.00f, h * 0.36f, w * 0.95f, Tokens.GLOW_B);
            glow(canvas, w * 0.98f, h * 0.88f, w * 0.80f, Tokens.GLOW_C);
        }

        private void glow(Canvas c, float cx, float cy, float r, int color) {
            if (r <= 2f) return;
            int edge = color & 0x00ffffff;
            RadialGradient g = new RadialGradient(cx, cy, r,
                    new int[]{ color, edge }, new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            p.setShader(g);
            c.drawCircle(cx, cy, r, p);
            p.setShader(null);
        }
    }

    /** 渐变圆环：底轨 + 翠绿→星蓝主弧 + 内圈细弧 + 端点圆点。 */
    public static final class Ring extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Ring(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float m = Math.min(w, h);
            if (m <= 0) return;
            float cx = w / 2f, cy = h / 2f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);

            // 底轨
            float r1 = m * 0.36f;
            p.setShader(null);
            p.setColor(Tokens.withAlpha(Tokens.ACCENT, 0x1f));
            p.setStrokeWidth(m * 0.10f);
            c.drawCircle(cx, cy, r1, p);

            // 主弧：翠绿 → 星蓝 → 翠绿
            SweepGradient sg = new SweepGradient(cx, cy,
                    new int[]{ Tokens.ACCENT, Tokens.BLUE, Tokens.ACCENT },
                    new float[]{ 0f, 0.5f, 1f });
            Matrix mx = new Matrix();
            mx.setRotate(-115f, cx, cy);
            sg.setLocalMatrix(mx);
            p.setShader(sg);
            p.setStrokeWidth(m * 0.10f);
            RectF r1r = new RectF(cx - r1, cy - r1, cx + r1, cy + r1);
            c.drawArc(r1r, 0, 248, false, p);

            // 内圈细弧
            float r2 = m * 0.20f;
            p.setShader(null);
            p.setColor(Tokens.withAlpha(Tokens.BLUE, 0xaa));
            p.setStrokeWidth(m * 0.035f);
            RectF r2r = new RectF(cx - r2, cy - r2, cx + r2, cy + r2);
            c.drawArc(r2r, 30, 170, false, p);

            // 主弧终点小圆点
            p.setStyle(Paint.Style.FILL);
            p.setColor(Tokens.ACCENT);
            double a = Math.toRadians(-115 + 248);
            c.drawCircle(cx + r1 * (float) Math.cos(a), cy + r1 * (float) Math.sin(a), m * 0.04f, p);
        }
    }
}
