package com.aplm123.dl.hooks;

import android.content.ContentValues;
import android.content.Context;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 方案 A：只偷换地址，其余全交还给原生流程。
 *
 * 用户诉求：保留原生「选择照片」与全部交互，只把带水印的下载换成无水印。
 * 接线点选 okhttp3.Request$Builder.url(String) —— 在它构造请求的那一刻把
 * URL 换成我们缓存里的干净地址，进度、写盘、入库、命名都还是 TikTok 自己的。
 *
 * 匹配按 CDN 对象键：砍掉 ?query 与 ~模板段，只留 /tos-cn-i-xxx/对象id。
 * 带水印与无水印一般只差模板段，砍掉后相等 → 命中即换。
 * 换不上就原样放行，绝不改坏请求。
 *
 * 开关是独立标记文件 aplm_swap（与探测模式分开），便于单独回退。
 */
public final class WatermarkSwap {

    private static final String TAG = "aplm-dl/swap";
    private static final String SWAP_FILE = "aplm_swap";

    public static volatile boolean enabled;
    public static volatile int swaps;
    public static volatile int seen;
    public static volatile String lastSwap = "-";
    public static volatile String lastMiss = "-";
    public static volatile String hookState = "未安装";

    /** 干净地址表：对象键 → 完整地址。跟着当前作品重建。 */
    private static final Map<String, String> CLEAN = new HashMap<>();
    private static WeakReference<Object> cleanOwner;

    /**
     * v1.49：okhttp 被重打包（真机 ClassNotFoundError），改 URL 这条路走不通。
     * 换"最后一米换字节"：它往 MediaStore 那一行写带水印内容时，
     * 我们把同一行覆写成我们的无水印图。不依赖它的网络栈。
     */
    private static final java.util.List<String> ORDERED = new java.util.ArrayList<>();
    private static final java.util.LinkedHashMap<android.net.Uri, Integer> PENDING =
            new java.util.LinkedHashMap<>();
    private static volatile android.content.Context appCtx;
    private static volatile long lastInsertAt;
    private static volatile int putIndex;
    public static volatile int targets, swapped, skipped;
    /** v1.50：真的覆写要第三个标记文件。默认只观测 —— 防写坏 TikTok 的缓存行。 */
    public static volatile boolean apply;
    public static volatile int streamCalls, fdCalls;
    public static volatile String lastStream = "-", lastFd = "-";
    private static final StringBuilder INSERT_LOG = new StringBuilder();
    public static volatile String lastFail = "-";
    public static volatile String lastOk = "-";

    private static final long START = System.currentTimeMillis();

    private WatermarkSwap() {}

    /** 由 MainHook 存下，onResume 时才有 Context 可装钩。 */
    public static volatile ClassLoader loader;
    private static volatile boolean installed;

    /**
     * 首次 onResume 调用。**钩子始终挂上**（要拿"下载走不走 Java 网络栈"这个事实），
     * 标记文件只决定要不要真的替换地址。
     */
    public static void installOnce(Context ctx) {
        if (installed || loader == null || ctx == null) return;
        installed = true;
        try { appCtx = ctx.getApplicationContext(); } catch (Throwable ignored) { }
        try {
            enabled = new java.io.File(ctx.getApplicationContext().getFilesDir(),
                    SWAP_FILE).exists();
        } catch (Throwable t) {
            enabled = false;
        }
        StringBuilder st = new StringBuilder();
        st.append(enabled ? "开关开; " : "开关关（只观测不替换）; ");
        // 主接线点：OkHttp 请求构造。TikTok 若把 okhttp 重打包，这里会失败并如实记进日志。
        st.append(hookOne(loader, "okhttp3.Request$Builder", "url", String.class));
        st.append(" / ");
        st.append(hookOne(loader, "okhttp3.Request$Builder", "url", "okhttp3.HttpUrl"));
        st.append(" / ");
        st.append(hookFramework("android.content.ContentResolver", "insert",
                android.net.Uri.class, ContentValues.class));
        st.append(" / ");
        st.append(hookFramework("android.content.ContentResolver", "openOutputStream",
                android.net.Uri.class, String.class));
        st.append(" / ");
        // v1.50：上一版只挂了双参重载，单参 openOutputStream(Uri) 漏了
        st.append(hookFramework("android.content.ContentResolver", "openOutputStream",
                android.net.Uri.class));
        st.append(" / ");
        st.append(hookFramework("android.content.ContentResolver", "openFileDescriptor",
                android.net.Uri.class, String.class));
        try {
            apply = appCtx != null && new java.io.File(appCtx.getFilesDir(),
                    "aplm_apply").exists();
        } catch (Throwable ignored) { }
        st.append("; 覆写=").append(apply ? "开" : "关（只观测）");
        hookState = st.toString();
        XposedBridge.log(TAG + ": " + hookState);
    }

    private static String hookFramework(String cls, String method, Object... params) {
        try {
            Object[] sig = new Object[params.length + 1];
            System.arraycopy(params, 0, sig, 0, params.length);
            sig[sig.length - 1] = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        String m = (String) p.method.getName();
                        if ("insert".equals(m)) onInsert(p);
                        else if ("openOutputStream".equals(m)) onStream(p);
                        else onFd(p);
                    } catch (Throwable ignored) { }
                }
            };
            XposedHelpers.findAndHookMethod(cls, loader, method, sig);
            return cls + "#" + method + " 已挂";
        } catch (Throwable t) {
            return cls + "#" + method + " 挂失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    /** 它往相册插一行 → 记下这行与"第几张"的对应（4 秒内算同一批）。 */
    private static void onInsert(XC_MethodHook.MethodHookParam p) {
        Object arg = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (!(arg instanceof android.net.Uri)) return;
        android.net.Uri uri = (android.net.Uri) arg;
        String auth = uri.getAuthority();
        if (auth == null || !auth.contains("media")) return;
        if (uri.getPath() == null || !uri.getPath().contains("/images/")) return;
        // 我们自己保存时也走同一条 insert —— 不排掉就会把刚存好的干净图
        // 再按序号覆写一遍，白跑一次网络还可能错位。
        try {
            ContentValues v = (p.args != null && p.args.length > 1)
                    ? (ContentValues) p.args[1] : null;
            Object dn = v == null ? null : v.get(android.provider.MediaStore.MediaColumns.DISPLAY_NAME);
            String name = dn == null ? "" : String.valueOf(dn);
            String pre = Hosts.current().filePrefix;
            if (name.startsWith(pre)) return;
        } catch (Throwable ignored) { }
        // v1.50：先把明细记全 —— 保存行与缓存行怎么区分，只有真机能告诉我们。
        String path = uri.getPath();
        String rel = "-", mime = "-", dn = "-";
        try {
            ContentValues v = (p.args != null && p.args.length > 1)
                    ? (ContentValues) p.args[1] : null;
            if (v != null) {
                Object a = v.get(android.provider.MediaStore.MediaColumns.DISPLAY_NAME);
                Object b2 = v.get(android.provider.MediaStore.MediaColumns.RELATIVE_PATH);
                Object m2 = v.get(android.provider.MediaStore.MediaColumns.MIME_TYPE);
                if (a != null) dn = String.valueOf(a);
                if (b2 != null) rel = String.valueOf(b2);
                if (m2 != null) mime = String.valueOf(m2);
            }
        } catch (Throwable ignored) { }
        synchronized (INSERT_LOG) {
            if (INSERT_LOG.length() < 2600) {
                INSERT_LOG.append(stamp()).append(" 名=").append(dn)
                        .append(" 目录=").append(rel).append(" 型=").append(mime)
                        .append("\n      ").append(path).append('\n');
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastInsertAt > 4000) { putIndex = 0; rebuildIfNeeded(); }
        lastInsertAt = now;
        if (!apply) return;          // 只观测，不登记，绝不乱覆写
        if (!PENDING.containsKey(uri)) {
            PENDING.put(uri, putIndex++);
            targets = PENDING.size();
        }
    }

    /** 它打开该行的输出流写带水印内容 → 包一层，close 后覆写成干净图。 */
    private static void onStream(XC_MethodHook.MethodHookParam p) {
        if (appCtx == null) return;
        Object arg = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (!(arg instanceof android.net.Uri)) return;
        android.net.Uri uri = (android.net.Uri) arg;
        streamCalls++;
        lastStream = uri.toString() + (p.args.length > 1 ? " mode=" + p.args[1] : " mode=默认");
        Integer idx = PENDING.get(uri);
        if (idx == null) return;
        Object res = p.getResult();
        if (!(res instanceof java.io.OutputStream)) return;
        p.setResult(new SwapStream((java.io.OutputStream) res, uri, idx));
    }

    /** v1.50：它可能根本不用 openOutputStream，而是拿 fd 自己写。这条用来证实。 */
    private static void onFd(XC_MethodHook.MethodHookParam p) {
        Object arg = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (!(arg instanceof android.net.Uri)) return;
        fdCalls++;
        lastFd = arg + (p.args.length > 1 ? " mode=" + p.args[1] : "");
    }

    private static final class SwapStream extends java.io.FilterOutputStream {
        private final android.net.Uri uri;
        private final int idx;
        private boolean done;

        SwapStream(java.io.OutputStream out, android.net.Uri uri, int idx) {
            super(out);
            this.uri = uri;
            this.idx = idx;
        }

        @Override public void write(byte[] b, int off, int len) throws java.io.IOException {
            out.write(b, off, len);
        }

        @Override public void close() throws java.io.IOException {
            out.close();
            if (done) return;
            done = true;
            try { overwrite(uri, idx); } catch (Throwable t) { lastFail = t.toString(); }
        }
    }

    /** 用我们的干净地址覆写同一行。取不到就原样留着，绝不弄坏用户文件。 */
    private static synchronized void overwrite(android.net.Uri uri, int idx) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            skipped++;
            lastFail = "close 在主线程，跳过（避免卡界面）";
            return;
        }
        if (idx >= ORDERED.size()) {
            skipped++;
            lastFail = "序号 " + idx + " 超出干净表 " + ORDERED.size() + " 项";
            return;
        }
        String url = ORDERED.get(idx);
        byte[] clean;
        try {
            clean = com.aplm123.dl.util.Media.fetch(url, Hosts.current().referer);
        } catch (Throwable t) {
            skipped++;
            lastFail = "取干净字节失败 " + t;
            return;
        }
        if (clean == null || clean.length < 1024) {
            skipped++;
            lastFail = "干净字节过小";
            return;
        }
        try {
            java.io.OutputStream o = appCtx.getContentResolver().openOutputStream(uri, "w");
            if (o == null) { skipped++; lastFail = "打不开覆写流"; return; }
            try { o.write(clean); o.flush(); } finally { o.close(); }
            swapped++;
            lastOk = "#" + idx + " · " + clean.length + "B · " + cut(url);
        } catch (Throwable t) {
            skipped++;
            lastFail = "覆写失败 " + t;
        }
    }

    private static String hookOne(ClassLoader cl, String cls, String method, Object... params) {
        try {
            Object[] sig = new Object[params.length + 1];
            for (int i = 0; i < params.length; i++) {
                sig[i] = (params[i] instanceof String)
                        ? XposedHelpers.findClass((String) params[i], cl)
                        : params[i];
            }
            sig[sig.length - 1] = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try { onUrl(p); } catch (Throwable ignored) { }
                }
            };
            XposedHelpers.findAndHookMethod(cls, cl, method, sig);
            return cls + "#" + method + " 已挂";
        } catch (Throwable t) {
            return cls + "#" + method + " 挂失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    private static void onUrl(XC_MethodHook.MethodHookParam p) {
        // 只有 String 重载能就地改参数；HttpUrl 重载只用于观测
        Object arg = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (!(arg instanceof String)) return;
        String url = (String) arg;
        if (!isMedia(url)) return;
        seen++;
        rebuildIfNeeded();
        String key = objKey(url);
        String clean = key == null ? null : CLEAN.get(key);
        if (!enabled) {
            if (clean != null && !clean.equals(url)) {
                lastSwap = "（开关关，本可替换）" + key;
            }
            return;
        }
        if (clean != null && !clean.equals(url)) {
            p.args[0] = clean;
            swaps++;
            lastSwap = key + "\n    原 " + cut(url) + "\n    换 " + cut(clean);
            XposedBridge.log(TAG + ": swapped " + cut(url) + " -> " + cut(clean));
        } else if (clean == null) {
            lastMiss = key == null ? "(取不到键) " + cut(url)
                    : key + " 不在干净表(" + CLEAN.size() + " 项) " + cut(url);
        }
    }

    private static boolean isMedia(String u) {
        return u.contains("tos-cn-") || u.contains("tiktokcdn") || u.contains("aweme");
    }

    /** 对象键：host 之后、遇到 ? 或 ~ 之前那一段。 */
    private static String objKey(String url) {
        try {
            int s = url.indexOf("//");
            if (s < 0) return null;
            int p = url.indexOf('/', s + 2);
            if (p < 0) return null;
            int q = url.indexOf('?', p);
            int t = url.indexOf('~', p);
            int end = url.length();
            if (q >= 0) end = Math.min(end, q);
            if (t >= 0) end = Math.min(end, t);
            String k = url.substring(p, end);
            return k.length() > 8 ? k : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String stamp() {
        long t = System.currentTimeMillis() - START;
        return String.format(java.util.Locale.ROOT, "+%d:%02d", t / 60000, (t / 1000) % 60);
    }

    private static String cut(String s) {
        return s == null ? "-" : (s.length() > 110 ? s.substring(0, 110) + "…" : s);
    }

    /** 当前作品变了才重建干净地址表。 */
    private static synchronized void rebuildIfNeeded() {
        Object cur = AwemeHook.currentForSwap();
        if (cur == null) return;
        if (cleanOwner != null && cleanOwner.get() == cur) return;
        cleanOwner = new WeakReference<>(cur);
        CLEAN.clear();
        ORDERED.clear();
        try {
            List<AwemeModel.Item> items = AwemeModel.images(cur);
            for (AwemeModel.Item it : items) {
                String k = objKey(it.image);
                if (k != null) CLEAN.put(k, it.image);
                if (it.image != null) ORDERED.add(it.image);
            }
            String v = AwemeModel.videoUrl(cur, false);
            String vk = objKey(v);
            if (v != null && vk != null) CLEAN.put(vk, v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": rebuild failed " + t);
        }
    }

    public static Map<String, String> rows() {
        Map<String, String> r = new java.util.LinkedHashMap<>();
        r.put("接线状态", hookState);
        r.put("媒体请求", seen + " 次");
        r.put("已替换", swaps + " 次");
        r.put("干净表", CLEAN.size() + " 项");
        r.put("最近替换", lastSwap);
        r.put("最近未命中", lastMiss);
        r.put("待覆写目标", targets + " 个");
        r.put("已覆写", swapped + " 次");
        r.put("跳过", skipped + " 次 · " + lastFail);
        r.put("最近成功", lastOk);
        r.put("有序干净表", ORDERED.size() + " 项");
        r.put("覆写开关", apply ? "开" : "关（只观测）");
        r.put("openOutputStream", streamCalls + " 次 · " + lastStream);
        r.put("openFileDescriptor", fdCalls + " 次 · " + lastFd);
        synchronized (INSERT_LOG) {
            r.put("入库明细", INSERT_LOG.length() == 0 ? "（无）" : INSERT_LOG.toString());
        }
        return r;
    }
}
