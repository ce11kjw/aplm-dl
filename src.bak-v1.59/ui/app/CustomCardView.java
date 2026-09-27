package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.cardview.widget.CardView;

/**
 * 玻璃拟态卡片（v1.57-UI 重写）。
 *
 * 旧版是个空壳：完全继承 CardView，只给 XML 一个自有类名。
 * 新版在这里承载玻璃效果 —— 选中它的原因：
 *   1. 全 App 的卡片都走这个类（MainActivity.build() 里三处 new CustomCardView），
 *      改一处即可全局生效，不用碰 MainActivity 的布局结构。
 *   2. 它是唯一被 CardView 包裹的容器，天然有圆角与 elevation，
 *      背景层可安全替换而不用自己处理裁剪。
 *
 * 实现方式：**不改 CardView 的绘制，只在它之上叠加两层**。
 *   - 背景 drawable 换成半透明纵向渐变 + 1px 棱线（GlassKit.glassPanel）
 *   - dispatchDraw 里补一条顶边高光（模拟玻璃上沿反光）
 *
 * 这样做的好处：CardView 原有的圆角裁剪、elevation 投影、防重叠逻辑全部保留，
 * 出问题时把这两个方法停掉即退回旧观感 —— 是"可回退的美化"，不是重写。
 *
 * ⚠️ 本类只涉及绘制，不含任何数据/网络/文件逻辑。
 */
public class CustomCardView extends CardView {

    /** 顶边高光。null 表示未启用（低版本或显式关闭）。 */
    private Drawable topHighlight;

    /** 是否强调态（启用中）。 */
    private boolean accent;

    /** 圆角缓存，setRadius 时同步给高光层。 */
    private float radiusPx = -1f;

    public CustomCardView(Context context) {
        super(context);
        init();
    }

    public CustomCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setWillNotDraw(false);
    }

    /** 切换强调态。MainActivity 刷新启用状态时按需调用。 */
    public void setAccent(boolean on) {
        if (accent == on) return;
        accent = on;
        applyGlass();
    }

    public boolean isAccent() { return accent; }

    @Override
    public void setRadius(float radius) {
        super.setRadius(radius);
        radiusPx = radius;
        applyGlass();
    }

    /**
     * 装配玻璃外观。
     *
     * 注意：这里**替换 setCardBackgroundColor 的效果**，但不调用它 ——
     * CardView 内部会用 background 绘制自己的圆角底，两者同时存在会互相盖。
     * 所以走 setBackground(...)，并把 elevation 降到 0（阴影交给背景渐变表现）。
     */
    private void applyGlass() {
        float r = radiusPx > 0 ? radiusPx : getResources().getDisplayMetrics().density * 16f;
        try {
            Drawable bg = accent
                    ? GlassKit.glassPanelAccent(r)
                    : GlassKit.glassPanel(r);
            setBackground(bg);
            // 玻璃不需要 CardView 自己的投影：厚投影会显得"塑料"，
            // 层次改由背景渐变 + 顶边高光表达。
            setCardElevation(0f);
            topHighlight = GlassKit.topEdgeHighlight(r);
        } catch (Throwable t) {
            // 任何绘制异常都不该影响功能，静默退回普通卡片
            topHighlight = null;
        }
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (topHighlight == null) return;
        try {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            // 顶边高光：占顶部 1.5dp 左右，横向内缩 1px 避免压到棱线
            int hh = Math.max(1, Math.round(getResources().getDisplayMetrics().density * 1.5f));
            topHighlight.setBounds(1, 1, w - 1, 1 + hh);
            topHighlight.setAlpha(accent ? 102 : 64);   // 强调态更亮
            topHighlight.draw(canvas);
        } catch (Throwable ignored) {
        }
    }

    // ───────────── 按压反馈 ─────────────

    /**
     * 按压缩放 0.97。
     *
     * 为什么在 View 层做而非 setOnTouchListener：卡的点击可能由子 View
     * 消费，OnTouchListener 会漏掉那些情况；覆写 dispatchTouchEvent 能
     * 覆盖全部手势（包括落在子 View 上的），且不改变原有点击逻辑。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                GlassKit.press(this, true);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                GlassKit.press(this, false);
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }
}
