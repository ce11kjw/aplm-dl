package com.aplm123.dl2.feature;

import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 页面净化：按资源 id 隐藏指定 UI 元素。
 *
 * ===== 资源 id 来源 =====
 * 从 47.9.3 的 resources.arsc 里逐个核对出来的**可读语义名**（不是猜的混淆名）：
 *   45,441 个 id 里 8,306 个可读，这些是其中确实对应目标的。
 *
 * ===== 算法（移植自 v1 PurifyEngine）=====
 *   1. Resources.getIdentifier(name, "id", pkg) 解析成 id，解析不到就跳过该项（安全失败）
 *   2. 递归遍历 View 树，getId() == targetId 的设 GONE
 *   3. **向上冒泡**：命中后向上找「只有 1 个子 View」的包裹层一起隐藏，
 *      否则留下空白（这是 v1 从 unlocker 学到的关键细节）
 *
 * ===== 触发 =====
 *   hook View.onAttachedToWindow，节流 400ms 后遍历一次 root。
 *   TikTok 的广告位是运行时插入的，只跑 onResume 会漏。
 */
public final class Purify implements Feature {

    private static final String TAG = "purify";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 净化项：配置 key -> 资源 id 名数组。 */
    private static final String[][] TABLE = {
        // 信息流广告
        {"purify_feed_ad", "vs_feed_ad_layout", "view_stub_ad_mask",
                "feed_ad_lynx_mask_container_spark", "feed_ad_lynx_super_like_spark_container",
                "top_single_ad_tag_container"},
        // 广告角标（"赞助"字样）
        {"purify_ad_badge", "tv_sponsored", "tv_playable_sponsored", "tv_playable_iab_sponsored",
                "tv_clear_mode_playable_sponsored", "tv_anole_live_pin_sponsored", "tv_brand_name"},
        // 付费墙
        {"purify_paywall", "video_hot_swap_paywall_view"},
        // 顶部导航
        {"purify_top_nav", "top_nav_bar", "top_nav_container"},
        // 底部导航
        {"purify_bottom_nav", "bottom_tab_container", "bottom_tab_layout"},
        // 翻译
        {"purify_translate", "translate_button", "translation_button", "to_translate_cta"},
        // 点赞
        {"purify_like", "video_digg_container"},
        // 进度条
        {"purify_progress", "video_progress_bar"},
        // 直播角标
        {"purify_live_badge", "top_live_badge_stub", "top_live_push_card"},
    };

    /** 已解析的 id 缓存（包名 + 名字 -> id，0 表示解析不到）。 */
    private static final Map<String, Integer> ID_CACHE = new HashMap<String, Integer>();

    private static volatile long lastRunMs;
    private static volatile boolean installed;

    public static volatile int hiddenTotal;
    public static volatile String lastHidden = "-";

    private volatile static State state = State.IDLE;
    private volatile static String note = "未安装";

    @Override public String id() { return "purify"; }
    @Override public String title() { return "页面净化"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (installed) { state = State.OK; return true; }
        try {
            XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    final View v = (View) p.thisObject;
                    if (v == null) return;
                    long now = System.currentTimeMillis();
                    if (now - lastRunMs < 400L) return;   // 节流
                    lastRunMs = now;
                    MAIN.postDelayed(new Runnable() {
                        @Override public void run() {
                            try {
                                View root = v.getRootView();
                                if (root != null) scan(root, 0);
                            } catch (Throwable t) { L.e(TAG, "scan", t); }
                        }
                    }, 260L);
                }
            });
            installed = true;
            state = State.OK;
            note = "已监听 " + TABLE.length + " 个净化项";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装异常: " + t;
            L.e(TAG, "install", t);
            return false;
        }
    }

    /** 已解析的目标 id 集合。 */
    private static final java.util.Set<Integer> TARGETS = new java.util.HashSet<Integer>();
    private static volatile boolean targetsReady;

    /** 首次扫描时解析资源 id（解析不到的项直接跳过，安全）。 */
    private static void ensureTargets(Resources res, String pkg) {
        if (targetsReady) return;
        synchronized (TARGETS) {
            if (targetsReady) return;
            int ok = 0;
            for (String[] row : TABLE) {
                if (!enabled(row[0])) continue;
                for (int i = 1; i < row.length; i++) {
                    try {
                        int id = res.getIdentifier(row[i], "id", pkg);
                        if (id != 0) { TARGETS.add(id); ok++; }
                    } catch (Throwable ignored) { }
                }
            }
            targetsReady = true;
            L.i(TAG, "目标 id 解析完成: " + ok + " / " + TARGETS.size() + " 个可用");
        }
    }

    /** 这些项默认关：藏了会直接影响正常使用（看不到导航/点赞）。 */
    private static final java.util.Set<String> DEFAULT_OFF = new java.util.HashSet<String>(
            java.util.Arrays.asList("purify_top_nav", "purify_bottom_nav",
                    "purify_like", "purify_progress"));

    /** 配置开关；DEFAULT_OFF 里的项默认关，其余默认开。 */
    private static boolean enabled(String key) {
        boolean def = !DEFAULT_OFF.contains(key);
        try {
            return Store.getBool(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private static void scan(View v, int depth) {
        if (v == null || depth > 30) return;
        try {
            ensureTargets(v.getResources(), v.getContext().getPackageName());
            int id = v.getId();
            if (id != 0 && TARGETS.contains(id) && v.getVisibility() != View.GONE) {
                hideSelf(v);
            }
        } catch (Throwable ignored) { }

        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), 60);
            for (int i = 0; i < n; i++) {
                scan(g.getChildAt(i), depth + 1);
            }
        }
    }

    /** 隐藏本体，并向上冒泡到「只有 1 个孩子」的包裹层。 */
    private static void hideSelf(View v) {
        try {
            v.setVisibility(View.GONE);
            hiddenTotal++;
            lastHidden = v.getResources().getResourceEntryName(v.getId());

            ViewParent p = v.getParent();
            int guard = 0;
            while (p instanceof ViewGroup && guard++ < 6) {
                ViewGroup g = (ViewGroup) p;
                if (g.getId() == android.R.id.content) break;
                if (g.getChildCount() != 1) break;
                if (g.getVisibility() == View.GONE) break;
                g.setVisibility(View.GONE);
                p = g.getParent();
            }
        } catch (Throwable ignored) { }
    }

    public static String status() {
        return "已隐藏 " + hiddenTotal + " 个视图 / 目标 " + TARGETS.size() + " 个 id";
    }
}
