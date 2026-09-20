package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 玻璃卡片视图（v2.14）。
 *
 * 视觉三层（玻璃拟态的必要条件）：
 *   1) 半透明填充   —— 背景透上来（cardTop → cardBottom 竖向微渐变，
 *                      做出"玻璃有厚度"）
 *   2) 边缘高光     —— 顶边一条亮线、底边一条暗线，模拟光的折射
 *   3) 描边         —— 1px 的 hair 色，把卡片从背景里"切"出来
 *
 * 交互（保留历史需求）：
 *   - 按下时在被点处出现一团光斑（接触光）
 *   - 手指靠近左/右边缘时，卡片朝该边轻微倾斜（TiltDent 的凹陷感）
 *   - 抬手后光斑余韵衰减，不是瞬间消失
 *
 * 触摸判定：
 *   卡片自己负责"是否算点击"（位移 < touchSlop 且时长合理），
 *   一旦判定为横滑就交给 CardStrip —— 详见 CardStrip 的注释。
 */
final class GlassCard extends View {

    interface TapListener { void onTap(); }

    private final AppPalette p;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path  clip = new Path();

    private float radius;
    private TapListener tapListener;

    // ---------- 触摸状态 ----------
    private float downX, downY;
    private long  downAt;
    private float spotX = -1f, spotY = -1f;   // 接触光斑（卡片坐标）
    private float spotR = 0f;
    private float spotAlpha = 0f;
    private boolean pressed = false;
    private float tilt = 0f;                  // -1 左倾 .. +1 右倾

    private int touchSlop;
    /** 判定为横滑后，把 MOVE 交给它消费。 */
    private View dispatchSink;

    GlassCard(Context ctx, AppPalette palette) {
        super(ctx);
        this.p = palette;
        this.radius = ctx.getResources().getDisplayMetrics().density * 22f;
        this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
    }

    void setTapListener(TapListener l) { this.tapListener = l; }
    void setDispatchSink(View v) { this.dispatchSink = v; }
    void setCornerRadius(float px) { this.radius = px; invalidate(); }

    /** 供 CardStrip 在拖动时同步视觉（可选）。 */
    void setTilt(float t) {
        if (Math.abs(t - tilt) < 0.01f) return;
        tilt = t;
        invalidate();
    }

    // ================= 绘制 =================

    @Override
    protected void onDraw(Canvas canvas) {
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        rect.set(0f, 0f, w, h);

        // ---- 1) 玻璃体（半透明竖向渐变）----
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(
                0f, 0f, 0f, h,
                p.cardTop(), p.cardBottom(),
                Shader.TileMode.CLAMP));
        paint.setAlpha(255);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);

        // ---- 2) 边缘高光 ----
        // 顶边：亮线；底边：暗线。用两段细矩形 + 渐变模拟折射。
        drawEdgeLight(canvas, w, h, true);
        drawEdgeLight(canvas, w, h, false);

        // ---- 3) 接触光斑 ----
        if (spotAlpha > 0.01f && spotR > 0f) {
            paint.setShader(new android.graphics.RadialGradient(
                    spotX, spotY, spotR,
                    new int[]{
                            AppPalette.alpha(0xffffffff, spotAlpha * 0.30f * (p.dark ? 1f : 0.7f)),
                            AppPalette.alpha(0xffffffff, 0f)
                    },
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(spotX, spotY, spotR, paint);
            paint.setShader(null);
        }

        // ---- 4) 描边（最后画，压在边光之上，保证轮廓清晰）----
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
        // 科技感来自锐利的边缘线：浅色下用冷白描边，深色下用冷白描边
        paint.setColor(p.dark ? 0x33ffffff : 0x2affffff);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * 边缘高光。
     *
     * 顶边（top=true）：中间亮、两端暗 —— 光从正上方来。
     * 底边：中间暗、两端亮 —— 光绕过去的余晖。
     * 用内外两段不同 alpha 的圆弧描边近似，比纯直线自然。
     */
    private void drawEdgeLight(Canvas c, float w, float h, boolean top) {
        final float stroke = Math.max(2f, getResources().getDisplayMetrics().density * 1.5f);
        float y = top ? stroke / 2f : h - stroke / 2f;

        int bright = top
                ? AppPalette.alpha(0xffffffff, p.dark ? 0.40f : 1.0f)
                : AppPalette.alpha(0xff000000, p.dark ? 0.22f : 0.05f);
        int fade = top
                ? AppPalette.alpha(0xffffffff, 0f)
                : AppPalette.alpha(0xff000000, 0f);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setShader(new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{fade, bright, bright, fade},
                new float[]{0f, 0.30f, 0.70f, 1f},
                Shader.TileMode.CLAMP));

        // 只画顶边或底边那一段弧
        clip.reset();
        clip.addRoundRect(new RectF(1f, 1f, w - 1f, h - 1f), radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawLine(0f, y, w, y, paint);
        c.restore();

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    // ================= 触摸 =================

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downAt = System.currentTimeMillis();
                pressed = true;
                spotX = downX;
                spotY = downY;
                spotR = Math.max(getWidth(), getHeight()) * 0.55f;
                spotAlpha = 1f;
                updateTilt(downX);
                invalidate();
                // 先抢手势：这样卡片能收到完整的事件流。
                // 一旦判定为横滑，会通过 dispatchSink 把事件转给 CardStrip。
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    // 判定为横滑 —— 交还手势，并把这一帧转给卡片流
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    if (dispatchSink != null) dispatchSink.dispatchTouchEvent(e);
                    clearPress();
                    return false;
                }
                spotX = e.getX();
                spotY = e.getY();
                updateTilt(e.getX());
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                float ux = e.getX() - downX, uy = e.getY() - downY;
                boolean tap = Math.abs(ux) < touchSlop
                        && Math.abs(uy) < touchSlop
                        && System.currentTimeMillis() - downAt < 600;
                clearPress();
                if (tap && tapListener != null) tapListener.onTap();
                performClick();
                return true;

            case MotionEvent.ACTION_CANCEL:
                clearPress();
                return true;

            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** 靠近左右边缘时倾斜：0=居中不倾，±1=最大倾斜。 */
    private void updateTilt(float x) {
        float w = getWidth();
        if (w <= 0) return;
        float t = (x / w) * 2f - 1f;      // -1 .. +1
        float dead = 0.55f;               // 中间区域不倾
        if (Math.abs(t) < dead) t = 0f;
        if (t > 1f) t = 1f;
        if (t < -1f) t = -1f;
        setTilt(t);
    }

    private void clearPress() {
        pressed = false;
        spotAlpha = 0f;
        tilt = 0f;
        invalidate();
    }

    /** 抬手后让光斑余韵衰减（外部动画可调）。 */
    void fadeSpot() {
        spotAlpha = Math.max(0f, spotAlpha - 0.15f);
        if (spotAlpha > 0.01f) postInvalidateOnAnimation();
        else { spotAlpha = 0f; invalidate(); }
    }

    boolean isPressedState() { return pressed; }
}
