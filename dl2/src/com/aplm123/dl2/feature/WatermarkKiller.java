package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.io.File;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 水印合成器拦截 —— 反编译定位的结果。
 *
 * ===== 反编译证据（TikTok 47.7.3 split_df_a_dex.apk）=====
 *   classes26.dex:
 *     WaterMarkComposer.createWatermark()
 *     WaterMarkComposerV2.createWatermark()
 *     "WaterMarkComposer ret: "   ← 日志字符串
 *     "WaterMarkComposerV2createWatermark error"
 *   classes.dex / classes26.dex:
 *     Lcom/ss/android/ugc/aweme/watermark/WaterMarkServiceImpl;
 *
 * 48.3.3：合成器是 X.1SSX / X.1SSY，由 WaterMarkServiceImpl.waterMark 异步调起。
 * addInterMark 与 addEndMark 都为 false 时直接抛异常，不能靠清标志跳过。
 *
 * 下载选址、进度、命名、入库保持原逻辑。
 * 只替换合成这一步：把已下载的 inputPath 复制到 outPath，再 onSuccess。
 * 源地址由 DownloadAddrFix 换成 downloadNoWatermarkAddr。
 */
public final class WatermarkKiller implements Feature {

    private static final String TAG = "wmkill";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    public static volatile int hits, skipped;
    public static volatile String lastSig = "-";

    @Override public String id() { return "wm_killer"; }
    @Override public String title() { return "水印合成拦截"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            int n = 0;
            StringBuilder found = new StringBuilder();

            // \u2605 \u6309\u7c7b\u540d\u627e\u6240\u6709\u53ef\u80fd\u7684\u6c34\u5370\u5408\u6210\u5668\u4e0e\u670d\u52a1
            String[] candidates = {
                "com.ss.android.ugc.aweme.watermark.WaterMarkServiceImpl",
                "com.ss.android.ugc.aweme.watermark.MTCreativeFeatureService",
            };
            for (String cn : candidates) {
                try {
                    Class<?> c = XposedHelpers.findClass(cn, cl);
                    for (final Method m : c.getDeclaredMethods()) {
                        String mn = m.getName().toLowerCase();
                        if (!mn.contains("watermark")) continue;
                        m.setAccessible(true);

                        // 视频合成入口。清掉 addInterMark/addEndMark 会让宿主直接抛异常，
                        // 下载中断。这里跳过合成，把已下好的文件抄到 outPath。
                        if (isVideoCompose(m)) {
                            XposedBridge.hookMethod(m, new XC_MethodHook() {
                                @Override protected void beforeHookedMethod(MethodHookParam p) {
                                    bypassCompose(p);
                                }
                            });
                            n++;
                            found.append(m.getName()).append("[直出] ");
                            continue;
                        }

                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override protected void beforeHookedMethod(MethodHookParam p) {
                                try {
                                    if (m.getName().toLowerCase().contains("watermark"))
                                        L.i(TAG, ">> " + m.getName() + " 开始");
                                    StringBuilder sb = new StringBuilder(m.getName()).append("(");
                                    Class<?>[] pts = m.getParameterTypes();
                                    for (int i = 0; i < pts.length; i++) {
                                        if (i > 0) sb.append(", ");
                                        sb.append(pts[i].getSimpleName()).append('=');
                                        Object a = (p.args != null && i < p.args.length) ? p.args[i] : null;
                                        String sv = String.valueOf(a);
                                        sb.append(sv.length() > 70 ? sv.substring(0,70)+"..." : sv);
                                    }
                                    sb.append(") -> ").append(m.getReturnType().getSimpleName());
                                    L.i(TAG, "IN " + sb);
                                    // \u2605 \u628a WaterMarkBuilder \u7684\u5b57\u6bb5 + getter \u90fd dump
                                    for (Object a : p.args) {
                                        if (a == null) continue;
                                        String cn2 = a.getClass().getName();
                                        if (!cn2.contains("WaterMark") && !cn2.contains("watermark")) continue;
                                        dumpFields(a);
                                        dumpGetters(a);
                                    }
                                } catch (Throwable ignored) { }
                            }
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                hits++;
                                Object r = p.getResult();
                                String rs = String.valueOf(r);
                                lastSig = m.getName() + " -> " + rs;
                                L.i(TAG, "OUT " + m.getName() + " = "
                                        + (rs.length() > 100 ? rs.substring(0,100)+"..." : rs));
                            }
                        });
                        n++;
                        found.append(cn.substring(cn.lastIndexOf('.') + 1))
                             .append('.').append(m.getName()).append(' ');
                    }
                    if (n > 0) L.i(TAG, cn + " 已挂");
                } catch (Throwable ignored) { }
            }

            // \u2605 \u6309\u7c7b\u540d\u542b WaterMarkComposer \u7684\u641c\u7d22\uff08\u53ef\u80fd\u5728\u522b\u7684\u5305\uff09
            // \u8fd9\u91cc\u7528 DexKit\uff1f\u6ca1\u6709\u3002\u6539\u7528\u5df2\u77e5\u5305\u540d\u731c\u6d4b\u3002
            // 48.x：WaterMarkComposer/V2 已不存在（47.7.3 才有，留作旧版候选）；
            // 实际存在的观测点是 WaterMarkBuilder 的 set*WaterMark 系列。
            String[] more = {
                "com.ss.android.ugc.aweme.services.watermark.WaterMarkBuilder",
                "com.ss.android.ugc.aweme.watermark.WaterMarkComposer",
                "com.ss.android.ugc.aweme.watermark.WaterMarkComposerV2",
            };
            for (String cn : more) {
                try {
                    Class<?> c = XposedHelpers.findClass(cn, cl);
                    for (final Method m : c.getDeclaredMethods()) {
                        if (!m.getName().toLowerCase().contains("watermark")) continue;
                        m.setAccessible(true);
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                hits++;
                                lastSig = m.getName() + " -> " + p.getResult();
                                L.r(TAG, "hit", "命中 " + m.getName());
                            }
                        });
                        n++;
                        found.append(cn.substring(cn.lastIndexOf('.') + 1))
                             .append('.').append(m.getName()).append(' ');
                    }
                } catch (Throwable ignored) { }
            }

            // ★★ 直接列举 WaterMarkBuilder 的所有字段（不依赖调用命中）
            try {
                Class<?> wmb = XposedHelpers.findClass(
                        "com.ss.android.ugc.aweme.services.watermark.WaterMarkBuilder", cl);
                StringBuilder fb = new StringBuilder();
                for (java.lang.reflect.Field f : wmb.getDeclaredFields()) {
                    fb.append(f.getName()).append(':').append(f.getType().getSimpleName()).append(' ');
                }
                L.i(TAG, "WaterMarkBuilder 字段 = " + fb);
                StringBuilder mb = new StringBuilder();
                for (java.lang.reflect.Method m : wmb.getDeclaredMethods()) {
                    if (m.getParameterCount() != 0) continue;
                    mb.append(m.getName()).append(':').append(m.getReturnType().getSimpleName()).append(' ');
                }
                L.i(TAG, "WaterMarkBuilder getter = " + mb);
            } catch (Throwable t) {
                L.w(TAG, "列举 WaterMarkBuilder 失败", t);
            }

            if (n == 0) {
                state = State.NOT_FOUND;
                note = "没找到水印相关方法";
            } else {
                state = State.OK;
                note = "视频合成改为直出，已挂 " + n + " 处: " + found.toString().trim();
            }
            L.i(TAG, note);
            return n > 0;

        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    private static boolean isVideoCompose(Method m) {
        if (m.getParameterCount() != 1) return false;
        String n = m.getName();
        if (!"waterMark".equals(n) && !"watermarkForTikTokNow".equals(n)) return false;
        return m.getParameterTypes()[0].getName().endsWith("WaterMarkBuilder");
    }

    /**
     * 跳过 VE 合成。输入文件不存在时不拦截，交给原逻辑。
     */
    private static void bypassCompose(XC_MethodHook.MethodHookParam p) {
        try {
            if (p.args == null || p.args.length < 1 || p.args[0] == null) return;
            final Object b = p.args[0];
            final String in = getStr(b, "inputPath");
            final String out = getStr(b, "outPath");
            if (in == null || out == null || in.length() == 0 || out.length() == 0) return;
            final File fin = new File(in);
            if (!fin.isFile() || fin.length() == 0L) {
                L.w(TAG, "输入文件未就绪，仍走原合成");
                return;
            }
            final Object listener;
            try {
                listener = XposedHelpers.getObjectField(b, "listener");
            } catch (Throwable t) {
                L.w(TAG, "没有 listener，仍走原合成");
                return;
            }
            p.setResult(null);
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        File fout = new File(out);
                        if (!fin.getAbsolutePath().equals(fout.getAbsolutePath())) {
                            File parent = fout.getParentFile();
                            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                                throw new IllegalStateException("无法创建 " + parent);
                            }
                            copyFile(fin, fout);
                        }
                        hits++;
                        lastSig = "直出 " + fin.length();
                        L.i(TAG, "跳过水印合成，直出 " + fin.length() + "B");
                        if (listener != null) {
                            try { XposedHelpers.callMethod(listener, "onStart"); } catch (Throwable ignored) { }
                            XposedHelpers.callMethod(listener, "onSuccess", out);
                        }
                    } catch (Throwable t) {
                        skipped++;
                        L.e(TAG, "直出失败", t);
                        if (listener != null) {
                            try { XposedHelpers.callMethod(listener, "onError", Integer.valueOf(-1)); }
                            catch (Throwable ignored) { }
                        }
                    }
                }
            }, "wmkill-copy").start();
        } catch (Throwable t) {
            L.e(TAG, "拦截合成失败，回退原逻辑", t);
        }
    }

    /** 沿继承链取字段（getObjectField 只查当前类，父类会失败）。 */
    private static String getStr(Object o, String name) {
        try {
            Class<?> c = o.getClass();
            while (c != null && c != Object.class) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    Object v = f.get(o);
                    return v == null ? null : String.valueOf(v);
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** \u62f7\u8d1d\u6587\u4ef6\uff08\u5206\u5757\uff0c\u907f\u514d\u5927\u89c6\u9891\u7206\u5185\u5b58\uff09\u3002 */
    private static void copyFile(java.io.File src, java.io.File dst) throws Throwable {
        java.io.InputStream in = new java.io.FileInputStream(src);
        java.io.OutputStream out = new java.io.FileOutputStream(dst);
        try {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            out.flush();
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
            try { out.close(); } catch (Throwable ignored) { }
        }
    }

    /** \u628a\u5bf9\u8c61\u7684\u6240\u6709\u5b57\u6bb5\u540d+\u503c\u6253\u51fa\u6765\uff0c\u7528\u4e8e\u627e\u300c\u52a0\u4e0d\u52a0\u6c34\u5370\u300d\u7684\u5f00\u5173\u3002 */
    private static void dumpFields(Object o) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(o.getClass().getSimpleName()).append("{");
            int n = 0;
            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (n++ > 40) { sb.append("..."); break; }
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        sb.append(f.getName()).append('=');
                        String sv = String.valueOf(v);
                        sb.append(sv.length() > 45 ? sv.substring(0, 45) + "..." : sv).append(' ');
                    } catch (Throwable ignored) { }
                }
            }
            sb.append("}");
            L.i(TAG, "FIELDS " + sb);
        } catch (Throwable ignored) { }
    }

    /** \u628a getter \u7684\u8fd4\u56de\u503c\u4e5f\u6253\u51fa\u6765\uff08\u6bd4\u5b57\u6bb5\u66f4\u53ef\u9760\uff0c\u56e0\u4e3a\u53ef\u80fd\u662f\u8ba1\u7b97\u51fa\u7684\uff09\u3002 */
    private static void dumpGetters(Object o) {
        try {
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (java.lang.reflect.Method m : o.getClass().getMethods()) {
                if (m.getParameterCount() != 0) continue;
                String mn = m.getName();
                if (!mn.startsWith("get") && !mn.startsWith("is")) continue;
                if (mn.equals("getClass")) continue;
                if (n++ > 30) { sb.append("..."); break; }
                try {
                    Object v = m.invoke(o);
                    String sv = String.valueOf(v);
                    sb.append(mn).append('=').append(sv.length() > 40 ? sv.substring(0,40)+"..." : sv).append(' ');
                } catch (Throwable ignored) { }
            }
            L.i(TAG, "GETTERS " + sb);
        } catch (Throwable ignored) { }
    }

    public static String stats() {
        return "命中 " + hits + " | " + lastSig;
    }
}
