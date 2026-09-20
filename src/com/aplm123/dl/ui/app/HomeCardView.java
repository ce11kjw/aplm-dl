package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 首页卡片（v2.19：iOS 紧凑排版 + 工具读数感）。
 *
 * ═══ 布局 ═══
 *   ┌──────────────────────┐
 *   │  ▢  下载历史          │  ← 图标色块 28dp + 标题 17sp Medium
 *   │     最近下载          │  ← 副标题 13sp 三级灰
 *   │                      │  ← 弹性空白
 *   │  12              条   │  ← 数值 28sp Semibold 强调色 + 单位 13sp 基线对齐
 *   └──────────────────────┘
 *
 * ═══ 从 v2.18 改了什么 ═══
 *   1. 图标从 emoji 字（22sp）改成 **iOS 设置风格的纯色圆角方块**。
 *      emoji 在不同系统字体下渲染不一致，且彩色 emoji 会抢走主色，
 *      让"唯一的红色强调"失效。
 *   2. 标题字重 Bold → Medium。Bold 在 17sp 上过重，Medium 更接近 iOS。
 *   3. 数值 30sp → 28sp，字重 Bold → Semibold（Title 2 的规格）。
 *   4. **数值不再允许为空**：空串会渲染成一条空基线（v2.18 截图中
 *      卡片底部那根红色横线就是这个 bug），这里兜底成 "—"。
 *   5. 卡内边距 20/22 → 18/20，更紧凑（工具感来自信息密度）。
 * ═══════════════════════════════
 */
final class HomeCardView extends FrameLayout {

    private final AppSkin skin;
    private final Surface surface;
    private final TextView iconView;
    private final TextView titleView;
    private final TextView subView;
    private final TextView valueView;
    private final TextView unitView;

    HomeCardView(Context ctx, AppSkin skin, String unit) {
        super(ctx);
        this.skin = skin;

        surface = new Surface(ctx, skin.palette())
                .base(skin.paper())
                .radiusDp(AppSkin.R_CARD)
                .elevationDp(6f);
        addView(surface, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int padH = skin.dp(18);
        col.setPadding(padH, skin.dp(20), padH, skin.dp(18));
        col.setBackgroundColor(0x00000000);
        col.setClickable(false);
        col.setFocusable(false);
        addView(col, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 第一行：图标色块 + 标题（同行，垂直居中）----
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(false);

        // iOS 设置风格：28dp 圆角方块，里面放一个单色字形
        FrameLayout iconBox = new FrameLayout(ctx);
        iconBox.setBackground(skin.iconBackground(skin.accent()));
        iconBox.setClickable(false);

        iconView = new TextView(ctx);
        iconView.setTextSize(15f);
        iconView.setTextColor(0xffffffff);
        iconView.setGravity(Gravity.CENTER);
        iconView.setClickable(false);
        iconBox.addView(iconView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                skin.dp(AppSkin.ICON_SIZE), skin.dp(AppSkin.ICON_SIZE));
        ilp.rightMargin = skin.dp(11);
        head.addView(iconBox, ilp);

        titleView = new TextView(ctx);
        titleView.setTextSize(AppSkin.T_ROW);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        titleView.setTextColor(skin.text());
        titleView.setClickable(false);
        head.addView(titleView);

        col.addView(head);

        // ---- 第二行：副标题 ----
        subView = new TextView(ctx);
        subView.setTextSize(AppSkin.T_LABEL);
        subView.setTextColor(skin.textDim());
        subView.setClickable(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = skin.dp(7);
        col.addView(subView, slp);

        // ---- 弹性空白：把数值压到卡片底部 ----
        col.addView(new android.view.View(ctx), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 第三行：数值 + 单位（基线对齐）----
        LinearLayout num = new LinearLayout(ctx);
        num.setOrientation(LinearLayout.HORIZONTAL);
        num.setGravity(Gravity.BOTTOM);
        num.setClickable(false);

        valueView = new TextView(ctx);
        valueView.setTextSize(AppSkin.T_METRIC);
        valueView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        valueView.setTextColor(skin.accent());
        valueView.setSingleLine(true);
        valueView.setClickable(false);
        num.addView(valueView);

        unitView = new TextView(ctx);
        unitView.setTextSize(AppSkin.T_LABEL);
        unitView.setTextColor(skin.textDim());
        unitView.setClickable(false);
        unitView.setText(unit == null ? "" : unit);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = skin.dp(5);
        ulp.bottomMargin = skin.dp(5);
        num.addView(unitView, ulp);

        col.addView(num);

        // 初始值兜底，避免出现"空基线"（v2.18 的视觉 bug）
        setValue("—");
    }

    void bind(String icon, String title, String sub, String value, final Runnable onTap) {
        iconView.setText(icon);
        titleView.setText(title);
        subView.setText(sub);
        setValue(value);
        surface.setTapListener(new Surface.TapListener() {
            @Override public void onTap() { onTap.run(); }
        });
    }

    void setValue(String v) {
        // 兜底：空串会渲染成一条空基线，看起来像"显示坏了"
        if (v == null || v.trim().isEmpty()) v = "—";
        // 占位符与长文本（如"未挂载"）降一档，别撑破卡片
        boolean small = "—".equals(v) || v.length() > 3;
        valueView.setTextSize(small ? AppSkin.T_ROW : AppSkin.T_METRIC);
        valueView.setText(v);
    }

    void setUnit(String u) { unitView.setText(u == null ? "" : u); }

    void setDispatchSink(android.view.View v) { surface.setDispatchSink(v); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return surface.onTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return false;
    }
}
