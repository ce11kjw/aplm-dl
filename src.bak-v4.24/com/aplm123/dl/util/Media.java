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

import de.robv.android.xposed.XposedBridge;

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
     * 只问文件大小，不下整份：HEAD 拿不到就退化成 Range 0-0 读 Content-Range 总数。
     * 失败返回 -1。用来判断"我们的候选"和"宿主刚写进去的那份"是不是同一条流。
     */
    public static long length(String url, String referer) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestMethod("HEAD");
            // ★ v4.23：先看状态码，再看长度。
            //
            //   实测（Akamai CDN）：
            //     同一地址 HEAD → HTTP 503 + Content-Length: 280
            //                GET  → HTTP 200 + 5591303 字节（完整 MP4）
            //                Range→ HTTP 206 + Content-Range: bytes 0-0/5591303
            //
            //   280 是 Akamai 错误页的大小，但 getContentLengthLong()
            //   照样返回它 —— 旧代码 if (n > 0) return n 直接把它
            //   当成视频大小，于是 280B 的候选被选中。
            //
            //   下面的 Range 降级本来就是对的，只是被提前 return 挡住了。
            int code = c.getResponseCode();
            long n = c.getContentLengthLong();
            if (code / 100 == 2 && n > 0) return n;
            c.disconnect();
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("Range", "bytes=0-0");
            if (c.getResponseCode() == 206) {
                String cr = c.getHeaderField("Content-Range");
                if (cr != null) {
                    int i = cr.lastIndexOf('/');
                    if (i >= 0) {
                        try { return Long.parseLong(cr.substring(i + 1).trim()); }
                        catch (NumberFormatException ignored) { }
                    }
                }
            }
            return -1;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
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
            byte[] out = buf.toByteArray();
            // ★ v4.23：落盘前验一下这真是媒体文件。
            //
            //   CDN 被拒或链接过期时，返回的是一个小错误页
            //   （Akamai 503 的响应体就 280 字节）。这种东西一旦被
            //   写进相册，用户看到的就是一个“打不开的视频”。
            //   宁可这里报错、保留带水印的原件，也不给坏文件。
            if (!looksLikeMedia(out)) {
                throw new IOException("not a media file (" + out.length + "B) for " + url);
            }
            return out;
        } finally {
            c.disconnect();
        }
    }

    /**
     * 看前 12 字节判是不是常见媒体容器。
     *
     * 只认明确认识的几种，不做“看不出来就放行”——因为我们要防的
     * 就是那种看不出来的东西（HTML 错误页、JSON 报错体）。
     */
    private static boolean looksLikeMedia(byte[] b) {
        if (b == null || b.length < 12) return false;
        // MP4 / MOV / M4A：....ftyp
        if (b[4] == 0x66 && b[5] == 0x74 && b[6] == 0x79 && b[7] == 0x70) return true;
        // WebM / MKV：1A 45 DF A3
        if ((b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45
                && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) return true;
        // RIFF（WAV/AVI）
        if (b[0] == 0x52 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x46) return true;
        // JPEG：FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF) return true;
        // PNG：89 50 4E 47
        if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) return true;
        // GIF：GIF8
        if (b[0] == 0x47 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x38) return true;
        return false;
    }

    // ---------------- v1.90：流式下载 + 重试 ----------------

    /** 重试次数上限（含首次）。 */
    private static final int RETRY_MAX = 3;
    /** 重试间隔（毫秒），按次递增。 */
    private static final long[] RETRY_DELAY = {600L, 1500L};

    /**
     * 流式下载视频并直接写入 MediaStore，字节不驻留内存。
     *
     * 与 fetch() 的区别：fetch 把整份读进 byte[] 再交给 save()，
     * 大文件顶着堆上限；本方法边读边写，内存占用只与缓冲区有关（32KB）。
     *
     * 带指数退避重试：真机日志实测失败率约 33%，错误均为
     * SocketException: Software caused connection abort（CDN 连接中断）。
     * 这类瞬时故障重试即可成功；取消、超大、HTTP 4xx 不重试。
     */
    public static Uri fetchToVideo(Context ctx, String url, String referer,
                                   String name, boolean reportProgress) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < RETRY_MAX; attempt++) {
            if (attempt > 0) {
                long wait = RETRY_DELAY[Math.min(attempt - 1, RETRY_DELAY.length - 1)];
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("用户取消下载");
                }
                if (reportProgress && Progress.isCanceled()) throw new IOException("用户取消下载");
            }
            try {
                return streamOnce(ctx, url, referer, name, reportProgress);
            } catch (IOException e) {
                last = e;
                if (!retryable(e)) throw e;
                XposedBridge.log("aplm-dl/dl: 第 " + (attempt + 1) + " 次失败，"
                        + (attempt + 1 < RETRY_MAX ? "重试" : "放弃") + "：" + e);
            }
        }
        throw last == null ? new IOException("下载失败") : last;
    }

    /** 一次完整的「取流 → 写 MediaStore」。失败时清理已插入的行。 */
    private static Uri streamOnce(Context ctx, String url, String referer,
                                  String name, boolean reportProgress) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_MOVIES + "/aplm-dl");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("MediaStore insert 失败: " + name);

        boolean ok = false;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setInstanceFollowRedirects(true);

            int code = c.getResponseCode();
            if (code / 100 != 2) throw new IOException("HTTP " + code + " for " + trimUrl(url));

            long declared = c.getContentLength();
            if (reportProgress) Progress.update(0, declared);

            InputStream in = c.getInputStream();
            OutputStream out = cr.openOutputStream(uri);
            if (out == null) throw new IOException("openOutputStream 失败: " + name);

            try {
                byte[] buf = new byte[1 << 15];   // 32KB，内存占用恒定
                int n;
                long total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("file too large: " + total);
                    out.write(buf, 0, n);
                    if (reportProgress) {
                        if (Progress.isCanceled()) throw new IOException("用户取消下载");
                        Progress.update(total, declared);
                    }
                }
                out.flush();
                ok = true;
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
                try { out.close(); } catch (Throwable ignored) { }
            }

            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            return uri;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
            if (!ok) {
                // 失败时删掉已插入的行：否则相册留下空壳，且重试会再 insert 一条。
                try { cr.delete(uri, null, null); } catch (Throwable ignored) { }
            }
        }
    }

    /** 瞬时网络故障可重试；取消、超大、HTTP 4xx 不重试。 */
    private static boolean retryable(IOException e) {
        String m = e.getMessage();
        if (m == null) return false;
        if (m.contains("取消")) return false;
        if (m.contains("too large")) return false;
        if (m.startsWith("HTTP 4")) return false;
        return true;
    }

    /** 日志里只留主机与末段路径，完整 URL 太长且带时效参数。 */
    private static String trimUrl(String u) {
        if (u == null) return "-";
        try {
            int q = u.indexOf('?');
            String s = q > 0 ? u.substring(0, q) : u;
            return s.length() > 80 ? s.substring(0, 80) + "…" : s;
        } catch (Throwable t) {
            return "-";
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
