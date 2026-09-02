package com.aplm123.dl.util;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 悬浮按钮：直接挂在 Activity 的 DecorView 上，不碰宿主的任何 View id。
 * 宿主换版本、改布局都不影响它。可拖动，点击触发回调。
 */
public final class FloatBall {
    private FloatBall() {}

    private static final String TAG_KEY = "aplm-dl-ball";
    private static final int SIZE_DP = 44;

    public static void attach(Activity act, final Runnable onClick) {
        View decor = act.getWindow() == null ? null : act.getWindow().getDecorView();
        if (!(decor instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) decor;
        if (root.findViewWithTag(TAG_KEY) != null) return; // 已挂过

        int size = dp(act, SIZE_DP);
        TextView ball = new TextView(act);
        ball.setTag(TAG_KEY);
        ball.setText("存");
        ball.setTextColor(Color.WHITE);
        ball.setTextSize(15);
        ball.setGravity(Gravity.CENTER);
        ball.setElevation(dp(act, 6));

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#CC0EA5C4"));
        bg.setStroke(dp(act, 1), Color.parseColor("#66FFFFFF"));
        ball.setBackground(bg);

        FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(size, size, Gravity.END | Gravity.CENTER_VERTICAL);
        lp.rightMargin = dp(act, 8);
        ball.setLayoutParams(lp);
        ball.setOnTouchListener(new Drag(onClick, dp(act, 8)));

        root.addView(ball);
    }

    /** 拖动 + 点击判定：位移小于阈值算点击，否则算拖动。 */
    private static final class Drag implements View.OnTouchListener {
        private final Runnable onClick;
        private final int slop;
        private float downX, downY, origX, origY;
        private boolean moved;

        Drag(Runnable onClick, int slop) {
            this.onClick = onClick;
            this.slop = slop;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX(); downY = e.getRawY();
                    origX = v.getTranslationX(); origY = v.getTranslationY();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) moved = true;
                    v.setTranslationX(origX + dx);
                    v.setTranslationY(origY + dy);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved && onClick != null) onClick.run();
                    return true;
                default:
                    return false;
            }
        }
    }

    private static int dp(Activity a, float v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + 0.5f);
    }
}
