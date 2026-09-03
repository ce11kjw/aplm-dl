package com.aplm123.dl.test;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

public final class MainActivity extends Activity {
    private TextView summary;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); setContentView(build()); refresh(); }
    private View build() {
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(20),dp(30),dp(20),dp(20)); root.setBackgroundColor(0xff101923);
        TextView title=text("aplm-dl 测试版",26,Color.WHITE,true); root.addView(title);
        root.addView(text("只采集宿主 UI、事件和适配状态；不采集 Cookie、Token、私信和完整媒体地址。",13,0xffa9bacb,false));
        summary=text("正在读取报告…",16,0xff45d6a8,false); summary.setPadding(0,dp(20),0,dp(20)); root.addView(summary);
        Button refresh=new Button(this); refresh.setText("刷新报告"); refresh.setAllCaps(false); refresh.setOnClickListener(new View.OnClickListener(){public void onClick(View v){refresh();}}); root.addView(refresh);
        Button share=new Button(this); share.setText("复制报告摘要"); share.setAllCaps(false); share.setOnClickListener(new View.OnClickListener(){public void onClick(View v){copy();}}); root.addView(share);
        Button clear=new Button(this); clear.setText("清空本地报告"); clear.setAllCaps(false); clear.setOnClickListener(new View.OnClickListener(){public void onClick(View v){clearReports();}}); root.addView(clear);
        root.addView(text("操作顺序：启用测试版作用域 → 重启目标 App → 依次操作页面 → 回到这里查看报告。",13,0xff8194a8,false));
        ScrollView s=new ScrollView(this); s.addView(root); return s;
    }
    private void refresh(){ File d=new File(getFilesDir(),"reports"); File[] fs=d.listFiles(); int files=0, lines=0; if(fs!=null)for(File f:fs){if(f.isFile()){files++;lines+=countLines(f);}} summary.setText("报告文件："+files+"\n采集记录："+lines+"\n目录："+d.getAbsolutePath()); }
    private void copy(){ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("aplm-dl-test",summary.getText()));}
    private void clearReports(){File d=new File(getFilesDir(),"reports");File[] fs=d.listFiles();if(fs!=null)for(File f:fs)f.delete();refresh();}
    private int countLines(File f){try{java.io.BufferedReader r=new java.io.BufferedReader(new java.io.FileReader(f));int n=0;while(r.readLine()!=null)n++;r.close();return n;}catch(Exception e){return 0;}}
    private TextView text(String s,float z,int c,boolean b){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);t.setTypeface(Typeface.DEFAULT,b?Typeface.BOLD:Typeface.NORMAL);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(0,dp(5),0,dp(5));return t;}
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
}
