package com.aplm123.dl.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import com.aplm123.dl.util.Progress;

/** 下载 + 写入相册。CDN 要 Referer 才给内容，直接裸请求会 403。 */
public final class Media {
    private Media() {}

    private static final String UA =
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36";
    private static final int TIMEOUT = 20000;
    // ponytail: 单次全量读进内存，短视频/实况够用；长视频要改流式转存临时文件
    private static final int MAX_BYTES = 200 * 1024 * 1024;

    /**
     * 只问文件总长，不下整份：小段 GET 读 Content-Range 的总数（HEAD 不可信，
     * TikTok CDN 会回拒绝页）。失败返回 -1。用来判断"我们的候选"与"宿主刚写进去
     * 的那份"是不是同一条流。
     */
    public static long length(String url, String referer) {
        HttpURLConnection c = null;
        try {
            // 小段 GET：总长在 Content-Range 里（bytes 0-1023/TOTAL）。
            // ❌ 原先用 HEAD，TikTok CDN 回的是拒绝页 —— 真机所有候选都算出
            //    280/282B，被"小于 20KB 视为不可用"全部否掉，于是视频从来没
            //    被覆写过，水印一直留着（v1.61~1.66 的错判）。
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("Range", "bytes=0-1023");
            int code = c.getResponseCode();
            String cr = c.getHeaderField("Content-Range");
            if (cr != null) {
                int i = cr.lastIndexOf('/');
                if (i >= 0) {
                    try {
                        long total = Long.parseLong(cr.substring(i + 1).trim());
                        if (total > 0) return total;
                    } catch (NumberFormatException ignored) { }
                }
            }
            long cl = c.getContentLengthLong();
            // 206 时 Content-Length 只是这一段的长度，不能当总长
            if (code == 200 && cl > 0) return cl;
            return -1;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }

    /** 一次试探的结果：状态码、类型、声明长度、错误体摘要。 */
    public static final class Probe {
        public int code = -1;
        public String type = "-";
        public long len = -1;
        public String body = "-";
        public String brief() {
            return "HTTP " + code + " · " + (len >= 0 ? len + "B" : "长度未知") + " · " + type;
        }
    }

    /** GET 前 512 字节拿状态码/类型/总长与错误体，不下整份文件。 */
    public static Probe probe(String url, String referer) {
        Probe r = new Probe();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("Range", "bytes=0-511");
            r.code = c.getResponseCode();
            String ct = c.getHeaderField("Content-Type");
            if (ct != null) r.type = ct;
            // 总长以 Content-Range 为准；206 的 Content-Length 只是分段长
            String cr = c.getHeaderField("Content-Range");
            long cl = c.getContentLengthLong();
            if (cr == null && r.code == 200 && cl > 0) r.len = cl;
            if (cr != null) {
                int i = cr.lastIndexOf('/');
                if (i >= 0) { try { r.len = Long.parseLong(cr.substring(i + 1).trim()); } catch (Throwable ignored) { } }
            }
            java.io.InputStream in = r.code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
            if (in != null) {
                try {
                    byte[] buf = new byte[512];
                    int n = in.read(buf);
                    if (n > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < n; i++) {
                            int ch = buf[i] & 0xff;
                            sb.append(ch >= 32 && ch < 127 ? (char) ch : ' ');
                        }
                        r.body = sb.toString().replaceAll(" +", " ").trim();
                        if (r.body.length() > 200) r.body = r.body.substring(0, 200);
                    }
                } finally { try { in.close(); } catch (Throwable ignored) { } }
            }
        } catch (Throwable t) {
            r.body = "请求异常 " + t.getClass().getSimpleName() + " " + String.valueOf(t.getMessage());
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
        return r;
    }

    /** 不报进度的老签名。音乐/封面/图集这类小文件用它，6 个调用点不必全改。 */
    public static byte[] fetch(String url, String referer) throws IOException {
        return fetch(url, referer, false);
    }

    /**
     * @param reportProgress 是否把进度写进 Progress 单例。
     *        只有"主体文件"该报 —— 图集里每张图都报会让百分比来回跳。
     */
    public static byte[] fetch(String url, String referer, boolean reportProgress)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new IOException("HTTP " + code + " for " + url);

            // 服务端没给 Content-Length 时是 -1，进度只能显示不确定态
            long declared = c.getContentLength();
            if (reportProgress) Progress.update(0, declared);

            InputStream in = c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream(1 << 16);
            byte[] tmp = new byte[1 << 15];
            int n;
            long total = 0;
            while ((n = in.read(tmp)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("file too large: " + total);
                buf.write(tmp, 0, n);
                if (reportProgress) {
                    // 每片都检查取消 —— 大文件下用户点了取消要立刻停，
                    // 而不是等整个文件下完
                    if (Progress.isCanceled()) throw new IOException("用户取消下载");
                    Progress.update(total, declared);
                }
            }
            in.close();
            return buf.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    /** 存视频到 Movies/aplm-dl/ */
    public static Uri saveVideo(Context ctx, String name, byte[] data) throws IOException {
        return save(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                Environment.DIRECTORY_MOVIES, name, "video/mp4", data);
    }

    /** 存音频到 Music/aplm-dl/。音乐用 mp3 容器，别塞进 Movies。 */
    public static Uri saveAudio(Context ctx, String name, byte[] data) throws IOException {
        return save(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                Environment.DIRECTORY_MUSIC, name, "audio/mpeg", data);
    }

    /** 存图片到 Pictures/aplm-dl/ */
    public static Uri saveImage(Context ctx, String name, String mime, byte[] data)
            throws IOException {
        return save(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                Environment.DIRECTORY_PICTURES, name, mime, data);
    }

    /**
     * 实况：合成 Motion Photo 后按图片入库，相册即可识别为实况。
     * 合成失败（如非 JPEG 封面）时回退成图 + 视频两个文件，不让整个保存失败。
     */
    public static void saveLivePhoto(Context ctx, String base, byte[] jpeg, byte[] mp4)
            throws IOException {
        try {
            ByteArrayOutputStream mp = new ByteArrayOutputStream(jpeg.length + mp4.length + 512);
            MotionPhoto.write(mp, jpeg, mp4);
            saveImage(ctx, base + ".jpg", "image/jpeg", mp.toByteArray());
        } catch (IOException e) {
            saveImage(ctx, base + ".jpg", "image/jpeg", jpeg);
            saveVideo(ctx, base + ".mp4", mp4);
            throw new IOException("Motion Photo 合成失败，已分开保存", e);
        }
    }

    private static Uri save(Context ctx, Uri collection, String dir,
                            String name, String mime, byte[] data) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/aplm-dl");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = cr.insert(collection, v);
        if (uri == null) throw new IOException("MediaStore insert 失败: " + name);
        try {
            OutputStream out = cr.openOutputStream(uri);
            if (out == null) throw new IOException("openOutputStream 失败: " + name);
            try {
                out.write(data);
                out.flush();
            } finally {
                out.close();
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, v, null, null);
        } catch (IOException e) {
            // v1.40：写入失败必须删行 —— 否则 IS_PENDING 一直是 1，
            // 目录里留下 .pending-<ts>-<名字> 的半成品，相册显示"文件损坏"。
            try { cr.delete(uri, null, null); } catch (Throwable ignored) { }
            throw e;
        }
        return uri;
    }
}
