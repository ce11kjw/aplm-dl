package com.aplm123.dl2.feature.twitter;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Build;
import android.provider.MediaStore;

import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 下载并落相册（Movies/aplm-dl/）。
 *
 * 与 aplm-dl 根线不同：dl2 原本「不自己下载」—— 它把宿主的保存流程里的地址换掉，
 * 让宿主自己下（SaveOverride/DownloadAddrFix）。X 没有可复用的保存流程
 * （它的保存要么被 Premium 挡住，要么下的是带水印的中间文件），所以这一族
 * 必须自带一个下载器。
 *
 * 约束：dl2 是「零第三方依赖」线（build.sh 只链 xposed-api-82.jar），
 * 所以这里用 HttpURLConnection，不引入 OkHttp。
 */
public final class TwSave {

    private static final String TAG = "twsave";
    private static final String ALBUM = "aplm-dl";

    public interface Cb {
        void onStart(long total);
        void onProgress(long done, long total);
        void onDone(String uriOrPath);
        void onError(Throwable t);
    }

    private static volatile boolean cancelled;

    /** 悬浮球长按 → 取消。下载线程每读一块检查一次。 */
    public static void cancel() { cancelled = true; }

    public static void resetCancel() { cancelled = false; }

    private TwSave() {}

    /** 文件名：x_<statusId>_<bitrate>k.mp4 */
    public static String fileName(String statusId, int bitrate) {
        // "-" 是 TwDownload 里「还没取到」的占位值，别让它进文件名
        boolean bad = statusId == null || statusId.length() == 0 || "-".equals(statusId);
        String id = bad ? String.valueOf(System.currentTimeMillis()) : statusId;
        String br = bitrate > 0 ? String.valueOf(bitrate / 1000) : "";
        String tpl = "";
        try { tpl = Store.getStr(Store.K_NAME_TPL, ""); } catch (Throwable ignored) { }
        if (tpl == null) tpl = "";
        tpl = tpl.trim();
        String name;
        if (tpl.length() == 0) {
            name = "x_" + id + (br.length() == 0 ? "" : "_" + br + "k") + ".mp4";
        } else {
            String date = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .format(new java.util.Date());
            name = tpl.replace("{id}", id).replace("{k}", br).replace("{date}", date);
            if (!name.endsWith(".mp4") && !name.endsWith(".MP4")) name = name + ".mp4";
        }
        return name.replaceAll("[\\\\/:*?\\\"<>|\\s]+", "_");
    }

    /**
     * 同步下载（调用方自己放线程里）。
     * @param referer 传 https://x.com/ ；video.twimg.com 不校验，但带上更稳
     */
    public static String download(Context ctx, String url, String name, String referer, Cb cb) {
        HttpURLConnection c = null;
        Uri out = null;
        try {
            URL u = new URL(url);
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) aplm-dl");
            c.setRequestProperty("Referer", referer == null ? "https://x.com/" : referer);
            c.setRequestProperty("Accept", "video/mp4,*/*;q=0.8");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            long total = c.getContentLengthLong();
            if (cb != null) cb.onStart(total);

            ContentResolver cr = ctx.getContentResolver();
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + ALBUM);
                v.put(MediaStore.Video.Media.IS_PENDING, 1);
                out = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                if (out == null) throw new IllegalStateException("MediaStore insert 失败");
                OutputStream os = cr.openOutputStream(out);
                try {
                    copy(c.getInputStream(), os, total, cb);
                } finally {
                    os.close();
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Video.Media.IS_PENDING, 0);
                cr.update(out, done, null, null);
                L.i(TAG, "saved " + out + " (" + total + ")");
                if (cb != null) cb.onDone(out.toString());
                return out.toString();
            }

            // API < 29：直接写公共目录再通知媒体库
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM);
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("无法创建 " + dir);
            File f = new File(dir, name);
            FileOutputStream fo = new FileOutputStream(f);
            try {
                copy(c.getInputStream(), fo, total, cb);
            } finally {
                fo.close();
            }
            android.media.MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()}, new String[]{"video/mp4"}, null);
            L.i(TAG, "saved " + f);
            if (cb != null) cb.onDone(f.getAbsolutePath());
            return f.getAbsolutePath();
        } catch (Throwable t) {
            L.e(TAG, "下载失败", t);
            if (out != null) {
                try { ctx.getContentResolver().delete(out, null, null); } catch (Throwable ignored) { }
            }
            if (cb != null) cb.onError(t);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void copy(InputStream in, OutputStream os, long total, Cb cb) throws Exception {
        byte[] buf = new byte[65536];
        long done = 0;
        long last = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            if (cancelled) throw new IllegalStateException("已取消");
            os.write(buf, 0, n);
            done += n;
            // 每 256KB 回调一次，别把 UI 线程/日志刷爆
            if (cb != null && done - last > 262144) {
                last = done;
                cb.onProgress(done, total);
            }
        }
        if (cb != null) cb.onProgress(done, total);
    }
}
