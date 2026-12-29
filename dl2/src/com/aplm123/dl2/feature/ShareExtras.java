package com.aplm123.dl2.feature;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import com.aplm123.dl2.core.L;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/**
 * 分享面板的扩展动作：下载音乐 / 视频信息 / 插眼 / 插眼列表 / 画质诊断 / 打开模块设置。
 *
 * 全部字段都靠反射取，取不到就降级返回占位串 —— 绝不让宿主 UI 崩。
 */
public final class ShareExtras {

    private static final String TAG = "extras";
    private static final String PIN_FILE = "/data/local/tmp/aplm-shared/pins.txt";

    private ShareExtras() { }

    // ───────── 音乐 ─────────

    /** Music.playUrl → UrlModel */
    private static Object musicUrlModel(Object aweme) {
        try {
            Object music = call(aweme, "getMusic");
            if (music == null) return null;
            Object m = call(music, "getPlayUrl");
            if (m != null) return m;
            return field(music, "playUrl");
        } catch (Throwable t) {
            return null;
        }
    }

    public static String musicName(Object aweme) {
        try {
            Object music = call(aweme, "getMusic");
            if (music == null) return "music";
            String n = str(call(music, "getMusicName"));
            String a = str(call(music, "getAuthorName"));
            if (n == null || n.length() == 0) n = "music";
            return (a == null || a.length() == 0) ? n : (a + " - " + n);
        } catch (Throwable t) {
            return "music";
        }
    }

    /** 保存背景音乐到 Music/aplm-dl。 */
    public static boolean saveMusic(Context ctx, final Object aweme) {
        final Object um = musicUrlModel(aweme);
        if (um == null) return false;
        final String url = firstUrl(um);
        if (url == null) return false;
        final String name = safeFileName(musicName(aweme)) + "_" + System.currentTimeMillis() + ".mp3";

        new Thread(new Runnable() {
            @Override public void run() {
                InputStream in = null;
                Uri uri = null;
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL(url).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(60000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TikTok");
                    c.connect();
                    if (c.getResponseCode() != 200) return;
                    in = c.getInputStream();

                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg");
                    cv.put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/aplm-dl");
                    if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.Audio.Media.IS_PENDING, 1);

                    Context app = CtxHolder.get();
                    if (app == null) return;
                    uri = app.getContentResolver().insert(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) return;
                    OutputStream os = app.getContentResolver().openOutputStream(uri);
                    if (os == null) return;
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    os.flush();
                    os.close();
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues done = new ContentValues();
                        done.put(MediaStore.Audio.Media.IS_PENDING, 0);
                        app.getContentResolver().update(uri, done, null, null);
                    }
                    L.i(TAG, "音乐已保存 " + name);
                } catch (Throwable t) {
                    L.e(TAG, "保存音乐失败", t);
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable ignored) { }
                }
            }
        }, "aplm-dl-music").start();
        return true;
    }

    /**
     * 下载无水印视频到 Movies/aplm-dl（★ v2.6.9 新增）。
     *
     * ===== 为什么这次能成，而 v2.3.9 那个「下载视频」按钮不能 =====
     * 那次借的是宿主自己的下载器，输出落在
     * `Android/data/<包名>/files/share/out/null.mp4` —— 私有目录 + 空文件名，
     * 相册里当然找不到，用户看到的就是"点了没反应"（2026-11-30 据此要求删掉）。
     *
     * 这里跟 saveMusic 走同一条**已验证**的路：自己 HttpURLConnection 拉字节，
     * insert 进 MediaStore 的 Video 表 + RELATIVE_PATH，落点是真·相册目录。
     * 失败时把 pending 行删掉 —— 否则相册里会留一个打不开的占位。
     */
    public static boolean saveVideo(final Context ctx, final Object aweme) {
        return saveVideo(ctx, aweme, false);
    }

    /**
     * @param small true = 省流档（playAddrLowbr），false = 原画（无水印地址优先）
     */
    public static boolean saveVideo(final Context ctx, final Object aweme, final boolean small) {
        final Object um = videoUrlModel(aweme, small);
        if (um == null) return false;
        final String url = firstUrl(um);
        if (url == null) return false;

        final String realId = awemeId(aweme);
        final String name = videoFileName(aweme, small);
        final String hAuthor = authorName(aweme);
        final String hDesc = str(call(aweme, "getDesc"));

        new Thread(new Runnable() {
            @Override public void run() {
                InputStream in = null;
                Uri uri = null;
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL(url).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(120000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TikTok");
                    c.connect();
                    if (c.getResponseCode() != 200) {
                        int code = c.getResponseCode();
                        L.w(TAG, "saveVideo HTTP " + code);   // L.e 是三参签名
                        DownloadProgress.fail(ctx, name, "HTTP " + code);
                        return;
                    }
                    in = c.getInputStream();
                    final long total = c.getContentLength();   // 服务端不给就是 -1
                    DownloadProgress.begin(ctx, name);

                    Context app = CtxHolder.get();
                    if (app == null) return;

                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/aplm-dl");
                    if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.Video.Media.IS_PENDING, 1);

                    uri = app.getContentResolver().insert(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) return;
                    OutputStream os = app.getContentResolver().openOutputStream(uri);
                    if (os == null) return;
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    long written = 0;   // 不能叫 done —— 下面 ContentValues done 会撞名
                    while ((n = in.read(buf)) > 0) {
                        if (DownloadProgress.cancelled()) {
                            throw new java.io.IOException("已取消");
                        }
                        os.write(buf, 0, n);
                        written += n;
                        DownloadProgress.update(ctx, name, written, total);
                    }
                    os.flush();
                    os.close();
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues done = new ContentValues();
                        done.put(MediaStore.Video.Media.IS_PENDING, 0);
                        app.getContentResolver().update(uri, done, null, null);
                    }
                    L.i(TAG, "视频已保存 " + name);
                    DownloadProgress.ok(ctx, name, written);
                    if (realId != null && realId.length() > 0) DoneLog.add(realId);
                    HistoryLog.add(hAuthor, hDesc);
                } catch (Throwable t) {
                    L.e(TAG, "保存视频失败", t);
                    if (!DownloadProgress.cancelled() && !"已取消".equals(t.getMessage())) {
                        DownloadProgress.fail(ctx, name, String.valueOf(t.getMessage()));
                    }
                    try {
                        if (uri != null) {
                            Context app = CtxHolder.get();
                            if (app != null) app.getContentResolver().delete(uri, null, null);
                        }
                    } catch (Throwable ignored) { }
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable ignored) { }
                }
            }
        }, "aplm-dl-video").start();
        return true;
    }

    /**
     * 文件名模板：`作者_文案前12字_时间戳.mp4`（★ v2.7.0）。
     *
     * 原来是 `aplm_<awemeId>.mp4` —— 相册里一排数字 ID，事后根本分不清哪条是哪条。
     * 取作者名与文案前缀，再交给 safeFileName 清掉 `/ : * ? " < > |` 和空格。
     * 总长夹到 80 字符：某些文件系统/相册对超长名会直接存失败。
     */
    private static String videoFileName(Object aweme, boolean small) {
        StringBuilder b = new StringBuilder();
        String author = authorName(aweme);
        if (author != null && author.length() > 0 && !"-".equals(author)) {
            b.append(author).append('_');
        }
        String desc = str(call(aweme, "getDesc"));
        if (desc != null) {
            String d = desc.replaceAll("[#@\\s]+", " ").trim();
            if (d.length() > 12) d = d.substring(0, 12);
            if (d.length() > 0) b.append(d).append('_');
        }
        if (b.length() == 0) b.append("aplm_");
        b.append(new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(new java.util.Date()));
        if (small) b.append("_low");   // 同一条两档都存时，文件名能分清
        String safe = safeFileName(b.toString());
        if (safe.length() > 80) safe = safe.substring(0, 80);
        return safe + ".mp4";
    }

    /**
     * 图集（多图作品）全部保存到 Pictures/aplm-dl（★ v2.7.0）。
     *
     * 地址优先取 displayImageNoWatermark —— 与 ImageWmSwap 用的是同一个字段：
     * 那个 Feature 已经把宿主三个带水印字段都指到它，这里顺着读就拿到干净地址。
     * 取不到才回落 displayImage（没被 swap 时至少能存下来）。
     *
     * @return 识别到的图片张数（0 = 这不是图集 / 字段读不到）
     */
    public static int saveAlbum(final Context ctx, Object aweme) {
        Object info = field(aweme, "photoModeImageInfo");
        if (info == null) info = call(aweme, "getPhotoModeImageInfo");
        if (info == null) return 0;

        Object list = null;
        for (String g : new String[]{"getImageList", "getPhotoModeImageList"}) {
            list = call(info, g);
            if (list instanceof List && !((List<?>) list).isEmpty()) break;
        }
        if (!(list instanceof List)) return 0;

        final java.util.ArrayList<Object> models = new java.util.ArrayList<Object>();
        for (Object it : (List<?>) list) {
            if (it == null) continue;
            Object um = field(it, "displayImageNoWatermark");
            if (um == null) um = call(it, "getDisplayImageNoWatermark");
            if (um == null) um = field(it, "displayImage");
            if (um == null) um = call(it, "getDisplayImage");
            if (um != null) models.add(um);
        }
        if (models.isEmpty()) return 0;

        final String base = awemeId(aweme);
        final String hAuthor = authorName(aweme);
        final String hDesc = str(call(aweme, "getDesc"));
        new Thread(new Runnable() {
            @Override public void run() {
                int ok = 0;
                for (int i = 0; i < models.size(); i++) {
                    try {
                        String n = (base == null || base.length() == 0 ? "album" : base) + "_" + (i + 1);
                        ExtraAssets.saveUrlModel(models.get(i), n + ".jpg", n);
                        ok++;
                    } catch (Throwable t) {
                        L.e(TAG, "图集第 " + i + " 张失败", t);
                    }
                }
                L.i(TAG, "图集已保存 " + ok + "/" + models.size());
                if (ok > 0) HistoryLog.add(hAuthor, hDesc + "（图集 " + ok + "）");
            }
        }, "aplm-dl-album").start();
        return models.size();
    }

    /** 无水印直链（供「视频信息」的一键复制用）。 */
    static String videoDirectUrl(Object aweme) {
        Object um = videoUrlModel(aweme);
        return um == null ? null : firstUrl(um);
    }

    /** 作品 ID。去重、插眼、历史都要它，抽出来避免三处各写一遍反射。 */
    static String awemeId(Object aweme) {
        return str(call(aweme, "getAwemeId", "getAid"));
    }

    /** 无水印地址优先，回落 playAddr —— TikTok 的 playAddr 本身不带水印。 */
    private static Object videoUrlModel(Object aweme) {
        return videoUrlModel(aweme, false);
    }

    private static Object videoUrlModel(Object aweme, boolean small) {
        Object video = call(aweme, "getVideo");
        if (video == null) return null;
        if (small) {
            // 省流档：playAddrLowbr 是宿主自己的低码率那一路。
            // 取不到就退回原画流程 —— "省流"失败成"下载失败"更糟。
            Object low = field(video, "playAddrLowbr");
            if (low == null) low = call(video, "getPlayAddrLowbr");
            if (low != null) return low;
        }
        Object um = field(video, "downloadNoWatermarkAddr");
        if (um == null) um = call(video, "getDownloadNoWatermarkAddr");
        if (um == null) um = field(video, "playAddr");
        if (um == null) um = call(video, "getPlayAddr");
        return um;
    }

    // ───────── 视频信息 / 画质诊断 ─────────

    public static String infoText(Object aweme) {
        StringBuilder sb = new StringBuilder();
        sb.append("作品\t").append(str(call(aweme, "getAwemeId", "getAid"))).append('\n');
        sb.append("作者\t").append(authorName(aweme)).append('\n');
        String desc = str(call(aweme, "getDesc"));
        if (desc != null && desc.length() > 0) {
            sb.append("文案\t").append(desc.length() > 120 ? desc.substring(0, 120) + "…" : desc).append('\n');
        }
        sb.append("音乐\t").append(musicName(aweme)).append('\n');

        Object video = call(aweme, "getVideo");
        if (video != null) {
            sb.append("时长\t").append(seconds(call(video, "getDuration"))).append('\n');
            sb.append("画面\t").append(dim(video, "width", "getWidth"))
                    .append(" × ").append(dim(video, "height", "getHeight")).append('\n');
            sb.append("档次\t").append(str(field(video, "ratio"))).append('\n');
        }
        Object st = call(aweme, "getStatistics");
        if (st != null) {
            sb.append("数据\t赞 ").append(str(call(st, "getDiggCount")))
                    .append("  评 ").append(str(call(st, "getCommentCount")))
                    .append("  转 ").append(str(call(st, "getShareCount"))).append('\n');
        }
        return sb.toString();
    }

    /** 画质诊断：各地址源的域名标识 + 码率档位。 */
    public static String diagnoseText(Object aweme) {
        StringBuilder sb = new StringBuilder();
        Object video = call(aweme, "getVideo");
        if (video == null) return "拿不到 video";
        addUrl(sb, "无水印", field(video, "downloadNoWatermarkAddr"), call(video, "getDownloadNoWatermarkAddr"));
        addUrl(sb, "下载址", field(video, "downloadAddr"), call(video, "getDownloadAddr"));
        addUrl(sb, "播放址", field(video, "playAddr"), call(video, "getPlayAddr"));

        try {
            Object list = call(video, "getBitRate");
            if (list instanceof List) {
                List<?> l = (List<?>) list;
                sb.append("\n码率档 ").append(l.size()).append(" 个\n");
                for (int i = 0; i < Math.min(l.size(), 6); i++) {
                    Object b = l.get(i);
                    sb.append("  ").append(str(field(b, "gearName")))
                            .append("  ").append(str(field(b, "bitRate"))).append(" bps\n");
                }
            }
        } catch (Throwable ignored) { }
        return sb.toString();
    }

    private static void addUrl(StringBuilder sb, String label, Object a, Object b) {
        Object um = a != null ? a : b;
        if (um == null) { sb.append(label).append("\tnull\n"); return; }
        String u = firstUrl(um);
        sb.append(label).append("\t").append(cdnTag(u)).append('\n');
    }

    /** 从 URL 里抽出 tos-xxx 这一段，方便对照水印源。 */
    static String cdnTag(String url) {
        if (url == null) return "null";
        int i = url.indexOf("tos-");
        if (i >= 0) {
            int j = i;
            while (j < url.length() && url.charAt(j) != '/' && url.charAt(j) != '?') j++;
            return url.substring(i, Math.min(j, i + 32));
        }
        return "其它";
    }

    // ───────── 插眼 ─────────

    public static boolean pin(Object aweme) {
        try {
            String id = str(call(aweme, "getAwemeId", "getAid"));
            String desc = str(call(aweme, "getDesc"));
            if (id == null) return false;
            File f = new File(PIN_FILE);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(f, true);
            out.write((id + "\t" + (desc == null ? "" : desc.replace('\n', ' ')) + "\t"
                    + System.currentTimeMillis() + "\n").getBytes("UTF-8"));
            out.close();
            L.i(TAG, "已插眼 " + id);
            return true;
        } catch (Throwable t) {
            L.e(TAG, "插眼失败", t);
            return false;
        }
    }

    public static String pinsText() {
        File f = new File(PIN_FILE);
        if (!f.exists()) return "还没有插眼记录";
        List<String> lines = new ArrayList<String>();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String s;
            while ((s = r.readLine()) != null) lines.add(s);
        } catch (Throwable t) {
            return "读取失败: " + t;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        if (lines.isEmpty()) return "还没有插眼记录";
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, lines.size() - 15);
        sb.append("共 ").append(lines.size()).append(" 条，最近：\n\n");
        for (int i = lines.size() - 1; i >= from; i--) {
            String[] p = lines.get(i).split("\t");
            sb.append(p.length > 1 && p[1].length() > 0 ? p[1] : p[0]).append('\n');
        }
        return sb.toString();
    }

    // ───────── 模块设置 ─────────

    public static boolean openSettings(Context ctx) {
        try {
            Intent i = new Intent();
            i.setClassName("com.aplm123.dl2", "com.aplm123.dl2.ui.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            L.e(TAG, "打开模块设置失败", t);
            return false;
        }
    }

    // ───────── 反射小工具 ─────────

    /** 宽/高：字段 → getter，都拿不到就显示 - */
    private static String dim(Object video, String field, String getter) {
        try {
            Object v = field(video, field);
            if (v != null && !"0".equals(String.valueOf(v))) return String.valueOf(v);
        } catch (Throwable ignored) { }
        try {
            Object v = call(video, getter);
            if (v != null && !"0".equals(String.valueOf(v))) return String.valueOf(v);
        } catch (Throwable ignored) { }
        return "-";
    }

    private static Object call(Object target, String... names) {
        if (target == null) return null;
        for (String n : names) {
            try {
                Object v = XposedHelpers.callMethod(target, n);
                if (v != null) return v;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Object field(Object target, String name) {
        if (target == null) return null;
        try {
            return XposedHelpers.getObjectField(target, name);
        } catch (Throwable ignored) { }
        return null;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String authorName(Object aweme) {
        try {
            Object u = call(aweme, "getAuthor");
            if (u == null) return "-";
            String n = str(call(u, "getNickname"));
            return n == null ? "-" : n;
        } catch (Throwable t) {
            return "-";
        }
    }

    private static String seconds(Object ms) {
        try {
            long v = Long.parseLong(String.valueOf(ms));
            return (v / 1000) + " 秒";
        } catch (Throwable t) {
            return "-";
        }
    }

    static String firstUrl(Object urlModel) {
        try {
            Object l = call(urlModel, "getUrlList");
            if (l instanceof List && !((List<?>) l).isEmpty()) {
                Object u = ((List<?>) l).get(0);
                return u == null ? null : String.valueOf(u);
            }
        } catch (Throwable ignored) { }
        return null;
    }

    static String safeFileName(String s) {
        if (s == null || s.length() == 0) return "aplm";
        return s.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }

    /** 保存音乐时需要 Context，宿主进程里由 MainHook 塞进来。 */
    static final class CtxHolder {
        static volatile Context ctx;
        static Context get() { return ctx; }
    }

    public static void setContext(Context c) { CtxHolder.ctx = c; }
}
