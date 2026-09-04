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
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.ui.FeatureDetailActivity;
import java.util.List;

/** 功能卡片首页。点卡片看该功能在各宿主上的状态。 */
public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff0d1622);
        root.setPadding(dp(18), dp(28), dp(18), dp(20));

        root.addView(text("aplm-dl", 30, Color.WHITE, true));
        root.addView(text("抖音 · TikTok 功能状态", 14, 0xff9fb0c4, false));

        List<Hosts.Profile> installed = PlatformRegistry.installedHosts(this);
        root.addView(text("已安装宿主 " + installed.size() + " / " + Hosts.all().length,
                13, 0xffb8c7d6, false));
        for (Hosts.Profile p : installed) {
            String ver = PlatformRegistry.version(this, p.pkg);
            root.addView(text("· " + p.name + (ver == null ? "" : "  " + ver), 12, 0xff8fa5b8, false));
        }

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(16);
        grid.setLayoutParams(gp);
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) grid.addView(card(f));
        root.addView(grid);

        root.addView(text("状态口径", 17, Color.WHITE, true));
        root.addView(text("✓ 真机验证通过    ⚠ 部分确认    ? 未验证    × 未做", 12, 0xff9fb0c4, false));
        root.addView(text("本页只读；下载与插眼操作在宿主内的面板里。", 12, 0xff6f8298, false));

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
        c.setPadding(dp(14), dp(14), dp(14), dp(12));
        c.setBackground(round(0xff1a2a3a, 16));
        c.setElevation(dp(6));
        c.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(SettingsActivity.this, FeatureDetailActivity.class);
                i.putExtra("id", f.id);
                startActivity(i);
            }
        });
        c.addView(text(f.name, 19, Color.WHITE, true));
        c.addView(text(f.group, 11, 0xff8fa5b8, false));
        TextView sum = text(f.summary, 12, 0xffe5edf5, false);
        sum.setMaxLines(3);
        c.addView(sum);
        c.addView(text("各宿主状态 ›", 11, 0xffb8c7d6, false));
        return c;
    }

    private TextView text(String s, float size, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(c);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }
}
