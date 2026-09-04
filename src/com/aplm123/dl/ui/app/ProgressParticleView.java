package com.aplm123.dl.ui.dyyds;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * 1:1 对应 Dyyds 的 com.ss.android.ugc.awemes.ui.ProgressParticleView。
 *
 * 反编译到的成员（混淆名 → 本类同形字段）：
 *   Paint ×2            → trackPaint / tipPaint
 *   Matrix              → glowMatrix
 *   ValueAnimator       → animator
 *   int[]               → gradientColors
 *   float ×5            → progress / tipX / tipY / tipRadius / glowRadius
 *   long                → lastFrameNanos
 *   boolean ×3          → running / hasVisibleTip / attached
 *   int ×3 + static int → trackColor / tipColor / trackHeight / DEFAULT_TRACK_HEIGHT
 *
 * 方法签名同样对齐：
 *   <init>(Context) / <init>(Context, AttributeSet)
 *   getGlowShader() : RadialGradient
 *   getHasVisibleTip() : boolean
 *   getTipX() : float
 *   getTipY() : float
 *   onAttachedToWindow() / onDetachedFromWindow() / onDraw(Canvas)
 *
 * 用途与 Dyyds 一致：下载进度条 —— 轨道 + 前端发光粒子；
 * 粒子位置随 progress 走，附着窗口时启动动画、脱离时停。
 */
public final class ProgressParticleView extends View {
    /** 默认轨道高度 dp，对应 Dyyds 的静态 int 字段。 */
    private static final int DEFAULT_TRACK_HEIGHT_DP = 3;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix glowMatrix = new Matrix();

    private ValueAnimator animator;
    private int[] gradientColors;

    private float progress;        // 0..1
    private float tipX;
    private float tipY;
    private float tipRadius;
    private float glowRadius;

    private long lastFrameNanos;

    private boolean running;
    private boolean hasVisibleTip;
    private boolean attached;

    private int trackColor = 0xff203044;
    private int tipColor = 0xff45d6a8;
    private int trackHeight;

    public ProgressParticleView(Context context) {
        this(context, null);
    }

    public ProgressParticleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        trackHeight = dp(DEFAULT_TRACK_HEIGHT_DP);
        tipRadius = dp(4);
        glowRadius = dp(10);
        gradientColors = new int[]{tipColor, tipColor & 0x00ffffff};
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(trackColor);
        tipPaint.setStyle(Paint.Style.FILL);
        tipPaint.setColor(tipColor);
    }

    /** 发光着色器；与 Dyyds 的 getGlowShader() 语义一致，随 tip 位置重建。 */
    private RadialGradient getGlowShader() {
        return new RadialGradient(tipX, tipY, Math.max(glowRadius, 1f),
                gradientColors, null, Shader.TileMode.CLAMP);
    }

    public boolean getHasVisibleTip() { return hasVisibleTip; }

    public float getTipX() { return tipX; }

    public float getTipY() { return tipY; }

    /** 设置进度并刷新粒子位置。progress 会被夹到 0..1。 */
    public void setProgress(float p) {
        float v = p < 0f ? 0f : (p > 1f ? 1f : p);
        if (v == progress) return;
        progress = v;
        hasVisibleTip = v > 0f && v < 1f;
        recomputeTip();
        invalidate();
    }

    public float getProgress() { return progress; }

    public void setTrackColor(int color) {
        trackColor = color;
        trackPaint.setColor(color);
        invalidate();
    }

    public void setTipColor(int color) {
        tipColor = color;
        tipPaint.setColor(color);
        gradientColors = new int[]{color, color & 0x00ffffff};
        invalidate();
    }

    private void recomputeTip() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        tipX = w * progress;
        tipY = h / 2f;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        recomputeTip();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        start();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        stop();
        super.onDetachedFromWindow();
    }

    /** 粒子呼吸动画：只改半径，不改 progress，避免和外部设置打架。 */
    private void start() {
        if (running || !attached) return;
        running = true;
        lastFrameNanos = System.nanoTime();
        animator = ValueAnimator.ofFloat(0.85f, 1.25f);
        animator.setDuration(900);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float scale = ((Float) a.getAnimatedValue()).floatValue();
                glowRadius = dp(10) * scale;
                lastFrameNanos = System.nanoTime();
                if (hasVisibleTip) invalidate();
            }
        });
        animator.start();
    }

    private void stop() {
        running = false;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float top = (h - trackHeight) / 2f;
        float bottom = top + trackHeight;
        float radius = trackHeight / 2f;

        // 轨道
        trackPaint.setColor(trackColor);
        canvas.drawRoundRect(0f, top, w, bottom, radius, radius, trackPaint);

        // 已完成段
        if (progress > 0f) {
            trackPaint.setColor(tipColor);
            canvas.drawRoundRect(0f, top, w * progress, bottom, radius, radius, trackPaint);
        }

        // 前端发光粒子
        if (hasVisibleTip) {
            recomputeTip();
            glowMatrix.reset();
            tipPaint.setShader(getGlowShader());
            canvas.drawCircle(tipX, tipY, glowRadius, tipPaint);
            tipPaint.setShader(null);
            tipPaint.setColor(tipColor);
            canvas.drawCircle(tipX, tipY, tipRadius, tipPaint);
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }
}
