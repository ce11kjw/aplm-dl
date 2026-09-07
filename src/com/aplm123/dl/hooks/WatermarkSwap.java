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

    /** v1.51：行类型（图片 / 视频）—— 覆写来源与匹配方式都按它分流。 */
    private static final java.util.HashMap<android.net.Uri, String> KIND =
            new java.util.HashMap<>();
    /** 一批里已用掉的干净地址下标，防两张映射到同一张。 */
    private static final java.util.HashSet<Integer> USED = new java.util.HashSet<>();
    /** 干净字节缓存：同一批多次匹配不重复下载。 */
    private static final java.util.HashMap<String, byte[]> FETCHED =
            new java.util.HashMap<>();
    /** 当前作品的干净视频地址（一条作品只有一个视频，直接对）。 */
    private static volatile String VIDEO_CLEAN;
    public static volatile String lastMatch = "-";
    /** 缓存它写入的字节上限，超了就不做尺寸匹配（退回序号）。 */
    private static final int MAX_BUFFER = 24 * 1024 * 1024;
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
        String path = uri.getPath();
        if (path == null) return;
        // v1.51：图片与视频都要覆盖（用户："所有能下载的东西都换成无水印"）
        final boolean isImage = path.contains("/images/");
        final boolean isVideo = path.contains("/video/");
        if (!isImage && !isVideo) return;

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

        // 我们自己保存时也走同一条 insert —— 不排掉会把刚存好的干净图再覆写一遍。
        String pre = Hosts.current().filePrefix;
        if (dn.startsWith(pre)) return;
        // v1.50 真机定案：保存行的 RELATIVE_PATH 是 DCIM/Camera/，
        // 那批 <hash>.webp 缓存行不在相册目录下 —— 只认相册目录，缓存一律不碰。
        if (!inGallery(rel)) return;

        long now = System.currentTimeMillis();
        if (now - lastInsertAt > 4000) {
            putIndex = 0;
            USED.clear();
            FETCHED.clear();
            rebuildIfNeeded();
        }
        lastInsertAt = now;
        if (!apply) return;          // 只观测，不登记，绝不乱覆写
        if (PENDING.containsKey(uri)) return;
        PENDING.put(uri, putIndex++);
        KIND.put(uri, isVideo ? "video" : "image");
        targets = PENDING.size();
    }

    /** 相册目录判定：DCIM/ 或 Pictures/ 或 Movies/ 开头（含子目录）。 */
    private static boolean inGallery(String rel) {
        if (rel == null) return false;
        String r = rel.replace('\\', '/');
        while (r.startsWith("/")) r = r.substring(1);
        return r.startsWith("DCIM") || r.startsWith("Pictures") || r.startsWith("Movies");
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
        String kind = KIND.get(uri);
        p.setResult(new SwapStream((java.io.OutputStream) res, uri, idx,
                kind == null ? "image" : kind));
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
        private final String kind;
        private boolean done;
        /** 它写进来的字节（带水印那份）—— 解尺寸用来挑对应的干净图。 */
        private final java.io.ByteArrayOutputStream cap = new java.io.ByteArrayOutputStream();
        private boolean capped = true;

        SwapStream(java.io.OutputStream out, android.net.Uri uri, int idx, String kind) {
            super(out);
            this.uri = uri;
            this.idx = idx;
            this.kind = kind;
            // 视频不做尺寸匹配（一条作品只有一个视频），没必要在内存里留几十 MB
            if ("video".equals(kind)) capped = false;
        }

        @Override public void write(int oneByte) throws java.io.IOException {
            out.write(oneByte);
            if (capped && cap.size() < MAX_BUFFER) cap.write(oneByte);
        }

        @Override public void write(byte[] b, int off, int len) throws java.io.IOException {
            out.write(b, off, len);
            if (capped && cap.size() + len <= MAX_BUFFER) cap.write(b, off, len);
            else capped = false;      // 太大就不缓存，匹配退回序号
        }

        @Override public void close() throws java.io.IOException {
            out.close();
            if (done) return;
            done = true;
            try {
                overwrite(uri, idx, kind, capped ? cap.toByteArray() : null);
            } catch (Throwable t) { lastFail = t.toString(); }
        }
    }

    /**
     * 用我们的干净地址覆写同一行。任何一步取不到都原样留着 —— 绝不弄坏用户文件。
     *
     * 视频：一条作品只有一个视频，直接取 playAddr。
     * 图片：带水印与干净版是同一对象的两个 rendition，**像素尺寸相同**，
     *       所以解它写进来的那份的尺寸，去干净表里挑同尺寸且未用过的那张；
     *       挑不出再退回序号（同一批的先后顺序）。
     */
    private static synchronized void overwrite(android.net.Uri uri, int idx,
                                               String kind, byte[] written) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            skipped++;
            lastFail = "close 在主线程，跳过（避免卡界面）";
            return;
        }
        String url;
        if ("video".equals(kind)) {
            url = VIDEO_CLEAN;
            lastMatch = "视频→playAddr";
        } else {
            url = matchImage(written, idx);
        }
        if (url == null) {
            skipped++;
            lastFail = "没找到对应干净地址（表 " + ORDERED.size() + " 项，序号 " + idx + "）";
            return;
        }
        byte[] clean = FETCHED.get(url);
        if (clean == null) {
            try {
                clean = com.aplm123.dl.util.Media.fetch(url, Hosts.current().referer);
            } catch (Throwable t) {
                skipped++;
                lastFail = "取干净字节失败 " + t;
                return;
            }
            if (clean != null) FETCHED.put(url, clean);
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
            // 覆写后 _size 还是它插入时写的那个数，相册/编辑器会按错值读，顺手修正。
            ContentValues u = new ContentValues();
            u.put(android.provider.MediaStore.MediaColumns.SIZE, (long) clean.length);
            u.put(android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
                    System.currentTimeMillis() / 1000L);
            try { appCtx.getContentResolver().update(uri, u, null, null); } catch (Throwable ignored) { }
            swapped++;
            lastOk = kind + " #" + idx + " · " + clean.length + "B · " + cut(url);
        } catch (Throwable t) {
            skipped++;
            lastFail = "覆写失败 " + t;
        }
    }

    /** 按像素尺寸挑干净图；挑不出退回序号；序号被占就用第一个没占的。 */
    private static String matchImage(byte[] written, int idx) {
        int[] wb = bounds(written);
        if (wb != null) {
            for (int i = 0; i < ORDERED.size(); i++) {
                if (USED.contains(i)) continue;
                String u = ORDERED.get(i);
                byte[] b = FETCHED.get(u);
                if (b == null) {
                    try {
                        b = com.aplm123.dl.util.Media.fetch(u, Hosts.current().referer);
                        if (b != null) FETCHED.put(u, b);
                    } catch (Throwable t) { continue; }
                }
                int[] cb = bounds(b);
                if (cb != null && cb[0] == wb[0] && cb[1] == wb[1]) {
                    USED.add(i);
                    lastMatch = "尺寸 " + wb[0] + "x" + wb[1] + " → #" + i;
                    return u;
                }
            }
        }
        if (idx < ORDERED.size() && !USED.contains(idx)) {
            USED.add(idx);
            lastMatch = (wb == null ? "序号（解不出尺寸）" : "序号（尺寸没匹配上）") + " → #" + idx;
            return ORDERED.get(idx);
        }
        for (int i = 0; i < ORDERED.size(); i++) {
            if (USED.contains(i)) continue;
            USED.add(i);
            lastMatch = "顺延空位 → #" + i;
            return ORDERED.get(i);
        }
        return null;
    }

    /** 只解边界不解像素，代价极低。返回 {w,h}，解不出返回 null。 */
    private static int[] bounds(byte[] data) {
        if (data == null || data.length < 64) return null;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            return new int[]{o.outWidth, o.outHeight};
        } catch (Throwable t) {
            return null;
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
            VIDEO_CLEAN = v;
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
        r.put("匹配方式", lastMatch);
        r.put("视频干净地址", VIDEO_CLEAN == null ? "-" : cut(VIDEO_CLEAN));
        r.put("覆写开关", apply ? "开" : "关（只观测）");
        r.put("openOutputStream", streamCalls + " 次 · " + lastStream);
        r.put("openFileDescriptor", fdCalls + " 次 · " + lastFd);
        synchronized (INSERT_LOG) {
            r.put("入库明细", INSERT_LOG.length() == 0 ? "（无）" : INSERT_LOG.toString());
        }
        return r;
    }
}
