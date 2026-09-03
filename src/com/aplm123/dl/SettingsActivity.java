package com.aplm123.dl;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.aplm123.dl.ui.StatusActivity;

/** aplm-dl 状态总览：宿主卡片 → 该宿主功能状态。 */
public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); setContentView(page()); }
    private View page(){
        LinearLayout root=col();root.setPadding(dp(18),dp(28),dp(18),dp(22));root.setBackgroundColor(0xff0c1420);
        root.addView(txt("aplm-dl",28,Color.WHITE,true));root.addView(txt("宿主状态",14,0xff9fb0c4,false));
        root.addView(txt("选择一个抖音 / TikTok / 快手宿主，查看总功能状态",14,0xff9fb0c4,false));
        HorizontalScrollView hs=new HorizontalScrollView(this);LinearLayout cards=new LinearLayout(this);cards.setOrientation(LinearLayout.HORIZONTAL);cards.setPadding(dp(4),dp(24),dp(4),dp(20));
        for(final PlatformRegistry.Platform p:PlatformRegistry.all()){LinearLayout card=card(p);cards.addView(card, new LinearLayout.LayoutParams(dp(245),dp(190)));}hs.addView(cards);root.addView(hs);
        root.addView(txt("状态说明",18,Color.WHITE,true));root.addView(txt("✓ 可用   ⚠ 适配不完整   ? 未检测   × 不可用",13,0xff9fb0c4,false));
        root.addView(txt("本页只查看状态，不提供基础配置和下载操作。",13,0xff6f8298,false));ScrollView s=new ScrollView(this);s.addView(root);return s;
    }
    private LinearLayout card(final PlatformRegistry.Platform p){LinearLayout c=col();c.setPadding(dp(16),dp(16),dp(16),dp(14));c.setBackground(round(p.implemented?0xff183c45:0xff202b3a,18));c.setElevation(dp(8));c.setOnClickListener(new View.OnClickListener(){public void onClick(View v){Intent i=new Intent(SettingsActivity.this,StatusActivity.class);i.putExtra("package",p.packageName);startActivity(i);}});c.addView(txt(p.name,21,Color.WHITE,true));c.addView(txt(p.group,12,0xff8fa5b8,false));c.addView(txt(PlatformRegistry.installed(this,p.packageName)?"● 已安装":"○ 未安装",14,PlatformRegistry.installed(this,p.packageName)?0xff45d6a8:0xff8998aa,true));c.addView(txt(p.implemented?"适配器已接入":"适配器待开发",14,p.implemented?0xffffb454:0xff8998aa,false));c.addView(txt("点击查看总功能状态  ›",13,0xffb8c7d6,false));return c;}
    private LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
    private TextView txt(String s,float z,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(color);t.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(0,dp(3),0,dp(3));return t;}
    private GradientDrawable round(int color,float radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
}
