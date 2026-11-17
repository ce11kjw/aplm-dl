package com.aplm123.dl.util;

/**
 * 下载进度回调 + 进度状态单例。
 *
 * 为什么要单例：进度的产生方在后台线程（Media.fetch 的读循环），
 * 消费方有两个且互不知情 —— 悬浮球的进度环、下载卡片的百分比与速度。
 * 让它们各自持有回调会导致「卡片关掉后悬浮球不更新」这类耦合问题，
 * 所以进度写到这里，两个 UI 都从这里读。
 *
 * 全部字段 volatile：后台线程写，UI 线程读。
 */
public final class Progress {

    /** 供 Media.fetch 回调用。 */
    public interface Sink {
        /**
         * @param done  已下载字节
         * @param total 总字节；-1 表示服务端没给 Content-Length
         */
        void onProgress(long done, long total);
    }

    public static final int IDLE      = 0;
    public static final int CONNECTING = 1;   // 已发起请求，还没拿到第一个字节
    public static final int RUNNING   = 2;
    public static final int DONE      = 3;
    public static final int FAILED    = 4;
    public static final int CANCELED  = 5;

    private static volatile int state = IDLE;
    private static volatile long done;
    private static volatile long total = -1;
    /** 文件名与最终落盘路径，卡片要显示。 */
    private static volatile String fileName = "-";
    private static volatile String filePath = "-";
    private static volatile String error = "-";

    /** 取消标志。Media.fetch 的读循环每片检查一次。 */
    private static volatile boolean canceled;

    /** ★ v6.3（C3）：进度外部接收者（通知栏用）。null 表示未接。 */
    private static volatile Sink notifier;

    /** 装/卸进度外部接收者。传 null 卸掉。 */
    public static void setNotifier(Sink s) { notifier = s; }

    /** 测速用：上一次采样的时刻与字节数。 */
    private static volatile long lastSampleAt;
    private static volatile long lastSampleBytes;
    private static volatile long bytesPerSec;

    private Progress() {}

    public static synchronized void begin(String name, String path) {
        state = CONNECTING;
        done = 0;
        total = -1;
        fileName = name == null ? "-" : name;
        filePath = path == null ? "-" : path;
        error = "-";
        canceled = false;
        lastSampleAt = System.currentTimeMillis();
        lastSampleBytes = 0;
        bytesPerSec = 0;
    }

    /**
     * 更新进度并按 1 秒窗口算速度。
     * 不每次都算 —— 字节级的瞬时速度抖动太大，显示出来是乱跳的数字。
     */
    public static void update(long d, long t) {
        done = d;
        total = t;
        if (state == CONNECTING && d > 0) state = RUNNING;

        long now = System.currentTimeMillis();
        long dt = now - lastSampleAt;
        if (dt >= 1000L) {
            bytesPerSec = (d - lastSampleBytes) * 1000L / dt;
            lastSampleAt = now;
            lastSampleBytes = d;
        }
        // ★ v6.3（C3）：进度同步到通知栏。
        // 通知自己有节流（百分比变化或 700ms），这里直接转发不再判。
        // 用 notifier 而不直接引 DownloadNotify：Progress 不应依赖 Android 类型，
        // 它也被非 UI 路径使用。
        Sink n = notifier;
        if (n != null) {
            try { n.onProgress(d, t); } catch (Throwable ignored) { }
        }
    }

    public static synchronized void finish(String path) {
        state = DONE;
        if (path != null) filePath = path;
        if (total < 0) total = done;
    }

    public static synchronized void fail(String reason) {
        state = canceled ? CANCELED : FAILED;
        error = reason == null ? "-" : reason;
    }

    /** 用户点「取消下载」。读循环下一片就会抛出。 */
    public static void cancel() {
        canceled = true;
    }

    public static boolean isCanceled() { return canceled; }

    public static int state() { return state; }
    public static long done() { return done; }
    public static long total() { return total; }
    public static String fileName() { return fileName; }
    public static String filePath() { return filePath; }
    public static String error() { return error; }
    public static long speed() { return bytesPerSec; }

    /** 是否处于活动状态（悬浮球据此决定显示进度环还是「诊」）。 */
    public static boolean active() {
        return state == CONNECTING || state == RUNNING;
    }

    /** 0..1；总长未知时返回 -1，UI 应显示不确定态。 */
    public static float ratio() {
        long t = total;
        if (t <= 0) return -1f;
        float r = (float) done / (float) t;
        return r < 0f ? 0f : (r > 1f ? 1f : r);
    }

    public static int percent() {
        float r = ratio();
        return r < 0f ? 0 : (int) (r * 100);
    }

    public static String stateText() {
        switch (state) {
            case CONNECTING: return "连接中";
            case RUNNING:    return "下载中";
            case DONE:       return "已完成";
            case FAILED:     return "失败";
            case CANCELED:   return "已取消";
            default:         return "空闲";
        }
    }

    /** 人类可读的字节数。 */
    public static String humanBytes(long b) {
        if (b < 0) return "未知";
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", b / 1024d);
        if (b < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", b / 1024d / 1024);
        return String.format(java.util.Locale.US, "%.2f GB", b / 1024d / 1024 / 1024);
    }

    /** 剩余时间。速度为 0 或总长未知时返回 "--"。 */
    public static String etaText() {
        long t = total, d = done, v = bytesPerSec;
        if (t <= 0 || v <= 0 || d >= t) return "--";
        long sec = (t - d) / v;
        if (sec < 60) return sec + " 秒";
        return (sec / 60) + " 分 " + (sec % 60) + " 秒";
    }
}
