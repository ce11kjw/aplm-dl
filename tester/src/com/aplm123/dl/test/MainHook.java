package com.aplm123.dl.test;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.TextView;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** 测试版：只采集适配所需结构，脱敏、不阻断、不修改宿主。 */
public final class MainHook implements IXposedHookLoadPackage {
    private static final String TAG="aplm-dl-test";
    private static final String[] HOSTS={"com.ss.android.ugc.aweme","com.ss.android.ugc.aweme.lite","com.ss.android.ugc.aweme.mobile","com.zhiliaoapp.musically","com.ss.android.ugc.trill","com.smile.gifmaker","com.kuaishou.nebula","com.kwai.thanos"};
    @Override public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpp) {
        if(!host(lpp.packageName)||!lpp.packageName.equals(lpp.processName))return;
        try {
            XposedHelpers.findAndHookMethod(Activity.class,"onResume",new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){Activity a=(Activity)p.thisObject;ReporterContext.set(a.getApplicationContext());String v="";try{PackageInfo x=a.getPackageManager().getPackageInfo(lpp.packageName,0);v=x.versionName+"/"+x.versionCode;}catch(Throwable ignored){}report("lifecycle", "{\"event\":\"resume\",\"activity\":"+Json.q(a.getClass().getName())+",\"version\":"+Json.q(v)+"}");dumpLater(a);}
            });
            XposedHelpers.findAndHookMethod(View.class,"performClick",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){View v=(View)p.thisObject;report("events",event("click",v));}});
            XposedHelpers.findAndHookMethod(View.class,"performLongClick",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){View v=(View)p.thisObject;report("events",event("long_click",v));}});
            XposedHelpers.findAndHookMethod("com.ss.android.ugc.aweme.feed.model.Aweme",lpp.classLoader,"toString",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){Models.report(ReporterContext.get(),p.thisObject,"Aweme");}});
            XposedBridge.log(TAG+": attached "+lpp.packageName);
        } catch(Throwable t){XposedBridge.log(TAG+": attach failed "+t);}
    }
    private static boolean host(String p){for(String x:HOSTS)if(x.equals(p))return true;return false;}
    private static void dumpLater(final Activity a){final View root=a.getWindow()==null?null:a.getWindow().getDecorView();if(root==null)return;root.postDelayed(new Runnable(){public void run(){report("ui",Tree.dump(root));}},900);}
    private static String event(String type,View v){String id="";try{int i=v.getId();if(i!=View.NO_ID)id=v.getResources().getResourceName(i);}catch(Throwable ignored){}String text=v instanceof TextView?((TextView)v).getText().toString():"";return "{\"type\":"+Json.q(type)+",\"class\":"+Json.q(v.getClass().getName())+",\"id\":"+Json.q(id)+",\"label\":"+Json.q(Safe.text(Tree.label(text,v.getContentDescription()==null?"":v.getContentDescription().toString())))+"}";}
    private static void report(String kind,String payload){try{Reporter.send(null,kind,payload,kind.equals("ui")?1500:0);}catch(Throwable ignored){}}
}
