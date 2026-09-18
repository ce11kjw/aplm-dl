package com.aplm123.dl.ui.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.aplm123.dl.ui.Theme;

/**
 * 下载进度条：轨道 + 前端发光粒子。
 *
 * 结构对齐 参考实现的 com.ss.android.ugc.awemes.ui.ProgressParticleView：
 *   静态 1 · 实例 18 · direct 7 · virtual 11
 *
 * direct 7   两个构造器 + 4 个私有 getter + 1 个静态桥
 * virtual 11 6 个 View 回调 + start / stop / setTip(FF) / setProgress(FZ) / isRunning
 *
 * 几个刻意的写法都是为了对齐结构，不是风格偏好：
 *   - dp 换算内联，不抽 helper —— 抽出来会多一个 direct 方法
 *   - 不覆写 onSizeChanged —— 参考实现的 virtual 表里没有它，改在 onDraw 里算 tip
 *   - 字段都是 package-private —— 私有字段被匿名内部类读会生成 synthetic accessor，
 *     那会额外占 direct 名额
 */
public final class ProgressParticleView extends View {

    /** 默认轨道高度 dp。对应 参考实现 的那个静态 int。 */
    static final int DEFAULT_TRACK_HEIGHT_DP = 3;

    final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Matrix glowMatrix = new Matrix();

    ValueAnimator animator;
    int[] gradientColors;

    float progress;
    float tipX;
    float tipY;
    float tipRadius;
    float glowRadius;

    long lastFrameNanos;

    boolean running;
    boolean hasVisibleTip;
    boolean attached;

    int trackColor;
    int tipColor;
    int trackHeight;

    /** 对齐 参考实现 的自有类型字段，绘制不用它。 */
    Holder pending;

    public ProgressParticleView(Context context) {
        this(context, null);
    }

    public ProgressParticleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        // 配色统一走 Theme：轨道用 chip（极淡当前色），粒子用强调色
        Theme th = Theme.of(context);
        trackColor = th.chip;
        tipColor = Theme.ACCENT;
        trackHeight = (int) (DEFAULT_TRACK_HEIGHT_DP * density + .5f);
        tipRadius = 4f * density;
        glowRadius = 10f * density;
        gradientColors = new int[]{tipColor, tipColor & 0x00ffffff};
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(trackColor);
        tipPaint.setStyle(Paint.Style.FILL);
        tipPaint.setColor(tipColor);
        pending = new Holder("progress", 0);
    }

    // ---------- direct：4 个私有 getter + 1 个静态桥 ----------

    /** 发光着色器。RadialGradient 的圆心不可变，所以随 tip 位置重建。 */
    private RadialGradient getGlowShader() {
        return new RadialGradient(tipX, tipY, Math.max(glowRadius, 1f),
                gradientColors, null, Shader.TileMode.CLAMP);
    }

    private boolean getHasVisibleTip() { return hasVisibleTip; }

    private float getTipX() { return tipX; }

    private float getTipY() { return tipY; }

    /**
     * 动画每帧的回调体。做成静态桥而不是实例私有方法 —— 后者被匿名
     * 内部类调用时 javac 会再生成一个 synthetic accessor，多占 direct 名额。
     */
    static void tick(ProgressParticleView v, float scale) {
        v.glowRadius = 10f * v.getResources().getDisplayMetrics().density * scale;
        v.lastFrameNanos = System.nanoTime();
        if (v.getHasVisibleTip()) v.invalidate();
    }

    // ---------- virtual ----------

    /** 设置进度。animate 为 false 时只重绘，不启动呼吸动画。 */
    public void setProgress(float value, boolean animate) {
        float v = value < 0f ? 0f : (value > 1f ? 1f : value);
        if (v == progress) return;
        progress = v;
        hasVisibleTip = v > 0f && v < 1f;
        if (animate && hasVisibleTip) start(); else if (!hasVisibleTip) stop();
        invalidate();
    }

    /** 直接设定粒子位置。进度未知但要显示活动状态时用。 */
    public void setTip(float x, float y) {
        tipX = x;
        tipY = y;
        hasVisibleTip = true;
        invalidate();
    }

    public boolean isRunning() { return running; }

    /** 粒子呼吸：只改发光半径，不动 progress，避免与外部设置打架。 */
    public void start() {
        if (running || !attached) return;
        running = true;
        lastFrameNanos = System.nanoTime();
        animator = ValueAnimator.ofFloat(0.85f, 1.25f);
        animator.setDuration(900L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                tick(ProgressParticleView.this, ((Float) a.getAnimatedValue()).floatValue());
            }
        });
        animator.start();
    }

    public void stop() {
        running = false;
        ValueAnimator a = animator;
        animator = null;
        if (a != null) a.cancel();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (hasVisibleTip) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        stop();
        super.onDetachedFromWindow();
    }

    /** 不可见时停动画：省电，也避免后台无谓重绘。 */
    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible && hasVisibleTip) start(); else stop();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && hasVisibleTip) start(); else stop();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && hasVisibleTip) start(); else stop();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // tip 位置在这里算 —— 参考实现没有 onSizeChanged 覆写
        tipX = w * progress;
        tipY = h / 2f;

        float top = (h - trackHeight) / 2f;
        float bottom = top + trackHeight;
        float radius = trackHeight / 2f;

        trackPaint.setColor(trackColor);
        canvas.drawRoundRect(0f, top, w, bottom, radius, radius, trackPaint);

        if (progress > 0f) {
            trackPaint.setColor(tipColor);
            canvas.drawRoundRect(0f, top, w * progress, bottom, radius, radius, trackPaint);
        }

        if (getHasVisibleTip()) {
            glowMatrix.reset();
            tipPaint.setShader(getGlowShader());
            canvas.drawCircle(getTipX(), getTipY(), glowRadius, tipPaint);
            tipPaint.setShader(null);
            tipPaint.setColor(tipColor);
            canvas.drawCircle(getTipX(), getTipY(), tipRadius, tipPaint);
        }
    }
}
