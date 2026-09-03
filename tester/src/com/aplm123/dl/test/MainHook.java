package com.aplm123.dl.test;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.util.HashSet;
import java.util.Set;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** 自动脱敏采集 3 个抖音、2 个 TikTok、3 个快手宿主。 */
public final class MainHook implements IXposedHookLoadPackage {
    private static final String TAG="aplm-dl-test";
    private static final String[] HOSTS={"com.ss.android.ugc.aweme","com.ss.android.ugc.aweme.lite","com.ss.android.ugc.aweme.mobile","com.zhiliaoapp.musically","com.ss.android.ugc.trill","com.smile.gifmaker","com.kuaishou.nebula","com.kwai.thanos"};
    private static final String[] BYTE_MODELS={"com.ss.android.ugc.aweme.feed.model.Aweme","com.ss.ugc.aweme.Aweme"};
    private static final String[] KS_MODELS={"com.yxcorp.gifshow.entity.QPhoto","com.yxcorp.gifshow.entity.QUser","com.kuaishou.android.model.feed.VideoFeed","com.kuaishou.android.model.feed.ImageFeed"};
    private static final Set<String> OBSERVED=new HashSet<>();

    @Override public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpp) {
        if(!host(lpp.packageName)||!lpp.packageName.equals(lpp.processName))return;
        try {
            hookModels(lpp);
            XposedHelpers.findAndHookMethod(Activity.class,"onResume",new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){Activity a=(Activity)p.thisObject;ReporterContext.set(a.getApplicationContext());reportLifecycle(a,lpp.packageName);observeUi(a);}
            });
            XposedHelpers.findAndHookMethod(View.class,"performClick",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){report("events",event("click",(View)p.thisObject));}});
            XposedHelpers.findAndHookMethod(View.class,"performLongClick",new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){report("events",event("long_click",(View)p.thisObject));}});
            XposedBridge.log(TAG+": attached "+lpp.packageName);
        } catch(Throwable t){XposedBridge.log(TAG+": attach failed "+t);}
    }

    private static void hookModels(final XC_LoadPackage.LoadPackageParam lpp){
        String[] names=lpp.packageName.contains("gifmaker")||lpp.packageName.contains("kuaishou")||lpp.packageName.contains("kwai")?KS_MODELS:BYTE_MODELS;
        int hooked=0;
        for(final String name:names){try{Class<?> c=XposedHelpers.findClassIfExists(name,lpp.classLoader);if(c==null)continue;for(Constructor<?> ctor:c.getDeclaredConstructors()){XposedBridge.hookMethod(ctor,new XC_MethodHook(){protected void afterHookedMethod(MethodHookParam p){Models.report(ReporterContext.get(),p.thisObject,name);}});hooked++;}}catch(Throwable t){report("errors","{\"stage\":\"model_hook\",\"class\":"+Json.q(name)+",\"error\":"+Json.q(t.getClass().getName())+"}");}}
        report("hooks","{\"host\":"+Json.q(lpp.packageName)+",\"modelConstructors\":"+hooked+"}");
    }

    private static void observeUi(final Activity a){
        final View root=a.getWindow()==null?null:a.getWindow().getDecorView();if(root==null)return;
        String key=a.getClass().getName()+"@"+System.identityHashCode(a);
        synchronized(OBSERVED){if(!OBSERVED.add(key))return;}
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener(){public void onGlobalLayout(){root.postDelayed(new Runnable(){public void run(){report("ui",Tree.dump(root));}},350);}});
        root.postDelayed(new Runnable(){public void run(){report("ui",Tree.dump(root));}},700);
    }

    private static void reportLifecycle(Activity a,String pkg){String v="";try{PackageInfo x=a.getPackageManager().getPackageInfo(pkg,0);v=x.versionName+"/"+x.versionCode;}catch(Throwable ignored){}report("lifecycle","{\"event\":\"resume\",\"activity\":"+Json.q(a.getClass().getName())+",\"version\":"+Json.q(v)+"}");}
    private static boolean host(String p){for(String x:HOSTS)if(x.equals(p))return true;return false;}
    private static String event(String type,View v){String id="";try{int i=v.getId();if(i!=View.NO_ID)id=v.getResources().getResourceName(i);}catch(Throwable ignored){}String text=v instanceof TextView?((TextView)v).getText().toString():"";return "{\"type\":"+Json.q(type)+",\"class\":"+Json.q(v.getClass().getName())+",\"id\":"+Json.q(id)+",\"label\":"+Json.q(Safe.text(Tree.label(text,v.getContentDescription()==null?"":v.getContentDescription().toString())))+"}";}
    private static void report(String kind,String payload){try{Reporter.send(null,kind,payload,kind.equals("ui")?1200:0);}catch(Throwable ignored){}}
}
