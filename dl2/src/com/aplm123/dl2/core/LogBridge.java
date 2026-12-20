package com.aplm123.dl2.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

/**
 * 把宿主的日志送到模块 App，**不需要 root，也不需要「所有文件访问」**。
 *
 * ===== 为什么放着文件不读，要绕一圈广播 =====
 * 宿主把日志写在它自己的 Android/data/<宿主>/files 下。别的 App 读这个目录，
 * Android 11+ 必须拿 MANAGE_EXTERNAL_STORAGE；/data/data 更要 root。
 * 两条路都在要求用户让渡权限，为了看几十行日志不值。
 *
 * 广播这条路不需要任何权限：宿主进程里本来就跑着我们的代码，
 * 让它读自己的文件、再把内容塞进一条显式广播发给模块包名就行。
 *
 * ===== 协议 =====
 *   App  → 宿主：ACTION_PULL，显式指定宿主包名，附 EXTRA_PKG
 *   宿主 → App ：ACTION_LOG，setPackage(com.aplm123.dl2)，附 EXTRA_TXT（末 N 行）
 *
 * ===== 兼容 =====
 * Android 13 起动态注册必须显式声明导出标志，否则收不到别的 App 发来的广播；
 * 这里按版本走 RECEIVER_EXPORTED，老版本沿用默认。
 */
public final class LogBridge {

    public static final String ACTION_PULL = "com.aplm123.dl2.PULL";
    public static final String ACTION_LOG = "com.aplm123.dl2.LOG";
    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_TXT = "txt";

    /** 模块自己的包名：宿主回信时显式指向它，避免被别的 App 收到。 */
    public static final String MODULE_PKG = "com.aplm123.dl2";

    /** 与 L.KEEP_LINES 统一：宿主回信给 App 的也是最新 500 行。 */
    private static final int LINES = L.KEEP_LINES;
    /** 同一进程 1 秒内只回一次：广播是导出的，防别家 App 反复拉日志（读文件+回信）。 */
    private static volatile long lastReplyAt;
    private static final int MAX_CHARS = 120_000;   // 广播 extras 走 Binder，别撑爆

    public interface Sink {
        void onLog(String pkg, String text);
    }

    private LogBridge() {}

    private static void register(Context ctx, BroadcastReceiver r, String action) {
        IntentFilter f = new IntentFilter(action);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(r, f);
            }
        } catch (Throwable t) {
            L.w("logbridge", "注册失败 " + action + ": " + t);
        }
    }

    /** 宿主进程侧：装一次，之后 App 一问一答。 */
    public static void installHost(final Context ctx) {
        if (ctx == null) return;
        try {
            register(ctx, new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    try {
                        long now = System.currentTimeMillis();
                        if (now - lastReplyAt < 1000L) return;
                        lastReplyAt = now;
                        String text = L.tail(LINES);
                        if (text == null) text = "";
                        if (text.length() > MAX_CHARS) {
                            text = text.substring(text.length() - MAX_CHARS);
                        }
                        Intent out = new Intent(ACTION_LOG);
                        out.setPackage(MODULE_PKG);
                        out.putExtra(EXTRA_PKG, ctx.getPackageName());
                        out.putExtra(EXTRA_TXT, text);
                        ctx.sendBroadcast(out);
                    } catch (Throwable t) {
                        L.w("logbridge", "回信失败: " + t);
                    }
                }
            }, ACTION_PULL);
            L.i("logbridge", "日志通道已装（宿主侧）");
        } catch (Throwable t) {
            L.w("logbridge", "宿主侧没装上: " + t);
        }
    }

    private static boolean appInstalled;

    /** App 侧：收宿主回信。用 ApplicationContext 注册一次，Activity 重建不会再挂一个。 */
    public static void installApp(Context ctx, final Sink sink) {
        if (ctx == null || appInstalled) return;
        appInstalled = true;
        register(ctx, new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i == null) return;
                String pkg = i.getStringExtra(EXTRA_PKG);
                String txt = i.getStringExtra(EXTRA_TXT);
                try { sink.onLog(pkg, txt); } catch (Throwable ignored) { }
            }
        }, ACTION_LOG);
    }

    /** App 侧：向某个宿主要一次日志。宿主没注入/没装都不会有回信。 */
    public static void pull(Context ctx, String hostPkg) {
        if (ctx == null || hostPkg == null) return;
        try {
            Intent i = new Intent(ACTION_PULL);
            i.setPackage(hostPkg);
            i.putExtra(EXTRA_PKG, hostPkg);
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }
}
