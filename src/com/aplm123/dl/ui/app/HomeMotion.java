package com.aplm123.dl.ui.app;

import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;

/**
 * 动效（v2.18：更慢、更短位移、更克制）。
 *
 * v2.17 用了 14~18dp 的位移 + Overshoot 回弹。真机上回弹在实色面板上
 * 显得"弹手"，位移也让整页像在抖。这一版全部收敛：
 *
 *   - 位移 8~12dp（原来 14~18）
 *   - 只用 Decelerate，不用 Overshoot —— 实色面板"落定"就好，不需要弹
 *   - 时长 240~320ms，间隔 45ms
 *   - 卡片流只做透明度，不做缩放（实色缩放在真机上有明显的锯齿边缘）
 *
 * 原则：进场动效的目的是"掩盖首帧的空"，而不是表演。看得见效果就过了。
 */
final class HomeMotion {

    private static final long STEP = 45L;

    private HomeMotion() { }

    static void enter(View v, int index) {
        enter(v, index, 10f);
    }

    static void enter(View v, int index, float riseDp) {
        if (v == null) return;
        final float rise = riseDp * v.getResources().getDisplayMetrics().density;
        v.setAlpha(0f);
        v.setTranslationY(rise);
        Interpolator ip = new DecelerateInterpolator(2.0f);
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(STEP * Math.max(0, index))
                .setDuration(280L)
                .setInterpolator(ip)
                .start();
    }

    /** 卡片流：只淡入，不缩放。 */
    static void enterCards(View v, int index) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationY(12f * v.getResources().getDisplayMetrics().density);
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(STEP * Math.max(0, index))
                .setDuration(320L)
                .setInterpolator(new DecelerateInterpolator(2.0f))
                .start();
    }

    /** 页面进场：极轻的淡入，几乎察觉不到，只是避免"啪"地出现。 */
    static void enterPage(View v) {
        if (v == null) return;
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(220L).start();
    }

    /** 列表条目依次进场（用于落地页里的条目）。 */
    static void enterList(ViewGroup parent, int startIndex) {
        if (parent == null) return;
        int idx = startIndex;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c == null) continue;
            boolean isLabel = c instanceof android.widget.TextView
                    && ((android.widget.TextView) c).getTextSize() < 40f;
            enter(c, idx++, isLabel ? 6f : 10f);
        }
    }
}
