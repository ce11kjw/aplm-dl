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

    private static final String[] MENU_WORDS = {
        "不感兴趣", "不喜欢", "举报", "举报作品", "保存至相册", "保存本地",
        "收藏", "取消关注", "自动滑动",
        "Not interested", "Report", "Save video", "Favorite", "Unfollow",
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
            View rows = buildRows(group);
            if (rows == null) return;
            if (!addRow(group, rows)) return;
            synchronized (DONE) {
                if (root != null) DONE.put(root, Boolean.TRUE);
            }
            Diag.lpInjected();
            XposedBridge.log(TAG + ": grid added to " + group.getClass().getName());
        } catch (Throwable t) {
            Diag.error("lpInject", t);
            XposedBridge.log(TAG + ": inject failed " + t);
        }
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

    /** Dyyds 图4：圆角卡片，内放两行功能格（4+3）。 */
    /**
     * v1.24：用户定稿 —— **和 TikTok 原生长按表同款**：列表行（图标+文字、
     * 整行宽度），不用圆形按钮也不用卡片。PanelKit.listItem 的行样式
     * 就是照原生动作表做的。圆形横排（v1.22）只适合分享面板，
     * 长按表里形状不合群。
     */
    private static View buildRows(ViewGroup panel) {
        final Context context = panel.getContext();
        final Activity activity = findActivity(panel);
        final Context target = activity != null ? activity : context;
        float d = panel.getResources().getDisplayMetrics().density;

        boolean dark = PanelKit.isDark(panel);

        LinearLayout box = new LinearLayout(context);
        box.setTag(MARK);
        box.setOrientation(LinearLayout.VERTICAL);

        for (Actions.Item item : Actions.aweme(target)) {
            View row = PanelKit.listItem(context, item.emoji, item.label, dark, item.action);
            box.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return box;
    }

    /** 与 SharePanelHook.addRow 同一套落点判断，但不碰 ConstraintLayout ——
     *  长按表没实测过那种容器，宁可不插也不插错位置。 */
    private static boolean addRow(ViewGroup group, View row) {
        ViewParent p = group.getParent();
        if (p instanceof ViewGroup && ((ViewGroup) p).getChildCount() <= 2
                && !(group instanceof LinearLayout)) {
            group = (ViewGroup) p;   // 内容包了一层壳时插到壳里
        }
        if (group instanceof LinearLayout
                && ((LinearLayout) group).getOrientation() == LinearLayout.VERTICAL) {
            // v1.24：插在最前面 —— 用户要求我们的行排在原生按钮之前
            group.addView(row, 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return true;
        }
        if (group instanceof FrameLayout) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM);
            int m = (int) (12 * group.getResources().getDisplayMetrics().density);
            lp.setMargins(m, m, m, m);
            group.addView(row, lp);
            return true;
        }
        XposedBridge.log(TAG + ": 容器类型不认识 " + group.getClass().getName() + "，跳过");
        return false;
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
