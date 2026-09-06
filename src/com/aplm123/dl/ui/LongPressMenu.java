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
    private static final String MARK = "aplm-dl-longpress-grid";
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

        Diag.lpInspected();

        Set<String> hits = new HashSet<>();
        collect(group, hits, 0);
        if (hits.size() < 2) return;

        Diag.lpMatched(group.getClass().getName());

        try {
            View grid = buildGrid(group);
            if (grid == null) return;
            if (!addRow(group, grid)) return;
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
    private static View buildGrid(ViewGroup panel) {
        final Context context = panel.getContext();
        final Activity activity = findActivity(panel);
        final Context target = activity != null ? activity : context;
        float d = panel.getResources().getDisplayMetrics().density;

        boolean dark = PanelKit.isDark(panel);
        int[] pl = PanelKit.palette(dark);

        LinearLayout box = new LinearLayout(context);
        box.setTag(MARK);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (10 * d);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pl[0]);
        bg.setCornerRadius(20 * d);
        bg.setStroke((int) Math.max(1, d), pl[4]);
        box.setBackground(bg);

        java.util.List<Actions.Item> items = Actions.aweme(target);
        int per = 4;
        for (int start = 0; start < items.size(); start += per) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int end = Math.min(start + per, items.size());
            for (int i = start; i < end; i++) {
                Actions.Item item = items.get(i);
                View cell = PanelKit.cardItem(context, item.emoji, item.label, dark, true, item.tint, item.action);
                row.addView(cell);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (start > 0) lp.topMargin = (int) (2 * d);
            box.addView(row, lp);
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
            group.addView(row, new LinearLayout.LayoutParams(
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
