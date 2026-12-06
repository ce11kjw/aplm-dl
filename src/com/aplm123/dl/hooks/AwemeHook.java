package com.aplm123.dl.hooks;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

import com.aplm123.dl.util.Media;
import com.aplm123.dl.util.FloatBall;
import com.aplm123.dl.util.Progress;
import com.aplm123.dl.ui.DownloadPanel;
import com.aplm123.dl.store.Ward;
import com.aplm123.dl.store.WardDatabase;
import com.aplm123.dl.store.WardEntity;
import com.aplm123.dl.ui.DiagUi;
import com.aplm123.dl.ui.SharePanelHook;

/**
 * TikTok（字节 aweme 代码库）。
 *
 * 取"当前作品"分两步（思路参考 参考实现, MIT，但判定方式不同）：
 *
 * 1. hook Aweme getter，把见到的作品按 videoId 存进 LRU 缓存
 * 2. hook 播放器拿正在播的 videoId，用它去缓存里精确取
 *
 * 为什么不能只靠第 1 步：宿主会预加载下一条，看 A 时 B 的 getter 已经被调用
 * （预取封面、预缓冲）。"最后调用 getter 的那条"≠"屏幕上那条" ——
 * 参考实现 的 setCurrentAweme 就是这么做的，实测会存到下一个视频。
 *
 * 与 参考实现 的差别：
 * - 探针 getter 按返回类型筛并限量（见 MAX_PROBES），不是无脑 hook 全部方法
 * - 读字段走已知候选名，不做全字段递归猜测，避免误判
 * - 不改宿主返回值，只读；下载与去水印都在自己这边做
 */
public class AwemeHook {

    private static final String TAG = "aplm-dl/aweme";
    private static boolean activityHookInstalled;
    private static volatile boolean modelHooksInstalled;
    private static volatile boolean playerHookAttempted;
    /** 渲染探针只装一次。 */
    private static volatile boolean renderHookAttempted;

    /**
     * 探针 getter 数量上限。命中任一即认为该 Aweme 正在展示。
     *
     * 上一版硬编码 4 个名字，真机实测只中 1 个（其余被混淆或不存在），
     * 所以改为按返回类型筛 —— 返回宿主对象或 List/String 的无参方法都算，
     * 取前 N 个即可，不必全 hook。
     */
    private static final int MAX_PROBES = 256;

    /**
     * 见过的作品，按 videoId 存。容量有限防内存涨。
     * 用 LinkedHashMap 的 LRU 模式：新的挤掉最老的。
     *
     * ★ v1.59d：16 → 48。真机诊断显示，屏幕那条**常常不在**这 16 条里
     * （256 个 getter 探针不保证覆盖到当前播放项，尤其预加载抢调用时），
     * 导致 RenderTracker 点名了却查不到对象。48 条仍是很小的内存开销
     * （每条只是个引用），但覆盖率高得多。
     */
    private static final int CACHE_MAX = 48;
    private static final Map<String, Object> CACHE =
        Collections.synchronizedMap(new LinkedHashMap<String, Object>(CACHE_MAX, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Object> e) {
                return size() > CACHE_MAX;
            }
        });
    /** 播放器 hook 失败时的退路：最后见到的那条 */
    private static volatile Object lastSeen;

    /**
     * ★ 诊断用：lastSeen 的变化轨迹（最近 N 条）。
     *
     * 要查的问题："下载期间滑动 → 下到滑动后那条"。
     * 怀疑链条：覆写在下载**完成时**才执行，而 pickCurrent() 取的是
     * lastSeen（"最后被 getter 触碰的作品"）—— 滑动会把它改成新作品。
     * 所以需要看清：从"登记待覆写目标"到"真正覆写"之间，
     * lastSeen 到底变了几次、变成了谁。
     */
    private static final java.util.ArrayDeque<String> SEEN_TRACE =
            new java.util.ArrayDeque<>();
    /** 记录一条 lastSeen 变化。 */
    static void traceSeen(String vid) {
        synchronized (SEEN_TRACE) {
            String t = new java.text.SimpleDateFormat("HH:mm:ss.SSS",
                    java.util.Locale.US).format(new java.util.Date());
            SEEN_TRACE.addLast(t + " " + vid);
            while (SEEN_TRACE.size() > 12) SEEN_TRACE.removeFirst();
        }
    }
    /** 给诊断用。 */
    static String seenTrace() {
        synchronized (SEEN_TRACE) {
            if (SEEN_TRACE.isEmpty()) return "（无）";
            StringBuilder b = new StringBuilder();
            for (String x : SEEN_TRACE) b.append(x).append('\n');
            return b.toString().trim();
        }
    }
    /**
     * lastSeen 的写入时刻，与 PlayerTracker.playingAt() 比较用。
     *
     * 照片帖子（photo mode）不经过播放器，只有 getter 活动 ——
     * 所以"谁的时刻新用谁"能把照片选出来，而无条件优先 playingId 不能。
     */
    private static volatile long lastSeenAt;
    /** 每条 aweme 最后被 getter 触碰的时刻，key 与 CACHE 一致。诊断要按此排序。 */
    private static final Map<String, Long> TOUCH =
        Collections.synchronizedMap(new LinkedHashMap<String, Long>(CACHE_MAX, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) {
                return size() > CACHE_MAX;
            }
        });
    /** dump 只做一次，否则反复点悬浮球会把日志刷爆 */
    private static volatile boolean dumped;

    public static void install(XC_LoadPackage.LoadPackageParam lpp) {
        loader = lpp.classLoader;
        ClassFinder.prepare(loader);
        installModelHooks();
        if (!playerHookAttempted) {
            playerHookAttempted = true;
            PlayerTracker.install(loader);
        }
        if (!renderHookAttempted) {
            renderHookAttempted = true;
            try {
                RenderTracker.install(loader);
            } catch (Throwable t) {
                // 渲染探针失败不得影响既有功能
                XposedBridge.log(TAG + ": RenderTracker 安装失败 " + t);
            }
        }
        SharePanelHook.install();
        hookActivityLifecycle();
        installExtraEngines();
    }

    /**
     * ★ v1.61：安装全部扩展引擎（净化 / 伪装 / 界面）。
     *
     * 全部包 try/catch —— 任何一个引擎失败都不能影响既有的下载/插眼功能。
     * 而且每个引擎**自己内部也判断开关**：没开的引擎几乎零开销
     * （净化引擎在没有开关时第一行就 return）。
     *
     * 为什么用 Activity 做 Context 而不是 lpp：LSPosed 的 LoadPackageParam
     * 不直接给 Context，得等 Activity attach。但 Settings 读 SharedPreferences
     * 需要 Context —— 所以这里传 null，各引擎在第一次 onResume 时再拿到真实 Context
     * （它们内部都有 `appCtx` 字段，onResume 路径会补上）。
     */
    private static void installExtraEngines() {
        try {
            PurifyEngine.install(loader);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": PurifyEngine 安装失败 " + t);
        }
        try {
            SpoofEngine.install(null, loader);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": SpoofEngine 安装失败 " + t);
        }
        try {
            DeviceSpoof.install(null, loader);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": DeviceSpoof 安装失败 " + t);
        }
        try {
            GpsSpoof.install(null, loader);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": GpsSpoof 安装失败 " + t);
        }
        try {
            UiEngine.install(null, loader);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": UiEngine 安装失败 " + t);
        }
    }

    /** 宿主 ClassLoader，给 ClassFinder 用。 */
    private static volatile ClassLoader loader;

    /**
     * ClassFinder 需要宿主 Context 才能读写缓存，而 Context 只有到
     * Activity.onResume 才拿得到，所以延迟到那时初始化，只做一次。
     */
    private static volatile boolean finderReady;

    private static synchronized void ensureFinder(Activity a) {
        if (finderReady || loader == null) return;
        String ver = "unknown";
        try {
            android.content.pm.PackageInfo pi =
                    a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            ver = pi.versionName + "/" + pi.versionCode;
            Diag.hostVersion = ver;
        } catch (Throwable ignored) {}
        try {
            ClassFinder.init(a.getApplicationContext(), loader, ver);
            finderReady = true;
            installModelHooks();
        } catch (Throwable t) {
            finderReady = false;
            Diag.error("finder-init", t);
            XposedBridge.log(TAG + ": ClassFinder init failed " + t);
        }
    }

    private static synchronized void installModelHooks() {
        if (modelHooksInstalled || loader == null) return;
        modelHooksInstalled = hookAweme(loader);
    }

    /** hook Aweme 的少量 getter，被调用即视为当前展示的作品。 */
    private static boolean hookAweme(ClassLoader cl) {
        // ClassFinder 三级回落：缓存 → 已知类名 → DexKit 特征搜索。
        // 此处 Context 还拿不到，ClassFinder 会以无缓存模式工作，仍可用已知名和 DexKit。
        Class<?> aweme = ClassFinder.find(ClassFinder.Model.AWEME);
        if (aweme == null) {
            XposedBridge.log(TAG + ": Aweme 类未找到，等 Context 就绪后重试");
            return false;
        }
        XposedBridge.log(TAG + ": Aweme = " + aweme.getName());

        int hooked = 0;
        // getMethods() 含继承链；getDeclaredMethods() 会漏掉父类的 getter
        for (Method m : aweme.getDeclaredMethods()) {
            if (hooked >= MAX_PROBES) break;
            if (!isProbe(m)) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        remember(p.thisObject);
                    }
                });
                hooked++;
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": hook " + m.getName() + " 失败 " + t);
            }
        }
        XposedBridge.log(TAG + ": hooked " + hooked + " 个 getter");
        Diag.awemeGetters = hooked;
        if (hooked == 0) {
            XposedBridge.log(TAG + ": 一个 getter 都没 hook 上，拿不到当前作品");
            Diag.error("aweme", "getter 全部 hook 失败");
        }
        return hooked > 0;
    }

    /** 无参 + 返回引用类型（宿主对象 / List / String），且不是 Object 自带的。 */
    private static boolean isProbe(Method m) {
        if (m.getParameterCount() != 0) return false;
        if (m.getDeclaringClass() == Object.class) return false;
        Class<?> r = m.getReturnType();
        if (r.isPrimitive() || r == void.class) return false;
        String rn = r.getName();
        return rn.startsWith("com.ss.")
            || rn.startsWith("com.bytedance.")
            || java.util.List.class.isAssignableFrom(r)
            || r == String.class;
    }

    /** 实例 → videoId。同一对象只反射一次。 */
    private static final java.util.WeakHashMap<Object, String> ID_CACHE =
            new java.util.WeakHashMap<>();

    /**
     * 把见到的作品按 videoId 记下。
     *
     * v1.41 性能修：原来**每次 getter 都反射读一次 videoId**。刷视频时宿主对
     * 大量 Aweme 高频调 getter（预加载、绑定视图），每秒成百上千次 → 反射累积
     * 成掉帧。现在：同一个对象重复进来只更新时间戳（零反射）；换了对象才查
     * ID_CACHE，查不到才反射一次并缓存。
     */
    private static void remember(Object aweme) {
        if (aweme == null) return;
        long now = System.currentTimeMillis();
        Diag.getterCalls++;
        if (aweme == lastSeen) {
            lastSeenAt = now;
            return;
        }
        lastSeen = aweme;
        lastSeenAt = now;
        try { traceSeen(String.valueOf(AwemeModel.videoId(aweme))); } catch (Throwable ignored) { }
        try {
            String vid = ID_CACHE.get(aweme);
            if (vid == null) {
                Diag.idReflects++;
                vid = AwemeModel.videoId(aweme);
                if (vid != null) ID_CACHE.put(aweme, vid);
            }
            if (vid != null) {
                CACHE.put(vid, aweme);
                TOUCH.put(vid, now);
                Diag.cacheSize = CACHE.size();
            }
        } catch (Throwable ignored) {
            // 读不出 videoId 不影响 lastSeen 退路
        }
    }

    /**
     * 挑出屏幕上那条。
     *
     * ===== v1.58：改用「渲染信号」，弃用 lastSeen =====
     *
     * ❌ v1.37 的 lastSeen 优先是错的。真机诊断（2026-09-25 18:12）证明：
     *   作品切换轨迹里，两条视频的 getter 在**同一毫秒内交替**：
     *     18:12:47.739 v14044g…（在播）
     *     18:12:47.739 v24044gl…（预加载目标）
     *     18:12:47.740 v14044g…
     *     18:12:47.740 v24044gl…
     *   lastSeen 是"最近被 256 个无参 getter 读过的对象"，**没有"正在播"
     *   的语义**。预加载下一条时宿主同样狂调它的 getter，于是 lastSeen
     *   在两条之间来回跳 —— 最终落哪条纯看线程调度，时而对时而错。
     *   这是设计缺陷，不是概率问题；加"稳定门槛"（v4.25）只会让**错的那条更稳定**。
     *
     * ✅ 新判据按可信度排序：
     *   1. RenderTracker.renderAid()  —— 真正上屏的 awemeId（onRenderFirstFrame）
     *   2. 没有任何渲染信息时，才退回 lastSeen（老设备/新宿主兜底）
     *
     * 为什么渲染信号可信：预加载**不会**触发 onRenderFirstFrame ——
     * 那是"第一帧真的画到屏幕上"的回调。它只在用户肉眼看到的切换时发生。
     */
    private static final long GRACE_MS = 1500L;

    /** 给方案 A 用：当前作品的干净地址来源。 */
    static Object currentForSwap() {
        return pickCurrent();
    }

    private static Object pickCurrent() {
        // ① 首选：真正上屏的那条（onRenderFirstFrame 记下的 awemeId 反查）
        //
        // ❌ v1.58 这里在"渲染说得出 aid、但 CACHE 里查不到"时**直接返回 null**，
        // 我当时的理由是"退回 lastSeen 就是退回那条错的"。真机证明这是**过度修正**：
        // 诊断出现 `当前作品判据 render 命中但 CACHE 无此条(7687902327973432583)`
        // 与 `取到作品 否（滑动一下再试）` —— 卡片直接空了，比给错更糟。
        //
        // 根因：CACHE 上限只有 16 条，而 256 个 getter 探针**不保证**覆盖到
        // 屏幕那条（上一次诊断的缓存清单里同样找不到用户在看的那条）。
        // 渲染信号能**点名**它，但没有对象引用就取不到地址。
        //
        // 正确策略：渲染是**优先级**，不是**否决权**。
        // 查得到就用（最可信）；查不到就退回旧逻辑，至少给出东西 ——
        // 且把原因写进诊断，让"为什么退回了"可见。
        String aid = RenderTracker.renderAid();
        if (aid != null) {
            Object hit = findByAwemeId(aid);
            if (hit != null) {
                Diag.pickReason = "render（上屏 awemeId 命中）";
                return hit;
            }
            Diag.pickReason = "render 点名✓ 但 CACHE 无此条(" + aid + ") → 退回";
        }

        // ② 播完了：屏幕上可能停在已播完的条上，退回 lastSeen 更合理
        if (aid == null && RenderTracker.justCompleted()) {
            Object cur = lastSeen;
            Diag.pickReason = "刚播完 → lastSeen";
            return cur;
        }

        // ③ 兜底：lastSeen → playingId。每一步都记明原因，便于下次定位。
        Object cur = lastSeen;
        if (cur != null) {
            if (aid == null) Diag.pickReason = "无渲染信号 → lastSeen（兜底）";
            return cur;
        }
        String playing = PlayerTracker.playingId();
        Object hit = (playing == null) ? null : CACHE.get(playing);
        if (hit != null) {
            Diag.pickReason = "lastSeen 空 → playingId 兜底命中";
        } else if (aid == null) {
            Diag.pickReason = "三者均无";
        }
        return hit;
    }

    /**
     * 用 awemeId 在 CACHE 里反查作品对象。
     *
     * CACHE 是 videoId → Aweme，而渲染回调给的是 awemeId，两者不同，
     * 所以要遍历比对。CACHE 上限 16 条，遍历代价可忽略。
     */
    private static Object findByAwemeId(String aid) {
        if (aid == null) return null;
        java.util.List<Object> vals;
        synchronized (CACHE) {
            vals = new java.util.ArrayList<>(CACHE.values());
        }
        for (Object a : vals) {
            if (a == null) continue;
            try {
                if (aid.equals(AwemeModel.awemeId(a))) return a;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    /**
     * CACHE 全量清单，给诊断用。
     *
     * 为什么必须有：现在无法确认**照片对象到底进过 CACHE 没有**。
     * 若进了，是优先级问题（本版已改）；若没进，说明照片帖子走的是另一套
     * getter，那要换思路 —— 光改优先级没用。这一节能一次分辨两者。
     */
    public static java.util.Map<String, String> cacheDump() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        long now = System.currentTimeMillis();
        try {
            java.util.List<String> keys;
            synchronized (CACHE) {
                keys = new java.util.ArrayList<>(CACHE.keySet());
            }
            if (keys.isEmpty()) {
                out.put("(空)", "CACHE 无条目");
                return out;
            }
            for (String k : keys) {
                Object a = CACHE.get(k);
                if (a == null) continue;
                StringBuilder b = new StringBuilder();
                try {
                    Object t = com.aplm123.dl.util.Refl.field(a, "awemeType");
                    b.append("type=").append(t == null ? "?" : t);
                } catch (Throwable ig) { b.append("type=?"); }
                try {
                    java.util.List<AwemeModel.Item> items = AwemeModel.images(a);
                    b.append("  images=").append(items.size());
                    int live = 0;
                    for (AwemeModel.Item it : items) if (it.isLive()) live++;
                    if (live > 0) b.append("(live ").append(live).append(')');
                } catch (Throwable ig) { b.append("  images=err"); }
                try {
                    b.append("  aid=").append(AwemeModel.awemeId(a));
                } catch (Throwable ig) { }
                Long at = TOUCH.get(k);
                b.append("  触碰前 ").append(at == null ? "?" : ((now - at) / 1000) + "s");
                out.put(k, b.toString());
            }
        } catch (Throwable t) {
            out.put("(读取失败)", String.valueOf(t));
        }
        return out;
    }

    /**
     * Activity 用于取得宿主 Context，并挂诊断悬浮球。
     * 保存按钮仍由 SharePanelHook 负责。
     */
    private static void hookActivityLifecycle() {
        if (activityHookInstalled) return;
        activityHookInstalled = true;
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Activity a = (Activity) p.thisObject;
                ensureFinder(a);
                mountDiagBall(a);
                WatermarkSwap.installOnce(a);   // v1.48 方案 A：有 Context 后才装
                // ★ v1.61：把真实 Context 喂给各扩展引擎（安装时还拿不到）
                try {
                    Context app = a.getApplicationContext();
                    SpoofEngine.setContext(app);
                    DeviceSpoof.setContext(app);
                    GpsSpoof.setContext(app);
                    UiEngine.setContext(app);

                    // ★ v6.5：跨进程配置通道。
                    //
                    // 这两行是「独立 App 里拨的开关到底算不算数」的唯一答案：
                    //   registerHostReceiver —— 从此宿主进程能收到 App 推来的配置；
                    //   requestSync         —— 宿主刚起来时反向拉一次全量，
                    //                          否则用户"退掉 TikTok 改设置再打开"
                    //                          这条最常见的路径永远同步不到。
                    // 都必须等这里：安装期（handleLoadPackage）拿不到 Context，
                    // 而 createPackageContext 在 Android 11+ 会因包可见性抛异常。
                    com.aplm123.dl.store.ConfigBus.registerHostReceiver(app);
                    com.aplm123.dl.store.ConfigBus.requestSync(app);
                } catch (Throwable ignored) { }
            }
        });
    }

    /**
     * 诊断悬浮球。挂在每个 onResume —— FloatBall.attach 自己去重，
     * 而宿主切 Activity 后 DecorView 换了，不重新挂就不见了。
     *
     * 开关关掉时主动 detach，不然已经贴上去的那个要等 Activity 重建才消失。
     * 整体包 try —— 诊断 UI 出任何问题都不得影响保存功能。
     */
    /**
     * v1.57-UI：供设置浮层**立即**挂/拆悬浮球用。
     *
     * 为什么需要：设置面板是 Dialog，关它不会走宿主 Activity 的
     * onPause→onResume，所以挂在 onResume 上的挂载点永远等不到 ——
     * 用户改了开关但界面不生效（v4.2 SettingsSheet 里记的坑）。
     * 这里把已有的 mountDiagBall 暴露出来，改完开关立刻调用。
     */
    public static void mountDiagBallNow(Activity a) {
        try { mountDiagBall(a); } catch (Throwable ignored) { }
    }

    private static void mountDiagBall(final Activity a) {
        try {
            if (!Settings.diagBall(a)) {
                FloatBall.detach(a);
                return;
            }
            FloatBall.attach(a,
                    new Runnable() {
                        // 点击分流：下载中/刚结束 → 下载卡片；空闲 → 诊断。
                        // 判断放在回调内部而非 attach 时，因为球只挂一次，
                        // 而状态是随时变的。
                        @Override public void run() {
                            // ❌ 原判断是 state() != IDLE：下载完成后 state 变 DONE
                            // 且**永不回到 IDLE**，于是只要成功下载过一次，
                            // 悬浮球就永久指向下载卡片，诊断再也点不出来。
                            // 这与 v1.4 修掉的死锁同型（入口自身依赖被诊断的对象），
                            // 我在 v1.8 又亲手造了一个。改用 active()：
                            // 只在 CONNECTING/RUNNING 时开卡片。
                            // v1.36：视频下载只显示球上百分比，点球不再弹卡片
                            //（用户要求）。下载中点击给一句进度提示即可。
                            if (Progress.active()) {
                                DiagUi.toast(a, Progress.stateText() + " " + Progress.percent()
                                        + "% · " + Progress.humanBytes(Progress.done())
                                        + " / " + Progress.humanBytes(Progress.total()));
                            } else {
                                DiagUi.showReport(a);
                            }
                        }
                    },
                    new Runnable() {
                        @Override public void run() { DiagUi.copyReport(a); }
                    });
        } catch (Throwable t) {
            Diag.error("diagBall", t);
        }
    }

    /** 当前作品的完整信息，给诊断报告用。每项自己兜异常。 */
    public static java.util.Map<String, String> currentDetail(Context ctx) {
        java.util.Map<String, String> r = new java.util.LinkedHashMap<>();
        Object a = pickCurrent();
        if (a == null) {
            r.put("取到作品", "否（滑动一下再试）");
            return r;
        }
        r.put("取到作品", "是");
        r.put("对象类", a.getClass().getName());
        put(r, "aweme_id", AwemeModel.awemeId(a));
        put(r, "video_id", AwemeModel.videoId(a));
        put(r, "描述", AwemeModel.desc(a));

        try {
            List<AwemeModel.Item> items = AwemeModel.images(a);
            r.put("图集项数", String.valueOf(items.size()));
            int live = 0;
            for (AwemeModel.Item it : items) if (it.isLive()) live++;
            r.put("其中实况", String.valueOf(live));
            for (int i = 0; i < items.size() && i < 3; i++) {
                put(r, "图" + (i + 1), items.get(i).image);
                if (items.get(i).video != null) put(r, "图" + (i + 1) + "动态", items.get(i).video);
            }
        } catch (Throwable t) {
            r.put("图集", "读取失败 " + t);
        }

        // 两档画质都算：看得出取址是不是只有一路能成
        try { put(r, "高清地址", AwemeModel.videoUrl(a, false)); }
        catch (Throwable t) { r.put("高清地址", "失败 " + t); }
        try { put(r, "省流地址", AwemeModel.videoUrl(a, true)); }
        catch (Throwable t) { r.put("省流地址", "失败 " + t); }

        try {
            Object u = UserModel.of(a);
            put(r, "作者", UserModel.nickname(u));
            put(r, "作者 uid", UserModel.uid(u));
            put(r, "作者头像", UserModel.avatarUrl(u));
            put(r, "主页背景", UserModel.coverUrl(u));
        } catch (Throwable t) {
            r.put("作者", "读取失败 " + t);
        }

        try {
            put(r, "音乐", MusicModel.title(a));
            put(r, "音乐作者", MusicModel.author(a));
            put(r, "音乐地址", MusicModel.url(a));
        } catch (Throwable t) {
            r.put("音乐", "读取失败 " + t);
        }

        try { put(r, "作者备注", currentAuthorNote(ctx)); }
        catch (Throwable ignored) { }

        return r;
    }

    /**
     * 当前作品的**全字段转储**。给诊断报告用。
     *
     * 为什么需要：图5 那个「视频信息」面板要的发布地址、发布时间、时长、
     * 点赞/评论/收藏/分享，字段名我一个都没有实证 —— IP 归属地是较新功能，
     * 可能叫 ipAttribution / anchorInfo / cityCode，猜着写死必然错。
     * 这里把 Aweme 顶层与第二层的所有非空字段原样打出来，
     * 拿真机日志比对后再写取值代码，不猜。
     *
     * 下钻只一层：statistics / video / author / music 都在第二层，
     * 再深会把整棵对象图打出来，报告没法看。
     */
    public static java.util.Map<String, String> currentFieldDump() {
        java.util.Map<String, String> r = new java.util.LinkedHashMap<>();
        Object a = pickCurrent();
        if (a == null) {
            r.put("(无作品)", "滑动一下再试");
            return r;
        }
        r.put("(顶层类)", a.getClass().getName());
        try {
            // 先抓优先字段，保证它们一定在报告里
            for (String key : DUMP_PRIORITY) {
                Object v = com.aplm123.dl.util.Refl.field(a, key);
                if (v == null) continue;
                r.put("★" + key, dumpBrief(v));
                if (isHostObj(v)) dumpInto(r, v, "★" + key + ".", 1);
            }
            dumpInto(r, a, "", 0);
        } catch (Throwable t) {
            r.put("(转储失败)", String.valueOf(t));
        }
        return r;
    }

    /** 字段上限。Aweme 字段极多，无上限会让报告膨胀到没法读。 */
    /**
     * 字段上限。
     *
     * ❌ 原值 320：真机日志证实**系统性丢字段** —— 反射按字母序返回字段，
     * 320 条在 TikTok 的 Aweme 上刚排到 "awemeACLShareInfo" 就满了，
     * 于是 images / imagePostStruct / video / statistics 这些
     * 字母表后半段的关键字段一个都没输出。而它们恰恰是要找的。
     * 提到 1200，并配合 dumpPriority 先输出关键字段。
     */
    private static final int DUMP_LIMIT = 1200;

    /**
     * 优先转储的字段。先按名字精确抓这些，再走字母序补其余 ——
     * 光靠提高上限不够稳：字段总数可能仍然超限，
     * 而关键字段必须保证出现。
     */
    private static final String[] DUMP_PRIORITY = {
        "video", "images", "imagePostStruct", "imagePost", "imageInfos",
        "statistics", "awemeType", "aweme_type", "createTime", "duration",
        "music", "anchors", "photoModeImageInfo", "slidesMusicBeats",
    };

    private static void dumpInto(java.util.Map<String, String> out, Object obj,
                                 String prefix, int depth) {
        if (obj == null || depth > 1 || out.size() > DUMP_LIMIT) return;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            java.lang.reflect.Field[] fs;
            try {
                fs = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (java.lang.reflect.Field f : fs) {
                if (out.size() > DUMP_LIMIT) return;
                if (f.isSynthetic()) continue;
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(obj);
                } catch (Throwable t) {
                    continue;
                }
                if (v == null) continue;           // 空字段没有信息量还刷屏

                String key = prefix + f.getName();
                out.put(key, dumpBrief(v));

                // 只对宿主自己的对象下钻，不钻系统类
                if (depth < 1 && isHostObj(v)) dumpInto(out, v, key + ".", depth + 1);
            }
        }
    }

    private static boolean isHostObj(Object v) {
        String n = v.getClass().getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.");
    }

    /** 值的简表示。地址完整保留 —— 那正是要找的东西。 */
    private static String dumpBrief(Object v) {
        if (v instanceof String) {
            String s = (String) v;
            int max = s.startsWith("http") ? 220 : 120;
            return "\"" + (s.length() > max ? s.substring(0, max) + "…" : s) + "\"";
        }
        if (v instanceof Number || v instanceof Boolean || v instanceof Character) {
            return String.valueOf(v);
        }
        if (v instanceof java.util.List) {
            java.util.List<?> l = (java.util.List<?>) v;
            if (l.isEmpty()) return "List[0]";
            Object f0 = l.get(0);
            return "List[" + l.size() + "] first="
                    + (f0 == null ? "null"
                       : (f0 instanceof String ? dumpBrief(f0) : f0.getClass().getSimpleName()));
        }
        return v.getClass().getSimpleName();
    }

    private static void put(java.util.Map<String, String> r, String k, String v) {
        r.put(k, (v == null || v.isEmpty()) ? "-" : v);
    }

    /** 当前作品是否取得到。给面板判断按钮文案用。 */
    public static boolean hasCurrent() { return pickCurrent() != null; }
    /** 供 UI 层取当前作品；没有就是 null。 */
    public static Object current() { return pickCurrent(); }

    /**
     * ★ v1.59d：给探针专用 —— 绕过 pickCurrent() 的判定，直接给"最后见到的作品"。
     *
     * 为什么需要：图集字段探针的目的是**看真实字段结构**，它不关心"这条是不是
     * 屏幕上那条"。而 pickCurrent() 在 render 点名但 CACHE 未覆盖时会走兜底，
     * 极端情况下可能返回 null —— 那正是最需要探针的时候反而拿不到对象。
     * 这里直接返回 lastSeen，保证探针永远有东西可 dump。
     */
    public static Object lastSeenForProbe() { return lastSeen; }

    public static String currentAwemeId() {
        Object a = pickCurrent();
        return a == null ? null : AwemeModel.awemeId(a);
    }

    /** 视频信息面板用的多行文本。字段名均已由真机 models.jsonl 确认。 */
    public static String currentInfo() {
        Object a = pickCurrent();
        if (a == null) return "还没读到作品数据，滑一下再试";
        StringBuilder b = new StringBuilder();
        b.append("aid: ").append(AwemeModel.awemeId(a)).append('\n');
        Object user = UserModel.of(a);
        if (user != null) {
            String nick = UserModel.nickname(user);
            if (nick != null) b.append("作者: ").append(nick).append('\n');
        }
        String music = MusicModel.title(a);
        if (music != null) b.append("音乐: ").append(music).append('\n');
        int imgs = AwemeModel.images(a).size();
        b.append("类型: ").append(imgs > 0 ? ("图集 " + imgs + " 项") : "视频").append('\n');
        String d = AwemeModel.desc(a);
        b.append("描述: ").append(d == null || d.isEmpty() ? "(无)" : d);
        return b.toString();
    }

    /** 下载当前作品的背景音乐。 */
    public static void saveMusic(final Context ctx) {
        final Object aweme = pickCurrent();
        if (aweme == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        new Thread(new Runnable() { @Override public void run() {
            try {
                String url = MusicModel.url(aweme);
                if (url == null) throw new Exception("这条作品没有可下载的音乐地址");
                String title = MusicModel.title(aweme);
                String name = Hosts.current().filePrefix + "music_" + (title == null ? AwemeModel.awemeId(aweme) : safe(title)) + ".mp3";
                Media.saveAudio(ctx, name, Media.fetch(url, Hosts.current().referer));
                toast(ctx, "音乐已保存：" + (title == null ? name : title));
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": music failed " + t);
                toast(ctx, "音乐保存失败：" + t.getMessage());
            }
        }}, "aplm-dl-music").start();
    }

    /**
     * 下载**作品封面**。与 saveAuthorCover（作者主页背景）是不同的东西。
     *
     * video.cover 这个字段名实测未混淆（UrlFinder 的 dump 注释有依据），
     * 所以直接按名取，不必走 UrlFinder 的打分 ——
     * 那套打分反而**故意给 cover 降权 60**（找播放地址时封面是干扰项）。
     */
    /**
     * ★ v1.59c：作品封面地址（供 UI 略图复用）。
     *
     * 与 saveCover 用同一套取值顺序：originCover（最清晰）→ cover → dynamicCover。
     * 抽成公开方法是为了让「视频信息」面板里的略图与"保存封面"共用一条通路，
     * 避免两处各写一遍取值逻辑、日后改一处漏一处。
     *
     * @return 封面地址；读不到返回 null（调用方据此决定要不要放略图）。
     */
    public static String coverUrl(Object aweme) {
        if (aweme == null) return null;
        try {
            Object video = com.aplm123.dl.util.Refl.field(aweme, "video");
            if (video == null) return null;
            for (String[] names : new String[][]{
                    {"originCover", "origin_cover"},
                    {"cover"},
                    {"dynamicCover", "dynamic_cover"}}) {
                String url = Urls.from(com.aplm123.dl.util.Refl.field(video, names));
                if (url != null) return url;
            }
        } catch (Throwable ignored) {
            // 读不到就当没有，UI 侧会退回"无略图"布局
        }
        return null;
    }

    /**
     * ★ v1.59c：当前作品的高清播放地址（供 UI 略图复用）。
     *
     * 优先高清、退回省流 —— 与「视频信息」行里那个下载按钮点下去拿到的
     * 是同一条地址，保证略图所见即所得。
     */
    public static String currentVideoUrl(Context ctx) {
        try {
            Object aweme = pickCurrent();
            if (aweme == null) return null;
            boolean small = Settings.preferSmall(ctx);
            return UrlFinder.video(aweme, small);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void saveCover(final Context ctx) {
        final Object aweme = pickCurrent();
        if (aweme == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        new Thread(new Runnable() { @Override public void run() {
            try {
                // ★ v1.59c：取值逻辑抽到 coverUrl()，与 UI 略图共用一条通路。
                String url = coverUrl(aweme);
                if (url == null) throw new Exception("这条作品读不到封面地址");
                String id = AwemeModel.awemeId(aweme);
                Media.saveImage(ctx, Hosts.current().filePrefix + "cover_" + id + ".jpg",
                        "image/jpeg", Media.fetch(url, Hosts.current().referer));
                toast(ctx, "封面已保存");
            } catch (Throwable t) {
                Diag.error("cover", t);
                XposedBridge.log(TAG + ": cover failed " + t);
                toast(ctx, "封面保存失败：" + t.getMessage());
            }
        }}, "aplm-dl-cover").start();
    }

    /** 下载作者主页背景图。 */
    public static void saveAuthorCover(final Context ctx) {
        final Object aweme = pickCurrent();
        Object user = aweme == null ? null : UserModel.of(aweme);
        if (user == null) { toast(ctx, "还没读到作者数据"); return; }
        final Object u = user;
        new Thread(new Runnable() { @Override public void run() {
            try {
                String url = UserModel.coverUrl(u);
                if (url == null) throw new Exception("该作者没有设置主页背景图");
                String uid = UserModel.uid(u);
                Media.saveImage(ctx, Hosts.current().filePrefix + "cover_" + (uid == null ? "author" : uid) + ".jpg",
                        "image/jpeg", Media.fetch(url, Hosts.current().referer));
                toast(ctx, "背景图已保存");
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": cover failed " + t);
                toast(ctx, "背景图保存失败：" + t.getMessage());
            }
        }}, "aplm-dl-cover").start();
    }

    /** 视频插眼：把 aid 记进本地库。 */
    public static void pickVideo(Context ctx) {
        Object a = pickCurrent();
        if (a == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        String aid = AwemeModel.awemeId(a);
        String title = brief(a);
        WardDatabase.Dao db = Ward.dao(ctx);
        if (db.exists(WardEntity.KIND_VIDEO, aid)) {
            db.delete(WardEntity.KIND_VIDEO, aid);
            toast(ctx, "已取消视频插眼");
        } else {
            // ★ v1.60b：一并存作者头像与昵称 —— 列表要显示头像，统计页要按作者聚合。
            // 读不到（老宿主/字段变动）就传 null，UI 侧退回占位图。
            String avatar = null, nick = null;
            try {
                Object user = UserModel.of(a);
                if (user != null) {
                    avatar = UserModel.avatarUrl(user);
                    nick = UserModel.nickname(user);
                }
            } catch (Throwable ignored) { }
            db.insert(WardEntity.KIND_VIDEO, aid, title, null, avatar, nick);
            toast(ctx, "已插眼：" + title);
        }
    }

    /** 作者插眼。 */
    public static void pickAuthor(Context ctx) {
        Object a = pickCurrent();
        Object user = a == null ? null : UserModel.of(a);
        if (user == null) { toast(ctx, "还没读到作者数据"); return; }
        String uid = UserModel.uid(user);
        if (uid == null) { toast(ctx, "读不到作者 id"); return; }
        String nick = UserModel.nickname(user);
        String avatar = UserModel.avatarUrl(user);
        WardDatabase.Dao db = Ward.dao(ctx);
        if (db.exists(WardEntity.KIND_AUTHOR, uid)) {
            db.delete(WardEntity.KIND_AUTHOR, uid);
            toast(ctx, "已取消主页插眼");
        } else {
            // ★ v1.60b：title 存昵称（作者没有"作品描述"），nick/avatar 各归其位
            db.insert(WardEntity.KIND_AUTHOR, uid, nick, null, avatar, nick);
            toast(ctx, "已插眼作者：" + (nick == null ? uid : nick));
        }
    }

    /**
     * ★ v1.60b：给老记录补全头像/昵称。
     *
     * 用途：v1 时期插入的记录 avatar/nick 都是 NULL（当时还没这两列）。
     * 用户停在某条作品上时，如果它**已在库里但缺头像**，顺手补上 ——
     * 用户不需要做任何操作，用几次列表就自然全了。
     *
     * 只在两个字段**都为空**时才写，避免覆盖用户可能已手动改过的值。
     *
     * @return 是否补到了（给诊断计数用，不影响 UI）
     */
    public static boolean backfillProfile(Context ctx) {
        try {
            Object a = pickCurrent();
            if (a == null) return false;
            Object user = UserModel.of(a);
            if (user == null) return false;
            final String avatar = UserModel.avatarUrl(user);
            final String nick = UserModel.nickname(user);
            if (avatar == null && nick == null) return false;

            WardDatabase.Dao db = Ward.dao(ctx);
            boolean did = false;
            String aid = AwemeModel.awemeId(a);
            if (aid != null && db.exists(WardEntity.KIND_VIDEO, aid)
                    && needsProfile(db, WardEntity.KIND_VIDEO, aid)) {
                db.updateProfile(WardEntity.KIND_VIDEO, aid, avatar, nick);
                did = true;
            }
            String uid = UserModel.uid(user);
            if (uid != null && db.exists(WardEntity.KIND_AUTHOR, uid)
                    && needsProfile(db, WardEntity.KIND_AUTHOR, uid)) {
                db.updateProfile(WardEntity.KIND_AUTHOR, uid, avatar, nick);
                did = true;
            }
            return did;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 该条是否缺头像/昵称（两个都空才需要补）。 */
    private static boolean needsProfile(WardDatabase.Dao db, String kind, String targetId) {
        try {
            for (WardEntity e : db.query(kind)) {
                if (!targetId.equals(e.targetId)) continue;
                return isBlank(e.avatar) && isBlank(e.nick);
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static boolean isBlank(String s) { return s == null || s.isEmpty(); }

    /** 作者备注：对应 参考实现「设置备注」。 */
    public static void setAuthorNote(Context ctx, String note) {
        Object a = pickCurrent();
        Object user = a == null ? null : UserModel.of(a);
        if (user == null) { toast(ctx, "还没读到作者数据"); return; }
        String uid = UserModel.uid(user);
        if (uid == null) { toast(ctx, "读不到作者 id"); return; }
        WardDatabase.Dao db = Ward.dao(ctx);
        if (!db.exists(WardEntity.KIND_AUTHOR, uid)) {
            db.insert(WardEntity.KIND_AUTHOR, uid, UserModel.nickname(user), note,
                    UserModel.avatarUrl(user), UserModel.nickname(user));
        } else {
            db.updateNote(WardEntity.KIND_AUTHOR, uid, note);
        }
        toast(ctx, note == null || note.isEmpty() ? "已清除备注" : "备注已保存：" + note);
    }

    /** 插眼列表文本。 */
    public static String pickListText(Context ctx) {
        return Ward.dao(ctx).listText();
    }

    /** 当前作者已存的备注，供输入框回填。 */
    public static String currentAuthorNote(Context ctx) {
        Object a = pickCurrent();
        Object user = a == null ? null : UserModel.of(a);
        if (user == null) return null;
        String uid = UserModel.uid(user);
        return uid == null ? null : Ward.dao(ctx).noteOf(WardEntity.KIND_AUTHOR, uid);
    }

    /** 文件名里去掉路径分隔符等危险字符。 */
    private static String safe(String s) {
        return s.replaceAll("[^\\p{L}\\p{N} _-]", "_").trim();
    }

    public static boolean currentHasImages() {
        Object a = pickCurrent();
        return a != null && !AwemeModel.images(a).isEmpty();
    }

    public static String currentDescription() {
        Object aweme = pickCurrent();
        String d = aweme == null ? "暂无作品描述" : AwemeModel.desc(aweme);
        return d == null || d.length() == 0 ? "暂无作品描述" : d;
    }

    /** 保存当前作品。下载在后台线程做。 */
    /** 点击发生在哪个 View 上 —— 进度球就挂进那个窗口。 */
    public static volatile View ballAnchor;

    /**
     * v1.36 统一下载入口（我们加的按钮 + 接管的原生按钮都走这里）。
     *
     * 多图作品先弹「选择照片」——原生下载图片也是先选再存，
     * 用户明确要求保留这个选择环节；单图/视频直接下。
     */
    public static void saveCurrentUnified(final Context ctx) {
        saveCurrentUnified(ctx, pickCurrent());
    }

    /**
     * ★ v6.3：带快照的重载。
     *
     * 信息卡显示的作品与真正要下载的作品必须是同一条。
     * 调用方手里已经握着打开面板那一刻的 aweme，传进来就不必再
     * pickCurrent() 一次 —— 那次重新选取会被预加载带偏，
     * 导致「信息卡显示 A、存下来的是 B」。
     */
    public static void saveCurrentUnified(final Context ctx, final Object aweme) {
        if (aweme == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        java.util.List<AwemeModel.Item> items = null;
        try { items = AwemeModel.images(aweme); } catch (Throwable ignored) { }
        final android.app.Activity act = activityOf(ctx);
        if (items == null || items.size() <= 1 || act == null) {
            saveCurrent(ctx, aweme);
            return;
        }
        final java.util.List<AwemeModel.Item> list = items;
        final String id = AwemeModel.awemeId(aweme);
        // ★ v1.59f：改用缩略图网格面板（原来是 AlertDialog 的「照片 1/2/3」文字列表，
        // 用户反馈盲选 + 风格割裂）。选择语义与下载逻辑完全不变：
        // 选中后仍交给 saveItems 落盘，本方法不碰下载。
        try {
            com.aplm123.dl.ui.PhotoPickSheet.show(act, list,
                    new com.aplm123.dl.ui.PhotoPickSheet.Picker() {
                        @Override public void onPick(java.util.List<AwemeModel.Item> chosen) {
                            final java.util.List<AwemeModel.Item> pick = chosen;
                            new Thread(new Runnable() {
                                @Override public void run() {
                                    saveItems(ctx, aweme, id, pick);
                                }
                            }, "aplm-dl-photo").start();
                        }
                    });
        } catch (Throwable t) {
            Diag.error("pickPhoto", t);
            saveCurrent(ctx, aweme);   // 面板失败兜底：全下（与旧实现同策略）
        }
    }

    /**
     * 从任意 Context 解析出 Activity。
     * v1.37：分享面板是 Dialog，其 View 的 context 是 ContextThemeWrapper，
     * `ctx instanceof Activity` 为 false → 挂球直接被跳过，用户"没看到悬浮球"。
     */
    private static android.app.Activity activityOf(Context c) {
        while (c instanceof android.content.ContextWrapper) {
            if (c instanceof android.app.Activity) return (android.app.Activity) c;
            Context base = ((android.content.ContextWrapper) c).getBaseContext();
            if (base == c) break;
            c = base;
        }
        return null;
    }

    /** 下载结束后拆临时球。诊断球开着就不拆。 */
    private static void releaseProgressBall(final Context ctx, long delay, final boolean mine) {
        if (!mine) return;
        final android.app.Activity a = activityOf(ctx);
        if (a == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    FloatBall.detachProgress();
                    if (!Settings.diagBall(a)) FloatBall.detach(a);
                } catch (Throwable ignored) { }
            }
        }, delay);
    }

    public static void saveCurrent(final Context ctx) {
        saveCurrent(ctx, pickCurrent());
    }

    /** ★ v6.3：带快照的重载，理由同 saveCurrentUnified。 */
    public static void saveCurrent(final Context ctx, final Object aweme) {
        if (aweme == null) {
            toast(ctx, "还没读到作品数据，滑一下再试");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() { doSave(ctx, aweme); }
        }, "aplm-dl-save").start();
    }

    private static void doSave(Context ctx, Object aweme) {
        String id = AwemeModel.awemeId(aweme);
        boolean ballMine = false;
        try {
            List<AwemeModel.Item> items = AwemeModel.images(aweme);
            if (!items.isEmpty()) {
                saveItems(ctx, aweme, id, items);
                return;
            }
            String url = AwemeModel.videoUrl(aweme, Settings.preferSmall(ctx));
            if (url == null) {
                // 反射取址全部落空时用播放器看到的地址。
                // 它是当前正在播的那条，与屏幕上的作品一致。
                url = PlayerTracker.playingUrl();
                if (url != null) XposedBridge.log(TAG + ": fallback to player url");
            }
            if (url == null) throw new Exception("没找到视频地址");
            Diag.lastVideoUrl = url;

            // v1.36：视频下载**不弹卡片**，只挂悬浮球显示百分比
            //（用户参照图：球上红弧 + 百分比）。
            String name = Hosts.current().filePrefix + id + ".mp4";
            Progress.begin(name, Media.videoDir(ctx) + "/" + name);
            com.aplm123.dl.util.DownloadNotify.start(ctx, name);   // ★ v6.3 C3
            // 通知栏同步进度；完了立即卸掉，不让后续下载误用旧 ctx
            final android.content.Context nctx = ctx;
            com.aplm123.dl.util.Progress.setNotifier(
                    new com.aplm123.dl.util.Progress.Sink() {
                        @Override public void onProgress(long d, long t) {
                            com.aplm123.dl.util.DownloadNotify.update(
                                    nctx, com.aplm123.dl.util.Progress.percent(),
                                    com.aplm123.dl.util.Progress.speed());
                        }
                    });
            View anchor = ballAnchor;
            ballAnchor = null;
            ballMine = anchor != null ? FloatBall.attachProgress(anchor)
                                      : FloatBall.attachForProgress(activityOf(ctx));
            byte[] data = Media.fetch(url, Hosts.current().referer, true);
            Media.saveVideo(ctx, name, data);
            Progress.finish(Media.videoDir(ctx) + "/" + name);
            com.aplm123.dl.util.DownloadNotify.done(ctx, name, Media.videoDir(ctx) + "/" + name);
            com.aplm123.dl.util.RetryQueue.remove(ctx, id, name);   // ★ C7 成功则出队
            com.aplm123.dl.util.Progress.setNotifier(null);
            releaseProgressBall(ctx, 1500L, ballMine);   // 留 1.5s 让人看到 100%
            ballMine = false;

            Diag.lastSave = "视频 " + id;
            Diag.saved(true);
            toast(ctx, "已保存：" + brief(aweme));
        } catch (Throwable t) {
            Progress.fail(t.getMessage());
            com.aplm123.dl.util.DownloadNotify.fail(ctx, t.getMessage());   // ★ v6.3 C3
            com.aplm123.dl.util.Progress.setNotifier(null);
            // ★ v6.3 C7：失败入重试队列。用当前 aweme 的 id 和已知地址，
            // 重试时由调用方重新解析。
            try {
                com.aplm123.dl.util.RetryQueue.add(ctx,
                        com.aplm123.dl.util.RetryQueue.KIND_VIDEO,
                        Diag.lastVideoUrl, AwemeModel.awemeId(aweme),
                        Hosts.current().filePrefix + AwemeModel.awemeId(aweme) + ".mp4",
                        "Movies", t.getMessage());
            } catch (Throwable ignored) { }
            releaseProgressBall(ctx, 0L, ballMine);
            Diag.error("save", t);
            Diag.saved(false);
            XposedBridge.log(TAG + ": save failed " + t);
            // 读不出地址说明字段名猜错了，把真实结构打出来供适配
            if (!dumped) {
                dumped = true;
                Dumper.dump(aweme, "Aweme (save failed)");
            }
            toast(ctx, "保存失败：" + t.getMessage());
        }
    }

    /** 图集逐项保存；带动态部分的合成 Motion Photo。 */
    private static void saveItems(Context ctx, Object aweme, String id, List<AwemeModel.Item> items) {
        int ok = 0, liveCount = 0;
        for (int i = 0; i < items.size(); i++) {
            AwemeModel.Item it = items.get(i);
            // ★ v6.3（C1）：多选时按「原序号」命名，不是按选中顺序。
            // 否则只勾第 3、7 张时会存成 _1/_2，与单选时的文件名对不上，重复保存也碰不同名。
            int seq = it.index > 0 ? it.index : (i + 1);
            String base = Hosts.current().filePrefix + id + "_" + seq;
            try {
                byte[] img = Media.fetch(it.image, Hosts.current().referer);
                // v1.40：扩展名与 MIME 由字节决定。TikTok 图集常给 HEIC / WebP，
                // 写死 .jpg 会让相册按 JPEG 解 → "文件损坏"。
                com.aplm123.dl.util.ImgFmt.Fmt f = com.aplm123.dl.util.ImgFmt.detect(img);
                boolean live = false;
                if (it.isLive() && f.jpeg) {
                    // 实况还要求视频那路真是 MP4：HEIC 容器里也带 miaf/视频轨，
                    // 往非 JPEG 尾部拼 MP4 只会得到两头都解不开的文件。
                    byte[] vid = Media.fetch(it.video, Hosts.current().referer);
                    if (com.aplm123.dl.util.ImgFmt.detect(vid).mp4) {
                        Media.saveLivePhoto(ctx, base, img, vid);
                        live = true;
                        liveCount++;
                    } else {
                        Media.saveImage(ctx, base + "." + f.ext, f.mime, img);
                    }
                } else if (f.mp4) {
                    // ★ v6.3：TikTok 新版把图集项的地址直接给成 video/mp4
                    //（实况的动态部分被当成“静态图”下发）。
                    // MediaStore.Images 拒收 video/mp4 → 整个图集「保存 0/N」。
                    // 改存 Movies/，按视频入库。
                    Media.saveVideo(ctx, base + ".mp4", img);
                } else {
                    Media.saveImage(ctx, base + "." + f.ext, f.mime, img);
                }
                ok++;
                Diag.lastFormat = f.ext;
            } catch (Throwable t) {
                Diag.error("item" + i, t);
                XposedBridge.log(TAG + ": item " + i + " failed " + t);
                // ★ v6.3 C7：图集单项失败也入队
                try {
                    com.aplm123.dl.util.RetryQueue.add(ctx,
                            com.aplm123.dl.util.RetryQueue.KIND_IMAGE,
                            it.image, id, base, "Pictures", t.getMessage());
                } catch (Throwable ignored) { }
            }
        }
        // ★ v6.3 C3：图集没有进度环（多张分别下），只在结束时告知一次
        if (ok > 0) {
            com.aplm123.dl.util.DownloadNotify.done(ctx,
                    "图集 " + ok + "/" + items.size(), Media.imageDir(ctx) + "/");
        } else {
            com.aplm123.dl.util.DownloadNotify.fail(ctx, "图集全部下载失败");
        }
        Diag.lastSave = "图集 " + ok + "/" + items.size() + (liveCount > 0 ? "（含 " + liveCount + " 实况）" : "");
        Diag.saved(ok > 0);
        toast(ctx, "已保存 " + ok + " 项" + (liveCount > 0 ? "（含 " + liveCount + " 实况）" : "")
                + " · " + brief(aweme));
    }

    /** 作品描述的前几个字，放进 toast 供用户核对存的是不是想要的那条。 */
    private static String brief(Object aweme) {
        String d = AwemeModel.desc(aweme);
        if (d == null || d.isEmpty()) return "(无描述)";
        d = d.replace('\n', ' ').trim();
        return d.length() > 12 ? d.substring(0, 12) + "…" : d;
    }

    private static void toast(final Context ctx, final String msg) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                Toast.makeText(ctx, "aplm下载: " + msg, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
