package com.aplm123.dl.ui.app;

import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * 真模糊引擎（v2.14.1 调参）。
 *
 * 原理：
 *   View.setRenderEffect(RenderEffect.createBlurEffect(...)) 把该 View
 *   已绘制的内容整块做高斯模糊，系统级 GPU 实现。
 *
 * 分层（玻璃拟态的必要条件）：
 *   1) GlassBg 画色块拼图（有边界的内容）
 *   2) Blur.apply() 把边界糊开成柔和光晕
 *   3) 半透明卡片叠上去 → 透出光晕 = 玻璃
 *
 * ── v2.14.1 的教训（重要）──────────────
 * 首版把 RADIUS_BG 设成 40dp，在 520dpi（3.25x）下约 130px，
 * 而色块 peak alpha 只有 0.05 —— 结果 130px 的模糊把 0.05 的
 * 色块彻底抹平，背景退化成一片均匀色，玻璃感全无。
 *
 * 结论：模糊半径必须与色块半径、色块强度匹配。
 *   色块半径 ≈ 0.5w（约 600px）
 *   模糊半径 ≈ 45px（14dp）→ 只糊边缘，保住结构
 * 若调大色块强度，模糊半径才有空间继续加大。
 * ────────────────────────────────────
 */
final class Blur {

    /**
     * 背景层模糊半径（dp）。
     *
     * 14dp ≈ 45px @520dpi。这个量级只把色块边缘糊开，
     * 保留大块明暗结构 —— 那正是玻璃卡片要"透"的东西。
     */
    static final float RADIUS_BG = 14f;

    /** 卡片自身若需要轻微糊（当前不用，留接口）。 */
    static final float RADIUS_CARD = 10f;

    private Blur() { }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;   // API 31
    }

    /**
     * 对目标 View 施加模糊。
     *
     * @param v        被模糊的 View（背景层）
     * @param radiusDp 模糊半径，单位 dp
     * @return true = 真模糊；false = 走了降级
     */
    static boolean apply(View v, float radiusDp) {
        if (v == null) return false;
        if (!supported()) {
            degrade(v);
            return false;
        }
        try {
            float px = radiusDp * v.getResources().getDisplayMetrics().density;
            if (px < 0.1f) px = 0.1f;
            RenderEffect fx = RenderEffect.createBlurEffect(
                    px, px, Shader.TileMode.CLAMP);
            v.setRenderEffect(fx);
            return true;
        } catch (Throwable t) {
            android.util.Log.e("aplm-diag", "模糊失败，降级", t);
            degrade(v);
            return false;
        }
    }

    static void clear(View v) {
        if (v == null || !supported()) return;
        try { v.setRenderEffect(null); } catch (Throwable ignored) { }
    }

    /**
     * 低版本降级（API < 31）：不做模糊，只把背景调淡。
     *
     * 不模糊时色块边界是锐利的，叠上半透明卡片会显得脏；
     * 调淡可以退化成"柔和的底"。
     */
    private static void degrade(View v) {
        try { v.setAlpha(0.9f); } catch (Throwable ignored) { }
    }
}
