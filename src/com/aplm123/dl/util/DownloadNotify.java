package com.aplm123.dl.util;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.aplm123.dl.hooks.Diag;

/**
 * ★ v6.3（C3）：下载进度通知栏。
 *
 * 为什么需要：悬浮球只在宿主前台可见。用户点完下载切到别的 App（很常见 ——
 * TikTok 里存个视频接着刷微信），进度就完全看不见了，等回来才发现失败。
 *
 * 归属包名的处理：hook 跑在宿主进程，直接用宿主 Context 取 NotificationManager
 * 会把通知算在 TikTok 名下（图标是 TikTok，且依赖 TikTok 的通知权限）。
 * 这里用模块自己的 package context，通知就属于 com.aplm123.dl，与模块权限一致。
 *
 * 全部失败路径静默 —— 通知是锦上添花，不能因为它把下载搞挂。
 * 用户在 Android 13+ 没给模块通知权限时，这里会抛异常，直接吞掉。
 */
public final class DownloadNotify {

    private static final String TAG = "aplm-dl/notify";
    private static final String CHANNEL_ID = "aplm_dl_download";
    private static final String CHANNEL_NAME = "下载进度";
    private static final int NOTIFY_ID = 0x41504C4D;   // "APLM"

    /** 节流：进度回调是字节级的，不节流会把 NotificationManager 打爆。 */
    private static volatile long lastPushAt;
    private static volatile int lastPercent = -1;
    private static volatile boolean shown;

    private static NotificationManager nm;
    private static Context appCtx;

    private DownloadNotify() {}

    /**
     * 取模块自己的 Context 与 NotificationManager。
     * 失败（模块未安装/权限异常）时返回 null，调用方直接跳过。
     */
    private static synchronized boolean ensure(Context host) {
        if (nm != null && appCtx != null) return true;
        if (host == null) return false;
        try {
            appCtx = host.createPackageContext(Diag.MODULE_PACKAGE,
                    Context.CONTEXT_IGNORE_SECURITY | Context.CONTEXT_INCLUDE_CODE);
        } catch (Throwable t) {
            // 模块被隐藏/卸载时拿不到自己的 context —— 退回宿主 context，
            // 通知会算在宿主名下，但仍比没有强
            appCtx = host.getApplicationContext();
        }
        try {
            nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
            return true;
        } catch (Throwable t) {
            Diag.error("notifyInit", t);
            nm = null;
            return false;
        }
    }

    /** 开始：立刻挂一条不确定态通知，让用户知道下载已发起。 */
    public static void start(Context ctx, String fileName) {
        try {
            if (!ensure(ctx)) return;
            lastPushAt = 0;
            lastPercent = -1;
            shown = true;
            nm.notify(NOTIFY_ID, build(fileName, "连接中…", -1, true));
        } catch (Throwable t) {
            Diag.error("notifyStart", t);
        }
    }

    /**
     * 更新进度。节流策略：百分比每变 1% 或距上次超过 700ms 才推一次。
     * 总长未知（percent < 0）时显示不确定态，只按时间节流。
     */
    public static void update(Context ctx, int percent, long bytesPerSec) {
        try {
            if (!shown || nm == null) return;
            long now = System.currentTimeMillis();
            boolean pctChanged = percent != lastPercent;
            if (!pctChanged && now - lastPushAt < 700L) return;
            if (pctChanged && percent == lastPercent) return;
            lastPushAt = now;
            lastPercent = percent;

            String text;
            if (percent < 0) {
                text = bytesPerSec > 0
                        ? (Progress.humanBytes(bytesPerSec) + "/s")
                        : "下载中…";
            } else {
                text = percent + "%"
                        + (bytesPerSec > 0 ? "  ·  " + Progress.humanBytes(bytesPerSec) + "/s" : "");
            }
            nm.notify(NOTIFY_ID, build(Progress.fileName(), text, percent, true));
        } catch (Throwable t) {
            Diag.error("notifyUpdate", t);
        }
    }

    /** 完成：撤掉进行中的那条，换成一条可点的完成通知。 */
    public static void done(Context ctx, String savedName, String displayPath) {
        try {
            if (nm == null && !ensure(ctx)) return;
            shown = false;
            nm.cancel(NOTIFY_ID);
            Notification.Builder b = baseBuilder();
            if (b == null) return;
            b.setContentTitle("已完成")
             .setContentText(savedName == null ? "已保存" : savedName)
             .setSmallIcon(android.R.drawable.stat_sys_download_done)
             .setAutoCancel(true);
            PendingIntent pi = openIntent(displayPath);
            if (pi != null) b.setContentIntent(pi);
            nm.notify(NOTIFY_ID + 1, b.build());
        } catch (Throwable t) {
            Diag.error("notifyDone", t);
        }
    }

    /** 失败：留一条可点重试入口的失败通知。 */
    public static void fail(Context ctx, String reason) {
        try {
            if (nm == null && !ensure(ctx)) return;
            shown = false;
            nm.cancel(NOTIFY_ID);
            Notification.Builder b = baseBuilder();
            if (b == null) return;
            b.setContentTitle("下载失败")
             .setContentText(reason == null ? "未知原因" : reason)
             .setSmallIcon(android.R.drawable.stat_notify_error)
             .setAutoCancel(true);
            nm.notify(NOTIFY_ID + 2, b.build());
        } catch (Throwable t) {
            Diag.error("notifyFail", t);
        }
    }

    /** 取消：直接清掉，不留痕（用户主动取消，不需要再告知结果）。 */
    public static void cancel(Context ctx) {
        try {
            shown = false;
            if (nm != null) nm.cancel(NOTIFY_ID);
        } catch (Throwable ignored) { }
    }

    private static Notification.Builder baseBuilder() {
        if (appCtx == null) return null;
        Notification.Builder b;
        b = new Notification.Builder(appCtx, CHANNEL_ID);
        b.setOnlyAlertOnce(true);
        b.setShowWhen(false);
        b.setOngoing(false);
        return b;
    }

    private static Notification build(String fileName, String text, int percent, boolean ongoing) {
        Notification.Builder b = baseBuilder();
        if (b == null) return null;
        b.setContentTitle(fileName == null ? "aplm 下载" : fileName)
         .setContentText(text)
         .setSmallIcon(android.R.drawable.stat_sys_download)
         .setOngoing(ongoing)
         .setOnlyAlertOnce(true);
        if (percent >= 0) {
            b.setProgress(100, percent > 100 ? 100 : percent, false);
        } else {
            b.setProgress(100, 0, true);   // 不确定态
        }
        return b.build();
    }

    /** 点完成通知跳到相册/文件管理。拿不到就给 null，通知仍可点掉。 */
    private static PendingIntent openIntent(String displayPath) {
        try {
            if (appCtx == null || displayPath == null || displayPath.equals("-")) return null;
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse("content://media/external/"), "*/*");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return PendingIntent.getActivity(appCtx, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            return null;
        }
    }
}
