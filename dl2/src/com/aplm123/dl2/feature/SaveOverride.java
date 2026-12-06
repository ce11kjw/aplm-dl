package com.aplm123.dl2.feature;

import android.content.ContentResolver;
import android.net.Uri;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 最后一步替换：TikTok 把带水印的视频写进相册后，我们用干净源覆盖同一行。
 *
 * ===== 为什么用这个方案 =====
 * 用户明确要求：**不改 TikTok 的逻辑**（它的进度/命名/入库/通知都很好用），
 * 只改最后一步的内容。
 *
 * 实测依据：
 *   TikTok 下载时请求的是 0068c003（服务端无水印版），
 *   但落盘的文件有水印 \u21d2 \u6c34\u5370\u662f\u672c\u5730\u5408\u6210\u5728\u5199\u76d8\u524d\u52a0\u4e0a\u7684\u3002
 *
 * \u21d2 \u6240\u4ee5\u53ea\u8981\u5728 openOutputStream.close() \u4e4b\u540e\u628a\u540c\u4e00\u884c\u91cd\u5199\u6210\u5e72\u51c0\u7248\u5373\u53ef\u3002
 *
 * \u2757 \u5fc5\u987b\u5728**\u975e\u4e3b\u7ebf\u7a0b**\u505a\uff08\u7f51\u7edc\u4e0b\u8f7d\uff09\uff0c\u5426\u5219\u4f1a\u5361\u4f4f TikTok\u3002
 */
public final class SaveOverride implements Feature {

    private static final String TAG = "save";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    public static volatile int seen, replaced, failed;

    /** \u6b63\u5728\u5904\u7406\u4e2d\u7684\u884c\uff0c\u907f\u514d\u91cd\u590d\u5904\u7406\u3002 */
    private static final java.util.Set<String> BUSY =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    @Override public String id() { return "save_override"; }
    @Override public String title() { return "写盘后覆盖"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            // hook ContentResolver.openOutputStream(Uri) —— TikTok 写盘用的入口
            XposedBridge.hookAllMethods(ContentResolver.class, "openOutputStream",
                    new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object a0 = (p.args != null && p.args.length > 0) ? p.args[0] : null;
                        if (!(a0 instanceof Uri)) return;
                        final Uri uri = (Uri) a0;
                        String s = uri.toString();
                        if (!s.contains("/video/")) return;      // \u53ea\u7ba1\u89c6\u9891
                        if (BUSY.contains(s)) return;
                        BUSY.add(s);
                        seen++;

                        // \u2605\u2605\u2605 \u5173\u952e\uff1a\u5c31\u5728\u8fd9\u4e00\u523b\u7ed1\u5b9a\u5e72\u51c0\u5730\u5740\u3002
                        // openOutputStream \u88ab\u8c03 = \u4e0b\u8f7d\u5c31\u8981\u5f00\u59cb\u5199\uff0c
                        // \u6b64\u65f6 TikTok \u521a\u8bf7\u6c42\u5b8c\u5f69\u89c6\u9891 CDN\uff0c\u6700\u65b0 URL \u5c31\u662f\u8fd9\u6761\u3002
                        // \u7b49\u5199\u5b8c\u518d\u53d6\u7684\u8bdd\uff0c\u7528\u6237\u5237\u4e86\u4e0b\u4e00\u6761\u5c31\u4e0f\u4e86\u3002
                        final String boundUrl = NetCapture.recentVideoUrl(30_000L);
                        L.i(TAG, boundUrl != null
                                ? "\u7ed1\u5b9a " + boundUrl.substring(0, Math.min(80, boundUrl.length()))
                                : "\u7ed1\u5b9a\u5931\u8d25\uff08\u65e0\u6355\u83b7\uff09");

                        final Object stream = p.getResult();
                        wrapClose(stream, uri, s, boundUrl);
                    } catch (Throwable t) {
                        L.r(TAG, "err", "hook 异常 | " + t.getClass().getSimpleName());
                    }
                }
            });
            // \u2605 \u591a\u5019\u9009 hook \u70b9\uff1a47.7.3 \u53ef\u80fd\u4e0d\u8d70 openOutputStream\u3002
            // \u5148\u5168\u6302\u4e0a\u53ea\u6253\u65e5\u5fd7\uff0c\u770b\u54ea\u4e2a\u771f\u7684\u88ab\u8c03\u7528\u3002
            hookProbe();
            state = State.OK;
            note = "\u5df2\u6302\u591a\u4e2a\u63a2\u9488\uff08\u7b49\u5f85\u4e0b\u8f7d\u9a8c\u8bc1\uff09";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "install \u5931\u8d25: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    /**
     * \u5305\u4e00\u5c42 close()\uff1a\u5bbf\u4e3b\u5199\u5b8c\u5173\u95ed\u540e\uff0c\u5728**\u5b50\u7ebf\u7a0b**\u7528\u5e72\u51c0\u6e90\u91cd\u5199\u3002
     */
    /** \u591a\u63a2\u9488\uff1a\u5b9a\u4f4d 47.7.3 \u5230\u5e95\u7528\u54ea\u4e2a API \u5199\u76d8\u3002 */
    private static void hookProbe() {
        // a) openFileDescriptor
        try {
            XposedBridge.hookAllMethods(ContentResolver.class, "openFileDescriptor",
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        Object a0 = p.args != null && p.args.length > 0 ? p.args[0] : null;
                        String u = String.valueOf(a0);
                        if (u.contains("/video/")) L.i(TAG, "PROBE openFileDescriptor " + u);
                    }
                });
            L.i(TAG, "probe: openFileDescriptor \u5df2\u6302");
        } catch (Throwable ignored) { }

        // b) ContentResolver.insert
        try {
            XposedBridge.hookAllMethods(ContentResolver.class, "insert",
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        Object a0 = p.args != null && p.args.length > 0 ? p.args[0] : null;
                        String u = String.valueOf(a0);
                        if (u.contains("/video/")) L.i(TAG, "PROBE insert " + u + " -> " + p.getResult());
                    }
                });
            L.i(TAG, "probe: insert \u5df2\u6302");
        } catch (Throwable ignored) { }

        // c) FileOutputStream 构造（可能直接写文件）
        try {
            XposedBridge.hookAllConstructors(java.io.FileOutputStream.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object a0 = p.args != null && p.args.length > 0 ? p.args[0] : null;
                    String u = String.valueOf(a0);
                    if (u.contains("/video/") || (u.endsWith(".mp4") && u.contains("/Download")))
                        L.i(TAG, "PROBE FileOutputStream " + u);
                }
            });
            L.i(TAG, "probe: FileOutputStream \u5df2\u6302");
        } catch (Throwable ignored) { }

        // d) FileDescriptor 路径
        try {
            XposedBridge.hookAllMethods(android.os.ParcelFileDescriptor.class, "close",
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        L.r(TAG, "pfd", "PFD closed");
                    }
                });
        } catch (Throwable ignored) { }
    }

    private static void wrapClose(Object stream, final Uri uri, final String key,
                                  final String boundUrl) {
        if (!(stream instanceof OutputStream)) { BUSY.remove(key); return; }
        final OutputStream out = (OutputStream) stream;
        // \u65e0\u6cd5\u771f\u6b63\u5305\u88c5 JDK \u5185\u90e8\u7c7b\uff0c\u7528\u4e00\u4e2a\u540e\u53f0\u4efb\u52a1\u8f6e\u8be2\u6587\u4ef6\u5c31\u7eea
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    // \u7b49\u5bbf\u4e3b\u5199\u5b8c\uff08\u6587\u4ef6\u5927\u5c0f\u7a33\u5b9a\u4e14 > 64KB\uff09
                    long stable = 0, last = -1;
                    for (int i = 0; i < 60; i++) {          // \u6700\u591a\u7b49 30 \u79d2
                        Thread.sleep(500);
                        long len = sizeOf(uri);
                        if (len > 65536 && len == last) {
                            if (++stable >= 2) break;        // \u8fde\u7eed 2 \u6b21\u4e0d\u53d8
                        } else {
                            stable = 0;
                        }
                        last = len;
                    }
                    doReplace(uri, boundUrl);
                } catch (Throwable t) {
                    L.r(TAG, "worker", "\u5904\u7406\u5f02\u5e38 " + t.getClass().getSimpleName());
                } finally {
                    BUSY.remove(key);
                }
            }
        }, "aplm-save");
        t.setDaemon(true);
        t.start();
    }

    private static long sizeOf(Uri uri) {
        InputStream in = null;
        try {
            ContentResolver cr = currentResolver();
            if (cr == null) return -1;
            in = cr.openInputStream(uri);
            long n = 0;
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) n += r;
            return n;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static void doReplace(Uri uri, String boundUrl) {
        String clean = NetCapture.recentVideoUrl(120_000L);   // 2 \u5206\u949f\u5185\u6355\u83b7\u7684
        if (clean == null) {
            L.r(TAG, "nourl", "\u6ca1\u6709\u6355\u83b7\u5230\u5e72\u51c0\u5730\u5740\uff0c\u8df3\u8fc7");
            return;
        }
        ContentResolver cr = currentResolver();
        if (cr == null) return;
        OutputStream os = null;
        InputStream is = null;
        HttpURLConnection conn = null;
        try {
            URL u = new URL(clean);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent",
                    "com.zhiliaoapp.musically/2024707030");
            is = conn.getInputStream();
            os = cr.openOutputStream(uri);
            byte[] buf = new byte[16384];
            int r; long total = 0;
            while ((r = is.read(buf)) > 0) { os.write(buf, 0, r); total += r; }
            os.flush();
            replaced++;
            L.i(TAG, "\u5df2\u66ff\u6362\u6c34\u5370\u7248\u4e3a\u5e72\u51c0\u6e90 (" + total + "B)");
        } catch (Throwable t) {
            failed++;
            L.e(TAG, "\u66ff\u6362\u5931\u8d25", t);
        } finally {
            if (is != null) try { is.close(); } catch (Throwable ignored) { }
            if (os != null) try { os.close(); } catch (Throwable ignored) { }
            if (conn != null) conn.disconnect();
        }
    }

    /** \u4ece\u5bbf\u4e3b\u53d6 ContentResolver\uff08\u4e0d\u4f9d\u8d56\u4e0a\u4e0b\u6587\u53c2\u6570\uff09\u3002 */
    private static volatile ContentResolver RESOLVER;
    public static void setResolver(ContentResolver cr) { RESOLVER = cr; }
    private static ContentResolver currentResolver() { return RESOLVER; }

    public static String stats() {
        return "\u770b\u5230 " + seen + " / \u66ff\u6362 " + replaced + " / \u5931\u8d25 " + failed;
    }
}
