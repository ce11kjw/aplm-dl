package com.aplm123.dl.ui.dyyds;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.aplm123.dl.FeatureRegistry;

/**
 * 1:1 仿 Dyyds MainActivity 自绘主页结构。
 *  根布局：LinearLayout (vertical)
 *  ├─ 标题 TextView
 *  ├─ 副标题 TextView
 *  ├─ 功能列表（按 group 分组）
 *  └─ 底部版本 TextView
 * 视觉：aplm-dl 风格（深蓝灰底 + 白文 + 青绿点缀）。
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff0c1420);
        root.setPadding(dp(18), dp(34), dp(18), dp(20));

        TextView title = new TextView(this);
        title.setText("aplm-dl");
        title.setTextSize(30);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("抖音 / TikTok 功能状态");
        sub.setTextSize(13);
        sub.setTextColor(0xff9fb0c4);
        root.addView(sub);

        String lastGroup = null;
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
            if (!f.group.equals(lastGroup)) {
                TextView header = new TextView(this);
                header.setText(f.group);
                header.setTextSize(13);
                header.setTextColor(0xff9fb0c4);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(14);
                lp.bottomMargin = dp(6);
                root.addView(header, lp);
                lastGroup = f.group;
            }

            final String fid = f.id;
            FeatureCard card = new FeatureCard(f.id, f.name, f.group, f.summary,
                new View.OnClickListener() {
                    public void onClick(View v) { new CardCallback(fid).onClick(MainActivity.this); }
                });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            root.addView(card.render(this), lp);
        }

        TextView ver = new TextView(this);
        ver.setText("aplm-dl 0.6.1-dyyds  ·  1:1 仿 Dyyds");
        ver.setTextSize(11);
        ver.setTextColor(0xff6f8298);
        ver.setGravity(Gravity.CENTER_VERTICAL);
        ver.setPadding(0, dp(20), 0, 0);
        root.addView(ver);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        return scroll;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }
}
