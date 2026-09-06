package com.aplm123.dl.ui;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;

import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 评论区图片长按面板探测（v1.25，只观测、不注入）。
 *
 * 用户要求先回答"能不能看出这个面板"。命中词取自用户截图3：
 * 保存照片 / 保存为贴纸 / 收藏（+ 英文版）。观测写入 Diag「面板观测记录」，
 * v1.26 依据真实容器类名与字段结构实现注入与无水印下载 —— 不猜字段。
 */
public final class CommentPanelProbe {
    private static final String TAG = "aplm-dl/comment";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean installed;
    /** 每个 root 只记一次 —— 同一面板子 View 反复 attach 不能刷爆 12 条环形区。 */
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
        XposedBridge.log(TAG + ": observer installed");
    }

    private static void inspect(ViewGroup group) {
        if (!group.isShown() || group.getWidth() == 0 || group.getHeight() == 0) return;
        View root = group.getRootView();
        synchronized (SEEN) {
            if (root != null && SEEN.containsKey(root)) return;
        }

        Set<String> hits = new HashSet<>();
        collect(group, hits, 0);
        if (hits.isEmpty()) return;   // 词表一个没中 → 不是评论面板，不记录

        // v1.26：必须有"照片专属锚点词"才算命中 —— 真机日志（210121）证实
        // 主界面 DecorView 的隐藏无障碍文本含 "Favorite"，单词误中且 SEEN
        // 把主窗口标记死，真面板永远看不到。
        boolean photo = hits.contains("保存照片") || hits.contains("保存为贴纸")
                || hits.contains("Save photo") || hits.contains("Save sticker");
        if (!photo) return;   // 不观测、不 SEEN

        boolean ok = hits.size() >= 2;
        if (ok) {
            synchronized (SEEN) {
                if (root != null) SEEN.put(root, Boolean.TRUE);
            }
        }

        Diag.observePanel("comment", group.getClass().getName(),
                join(hits), -1, countRows(group, 0) >= 3,
                ok ? "命中（v1.27 实现注入与下载）" : "拒绝:词<2");
        XposedBridge.log(TAG + ": comment panel " + group.getClass().getName() + " " + hits);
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

    /** 文本行计数 >=3 视作列表状。 */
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
