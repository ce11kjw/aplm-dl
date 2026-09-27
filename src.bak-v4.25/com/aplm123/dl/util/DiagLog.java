package com.aplm123.dl.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * 诊断日志落盘。
 *
 * 双写，两个位置各有取舍：
 *   1. Download/aplm-dl/  —— 走 MediaStore，任何文件管理器都能直接看到，
 *      无需任何权限。但只有 API 29+ 有 MediaStore.Downloads 集合。
 *   2. 宿主 files 目录     —— getExternalFilesDir，全版本可用、必定成功，
 *      但 Android 11+ 下 /sdcard/Android/data/ 不经 SAF 或 root 看不到。
 *
 * 两个都写：位置 1 给人看，位置 2 保证「一定留下了东西」并承担滚动清理。
 * 只写一个都有明显缺口 —— 1 在低版本没有，2 在无 root 机器上够不着。
 */
public final class DiagLog {

    /** 保留份数。诊断文件几十 KB，20 份约 1MB 量级，不至于占地方又够回溯。 */
    private static final int KEEP = 20;
    private static final String SUBDIR = "aplm-dl";

    private DiagLog() {}

    /** 写入结果。给 UI 展示用 —— 用户需要知道文件到底在哪。 */
    public static final class Result {
        /** 面向用户的可见路径，null 表示 MediaStore 那条路没走通。 */
        public final String publicPath;
        /** 宿主私有目录里的绝对路径，null 表示连这条也失败了。 */
        public final String privatePath;
        public final String fileName;
        public final int bytes;
        /** 两处都失败时的原因。 */
        public final String error;

        Result(String publicPath, String privatePath, String fileName, int bytes, String error) {
            this.publicPath = publicPath;
            this.privatePath = privatePath;
            this.fileName = fileName;
            this.bytes = bytes;
            this.error = error;
        }

        public boolean ok() { return publicPath != null || privatePath != null; }

        /** 给弹窗末尾贴的一行说明。 */
        public String describe() {
            if (!ok()) return "日志写入失败：" + error;
            StringBuilder b = new StringBuilder();
            if (publicPath != null) b.append("已存到 ").append(publicPath);
            if (privatePath != null) {
                if (b.length() > 0) b.append('\n');
                b.append("备份 ").append(privatePath);
            }
            return b.toString();
        }
    }

    /** 文件名带宿主与时间戳，多宿主多次导出不互相覆盖。 */
    public static String fileName(String host) {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String tag = (host == null || host.isEmpty()) ? "unknown" : host;
        int dot = tag.lastIndexOf('.');
        if (dot >= 0 && dot < tag.length() - 1) tag = tag.substring(dot + 1);
        return "diag-" + tag + "-" + stamp + ".txt";
    }

    public static Result write(Context ctx, String host, String content) {
        String name = fileName(host);
        byte[] data = content.getBytes(Charset.forName("UTF-8"));

        String pub = null, priv = null;
        StringBuilder err = new StringBuilder();

        try {
            pub = writePublic(ctx, name, data);
        } catch (Throwable t) {
            err.append("Download 目录: ").append(t.getMessage());
        }

        try {
            priv = writePrivate(ctx, name, data);
        } catch (Throwable t) {
            if (err.length() > 0) err.append(" / ");
            err.append("私有目录: ").append(t.getMessage());
        }

        return new Result(pub, priv, name, data.length,
                err.length() == 0 ? null : err.toString());
    }

    /**
     * MediaStore → Download/aplm-dl/。
     * API 28 及以下没有 Downloads 集合，直接抛出交给调用方记原因。
     */
    private static String writePublic(Context ctx, String name, byte[] data) throws IOException {
        if (Build.VERSION.SDK_INT < 29) {
            throw new IOException("需要 Android 10+");
        }
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUBDIR);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("MediaStore insert 返回 null");

        OutputStream out = cr.openOutputStream(uri);
        if (out == null) throw new IOException("openOutputStream 返回 null");
        try {
            out.write(data);
            out.flush();
        } finally {
            out.close();
        }
        v.clear();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(uri, v, null, null);
        return Environment.DIRECTORY_DOWNLOADS + "/" + SUBDIR + "/" + name;
    }

    /** 宿主 files 目录，必定可写。顺手滚动清理。 */
    private static String writePrivate(Context ctx, String name, byte[] data) throws IOException {
        File dir = logDir(ctx);
        if (dir == null) throw new IOException("getExternalFilesDir 返回 null");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("mkdirs 失败 " + dir);

        File f = new File(dir, name);
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
            out.flush();
        } finally {
            out.close();
        }
        rotate(dir);
        return f.getAbsolutePath();
    }

    public static File logDir(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        return base == null ? null : new File(base, "diag");
    }

    /** 只留最新 KEEP 份。按修改时间排，删掉尾部。 */
    private static void rotate(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= KEEP) return;
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                long d = b.lastModified() - a.lastModified();
                return d > 0 ? 1 : (d < 0 ? -1 : 0);
            }
        });
        for (int i = KEEP; i < files.length; i++) {
            // 删不掉就跳过 —— 清理失败不该让写入这件事失败
            if (!files[i].delete()) break;
        }
    }

    /** 已存的份数，给报告里自己引用。 */
    public static int savedCount(Context ctx) {
        File dir = logDir(ctx);
        if (dir == null || !dir.isDirectory()) return 0;
        File[] files = dir.listFiles();
        return files == null ? 0 : files.length;
    }
}
