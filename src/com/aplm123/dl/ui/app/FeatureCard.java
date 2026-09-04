package com.aplm123.dl.ui.dyyds;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.aplm123.dl.FeatureRegistry;

/** 1:1 对应 Dyyds 卡片项（功能块）—— 自绘 LinearLayout + 双 TextView。 */
public final class FeatureCard {
    public final String id;
    public final String title;
    public final String group;
    public final View.OnClickListener onClick;

    public FeatureCard(String id, String title, String group, View.OnClickListener onClick) {
        this.id = id; this.title = title; this.group = group; this.onClick = onClick;
    }

    public View render(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(0xff18283a);
        card.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        card.setClickable(true);
        if (onClick != null) card.setOnClickListener(onClick);

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextSize(16);
        titleView.setTextColor(0xffffffff);
        card.addView(titleView);

        TextView groupView = new TextView(ctx);
        groupView.setText(group);
        groupView.setTextSize(11);
        groupView.setTextColor(0xff8fa5b8);
        groupView.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(groupView);

        TextView summaryView = new TextView(ctx);
        FeatureRegistry.Feature f = FeatureRegistry.byId(id);
        summaryView.setText(f != null ? f.summary : "");
        summaryView.setTextSize(12);
        summaryView.setTextColor(0xffe5edf5);
        card.addView(summaryView);

        return card;
    }

    private static int dp(Context ctx, float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + .5f);
    }
}
