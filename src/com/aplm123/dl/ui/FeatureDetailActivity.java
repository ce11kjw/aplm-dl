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

public final class FeatureDetailActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }
    private View build() {
        String id = getIntent().getStringExtra("id");
        Feature f = FeatureRegistry.byId(id);
        LinearLayout root = column();
        root.setBackgroundColor(0xff0d1622);
        root.setPadding(dp(20),dp(28),dp(20),dp(20));
        root.addView(text(f == null ? "功能" : f.name, 26, Color.WHITE, true));
        root.addView(text(f == null ? "" : f.group, 14, 0xff9fb0c4, false));
        root.addView(text(f == null ? "" : f.summary, 14, 0xffe5edf5, false));

        for (String pkg : FeatureRegistry.installedHosts(this)) {
            String state = inferState(pkg, f);
            int color = stateColor(state);
            root.addView(row(pkg, state, color));
        }
        root.addView(text("提示：状态由测试版采集报告计算，正式功能由正式版 Hook 提供。", 12, 0xff6f8298, false));

        ScrollView s = new ScrollView(this);
        s.addView(root);
        return s;
    }
    private View row(String pkg, String state, int color) {
        LinearLayout r = column();
        r.setBackgroundColor(0xff18283a);
        r.setPadding(dp(14),dp(11),dp(14),dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        r.setLayoutParams(lp);
        r.addView(text(pkg, 15, 0xffe5edf5, false));
        r.addView(text(state, 13, color, true));
        return r;
    }
    private String inferState(String pkg, Feature f) {
        if (f == null) return "? 未检测";
        if (f.id.equals("host_ingest") || f.id.equals("module_status")) {
            if (pkg.startsWith("com.ss.android.ugc.aweme") && !pkg.endsWith(".mobile")) return "● 已接入适配器";
            if (pkg.equals("com.ss.android.ugc.aweme.mobile")) return "⚠ 字段命名与国内版不一致";
            if (pkg.startsWith("com.zhiliaoapp.")) return "× TikTok 待适配";
            if (pkg.startsWith("com.smile.") || pkg.startsWith("com.kuaishou.") || pkg.startsWith("com.kwai.")) return "× 快手待适配";
        }
        if (pkg.startsWith("com.ss.android.ugc.aweme")) return "? 未检测 (等待测试版报告)";
        if (pkg.startsWith("com.zhiliaoapp.")) return "× TikTok 待适配";
        if (pkg.startsWith("com.smile.") || pkg.startsWith("com.kuaishou.") || pkg.startsWith("com.kwai.")) return "× 快手待适配";
        return "? 未检测";
    }
    private int stateColor(String s) {
        if (s.startsWith("●")) return 0xff45d6a8;
        if (s.startsWith("✓")) return 0xff45d6a8;
        if (s.startsWith("⚠")) return 0xffffb454;
        if (s.startsWith("?")) return 0xffffb454;
        if (s.startsWith("×")) return 0xff8998aa;
        return 0xffe5edf5;
    }
    private LinearLayout column(){ LinearLayout x=new LinearLayout(this); x.setOrientation(LinearLayout.VERTICAL); return x; }
    private TextView text(String s,float z,int c,boolean b){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);t.setTypeface(Typeface.DEFAULT,b?Typeface.BOLD:Typeface.NORMAL);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(0,dp(4),0,dp(4));return t;}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
}
