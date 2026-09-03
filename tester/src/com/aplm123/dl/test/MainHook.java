package com.aplm123.dl.test;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.util.HashSet;
import java.util.Set;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** 8 个宿主自动脱敏采集：生命周期 / UI 树 / 事件 / 弹层 / 模型字段。只读不改宿主。 */
public final class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "aplm-dl-test";
    private static final String[] HOSTS = {
        "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite", "com.ss.android.ugc.aweme.mobile",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.smile.gifmaker", "com.kuaishou.nebula", "com.kwai.thanos"
    };
    private static final String[] BYTE_MODELS = {
        "com.ss.android.ugc.aweme.feed.model.Aweme",
        "com.ss.ugc.aweme.Aweme",
        "com.ss.android.ugc.aweme.feed.model.Video",
        "com.ss.android.ugc.aweme.feed.model.VideoUrlModel",
        "com.ss.android.ugc.aweme.base.model.UrlModel",
        "com.ss.android.ugc.aweme.music.model.Music",
        "com.ss.android.ugc.aweme.profile.model.User",
        "com.ss.android.ugc.aweme.comment.model.Comment",
        "com.ss.android.ugc.aweme.feed.model.ImageUrlStruct"
    };
    private static final String[] KS_MODELS = {
        "com.yxcorp.gifshow.entity.QPhoto", "com.yxcorp.gifshow.entity.QUser",
        "com.kuaishou.android.model.feed.VideoFeed", "com.kuaishou.android.model.feed.ImageFeed",
        "com.kuaishou.android.model.mix.VideoMeta", "com.kuaishou.android.model.mix.CommonMeta"
    };
    private static final Set<String> OBSERVED = new HashSet<>();
    private static boolean modelsHooked;

    @Override public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpp) {
        if (!host(lpp.packageName) || !lpp.packageName.equals(lpp.processName)) return;
        try {
            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    ReporterContext.set((Application) p.thisObject);
                    Reporter.send(null, "attach", "{\"host\":" + Json.q(lpp.packageName) + "}", 0);
                    hookModels(lpp);
                }
            });
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    Activity a = (Activity) p.thisObject;
                    ReporterContext.set(a.getApplicationContext());
                    hookModels(lpp);
                    reportLifecycle(a, lpp.packageName);
                    observeUi(a);
                }
            });
            XposedHelpers.findAndHookMethod(View.class, "performClick", new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) { Reporter.send(null, "events", event("click", (View) p.thisObject), 0); }
            });
            XposedHelpers.findAndHookMethod(View.class, "performLongClick", new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) { Reporter.send(null, "events", event("long_click", (View) p.thisObject), 0); }
            });
            XposedHelpers.findAndHookMethod(Dialog.class, "show", new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    final Dialog d = (Dialog) p.thisObject;
                    final View root = d.getWindow() == null ? null : d.getWindow().getDecorView();
                    if (root == null) return;
                    root.postDelayed(new Runnable() { public void run() {
                        Reporter.send(null, "dialog", "{\"class\":" + Json.q(d.getClass().getName()) + ",\"tree\":" + Tree.dump(root) + "}", 0);
                    } }, 550);
                }
            });
            XC_MethodHook popup = new XC_MethodHook() {
                protected void afterHookedMethod(MethodHookParam p) {
                    final PopupWindow w = (PopupWindow) p.thisObject;
                    final View cv = w.getContentView();
                    if (cv == null) return;
                    cv.postDelayed(new Runnable() { public void run() {
                        Reporter.send(null, "popup", "{\"class\":" + Json.q(w.getClass().getName()) + ",\"tree\":" + Tree.dump(cv) + "}", 0);
                    } }, 450);
                }
            };
            XposedBridge.hookAllMethods(PopupWindow.class, "showAtLocation", popup);
            XposedBridge.hookAllMethods(PopupWindow.class, "showAsDropDown", popup);
            XposedBridge.log(TAG + ": attached " + lpp.packageName);
        } catch (Throwable t) { XposedBridge.log(TAG + ": attach failed " + t); }
    }

    private static synchronized void hookModels(final XC_LoadPackage.LoadPackageParam lpp) {
        if (modelsHooked) return;
        modelsHooked = true;
        String p = lpp.packageName;
        String[] names = (p.contains("gifmaker") || p.contains("kuaishou") || p.contains("kwai")) ? KS_MODELS : BYTE_MODELS;
        int hooked = 0, missing = 0;
        for (final String name : names) {
            try {
                Class<?> c = XposedHelpers.findClassIfExists(name, lpp.classLoader);
                if (c == null) { missing++; Reporter.send(null, "errors", "{\"stage\":\"model_missing\",\"class\":" + Json.q(name) + "}", 0); continue; }
                for (Constructor<?> ctor : c.getDeclaredConstructors()) {
                    XposedBridge.hookMethod(ctor, new XC_MethodHook() {
                        protected void afterHookedMethod(MethodHookParam mp) { Models.report(ReporterContext.get(), mp.thisObject, name); }
                    });
                    hooked++;
                }
            } catch (Throwable t) {
                Reporter.send(null, "errors", "{\"stage\":\"model_hook\",\"class\":" + Json.q(name) + ",\"error\":" + Json.q(t.getClass().getName()) + "}", 0);
            }
        }
        Reporter.send(null, "hooks", "{\"host\":" + Json.q(p) + ",\"ctors\":" + hooked + ",\"missing\":" + missing + "}", 0);
    }

    private static void observeUi(final Activity a) {
        final View root = a.getWindow() == null ? null : a.getWindow().getDecorView();
        if (root == null) return;
        String key = a.getClass().getName() + "@" + System.identityHashCode(a);
        synchronized (OBSERVED) { if (!OBSERVED.add(key)) { dump(root); return; } }
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            public void onGlobalLayout() { root.postDelayed(new Runnable() { public void run() { dump(root); } }, 300); }
        });
        root.postDelayed(new Runnable() { public void run() { dump(root); } }, 700);
    }

    private static void dump(View root) {
        try { Reporter.send(null, "ui", Tree.dump(root), 700); } catch (Throwable ignored) {}
    }

    private static void reportLifecycle(Activity a, String pkg) {
        String v = "";
        try { PackageInfo x = a.getPackageManager().getPackageInfo(pkg, 0); v = x.versionName + "/" + x.versionCode; } catch (Throwable ignored) {}
        Reporter.send(null, "lifecycle", "{\"event\":\"resume\",\"activity\":" + Json.q(a.getClass().getName()) + ",\"version\":" + Json.q(v) + "}", 0);
    }

    private static boolean host(String p) { for (String x : HOSTS) if (x.equals(p)) return true; return false; }

    private static String event(String type, View v) {
        String id = "";
        try { int i = v.getId(); if (i != View.NO_ID) id = v.getResources().getResourceName(i); } catch (Throwable ignored) {}
        String text = v instanceof TextView ? String.valueOf(((TextView) v).getText()) : "";
        return "{\"type\":" + Json.q(type) + ",\"class\":" + Json.q(v.getClass().getName())
             + ",\"id\":" + Json.q(id)
             + ",\"label\":" + Json.q(Safe.text(Tree.label(text, v.getContentDescription() == null ? "" : v.getContentDescription().toString()))) + "}";
    }
}
