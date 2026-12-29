package com.aplm123.dl2.feature.twitter;

import android.content.Context;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.DexFind;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;
import com.aplm123.dl2.feature.AyuText;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * X 上能落地的 AyuMoments。
 * 没有故事，也没有「谁看了主页」。已读和在线只拦自己发出去的动作。
 * 对方撤回在 X 上只从对方设备消失，这里保留的是「已删除 / 已编辑掉」之前的原文。
 */
public final class AyuX implements Feature {

    private static final String TAG = "ayu";
    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    @Override public String id() { return "ayu_x"; }
    @Override public String title() { return "AyuMoments"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            AyuText.install();
            Context c = Ctx.get();
            String apk = c == null || c.getApplicationInfo() == null
                    ? null : c.getApplicationInfo().sourceDir;
            int n = 0;
            if (apk != null) {
                n += hook(cl, apk, "XWS-MarkReadAction", Store.K_AYU_READ);
                n += hook(cl, apk, "XWS-LastSeenUpdtr", Store.K_AYU_ONLINE);
                n += hook(cl, apk, "MessageTypingEvent(conversation_id=", Store.K_AYU_TYPING);
            }
            n += com.aplm123.dl2.feature.FeedFilter.x();
            if (n >= 2) {
                state = State.OK;
                note = "已挂 " + n + " 处（已读/在线/输入/关键词）";
            } else if (n > 0) {
                state = State.PARTIAL;
                note = "只挂上 " + n + " 处，消息过滤仍在";
            } else {
                state = State.PARTIAL;
                note = "发送点没扫到，消息过滤和撤回留字仍在";
            }
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败";
            L.e(TAG, note, t);
            return false;
        }
    }

    private static int hook(ClassLoader cl, String apk, String literal, final String key) {
        int n = 0;
        for (DexFind.Hit h : DexFind.methods(apk, literal)) {
            if ("toString".equals(h.method) || "equals".equals(h.method) || "hashCode".equals(h.method)) {
                continue;
            }
            Class<?> c;
            try {
                c = Class.forName(h.className, false, cl);
            } catch (Throwable t) {
                continue;
            }
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(h.method) || m.getParameterTypes().length != h.params) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!Store.getBool(key, true)) return;
                        Class<?> rt = ((Method) param.method).getReturnType();
                        if (rt == void.class) param.setResult(null);
                    }
                });
                n++;
                L.i(TAG, literal + " → " + h.className + "#" + h.method);
            }
        }
        if (n == 0) L.w(TAG, "没找到 " + literal);
        return n > 0 ? 1 : 0;
    }
}
