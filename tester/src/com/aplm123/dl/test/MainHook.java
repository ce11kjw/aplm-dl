package com.aplm123.dl.test;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.PopupWindow;

import java.lang.reflect.Constructor;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 采集抖音 / TikTok 里做适配用得到的全部数据。
 *
 * 上一版只在 Activity.onResume 后扫一次 decorView，拿到的是稳定态；
 * 长按面板、三点菜单这些都是 Dialog / PopupWindow / 动态 addView，
 * 弹出瞬间没被记录，所以拿不到它们的内部结构。
 *
 * 这版把"面板出现"的三种形态全部 hook，并且事件类不做节流。
 */
public final class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = Dump.TAG;

    private static final String[] HOSTS = {
        "com.ss.android.ugc.aweme",
        "com.ss.android.ugc.aweme.lite",
        "com.ss.android.ugc.aweme.mobile",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
    };

    /** 字节系模型类，两族共用。构造函数被调用即 dump 一次结构。 */
    private static final String[] MODELS = {
        "com.ss.android.ugc.aweme.feed.model.Aweme",
        "com.ss.android.ugc.aweme.feed.model.Video",
        "com.ss.android.ugc.aweme.music.model.Music",
        "com.ss.android.ugc.aweme.profile.model.User",
        "com.ss.android.ugc.aweme.comment.model.Comment",
        "com.ss.android.ugc.aweme.comment.model.CommentImageStruct",
        "com.ss.android.ugc.aweme.base.model.UrlModel",
        "com.ss.ugc.aweme.ImageUrlStruct",
    };

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpp) {
        if (!host(lpp.packageName)) return;
        // 只在主进程干活：宿主的 :minigame0 等子进程没有作品数据
        if (!lpp.packageName.equals(lpp.processName)) return;

        XposedBridge.log(TAG + ": attaching to " + lpp.packageName);
        hookLifecycle(lpp.packageName);
        hookPanels();
        hookGestures();
        hookModels(lpp);
        XposedBridge.log(TAG + ": attached " + lpp.packageName);
    }

    private static boolean host(String p) {
        for (String h : HOSTS) if (h.equals(p)) return true;
        return false;
    }

    /** Activity 生命周期 + 窗口焦点。焦点变化常伴随面板弹出。 */
    private static void hookLifecycle(final String pkg) {
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Activity a = (Activity) p.thisObject;
                Dump.write("lifecycle", "{\"ev\":\"resume\",\"act\":"
                        + Json.q(a.getClass().getName())
                        + ",\"ver\":" + Json.q(version(a, pkg)) + "}");
                dumpWindow(a.getWindow(), "resume:" + simple(a.getClass().getName()));
            }
        });

        XposedHelpers.findAndHookMethod(Activity.class, "onWindowFocusChanged",
                boolean.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(p.args[0])) return;
                Activity a = (Activity) p.thisObject;
                dumpWindow(a.getWindow(), "focus:" + simple(a.getClass().getName()));
            }
        });
    }

    /**
     * 面板出现的三种形态。长按面板在抖音上多是 BottomSheetDialog，
     * 部分菜单走 PopupWindow，还有直接 addView 到 DecorView 的。
     */
    private static void hookPanels() {
        XposedHelpers.findAndHookMethod(Dialog.class, "show", new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                final Dialog d = (Dialog) p.thisObject;
                Dump.write("panel", "{\"ev\":\"dialog.show\",\"cls\":"
                        + Json.q(d.getClass().getName()) + "}");
                // 延迟等内容 inflate 完；show() 返回时子 View 往往还没挂上
                post(new Runnable() { public void run() {
                    dumpWindow(d.getWindow(), "dialog:" + simple(d.getClass().getName()));
                }}, 350);
            }
        });

        XC_MethodHook popup = new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                final PopupWindow w = (PopupWindow) p.thisObject;
                Dump.write("panel", "{\"ev\":\"popup.show\",\"cls\":"
                        + Json.q(w.getClass().getName()) + "}");
                post(new Runnable() { public void run() {
                    View v = w.getContentView();
                    if (v != null) Dump.write("ui",
                            Tree.dump(v, "popup:" + simple(w.getClass().getName())), true);
                }}, 350);
            }
        };
        try {
            XposedHelpers.findAndHookMethod(PopupWindow.class, "showAtLocation",
                    View.class, int.class, int.class, int.class, popup);
        } catch (Throwable t) { XposedBridge.log(TAG + ": showAtLocation hook: " + t); }
        try {
            XposedHelpers.findAndHookMethod(PopupWindow.class, "showAsDropDown",
                    View.class, int.class, int.class, int.class, popup);
        } catch (Throwable t) { XposedBridge.log(TAG + ": showAsDropDown hook: " + t); }

        // 直接 addView 到根容器的面板。只记宿主自己的类，否则噪音爆炸。
        XposedHelpers.findAndHookMethod(ViewGroup.class, "addView",
                View.class, int.class, ViewGroup.LayoutParams.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View child = (View) p.args[0];
                if (child == null) return;
                String cn = child.getClass().getName();
                if (!cn.startsWith("com.ss.") && !cn.startsWith("com.zhiliaoapp.")) return;
                if (!looksLikePanel(cn)) return;
                ViewGroup parent = (ViewGroup) p.thisObject;
                Dump.write("panel", "{\"ev\":\"addView\",\"child\":" + Json.q(cn)
                        + ",\"parent\":" + Json.q(parent.getClass().getName())
                        + ",\"parentId\":" + Json.q(Tree.idOf(parent)) + "}");
            }
        });
    }

    /** 类名里带这些词的才当作面板，避免把每个 item 都记一遍。 */
    private static boolean looksLikePanel(String cn) {
        String n = cn.toLowerCase();
        return n.contains("sheet") || n.contains("dialog") || n.contains("panel")
            || n.contains("popup") || n.contains("menu") || n.contains("longpress");
    }

    /** 点击与长按。事件类不去重，否则会漏掉连续同类操作。 */
    private static void hookGestures() {
        XposedHelpers.findAndHookMethod(View.class, "performClick", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                gesture("click", (View) p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "performLongClick", new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                final View v = (View) p.thisObject;
                gesture("longclick", v);
                // 长按后面板会弹出，延迟 dump 整个窗口才能抓到它
                post(new Runnable() { public void run() {
                    dumpRoot(v, "afterLongPress:" + simple(v.getClass().getName()));
                }}, 450);
            }
        });
    }

    private static void gesture(String type, View v) {
        if (v == null) return;
        Dump.write("events", "{\"ev\":" + Json.q(type)
                + ",\"c\":" + Json.q(v.getClass().getName())
                + ",\"id\":" + Json.q(Tree.idOf(v))
                + ",\"txt\":" + Json.q(Safe.text(Tree.labelOf(v)))
                + ",\"parent\":" + Json.q(parentChain(v)) + "}");
    }

    /** 往上三层的类名，用来判断按钮该插到哪一层容器。 */
    private static String parentChain(View v) {
        StringBuilder s = new StringBuilder();
        android.view.ViewParent p = v.getParent();
        for (int i = 0; i < 3 && p instanceof View; i++) {
            View pv = (View) p;
            if (s.length() > 0) s.append(" < ");
            s.append(simple(pv.getClass().getName()));
            String id = Tree.idOf(pv);
            if (!id.isEmpty()) s.append('#').append(id);
            p = pv.getParent();
        }
        return s.toString();
    }

    /** 模型：hook 构造函数，实例一建好就 dump 字段结构和值形状。 */
    private static void hookModels(XC_LoadPackage.LoadPackageParam lpp) {
        int ok = 0;
        for (final String name : MODELS) {
            Class<?> c = XposedHelpers.findClassIfExists(name, lpp.classLoader);
            if (c == null) {
                Dump.write("errors", "{\"stage\":\"model\",\"cls\":" + Json.q(name)
                        + ",\"err\":\"not found\"}");
                continue;
            }
            for (Constructor<?> ctor : c.getDeclaredConstructors()) {
                try {
                    XposedBridge.hookMethod(ctor, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            Models.dump(p.thisObject, name);
                        }
                    });
                    ok++;
                } catch (Throwable ignored) {}
            }
        }
        Dump.write("hooks", "{\"host\":" + Json.q(lpp.packageName)
                + ",\"modelCtors\":" + ok + "}");
    }

    private static void dumpWindow(Window w, String why) {
        if (w == null) return;
        View decor = w.peekDecorView();
        if (decor == null) return;
        Dump.write("ui", Tree.dump(decor, why), true);
    }

    /** 从任意 View 找到它所在窗口的根，dump 整棵。 */
    private static void dumpRoot(View v, String why) {
        View root = v.getRootView();
        if (root != null) Dump.write("ui", Tree.dump(root, why), true);
    }

    private static void post(Runnable r, long delayMs) {
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(r, delayMs);
    }

    private static String version(Activity a, String pkg) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(pkg, 0);
            return pi.versionName + "/" + pi.versionCode;
        } catch (Throwable t) { return "?"; }
    }

    private static String simple(String cls) {
        int i = cls.lastIndexOf('.');
        return i < 0 ? cls : cls.substring(i + 1);
    }
}
