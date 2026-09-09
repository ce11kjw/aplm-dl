package com.aplm123.dl.hooks;

import android.content.ContentValues;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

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
    /** v1.69：视频宿主可能在 close 后重建/发布 MediaStore 行，改为观察发布后的真实行。 */
    private static volatile android.database.ContentObserver videoObserver;
    private static volatile android.os.HandlerThread videoObserverThread;
    private static final java.util.HashMap<String, Long> PENDING_AT =
            new java.util.HashMap<>();
    /** MediaStore 行登记时绑定的真播放 item_id，防不同作品复用同一视频候选。 */
    private static final java.util.HashMap<String, String> PENDING_AID =
            new java.util.HashMap<>();
    /** aid → 该作品自己的明确无水印候选。 */
    private static final java.util.HashMap<String, java.util.List<String>> VIDEO_BY_AID =
            new java.util.HashMap<>();
    /** 点击原生下载按钮时冻结的作品快照，insert 到来前不再读取播放器全局状态。 */
    private static volatile String capturedAid;
    private static volatile long capturedAt;
    private static volatile java.util.List<String> capturedVideoCandidates =
            java.util.Collections.emptyList();
    private static volatile long lastInsertAt;
    private static volatile int putIndex;
    public static volatile int targets, swapped, skipped, retries;
    /** 地址表来源摘要（v1.58）。 */
    public static volatile String candSrc = "-";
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
     * v1.59：行的 DISPLAY_NAME。TikTok 存视频是"插 pending 行→写→删掉重建发布"，
     * URI 会变（真机 close() 时原 URI 已 No item at …/video/media/28204），
     * 只有文件名能追上它 —— 覆写前按名字重新解析当前真实行。
     */
    private static final java.util.HashMap<String, String> NAMES =
            new java.util.HashMap<>();
    /** 一批里已用掉的干净地址下标，防两张映射到同一张。 */
    private static final java.util.HashSet<Integer> USED = new java.util.HashSet<>();
    /** 干净字节缓存：同一批多次匹配不重复下载。 */
    private static final java.util.HashMap<String, byte[]> FETCHED =
            new java.util.HashMap<>();
    /** 地址 → 感知哈希。同一批内复用。 */
    private static final java.util.HashMap<String, Long> HASHES =
            new java.util.HashMap<>();
    /** 当前作品的干净视频地址（一条作品只有一个视频，直接对）。 */
    private static volatile String VIDEO_CLEAN;
    /** v1.56：Video 上所有能解出的视频地址，按可能性排序。 */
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
        st.append(enabled ? "覆写开（兜底；主路径=我们的下载）; " : "覆写关（存在 aplm_off）; ");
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
        hookNativeDownloadClick();
        registerVideoObserver(ctx);
        hookState = st.toString() + " / 原生下载点击快照已挂 / MediaStore 视频观察器已挂";
        XposedBridge.log(TAG + ": " + hookState);
    }

    /**
     * 原生下载的关键绑定点：先捕获点击时的作品，再等 MediaStore insert。
     * 只在点击行文本包含下载/保存词时记录，避免把普通 View 点击当成下载。
     */
    private static void hookNativeDownloadClick() {
        try {
            XposedHelpers.findAndHookMethod("android.view.View", loader, "performClick",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                View v = (View) p.thisObject;
                                if (containsDownloadText(v)) captureNativeDownload();
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": 原生下载点击快照挂失败 " + t);
        }
    }

    private static void captureNativeDownload() {
        Object aweme = AwemeHook.current();
        if (aweme == null) return;
        String aid = AwemeModel.awemeIdRaw(aweme);
        if (aid == null || aid.length() < 8) return;
        capturedAid = aid;
        capturedAt = System.currentTimeMillis();
        java.util.List<String> cands = AwemeModel.videoCandidates(aweme);
        capturedVideoCandidates = cands == null
                ? java.util.Collections.<String>emptyList()
                : new java.util.ArrayList<>(cands);
        if (!capturedVideoCandidates.isEmpty()) VIDEO_BY_AID.put(aid, capturedVideoCandidates);
        XposedBridge.log(TAG + ": 原生下载点击快照 aid=" + aid
                + " 候选=" + capturedVideoCandidates.size());
    }

    private static boolean containsDownloadText(View v) {
        if (v instanceof android.widget.TextView) {
            String t = String.valueOf(((android.widget.TextView) v).getText()).toLowerCase(java.util.Locale.ROOT);
            if (t.contains("下载") || t.contains("保存") || t.contains("save") || t.contains("download")) return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), 24);
            for (int i = 0; i < n; i++) if (containsDownloadText(g.getChildAt(i))) return true;
        }
        return false;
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

    /**
     * v1.69：参考 Camera Roll / Floral 的 ContentObserver 结构，
     * 但只观察视频发布，并把实际覆写放到观察线程，绝不阻塞宿主 close。
     */
    private static void registerVideoObserver(Context ctx) {
        if (videoObserver != null || ctx == null) return;
        try {
            videoObserverThread = new android.os.HandlerThread("aplm-dl-video-observer");
            videoObserverThread.start();
            android.os.Handler h = new android.os.Handler(videoObserverThread.getLooper());
            videoObserver = new android.database.ContentObserver(h) {
                @Override public void onChange(boolean selfChange, android.net.Uri uri) {
                    scanPublishedVideos();
                }
            };
            ctx.getContentResolver().registerContentObserver(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    true, videoObserver);
        } catch (Throwable t) {
            videoObserver = null;
            XposedBridge.log(TAG + ": 视频观察器挂失败 " + t);
        }
    }

    /** 观察到 MediaStore 变化后，按 DISPLAY_NAME 找回已发布的视频行。 */
    private static void scanPublishedVideos() {
        final java.util.ArrayList<String[]> jobs = new java.util.ArrayList<>();
        long now = System.currentTimeMillis();
        try {
            synchronized (WatermarkSwap.class) {
                android.content.ContentResolver cr = appCtx.getContentResolver();
                android.net.Uri coll = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                java.util.ArrayList<String> keys = new java.util.ArrayList<>(NAMES.keySet());
                for (String key : keys) {
                    String kind = KIND.get(key);
                    Long at = PENDING_AT.get(key);
                    String name = NAMES.get(key);
                    if (!"video".equals(kind) || name == null || at == null) continue;
                    if (now - at > 20000L) {
                        PENDING.remove(key); KIND.remove(key); NAMES.remove(key); PENDING_AT.remove(key); PENDING_AID.remove(key);
                        addSkip("视频观察窗口超时 名=" + name);
                        continue;
                    }
                    android.database.Cursor c = cr.query(coll,
                            new String[]{android.provider.MediaStore.MediaColumns._ID,
                                    android.provider.MediaStore.MediaColumns.IS_PENDING},
                            android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                            new String[]{name}, "_id DESC");
                    if (c == null) continue;
                    try {
                        if (!c.moveToFirst()) continue;
                        int pending = c.getInt(1);
                        if (pending != 0) continue;
                        long id = c.getLong(0);
                        android.net.Uri row = android.content.ContentUris.withAppendedId(coll, id);
                        String aid = PENDING_AID.get(key);
                        jobs.add(new String[]{key, row.toString(), name, aid == null ? "" : aid});
                        PENDING.remove(key); KIND.remove(key); NAMES.remove(key); PENDING_AT.remove(key); PENDING_AID.remove(key);
                    } finally { c.close(); }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": 扫描已发布视频失败 " + t);
        }
        for (final String[] job : jobs) {
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        overwrite(android.net.Uri.parse(job[1]), 0, "video", null, job[2],
                                job.length > 3 && job[3].length() > 0 ? job[3] : null);
                    } catch (Throwable t) {
                        addSkip("观察器覆写失败 " + t);
                    }
                }
            }, "aplm-dl-video-swap").start();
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
        if (dn != null && dn.length() > 0 && !"null".equals(dn)) NAMES.put(rowKey, dn);
        if (isVideo) {
            long age = System.currentTimeMillis() - capturedAt;
            if (capturedAid != null && age >= 0 && age <= 8000L) {
                PENDING_AID.put(rowKey, capturedAid);
                if (!capturedVideoCandidates.isEmpty()) {
                    VIDEO_BY_AID.put(capturedAid, new java.util.ArrayList<>(capturedVideoCandidates));
                }
            }
        }
        PENDING_AT.put(rowKey, now);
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

    /**
     * 挑视频候选。v1.58 修三处（真机日志：宿主 0B → 选 #0（282B））：
     * ① 小于 20KB 的"长度"是 403/错误页，不是视频
     * ② 宿主行还是 IS_PENDING 时查不到大小（hostSize=0），旧逻辑把
     *    "大小不同"直接判成立 → 选中第一条垃圾；现在改成取最大的一条
     * ③ 每条都量完再决定，日志能看到全部候选
     */
    private static final long MIN_VIDEO_BYTES = 20 * 1024;

    private static String pickVideo(String aid, long hostSize) {
        StringBuilder b = new StringBuilder();
        String best = null;
        long bestLen = -1;
        java.util.List<String> cands = aid == null ? null : VIDEO_BY_AID.get(aid);
        if (cands == null || cands.isEmpty()) {
            videoCandLog = "aid=" + (aid == null ? "-" : aid) + " 无对应无水印候选，拒绝覆写";
            lastMatch = "视频候选未绑定当前作品";
            return null;
        }
        for (int i = 0; i < cands.size(); i++) {
            String u = cands.get(i);
            long len = com.aplm123.dl.util.Media.length(u, Hosts.current().referer);
            if (b.length() > 0) b.append("; ");
            b.append('#').append(i).append('=').append(len).append("B");
            if (len < MIN_VIDEO_BYTES) continue;                 // 垃圾/错误页
            if (hostSize > 0 && len == hostSize) continue;       // 与宿主同一条流
            if (len > bestLen) { bestLen = len; best = u; }
        }
        videoCandLog = "aid=" + aid + " · 宿主 " + hostSize + "B（0=行未发布完）→ 选 "
                + (best == null ? "无可用候选" : bestLen + "B") + "｜全部：" + b;
        lastMatch = best == null ? "视频候选都不可用" : "视频候选 最大 " + bestLen + "B";
        return best == null ? null : best;
    }

    /** 设置面板开关 + 标记文件双保险，实时读，拨完立即生效。 */
    private static boolean swOn() {
        try {
            return enabled && appCtx != null && Settings.overwrite(appCtx);
        } catch (Throwable t) {
            return enabled;
        }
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
        // v1.69：视频不再在宿主 OutputStream.close() 里网络下载、sleep 或覆写。
        // 只保留登记，交给 MediaStore ContentObserver 等 IS_PENDING=0 后处理。
        if ("video".equals(kind)) return;
        // 一次性：包装即摘除登记，防它重复开流导致重复覆写，
        // 也防我们覆写时那次 openOutputStream 再命中这张表。
        String name = NAMES.remove(rowKey);
        PENDING.remove(rowKey);
        KIND.remove(rowKey);
        p.setResult(new SwapStream((java.io.OutputStream) res, uri, idx,
                kind == null ? "image" : kind, name));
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
        private final String name;
        private boolean done;
        /** 它写进来的字节（带水印那份）—— 解尺寸用来挑对应的干净图。 */
        private final java.io.ByteArrayOutputStream cap = new java.io.ByteArrayOutputStream();
        private boolean capped = true;

        SwapStream(java.io.OutputStream out, android.net.Uri uri, int idx,
                   String kind, String name) {
            super(out);
            this.uri = uri;
            this.idx = idx;
            this.kind = kind;
            this.name = name;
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
                overwrite(uri, idx, kind, capped ? cap.toByteArray() : null, name);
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
    private static void overwrite(android.net.Uri uri, int idx, String kind,
                                  byte[] written, String name) {
        overwrite(uri, idx, kind, written, name, null);
    }

    private static synchronized void overwrite(android.net.Uri uri, int idx,
                                               String kind, byte[] written, String name,
                                               String aid) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            addSkip("close 在主线程，跳过（避免卡界面）");
            return;
        }
        String url;
        if ("video".equals(kind)) {
            // 覆写前先记下宿主写进去的大小：若某候选与它字节数相同，
            // 说明那条就是同一路带水印流，换下一个候选。
            url = pickVideo(aid, querySize(uri));
        } else {
            if (ORDERED.isEmpty()) rebuild(true);   // 可能被上一批视频作品清空过
            url = matchImage(written, idx);
        }
        if (url == null) {
            addSkip(kind + " #" + idx + " 没找到当前作品对应的干净地址 aid=" + aid
                    + "（表 " + ORDERED.size() + " 项，当前作品 " + curVid
                    + " 图集 " + curImages + " 张）");
            return;
        }
        byte[] clean = fetchClean(url);
        if (clean == null) {
            fetchFail++;
            addSkip("取干净字节失败 " + cut(url));
            return;
        }
        if (clean.length < 1024) {
            addSkip("干净字节过小 " + clean.length + "B " + cut(url));
            return;
        }
        // 只认已知图片/视频魔数。282B 那种 403 错误页、JSON、HTML 一律不写进相册。
        if (!looksLikeMedia(clean)) {
            addSkip("字节不是媒体 " + clean.length + "B 开头「" + head(clean) + "」 " + cut(url));
            return;
        }
        insideOverwrite = true;
        android.net.Uri live = uri;
        try {
            // v1.60 稳定写入：写完立刻回读一次，隔 500ms 再读一次，
            // 两次都等于我们写的长度才算"最后是落地的那份"。
            // 真机见过写 957576B 回读 1224717B —— 宿主的后台线程又把它写了一遍，
            // 谁最后写谁赢，所以表现为"有时有水印有时没有"。
            final long want = clean.length;
            final String wantDigest = digest(clean);
            lastOurs = want;
            lastHost = querySize(resolveRow(uri, name, kind));
            boolean wrote = false;
            boolean stable = false;
            int round;
            // 延迟递增：宿主的收尾写（重编码、缩略图、metadata 回写）1~3 秒后才到，
            // 只等 500ms 会变成"我们写完→它再写→我们收手"，最后一笔归它 → 带水印。
            final int[] waits = {600, 1200, 2000, 2600, 3000};
            for (round = 1; round <= waits.length + 1 && !stable; round++) {
                if (round > 1) {
                    retries++;
                    try { Thread.sleep(waits[Math.min(round - 2, waits.length - 1)]); }
                    catch (Throwable ignored) { }
                }
                // 按 DISPLAY_NAME 找回当前真实行（pending 行会被 TikTok 重建，URI 会变）
                live = resolveRow(uri, name, kind);
                if (!writeRow(live, clean)) continue;
                wrote = true;
                stampRow(live, want);
                long s1 = querySize(live);
                try { Thread.sleep(500); } catch (Throwable ignored) { }
                long s2 = querySize(live);
                String d2 = rowDigest(live);
                finalSize = s2;
                lastRound = round;
                stable = (s1 == want && s2 == want && wantDigest != null && wantDigest.equals(d2));
                if (!stable && s2 == want) lastFail = "内容校验不一致，宿主可能写回了另一份媒体";
            }
            if (!wrote) { addSkip("打不开覆写流（按名解析后仍失败）名=" + name + " aid=" + aid); return; }
            // 兜底：轮数用尽仍不等 → 宿主一直在抢。最后再写一笔（必要时两笔），
            // 让最后一笔归我们。
            if (!stable) {
                live = resolveRow(uri, name, kind);
                if (writeRow(live, clean)) {
                    stampRow(live, want);
                    try { Thread.sleep(1500); } catch (Throwable ignored) { }
                    long s3 = querySize(live);
                    String d3 = rowDigest(live);
                    if (s3 != want || wantDigest == null || !wantDigest.equals(d3)) {
                        live = resolveRow(uri, name, kind);
                        writeRow(live, clean);
                        stampRow(live, want);
                        s3 = querySize(live);
                        d3 = rowDigest(live);
                    }
                    finalSize = s3;
                    stable = (s3 == want && wantDigest != null && wantDigest.equals(d3));
                    lastRound = round;
                }
            }
            if (stable) {
                swapped++;
                lastOk = kind + " #" + idx + "「" + name + "」· 写 " + want + "B · 内容校验✅"
                        + " 第" + lastRound + "轮 · " + cut(url);
            } else {
                addSkip(kind + " #" + idx + " 内容校验失败，拒绝报告为成功 · 最终 "
                        + finalSize + "B · " + cut(url));
            }
        } catch (Throwable t) {
            addSkip("覆写失败 " + t);
        } finally {
            insideOverwrite = false;
        }
    }

    /** 按 DISPLAY_NAME 找回这一行的当前 URI（集合 URI 由原 URI 去掉末段 id 得到）。 */
    private static android.net.Uri resolveRow(android.net.Uri stored, String name, String kind) {
        if (name == null || name.length() == 0 || stored == null) return stored;
        try {
            String path = stored.getPath();                 // /external_primary/images/media/28216
            int cut = path.lastIndexOf('/');
            if (cut <= 0) return stored;
            String base = path.substring(0, cut);
            android.net.Uri coll = new android.net.Uri.Builder()
                    .scheme(stored.getScheme()).authority(stored.getAuthority())
                    .path(base).build();
            android.database.Cursor cu = appCtx.getContentResolver().query(coll,
                    new String[]{android.provider.MediaStore.MediaColumns._ID},
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{name}, "_id DESC LIMIT 1");
            if (cu == null) return stored;
            try {
                if (cu.moveToFirst()) {
                    return new android.net.Uri.Builder()
                            .scheme(stored.getScheme()).authority(stored.getAuthority())
                            .path(base + "/" + cu.getLong(0)).build();
                }
            } finally { cu.close(); }
        } catch (Throwable ignored) { }
        return stored;
    }

    /** 覆写后把 _size/时间改成我们的值，否则相册按宿主那个大小读。 */
    private static void stampRow(android.net.Uri row, long size) {
        try {
            ContentValues u = new ContentValues();
            u.put(android.provider.MediaStore.MediaColumns.SIZE, size);
            u.put(android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
                    System.currentTimeMillis() / 1000L);
            appCtx.getContentResolver().update(row, u, null, null);
        } catch (Throwable ignored) { }
    }

    /** 查一行的 _size；查不到返回 -1。稳定校验靠它。 */
    private static long querySize(android.net.Uri row) {
        try {
            android.database.Cursor cu = appCtx.getContentResolver().query(row,
                    new String[]{android.provider.MediaStore.MediaColumns.SIZE}, null, null, null);
            if (cu == null) return -1;
            try { return cu.moveToFirst() ? cu.getLong(0) : -1; } finally { cu.close(); }
        } catch (Throwable t) { return -1; }
    }

    /** 往那一行写干净字节。行还没发布完时会抛异常，返回 false 交给上层重试。 */
    private static boolean writeRow(android.net.Uri uri, byte[] clean) {
        java.io.OutputStream o = null;
        try {
            o = appCtx.getContentResolver().openOutputStream(uri, "w");
            if (o == null) return false;
            o.write(clean);
            o.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (o != null) { try { o.close(); } catch (Throwable ignored) { } }
        }
    }

    private static String digest(byte[] b) {
        if (b == null) return null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(b);
            StringBuilder out = new StringBuilder(h.length * 2);
            for (byte x : h) out.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff));
            return out.toString();
        } catch (Throwable t) { return null; }
    }

    private static String rowDigest(android.net.Uri row) {
        if (row == null || appCtx == null) return null;
        java.io.InputStream in = null;
        try {
            in = appCtx.getContentResolver().openInputStream(row);
            if (in == null) return null;
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            byte[] h = md.digest();
            StringBuilder out = new StringBuilder(h.length * 2);
            for (byte x : h) out.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff));
            return out.toString();
        } catch (Throwable t) { return null; }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) { } }
    }

    /** 把非媒体字节的前几十位按可打印字符露出来（多半是 JSON 错误体）。 */
    private static String head(byte[] b) {
        try {
            int n = Math.min(b.length, 90);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < n; i++) {
                int c = b[i] & 0xff;
                sb.append(c >= 32 && c < 127 ? (char) c : (c == 10 || c == 13 ? ' ' : '.'));
            }
            return sb.toString().trim();
        } catch (Throwable t) { return "?"; }
    }

    /** 魔数判别：JPEG / PNG / GIF / WebP / MP4·HEIC·AVIF(ftyp)。 */
    private static boolean looksLikeMedia(byte[] b) {
        if (b == null || b.length < 16) return false;
        int p0 = b[0] & 0xff, p1 = b[1] & 0xff, p2 = b[2] & 0xff, p3 = b[3] & 0xff;
        if (p0 == 0xFF && p1 == 0xD8) return true;
        if (p0 == 0x89 && p1 == 'P' && p2 == 'N' && p3 == 'G') return true;
        if (p0 == 'G' && p1 == 'I' && p2 == 'F') return true;
        if (p0 == 'R' && p1 == 'I' && p2 == 'F' && p3 == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return true;
        return b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p';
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
        int best = -1, bestD = 65;
        if (wh != 0) {
            for (int i = 0; i < ORDERED.size(); i++) {
                if (USED.contains(i)) continue;
                long ch = hashOf(ORDERED.get(i));
                if (ch == 0) continue;
                int dd = Long.bitCount(wh ^ ch);
                if (dd < bestD) { bestD = dd; best = i; }
            }
            if (best >= 0 && bestD <= HASH_OK) {
                USED.add(best);
                lastMatch = "感知哈希 距离" + bestD + " → #" + best;
                return ORDERED.get(best);
            }
        }
        // v1.58：删掉"尺寸 → 序号 → 顺延"三级兜底。
        // 评论区也有原生「保存照片」，走同一条 insert；评论图不在任何作品图集里，
        // 一旦按序号兜底就会把评论图覆写成作品图 —— 那是损坏用户数据，
        // 比留着水印严重得多。现在只认哈希，匹配不上就跳过。
        lastMatch = wh == 0 ? "解不出哈希，跳过"
                : "哈希最近距离 " + (best < 0 ? "-" : String.valueOf(bestD))
                        + "，判定不是池中的图（评论图？），跳过";
        return null;
    }

    private static byte[] fetchClean(String url) {
        byte[] b = FETCHED.get(url);
        if (b != null) return b;
        try {
            b = com.aplm123.dl.util.Media.fetch(url, Hosts.current().referer);
            if (b != null) FETCHED.put(url, b);
        } catch (Throwable t) { return null; }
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
    /** 地址表上限：一批图集几十张，60 条够用又不会让哈希匹配跑飞。 */
    private static final int MAX_ORDERED = 60;
    /**
     * 感知哈希两级阈值。TikTok 重压缩会把同一张图的汉明距离拉开，
     * ≤HASH_OK 才认定同一张；更大的距离一律跳过，避免把别的图片误当成当前作品。
     */
    private static final int HASH_OK = 10;
    /** 最终 _size 与第几轮才稳定 —— 间歇性水印的判据。 */
    /** 上次覆写对照：宿主多大 / 我们多大 / 差几倍 / 第几轮 —— 一眼判预览版与抢写。 */
    public static volatile long lastHost, lastOurs;
    public static volatile int fetchFail;

    public static String lastCompare() {
        if (lastOurs <= 0 || lastHost <= 0) return "（还没有可对照的覆写）";
        double ratio = (double) lastHost / (double) lastOurs;
        return "宿主 " + lastHost + "B / 我们 " + lastOurs + "B · 我们是宿主的 1/"
                + (ratio < 1.05 ? "—" : String.format(java.util.Locale.ROOT, "%.1f", ratio))
                + (ratio > 4 ? "  ⚠差距过大，疑似预览版或内容不同" : "")
                + " · 取字节失败 " + fetchFail + " 次";
    }

    public static volatile long finalSize;
    public static volatile int lastRound;

    /**
     * v1.58：候选来源改成**缓存里所有作品**，不再依赖"当前作品"。
     *
     * ❌ 真机 v1.57：一批 8 张图保存里，pickCurrent() 一秒换了 4 个 vid、
     * 全是视频作品（图集 0 张）—— 因为滑动时预加载下一条会对别的 aweme 调
     * getter，lastSeen 被刷走。地址表因此是空的，8 张全部跳过，水印回来。
     */
    private static synchronized void rebuild(boolean force) {
        java.util.List<Object> pool = AwemeHook.cachedAwemes();
        if (pool.isEmpty()) return;
        Object head = pool.get(0);
        if (!force && cleanOwner != null && cleanOwner.get() == head) return;
        cleanOwner = new WeakReference<>(head);
        int imgs = 0;
        java.util.List<String> next = new java.util.ArrayList<>();
        java.util.Map<String, String> nextClean = new java.util.HashMap<>();
        java.util.List<String> nextVideo = new java.util.ArrayList<>();
        for (Object a : pool) {
            try {
                List<AwemeModel.Item> items = AwemeModel.images(a);
                if (items != null) {
                    for (AwemeModel.Item it : items) {
                        if (it.image == null || next.contains(it.image)) continue;
                        next.add(it.image);
                        String k = objKey(it.image);
                        if (k != null) nextClean.put(k, it.image);
                        imgs++;
                    }
                }
                // 视频候选：取第一个能给出合格视频地址的作品（图集作品给的是音频，会被拒）
                if (nextVideo.isEmpty()) {
                    for (String u : AwemeModel.videoCandidates(a)) {
                        if (looksLikeVideoUrl(u) && !nextVideo.contains(u)) nextVideo.add(u);
                        if (nextVideo.size() >= 8) break;
                    }
                }
            } catch (Throwable ignored) { }
            if (next.size() >= MAX_ORDERED) break;
        }
        // 只有真收到图集才换表；空表不许覆盖上一批 —— 否则滑走图集作品就把地址清掉，
        // 正在保存的那批立刻变成「表 0 项」全跳过（真机 v1.60 就是这个）。
        if (!next.isEmpty()) {
            ORDERED.clear(); ORDERED.addAll(next);
            CLEAN.clear(); CLEAN.putAll(nextClean);
            USED.clear(); FETCHED.clear(); HASHES.clear();
        }
        VIDEO_BY_AID.clear();
        for (Object a : pool) {
            try {
                String aid = AwemeModel.awemeIdRaw(a);
                if (aid == null) continue;
                java.util.List<String> own = AwemeModel.videoCandidates(a);
                if (own != null && !own.isEmpty()) VIDEO_BY_AID.put(aid, new java.util.ArrayList<>(own));
            } catch (Throwable ignored) { }
        }
        VIDEO_CANDS.clear();
        for (java.util.List<String> own : VIDEO_BY_AID.values()) {
            if (own != null) VIDEO_CANDS.addAll(own);
            if (VIDEO_CANDS.size() >= 8) break;
        }
        curImages = ORDERED.size();
        curVid = "缓存 " + pool.size() + " 个作品";
        candSrc = pool.size() + " 作品 / 本次收到 " + imgs + " 张 / 表内 " + ORDERED.size()
                + " 张 / 视频候选 " + VIDEO_CANDS.size() + " 条 / aid绑定 " + VIDEO_BY_AID.size() + " 条";
        VIDEO_CLEAN = VIDEO_CANDS.isEmpty() ? null : VIDEO_CANDS.get(0);
        videoNote = VIDEO_CANDS.isEmpty() ? "无合格视频地址，跳过视频覆写" : "合格";
    }

    /** Diag: pending aid info */
    public static synchronized java.util.Map<String, String> pendingAidInfo() {
        java.util.Map<String, String> r = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, String> e : PENDING_AID.entrySet()) {
            String key = e.getKey();
            int slash = key.lastIndexOf(47);
            r.put(slash >= 0 ? key.substring(slash + 1) : key, e.getValue());
        }
        return r;
    }

    // ---- 设置面板读数口（v1.58）----

    public static String swOnText() { return swOn() ? "开" : "关"; }
    public static String candSrcText() { return candSrc; }
    public static String lastOkText() { return lastOk; }
    public static String lastSkipText() { return skipped + " 次 · " + lastFail; }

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
        r.put("跳过", skipped + " 次 · " + lastFail);
        r.put("跳过明细", SKIP_LOG.length() == 0 ? "（无）" : SKIP_LOG.toString());
        r.put("当前作品", curVid + " 图集 " + curImages + " 张");
        r.put("最近成功", lastOk);
        r.put("内容校验", lastOk.contains("内容校验✅") ? "通过" : "未确认");
        r.put("有序干净表", ORDERED.size() + " 项");
        r.put("匹配方式", lastMatch);
        r.put("视频干净地址", VIDEO_CLEAN == null ? "（无）" : cut(VIDEO_CLEAN));
        r.put("视频地址校验", videoNote);
        r.put("视频候选", VIDEO_CANDS.size() + " 条 · " + videoCandLog);
        r.put("覆写开关", swOn() ? "开（兜底）" : "关（存在 aplm_off）");
        r.put("候选来源", candSrc);
        r.put("原生下载快照", capturedAid == null ? "（无）" : "aid=" + capturedAid
                + " · " + Math.max(0, System.currentTimeMillis() - capturedAt) + "ms前 · 候选 "
                + capturedVideoCandidates.size());
        r.put("重试", retries + " 次");
        r.put("最终大小", finalSize + "B · 第 " + lastRound + " 轮稳定");
        r.put("openOutputStream", streamCalls + " 次 · " + lastStream);
        r.put("openFileDescriptor", fdCalls + " 次 · " + lastFd);
        synchronized (INSERT_LOG) {
            r.put("入库明细", INSERT_LOG.length() == 0 ? "（无）" : INSERT_LOG.toString());
        }
        return r;
    }
}
