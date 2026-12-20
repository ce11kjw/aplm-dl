package com.aplm123.dl2.core;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 日志接收端（跑在**模块 App 自己的进程**里）。
 *
 * ===== 为什么不改「日志路径」就完事 =====
 * 宿主（TikTok / X）把日志写在自己目录下：
 *   /storage/emulated/0/Android/data/<宿主>/files/aplm-dl2.log
 * 这个路径别的 App 读不到 —— Android 11+ 把 Android/data/<其他应用> 从
 * 文件系统和 SAF 里一起封死，给 MANAGE_EXTERNAL_STORAGE 也没用。
 * /data/data/<宿主> 更不用说，那是 root 的事。
 *
 * 唯一不需要 root、也不需要任何存储授权的走法：**让写入发生在 App 自己身上**。
 * 宿主进程里跑着我们的代码，它把日志通过 ContentProvider.call 交给 App，
 * App 写进 getFilesDir()/aplm-dl2.log —— App 读自己的私有文件，天然可读。
 *
 * ===== 为什么是 call 不是 insert =====
 * 日志是持续追加的高频小写入。insert 每次都要走一遍 URI/表语义；
 * call 只传一个 Bundle，省一次 Uri 解析，且能一次带一批文本。
 *
 * ===== 安全 =====
 * exported 是必须的（宿主是另一个 uid，不然调不到）。busy 的做法是加
 * signature 权限，可宿主不可能有我们的签名，所以用固定 token 挡一下
 * 随手乱灌日志的第三方 App —— 这里本来也只接收纯文本，风险可控。
 */
public final class LogProvider extends ContentProvider {

    public static final String AUTHORITY = "com.aplm123.dl2.logsink";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);

    /** 宿主侧与这里必须一致；不是密钥，只是防误写/乱灌。 */
    public static final String TOKEN = "aplm-dl2-sink-v1";
    public static final String M_APPEND = "append";
    public static final String K_TOKEN = "t";
    public static final String K_TEXT = "x";

    /** 追加写入次数计数：每 32 次或文件超 64KB 就裁到最新 500 行。 */
    private static int writes;

    public static File file(Context ctx) {
        return new File(ctx.getFilesDir(), "aplm-dl2.log");
    }

    @Override public boolean onCreate() {
        // 启动时先把历史遗留的超长文件裁到最新 500 行（只做一次）
        try {
            Context ctx = getContext();
            if (ctx != null) L.trimToLastLines(file(ctx), L.KEEP_LINES);
        } catch (Throwable ignored) { }
        return true;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!M_APPEND.equals(method) || extras == null) return null;
        if (!TOKEN.equals(extras.getString(K_TOKEN))) return null;
        String text = extras.getString(K_TEXT);
        if (text == null || text.length() == 0) return null;
        Context ctx = getContext();
        if (ctx == null) return null;
        append(ctx, text);
        return null;
    }

    private static synchronized void append(Context ctx, String text) {
        File f = file(ctx);
        FileOutputStream fo = null;
        try {
            fo = new FileOutputStream(f, true);
            fo.write(text.getBytes("UTF-8"));
            fo.flush();
        } catch (Throwable ignored) {
        } finally {
            if (fo != null) try { fo.close(); } catch (Throwable ignored) { }
        }
        // 永久只保留最新 500 行：定期裁切，绝不整文件删除
        try {
            if ((++writes & 31) == 0 || f.length() > 64 * 1024) {
                L.trimToLastLines(f, L.KEEP_LINES);
            }
        } catch (Throwable ignored) { }
    }

    // ── ContentProvider 抽象方法：日志只走 call，其余一律不支持 ──
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public android.database.Cursor query(Uri uri, String[] p, String s,
                                                   String[] a, String o) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    @Override public String getType(Uri uri) { return null; }
}
