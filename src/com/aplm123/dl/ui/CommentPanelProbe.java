package com.aplm123.dl.ui;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.util.Media;

import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodHook.MethodHookParam;
import de.robv.android.xposed.XposedBridge;

/**
 * 评论区图片长按面板（v1.29：注入「保存评论图片」行）。
 *
 * 下载路径不走 Comment 模型（字段未探测）——改从视图抓图：
 * 用户长按评论图片时 hook 记下该 View（AwemeHook.hookLongClickCapture），
 * 点我们注入的「保存评论图片」时把 View 的位图落盘。
 * 画质=屏幕显示分辨率（评论图通常无水印），用户已接受。
 */
public final class CommentPanelProbe {
    private static final String TAG = "aplm-dl/comment";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean installed;
    private static final WeakHashMap<View, Boolean> SEEN = new WeakHashMap<>();

    private static final String[] WORDS = {
        "保存照片", "保存为贴纸", "收藏",
        "Save photo", "Save sticker", "Favorite",
    };

    private CommentPanelProbe() {}

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof ViewGroup)) return;
                final ViewGroup group = (ViewGroup) param.thisObject;
                MAIN.post(new Runnable() {
                    @Override public void run() { inspect(group); }
                });
                MAIN.postDelayed(new Runnable() {
                    @Override public void run() { inspect(group); }
                }, 200L);
            }
        });
        XposedBridge.log(TAG + ": installed");
    }

    /** 用户最近长按的评论图片 View（60 秒内有效）。由 AwemeHook.hookLongClickCapture 写入。 */
    public static volatile View lastCommentView;
    public static volatile long lastCommentAt;

    private static void inspect(ViewGroup group) {
        if (!group.isShown() || group.getWidth() == 0 || group.getHeight() == 0) return;
        View root = group.getRootView();
        synchronized (SEEN) {
            if (root != null && SEEN.containsKey(root)) return;
        }

        Set<String> hits = new HashSet<>();
        collect(group, hits, 0);
        if (hits.isEmpty()) return;

        boolean photo = hits.contains("保存照片") || hits.contains("保存为贴纸")
                || hits.contains("Save photo") || hits.contains("Save sticker");
        if (!photo) return;

        boolean ok = hits.size() >= 2;

        if (ok && group.findViewWithTag(PanelKit.INJECTED_TAG) == null) {
            View anchor = findRowAnchor(group, 0);
            if (anchor != null && anchor.getParent() instanceof ViewGroup) {
                try {
                    ViewGroup host = (ViewGroup) anchor.getParent();
                    View row = PanelKit.listItem(group.getContext(), "🖼", "保存评论图片",
                            PanelKit.isDark(group), new Runnable() {
                                @Override public void run() { saveCommentShot(group.getContext()); }
                            });
                    row.setTag(PanelKit.INJECTED_TAG);
                    host.addView(row, 0);
                    XposedBridge.log(TAG + ": save row injected");
                } catch (Throwable t) {
                    Diag.error("commentInject", t);
                }
            }
        }

        if (ok) {
            synchronized (SEEN) {
                if (root != null) SEEN.put(root, Boolean.TRUE);
            }
        }

        Diag.observePanel("comment", group.getClass().getName(),
                join(hits), -1, countRows(group, 0) >= 3,
                ok ? "命中（v1.29 已注入保存行）" : "拒绝:词<2");
    }

    private static View findRowAnchor(ViewGroup root, int depth) {
        if (depth > 6) return null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c instanceof TextView && ((TextView) c).getText().length() > 0) {
                ViewParent p = c.getParent();
                if (p instanceof ViewGroup && p != root) return (View) p;
                return root;
            }
            if (c instanceof ViewGroup) {
                View r = findRowAnchor((ViewGroup) c, depth + 1);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void saveCommentShot(android.content.Context ctx) {
        try {
            View v = lastCommentView;
            if (v == null || System.currentTimeMillis() - lastCommentAt > 60_000L) {
                DiagUi.toast(ctx, "先长按一次那张图，再点保存");
                return;
            }
            android.graphics.Bitmap bmp = null;
            v.setDrawingCacheEnabled(true);
            bmp = v.getDrawingCache();
            if (bmp == null && v instanceof ImageView) {
                android.graphics.drawable.Drawable dr = ((ImageView) v).getDrawable();
                if (dr instanceof android.graphics.drawable.BitmapDrawable) {
                    bmp = ((android.graphics.drawable.BitmapDrawable) dr).getBitmap();
                }
            }
            if (bmp == null) {
                DiagUi.toast(ctx, "这张图抓不到位图（SDK 限制）");
                return;
            }
            String name = com.aplm123.dl.hooks.Hosts.current().filePrefix
                    + "comment_" + (System.currentTimeMillis() / 1000) + ".jpg";
            Media.saveBitmap(ctx, name, bmp);
            Diag.lastSave = "评论图片 " + name;
            Diag.saved(true);
            DiagUi.toast(ctx, "已保存：" + name);
        } catch (Throwable t) {
            Diag.error("commentSave", t);
            Diag.saved(false);
            DiagUi.toast(ctx, "保存失败：" + t.getMessage());
        }
    }

    private static void collect(View view, Set<String> out, int depth) {
        if (view == null || depth > 8 || out.size() >= 6) return;
        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            for (String w : WORDS) if (text.contains(w)) out.add(w);
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            int n = Math.min(g.getChildCount(), 24);
            for (int i = 0; i < n; i++) collect(g.getChildAt(i), out, depth + 1);
        }
    }

    private static int countRows(ViewGroup g, int depth) {
        if (depth > 4) return 0;
        int n = 0;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof TextView) n++;
            else if (c instanceof ViewGroup) n += countRows((ViewGroup) c, depth + 1);
        }
        return n;
    }

    private static String join(Set<String> hits) {
        StringBuilder b = new StringBuilder();
        for (String w : hits) { if (b.length() > 0) b.append("、"); b.append(w); }
        return b.toString();
    }
}
