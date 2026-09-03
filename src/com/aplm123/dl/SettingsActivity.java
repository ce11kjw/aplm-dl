package com.aplm123.dl;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); setContentView(build()); }
    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff0d1622);
        root.setPadding(dp(20),dp(28),dp(20),dp(20));

        TextView title = text("aplm-dl", 30, Color.WHITE, true);
        TextView sub   = text("功能状态总览", 14, 0xff9fb0c4, false);
        root.addView(title); root.addView(sub);
        root.addView(text("选择一个功能，查看它在 8 个宿主平台上的适配状态。", 14, 0xffb8c7d6, false));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(18);
        grid.setLayoutParams(gp);
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
            grid.addView(card(f));
        }
        root.addView(grid);

        root.addView(text("状态说明", 18, Color.WHITE, true));
        root.addView(text("✓ 可用   ⚠ 适配中   ? 未检测   × 未适配", 13, 0xff9fb0c4, false));
        root.addView(text("本页只读，不提供基础配置和下载操作。", 13, 0xff6f8298, false));

        ScrollView s = new ScrollView(this);
        s.addView(root);
        return s;
    }
    private View card(final FeatureRegistry.Feature f) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = GridLayout.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
        lp.rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutParams(lp);
        c.setPadding(dp(16), dp(16), dp(16), dp(14));
        c.setBackground(round(0xff1a2a3a, 18));
        c.setElevation(dp(8));
        c.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(SettingsActivity.this, com.aplm123.dl.ui.FeatureDetailActivity.class);
                i.putExtra("id", f.id);
                startActivity(i);
            }
        });
        TextView name = text(f.name, 21, Color.WHITE, true);
        TextView group = text(f.group, 12, 0xff8fa5b8, false);
        TextView summary = text(f.summary, 13, 0xffe5edf5, false);
        summary.setMaxLines(2);
        TextView tail = text("点击查看 8 平台状态 ›", 12, 0xffb8c7d6, false);
        tail.setPadding(0, dp(8), 0, 0);
        c.addView(name); c.addView(group);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(6);
        c.addView(summary, sl);
        c.addView(tail);
        return c;
    }
    private TextView text(String s,float z,int c,boolean b){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);t.setTypeface(Typeface.DEFAULT,b?Typeface.BOLD:Typeface.NORMAL);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(0,dp(4),0,dp(4));return t;}
    private GradientDrawable round(int color,float radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
}
