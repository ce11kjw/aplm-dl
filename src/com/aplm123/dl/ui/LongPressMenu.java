package com.aplm123.dl.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 长按作品菜单注入（Dyyds 图4：圆角卡片网格）。
 *
 * TikTok 长按作品会弹原生动作表（不感兴趣 / 保存视频 / 举报 …），
 * 与分享面板同理是独立窗口。检测走词表 —— 这些文案是功能语义，
 * 跨版本比 resource-id 稳定；≥2 个命中才算，防止误插。
 *
 * 与 SharePanelHook 结构相同但不共用代码：两边的词表、落点、去重
 * 各自独立，混在一起会让"分享面板没插上"时无从排查是哪边的问题。
 */
public final class LongPressMenu {
    private static final String TAG = "aplm-dl/longpress";
    private static final String MARK = PanelKit.INJECTED_TAG;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean installed;

    // v1.25：按 TikTok 46.6.3 长按面板实际文案补齐（用户截图1）。抖音旧词保留在后。
    private static final String[] MENU_WORDS = {
        "转发", "分享至", "举报", "感兴趣", "不感兴趣", "保存至相册",
        "自动滑动", "取消关注", "置顶", "收藏", "播放速度",
        "Not interested", "Report", "Save video", "Unfollow", "Pin", "Favorite", "Playback",
        "不喜欢", "举报作品", "保存本地",
    };

    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<>();

    private LongPressMenu() {}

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
        if (group.getChildCount() < 1 || group.findViewWithTag(MARK) != null) return;

        View root = group.getRootView();
        synchronized (DONE) {
            if (root != null && DONE.containsKey(root)) return;
        }
        // v1.24：跨 hook 去重改查标记视图（claimWindow 永久认领已撤销）
        if (PanelKit.alreadyInjected(root)) return;

        Diag.lpInspected();

        Set<String> hits = new HashSet<>();
        collect(group, hits, 0);
        if (hits.size() < 2) return;

        Diag.lpMatched(group.getClass().getName());

        try {
            // v1.25：直接注入原始面板 —— 不再有包装容器（旧 box 让用户看到
            // "贴上去的一块"）。7 行逐个 addView 进原生列表，与原生按钮
            // 完全同级混排，视觉上就是面板自己的行。
            int added = injectRows(group, group);
            if (added == 0) {
                // 命中的是外层壳：内容通常包在一层里，进壳找竖向列表
                ViewParent p = group.getParent();
                if (p instanceof ViewGroup) {
                    added = injectRows(group, (ViewGroup) p);
                }
            }
            if (added == 0) return;
            synchronized (DONE) {
                if (root != null) DONE.put(root, Boolean.TRUE);
            }
            Diag.lpInjected();
            XposedBridge.log(TAG + ": " + added + " rows into " + group.getClass().getName());
        } catch (Throwable t) {
            Diag.error("lpInject", t);
            XposedBridge.log(TAG + ": inject failed " + t);
        }
    }

    /**
     * 把功能行逐个插进最内层竖向 LinearLayout 的 child 0。
     * 返回实际插入行数。tag 打在每行上（findViewWithTag 去重用）。
     */
    private static int injectRows(ViewGroup outer, ViewGroup list) {
        if (!(list instanceof LinearLayout)
                || ((LinearLayout) list).getOrientation() != LinearLayout.VERTICAL) {
            return 0;
        }
        final Context context = list.getContext();
        final Activity activity = findActivity(list);
        final Context target = activity != null ? activity : context;
        boolean dark = PanelKit.isDark(list);

        int added = 0;
        for (Actions.Item item : Actions.aweme(target)) {
            View row = PanelKit.listItem(context, item.emoji, item.label, dark, item.action);
            row.setTag(MARK);
            // 用 added 作下标：逐个 addView(row, 0) 会让七行倒序
            list.addView(row, added, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            added++;
        }
        return added;
    }

    private static void collect(View view, Set<String> out, int depth) {
        if (view == null || depth > 8 || out.size() >= 6) return;
        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            for (String word : MENU_WORDS) {
                if (text.contains(word)) out.add(word);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int limit = Math.min(group.getChildCount(), 24);
            for (int i = 0; i < limit; i++) collect(group.getChildAt(i), out, depth + 1);
        }
    }

    private static Activity findActivity(View view) {
        Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
