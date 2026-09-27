package com.aplm123.dl.hooks;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 只观测：找到「下载拷贝循环」的真实注入点。
 *
 * 已证实：下载 = URL#openConnection -> 01BA.LIZLLL(InputStream,OutputStream) 4KB 拷贝
 * 本探针挂在 01BA.LIZLLL 上，看输入流到底是什么、背后 URL 是什么。
 * 纯观测，不改任何行为。
 */
public final class CopyProbe {

    private static final String TAG = "aplm-dl/copyprobe";

    public static volatile int calls;
    public static volatile String lastType = "-";
    public static volatile String lastUrl = "-";
    public static volatile String lastHead = "-";
    public static volatile String install = "-";

    private CopyProbe() {
    }

    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();
        sb.append(installCopy(cl));
        install = sb.toString();
        XposedBridge.log(TAG + ": " + install);
    }

    private static String installCopy(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("X.01BA", cl);
            int n = 0;
            for (Method m : c.getDeclaredMethods()) {
                if (!"LIZLLL".equals(m.getName())) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length != 2) continue;
                if (!InputStream.class.isAssignableFrom(ps[0])) continue;
                if (!OutputStream.class.isAssignableFrom(ps[1])) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            calls++;
                            InputStream in = (InputStream) p.args[0];
                            lastType = in == null ? "null" : in.getClass().getName();
                            lastUrl = urlOf(in);
                            lastHead = headOf(in);
                        } catch (Throwable t) {
                            lastType = "err:" + t;
                        }
                    }
                });
                n++;
            }
            return "01BA#LIZLLL=" + (n > 0 ? "已挂 x" + n : "无");
        } catch (Throwable t) {
            return "01BA#LIZLLL=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /** 尽力从流里挖出 URL：先看 http 包装类，再看 buf 字段。 */
    private static String urlOf(InputStream in) {
        if (in == null) return "null";
        try {
            // HttpURLConnection 的流是 HttpInputStream，带 http 字段
            Object http = field(in, "http");
            if (http instanceof HttpURLConnection) {
                URL u = ((HttpURLConnection) http).getURL();
                if (u != null) return u.toString();
            }
            if (http instanceof URLConnection) {
                URL u = ((URLConnection) http).getURL();
                if (u != null) return u.toString();
            }
        } catch (Throwable ignored) {
        }
        // 退路：找任何 URL / String 字段
        try {
            Class<?> k = in.getClass();
            while (k != null && k != Object.class) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(in);
                        if (v instanceof URL) return ((URL) v).toString();
                    } catch (Throwable ignored) {
                    }
                }
                k = k.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return "-";
    }

    private static Object field(Object o, String name) {
        try {
            Class<?> k = o.getClass();
            while (k != null && k != Object.class) {
                try {
                    java.lang.reflect.Field f = k.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(o);
                } catch (NoSuchFieldException ignored) {
                }
                k = k.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 读前 16 字节判断是不是 MP4（ftyp）。用 mark/reset 保证不破坏流。 */
    private static String headOf(InputStream in) {
        if (in == null) return "-";
        if (!in.markSupported()) return "不支持mark";
        try {
            in.mark(64);
            byte[] b = new byte[16];
            int n = in.read(b);
            in.reset();
            if (n <= 0) return "空";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < n; i++) {
                sb.append(String.format("%02x", b[i] & 0xff));
            }
            String hex = sb.toString();
            boolean mp4 = hex.length() >= 16 && hex.substring(8, 16).equals("66747970");
            return mp4 ? "MP4/ftyp " + hex : "非MP4 " + hex;
        } catch (Throwable t) {
            return "读失败:" + t.getClass().getSimpleName();
        }
    }
}
