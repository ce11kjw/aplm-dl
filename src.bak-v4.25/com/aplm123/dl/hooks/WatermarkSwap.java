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
 * v1.57 起覆写默认开启，止血改为标记文件 aplm_off（存在才关），v1.58 会把它搬进设置面板。
 */
public final class WatermarkSwap {

    private static final String TAG = "aplm-dl/swap";
    private static final String OFF_FILE = "aplm_off";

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
     * v2.05：上次建表所用作品的 video_id。
     *
     * 原来只比对象同一性（cleanOwner.get() == cur）。首次建表若发生在
     * "抖音刚启动、两个信号都还没修正"的瞬间，会把错地址固化进
     * VIDEO_CLEAN；而那个对象引用一直不变，导致之后再也不会重建 ——
     * 用户点原生下载拿到的就是那批错地址（现象：下到"下一条"）。
     *
     * 改比 video_id：作品真的换了就重建，跟对象引用是否同一个无关。
     */
    private static volatile String cleanOwnerVid;

    /**
     * v1.49：okhttp 被重打包（真机 ClassNotFoundError），改 URL 这条路走不通。
     * 换"最后一米换字节"：它往 MediaStore 那一行写带水印内容时，
     * 我们把同一行覆写成我们的无水印图。不依赖它的网络栈。
     */
    private static final java.util.List<String> ORDERED = new java.util.ArrayList<>();
    // v1.52：键必须是**行 Uri 的字符串**。insert 的入参是集合 Uri
    // （content://media/external_primary/images/media），四次保存完全相同 ——
    // 拿它当键只会登记到 1 条，而 openOutputStream 收到的是行 Uri
    // （…/images/media/26993），永远查不到，包装从未生效（已覆写 0）。
    private static final java.util.LinkedHashMap<String, Integer> PENDING =
            new java.util.LinkedHashMap<>();
    private static volatile android.content.Context appCtx;
    private static volatile long lastInsertAt;
    private static volatile int putIndex;
    public static volatile int targets, swapped, skipped;
    /** 累计登记过多少行（一次性摘除后 targets 会回落，光看它会误判没抓到）。 */
    public static volatile int registered;
    /** v1.50：真的覆写要第三个标记文件。默认只观测 —— 防写坏 TikTok 的缓存行。 */

    public static volatile int streamCalls, fdCalls;
    public static volatile String lastStream = "-", lastFd = "-";
    private static final StringBuilder INSERT_LOG = new StringBuilder();

    /** v1.51：行类型（图片 / 视频）—— 覆写来源与匹配方式都按它分流。 */
    private static final java.util.HashMap<String, String> KIND =
            new java.util.HashMap<>();
    /**
     * v4.10 rows already overwritten.
     */
    private static final java.util.HashSet<String> CLEANED =
            new java.util.HashSet<>();
    /** 一批里已用掉的干净地址下标，防两张映射到同一张。 */
    private static final java.util.HashSet<Integer> USED = new java.util.HashSet<>();
    /** 干净字节缓存：同一批多次匹配不重复下载。 */
    private static final java.util.HashMap<String, byte[]> FETCHED =
            new java.util.HashMap<>();
    /** 地址 → 感知哈希。同一批内复用。 */
    private static final java.util.HashMap<String, Long> HASHES =
            new java.util.HashMap<>();
    /**
     * 上次建表时「权威播放通道」确认的 video_id。
     *
     * 权威 id 变了说明用户确实换了视频 —— 即使 sameWork 判定为真，
     * 也必须重建干净表，否则会沿用上一条的干净地址，
     * 表现为「水印时有时无」。
     */
    private static volatile String lastVerifiedVid = null;

    /** 当前作品的干净视频地址（一条作品只有一个视频，直接对）。 */
    private static volatile String VIDEO_CLEAN;
    /** v1.56：Video 上所有能解出的视频地址，按可能性排序。 */
    /**
     * v4.22：合法媒体的最小字节数。
     *
     * 实测证据：候选探回 280B 被选中，拿它覆写导致
     * 文件头部被换成错误页、尾部保留带水印数据。
     * 任何合法视频都远大于这个值，所以这条阈值不会误杀。
     */
    private static final long MIN_MEDIA_BYTES = 64L * 1024L;

    private static final java.util.List<String> VIDEO_CANDS = new java.util.ArrayList<>();
    public static volatile String videoCandLog = "-";
    /** 视频地址不合格时的说明（真机出现过 playAddr 取到 .mp3 音频的情况）。 */
    public static volatile String videoNote = "-";
    public static volatile String lastMatch = "-";
    /**
     * v1.53：覆写里那句 openOutputStream(uri,"w") **自己也走被 hook 的方法**，
     * 而那一行还在 PENDING 表里 → 又被包装 → close 又触发覆写 → 无限递归，
     * 真机 42 秒内"已覆写 1580 次"直到 StackOverflowError。
     * 这个递归本身就是水印还在的原因：最终文件停在谁手里都不确定。
     */
    private static volatile boolean insideOverwrite;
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
            // v1.57：覆写转**默认开启**（图片与视频都已实测无水印）。
            // 止血方式反转：宿主私有目录存在 aplm_off 才关 ——
            // 万一改版导致覆写写坏文件，一个文件就能立刻停。
            enabled = !new java.io.File(ctx.getApplicationContext().getFilesDir(),
                    OFF_FILE).exists();
        } catch (Throwable t) {
            enabled = true;
        }
        StringBuilder st = new StringBuilder();
        st.append(enabled ? "覆写开（默认）; " : "覆写关（存在 aplm_off）; ");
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
            HASHES.clear();
            PENDING.clear();
            KIND.clear();
            CLEANED.clear();
            rebuildIfNeeded();
        }
        lastInsertAt = now;
        if (!enabled) return;        // 止血态：只记日志，不登记不覆写
        Object res = p.getResult();
        if (!(res instanceof android.net.Uri)) return;   // 插入失败没有行 Uri
        String rowKey = res.toString();
        if (PENDING.containsKey(rowKey)) return;
        PENDING.put(rowKey, putIndex++);
        KIND.put(rowKey, isVideo ? "video" : "image");
        registered++;
        targets = PENDING.size();
    }

    /**
     * 视频地址校验。真机出现过 videoUrl() 返回
     * `…/obj/tiktok-obj/7680144672870255380.mp3` 的情况 —— 那是音频，
     * 写进 mp4 行会把用户文件弄坏，所以宁可不覆写。
     */
    private static boolean looksLikeVideoUrl(String u) {
        if (u == null) return false;
        String s = u.toLowerCase(java.util.Locale.ROOT);
        if (s.contains(".mp3") || s.contains(".m4a") || s.contains(".aac")
                || s.contains(".opus") || s.contains(".weba")) return false;
        return s.contains(".mp4") || s.contains("aweme/v1/play")
                || s.contains("/play?") || s.contains("video/tos") || s.contains(".mov");
    }

    /** 挑一条与宿主那份大小不同的候选；全相同就说明这些字段都是同一条流。 */
    private static String pickVideo(long hostSize) {
        StringBuilder b = new StringBuilder();
        String first = null;
        for (int i = 0; i < VIDEO_CANDS.size(); i++) {
            String u = VIDEO_CANDS.get(i);
            // ★ v4.13：裸地址（无 pt/signature）重下会花屏，直接跳过
            if (!UrlGuard.hasAuth(u)) {
                if (b.length() > 0) b.append("; ");
                b.append('#').append(i).append("=无签名跳过");
                continue;
            }
            long len = com.aplm123.dl.util.Media.length(u, Hosts.current().referer);
            if (b.length() > 0) b.append("; ");
            // ★ v4.22：太小的一律当探测失败。
            //
            //   真机实例：候选探回 280B，被当成真实大小选中，
            //   结果拿这 280 字节去覆写 —— 写 702593B 回读 2811877B，
            //   剩下的 210 万字节还是原来带水印的数据。
            //
            //   这种极小响应体几乎必定是 CDN 拒绝（403\/过期）
            //   返回的错误页，不是视频。
            if (len >= 0 && len < MIN_MEDIA_BYTES) {
                b.append('#').append(i).append("=过小跳过(").append(len).append("B)");
                continue;
            }
            b.append('#').append(i).append('=').append(len).append("B");
            if (first == null) first = u;
            if (len > 0 && (hostSize <= 0 || len != hostSize)) {
                videoCandLog = "宿主 " + hostSize + "B → 选 #" + i + "（" + len + "B）｜全部：" + b;
                lastMatch = "视频候选 #" + i;
                return u;
            }
        }
        videoCandLog = "宿主 " + hostSize + "B → 没有大小不同的候选｜全部：" + b;
        lastMatch = "视频候选全部同大小（这些字段是同一条流）";
        return first;
    }

    /** 查某一行的当前大小；查不到返回 -1。 */
    private static long rowSize(android.net.Uri uri) {
        try {
            android.database.Cursor cu = appCtx.getContentResolver().query(uri,
                    new String[]{android.provider.MediaStore.MediaColumns.SIZE}, null, null, null);
            if (cu == null) return -1;
            try { return cu.moveToFirst() ? cu.getLong(0) : -1; } finally { cu.close(); }
        } catch (Throwable t) { return -1; }
    }

    /** 跳过既计数又留明细 —— 只记最后一条会看不出整批为什么全跳过。 */
    private static synchronized void addSkip(String reason) {
        skipped++;
        lastFail = reason;
        synchronized (SKIP_LOG) {
            if (SKIP_LOG.length() < 1200) SKIP_LOG.append(stamp()).append(' ')
                    .append(reason).append('\n');
        }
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
        if (insideOverwrite) return;          // 我们自己覆写用的流，绝不包装
        String rowKey = uri.toString();
        Integer idx = PENDING.get(rowKey);
        if (idx == null) return;
        Object res = p.getResult();
        if (!(res instanceof java.io.OutputStream)) return;
        String kind = KIND.get(rowKey);
        // v4.18：**每次 close 都要覆写**，不再只做第一次。
        //
        // 真机证据（diag 21:56:58）：
        //   "写 1545554B 回读 4389247 ⚠️不一致"
        //
        // 机制：TikTok 下载**大视频**会分多次 open/write/close（分片、续传），
        // 而旧逻辑靠 CLEANED 只在**第一次** close 时覆写。
        // 于是后续几次 close 把带水印的分片又写回去，
        // 干净内容被覆盖 → 文件头部是干净流、其余是带水印流 → **花屏**。
        // 小视频一次就写完了，所以旧逻辑看起来没问题。
        //
        // 改成每次都覆写：overwrite() 写的是**完整干净文件**，
        // 且自身走 insideOverwrite 保护（不会被再次包装），重复执行是幂等的。
        // 最后一次 close 覆写之后，文件一定是干净的。
        CLEANED.add(rowKey);
        p.setResult(new SwapStream((java.io.OutputStream) res, uri, idx,
                kind == null ? "image" : kind, true));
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
        private final boolean swap;
        private boolean done;
        /** 它写进来的字节（带水印那份）—— 解尺寸用来挑对应的干净图。 */
        private final java.io.ByteArrayOutputStream cap = new java.io.ByteArrayOutputStream();
        private boolean capped = true;

        SwapStream(java.io.OutputStream out, android.net.Uri uri, int idx,
                   String kind, boolean swap) {
            super(out);
            this.uri = uri;
            this.idx = idx;
            this.kind = kind;
            this.swap = swap;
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
            if (!swap) return;
            try {
                overwrite(uri, idx, kind, capped ? cap.toByteArray() : null);
            } catch (Throwable t) { lastFail = t.toString(); }
        }
    }

    /**
     * 文件的**真实物理大小**（不是 MediaStore 的 _size 元数据）。
     *
     * v4.18：靠 _size 判断不可靠 —— 它是插入时写的值，宿主后续追加不会更新。
     * 直接读文件描述符的 stat。
     */
    private static long realSize(android.net.Uri uri) {
        android.os.ParcelFileDescriptor pfd = null;
        try {
            pfd = appCtx.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) return -1;
            return pfd.getStatSize();
        } catch (Throwable ignored) {
            return -1;
        } finally {
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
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
            addSkip("close 在主线程，跳过（避免卡界面）");
            return;
        }
        String url;
        if ("video".equals(kind)) {
            // 覆写前先记下宿主写进去的大小：若某候选与它字节数相同，
            // 说明那条就是同一路带水印流，换下一个候选。
            url = pickVideo(rowSize(uri));
        } else {
            if (ORDERED.isEmpty()) rebuild(true);   // 可能被上一批视频作品清空过
            url = matchImage(written, idx);
        }
        if (url == null) {
            addSkip(kind + " #" + idx + " 没找到干净地址（表 " + ORDERED.size()
                    + " 项，当前作品 " + curVid + " 图集 " + curImages + " 张）");
            return;
        }
        byte[] clean = fetchClean(url);
        if (clean == null) {
            addSkip("取干净字节失败 " + cut(url));
            return;
        }
        if (clean == null || clean.length < 1024) {
            addSkip("干净字节过小 " + cut(url));
            return;
        }
        // ★ v4.22：装前必校——干净流的字节数必须接近宿主写入的大小。
        //
        //   真机证据（diag 00:59:30）：
        //     "video #0 · 写 702593B 回读 2811877 ⚠️不一致"
        //   差了 4 倍。直接写进去 = 文件头换成干净流、
        //   尾部全是原带水印数据 —— 播放器照样显示水印（或花屏）。
        //
        //   两条流同一个视频、同一档位时字节数应该基本一致，
        //   相差超过 20% 说明拉到了别的流（低码率档、
        //   错误页、断续），宁可不覆写。
        final long hostBytes = (written != null) ? written.length : 0L;
        if (hostBytes > 0) {
            long diff = clean.length - hostBytes;
            if (diff < 0) diff = -diff;
            if (diff * 100L > hostBytes * 20L) {
                addSkip("干净流字节不匹配（干净 " + clean.length
                        + "B vs 宿主 " + hostBytes + "B），放弃覆写：" + cut(url));
                return;
            }
        }
        insideOverwrite = true;
        try {
            // v4.18：必须用 wt（截断写入）！
            //
            // 真机证据（diag 21:56:58）：
            //   "写 1545554B 回读 4389247 ⚠️不一致"
            //   写入 1.5MB，文件却仍是 4.4MB —— 尾部残留了旧数据。
            //
            // 原因：原来的 "w" 模式**不清空**已有内容，只从头覆盖。
            // 干净流比带水印流小的时候，多出来的尾部还是旧字节 →
            // 播放器按新头部+旧尾部解码 → **花屏**。
            //
            // 小视频碰巧没暴露（干净流往往更大，覆盖得满）。
            java.io.OutputStream o = null;
            try {
                o = appCtx.getContentResolver().openOutputStream(uri, "wt");
            } catch (Throwable ignored) { }
            if (o == null) {
                try { o = appCtx.getContentResolver().openOutputStream(uri, "w"); }
                catch (Throwable ignored) { }
            }
            if (o == null) { addSkip("打不开覆写流"); return; }
            try { o.write(clean); o.flush(); } finally { o.close(); }
            // 覆写后 _size 还是它插入时写的那个数，相册/编辑器会按错值读，顺手修正。
            ContentValues u = new ContentValues();
            u.put(android.provider.MediaStore.MediaColumns.SIZE, (long) clean.length);
            u.put(android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
                    System.currentTimeMillis() / 1000L);
            try { appCtx.getContentResolver().update(uri, u, null, null); } catch (Throwable ignored) { }
            // 回读确认：大小真变了才算覆写成功，别只报"我写了"
            long back = -1;
            try {
                android.database.Cursor cu = appCtx.getContentResolver().query(uri,
                        new String[]{android.provider.MediaStore.MediaColumns.SIZE},
                        null, null, null);
                if (cu != null) {
                    try { if (cu.moveToFirst()) back = cu.getLong(0); } finally { cu.close(); }
                }
            } catch (Throwable ignored) { }
            // v4.18：回读校验不再只是提示，**不一致就当失败**。
            //
            // 真机证据：写 1545554B 回读 4389247 —— 差 2.8 倍。
            // 这种文件播出来就是花屏。宁可保留带水印的原文件（能看），
            // 也不能交给用户一个坏文件。
            long real = realSize(uri);
            if (real > 0 && real != (long) clean.length) {
                addSkip("覆写后大小不符（写 " + clean.length + "B 实际 " + real
                        + "B），已放弃：" + cut(url));
                lastOk = kind + " #" + idx + " · 写 " + clean.length + "B 实际 " + real
                        + "B ❌大小不符" + " · " + cut(url);
                return;
            }
            swapped++;
            lastOk = kind + " #" + idx + " · 写 " + clean.length + "B 回读 " + back
                    + (back == clean.length ? " ✅" : " ⚠️不一致") + " · " + cut(url);
        } catch (Throwable t) {
            addSkip("覆写失败 " + t);
        } finally {
            insideOverwrite = false;
        }
    }

    /**
     * 挑这张保存图对应的干净地址。
     *
     * 顺序：感知哈希 → 像素尺寸 → 序号 → 顺延空位。
     * 哈希排第一是因为**同一图集的照片尺寸全都一样**（真机 4 张同批保存），
     * 光靠尺寸根本分不开；水印只是叠在画面上，缩略灰度图的均值哈希几乎不变。
     */
    private static String matchImage(byte[] written, int idx) {
        long wh = ahash(written);
        if (wh != 0) {
            int best = -1, bestD = 65;
            for (int i = 0; i < ORDERED.size(); i++) {
                if (USED.contains(i)) continue;
                long ch = hashOf(ORDERED.get(i));
                if (ch == 0) continue;
                int dd = Long.bitCount(wh ^ ch);
                if (dd < bestD) { bestD = dd; best = i; }
            }
            if (best >= 0 && bestD <= 10) {
                USED.add(best);
                lastMatch = "感知哈希 距离" + bestD + " → #" + best;
                return ORDERED.get(best);
            }
            if (best >= 0) {
                USED.add(best);
                lastMatch = "哈希最近但偏大 距离" + bestD + " → #" + best;
                return ORDERED.get(best);
            }
        }
        int[] wb = bounds(written);
        if (wb != null) {
            for (int i = 0; i < ORDERED.size(); i++) {
                if (USED.contains(i)) continue;
                byte[] b = fetchClean(ORDERED.get(i));
                int[] cb = bounds(b);
                if (cb != null && cb[0] == wb[0] && cb[1] == wb[1]) {
                    USED.add(i);
                    lastMatch = "尺寸 " + wb[0] + "x" + wb[1] + " → #" + i;
                    return ORDERED.get(i);
                }
            }
        }
        if (idx < ORDERED.size() && !USED.contains(idx)) {
            USED.add(idx);
            lastMatch = "序号（哈希与尺寸都没用） → #" + idx;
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

    /** 最近一次 fetchClean 失败的原因，写进诊断报告。 */
    static volatile String cleanErr = "-";

    private static byte[] fetchClean(String url) {
        byte[] b = FETCHED.get(url);
        if (b != null) return b;
        try {
            b = com.aplm123.dl.util.Media.fetch(url, Hosts.current().referer);
            if (b != null) FETCHED.put(url, b);
        } catch (Throwable t) {
            // v1.96：原来这里直接 return null，异常被完全吞掉 ——
            // 日志只有「取干净字节失败」，看不到是 403 还是超时还是别的。
            // 而这条失败直接导致水印没被覆写掉。先把原因记下来。
            cleanErr = t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage());
            XposedBridge.log(TAG + ": fetchClean failed " + cleanErr
                    + " url=" + cut(url));
            return null;
        }
        return b;
    }

    private static long hashOf(String url) {
        Long c = HASHES.get(url);
        if (c != null) return c;
        long h = ahash(fetchClean(url));
        HASHES.put(url, h);
        return h;
    }

    /**
     * 64 位均值哈希：缩到 8x8 灰度，逐格与均值比较。
     * 只解 32px 小图，不解全尺寸 —— 一批四张的开销可以忽略。
     */
    private static long ahash(byte[] data) {
        if (data == null || data.length < 64) return 0;
        android.graphics.Bitmap b = null, small = null;
        try {
            android.graphics.BitmapFactory.Options bo = new android.graphics.BitmapFactory.Options();
            bo.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bo);
            if (bo.outWidth <= 0 || bo.outHeight <= 0) return 0;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = Math.max(1, Math.max(bo.outWidth, bo.outHeight) / 32);
            b = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null) return 0;
            small = android.graphics.Bitmap.createScaledBitmap(b, 8, 8, true);
            int[] px = new int[64];
            small.getPixels(px, 0, 8, 0, 0, 8, 8);
            int[] g = new int[64];
            long sum = 0;
            for (int i = 0; i < 64; i++) {
                int c = px[i];
                g[i] = (((c >> 16) & 0xff) * 30 + ((c >> 8) & 0xff) * 59 + (c & 0xff) * 11) / 100;
                sum += g[i];
            }
            long avg = sum / 64, h = 0;
            for (int i = 0; i < 64; i++) if (g[i] > avg) h |= (1L << i);
            return h;
        } catch (Throwable t) {
            return 0;
        } finally {
            try { if (small != null && small != b) small.recycle(); } catch (Throwable ignored) { }
            try { if (b != null) b.recycle(); } catch (Throwable ignored) { }
        }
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
    /** 当前作品是谁、图集几张 —— 表空了要能看出原因。 */
    private static volatile String curVid = "-";
    private static volatile int curImages;
    private static final StringBuilder SKIP_LOG = new StringBuilder();

    /** 诊断计数：rebuild 被调用次数 / 因 cur 为空退出 / 因同对象提前返回。 */
    static volatile int RB_CALLS, RB_NULL, RB_SAME, RB_DONE;
    /** 因权威 id 变化而强制重建的次数。 */
    static volatile int RB_FORCED;
    /** 最近一次 rebuild 拿到的 awemeId，用于对比 AwemeHook 侧。 */
    static volatile String RB_LAST_ID = "-";

    private static synchronized void rebuildIfNeeded() { rebuild(false); }

    /**
     * force=true：覆写前发现地址表是空的，强制按当前作品再取一次。
     *
     * v1.55 修回归：原来一进来就 CLEAN.clear()/ORDERED.clear()，
     * 而当前作品是**视频**时 images() 为空 → 表被清空却什么都没填回去。
     * 真机 v1.54 日志：有序干净表 0 项、跳过 6 次「没找到对应干净地址（表 0 项…）」
     * —— 你存的那 5 张照片因此全部没被覆写，水印又回来了。
     * 现在：图集为空就保留上一批的地址表，只刷新视频地址。
     */
    private static synchronized void rebuild(boolean force) {
        RB_CALLS++;
        Object cur = AwemeHook.currentForSwap();
        if (cur == null) {
            RB_NULL++;
            return;
        }
        // v1.84：跳过判据加「地址表非空」条件。
        //
        // 原判据只看对象是否同一个。v1.83 之前 pickCurrent 返回的对象在刷
        // 视频时频繁变化，所以这条跳过很少生效，掩盖了问题；v1.83 让返回值
        // 稳定后，它变成永久跳过 —— 若首次重建没填成功（那一刻 TOUCH 表
        // 尚未更新，解析出的对象取不到地址），之后每次都直接 return，
        // 干净表永远是 0 项，覆写永不发生 = 水印回来。
        //
        // 表空时强制重建：保留「对象没变就不重做反射」的优化，
        // 又不会卡在空表上。
        boolean tableEmpty = (VIDEO_CLEAN == null) && CLEAN.isEmpty();
        // v2.05：跳过判据从"对象同一性"改为"video_id 同一性"。
        //
        // 原判据只看 cleanOwner.get() == cur。若首次建表发生在抖音刚启动、
        // 信号尚未稳定的瞬间（用户可能不到 5 秒就点下载），错地址会被
        // 固化，而对象引用一直不变 → tableEmpty 已为 false → 之后永不
        // 重建，用户下到的永远是那批错地址。
        //
        // 比 video_id 则不受此影响：作品换了就重建。curVid 取不到时
        // 退回旧行为（比对象），避免因为解不出 id 而反复做无用的反射。
        String curVid = AwemeModel.videoId(cur);
        boolean sameWork = (curVid != null && curVid.equals(cleanOwnerVid))
                        || (curVid == null && cleanOwner != null && cleanOwner.get() == cur);

        // v4.7-fix：权威播放通道变了就强制重建（修「水印时有时无」）。
        //
        // sameWork 依赖对象引用 / video_id，两者都可能停在旧值（预加载污染）。
        // 权威 id 来自 TTVideoEngine.play()/start()，只有真的起播才写，可信。
        String verified = PlayerTracker.playingVerifiedId(10000L);
        boolean verifiedChanged = (verified != null)
                && (lastVerifiedVid == null || !verified.equals(lastVerifiedVid));
        if (verifiedChanged) {
            lastVerifiedVid = verified;
            RB_FORCED++;
        }

        if (!force && !tableEmpty && sameWork && !verifiedChanged) {
            RB_SAME++;
            return;
        }
        RB_DONE++;
        try {
            RB_LAST_ID = String.valueOf(AwemeModel.awemeId(cur));
        } catch (Throwable ignored) { }
        cleanOwner = new WeakReference<>(cur);
        cleanOwnerVid = curVid;
        try {
            // v1.97：图集场景下 pickCurrent 可能给出上一条视频。
            //
            // 照片帖不经过播放器，PlayerTracker.playingId 恒指向「上一条视频」，
            // 于是 rebuild 拿到的是视频作品，images() 返回空，CLEAN 表建不起来，
            // 照片覆写时查表得「表 0 项」而全部跳过 —— 真机表现为照片带水印
            // （视频不受影响：它走 VIDEO_CLEAN，不依赖 CLEAN 表）。
            //
            // 这里改为：先看 cur 有没有图集；没有则在缓存里找「有图集且最近
            // 被触碰」的那条。与 v1.95 修 mostActiveId 的思路一致 ——
            // 用真实特征筛选，而不是靠单一猜测。
            List<AwemeModel.Item> items = AwemeModel.images(cur);
            // ★ v4.24：只在“确定是照片帖”时才换作品。
            //
            //   真机证据（diag 02:24:07，v4.23）：
            //     下载的是视频 7687639256277323026（type=0, images=0）
            //     但 rebuild 最终用了图集 7686852405262077205（type=150, images=1）
            //     结果：当前作品 = 图集 1 张 → 视频候选 0 条
            //            → 视频地址校验不合格 → 跳过覆写 → 水印保留。
            //
            //   原因：v1.97 的兜底只看“images(cur) 为空”就换作品。
            //   但视频帖的 images() 本来就是空 —— 于是一个正常的
            //   视频下载会被误换成隔壁图集。
            //
            //   现在加一道前提：只有当当前作品自己也拿不出视频时，
            //   才认为“这是个照片帖，需要图集兜底”。
            //   视频帖能拿出视频 URL → 不换 → 保持原作品。
            boolean curHasVideo = false;
            try {
                String cv = AwemeModel.videoUrl(cur, false);
                curHasVideo = looksLikeVideoUrl(cv);
                if (!curHasVideo) {
                    for (String u : AwemeModel.videoCandidates(cur)) {
                        if (looksLikeVideoUrl(u)) { curHasVideo = true; break; }
                    }
                }
            } catch (Throwable ignored) { }

            if (items.isEmpty() && !curHasVideo) {
                Object imgAweme = AwemeHook.recentImageAweme();
                if (imgAweme != null && imgAweme != cur) {
                    items = AwemeModel.images(imgAweme);
                    if (!items.isEmpty()) {
                        cur = imgAweme;                       // 后续按它取视频与 id
                        cleanOwner = new WeakReference<>(cur);
                        try { cleanOwnerVid = AwemeModel.videoId(cur); } catch (Throwable ignored) { }
                        try { RB_LAST_ID = String.valueOf(AwemeModel.awemeId(cur)); }
                        catch (Throwable ignored) { }
                    }
                }
            }
            curImages = items.size();
            try { curVid = String.valueOf(AwemeModel.videoId(cur)); } catch (Throwable ignored) { }
            if (curImages > 0) {
                CLEAN.clear();
                ORDERED.clear();
                for (AwemeModel.Item it : items) {
                    String k = objKey(it.image);
                    if (k != null) CLEAN.put(k, it.image);
                    if (it.image != null) ORDERED.add(it.image);
                }
            }
            VIDEO_CANDS.clear();
            try {
                for (String u : AwemeModel.videoCandidates(cur)) {
                    if (looksLikeVideoUrl(u) && !VIDEO_CANDS.contains(u)) VIDEO_CANDS.add(u);
                }
            } catch (Throwable ignored) { }
            String v = AwemeModel.videoUrl(cur, false);
            if (looksLikeVideoUrl(v)) {
                VIDEO_CLEAN = v;
                videoNote = "合格";
            } else {
                VIDEO_CLEAN = null;
                videoNote = "不合格，跳过视频覆写：" + cut(v);
            }
            // v5.0：把全部候选交给 UrlSwap —— 宿主下载走的是它自己选的档位，
            // 只有拿全部候选才能在「真正发请求」时对上号。
            try {
                java.util.List<String> all = new java.util.ArrayList<String>(VIDEO_CANDS);
                if (looksLikeVideoUrl(v) && !all.contains(v)) all.add(0, v);
                com.aplm123.dl.hooks.UrlSwap.registerAll(all);
            } catch (Throwable ignored) { }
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
        r.put("待覆写目标", targets + " 个（累计登记 " + registered + "）");
        r.put("视频地址来源", com.aplm123.dl.hooks.AwemeModel.videoFrom);
        r.put("已覆写", swapped + " 次");
        r.put("fetchClean 失败原因", cleanErr);
        r.put("跳过", skipped + " 次 · " + lastFail);
        r.put("跳过明细", SKIP_LOG.length() == 0 ? "（无）" : SKIP_LOG.toString());
        r.put("当前作品", curVid + " 图集 " + curImages + " 张");
        // rebuild 诊断：分辨「从未调用 / cur 为空 / 同对象跳过」三种情况。
        // v1.83 真机出现「干净表 0 项」但 AwemeHook 侧能正常取当前作品，
        // 必须靠这三个计数区分是重建没跑，还是拿到了错对象。
        r.put("rebuild 诊断", "调用 " + RB_CALLS + " / cur空 " + RB_NULL
                + " / 同对象 " + RB_SAME + " / 实际重建 " + RB_DONE
                + " / 权威强制 " + RB_FORCED);
        r.put("rebuild 最近 id", RB_LAST_ID);
        r.put("建表所用 vid", AwemeHook.shortVid(cleanOwnerVid));
        r.put("判据快照", AwemeHook.snapshot == null ? "-" : AwemeHook.snapshot);
        try {
            r.put("AwemeHook 侧 id", AwemeHook.currentAwemeId());
        } catch (Throwable t) {
            r.put("AwemeHook 侧 id", "读取失败");
        }
        r.put("最近成功", lastOk);
        r.put("有序干净表", ORDERED.size() + " 项");
        r.put("匹配方式", lastMatch);
        r.put("视频干净地址", VIDEO_CLEAN == null ? "（无）" : cut(VIDEO_CLEAN));
        r.put("视频地址校验", videoNote);
        r.put("视频候选", VIDEO_CANDS.size() + " 条 · " + videoCandLog);
        r.put("覆写开关", enabled ? "开（默认）" : "关（存在 aplm_off）");
        r.put("openOutputStream", streamCalls + " 次 · " + lastStream);
        r.put("openFileDescriptor", fdCalls + " 次 · " + lastFd);
        synchronized (INSERT_LOG) {
            r.put("入库明细", INSERT_LOG.length() == 0 ? "（无）" : INSERT_LOG.toString());
        }
        return r;
    }
    // ---- Compat shims for v1.58+ diagnostics ----
    public static String swOnText() { return enabled ? "开" : "关"; }
    public static String candSrcText() { return candSrc; }
    public static String lastOkText() { return lastOk; }
    public static String lastCompare() {
        if (lastOurs <= 0 || lastHost <= 0) return "（还没有可对照的覆写）";
        double ratio = (double) lastHost / (double) lastOurs;
        return "宿主 " + lastHost + "B / 我们 " + lastOurs + "B";
    }
    // v1.57 核心字段兼容(供诊断读取):
    public static volatile long lastHost, lastOurs;
    public static volatile String candSrc = "-";

}
