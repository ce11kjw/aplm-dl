package com.aplm123.dl.ui.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * v2.07 首页的单张悬空玻璃卡。
 *
 * 结构：
 *   TiltDentDrawable（卡底：玻璃 + 倾斜 + 凹陷 + 投影）
 *     └ LinearLayout（内容：图标 / 标题 / 副标题 / 数值）
 *
 * 触摸分区（用户要求"只有按住边缘才倾斜"）：
 *   中心区  → 局部凹陷，跟随手指
 *   边缘区  → 该侧下沉倾斜 + 轻度凹陷
 *
 * 手势与 RecyclerView 的分工：
 *   DOWN 后先 requestDisallowInterceptTouchEvent(true) 拿到手势，
 *   一旦横向位移超过 touchSlop 就判定为"滑动"，立刻交还给 RecyclerView，
 *   并取消特效。这样"点按特效"和"横滑切卡"互不抢。
 */
final class HomeCardView extends FrameLayout {

    private static final long PRESS_MS   = 90L;
    private static final long RELEASE_MS = 280L;
    private static final long CANCEL_MS  = 160L;

    private final TiltDentDrawable bgDent;

    private final TextView iconView;
    private final TextView titleView;
    private final TextView subView;
    private final TextView valueView;

    private final int touchSlop;

    private float downX, downY;
    private boolean dragging = false;     // 已判定为滑动
    private boolean pressed  = false;
    private ValueAnimator anim;

    private Runnable onTap;

    /** v2.11：判定为横滑后，把 MOVE 转发给它（卡片流）。 */
    private CardStrip dispatchSink;
    private int sizeProbeFrames = 0;   // [FIX5] 计帧应是 int
    private boolean sizeUsable = true;

    HomeCardView(Context ctx) { this(ctx, null); }

    HomeCardView(Context ctx, AttributeSet attrs) { this(ctx, attrs, 0); }

    // v2.07c：补全三参构造器，与 View 家族的实例化约定一致（XML 场景）。
    HomeCardView(Context ctx, AttributeSet attrs, int defStyleAttr) {
        super(ctx, attrs, defStyleAttr);

        final AppSkin skin = new AppSkin(ctx);
        bgDent = new TiltDentDrawable(ctx, skin.card());
        setBackground(bgDent);
        setClickable(true);

        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        final LinearLayout content = new LinearLayout(ctx);   // [FIX6] 无需做字段
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        final int pad = skin.dp(16);
        content.setPadding(pad, pad, pad, pad);

        iconView = new TextView(ctx);
        iconView.setTextSize(34f);
        iconView.setGravity(Gravity.CENTER);

        titleView = new TextView(ctx);
        titleView.setTextSize(18f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(skin.text());
        titleView.setGravity(Gravity.CENTER);

        subView = new TextView(ctx);
        subView.setTextSize(12f);
        subView.setTextColor(skin.textDim());
        subView.setGravity(Gravity.CENTER);

        valueView = new TextView(ctx);
        valueView.setTextSize(15f);
        valueView.setTextColor(skin.accent());
        valueView.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams lpIcon =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lpIcon.bottomMargin = skin.dp(10);

        LinearLayout.LayoutParams lpTitle =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lpTitle.topMargin = skin.dp(2);

        LinearLayout.LayoutParams lpValue =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lpValue.topMargin = skin.dp(8);

        content.addView(iconView, lpIcon);
        content.addView(titleView, lpTitle);
        content.addView(subView);
        content.addView(valueView, lpValue);

        addView(content, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** v2.11：只更新右侧数值，不重绑图标/标题。 */
    void setValue(String value) {
        if (valueView != null) valueView.setText(value);
    }

    /** v2.11：设置横滑时的 MOVE 接收方（CardStrip）。 */
    void setDispatchSink(CardStrip sink) {
        this.dispatchSink = sink;
    }

    void bind(String icon, String title, String sub, String value, Runnable tap) {
        iconView.setText(icon);
        titleView.setText(title);
        subView.setText(sub);
        valueView.setText(value);
        onTap = tap;
    }

    // ==================== 触摸 ====================

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = e.getX(); downY = e.getY();
                dragging = false;
                pressed = true;

                // 先抓住手势，滑动判定后再交还
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                startPress(e);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!pressed) return true;

                if (!dragging) {
                    float dx = Math.abs(e.getX() - downX);
                    float dy = Math.abs(e.getY() - downY);
                    if (dx > touchSlop && dx > dy) {
                        dragging = true;
                        cancelPress();
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(false);
                        }
                        // v2.11：光"放开"没用 —— 本次手势序列的分发目标
                        // 在 DOWN 时已定死，父容器拿不到这之后的 MOVE。
                        // 把当前帧直接喂给卡片流，让滚动的第一帧不丢。
                        forwardToSink(e);
                        return false;
                    }
                }
                if (dragging) {
                    forwardToSink(e);
                    return false;
                }
                updatePress(e);
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (dragging || !pressed) return false;
                pressed = false;

                // [FIX4] 手指可能已滑出卡片（未超 touchSlop 的竖向漂移也算），
                // 此时不应触发点击 —— 否则"按住后滑出去再松手"会误进页面。
                final float ux = e.getX(), uy = e.getY();
                final boolean inside = ux >= 0f && ux <= getWidth()
                                    && uy >= 0f && uy <= getHeight();

                releasePress(true);
                if (inside && onTap != null) post(onTap);
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (pressed) {
                    pressed = false;
                    cancelPress();
                }
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    /** v2.11：把 MOVE 转给卡片流消费（见 forwardToSink 的调用点注释）。 */
    private void forwardToSink(MotionEvent e) {
        if (dispatchSink == null) return;
        try {
            MotionEvent c = MotionEvent.obtain(e);
            c.offsetLocation(-getLeft(), -getTop());
            dispatchSink.consumeDrag(c);
            c.recycle();
        } catch (Throwable t) {
            android.util.Log.e("aplm-diag", "forwardToSink 失败", t);
        }
    }

    private float contactSize(MotionEvent e) {
        try {
            int idx = e.getActionIndex();
            float s = e.getSize(idx);
            if (sizeUsable) {
                if (s <= 0f) {
                    sizeProbeFrames++;   // [FIX5]
                    if (sizeProbeFrames > 3) sizeUsable = false;  // 设备不支持
                    return 0f;
                }
                sizeProbeFrames = 0;
            }
            return s;
        } catch (Throwable t) {
            sizeUsable = false;
            return 0f;
        }
    }

    private float pressure(MotionEvent e) {
        try {
            return e.getPressure(e.getActionIndex());
        } catch (Throwable t) {
            return 0.5f;
        }
    }

    private void startPress(MotionEvent e) {
        cancelAnim();
        bgDent.press(e.getX(), e.getY(), contactSize(e), pressure(e));
        animateDepthTo(1f, PRESS_MS, new DecelerateInterpolator(1.8f));
    }

    private void updatePress(MotionEvent e) {
        bgDent.press(e.getX(), e.getY(), contactSize(e), pressure(e));
    }

    private void releasePress(boolean normal) {
        cancelAnim();
        bgDent.release();
        if (normal) {
            animateDepthTo(0f, RELEASE_MS, new OvershootInterpolator(2.4f));
        } else {
            animateDepthTo(0f, CANCEL_MS, new DecelerateInterpolator());
        }
    }

    private void cancelPress() {
        cancelAnim();
        bgDent.release();
        animateDepthTo(0f, CANCEL_MS, new DecelerateInterpolator());
    }

    private void animateDepthTo(float target, long dur, android.animation.TimeInterpolator ip) {
        final float from = bgDent.depth();
        if (Math.abs(from - target) < 0.001f) return;
        ValueAnimator a = ValueAnimator.ofFloat(from, target);
        a.setDuration(dur);
        a.setInterpolator(ip);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) {
                bgDent.setDepth(((Float) va.getAnimatedValue()).floatValue());
            }
        });
        a.start();
        anim = a;
    }

    private void cancelAnim() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    /**
     * v2.07c：RecyclerView 会复用卡片实例。
     * 复用时若上一次的按下/凹陷状态残留，会画出"幽灵凹陷"——
     * 卡片还没被碰就已经凹了一块。这里在被重新 attach 时清干净。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        cancelAnim();
        dragging = false;
        pressed = false;
        if (bgDent != null) bgDent.release();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnim();
        super.onDetachedFromWindow();
    }
}
