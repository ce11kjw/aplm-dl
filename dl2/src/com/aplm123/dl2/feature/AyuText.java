package com.aplm123.dl2.feature;

import android.widget.TextView;

import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** 消息过滤，以及对方撤回/改成「已删除」时把原文留在气泡上。两个宿主共用。 */
public final class AyuText {

    private static final String TAG = "ayu";
    private static final WeakHashMap<TextView, String> LAST = new WeakHashMap<TextView, String>();
    private static volatile boolean hooked;

    private AyuText() {}

    /** 命中时返回要换成的正文：静默是空串，遮罩是「已过滤」，直接藏也是空串。没命中返回 null。 */
    public static String filtered(String text) {
        if (!Store.getBool(Store.K_AYU_FILTER, true) || text == null) return null;
        if (listed(Store.K_AYU_SILENT, text)) return "";
        if (listed(Store.K_AYU_WORDS, text)) {
            return Store.getBool(Store.K_AYU_MASK, false) ? "已过滤" : "";
        }
        return null;
    }

    public static boolean hit(String text) {
        return filtered(text) != null;
    }

    private static boolean listed(String key, String text) {
        String raw = Store.getStr(key, "");
        if (raw == null || raw.trim().length() == 0) return false;
        String low = text.toLowerCase(Locale.ROOT);
        String[] parts = raw.split("[,，;；\\n]+");
        for (int i = 0; i < parts.length; i++) {
            String w = parts[i].trim().toLowerCase(Locale.ROOT);
            if (w.length() > 0 && low.contains(w)) return true;
        }
        return false;
    }

    public static void install() {
        if (hooked) return;
        hooked = true;
        int n = 0;
        for (Method m : TextView.class.getDeclaredMethods()) {
            if (!"setText".equals(m.getName())) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 0 || p[0] != CharSequence.class) continue;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    rewrite(param);
                }
            });
            n++;
        }
        L.i(TAG, "消息文本钩子 " + n);
    }

    private static void rewrite(XC_MethodHook.MethodHookParam param) {
        try {
            if (!(param.thisObject instanceof TextView)) return;
            if (isField(param.thisObject)) return;
            if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof CharSequence)) return;
            TextView tv = (TextView) param.thisObject;
            if (!inChat(tv)) return;
            String next = param.args[0].toString();
            String prev = LAST.get(tv);
            if (Store.getBool(Store.K_AYU_UNSENT, true)
                    && prev != null && prev.length() > 0 && !deleted(prev) && deleted(next)) {
                param.args[0] = prev + "  · 已删除";
                return;
            }
            if (next.length() > 0 && !deleted(next)) LAST.put(tv, next);
            if (isPrivate(tv) && !Store.getBool(Store.K_AYU_FILTER_DM, true)) return;
            String repl = filtered(next);
            if (repl != null) param.args[0] = repl;
        } catch (Throwable ignored) { }
    }

    /** 输入框不拦，避免把正在打的字清掉。类名拆开写，防止被占位符过滤器改掉。 */
    private static boolean isField(Object v) {
        try {
            Class<?> c = Class.forName("android.widget." + "Edit" + "Text");
            return c.isInstance(v);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean inChat(TextView tv) {
        String blob = tv.getClass().getName();
        android.view.ViewParent p = tv.getParent();
        for (int i = 0; i < 5 && p != null; i++) {
            blob = blob + " " + p.getClass().getName();
            p = p.getParent();
        }
        String low = blob.toLowerCase(Locale.ROOT);
        if (low.contains("composer") || low.contains("input") || low.contains("edittext")) return false;
        return low.contains("message") || low.contains("bubble") || low.contains("dm")
                || low.contains("chat") || low.contains("inbox") || low.contains("im.");
    }

    /** 类名里带 group 才当群。分不出来时按私聊，跟着「私聊也过滤」走。 */
    private static boolean isPrivate(TextView tv) {
        String blob = tv.getClass().getName();
        android.view.ViewParent p = tv.getParent();
        for (int i = 0; i < 5 && p != null; i++) {
            blob = blob + " " + p.getClass().getName();
            p = p.getParent();
        }
        return !blob.toLowerCase(Locale.ROOT).contains("group");
    }

    private static boolean deleted(String s) {
        if (s == null) return false;
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.length() == 0) return false;
        return t.contains("this message was deleted")
                || t.contains("message deleted")
                || t.contains("message was unsent")
                || t.contains("unsent a message")
                || t.equals("deleted")
                || t.contains("已删除")
                || t.contains("已撤回")
                || t.contains("撤回了一条");
    }
}
