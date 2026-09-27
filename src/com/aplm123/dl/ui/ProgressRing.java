package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

import com.aplm123.dl.util.Progress;

/**
 * 悬浮球的绘制体：白色半透明圆底 + 红色进度弧 + 中心文字。
 *
 * 自绘而不是叠 ProgressBar + TextView：
 * 圆环要跟着 Progress 的状态在「进度弧」与「不确定态旋转弧」之间切换，
 * 两个控件叠起来还得同步显示隐藏，一个 onDraw 反而更短。
 *
 * 空闲时画「诊」，下载中画百分比。总长未知（Content-Length 为 -1）时
 * 画一段匀速旋转的弧 —— 这种情况必须和「0%」区分开，
 * 否则用户会以为卡住了。
 */
public final class ProgressRing extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    /** 不确定态的起始角，每帧递增。 */
    private float spin;

    public ProgressRing(Context ctx) {
        super(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;

        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xf2ffffff);          // 近白半透明，压在视频上也看得清

        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(3f * d);
        track.setColor(0x33000000);

        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(3f * d);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(Theme.ACCENT);           // 强调红

        text.setColor(Theme.COUI_TEXT_LIGHT);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 12f, ctx.getResources().getDisplayMetrics()));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float pad = arc.getStrokeWidth();
        float r = Math.min(w, h) / 2f - pad;

        c.drawCircle(cx, cy, Math.min(w, h) / 2f, fill);
        box.set(cx - r, cy - r, cx + r, cy + r);

        boolean active = Progress.active();
        if (active) {
            c.drawArc(box, 0f, 360f, false, track);
            float ratio = Progress.ratio();
            if (ratio < 0f) {
                // 总长未知：转一段固定长度的弧，表示"在动但不知道还剩多少"
                spin = (spin + 6f) % 360f;
                c.drawArc(box, spin - 90f, 90f, false, arc);
                drawCenter(c, cx, cy, "…");
                postInvalidateOnAnimation();
            } else {
                c.drawArc(box, -90f, 360f * ratio, false, arc);
                drawCenter(c, cx, cy, Progress.percent() + "%");
                // 进度由后台线程推进，UI 侧按帧重画
                postInvalidateOnAnimation();
            }
        } else {
            drawCenter(c, cx, cy, "诊");
        }
    }

    private void drawCenter(Canvas c, float cx, float cy, String s) {
        Paint.FontMetrics fm = text.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        c.drawText(s, cx, baseline, text);
    }
}
