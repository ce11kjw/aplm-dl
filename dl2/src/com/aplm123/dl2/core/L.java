package com.aplm123.dl2.core;

import android.util.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ★★ v2 日志门面：**必须在没有 Xposed 的环境下也能工作**。
 *
 * ===== 踩过的坑（第一次启动就崩）=====
 * 原来无条件调 XposedBridge.log(...)，结果在 App 进程里抛：
 *   NoClassDefFoundError: de.robv.android.xposed.XposedBridge
 * 因为 XposedBridge 只存在于**被注入的进程**里，模块自己的 App
 * 进程没有这个类。
 * ⇒ 用反射探测一次，之后走 if 分支，零开销。
 *
 * ===== 统一格式（★ v2.7.3 收敛）=====
 *
 *   [I] aplm-dl2/share: 已注入 3 次
 *   [W] aplm-dl2/allowdl: ConvertHelper 挂载失败 | NoSuchMethodException: no such method
 *   [E] aplm-dl2/store: 配置落盘失败 | IOException: EACCES
 *   （落盘时行首再加 HH:mm:ss.SSS）
 *
 * 三条约定，都是为了"按级别一次筛全"和"不丢信息"：
 *
 * ① **级别标记一律前置**。原来 i 不带标记、w/e 的 [W]/[E] 夹在模块名后面 ——
 *    同一份日志里三个级别占三个位置，`grep '\[E\]'` 筛不全。
 *    现在 [I]/[W]/[E]/[V] 固定在行首，一个正则就能按级别切出来。
 *
 * ② **模块名保持在级别之后**（aplm-dl2/&lt;ch&gt;）。老日志里 grep
 *    `aplm-dl2/share` 的习惯不用改 —— 它仍是连续的一段。
 *
 * ③ **异常一律走尾部 ` | 类型: 消息`，不拼进正文**。原来写成
 *    `"xxx 失败: " + t`，正文长度随异常变化、类型位置不固定，堆栈还丢；
 *    现在类型固定在同一列，且 e/w 落盘时会各附一段堆栈（logcat 与
 *    XposedBridge 仍只输出单行，避免刷屏）。
 *
 * 级别语义**没有变**：i=流程信息、w=可恢复/降级、e=功能失效、v=需显式开启、
 * r=同一 key 每秒一条的限流版 info。
 */
public final class L {

    /** 日志永久只保留最新 500 行（App 副本与宿主副本一致）。 */
    public static final int KEEP_LINES = 500;

    private static final String PREFIX = "aplm-dl2/";
    private static final String LOG_TAG = "aplm-dl2";
    private static final Map<String, Boolean> VERBOSE = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

    /** XposedBridge.log 的 Method 引用；null = 不在注入环境。 */
    private static final java.lang.reflect.Method XP_LOG;
    private static final boolean HAS_XP;

    static {
        java.lang.reflect.Method m = null;
        try {
            Class<?> c = Class.forName("de.robv.android.xposed.XposedBridge");
            m = c.getMethod("log", String.class);
        } catch (Throwable ignored) {
            m = null;
        }
        XP_LOG = m;
        HAS_XP = m != null;
    }

    private L() {}

    /** 供诊断页显示：当前是否在注入环境。 */
    public static boolean hasXposed() { return HAS_XP; }

    private static void out(String s) {
        // ★ 必须先落盘再分发：XposedBridge 分支是 return 提前退出的，
        //   放在它后面会导致注入环境完全不留文件（v1 就是靠这个文件排障的）。
        toFile(s);
        if (HAS_XP) {
            try { XP_LOG.invoke(null, s); return; } catch (Throwable ignored) { }
        }
        // 不在注入环境（模块 App 自己的进程）→ 写 logcat
        Log.i(LOG_TAG, s);
    }

    // ───────── 对外五级 ─────────

    public static void i(String ch, String msg) {
        out(line("I", ch, msg, null));
    }

    public static void w(String ch, String msg) {
        out(line("W", ch, msg, null));
    }

    /** 带异常对象的 warning：正文不放异常，类型与描述统一落在尾部。 */
    public static void w(String ch, String msg, Throwable t) {
        out(line("W", ch, msg, t));
        if (t != null) toFileRaw(stack(t));
    }

    public static void e(String ch, String msg, Throwable t) {
        out(line("E", ch, msg, t));
        if (t != null) toFileRaw(stack(t));
    }

    public static void v(String ch, String msg) {
        if (!Boolean.TRUE.equals(VERBOSE.get(ch))) return;
        out(line("V", ch, msg, null));
    }

    /** 限流：同一 key 每秒最多一条。级别仍是 info —— 它只是被抑制的信息。 */
    public static void r(String ch, String key, String msg) {
        long now = System.currentTimeMillis();
        Long last = LAST.get(key);
        if (last != null && now - last < 1000L) return;
        LAST.put(key, now);
        out(line("I", ch, msg, null));
    }

    public static void setVerbose(String ch, boolean on) {
        VERBOSE.put(ch, on);
    }

    // ───────── 格式化 ─────────

    /** 拼成 `[级别] aplm-dl2/模块: 正文 | 异常类型: 异常消息`。 */
    private static String line(String level, String ch, String msg, Throwable t) {
        StringBuilder b = new StringBuilder(96);
        b.append('[').append(level).append("] ")
                .append(PREFIX).append(ch).append(": ").append(msg == null ? "" : msg);
        if (t != null) {
            b.append(" | ").append(t.getClass().getSimpleName());
            String m = t.getMessage();
            if (m != null && m.length() > 0) b.append(": ").append(m);
        }
        return b.toString();
    }

    private static final java.text.SimpleDateFormat TS =
            new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US);

    /** 落盘行首的时间（原来直接写毫秒数，人眼读不了，也看不出两条差多少）。 */
    private static String stamp() {
        synchronized (TS) { return TS.format(new java.util.Date()); }
    }

    /** 异常堆栈，最多 8 行 —— 够定位，又不至于把 1.5MB 的日志文件写爆。 */
    private static String stack(Throwable t) {
        try {
            String s = Log.getStackTraceString(t);
            if (s == null || s.length() == 0) return "";
            String[] rows = s.split("\n");
            StringBuilder b = new StringBuilder(s.length() < 1024 ? s.length() + 32 : 1024);
            int keep = Math.min(rows.length, 8);
            for (int k = 0; k < keep; k++) {
                b.append("    ").append(rows[k]).append('\n');
            }
            if (rows.length > keep) {
                b.append("    ... ").append(rows.length - keep).append(" 行\n");
            }
            return b.toString();
        } catch (Throwable x) {
            return "";
        }
    }

    /**
     * 读末 n 行。给 App 日志页和跨进程广播用（n 统一用 {@link #KEEP_LINES}=500）。
     * 从文件尾部 seek，不整文件读 —— 文件再大也不会整读卡顿。
     */
    public static String tail(int n) {
        java.io.RandomAccessFile raf = null;
        try {
            java.io.File f = pickFile();
            if (f == null || !f.exists() || !f.canRead()) return null;
            raf = new java.io.RandomAccessFile(f, "r");
            long len = raf.length();
            if (len <= 0) return "";
            int cap = (int) Math.min(len, 512 * 1024);
            byte[] buf = new byte[cap];
            raf.seek(len - cap);
            raf.readFully(buf);
            String all = new String(buf, "UTF-8");
            String[] arr = all.split("\n");
            if (arr.length <= n) return all;
            StringBuilder b = new StringBuilder();
            for (int i = arr.length - n; i < arr.length; i++) b.append(arr[i]).append('\n');
            return b.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) { }
        }
    }

    // ───────── 落盘 ─────────

    /**
     * 模块 App 的包名。宿主进程把日志副本推给它，App 读自己的私有文件——
     * 这条路上没有 root，也没有任何存储权限（原因见 LogProvider 注释）。
     */
    private static final String MODULE_PKG = "com.aplm123.dl2";

    private static final StringBuilder PEND = new StringBuilder(4096);
    private static long lastFlushAt;
    /** App 没装 / provider 被系统禁用：只试一次就放弃，别让每条日志都抛一次 */
    private static boolean sinkBroken;

    /**
     * 宿主侧把日志攒成批交给 App。
     *
     * Ctx 还没 attach 时（Application 之前那些 hook 日志）也要先攒着 ——
     * 直接丢掉的话，App 里永远看不到「已注入」这类最早的几行，
     * 而它们恰恰是判断模块有没有跑起来的关键。attach 完由 flushPending() 补推。
     */
    private static synchronized void pushToApp(String s) {
        android.content.Context c = Ctx.get();
        if (c != null && MODULE_PKG.equals(c.getPackageName())) return;  // App 自己写自己
        if (sinkBroken) return;
        PEND.append(s);
        if (c == null) {
            if (PEND.length() > 64 * 1024) PEND.setLength(0);   // 别无限攒
            return;
        }
        long now = System.currentTimeMillis();
        // 攒到 2KB 或每 400ms 推一次：Binder 调用次数比日志行数少两个数量级
        if (PEND.length() < 2048 && now - lastFlushAt < 400L) return;
        callSink(c);
    }

    /** 宿主 attach 之后补推之前攒下的行（由 Ctx.set 调用）。 */
    public static synchronized void flushPending() {
        android.content.Context c = Ctx.get();
        if (c == null || MODULE_PKG.equals(c.getPackageName()) || sinkBroken) {
            PEND.setLength(0);
            return;
        }
        if (PEND.length() == 0) return;
        callSink(c);
    }

    private static void callSink(android.content.Context c) {
        try {
            android.os.Bundle b = new android.os.Bundle();
            b.putString(LogProvider.K_TOKEN, LogProvider.TOKEN);
            b.putString(LogProvider.K_TEXT, PEND.toString());
            c.getContentResolver().call(LogProvider.URI, LogProvider.M_APPEND, null, b);
            PEND.setLength(0);
            lastFlushAt = System.currentTimeMillis();
        } catch (Throwable t) {
            // App 没装 / provider 被系统禁用：只试一次，之后不再走这条
            sinkBroken = true;
            PEND.setLength(0);
        }
    }

    /** 依次尝试可写路径：宿主自己的 files 目录 > sdcard > /data/local/tmp。 */
    private static java.io.File pickFile() {
        if (LOG_FILE != null) return LOG_FILE;
        // ★ App 自己的进程：日志就写在自己的私有目录，读它不需要任何权限、不需要 root。
        //   宿主进程里的副本由 pushToApp 投递到这里（LogProvider 落的就是这个文件）。
        android.content.Context own = Ctx.get();
        if (own != null && MODULE_PKG.equals(own.getPackageName())) {
            try {
                LOG_FILE = LogProvider.file(own);
                return LOG_FILE;
            } catch (Throwable ignored) { }
        }
        // 宿主进程：直接问它自己的 external files 目录（零权限，且天然按包名对，
        // 不用在下面那张硬编码表里逐个试）。App 读不到这里 —— 分区存储封死，
        // 所以给 App 的副本另走 LogProvider。
        if (own != null) {
            try {
                java.io.File dir = own.getExternalFilesDir(null);
                if (dir != null && dir.exists()) {
                    java.io.File f = new java.io.File(dir, "aplm-dl2.log");
                    if (f.exists() || f.createNewFile()) { LOG_FILE = f; return f; }
                }
            } catch (Throwable ignored) { }
        }
        // /data/data 只在有 root 时才有意义，留作 adb 排障兜底。
        String[] cand = {
            "/storage/emulated/0/Android/data/com.zhiliaoapp.musically/files/aplm-dl2.log",
            "/storage/emulated/0/Android/data/com.ss.android.ugc.trill/files/aplm-dl2.log",
            "/storage/emulated/0/Android/data/com.twitter.android/files/aplm-dl2.log",
            "/storage/emulated/0/Android/data/com.google.android.apps.photos/files/aplm-dl2.log",
            "/data/data/com.zhiliaoapp.musically/files/aplm-dl2.log",
            "/data/data/com.ss.android.ugc.trill/files/aplm-dl2.log",
            "/data/data/com.twitter.android/files/aplm-dl2.log",
            "/data/data/com.google.android.apps.photos/files/aplm-dl2.log",
            "/data/local/tmp/aplm-dl2.log"
        };
        for (String c : cand) {
            try {
                java.io.File f = new java.io.File(c);
                java.io.File p = f.getParentFile();
                if (p != null && !p.exists()) continue;
                if (f.exists() || f.createNewFile()) { LOG_FILE = f; return f; }
            } catch (Throwable ignored) { }
        }
        LOG_FILE = new java.io.File(cand[cand.length - 1]);
        return LOG_FILE;
    }

    private static volatile java.io.File LOG_FILE;

    /** 落盘一行（带时间戳）。探针类日志不落盘。 */
    private static void toFile(String s) {
        if (s == null || s.contains("[探]")) return;
        toFileRaw(stamp() + " " + s + '\n');
    }

    /**
     * 落盘原始片段（不加时间戳）—— 堆栈续行用它。
     * 走同一个 1.5MB 上限检查，日志文件不会被堆栈写爆。
     */
    private static final java.util.concurrent.atomic.AtomicInteger WRITES =
            new java.util.concurrent.atomic.AtomicInteger();

    private static void toFileRaw(String s) {
        if (s == null || s.length() == 0 || s.contains("[探]")) return;
        // ① 推给模块 App（它写自己私有目录，App 侧直接可读）
        pushToApp(s);
        // ② 本地留一份：宿主自己的 external files，广播通道仍读它，
        //    adb / 文件管理器也能直接看
        try {
            java.io.File f = pickFile();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f, true);
            fo.write(s.getBytes("UTF-8"));
            fo.close();
            // 定期裁到最新 500 行（而不是超 1.5MB 整文件删掉 —— 那样日志会全丢）
            if ((WRITES.incrementAndGet() & 31) == 0 || f.length() > 64 * 1024) {
                trimToLastLines(f, KEEP_LINES);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * 把文件裁到只保留最新 keep 行（永久存储，不删除整文件）。
     * 从尾部往前数 keep 个换行定位切点，再写临时文件原子替换；
     * 失败时退化为原地覆写。任何异常都吞掉，绝不影响主流程。
     */
    public static synchronized void trimToLastLines(java.io.File f, int keep) {
        if (f == null || keep <= 0 || !f.exists()) return;
        java.io.RandomAccessFile raf = null;
        try {
            long len = f.length();
            if (len <= 0) return;
            raf = new java.io.RandomAccessFile(f, "r");
            boolean endsNl = false;
            raf.seek(len - 1);
            endsNl = raf.read() == '\n';
            long pos = endsNl ? len - 2 : len - 1;
            int nl = 0;
            long cut = 0;
            byte[] buf = new byte[8192];
            outer:
            while (pos >= 0) {
                int chunk = (int) Math.min(buf.length, pos + 1);
                long start = pos - chunk + 1;
                raf.seek(start);
                raf.readFully(buf, 0, chunk);
                for (int i = chunk - 1; i >= 0; i--) {
                    if (buf[i] == '\n') {
                        nl++;
                        if (nl >= keep) {
                            cut = start + i + 1;
                            break outer;
                        }
                    }
                }
                pos = start - 1;
            }
            if (cut <= 0) return;          // 行数不超过 keep，无需裁
            long remain = len - cut;
            if (remain > 4L * 1024 * 1024) remain = 4L * 1024 * 1024;
            byte[] keepBytes = new byte[(int) remain];
            raf.seek(cut);
            int read = 0;
            while (read < remain) {
                int r = raf.read(keepBytes, read, (int) (remain - read));
                if (r <= 0) break;
                read += r;
            }
            raf.close();
            raf = null;
            java.io.File tmp = new java.io.File(f.getAbsolutePath() + ".trim");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false);
            try {
                fo.write(keepBytes, 0, read);
                fo.flush();
            } finally {
                try { fo.close(); } catch (Throwable ignored) { }
            }
            if (!tmp.renameTo(f)) {
                // 某些文件系统不支持 rename 覆盖：原地覆写
                java.io.FileOutputStream fo2 = new java.io.FileOutputStream(f, false);
                try {
                    fo2.write(keepBytes, 0, read);
                    fo2.flush();
                } finally {
                    try { fo2.close(); } catch (Throwable ignored) { }
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) { }
        }
    }
}
