package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * 背景光晕层（v1.57-UI 玻璃拟态的核心）。
 *
 * 玻璃拟态的成立前提是「背后有东西」：纯色背景下，半透明卡片只会显灰，
 * 谈不上通透。这一层在页面左上角铺一团极淡的主色光晕，
 * 卡片浮在光上，棱线与渐变才有参照物 —— 效果差异主要来自这里。
 *
 * 三层叠加：
 *   ① 左上主色光晕（薄荷绿，半径约屏宽的 0.9 倍）
 *   ② 右下微弱冷光（蓝色调，避免整页只有一种色相而发闷）
 *   ③ 纵向压深（顶亮底暗，把视线压向上方内容）
 *
 * 性能：只在尺寸变化时重建 Shader，onDraw 只做两次 drawRect/drawCircle，
 * 无分配、无循环。放在最底层（第一个 addView），不参与任何交互。
 *
 * ⚠️ 纯绘制，不含业务逻辑。
 */
public final class PageGlowView extends View {

    private Paint basePaint;      // ★ 深色底（必须最先铺，否则会露出 Window 浅色背景）
    private Paint glowPaint;      // 左上主色光晕
    private Paint coolPaint;      // 右下冷光
    private Paint scrimPaint;     // 纵向压深

    private float w, h;

    public PageGlowView(Context context) {
        super(context);
        setWillNotDraw(false);
        basePaint = new Paint();
        basePaint.setColor(Palette.BG);          // 实心深底
        glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        coolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        w = nw;
        h = nh;
        buildShaders();
    }

    private void buildShaders() {
        if (w <= 0 || h <= 0) return;

        // ① 左上主色光晕：中心偏左上，半径取较长边的 0.85 倍
        float r1 = Math.max(w, h) * 0.72f;   // 收小半径=更集中，同样的 alpha 下更"有形"
        glowPaint.setShader(new RadialGradient(
                w * 0.22f, h * 0.10f, r1,
                new int[]{ Palette.GLOW_CENTER, Palette.GLOW_MID, 0x00000000 },
                new float[]{ 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP));

        // ② 冷光层：**已停用**。
        //
        // 第二版在这里叠了一层蓝色径向渐变，与主色光晕在屏幕中部相遇，
        // 两者混合后把深底推成浅灰白 —— 真机截图确认整页发白、玻璃感全失。
        // 低透明度下第二色相只会拉低饱和，不会"丰富层次"，故去掉。
        // shader 置 null，onDraw 里对应那次 drawRect 会直接跳过。
        coolPaint.setShader(null);

        // ③ 纵向压深：顶部几乎不压，底部压深，视线自然落在上半屏
        scrimPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                new int[]{ 0x00000000, 0x22000000 },
                new float[]{ 0.45f, 1f },
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        try {
            if (w <= 0 || h <= 0) return;
            // ★ 必须先铺深色底：rootColumn 改成透明后，这一层是唯一的背景，
            //   不铺就会露出 Activity 主题的浅色 Window 背景（真机表现为整页发白）。
            canvas.drawRect(0, 0, w, h, basePaint);
            canvas.drawRect(0, 0, w, h, glowPaint);
            if (coolPaint.getShader() != null) canvas.drawRect(0, 0, w, h, coolPaint);
            canvas.drawRect(0, 0, w, h, scrimPaint);
        } catch (Throwable ignored) {
            // 绘制失败不影响功能，退化为纯背景色
        }
    }
}
