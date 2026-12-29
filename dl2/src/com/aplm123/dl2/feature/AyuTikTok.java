package com.aplm123.dl2.feature;

import android.content.Context;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.DexFind;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * TikTok 上的 AyuMoments。
 * 已读、正在输入、在线、故事/主页浏览、撤回留字、锁定气泡、关键词过滤。
 * 只拦自己发出去的上报，进来的已读和对方的「正在输入」不动。
 */
public final class AyuTikTok implements Feature {

    private static final String TAG = "ayu";
    private static final String INTERCEPTOR = "com.bytedance.retrofit2.CallServerInterceptor";
    private static final String REQUEST = "com.bytedance.retrofit2.client.Request";
    private static final String TYPING = "com.ss.android.ugc.aweme.im.typingindicator.timer.TypingStatusSenderTimer";
    private static final String READ_BODY = "com.bytedance.im.core.proto.MarkConversationReadRequestBody";
    private static final String BUBBLE = "com.ss.android.ugc.aweme.models.MessageBubbleStyle$MessageBubbleStyleData";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";
    private int hooks;

    @Override public String id() { return "ayu_tt"; }
    @Override public String title() { return "AyuMoments"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        hooks = 0;
        try {
            AyuText.install();
            hooks += ghost(cl);
            hooks += typing(cl);
            hooks += read(cl);
            hooks += unsent(cl);
            hooks += bubbles(cl);
            if (hooks >= 4) {
                state = State.OK;
                note = "已挂 " + hooks + " 处（已读/输入/浏览/撤回/气泡）";
            } else if (hooks > 0) {
                state = State.PARTIAL;
                note = "只挂上 " + hooks + " 处，看日志 ayu";
            } else {
                state = State.NOT_FOUND;
                note = "这版 TikTok 里没找到私信入口";
            }
            L.i(TAG, note);
            return hooks > 0;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败";
            L.e(TAG, note, t);
            return false;
        }
    }

    private int ghost(ClassLoader cl) {
        Class<?> interceptor = find(cl, INTERCEPTOR);
        Class<?> request = find(cl, REQUEST);
        if (interceptor == null || request == null) {
            L.w(TAG, "浏览上报入口没有");
            return 0;
        }
        int n = 0;
        for (Method m : interceptor.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            int at = -1;
            for (int i = 0; i < p.length; i++) if (p[i] == request) at = i;
            if (at < 0) continue;
            final int idx = at;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object req = param.args[idx];
                        if (reveals(req)) param.setThrowable(new java.io.IOException("cancelled"));
                    } catch (Throwable ignored) { }
                }
            });
            n++;
        }
        L.i(TAG, "浏览/在线上报 " + n);
        return n > 0 ? 1 : 0;
    }

    private static boolean reveals(Object req) {
        Object path = XposedHelpers.callMethod(req, "getPath");
        if (!(path instanceof String)) return false;
        String p = (String) path;
        if (Store.getBool(Store.K_AYU_PROFILE, true) && p.contains("/profile/view_record")) return true;
        if (Store.getBool(Store.K_AYU_ONLINE, true) && p.contains("/activity_status/report")) return true;
        if (Store.getBool(Store.K_AYU_STORY, true) && p.contains("/story/view/report")) return true;
        if (!p.contains("/aweme/v1/aweme/stats/")) return false;
        String body = "&" + body(req);
        if (Store.getBool(Store.K_AYU_STORY, true)
                && (body.contains("&story_consumption_type=") || body.contains("&user_story_version="))) {
            return true;
        }
        return Store.getBool(Store.K_AYU_PROFILE, true)
                && (body.contains("&follow_status=1") || body.contains("&follow_status=2"));
    }

    private static String body(Object req) {
        try {
            Object b = XposedHelpers.callMethod(req, "getBody");
            if (b == null) return "";
            Method w = b.getClass().getMethod("writeTo", OutputStream.class);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            w.invoke(b, out);
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private int typing(ClassLoader cl) {
        Class<?> timer = find(cl, TYPING);
        if (timer == null) {
            L.w(TAG, "正在输入的计时器没有");
            return 0;
        }
        int n = 0;
        for (Method m : timer.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 1 && p[0] == String.class && m.getReturnType() == void.class
                    && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (Store.getBool(Store.K_AYU_TYPING, true)) param.setResult(null);
                    }
                });
                n++;
            }
        }
        L.i(TAG, "正在输入 " + n);
        return n > 0 ? 1 : 0;
    }

    private int read(ClassLoader cl) {
        Class<?> body = find(cl, READ_BODY);
        String apk = apk();
        int n = 0;
        if (apk != null) {
            n += hookLiteral(cl, apk, "Mark conversation read request completed successfully");
            n += hookLiteral(cl, apk, "skipMarkReadRequest: corrupted read_index detected, readIndex=");
        }
        if (n == 0 && body != null) {
            L.w(TAG, "已读发送点没扫到，这版只记录到协议体还在");
        }
        L.i(TAG, "已读拦截 " + n);
        return n > 0 ? 1 : 0;
    }

    private int hookLiteral(ClassLoader cl, String apk, String literal) {
        int n = 0;
        for (DexFind.Hit h : DexFind.methods(apk, literal)) {
            Class<?> c = find(cl, h.className);
            if (c == null) continue;
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(h.method) || m.getParameterTypes().length != h.params) continue;
                if ("toString".equals(m.getName()) || "equals".equals(m.getName())) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!Store.getBool(Store.K_AYU_READ, true)) return;
                        Class<?> rt = ((Method) param.method).getReturnType();
                        if (rt == void.class) param.setResult(null);
                        else fakeSuccess(param);
                    }
                });
                n++;
            }
        }
        return n;
    }

    /** 让调用方以为已读发出去了，这样它不会过会儿再补发。 */
    private static boolean fakeSuccess(XC_MethodHook.MethodHookParam param) {
        try {
            Class<?> rt = ((Method) param.method).getReturnType();
            if (rt == void.class) {
                param.setResult(null);
                return true;
            }
            for (Constructor<?> c : rt.getDeclaredConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length == 4 && p[0] == boolean.class && p[1] == String.class
                        && p[2] == int.class && Throwable.class.isAssignableFrom(p[3])) {
                    c.setAccessible(true);
                    param.setResult(c.newInstance(Boolean.TRUE, "", Integer.valueOf(-1014), null));
                    return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private int unsent(ClassLoader cl) {
        String apk = apk();
        if (apk == null) return 0;
        int n = 0;
        for (DexFind.Hit h : DexFind.methods(apk, "s:is_recalled")) {
            Class<?> c = find(cl, h.className);
            if (c == null) continue;
            Method recalled = null;
            Method status = null;
            Method content = null;
            Method setContent = null;
            for (Method m : c.getDeclaredMethods()) {
                if ("isRecalled".equals(m.getName()) && m.getParameterTypes().length == 0) recalled = m;
                else if ("getMessageStatus".equals(m.getName()) && m.getParameterTypes().length == 0) status = m;
                else if ("getContent".equals(m.getName()) && m.getParameterTypes().length == 0) content = m;
                else if ("setContent".equals(m.getName()) && m.getParameterTypes().length == 1) setContent = m;
            }
            if (recalled == null) continue;
            final Method contentM = content;
            XposedBridge.hookMethod(recalled, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!Store.getBool(Store.K_AYU_UNSENT, true)) return;
                    if (!Boolean.TRUE.equals(param.getResult())) return;
                    if (textOf(contentM, param.thisObject).length() > 0) param.setResult(Boolean.FALSE);
                }
            });
            if (status != null) {
                final Object available = enumConst(status.getReturnType(), "AVAILABLE");
                if (available != null) {
                    XposedBridge.hookMethod(status, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            if (!Store.getBool(Store.K_AYU_UNSENT, true)) return;
                            Object r = param.getResult();
                            if (r instanceof Enum && "RECALLED".equals(((Enum<?>) r).name())
                                    && textOf(contentM, param.thisObject).length() > 0) {
                                param.setResult(available);
                            }
                        }
                    });
                }
            }
            if (setContent != null) {
                XposedBridge.hookMethod(setContent, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!Store.getBool(Store.K_AYU_UNSENT, true)) return;
                        String old = textOf(contentM, param.thisObject);
                        Object neu = param.args[0];
                        if (old.length() > 2 && (neu == null || neu.toString().trim().length() == 0)) {
                            param.setResult(null);
                        }
                    }
                });
            }
            if (content != null) {
                XposedBridge.hookMethod(content, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (!(r instanceof String)) return;
                        if (!Store.getBool(Store.K_AYU_FILTER_DM, true)) return;
                        String repl = AyuText.filtered((String) r);
                        if (repl != null) param.setResult(repl);
                    }
                });
            }
            n++;
            L.i(TAG, "撤回留字 " + h.className);
            break;
        }
        return n;
    }

    private static String textOf(Method content, Object msg) {
        if (content == null || msg == null) return "";
        try {
            Object v = content.invoke(msg);
            return v instanceof String ? (String) v : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static Object enumConst(Class<?> type, String name) {
        Object[] vs = type.getEnumConstants();
        if (vs == null) return null;
        for (Object v : vs) if (name.equals(((Enum<?>) v).name())) return v;
        return null;
    }

    /** 过期或被锁的气泡样式继续可选。下架的贴纸 id 不在这份数据里，恢复不了。 */
    private int bubbles(ClassLoader cl) {
        Class<?> data = find(cl, BUBBLE);
        if (data == null) return 0;
        int n = 0;
        for (Method m : data.getDeclaredMethods()) {
            if (m.getParameterTypes().length != 0) continue;
            if (m.getReturnType() == boolean.class
                    && m.getName().toLowerCase(java.util.Locale.ROOT).contains("lock")) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (Store.getBool(Store.K_AYU_BUBBLE, true)) param.setResult(Boolean.FALSE);
                    }
                });
                n++;
            } else if (m.getReturnType() == Long.class && "endDate".equals(m.getName())) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!Store.getBool(Store.K_AYU_BUBBLE, true)) return;
                        Object r = param.getResult();
                        long now = System.currentTimeMillis();
                        if (r instanceof Long && ((Long) r) < now) {
                            param.setResult(Long.valueOf(now + 366L * 24 * 3600 * 1000));
                        }
                    }
                });
                n++;
            }
        }
        L.i(TAG, "气泡 " + n);
        return n > 0 ? 1 : 0;
    }

    private static String apk() {
        Context c = Ctx.get();
        if (c == null || c.getApplicationInfo() == null) return null;
        return c.getApplicationInfo().sourceDir;
    }

    private static Class<?> find(ClassLoader cl, String name) {
        try {
            return XposedHelpers.findClass(name, cl);
        } catch (Throwable t) {
            return null;
        }
    }
}
