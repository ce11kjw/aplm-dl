package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 首页卡片（v2.14 重写）。
 *
 * 结构：
 *   FrameLayout
 *     ├ GlassCard        玻璃底 + 触摸 + 光斑（在最底层）
 *     └ LinearLayout     内容：图标 / 标题 / 副标题 / 数值
 *
 * 触摸由 GlassCard 统一处理（光斑 + 边缘倾斜 + 判定点击或横滑）。
 * 本类只是壳，把触摸转发给 GlassCard，判定为横滑时由 GlassCard
 * 通过 dispatchSink 交给 CardStrip。
 */
final class HomeCardView extends FrameLayout {

    private final AppSkin skin;
    private final GlassCard glass;
    private final TextView iconView;
    private final TextView titleView;
    private final TextView subView;
    private final TextView valueView;

    HomeCardView(Context ctx, AppSkin skin) {
        super(ctx);
        this.skin = skin;

        glass = new GlassCard(ctx, skin.palette());
        addView(glass, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        int pad = skin.dp(22);
        col.setPadding(pad, pad, pad, pad);
        col.setBackgroundColor(0x00000000);   // 透明，露出玻璃底
        addView(col, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        iconView = new TextView(ctx);
        iconView.setTextSize(30f);
        col.addView(iconView);

        titleView = new TextView(ctx);
        titleView.setTextSize(19f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(skin.text());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = skin.dp(14);
        col.addView(titleView, tlp);

        subView = new TextView(ctx);
        subView.setTextSize(12f);
        subView.setTextColor(skin.textSub());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = skin.dp(5);
        col.addView(subView, slp);

        valueView = new TextView(ctx);
        valueView.setTextSize(26f);
        valueView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        valueView.setTextColor(skin.accent());
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = skin.dp(18);
        col.addView(valueView, vlp);
    }

    void bind(String icon, String title, String sub, String value, final Runnable onTap) {
        iconView.setText(icon);
        titleView.setText(title);
        subView.setText(sub);
        valueView.setText(value);
        glass.setTapListener(new GlassCard.TapListener() {
            @Override public void onTap() { onTap.run(); }
        });
    }

    void setValue(String v) { valueView.setText(v); }

    /** 判定为横滑后，MOVE 事件转给它（见 CardStrip 注释）。 */
    void setDispatchSink(View v) { glass.setDispatchSink(v); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return glass.dispatchTouchEvent(e);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return false;
    }
}
