package com.aplm123.dl.ui.dyyds;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.ui.FeatureDetailActivity;

/**
 * 1:1 对应 Dyyds MainActivity 的自绘主页结构：
 *   根 FrameLayout
 *   ├─ 标题 TextView
 *   ├─ 总开关 Switch
 *   ├─ 功能列表（每个 item 一张 FeatureCard，组用 LinearLayout 隔开）
 *   └─ 底部版本 TextView
 *
 * 字段命名 1:1 对应 Dyyds：
 *   标题 / 总开关 / 卡片项列表 / 卡片点击回调 / 已注册集合。
 *
 * 视觉配色与文案为 aplm-dl 自己（深蓝灰底 + 白文 + 青绿点缀）。
 */
public class MainActivity extends Activity {
    private Switch masterSwitch;
    private LinearLayout cardContainer;
    private TextView statusText;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff0c1420);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(34), dp(18), dp(20));

        // 标题
        TextView title = new TextView(this);
        title.setText("aplm-dl");
        title.setTextSize(30);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText("抖音 / TikTok 功能状态");
        sub.setTextSize(13);
        sub.setTextColor(0xff9fb0c4);
        col.addView(sub);

        // 总开关
        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.setPadding(0, dp(16), 0, dp(6));

        TextView switchLabel = new TextView(this);
        switchLabel.setText("模块总开关");
        switchLabel.setTextSize(15);
        switchLabel.setTextColor(0xffe5edf5);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(0, -2, 1f);
        switchRow.addView(switchLabel, labelLp);

        masterSwitch = new Switch(this);
        masterSwitch.setChecked(true);
        masterSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                MainApp.REGISTRY.clear();
                if (checked) {
                    for (FeatureRegistry.Feature f : FeatureRegistry.ALL) MainApp.REGISTRY.add(f.id);
                }
                refreshStatus();
                toast(checked ? "已开启 " + MainApp.REGISTRY.size() + " 项" : "已关闭全部功能");
            }
        });
        switchRow.addView(masterSwitch);
        col.addView(switchRow);

        // 状态指示
        statusText = new TextView(this);
        statusText.setTextSize(12);
        statusText.setTextColor(0xffb8c7d6);
        statusText.setPadding(0, dp(4), 0, dp(12));
        col.addView(statusText);

        // 卡片容器
        cardContainer = new LinearLayout(this);
        cardContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(cardContainer);

        // 版本
        TextView ver = new TextView(this);
        ver.setText("aplm-dl 0.6.0  ·  1:1 dyyds");
        ver.setTextSize(11);
        ver.setTextColor(0xff6f8298);
        ver.setPadding(0, dp(20), 0, 0);
        col.addView(ver);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        root.addView(scroll);
        return root;
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderCards();
        refreshStatus();
    }

    /** 渲染卡片列表：按功能分组（与 Dyyds 一致：每个功能项一张卡）。 */
    private void renderCards() {
        cardContainer.removeAllViews();
        String lastGroup = null;
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
            if (!f.group.equals(lastGroup)) {
                TextView header = new TextView(this);
                header.setText(f.group);
                header.setTextSize(13);
                header.setTextColor(0xff9fb0c4);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(14);
                lp.bottomMargin = dp(6);
                cardContainer.addView(header, lp);
                lastGroup = f.group;
            }

            FeatureCard card = new FeatureCard(f.id, f.name, f.group, new View.OnClickListener() {
                public void onClick(View v) { new CardCallback(f.id).onClick(MainActivity.this); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            cardContainer.addView(card.render(this), lp);
        }
    }

    private void refreshStatus() {
        int installed = PlatformRegistry.installedHosts(this).size();
        int total = Hosts.all().length;
        int enabled = MainApp.REGISTRY.size();
        statusText.setText(
            "已安装宿主 " + installed + "/" + total +
            "  ·  已注册功能 " + enabled + "/" + FeatureRegistry.ALL.size());
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, "aplm下载: " + s, android.widget.Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }
}
