package com.aplm123.dl.test;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

final class Tree {
    private Tree() {}
    static String dump(View root){StringBuilder b=new StringBuilder(24000);b.append("{\"root\":");node(root,b,0);return b.append('}').toString();}
    private static void node(View v,StringBuilder b,int depth){
        if(depth>18){b.append("null");return;} b.append('{');
        String id="";try{int i=v.getId();if(i!=View.NO_ID)id=v.getResources().getResourceName(i);}catch(Throwable ignored){}
        String t=v instanceof TextView?((TextView)v).getText().toString():"";String cd=v.getContentDescription()==null?"":v.getContentDescription().toString();Rect r=new Rect();v.getGlobalVisibleRect(r);
        b.append("\"class\":").append(Json.q(v.getClass().getName())).append(",\"id\":").append(Json.q(id)).append(",\"label\":").append(Json.q(Safe.text(Tree.label(t,cd)))).append(",\"bounds\":\"").append(r.left).append(',').append(r.top).append(',').append(r.right).append(',').append(r.bottom).append("\",\"clickable\":").append(v.isClickable()).append(",\"longClickable\":").append(v.isLongClickable()).append(",\"enabled\":").append(v.isEnabled()).append(",\"visible\":").append(v.getVisibility()==View.VISIBLE);
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;b.append(",\"children\":[");for(int i=0;i<g.getChildCount();i++){if(i>0)b.append(',');node(g.getChildAt(i),b,depth+1);}b.append(']');}b.append('}');
    }
    static String label(String text,String desc){String s=(desc==null?"":desc);if(s.length()==0)s=text==null?"":text;return s.length()>80?s.substring(0,80):s;}
}
