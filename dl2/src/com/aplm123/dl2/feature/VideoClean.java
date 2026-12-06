package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 视频无水印 v2 - 实证定版
 *
 * 真机实测数据（2026-11-19，TikTok 47.7.3），同一条视频服务端给了三个文件：
 *   getPlayAddr                576x1024   364 kbps   542 KB   无水印
 *   getDownloadAddr            576x1024  1917 kbps   2.5 MB   有水印
 *   getDownloadNoWatermarkAddr 720x1280  2143 kbps   2.85 MB  无水印、画质最高
 *
 * CDN 路径里的 0068c001 / c002 / c003 就是这三个变体。
 *
 * 结论：hook getDownloadAddr，返回 getDownloadNoWatermarkAddr。
 * 既去水印，又是最高画质（比原生下载还高）。
 *
 * 前两版崩溃原因：
 *   版本1：hook 里遍历候选（含自身）-> 无限递归
 *   版本2：加重入保护但仍反射遍历多个 getter -> 主线程开销大
 * 现在：只调一个预先解析好的、未被 hook 的方法。无递归、无遍历。
 */
public final class VideoClean implements Feature {

    private static final String TAG = "vclean";
    private static final String VIDEO = "com.ss.android.ugc.aweme.feed.model.Video";
    private static final String TARGET = "getDownloadAddr";
    private static final String CLEAN = "getDownloadNoWatermarkAddr";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    public static volatile int calls, swapped, empty;
    public static volatile String lastInfo = "-";

    private static final ThreadLocal<Boolean> BUSY = new ThreadLocal<>();

    @Override public String id() { return "video_clean"; }
    @Override public String title() { return "视频无水印"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (cl == null) { state = State.FAILED; note = "ClassLoader 空"; return false; }
        try {
            final Class<?> video = XposedHelpers.findClass(VIDEO, cl);

            Method cleanMethod = null;
            for (Method m : video.getDeclaredMethods()) {
                if (CLEAN.equals(m.getName()) && m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    cleanMethod = m;
                    break;
                }
            }
            if (cleanMethod == null) {
                state = State.NOT_FOUND;
                note = "找不到 " + CLEAN;
                L.w(TAG, note);
                return false;
            }

            // ★ 诊断探针：挂所有地址类 getter，只记录不替换
            String[] probes = {"getPlayAddr","getPlayAddrH264","getPlayAddrBytevc1","getProperPlayAddr",
                "getDownloadAddr","getDownloadNoWatermarkAddr","getNewDownloadAddr",
                "getMiscDownloadAddrs","getUIAlikeDownloadAddr","getCaptionDownloadAddr"};
            for (final String pn : probes) {
                for (final Method pm : video.getDeclaredMethods()) {
                    if (!pn.equals(pm.getName()) || pm.getParameterCount() != 0) continue;
                    try {
                        XposedBridge.hookMethod(pm, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                try {
                                    L.r(TAG, "probe_" + pn, "[探] " + pn);
                                    try {
                                        Object rv = p.getResult();
                                        if (rv == null) {
                                            L.r(TAG, "probe_v", "[值] " + pn + "=null");
                                        } else {
                                            Object ul = XposedHelpers.callMethod(rv, "getUrlList");
                                            if (ul instanceof java.util.List) {
                                                java.util.List l = (java.util.List) ul;
                                                String f = l.isEmpty() ? "empty" : String.valueOf(l.get(0));
                                                L.r(TAG, "probe_v", "[值] " + pn + " n=" + l.size() + " " + (f.length() > 130 ? f.substring(0, 130) : f));
                                            }
                                        }
                                    } catch (Throwable ignored) { }
                                } catch (Throwable ignored) { }
                            }
                        });
                    } catch (Throwable ignored) { }
                    break;
                }
            }

            // ★★ 关键探针：hook java.net.URL 构造器，
            // 抓 TikTok 下载时实际请求的 CDN 地址。
            try {
                XposedBridge.hookAllConstructors(java.net.URL.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            Object u = p.thisObject;
                            String str = String.valueOf(u);
                            if (!str.contains("tiktokcdn")) return;
                            if (!str.contains("/video/tos/") && !str.contains("mime_type=video_mp4")) return;
                            // 只打包含 ve- 标记的，提取版本号段
                            String tag = "";
                            int i = str.indexOf("tos-");
                            if (i > 0) {
                                int e = str.indexOf("/", i);
                                tag = e > i ? str.substring(i, Math.min(e, i + 40)) : str.substring(i, Math.min(str.length(), i + 40));
                            }
                            L.i(TAG, "NET[" + tag + "] " + str.substring(0, Math.min(str.length(), 160)));
                        } catch (Throwable ignored) { }
                    }
                });
                L.i(TAG, "URL 探针已挂");
            } catch (Throwable t) {
                L.w(TAG, "URL 探针失败: " + t);
            }

            Method playM = null;
            for (Method m : video.getDeclaredMethods()) {
                if ("getPlayAddr".equals(m.getName()) && m.getParameterCount() == 0) {
                    m.setAccessible(true); playM = m; break;
                }
            }
            final Method playAddr = playM;
            final Method clean = cleanMethod;
            int n = 0;
            for (Method m : video.getDeclaredMethods()) {
                if (!TARGET.equals(m.getName()) || m.getParameterCount() != 0) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(BUSY.get())) return;
                        BUSY.set(Boolean.TRUE);
                        try {
                            Object self = p.thisObject;
                            Object wm = p.getResult();
                            Object cv = clean.invoke(self);
                            calls++;
                            if (cv == null) {
                                empty++;
                                if (playAddr != null) {
                                    try {
                                        Object pv = playAddr.invoke(self);
                                        if (pv != null && pv != wm) {
                                            p.setResult(pv);
                                            swapped++;
                                            lastInfo = "回退 playAddr";
                                            L.i(TAG, lastInfo);
                                            return;
                                        }
                                    } catch (Throwable ignored) { }
                                }
                                lastInfo = "干净源为 null"; L.w(TAG, lastInfo);
                                return;
                            }
                            if (cv == wm) {
                                lastInfo = "两者相同";
                                return;
                            }
                            p.setResult(cv);
                            swapped++;
                            lastInfo = "已替换"; L.i(TAG, lastInfo);
                        } catch (Throwable t) {
                            L.r(TAG, "err", "替换异常 " + t.getClass().getSimpleName());
                        } finally {
                            BUSY.set(Boolean.FALSE);
                        }
                    }
                });
                n++;
            }

            if (n == 0) {
                state = State.NOT_FOUND;
                note = "找不到 " + TARGET;
                L.w(TAG, note);
                return false;
            }

            state = State.OK;
            note = "已挂 " + TARGET + " -> " + CLEAN;
            L.i(TAG, note);
            return true;

        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    public static String stats() {
        return "调用 " + calls + " / 替换 " + swapped + " / 空源 " + empty + " | " + lastInfo;
    }
}
