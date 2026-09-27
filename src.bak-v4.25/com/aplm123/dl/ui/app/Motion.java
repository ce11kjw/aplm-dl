package com.aplm123.dl.ui.app;

import android.animation.TimeInterpolator;
import android.view.animation.PathInterpolator;

final class Motion {

    private Motion() { }

    static final long PRESS = 120L;
    static final long STATE = 180L;
    static final long ENTER_ROW = 200L;
    static final long ENTER_PANEL = 240L;
    static final long VIEW = 300L;
    static final long STEP = 40L;
    static final float RISE_ROW = 8f;
    static final float RISE_PANEL = 12f;

    private static final TimeInterpolator EASE_OUT = new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    private static final TimeInterpolator EASE_IN_OUT = new PathInterpolator(0.77f, 0f, 0.175f, 1f);
    private static final TimeInterpolator EASE_DRAWER = new PathInterpolator(0.32f, 0.72f, 0f, 1f);

    static TimeInterpolator easeOut() { return EASE_OUT; }
    static TimeInterpolator easeInOut() { return EASE_IN_OUT; }
    static TimeInterpolator easeDrawer() { return EASE_DRAWER; }

    static void enter(android.view.View v, long delayMs, float riseDp, long durationMs) {
        if (v == null) return;
        final float rise = riseDp * v.getResources().getDisplayMetrics().density;
        v.setAlpha(0f);
        v.setTranslationY(rise);
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delayMs).setDuration(durationMs)
                .setInterpolator(EASE_OUT).start();
    }

    static void enter(android.view.View v, int index) {
        enter(v, STEP * Math.max(0, index), RISE_ROW, ENTER_ROW);
    }

    static void enterPanel(android.view.View v, int index) {
        enter(v, STEP * Math.max(0, index), RISE_PANEL, ENTER_PANEL);
    }

    static void crossFade(final android.view.View out, final android.view.View in) {
        if (in != null) {
            in.setAlpha(0f);
            in.setVisibility(android.view.View.VISIBLE);
            in.animate().alpha(1f).setDuration(VIEW).setInterpolator(EASE_OUT).start();
        }
        if (out != null && out != in) {
            out.animate().alpha(0f).setDuration(STATE).setInterpolator(EASE_OUT)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            out.setAlpha(1f);
                            out.setVisibility(android.view.View.GONE);
                        }
                    }).start();
        }
    }

    static void press(android.view.View v, boolean down) {
        if (v == null) return;
        v.animate().scaleX(down ? 0.97f : 1f).scaleY(down ? 0.97f : 1f)
                .setDuration(PRESS).setInterpolator(EASE_OUT).start();
    }

    static void slideIn(android.view.View v, float fromDp, long durationMs) {
        if (v == null) return;
        final float from = fromDp * v.getResources().getDisplayMetrics().density;
        v.setAlpha(0f);
        v.setTranslationX(from);
        v.animate().alpha(1f).translationX(0f)
                .setDuration(durationMs).setInterpolator(EASE_OUT).start();
    }
}
