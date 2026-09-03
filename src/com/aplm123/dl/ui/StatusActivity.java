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
import com.aplm123.dl.PlatformRegistry;

/** 某个宿主平台的总功能状态，只读，不放配置开关。 */
public final class StatusActivity extends Activity {
    private static final String[] VIDEO = {"视频下载", "视频信息", "下载音乐", "长按功能", "去水印地址"};
    private static final String[] PHOTO = {"图片下载", "图片信息", "图集选择", "HEIC/HEIF转换", "Live Photo"};
    private static final String[] AUTHOR = {"主页插眼", "插眼列表", "批量下载作品", "主页背景图"};
    private static final String[] OTHER = {"评论区图片", "模块设置入口", "功能状态上报"};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String pkg = getIntent().getStringExtra("package");
        PlatformRegistry.Platform p = find(pkg);
        LinearLayout root = column(); root.setBackgroundColor(Color.rgb(12, 20, 32)); root.setPadding(dp(20),dp(30),dp(20),dp(20));
        root.addView(label(p == null ? "平台状态" : p.name, 28, Color.WHITE, true));
        root.addView(label(p == null ? "" : p.packageName, 12, 0xff9fb0c4, false));
        root.addView(label(p != null && p.implemented ? "● 已接入适配器" : "○ 适配器待开发", 15, p != null && p.implemented ? 0xff45d6a8 : 0xffffb454, true));
        root.addView(group("视频与播放", VIDEO, p != null && p.implemented));
        root.addView(group("图片与图集", PHOTO, p != null && p.implemented));
        root.addView(group("作者主页", AUTHOR, false));
        root.addView(group("评论与其他", OTHER, false));
        ScrollView s = new ScrollView(this); s.addView(root); setContentView(s);
    }
    private PlatformRegistry.Platform find(String pkg) { for (PlatformRegistry.Platform p:PlatformRegistry.all()) if(p.packageName.equals(pkg)) return p; return null; }
    private LinearLayout group(String title,String[] items,boolean supported){ LinearLayout g=column();g.setPadding(0,dp(22),0,0);g.addView(label(title,18,Color.WHITE,true));for(String x:items){LinearLayout r=row();r.setPadding(dp(14),dp(11),dp(14),dp(11));r.setBackgroundColor(0xff18283a);r.addView(label(x,15,0xffe5edf5,false),new LinearLayout.LayoutParams(0,dp(48),1));r.addView(label(supported?"未检测":"未适配",13,supported?0xffffb454:0xff8998aa,false));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(6);g.addView(r,lp);}return g; }
    private TextView label(String s,float size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    private LinearLayout column(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
    private LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.HORIZONTAL);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
}
