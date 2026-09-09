package com.aplm123.dl.hooks;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * v1.42：只观测，不接线。
 *
 * 目的：把 TikTok **自己的**保存流程涉及的类与方法记进诊断报告。
 * 用户要求「选择照片」调用原生那个弹窗，而原生弹窗的入口、以及它
 * 确认后走的带水印保存路径，类名全部混淆且未实证 —— 按项目规矩
 * 不猜，先用一次真实操作换一份事实清单。
 *
 * 四个钩子都是**稀有事件**（入库、弹 Toast、显示对话框、起 Activity），
 * 不在热路径上，抓栈的开销可以接受。
 */
public final class SaveFlowProbe {

    private static final String TAG = "aplm-dl/saveflow";

    /**
     * 只记宿主自己的栈帧 —— 用**排除法**。
     *
     * ❌ v1.42/1.43 用的是放行名单（com.ss.android / com.tiktok / com.bytedance …），
     * 而 TikTok 的混淆类包名是单字母（真机日志里对话框类就叫 X.0HXm），
     * 全部不在放行名单内 → 4 条图片入库的栈都成了"(无宿主帧)"，探测白做。
     * 框架前缀是有限且稳定的，排除它们即可，剩下的都算宿主。
     */
    private static final String[] FRAMEWORK_PREFIXES = {
        "android.", "androidx.", "java.", "javax.", "jdk.", "sun.", "kotlin.", "kotlinx.",
        "art.", "libcore.", "dalvik.", "com.android.internal.", "com.google.android.",
        "com.android.okhttp", "okhttp3.", "okio.", "org.json.", "org.apache.",
        "retrofit2.", "com.aplm123.dl",
        // v1.45：这三类是 Xposed/LSPosed 自己的分发帧。上一版没排它们，
        // 于是每条记录的前 3 帧都是 XC_MethodHook#callAfterHookedMethod ←
        // r#intercept ← k#proceed，6 帧预算被机械帧吃掉一半，真正的宿主链被挤掉。
        "de.robv.", "org.lsposed.", "LSPHooker",
    };

    /** 钩子分发帧的方法名，按名字再兜一层（LSPosed 生成的类名是单字母，前缀排不住）。 */
    private static final String[] DISPATCH_METHODS = {
        "callBeforeHookedMethod", "callAfterHookedMethod", "intercept", "proceed",
        "getStackTrace", "stack", "beforeHookedMethod", "afterHookedMethod",
    };

    /** 与保存有关的提示词，命中才抓栈（Toast 每秒可能很多次）。 */
    private static final String[] SAVE_WORDS = {
        "保存", "已存", "相册", "Saved", "saved", "Save", "download", "Download", "下载",
    };

    /** 自绘提示里常见的结果词 —— TikTok 的提示不走 Toast.makeText，只 hook 系统 Toast 会全漏。 */
    private static final String[] NOTICE_WORDS = {
        "保存", "已存", "相册", "失败", "无法", "不支持", "禁止", "下载",
        "Saved", "saved", "Save", "Failed", "failed", "Unable", "not allowed", "Download",
    };

    private static final Set<String> MEDIA = new LinkedHashSet<>();
    private static final Set<String> TOASTS = new LinkedHashSet<>();
    private static final Set<String> DIALOGS = new LinkedHashSet<>();
    private static final Set<String> ACTIVITIES = new LinkedHashSet<>();
    private static final Set<String> TOAST_ALL = new LinkedHashSet<>();
    private static final Set<String> INTENTS = new LinkedHashSet<>();
    private static final Set<String> SCANS = new LinkedHashSet<>();
    private static final Set<String> WINDOWS = new LinkedHashSet<>();
    private static final Set<String> CPC = new LinkedHashSet<>();
    private static volatile boolean busy;
    private static final long START = System.currentTimeMillis();

    /** 最近创建的 Activity —— 自动落盘要用它拿 Context。 */
    private static java.lang.ref.WeakReference<Activity> lastAct;
    /** 自动落盘节流：一次保存会连着触发好几条记录，15 秒内只写一份。 */
    private static long lastDump;
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    private SaveFlowProbe() {}

    public static synchronized void install(XC_LoadPackage.LoadPackageParam lpp) {
        try {
            XposedHelpers.findAndHookMethod("android.content.ContentResolver",
                    lpp.classLoader, "insert", Uri.class, ContentValues.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Uri uri = (Uri) p.args[0];
                                if (uri == null || uri.getAuthority() == null) return;
                                if (!uri.getAuthority().contains("media")) return;
                                ContentValues v = (ContentValues) p.args[1];
                                String name = v == null ? "-" : String.valueOf(v.get(MediaStore.MediaColumns.DISPLAY_NAME));
                                String mime = v == null ? "-" : String.valueOf(v.get(MediaStore.MediaColumns.MIME_TYPE));
                                add(MEDIA, stamp() + " " + shortUri(uri) + " · " + name + " · " + mime + "\n      ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.insert", t); }

        try {
            XposedHelpers.findAndHookMethod(Toast.class, "makeText",
                    Context.class, CharSequence.class, int.class,
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                CharSequence cs = (CharSequence) p.args[1];
                                if (cs == null) return;
                                String t = cs.toString();
                                // 全部提示都记（只存文本，便宜）—— 上一版只记命中
                                // 保存词的，结果"（无）"分不清是没弹还是弹了不含词。
                                add(TOAST_ALL, stamp() + " " + t);
                                if (containsSaveWord(t)) add(TOASTS, stamp() + " " + t + " ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.toast", t); }

        try {
            XposedHelpers.findAndHookMethod(Dialog.class, "show", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        String cls = p.thisObject.getClass().getName();
                        add(DIALOGS, stamp() + " " + cls + " ← " + stack());
                    } catch (Throwable ignored) { }
                }
            });
        } catch (Throwable t) { Diag.error("probe.dialog", t); }

        // v1.46 ①：TikTok 的提示是自绘窗口，不走 Toast.makeText —— 只 hook 系统
        // Toast 会一条都抓不到。改在窗口添加处抓：子树里出现结果词就记文本+栈。
        try {
            XposedHelpers.findAndHookMethod("android.view.WindowManagerGlobal",
                    lpp.classLoader, "addView", View.class,
                    ViewGroup.LayoutParams.class, android.view.WindowManager.LayoutParams.class,
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                String t = firstText((View) p.args[0], 0);
                                if (t == null || !containsNotice(t)) return;
                                add(WINDOWS, stamp() + " 「" + t + "」 ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.window", t); }

        // v1.46 ②：走 ContentProviderClient 的入库不经过 ContentResolver.insert，
        // 上一版那条钩子抓不到。
        try {
            XposedHelpers.findAndHookMethod("android.content.ContentProviderClient",
                    lpp.classLoader, "insert", Uri.class, ContentValues.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Uri uri = (Uri) p.args[0];
                                if (uri == null || uri.getAuthority() == null) return;
                                if (!uri.getAuthority().contains("media")) return;
                                ContentValues v = (ContentValues) p.args[1];
                                String name = v == null ? "-" : String.valueOf(v.get(MediaStore.MediaColumns.DISPLAY_NAME));
                                add(CPC, stamp() + " " + shortUri(uri) + " · " + name + "\n      ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.cpc", t); }

        try {
            XposedHelpers.findAndHookMethod("android.media.MediaScannerConnection",
                    lpp.classLoader, "scanFile",
                    Context.class, String[].class, String[].class,
                    "android.media.MediaScannerConnection$OnScanCompletedListener",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                String[] files = (String[]) p.args[1];
                                if (files == null || files.length == 0) return;
                                add(SCANS, stamp() + " " + files[0]
                                        + (files.length > 1 ? " 等 " + files.length + " 个" : "")
                                        + " ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.scan", t); }

        // v1.46 ③：scanFile 还有两个重载，只 hook 四参那个会漏
        try {
            XposedHelpers.findAndHookMethod("android.media.MediaScannerConnection",
                    lpp.classLoader, "scanFile",
                    Context.class, String[].class, String[].class, ContentResolver.class,
                    "android.media.MediaScannerConnection$OnScanCompletedListener",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                String[] f = (String[]) p.args[1];
                                if (f == null || f.length == 0) return;
                                add(SCANS, stamp() + " " + f[0] + " ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) {
            // 这个五参重载不是每台机器都有，真机就没有 —— 挂不上就算了，
            // 别写进错误历史当噪音
            XposedBridge.log(TAG + ": scanFile(5参) 无此重载，跳过");
        }

        try {
            XposedHelpers.findAndHookMethod(Activity.class, "startActivity",
                    Intent.class, android.os.Bundle.class, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                Intent it = (Intent) p.args[0];
                                if (it == null) return;
                                String cls = it.getComponent() != null
                                        ? it.getComponent().flattenToShortString()
                                        : String.valueOf(it.getData());
                                if (cls == null || cls.length() == 0 || cls.equals("null")) return;
                                add(INTENTS, stamp() + " " + cls + " ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.intent", t); }

        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onCreate", Bundle.class,
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                String cls = p.thisObject.getClass().getName();
                                lastAct = new java.lang.ref.WeakReference<>((Activity) p.thisObject);
                                add(ACTIVITIES, stamp() + " " + cls + " ← " + stack());
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) { Diag.error("probe.activity", t); }

        XposedBridge.log(TAG + ": installed");
    }

    private static boolean containsNotice(String s) {
        for (String w : NOTICE_WORDS) if (s.contains(w)) return true;
        return false;
    }

    /** 视图子树里第一个非空文本（限深 4，窗口都很浅）。 */
    private static String firstText(View v, int depth) {
        if (v == null || depth > 4) return null;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.length() > 0) return t.toString().trim();
            return null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                String t = firstText(g.getChildAt(i), depth + 1);
                if (t != null) return t;
            }
        }
        return null;
    }

    private static boolean containsSaveWord(String s) {
        for (String w : SAVE_WORDS) if (s.contains(w)) return true;
        return false;
    }

    private static String stamp() {
        long t = System.currentTimeMillis() - START;
        return String.format(java.util.Locale.ROOT, "+%d:%02d", t / 60000, (t / 1000) % 60);
    }

    private static String shortUri(Uri uri) {
        String s = String.valueOf(uri);
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    /** 宿主栈帧，最多 10 层（跳过钩子机械帧后）；一次只允许一个线程抓，避免递归风暴。 */
    private static String stack() {
        if (busy) return "(重入跳过)";
        busy = true;
        try {
            StringBuilder b = new StringBuilder();
            StackTraceElement[] st = Thread.currentThread().getStackTrace();
            int kept = 0;
            for (StackTraceElement e : st) {
                String c = e.getClassName();
                if (!hostClass(c)) continue;
                if (isDispatch(e.getMethodName())) continue;
                if (b.length() > 0) b.append(" ← ");
                b.append(simple(c)).append('#').append(e.getMethodName());
                if (++kept >= 10) break;
            }
            return kept == 0 ? "(无宿主帧)" : b.toString();
        } catch (Throwable t) {
            return "(抓栈失败)";
        } finally {
            busy = false;
        }
    }

    private static boolean isDispatch(String m) {
        for (String d : DISPATCH_METHODS) if (m.equals(d)) return true;
        return false;
    }

    private static boolean hostClass(String c) {
        for (String p : FRAMEWORK_PREFIXES) if (c.startsWith(p)) return false;
        return true;
    }

    private static String simple(String cls) {
        int i = cls.lastIndexOf('.');
        return i > 0 ? cls.substring(i + 1) : cls;
    }

    private static synchronized void add(Set<String> set, String line) {
        if (set.size() >= 25) return;
        set.add(line);
        // v1.47：探测模式下**事件一到就自动落盘**。
        // ❌ 原先要求用户在保存后手动点悬浮球出诊断 —— 真机两次日志证明不可靠：
        // 面板打开后 2 秒就生成了报告，中间根本没走到保存，采到的全是空。
        if (set == MEDIA || set == SCANS || set == WINDOWS || set == CPC || set == TOASTS) {
            scheduleDump();
        }
    }

    /** 延 1.2 秒再写，等同一轮其他记录进栈；15 秒内不重复写。 */
    private static void scheduleDump() {
        long now = System.currentTimeMillis();
        if (now - lastDump < 15000) return;
        lastDump = now;
        MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    Activity a = lastAct == null ? null : lastAct.get();
                    if (a == null) return;
                    String content = "【探测自动落盘】触发时刻 "
                            + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                                    .format(new java.util.Date()) + "\n"
                            + Diag.report(a);
                    com.aplm123.dl.util.DiagLog.write(a, Diag.host, content);
                    XposedBridge.log(TAG + ": auto dump ok");
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": auto dump failed " + t);
                }
            }
        }, 1200L);
    }

    public static synchronized Map<String, String> rows() {
        Map<String, String> r = new java.util.LinkedHashMap<>();
        r.put("入库 insert", MEDIA.isEmpty() ? "（无）" : join(MEDIA));
        r.put("保存类 Toast", TOASTS.isEmpty() ? "（无）" : join(TOASTS));
        r.put("对话框 Dialog", DIALOGS.isEmpty() ? "（无）" : join(DIALOGS));
        r.put("界面 Activity", ACTIVITIES.isEmpty() ? "（无）" : join(ACTIVITIES));
        r.put("启动 Intent", INTENTS.isEmpty() ? "（无）" : join(INTENTS));
        r.put("全部 Toast", TOAST_ALL.isEmpty() ? "（无）" : join(TOAST_ALL));
        r.put("媒体扫描 scanFile", SCANS.isEmpty() ? "（无）" : join(SCANS));
        r.put("自绘提示窗口", WINDOWS.isEmpty() ? "（无）" : join(WINDOWS));
        r.put("入库 ProviderClient", CPC.isEmpty() ? "（无）" : join(CPC));
        return r;
    }

    private static String join(Set<String> set) {
        StringBuilder b = new StringBuilder();
        for (String s : set) {
            if (b.length() > 0) b.append("\n  ");
            b.append(s);
            if (b.length() > 1800) { b.append("\n  …"); break; }
        }
        return b.toString();
    }
}
