package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 面板（v2.19：iOS 风格，投影收到只向下）。
 *
 * ═══ v2.18 的投影错在哪 ═══
 * 上一版用两层 RectF「软阴影」近似，但两层都是**四周等宽外扩**：
 *     soft.inset(-inset, -inset * 0.6f);
 * 结果在浅色底上画出一圈均匀灰框 —— 这是"新手做卡片"最典型的特征，
 * 也是最刺眼的地方。真实世界的光从上方来，投影只该出现在**下方**，
 * 且越往下越淡、往左右快速衰减。
 *
 * ═══ v2.19 的做法 ═══
 *   1. 阴影只向下投：矩形上边与面板齐平，只有底部外扩。
 *   2. 用 LinearGradient 让阴影**向下淡出**，而不是一块等 alpha 的实心。
 *   3. 浅色模式下阴影几乎不可见（iOS 分组列表本来就不靠阴影），
 *      真正撑起层次的是"底灰 vs 面白"的明度差。
 *   4. 深色模式下不用阴影（黑底上阴影无意义），改用一条极淡提亮收边。
 *
 * 交互保留并简化：
 *   - 按下：面色向主色偏一点（不叠白，不会发灰）+ 轻微下沉
 *   - 横向拖动：判定后把事件交给 CardStrip
 */
final class Surface extends View {

    interface TapListener { void onTap(); }

    private final AppPalette p;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF shadowRect = new RectF();

    private float radius;
    private float dp;
    private float elevation;

    private int baseColor;
    private int pressedColor;

    private TapListener tapListener;
    private View dispatchSink;

    private int touchSlop;
    private float downX, downY;
    private long downAt;
    private boolean dragging;
    private boolean pressed;
    private float pressAmount;   // 0..1 动画量

    Surface(Context ctx, AppPalette palette) {
        super(ctx);
        this.p = palette;
        this.dp = ctx.getResources().getDisplayMetrics().density;
        this.radius = dp * AppSkin.R_CARD;
        this.elevation = dp * 6f;
        this.baseColor = palette.paper;
        this.pressedColor = AppPalette.mix(palette.paper, palette.accent(),
                palette.dark ? 0.16f : 0.06f);
        this.touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
    }

    Surface base(int color) {
        this.baseColor = color;
        this.pressedColor = AppPalette.mix(color, p.accent(), p.dark ? 0.16f : 0.06f);
        invalidate();
        return this;
    }

    Surface radiusDp(float r) { this.radius = dpf(r); invalidate(); return this; }
    Surface elevationDp(float e) { this.elevation = dpf(e); invalidate(); return this; }

    void setTapListener(TapListener l) { this.tapListener = l; }
    void setDispatchSink(View v) { this.dispatchSink = v; }

    private float dpf(float v) { return v * dp; }

    // ================= 绘制 =================

    @Override
    protected void onDraw(Canvas canvas) {
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        final float r = Math.min(radius, Math.min(w, h) * 0.20f);

        // ---- 投影：只向下，且向下淡出（v2.19 的核心修复）----
        //
        // 关键点：shadowRect 的**上边与面板顶对齐**，不向左右外扩。
        // 只在底部和两侧下沿极少量外扩，并用纵向渐变淡出。
        // 这样得到的是"压在纸上的影子"，而不是"框住卡片的灰边"。
        if (elevation > 0.5f && !p.dark) {
            final float spread = elevation * 0.5f;      // 左右外扩量（很小）
            final float drop   = elevation * 0.9f;      // 向下偏移

            shadowRect.set(
                    spread * 0.35f,                          // 左边：几乎不外扩
                    h - elevation * 0.35f,                   // 顶边：从面板下沿开始
                    w - spread * 0.35f,                      // 右边：几乎不外扩
                    h + drop);                               // 底边：向下外扩

            shadowPaint.setStyle(Paint.Style.FILL);
            // 纵向渐变：靠近面板底部最实，往下迅速淡出
            shadowPaint.setShader(new LinearGradient(
                    0f, shadowRect.top,
                    0f, shadowRect.bottom,
                    AppPalette.alpha(p.shadow(), 0.85f),
                    AppPalette.alpha(p.shadow(), 0f),
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(shadowRect, r * 0.9f, r * 0.9f, shadowPaint);
            shadowPaint.setShader(null);
        }

        // ---- 面板本体：实色 + 按压时的色偏 ----
        rect.set(0f, 0f, w, h);
        int color = AppPalette.mix(baseColor, pressedColor, pressAmount);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawRoundRect(rect, r, r, paint);

        // ---- 收边 ----
        // 浅色：几乎不描边（iOS 分组卡片本来就没有边，靠明度差分离）
        // 深色：一条极淡提亮，避免 #1c1c1e 面在 #000 底上边界发糊
        if (p.dark) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp * 0.5f));
            paint.setColor(0x14ffffff);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    // ================= 按压动画 =================

    private void animatePress(final boolean in) {
        final float from = pressAmount;
        final float to = in ? 1f : 0f;
        if (Math.abs(from - to) < 0.01f) return;
        android.animation.ValueAnimator a =
                android.animation.ValueAnimator.ofFloat(from, to);
        a.setDuration(in ? 100L : 240L);
        a.setInterpolator(in
                ? new android.view.animation.DecelerateInterpolator(1.6f)
                : new android.view.animation.DecelerateInterpolator(2.2f));
        a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator va) {
                pressAmount = (Float) va.getAnimatedValue();
                float s = 1f - 0.010f * pressAmount;
                setScaleX(s);
                setScaleY(s);
                invalidate();
            }
        });
        a.start();
    }

    // ================= 触摸 =================

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downAt = System.currentTimeMillis();
                dragging = false;
                pressed = true;
                animatePress(true);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;

            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    dragging = true;
                    pressed = false;
                    animatePress(false);
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    if (dispatchSink != null) dispatchSink.dispatchTouchEvent(e);
                    return false;
                }
                return true;
            }

            case MotionEvent.ACTION_UP: {
                float ux = e.getX() - downX, uy = e.getY() - downY;
                boolean tap = pressed
                        && Math.abs(ux) < touchSlop
                        && Math.abs(uy) < touchSlop
                        && System.currentTimeMillis() - downAt < 600;
                pressed = false;
                animatePress(false);
                if (tap && tapListener != null) tapListener.onTap();
                performClick();
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                animatePress(false);
                return true;

            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
