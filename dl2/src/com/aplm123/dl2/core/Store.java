package com.aplm123.dl2.core;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * ★★★ v2 配置存储：**跨进程共享**。
 *
 * ===== v1 的教训 =====
 * v1 用 getSharedPreferences("aplm_dl_cfg")，但 App 进程和 TikTok 进程
 * 各自有独立的 SharedPreferences 实例 —— 用户在 App 里点的开关，
 * TikTok 进程**根本读不到**。这个问题存在了很久都没人发现。
 *
 * ===== 解法 =====
 * 用一个两个进程都能读写的位置：
 *   /sdcard/Android/media/<pkg>/config.properties
 * 该目录属于 media_rw 组，普通 App 与注入进程都可达（v1 实测验证过）。
 *
 * 另外加内存缓存，避免热路径反复读磁盘。
 */
public final class Store {

    private static final String TAG = "store";
    private static final String FILE = "config.properties";

    private static volatile File file;
    private static final Properties CACHE = new Properties();
    private static volatile long cacheAt;
    /** 缓存有效期：1 秒。用户改设置后最多 1 秒生效。 */
    private static final long TTL = 1000L;

    private Store() {}

    /**
     * ★★★ v2 配置存储（最终方案）。
     *
     * ===== 为什么试了四次 =====
     * ① ctx.getPackageName()        → 注入环境返回宿主包名
     * ② /sdcard/Android/media/<pkg> → scoped storage，TikTok uid 拒绝
     * ③ /data/local/tmp/<dir>       → 目录 777 才可读（默认 755 不行）
     * ④ ctx.getExternalFilesDir()   → 指向宿主目录，App 写不进去
     *
     * ===== 正解 =====
     * 固定路径 `/data/local/tmp/aplm-shared/`，**由 root 预建并 777**。
     * 实测：`su 10321 -c cat ...` 能读通。
     *
     * 读写策略：
     *   - **读**：直接 FileInputStream（TikTok 进程 777 目录下可读）
     *   - **写**：App 进程通过 `su -c` 落盘（保证属主 root + 666），
     *          失败则退回直接写（同 uid 场景可用）
     */
    private static final String SHARED_DIR = "/data/local/tmp/aplm-shared";

    public static synchronized void init(Context ctx) {
        if (file != null) return;
        file = new File(SHARED_DIR, FILE);
        L.i(TAG, "配置文件 = " + file.getAbsolutePath()
                + " (exists=" + file.exists()
                + " readable=" + file.canRead() + ")");
        reload();
    }

    private static void reload() {
        if (file == null || !file.exists()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            CACHE.clear();
            CACHE.load(in);
            cacheAt = System.currentTimeMillis();
        } catch (Throwable t) {
            L.e(TAG, "配置重载失败", t);
        }
    }

    private static void refreshIfStale() {
        if (System.currentTimeMillis() - cacheAt > TTL) reload();
    }

    // ───────── 读写 ─────────

    public static boolean getBool(String key, boolean def) {
        refreshIfStale();
        String v = CACHE.getProperty(key);
        return v == null ? def : "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    public static String getStr(String key, String def) {
        refreshIfStale();
        String v = CACHE.getProperty(key);
        return v == null ? def : v;
    }

    public static int getInt(String key, int def) {
        try { return Integer.parseInt(getStr(key, String.valueOf(def))); }
        catch (Throwable t) { return def; }
    }

    public static synchronized void setBool(String key, boolean v) {
        setStr(key, v ? "1" : "0");
    }

    public static synchronized void setStr(String key, String v) {
        CACHE.setProperty(key, v == null ? "" : v);
        save();
    }

    /** 当前设置。地址、账号、密码留在本机，不写进备份。 */
    public static synchronized byte[] exportBytes() throws java.io.IOException {
        refreshIfStale();
        java.util.Properties copy = new java.util.Properties();
        copy.putAll(CACHE);
        copy.remove(K_DAV_URL);
        copy.remove(K_DAV_USER);
        copy.remove(K_DAV_PASS);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        copy.store(bos, "aplm-dl");
        return bos.toByteArray();
    }

    /** 用远端文件覆盖本机设置。内容不像配置就拒绝。 */
    public static synchronized void importBytes(byte[] data) throws java.io.IOException {
        if (data == null || data.length == 0 || data.length > 1024 * 1024) {
            throw new java.io.IOException("文件为空或过大");
        }
        String text = new String(data, "ISO-8859-1");
        if (text.contains("<html") || text.contains("<HTML")) {
            throw new java.io.IOException("下到的是网页，不是配置");
        }
        java.util.Properties incoming = new java.util.Properties();
        incoming.load(new java.io.ByteArrayInputStream(data));
        if (incoming.isEmpty()) throw new java.io.IOException("配置是空的");
        String url = CACHE.getProperty(K_DAV_URL, "");
        String user = CACHE.getProperty(K_DAV_USER, "");
        String pass = CACHE.getProperty(K_DAV_PASS, "");
        incoming.remove(K_DAV_URL);
        incoming.remove(K_DAV_USER);
        incoming.remove(K_DAV_PASS);
        CACHE.clear();
        CACHE.putAll(incoming);
        CACHE.setProperty(K_DAV_URL, url);
        CACHE.setProperty(K_DAV_USER, user);
        CACHE.setProperty(K_DAV_PASS, pass);
        save();
    }

    private static volatile boolean diskWarned;

    /** 共享目录可能被系统清掉：落盘前确保存在，优先直接建，失败再 su 建 + 777。 */
    private static void ensureDir(File dir) {
        if (dir == null || dir.exists()) return;
        dir.mkdirs();
        if (!dir.exists()) {
            runSu("mkdir -p '" + dir.getAbsolutePath() + "' && chmod 777 '" + dir.getAbsolutePath() + "'");
        }
    }

    private static void save() {
        if (file == null) return;
        try {
            File dir = file.getParentFile();
            ensureDir(dir);
            // 先写到临时文件
            File tmp = new File(dir, FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                CACHE.store(out, null);
            }
            diskWarned = false;
            // ★ 用 root 搬到目标位置并设权限，保证所有 uid 可读
            boolean ok = runSu("cp '" + tmp.getAbsolutePath() + "' '"
                    + file.getAbsolutePath() + "' && chmod 666 '" + file.getAbsolutePath() + "'");
            if (!ok) {
                // 没有 root 时退回直接替换（App 自用场景够用）
                if (file.exists()) file.delete();
                if (!tmp.renameTo(file)) L.w(TAG, "配置重命名失败");
            }
            try { tmp.delete(); } catch (Throwable ignored) { }
            cacheAt = System.currentTimeMillis();
        } catch (Throwable t) {
            if (!diskWarned) {
                diskWarned = true;
                L.e(TAG, "配置落盘失败", t);
            }
        }
    }

    /** 通过 su 执行命令；失败返回 false。 */
    private static boolean runSu(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            int code = p.waitFor();
            return code == 0;
        } catch (Throwable t) {
            return false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
        }
    }

    // ───────── 键名 ─────────

    public static final String K_VIDEO_CLEAN = "video_clean";
    public static final String K_ALBUM_CLEAN = "album_clean";
    public static final String K_SIM_REGION  = "sim_region";
    public static final String K_REGION_CODE = "region_code";
    public static final String K_PROBE_ON    = "probe_on";
    public static final String K_SAVE_BUTTON   = "save_button";    // 强制显示原生「保存」
    public static final String K_SHARE_PANEL   = "share_panel";    // 分享面板存封面/存头像
    public static final String K_PURIFY        = "purify";         // 净化
    public static final String K_SAVE_OVERRIDE = "save_override";  // 写盘后覆盖（历史方案）
    public static final String K_TW_DOWNLOAD   = "tw_download";    // X（Twitter）视频下载
    public static final String K_TW_PAYWALL    = "tw_paywall";     // X 去 Premium 推销
    public static final String K_TW_UNLOCK     = "tw_unlock";      // X 本地伪造「已订阅」判定（下载用）
    public static final String K_TW_CLIP       = "tw_clip";        // X 复制推文链接即下载
    public static final String K_TW_SHOW_DL    = "tw_show_dl";     // 强制显示 X 原生「下载视频」菜单项
    public static final String K_QUALITY      = "dl_quality";     // 下载清晰度：0 最高 / 1 720p / 2 最低
    public static final String K_GP_SPOOF     = "gp_spoof";       // Google 相册 Pixel XL 伪装
    public static final String K_AYU_READ     = "ayu_read";       // 自己不发已读
    public static final String K_AYU_TYPING   = "ayu_typing";     // 隐藏正在输入
    public static final String K_AYU_ONLINE   = "ayu_online";     // 隐藏在线
    public static final String K_AYU_STORY    = "ayu_story";      // 匿名看故事
    public static final String K_AYU_PROFILE  = "ayu_profile";    // 匿名看主页 / 关注的人的视频
    public static final String K_AYU_UNSENT   = "ayu_unsent";     // 撤回后留原文
    public static final String K_AYU_BUBBLE   = "ayu_bubble";     // 过期气泡继续显示
    public static final String K_AYU_FILTER   = "ayu_filter";     // 关键词过滤总开关
    public static final String K_AYU_FILTER_DM = "ayu_filter_dm"; // 旧：私聊。不再使用
    public static final String K_AYU_MASK    = "ayu_mask";        // 旧：遮罩气泡。不再使用
    public static final String K_AYU_VIDEO   = "ayu_video";       // 过滤视频
    public static final String K_AYU_LIVE    = "ayu_live";        // 过滤直播
    public static final String K_AYU_WORDS    = "ayu_words";      // 通用规则，一行一条
    public static final String K_AYU_SILENT   = "ayu_silent";     // 静默规则，命中不写日志
    public static final String K_LINK_SCRUB  = "link_scrub";     // 复制分享链接时去掉追踪参数
    public static final String K_NAME_TPL    = "name_tpl";       // X 下载文件名，空着用默认
    public static final String K_DAV_URL     = "dav_url";
    public static final String K_DAV_USER    = "dav_user";
    public static final String K_DAV_PASS    = "dav_pass";
}
