package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 评论区图片缓存。
 *
 * 反编译依据（classes33 CommentInnerPhotoAssem）：
 *   Comment.getImageList() : List<CommentImageStruct>
 *   CommentImageStruct.getOriginUrl() / getCropUrl() / getLivePhotoInfoModel()
 *
 * 做法：hook getImageList()，把拿到的图片对象按 URL 去重缓存；
 * 分享面板点「存评论图」时统一保存。进过评论区才有内容 —— 这是必然的，
 * 评论只有滑到才会加载。
 */
public final class CommentImages implements Feature {

    private static final String TAG = "cmtimg";
    private static final String COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment";

    /** 去重键（原图 URL），同时限制总量。 */
    private static final int MAX = 60;
    private static final Set<String> SEEN = Collections.synchronizedSet(new LinkedHashSet<String>());
    private static final List<Object> CACHE = Collections.synchronizedList(new ArrayList<Object>());

    private volatile static State state = State.IDLE;
    private volatile static String note = "未安装";

    public static volatile int seen;

    @Override public String id() { return "comment_images"; }
    @Override public String title() { return "评论图缓存"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(COMMENT, cl);
            XposedBridge.hookAllMethods(c, "getImageList", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object r = p.getResult();
                        if (!(r instanceof List)) return;
                        List l = (List) r;
                        for (int i = 0; i < l.size(); i++) {
                            Object item = l.get(i);
                            if (item == null) continue;
                            String key = keyOf(item);
                            if (key == null) continue;
                            synchronized (SEEN) {
                                if (SEEN.contains(key)) continue;
                                if (SEEN.size() >= MAX) break;
                                SEEN.add(key);
                                CACHE.add(item);
                                seen++;
                            }
                        }
                    } catch (Throwable ignored) { }
                }
            });
            state = State.OK;
            note = "已挂 Comment.getImageList";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.NOT_FOUND;
            note = "找不到 Comment";
            L.e(TAG, "install", t);
            return false;
        }
    }

    /** 缓存里的图片数量。 */
    public static int count() { return CACHE.size(); }

    /** 把缓存里的评论图全部保存到相册（Pictures/aplm-dl）。 */
    public static void saveAll() {
        final List<Object> copy;
        synchronized (SEEN) {
            copy = new ArrayList<Object>(CACHE);
        }
        if (copy.isEmpty()) {
            L.w(TAG, "缓存为空，先进评论区滑一下");
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                int ok = 0;
                for (int i = 0; i < copy.size(); i++) {
                    try {
                        Object item = copy.get(i);
                        Object url = XposedHelpers.callMethod(item, "getOriginUrl");
                        if (url == null) url = XposedHelpers.callMethod(item, "getCropUrl");
                        if (url == null) continue;
                        ExtraAssets.saveUrlModel(url,
                                "comment_" + System.currentTimeMillis() + "_" + i,
                                "评论图" + (i + 1));
                        ok++;
                    } catch (Throwable e) {
                        L.e(TAG, "save item " + i, e);
                    }
                }
                L.i(TAG, "评论图保存完成 " + ok + "/" + copy.size());
            }
        }, "aplm-cmtimg");
        t.start();
    }

    private static String keyOf(Object item) {
        try {
            Object url = XposedHelpers.callMethod(item, "getOriginUrl");
            if (url == null) url = XposedHelpers.callMethod(item, "getCropUrl");
            if (url == null) return null;
            Object list = XposedHelpers.callMethod(url, "getUrlList");
            if (list instanceof List && !((List) list).isEmpty()) {
                return String.valueOf(((List) list).get(0));
            }
            Object uri = XposedHelpers.callMethod(url, "getUri");
            return uri == null ? null : String.valueOf(uri);
        } catch (Throwable t) {
            return null;
        }
    }
}
