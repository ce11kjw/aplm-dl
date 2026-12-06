package com.aplm123.dl2.feature;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

import com.aplm123.dl2.core.L;

/**
 * 下载进度通知（★ v2.7.0 新增）。
 *
 * ===== 为什么用通知而不是悬浮球 =====
 * v1（dl）那个「球上红弧 + 百分比」确实好看，但代价是要 hook 宿主每个 Activity、
 * 往 DecorView 上贴 View、还要处理切页/旋转后的重新挂载 —— 一整套生命周期问题。
 * 在 dl2 这种「一个 Feature 出问题不影响别人」的架构里，为一个进度环引入
 * 跨 Activity 的 View 管理是不划算的。
 *
 * 通知栏是系统级容器：不遮挡视频、切页不丢、锁屏也能看，且**不需要任何 View**。
 * 真要悬浮球，后面再单独做一个 Feature，不影响这条路径。
 *
 * ===== 节流 =====
 * `notify()` 是跨进程调用，每读一片（32KB）就发一次会让下载本身变慢。
 * 这里按「150ms 且进度跨 2%」双条件放行 —— 2MB 的视频大约发 20 次。
 */
final class DownloadProgress {

    private static final String TAG = "dlprog";
    private static final String CHANNEL = "aplm-dl-save";
    private static final int NOTI_ID = 0x9d12;

    private static long lastNs;
    private static int lastPct = -1;

    private DownloadProgress() {}

    static void begin(Context ctx, String name) {
        lastNs = 0L;
        lastPct = -1;
        post(ctx, name, "准备下载…", -1, true);
    }

    /** done/total 字节；total <= 0 时显示不确定态进度条。 */
    static void update(Context ctx, String name, long done, long total) {
        long now = System.nanoTime();
        int pct = total > 0 ? (int) (done * 100L / total) : -1;
        if (now - lastNs < 150_000_000L && lastPct >= 0 && pct >= 0 && pct - lastPct < 2) return;
        lastNs = now;
        lastPct = pct;
        String sub = total > 0
                ? human(done) + " / " + human(total) + "  ·  " + pct + "%"
                : human(done);
        post(ctx, name, sub, pct, true);
    }

    static void ok(Context ctx, String name, long bytes) {
        post(ctx, name, "已保存 " + human(bytes) + "  ·  Movies/aplm-dl", -1, false);
    }

    static void fail(Context ctx, String name, String why) {
        post(ctx, name, "失败：" + (why == null ? "未知" : why), -2, false);
    }

    /**
     * @param pct -1 = 不确定态；-2 = 失败（不画进度条）
     */
    private static void post(Context ctx, String title, String text, int pct, boolean ongoing) {
        try {
            Context app = ctx == null ? null : ctx.getApplicationContext();
            if (app == null) app = ctx;
            if (app == null) return;
            NotificationManager nm = (NotificationManager)
                    app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL, "保存进度", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }

            // 图标必须用 android.R —— 模块自己的 R.drawable 在宿主进程里不存在（见 Icons 注释）
            Notification.Builder b = new Notification.Builder(app, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setOngoing(ongoing)
                    .setOnlyAlertOnce(true)   // 不响不震，只改内容
                    .setShowWhen(false);
            if (pct >= 0) b.setProgress(100, pct, false);
            else if (pct == -1) b.setProgress(0, 0, true);
            nm.notify(NOTI_ID, b.build());
        } catch (Throwable t) {
            L.e(TAG, "通知发布失败", t);
        }
    }

    static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return (n / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0);
    }
}
