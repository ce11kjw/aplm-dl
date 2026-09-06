package com.aplm123.dl.util;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.aplm123.dl.ui.ProgressRing;

/**
 * 诊断悬浮球。
 *
 * 挂在宿主 Activity 的 DecorView 上，不碰宿主任何 resource id，也不申请
 * SYSTEM_ALERT_WINDOW —— 抖音的 aapt 短名每版都变，而 DecorView 是框架层的，
 * 宿主换版本、改布局都不影响。代价是只在本进程的 Activity 内可见，
 * 这正好够用：诊断数据本身也只存在于宿主进程。
 *
 * 单击出诊断，长按复制诊断。可拖动，松手吸附到左右边缘。
 *
 * 位置用静态字段在进程内记忆 —— 宿主切 Activity 会重新走 attach，
 * 若不记住，球每次都跳回默认位置。不落盘是因为这属于临时手感，
 * 不值得为它多一次 SharedPreferences 写入。
 */
public final class FloatBall {

    private static final String TAG_KEY = "aplm-dl-diag-ball";
    private static final int SIZE_DP = 38;
    private static final int MARGIN_DP = 6;
    private static final long LONG_PRESS_MS = 500L;

    /** 进程内记住的位移。NaN 表示还没被拖过，用默认位置。 */
    private static float lastX = Float.NaN;
    private static float lastY = Float.NaN;

    private FloatBall() {}

    /** 幂等：已挂过就直接返回，可在每次 onResume 无脑调。 */
    public static void attach(Activity act, Runnable onClick, Runnable onLongClick) {
        ViewGroup root = decor(act);
        if (root == null || root.findViewWithTag(TAG_KEY) != null) return;

        int size = dp(act, SIZE_DP);
        int margin = dp(act, MARGIN_DP);

        // 自绘的进度环。下载中显示红色弧 + 百分比，空闲显示「诊」。
        // 换掉原来的 TextView 是因为进度环要在"确定进度"与"不确定态旋转"
        // 之间切换，叠 ProgressBar + TextView 还得同步显隐，一个 onDraw 更短。
        ProgressRing ball = new ProgressRing(act);
        ball.setTag(TAG_KEY);
        ball.setElevation(dp(act, 8));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                size, size, Gravity.END | Gravity.CENTER_VERTICAL);
        lp.rightMargin = margin;
        ball.setLayoutParams(lp);

        if (!Float.isNaN(lastX)) ball.setTranslationX(lastX);
        if (!Float.isNaN(lastY)) ball.setTranslationY(lastY);

        ball.setOnTouchListener(new Drag(onClick, onLongClick, dp(act, 8), margin));
        root.addView(ball);
        ball.bringToFront();
    }

    /**
     * 下载期间临时挂球（v1.36）—— 诊断球设置关着也挂，让视频下载
     * 只显示球上的百分比而不弹卡片。返回 true 表示本次是新挂的，
     * 调用方据此决定下载结束后拆不拆（诊断球开着时不能拆）。
     */
    public static boolean attachForProgress(Activity act) {
        ViewGroup root = decor(act);
        if (root == null) return false;
        if (root.findViewWithTag(TAG_KEY) != null) return false;   // 球已在
        final Runnable noop = new Runnable() {
            @Override public void run() { }
        };
        attach(act, noop, noop);
        return true;
    }

    /** 关掉开关时移除。找不到就什么都不做。 */
    public static void detach(Activity act) {
        ViewGroup root = decor(act);
        if (root == null) return;
        View ball = root.findViewWithTag(TAG_KEY);
        if (ball != null) root.removeView(ball);
    }

    private static ViewGroup decor(Activity act) {
        if (act == null || act.getWindow() == null) return null;
        View decor = act.getWindow().getDecorView();
        return (decor instanceof ViewGroup) ? (ViewGroup) decor : null;
    }

    /**
     * 拖动 + 单击 + 长按。
     *
     * 三者共用一个 OnTouchListener 而不是叠 setOnClickListener /
     * setOnLongClickListener —— 后者在 onTouch 返回 true 时收不到事件，
     * 只能在这里自己判：位移超过 slop 算拖动，否则按住超时算长按，都不是就是单击。
     */
    private static final class Drag implements View.OnTouchListener {
        private final Runnable onClick;
        private final Runnable onLongClick;
        private final int slop;
        private final int margin;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private float downX, downY, origX, origY;
        private boolean moved, longFired;
        private Runnable pendingLongPress;

        Drag(Runnable onClick, Runnable onLongClick, int slop, int margin) {
            this.onClick = onClick;
            this.onLongClick = onLongClick;
            this.slop = slop;
            this.margin = margin;
        }

        @Override public boolean onTouch(final View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    origX = v.getTranslationX(); origY = v.getTranslationY();
                    moved = false; longFired = false;
                    v.setAlpha(1f);
                    pendingLongPress = new Runnable() {
                        @Override public void run() {
                            if (moved) return;
                            longFired = true;
                            if (onLongClick != null) onLongClick.run();
                        }
                    };
                    handler.postDelayed(pendingLongPress, LONG_PRESS_MS);
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        moved = true;
                        cancelLongPress();
                    }
                    v.setTranslationX(origX + dx);
                    v.setTranslationY(clampY(v, origY + dy));
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelLongPress();
                    v.setAlpha(0.82f);
                    if (moved) {
                        snapToEdge(v);
                    } else if (!longFired
                            && e.getActionMasked() == MotionEvent.ACTION_UP
                            && onClick != null) {
                        onClick.run();
                    }
                    lastY = v.getTranslationY();
                    return true;

                default:
                    return false;
            }
        }

        private void cancelLongPress() {
            if (pendingLongPress != null) {
                handler.removeCallbacks(pendingLongPress);
                pendingLongPress = null;
            }
        }

        /** 竖直方向夹在父容器内，别拖出屏幕就再也点不到。 */
        private float clampY(View v, float ty) {
            ViewGroup parent = (v.getParent() instanceof ViewGroup)
                    ? (ViewGroup) v.getParent() : null;
            if (parent == null || parent.getHeight() == 0) return ty;
            // 布局重力是 CENTER_VERTICAL，故 translationY=0 就是垂直居中
            float limit = parent.getHeight() / 2f - v.getHeight() / 2f - margin;
            if (limit <= 0f) return 0f;
            return Math.max(-limit, Math.min(limit, ty));
        }

        /** 松手吸边：留在屏幕中间会一直挡住宿主内容。 */
        private void snapToEdge(final View v) {
            int screenWidth = v.getResources().getDisplayMetrics().widthPixels;
            int[] location = new int[2];
            v.getLocationOnScreen(location);
            float centerX = location[0] + v.getWidth() / 2f;
            // translationX=0 对应贴右边（重力 END），贴左边需要往左推整屏宽减去球和两侧边距
            float target = (centerX < screenWidth / 2f)
                    ? -(screenWidth - v.getWidth() - margin * 2)
                    : 0f;
            v.animate().translationX(target).setDuration(160L).withEndAction(new Runnable() {
                @Override public void run() { lastX = v.getTranslationX(); }
            }).start();
            lastX = target;
        }
    }

    private static int dp(Activity act, float value) {
        return (int) (value * act.getResources().getDisplayMetrics().density + 0.5f);
    }
}
