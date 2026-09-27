package com.aplm123.dl.hooks;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;

/**
 * 页面净化引擎（v1.61）。
 *
 * ═══ 算法（照抄 com.tiktok.unlocker 的 t2.java，已逐段核对）═══
 *
 *  1. 拿到 Activity 的 DecorView
 *  2. 对每个已开启的净化项：
 *       a. 用 `Resources.getIdentifier(resName, "id", pkg)` 把混淆名解析成资源 ID
 *          —— 解析不到（版本变了）就**跳过该项**，绝不误伤
 *       b. 递归遍历 View 树，`getId()==targetId && visibility!=GONE` 的设为 GONE
 *       c. 对没有稳定 ID 的项，按 contentDescription / TextView 文本子串匹配
 *  3. **向上冒泡**：命中后向上找"只有 1 个子 View"的包裹层，一起隐藏 ——
 *     否则会留下空白（这段是 unlocker `m()` 里的关键细节）
 *
 * ═══ 触发时机 ═══
 * 挂在 `ViewTreeObserver.addOnGlobalLayoutListener` —— 每次布局都会跑。
 * 这是 unlocker 的做法（`u2.java` 的 `onGlobalLayout()`），
 * 好处是**能捕捉动态插入的视图**（TikTok 的广告位、付费墙都是运行时加的，
 * 只在 onResume 跑一次会漏掉）。
 *
 * ⚠️ 性能：每次布局遍历整棵 DecorView 树。所以
 *    - 用一个 `IdentityHashMap<View,Boolean>` 记住"已处理过的 DecorView"，避免重复注册监听
 *    - 匹配到的项**累积计数**，一轮里没命中任何东西就直接返回（绝大多数帧都是这个情况）
 *    - 全程 try/catch —— 净化绝不能影响宿主正常渲染
 *
 * ⚠️ 幂等：已经 GONE 的 view 不会重复计数，也不会被反复 setVisibility。
 */
public final class PurifyEngine {

    private static final String TAG = "aplm-dl/purify";

    /** 已注册过 layout 监听的 DecorView，避免重复注册（每个 Activity 一次）。 */
    private static final Map<View, Boolean> REGISTERED = new IdentityHashMap<>();

    /** 是否已装过 Activity 生命周期 hook。 */
    private static volatile boolean installed;

    /** 累计隐藏计数，给诊断用。 */
    public static volatile int hiddenTotal;
    public static volatile String lastHidden = "-";

    private PurifyEngine() {}
    /** ★ v1.61：宿主 onResume 时把真实 Context 喂进来（安装期拿不到）。 */
    public static void setContext(Context c) { /* PurifyEngine 每次 run 都从 Activity 取，不需要缓存 */ }


    /**
     * 安装。挂在 `Activity.onResume` —— 与 unlocker 的 fullscreen hook 同一位置。
     * 每次 onResume 都给当前 DecorView 挂 layout 监听（已挂过则跳过）。
     */
    public static void install(final ClassLoader cl) {
        if (installed) return;
        installed = true;
        try {
            XposedBridge.hookAllMethods(Activity.class, "onResume",
                    new de.robv.android.xposed.XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                if (p.thisObject instanceof Activity) {
                                    attach((Activity) p.thisObject);
                                }
                            } catch (Throwable ignored) { }
                        }
                    });
            XposedBridge.log(TAG + ": installed (layout-listener mode)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": install failed " + t);
        }
    }

    /** 给 Activity 的 DecorView 挂 layout 监听。 */
    private static void attach(final Activity act) {
        try {
            android.view.Window w = act.getWindow();
            if (w == null) return;
            final View decor = w.getDecorView();
            if (decor == null) return;
            synchronized (REGISTERED) {
                if (REGISTERED.containsKey(decor)) return;
                REGISTERED.put(decor, Boolean.TRUE);
            }
            ViewTreeObserver vto = decor.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        try {
                            run(act, decor);
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } catch (Throwable ignored) { }
    }

    /**
     * 跑一轮净化。返回隐藏的视图数。
     *
     * @param act   宿主 Activity（取 resources / packageName 用）
     * @param decor DecorView 根
     */
    public static int run(Activity act, View decor) {
        if (act == null || decor == null) return 0;
        Context ctx = act.getApplicationContext();
        if (ctx == null) ctx = act;
        // 没有任何净化开关时直接返回 —— 这是绝大多数帧的路径，必须快
        if (!Settings.anyPurify(ctx)) return 0;

        final Resources res = act.getResources();
        final String pkg = act.getPackageName();
        int total = 0;
        List<String> hitKeys = null;

        for (PurifyTargets.Item item : PurifyTargets.ALL) {
            try {
                if (!Settings.bool(ctx, item.key)) continue;
                int n = 0;
                // ① 按资源 ID
                for (String name : item.resNames) {
                    int id;
                    try {
                        id = res.getIdentifier(name, "id", pkg);
                    } catch (Throwable t) {
                        id = 0;
                    }
                    if (id == 0) continue;      // 版本变了 → 跳过，不误伤
                    n += hideById(decor, id);
                }
                // ② 按 contentDescription / 文本
                if (!item.descHints.isEmpty() || !item.textHints.isEmpty()) {
                    n += hideByText(decor, item);
                }
                if (n > 0) {
                    total += n;
                    if (hitKeys == null) hitKeys = new ArrayList<>();
                    hitKeys.add(item.key);
                }
            } catch (Throwable ignored) {
                // 单项失败不影响其他项
            }
        }

        if (total > 0) {
            hiddenTotal += total;
            lastHidden = total + " 处" + (hitKeys == null ? "" : " " + hitKeys);
        }
        return total;
    }

    /**
     * 递归找 `view.getId() == targetId` 的视图并隐藏。
     * 照 unlocker 的 `l(View, int)`。
     */
    private static int hideById(View view, int targetId) {
        int n = 0;
        try {
            if (view == null) return 0;
            if (view.getId() == targetId && view.getVisibility() != View.GONE) {
                view.setVisibility(View.GONE);
                n++;
            }
            if (view instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) view;
                int c = g.getChildCount();
                for (int i = 0; i < c; i++) {
                    n += hideById(g.getChildAt(i), targetId);
                }
            }
        } catch (Throwable ignored) { }
        return n;
    }

    /**
     * 按 contentDescription / 文本匹配并隐藏。
     * 照 unlocker 的 `m(View, w2)` —— 含"向上冒泡到单子包裹层"的关键处理。
     */
    private static int hideByText(View view, PurifyTargets.Item item) {
        int n = 0;
        try {
            if (view == null) return 0;
            if (matches(view, item)) {
                View t = bubbleUp(view);
                if (t != null && t.getVisibility() != View.GONE) {
                    t.setVisibility(View.GONE);
                    return 1;
                }
                return 0;
            }
            if (view instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) view;
                int c = g.getChildCount();
                for (int i = 0; i < c; i++) {
                    n += hideByText(g.getChildAt(i), item);
                }
            }
        } catch (Throwable ignored) { }
        return n;
    }

    /**
     * 命中的视图往上冒泡，直到遇到"不止一个孩子"的父容器为止。
     *
     * 为什么要这样：要隐藏的常是一个小图标，它的直接父可能只有它一个孩子
     * （纯粹用来定位的包裹层），只藏图标会留下原本属于图标的空白。
     * 向上找到第一个"有兄弟"的层级，从那里的孩子开始隐藏，空白才真正消失。
     *
     * 照 unlocker `m()` 里那段 `while (view.getChildCount() == 1) view = parent;`。
     */
    private static View bubbleUp(View v) {
        try {
            View target = v;
            ViewParent parent = v.getParent();
            while (parent instanceof ViewGroup) {
                ViewGroup pg = (ViewGroup) parent;
                if (pg.getChildCount() != 1) break;
                target = pg;
                parent = pg.getParent();
            }
            return target;
        } catch (Throwable t) {
            return v;
        }
    }

    /** contentDescription 或文本命中任一 hint。 */
    private static boolean matches(View v, PurifyTargets.Item item) {
        try {
            if (v.getVisibility() == View.GONE) return false;
            CharSequence cd = v.getContentDescription();
            String desc = cd == null ? "" : cd.toString();
            for (String h : item.descHints) {
                if (contains(desc, h)) return true;
            }
            String text = "";
            if (v instanceof TextView) {
                CharSequence t = ((TextView) v).getText();
                if (t != null) text = t.toString();
            }
            for (String h : item.textHints) {
                if (contains(text, h)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static boolean contains(String s, String sub) {
        return s != null && sub != null && !s.isEmpty() && s.contains(sub);
    }
}
