package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 下载地址修正（47.9.3 反编译实证）。
 *
 * AwemeVideoDownloadAbilityProtocol.smali：
 *   下载 URL 取自 LX/18pZ -> LJIILL(LX/14YW) -> LIZ(UrlModel) -> getUrlList()
 *   Aweme 存在父类 LX/18vW 的 LJFF 字段
 *   全程不调用 Video.getDownloadAddr()，所以 hook getter 无效
 *
 * 做法：协议构造完成时，把 Video.downloadAddr 指向 downloadNoWatermarkAddr。
 */
public final class DownloadAddrFix implements Feature {

    private static final String TAG = "addrdl";
    private static final String PROTO = "com.ss.android.ugc.trill.download.protocol.download.AwemeVideoDownloadAbilityProtocol";
    private static final String AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme";

    /** 每个协议实例 → 去水印后的 URL 列表（给 LJFF() 返回值兜底用）。 */
    private static final Map<Object, List<String>> URLS =
            Collections.synchronizedMap(new WeakHashMap<Object, List<String>>());

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    public static volatile int fixed, skipped;
    public static volatile String lastInfo = "-";

    @Override public String id() { return "dl_addr_fix"; }
    @Override public String title() { return "下载地址修正"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            Class<?> proto = XposedHelpers.findClass(PROTO, cl);
            XposedBridge.hookAllConstructors(proto, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args == null || p.args.length == 0) return;
                        Object ctx = p.args[0];
                        if (ctx == null) return;
                        Object aweme = findFieldOfType(ctx, AWEME);
                        if (aweme == null) { lastInfo = "找不到 Aweme"; return; }
                        Object video = XposedHelpers.callMethod(aweme, "getVideo");
                        if (video == null) { lastInfo = "video 为 null"; return; }
                        Object noWm = XposedHelpers.getObjectField(video, "downloadNoWatermarkAddr");
                        boolean fallbackPlay = false;
                        if (noWm == null) {
                            // 48.1.4 原生下载（X.17OS.LIZ / LIZIZ）：downloadNoWatermarkAddr 为空时
                            // 原生逻辑会退回 getPlayAddrH264()（带水印播放流）。这里同步回退，
                            // 再由下面的 deWatermarkUrls 把 URL 路径里的 -ve- 改写成 -v-。
                            noWm = firstNonNull(
                                    callQuiet(video, "getPlayAddrH264"),
                                    callQuiet(video, "getPlayAddr"),
                                    callQuiet(video, "getPlayAddrBytevc1"));
                            if (noWm == null) {
                                skipped++;
                                lastInfo = "无水印地址为空且无 playAddr";
                                L.w(TAG, lastInfo);
                                return;
                            }
                            fallbackPlay = true;
                            L.i(TAG, "downloadNoWatermarkAddr 为空 → 回退 playAddr");
                        }
                        // 清晰度（设置里选了 720p / 最低时）：从 video.bitRate 里挑一档，
                        // 用它的 playAddr 当下载地址。最高档保持原来的无水印地址不动。
                        Object chosen = pickBitRate(video);
                        if (chosen != null) noWm = chosen;

                        // 兜底：bitRate.playAddr / playAddrH264 是带水印的播放流（路径含 -ve-），
                        // 直接拿它当下载地址会把水印带回来。
                        // 把 UrlModel 的 URL 列表在路径段把 -ve- 改写成 -v-（无水印）。
                        int deWm = deWatermarkUrls(noWm);
                        if (deWm > 0) {
                            L.i(TAG, "已把 " + deWm + " 条 URL 的 -ve- 改为 -v-（去水印）");
                        } else if (fallbackPlay) {
                            L.w(TAG, "回退 playAddr 后没有 -ve- 可改写（可能已是无水印或 URL 格式变了）");
                        }

                        Object cur = XposedHelpers.getObjectField(video, "downloadAddr");
                        boolean same = cur == noWm;
                        if (!same) XposedHelpers.setObjectField(video, "downloadAddr", noWm);

                        // 关键：下载器实际用的是协议对象里的 URL List（来自构造时的 playAddr，
                        // 不是 video.downloadAddr），所以把实例字段 + 所有 List getter 的
                        // 返回值都换成无水印 URL。两路都做：final 字段可能改不动、或方法名变。
                        try {
                            Object ul = XposedHelpers.callMethod(noWm, "getUrlList");
                            if (ul instanceof java.util.List && !((java.util.List) ul).isEmpty()) {
                                List<String> urls = new ArrayList<String>();
                                for (Object o : (java.util.List) ul) urls.add(String.valueOf(o));
                                URLS.put(p.thisObject, urls);
                                int n = replaceUrlLists(p.thisObject, urls);
                                L.i(TAG, "协议 URL 列表替换 " + n + " 处 | 无水印首条 " + brief(urls.get(0)));
                            }
                        } catch (Throwable ignored) { }
                        fixed++;
                        try {
                            Object nl = XposedHelpers.callMethod(noWm, "getUrlList");
                            if (nl instanceof java.util.List && !((java.util.List) nl).isEmpty()) {
                                String u0 = String.valueOf(((java.util.List) nl).get(0));
                                String kind = u0.contains("-ve-") ? "带水印" : (u0.contains("-v-") ? "无水印" : "未知");
                                L.i(TAG, "noWm 首条=" + kind + " len=" + u0.length());
                            }
                        } catch (Throwable ignored) { }
                        lastInfo = fallbackPlay ? "已替换（playAddr 回退去水印）" : "已替换 downloadAddr";
                        L.i(TAG, lastInfo);
                    } catch (Throwable t) {
                        L.e(TAG, "修正失败", t);
                    }
                }
            });
            // 兜底主路：协议类里所有「无参返回 List」的方法（48.x 是 LJFF()）→ 返回去水印 URL 列表。
            // 不依赖字段名 / final 可写性，也不依赖 CDN 域名特征。
            int getters = 0;
            for (Class<?> k = proto; k != null && k != Object.class; k = k.getSuperclass()) {
                for (final Method m : k.getDeclaredMethods()) {
                    if (m.getParameterCount() != 0) continue;
                    if (!java.util.List.class.isAssignableFrom(m.getReturnType())) continue;
                    if (m.getName().equals("getUrlList")) continue;
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                try {
                                    List<String> u = URLS.get(p.thisObject);
                                    if (u != null && !u.isEmpty()) p.setResult(new ArrayList<String>(u));
                                } catch (Throwable ignored) { }
                            }
                        });
                        getters++;
                    } catch (Throwable ignored) { }
                }
            }
            L.i(TAG, "已挂 " + getters + " 个 List getter（LJFF 等）");

            state = State.OK;
            note = "已挂 AwemeVideoDownloadAbilityProtocol + getter×" + getters;
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装异常: " + t;
            L.e(TAG, "安装失败", t);
            return false;
        }
    }

    /** 把协议对象里所有「含 tiktokcdn 的 List 字段」替换成新 URL 列表。 */
    private static int replaceUrlLists(Object proto, java.util.List urlList) {
        int n = 0;
        StringBuilder dbg = new StringBuilder();
        for (Class<?> k = proto.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (!java.util.List.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(proto);
                    if (!(v instanceof java.util.List)) continue;
                    java.util.List l = (java.util.List) v;
                    if (l.isEmpty()) { dbg.append(f.getName()).append("=空 "); continue; }
                    Object e0 = l.get(0);
                    if (!(e0 instanceof String)) { dbg.append(f.getName()).append("=非Str "); continue; }
                    String s0 = (String) e0;
                    // 不再只认 tiktokcdn：新版下载流常见 v16-webapp-prime.us.tiktok.com /
                    // tiktokv.com / muscdn 等域名，旧判断会整条漏掉（最高档因此仍带水印）。
                    boolean hit = looksLikeMediaUrl(s0);
                    String tag = "?";
                    if (s0.contains("-ve-")) tag = "ve(带水印)";
                    else if (s0.contains("-v-")) tag = "v(无水印)";
                    else if (s0.contains("photomode")) tag = "photomode";
                    dbg.append(f.getName()).append(hit ? ("=URL[" + tag + "|" + host(s0) + "] ") : "=其他 ");
                    if (!hit) continue;
                    try {
                        f.set(proto, new ArrayList<String>(urlList));
                        n++;
                    } catch (Throwable ignoreSet) {
                        // final 字段改不动：还有 LJFF() 返回值 hook 兜底
                        dbg.append("(final改不动) ");
                    }
                } catch (Throwable ignored) { }
            }
        }
        L.i(TAG, "协议 List 字段: " + dbg.toString().trim());
        return n;
    }


    /** 0=最高（默认） 1=720p 2=最低。 */
    private static int quality() {
        try {
            return Math.max(0, Math.min(2, Integer.parseInt(Store.getStr(Store.K_QUALITY, "0"))));
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 按清晰度从 video.bitRate 里选一档，返回它的 playAddr（UrlModel）。
     * 0/找不到 → null（调用方继续用无水印地址）。
     */
    private static Object pickBitRate(Object video) {
        int q = quality();
        if (q == 0) return null;
        try {
            Object brs = XposedHelpers.callMethod(video, "getBitRate");
            if (!(brs instanceof java.util.List)) return null;
            java.util.List<?> list = (java.util.List<?>) brs;
            Object best = null;
            int bestScore = Integer.MAX_VALUE;
            int bestBr = -1;
            for (Object b : list) {
                if (b == null) continue;
                int br = 0;
                try {
                    Object v = XposedHelpers.callMethod(b, "getBitRate");
                    if (v instanceof Number) br = ((Number) v).intValue();
                } catch (Throwable ignored) { }
                Object pa = null;
                try { pa = XposedHelpers.callMethod(b, "getPlayAddr"); } catch (Throwable ignored) { }
                if (pa == null) continue;
                int score = q == 2 ? br : Math.abs(br - 2176000);
                if (score < bestScore) { bestScore = score; best = pa; bestBr = br; }
            }
            if (best != null) {
                L.i(TAG, "清晰度选档 q=" + q + " bitrate=" + bestBr);
                return best;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static Object callQuiet(Object target, String method) {
        try {
            return XposedHelpers.callMethod(target, method);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object firstNonNull(Object... vs) {
        for (Object v : vs) if (v != null) return v;
        return null;
    }

    /** 是否像视频 CDN 地址（不依赖具体域名后缀，只排除明显非视频的地址）。 */
    private static boolean looksLikeMediaUrl(String s) {
        if (s == null) return false;
        String l = s.toLowerCase();
        if (!l.startsWith("http://") && !l.startsWith("https://")) return false;
        if (l.contains(".jpg") || l.contains(".jpeg") || l.contains(".png") || l.contains(".webp")) return false;
        return l.contains("tiktok") || l.contains("muscdn") || l.contains("byteoversea")
                || l.contains("video/tos") || l.contains("aweme/v1/play");
    }

    private static String host(String s) {
        try {
            int a = s.indexOf("://");
            int b = s.indexOf('/', a + 3);
            return b < 0 ? s.substring(a + 3) : s.substring(a + 3, b);
        } catch (Throwable t) { return "?"; }
    }

    /** 日志用：host + 长度，不打全 URL。 */
    private static String brief(String u) {
        if (u == null) return "null";
        String tag = u.contains("-ve-") ? "带水印" : (u.contains("-v-") ? "无水印" : "未知");
        return host(u) + " " + tag + " len=" + u.length();
    }

    /**
     * 把 UrlModel 的 URL 列表在路径段（? 之前）里的 "-ve-" 换成 "-v-"。
     * TikTok CDN 约定：-ve- = 带水印流，-v- = 无水印流；只动路径不动 query 签名。
     * 返回改动的 URL 条数。
     */
    private static int deWatermarkUrls(Object urlModel) {
        if (urlModel == null) return 0;
        int changed = 0;
        for (Class<?> k = urlModel.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (!java.util.List.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(urlModel);
                    if (!(v instanceof java.util.List)) continue;
                    java.util.List<?> src = (java.util.List<?>) v;
                    if (src.isEmpty() || !(src.get(0) instanceof String)) continue;
                    java.util.List<String> out = new java.util.ArrayList<String>(src.size());
                    boolean dirty = false;
                    for (Object o : src) {
                        String s = String.valueOf(o);
                        int q = s.indexOf('?');
                        String path = q < 0 ? s : s.substring(0, q);
                        String tail = q < 0 ? "" : s.substring(q);
                        if (path.contains("-ve-")) {
                            path = path.replace("-ve-", "-v-");
                            dirty = true;
                        }
                        out.add(path + tail);
                    }
                    if (dirty) {
                        try {
                            f.set(urlModel, out);
                        } catch (Throwable ignored) {
                            // 不可变 List 字段：能改元素就原地改
                            try {
                                @SuppressWarnings("unchecked")
                                java.util.List<Object> raw = (java.util.List<Object>) v;
                                for (int i = 0; i < raw.size(); i++) raw.set(i, out.get(i));
                            } catch (Throwable ignored2) { }
                        }
                        changed += out.size();
                    }
                } catch (Throwable ignored) { }
            }
        }
        return changed;
    }

    /** 按类型名在对象自身与父类里找字段。 */
    private static Object findFieldOfType(Object obj, String typeName) {
        for (Class<?> k = obj.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (!f.getType().getName().equals(typeName)) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v != null) return v;
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }
}
