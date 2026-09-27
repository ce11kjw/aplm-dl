package com.aplm123.dl.ui;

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
import com.aplm123.dl.FeatureRegistry.Feature;
import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.ui.app.AppSkin;

/** 一个功能在各宿主上的适配状态。状态口径见 FeatureRegistry.stateOf 的注释。 */
public final class FeatureDetailActivity extends Activity {

    // 色值全部走 AppSkin，跟独立 APP 的 Theme 同一套。
    // 这里原本是一批写死的深蓝（0xff0d1622 / 0xff45d6a8 …），
    // 换主题时这一页不会跟着变，看起来像另一个 App 的页面。
    private AppSkin skin;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        skin = new AppSkin(this);
        setContentView(build());
    }

    private View build() {
        Feature f = FeatureRegistry.byId(getIntent().getStringExtra("id"));
        LinearLayout root = col();
        root.setBackgroundColor(skin.bg());
        root.setPadding(dp(20), dp(28), dp(20), dp(20));
        root.addView(text(f == null ? "功能" : f.name, 26, skin.text(), true));
        if (f != null) {
            root.addView(text(f.group, 14, skin.textDim(), false));
            root.addView(text(f.summary, 14, skin.text(), false));
        }

        for (Hosts.Profile p : Hosts.all()) {
            boolean installed = PlatformRegistry.installed(this, p.pkg);
            String state = f == null ? FeatureRegistry.UNKNOWN : FeatureRegistry.stateOf(f, p, installed);
            root.addView(row(p, state, installed));
        }

        root.addView(text("状态来自代码内已验证记录，不代表实时探测结果。", 12, skin.textFaint(), false));
        ScrollView s = new ScrollView(this);
        s.addView(root);
        return s;
    }

    private View row(Hosts.Profile p, String state, boolean installed) {
        LinearLayout r = col();
        r.setBackgroundColor(skin.paper());
        r.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        r.setLayoutParams(lp);
        r.addView(text(p.name, 16, Color.WHITE, true));
        r.addView(text(p.pkg, 11, skin.textDim(), false));
        String ver = installed ? PlatformRegistry.version(this, p.pkg) : null;
        r.addView(text(installed ? ("已安装 " + (ver == null ? "" : ver)) : "未安装",
                12, installed ? skin.ok() : skin.textSub(), false));
        r.addView(text(state, 13, color(state), true));
        return r;
    }

    private int color(String s) {
        if (s.startsWith(FeatureRegistry.OK)) return skin.ok();
        if (s.startsWith(FeatureRegistry.PARTIAL)) return skin.warn();
        if (s.startsWith(FeatureRegistry.UNKNOWN)) return skin.textSub();
        return skin.textDim();
    }

    private LinearLayout col() {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(LinearLayout.VERTICAL);
        return x;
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

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + .5f); }
}
