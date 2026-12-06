package com.aplm123.dl2.feature;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/**
 * 附带资源保存：视频封面 + 作者头像。
 *
 * 触发点：下载无水印视频时（DownloadAddrFix 拿到 Aweme 后调用），
 * 零 UI、不影响下载主流程，失败静默。
 *
 * 数据来源（47.9.3 反编译确认）：
 *   Video.cover                  : UrlModel
 *   User.avatarLarger / avatarThumb : UrlModel
 */
public final class ExtraAssets implements Feature {

    private static final String TAG = "extra";

    /** 总开关。 */
    public static volatile boolean enabled = true;
    /** 是否保存封面。 */
    public static volatile boolean saveCover = true;
    /** 是否保存头像。 */
    public static volatile boolean saveAvatar = true;

    public static volatile int saved, failed;
    public static volatile String lastInfo = "-";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    @Override public String id() { return "extra_assets"; }
    @Override public String title() { return "封面与头像"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        state = State.OK;
        note = "分享面板「存封面 / 存头像」可用";
        L.i(TAG, note);
        return true;
    }

    /** 由 DownloadAddrFix 在拿到 Aweme 后调用；内部起线程，不阻塞下载。 */
    public static void saveFromAweme(final Object aweme) {
        if (!enabled || aweme == null) return;
        if (!saveCover && !saveAvatar) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Object video = XposedHelpers.callMethod(aweme, "getVideo");
                    Object author = XposedHelpers.callMethod(aweme, "getAuthor");
                    String nick = "";
                    if (author != null) {
                        try {
                            Object n = XposedHelpers.callMethod(author, "getNickname");
                            if (n != null) nick = String.valueOf(n);
                        } catch (Throwable ignored) { }
                    }
                    String stamp = String.valueOf(System.currentTimeMillis());

                    if (saveCover && video != null) {
                        Object cover = getUrlModel(video, "cover", "getCover");
                        saveUrlModel(cover, "tt_" + stamp + "_cover", "封面" + (nick.isEmpty() ? "" : "_" + nick));
                    }
                    if (saveAvatar && author != null) {
                        Object av = getUrlModel(author, "avatarLarger", "getAvatarLarger");
                        if (av == null) av = getUrlModel(author, "avatarThumb", "getAvatarThumb");
                        saveUrlModel(av, "tt_" + stamp + "_avatar", "头像" + (nick.isEmpty() ? "" : "_" + nick));
                    }
                } catch (Throwable t) {
                    L.e(TAG, "saveFromAweme", t);
                }
            }
        }, "aplm-extra");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static Object getUrlModel(Object obj, String field, String getter) {
        try {
            Object v = XposedHelpers.getObjectField(obj, field);
            if (v != null) return v;
        } catch (Throwable ignored) { }
        try {
            return XposedHelpers.callMethod(obj, getter);
        } catch (Throwable ignored) { }
        return null;
    }

    public static void saveUrlModel(Object urlModel, String fileName, String displayName) {
        if (urlModel == null) { lastInfo = displayName + ":无地址"; return; }
        String url = null;
        try {
            Object ul = XposedHelpers.callMethod(urlModel, "getUrlList");
            if (ul instanceof List) {
                List l = (List) ul;
                if (!l.isEmpty()) url = String.valueOf(l.get(0));
            }
            if (url == null) url = String.valueOf(XposedHelpers.callMethod(urlModel, "getUri"));
        } catch (Throwable ignored) { }
        if (url == null || url.isEmpty() || "null".equals(url)) {
            lastInfo = displayName + ":地址为空";
            return;
        }
        try {
            if (downloadToGallery(url, fileName, displayName)) {
                saved++;
                lastInfo = "已存 " + displayName;
                L.i(TAG, lastInfo);
            } else {
                failed++;
            }
        } catch (Throwable t) {
            failed++;
            L.e(TAG, "save " + displayName, t);
        }
    }

    private static boolean downloadToGallery(String url, String fileName, String displayName) {
        Context ctx = Ctx.get();
        if (ctx == null) { lastInfo = "无 Context"; return false; }

        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TikTok");
            conn.connect();
            if (conn.getResponseCode() / 100 != 2) { lastInfo = "HTTP " + conn.getResponseCode(); return false; }
            in = conn.getInputStream();

            ContentResolver cr = ctx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName + ".jpg");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/aplm-dl");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);

            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) { lastInfo = "insert 失败"; return false; }

            FileOutputStream os = (FileOutputStream) cr.openOutputStream(uri);
            if (os == null) { lastInfo = "openOutputStream 失败"; return false; }
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) { os.write(buf, 0, n); total += n; }
            os.flush();
            os.close();

            cv.clear();
            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, cv, null, null);

            L.i(TAG, displayName + " " + total + "B -> Pictures/aplm-dl");
            return true;
        } catch (Throwable t) {
            L.e(TAG, "download", t);
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
            try { if (conn != null) conn.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** 分享面板「存封面」按钮调用。 */
    public static void saveCoverOnly(final Object aweme) {
        if (aweme == null) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Object video = XposedHelpers.callMethod(aweme, "getVideo");
                    if (video == null) { lastInfo = "无视频对象"; return; }
                    Object cover = getUrlModel(video, "cover", "getCover");
                    saveUrlModel(cover, "tt_" + System.currentTimeMillis() + "_cover", "封面");
                } catch (Throwable e) { L.e(TAG, "saveCoverOnly", e); }
            }
        }, "aplm-cover");
        t.start();
    }

    /** 分享面板「存头像」按钮调用。 */
    public static void saveAvatarOnly(final Object aweme) {
        if (aweme == null) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Object author = XposedHelpers.callMethod(aweme, "getAuthor");
                    if (author == null) { lastInfo = "无作者对象"; return; }
                    Object av = getUrlModel(author, "avatarLarger", "getAvatarLarger");
                    if (av == null) av = getUrlModel(author, "avatarThumb", "getAvatarThumb");
                    saveUrlModel(av, "tt_" + System.currentTimeMillis() + "_avatar", "头像");
                } catch (Throwable e) { L.e(TAG, "saveAvatarOnly", e); }
            }
        }, "aplm-avatar");
        t.start();
    }
}
