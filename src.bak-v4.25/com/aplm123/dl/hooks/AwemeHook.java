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

import com.aplm123.dl.util.UrlUtil;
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
     */
    private static final Map<String, Object> CACHE =
        Collections.synchronizedMap(new LinkedHashMap<String, Object>(24, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Object> e) {
                return size() > 16;
            }
        });
    /** 播放器 hook 失败时的退路：最后见到的那条 */
    private static volatile Object lastSeen;

    /**
     * 分享面板打开时刻。
     *
     * 为什么记时刻而不是记对象：面板挂载那一刻宿主可能还没渲染当前
     * 作品，取到的对象仍是预加载留下的下一条，冻结反而固化错误。
     * 记时刻之后用「此后被触碰的作品」作候选 —— 当前作品的数据是
     * 面板为渲染才读的，时刻必然晚于打开时刻；预加载的触碰在打开
     * 之前，会被过滤掉。
     */
    private static volatile long PANEL_OPEN_AT;
    /** 该时刻的有效期：面板可能被系统回收而不触发关闭回调。 */
    private static final long PANEL_TTL_MS = 90000L;
    /**
     * lastSeen 的写入时刻，与 PlayerTracker.playingAt() 比较用。
     *
     * 照片帖子（photo mode）不经过播放器，只有 getter 活动 ——
     * 所以"谁的时刻新用谁"能把照片选出来，而无条件优先 playingId 不能。
     */
    private static volatile long lastSeenAt;

    /**
     * v2.05：下载时刻的判据快照，写进诊断。
     *
     * 为什么要它：用户下载时机随机（可能刚看 5 秒，也可能看完）。
     * 只有把"那一刻 playingId 与 lastSeen 各是什么值、是否一致"
     * 记下来，才能分辨问题是"信号已分叉但被误采信"还是
     * "两个信号都还没修正"—— 两者的修法完全不同。
     */
    static volatile String snapshot = "-";
    /** 每条 aweme 最后被 getter 触碰的时刻，key 与 CACHE 一致。诊断要按此排序。 */
    private static final Map<String, Long> TOUCH =
        Collections.synchronizedMap(new LinkedHashMap<String, Long>(24, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) {
                return size() > 16;
            }
        });
    /** v4.11 账号信息只刷一次（onResume 触发） */
    private static volatile boolean acctRefreshed;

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
        SharePanelHook.install();
        hookActivityLifecycle();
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
            // v1.83：同对象也要刷新 TOUCH 时刻。
            // 原实现直接 return，导致「当前作品恰好就是 lastSeen」时它的
            // TOUCH 停在首次见到的时刻，面板时间窗会漏掉它。
            // 这里从 ID_CACHE 取 id（命中即 O(1)），不重做反射，
            // 保持 v1.41 的性能目标。
            try {
                String vid = ID_CACHE.get(aweme);
                if (vid != null) TOUCH.put(vid, now);
            } catch (Throwable ignored) { }
            return;
        }
        lastSeen = aweme;
        lastSeenAt = now;
        try {
            String vid = ID_CACHE.get(aweme);
            if (vid == null) {
                Diag.idReflects++;
                vid = AwemeModel.videoId(aweme);
                // v1.99：图集用 awemeId 兜底 —— 这是本类最关键的一处修复。
                //
                // 原来只认 videoId，而图集没有 video_id，于是被 CACHE 完全
                // 排除。真机验证：缓存 16 条全是 type=0 images=0，一条图集
                // 都没有 —— 因此所有「当前作品」判据都看不见图集，
                // pickCurrent 在照片帖场景只能返回上一条视频。
                // 表现为：照片覆写拿不到地址（带水印）、作品信息图集项数 0。
                if (vid == null) vid = AwemeModel.awemeId(aweme);
                if (vid != null) ID_CACHE.put(aweme, vid);
            }
            if (vid != null) {
                CACHE.put(vid, aweme);
                TOUCH.put(vid, now);
                Diag.cacheSize = CACHE.size();
            }
        } catch (Throwable ignored) {
            // 读不出 id 不影响 lastSeen 退路
        }
    }

    /**
     * 挑出屏幕上那条。
     *
     * ❌ 旧版无条件优先 playingId。TikTok 真机日志（v1.11）暴露了回归：
     * 用户停在**照片帖子**上，报告却给出一条视频（awemeType 0、imageInfos 空）。
     * 原因是照片帖子不经过播放器，playingId 一直停在上一条视频上 ——
     * v1.11 修好播放器 hook 之前 playingId 是空的、走 lastSeen 兜底，
     * 修好之后反而稳定返回陈旧的视频。修一个 bug 引入的回归。
     *
     */
    /** 给方案 A 用：当前作品的干净地址来源。 */
    static Object currentForSwap() {
        return pickCurrent();
    }


    /** 分享面板打开时调用：只记时刻，不取对象。 */
    public static void markPanelOpen() {
        PANEL_OPEN_AT = System.currentTimeMillis();
        Diag.pickReason = "已记录面板打开时刻";
    }

    /** 面板关闭时清理。 */
    public static void clearSnapshot() {
        PANEL_OPEN_AT = 0;
    }

    /**
     * 取「面板打开后被触碰」的作品中，触碰时刻最新的一条。
     *
     * 为什么取最新：面板渲染当前作品时它的多个 getter 陆续被调，每条各自
     * 更新时间戳。最新的一条即渲染焦点所在，也就是屏幕上那条。
     *
     * @return 命中对象；无面板时刻或无命中返回 null
     */
    private static Object pickByPanelWindow() {
        long opened = PANEL_OPEN_AT;
        if (opened <= 0) return null;
        if (System.currentTimeMillis() - opened > PANEL_TTL_MS) {
            PANEL_OPEN_AT = 0;
            return null;
        }

        String bestKey = null;
        long bestAt = 0;
        synchronized (TOUCH) {
            for (java.util.Map.Entry<String, Long> e : TOUCH.entrySet()) {
                Long at = e.getValue();
                if (at == null || at < opened) continue;
                if (at > bestAt) {
                    bestAt = at;
                    bestKey = e.getKey();
                }
            }
        }
        if (bestKey == null) return null;
        return CACHE.get(bestKey);
    }

    /**
     * 按 item_id（awemeId）从缓存取作品。
     *
     * CACHE 的键是 video_id，而 mdl 给的是 item_id，所以这里遍历反查。
     */
    private static Object byAwemeId(String aid) {
        if (aid == null || aid.isEmpty()) return null;
        synchronized (CACHE) {
            for (Object a : CACHE.values()) {
                if (a == null) continue;
                try {
                    String id = AwemeModel.awemeId(a);
                    if (aid.equals(id)) return a;
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    /** video_id 缩写，只留尾部 12 位，诊断可读。 */
    static String shortVid(String v) {
        if (v == null) return "-";
        return v.length() <= 12 ? v : "\u2026" + v.substring(v.length() - 12);
    }

    private static Object pickCurrent() {
        // ── v4.7-fix：权威播放通道优先 ──────────────────
        //
        // 背景：历史上所有判据（lastSeen / playingId / mostActiveId /
        // 面板时间窗）都是在**猜**「当前是哪条」，因为 TikTok 预加载
        // 下一条时会污染所有「最近写入」型信号。
        //
        // 现在 PlayerTracker 挂钩了 TTVideoEngine.play()/start() ——
        // 那是「真正起播」的必经点（预加载只 set ID、不 play）。
        // 由它确认的 id 是可信的，优先采用。
        //
        // 时效 8 秒：从「看到画面」到「点下载」正常在这个时间内。
        // v4.17：mdl 代理的 rk(item_id) 最高优先
        //
        // mdl 是播放器当下真正去拉的地址，其 rk 就是那条作品的 item_id。
        // 真机诊断（diag-musically-20260923-215658）实证两条不一致：
        //   正在播 id  v29025g50000daju6bvog65nejo72lg0  (item 7685361474990017813)
        //   mdl.rk     7684269469404859670   k=v24044gl0000dai04o7og65v124d69jg
        // playingId 记的是最近被 set 进去的，而 TikTok 预加载下一条时
        // 会连续 set 多条，于是它指向预加载那条。
        // ★ v4.25：改用“稳定的 mdl”。
        //
        //   真机证据（diag 11:45:28）：用户看着 A、下到的是 B。
        //   判据节写着“mdl.rk 命中 item=7686795870628515094”，
        //   而同一份诊断的“mdl 代理”是 rk=7688646838953479431 ——
        //   两者不同，说明 pickCurrent() 跑的那一刻 playingMdl 还是旧值（预加载）。
        //
        //   playingMdl 是单变量，每次 mdl 写入都覆盖。8 秒内实测写了 6 次，
        //   “最后写入”必定是预加载的下一条。改成要求“写入后 1.5s
        //   没再被覆盖”才采信 —— 真起播后 mdl 会稳定，预加载不会。
        String mdlStable = PlayerTracker.mdlItemIdStable();
        if (mdlStable != null) {
            Object hit0 = byAwemeId(mdlStable);
            if (hit0 != null) {
                Diag.pickReason = "mdl.rk 稳定命中 item=" + mdlStable
                        + "（写入 " + (PlayerTracker.mdlAgeMs() / 1000) + "s 前）";
                return hit0;
            }
            Diag.pickReason = "mdl.rk=" + mdlStable + " 稳定但缓存未命中，退化";
        } else {
            // 诊断保留原始值，便于区分“没写过”和“刚写入还不稳定”
            String raw = PlayerTracker.mdlItemId();
            long age = PlayerTracker.mdlAgeMs();
            Diag.pickReason = raw == null
                    ? "mdl 未写入，退化"
                    : "mdl 刚写入 " + age + "ms（<1500，疑似预加载），退化";
        }

        String verified = PlayerTracker.playingVerifiedId(8000L);
        if (verified != null) {
            Object hit = CACHE.get(verified);
            if (hit != null) {
                Diag.pickReason = "权威播放通道命中（play/start 确认）";
                return hit;
            }
            Diag.pickReason = "权威 id 有但 CACHE 未命中，退化";
        }

        // v1.83：面板时间窗优先。
        //
        // 历史教训（真机日志验证）：
        //   v1.37~v1.80 用 lastSeen —— 256 个探针 getter 全挂，预加载渲染
        //     下一条时被刷走。日志里 12 条作品同时「触碰前 0s」。
        //   v1.81 用 playingId + 12s 时效 —— 28 个 setter 全挂，预加载准备
        //     时同样覆盖，且时刻很新，时限拦不住。日志显示「正在播 id」等于
        //     缓存清单最后一条，证明它记的是「最近写入」而非「正在播」。
        // 两条路落点一致偏向下一条，所以现象是 100% 而非偶发。
        //
        // 现方案：以分享面板打开时刻为界做时间窗过滤。当前作品的数据是
        // 面板为渲染才读的，触碰时刻晚于打开时刻；预加载的触碰在打开之前，
        // 被时间窗排除。
        if (PANEL_OPEN_AT > 0) {
            Object win = pickByPanelWindow();
            if (win != null) {
                Diag.pickReason = "面板时间窗命中";
                return win;
            }
            Diag.pickReason = "面板时间窗内无触碰，退化";
        }

        // v1.95：兜底改回 playingId + 新鲜度门槛，弃用 mostActiveId 做判定。
        //
        // v1.93 曾用 mostActiveId（触碰次数最多）作兜底，理由是「正在播的会被
        // 反复引用」。真机否掉了这个推理：预加载同样会反复 set 后续作品，
        // 于是一条 28 秒前被触碰 4 次的旧作品压过了 6 秒前被触碰 2 次的
        // 当前作品 —— 用户下载两个不同视频，结果都下到同一个。
        // （日志 diag-musically-20260918-140920：判据显示「最活跃 id 命中」，
        //   而「正在播 id」是另一条。）
        //
        // 换回 playingId：日志证明「正在播 id」字段本身是准的（等于播放器
        // 实际在播的那条）。风险只在于它可能被预加载覆盖成更新的值 ——
        // 所以加一道新鲜度门槛：写入时刻超过 10s 就不采信。
        // 从「看到画面」到「点下载」正常在 10 秒内完成。
        String playing = PlayerTracker.playingId();
        if (playing != null) {
            long at = PlayerTracker.playingAt();
            long age = (at > 0) ? (System.currentTimeMillis() - at) : Long.MAX_VALUE;
            Object hit = CACHE.get(playing);
            if (hit != null && age <= 10000L) {
                // v2.05 起与 lastSeen 交叉验证；v4.10 改了裁决方向。
                //
                // 两个信号都会被预加载污染：playingId 记的是"最近 set 进来的"，
                // lastSeen 记的是"最近被渲染过的"，而 TikTok 播当前条时会把
                // 下一条也 set + 渲染 —— 所以它们不一致是常态。
                //
                // v2.05 冲突时退 lastSeen，v4.10 起改为采信 playingId（见下）。
                // 两者一致时也不能证明正确，所以同步打快照诊断，复测时看得出
                // 属于哪种情形。
                String seenVid = lastSeen != null ? AwemeModel.videoId(lastSeen) : null;
                boolean conflict = (seenVid != null && !seenVid.equals(playing));
                snapshot = "playing=" + shortVid(playing) + " age=" + (age / 1000) + "s"
                         + " | lastSeen=" + (seenVid == null ? "-" : shortVid(seenVid))
                         + " | 冲突=" + (conflict ? "是" : "否");
                if (conflict) {
                    // v4.10：冲突时改采信 playingId —— 方向原来反了。
                    //
                    // v2.05 的推理是"playingId 可能被预加载污染，冲突就不信它"，
                    // 但那个推理漏了前提：lastSeen 同样会被预加载渲染刷走
                    // （v1.37~v1.80 就是被这个真机否掉的）。于是两个候选里，
                    // 丢掉的是更准的那个。
                    //
                    // 46.8.3 真机证据（diag-20260923-181413）：
                    //   playingId 写入轨迹  ...ks99bueeg → 1.25s 后 ...qc62jrmc0
                    //   播放器地址          item_id=7679679578402458894 video_id=...qc62jrmc0
                    //   mdl 代理            k=...qc62jrmc0_bytevc1_720p
                    // → 真正在播的是 playingId 那条；lastSeen 是预加载的下一条。
                    //   日志里"冲突=是"选 lastSeen，正是每次作品信息都不对的根因。
                    //
                    // 唯一要防的是 v1.11 回归：照片帖不经过播放器，
                    // playingId 会停在上一条视频。所以冲突时若 playingId 解出的是
                    // 图集，说明这是照片帖场景，仍退 lastSeen。
                    boolean hitIsImage = false;
                    try { hitIsImage = !AwemeModel.images(hit).isEmpty(); } catch (Throwable ignored) { }
                    if (hitIsImage) {
                        Diag.pickReason = "冲突且 playingId 为图集（照片帖不经播放器）→ 退回 lastSeen";
                    } else {
                        Diag.pickReason = "冲突 → 采信 playingId（" + (age / 1000) + "s 前，非图集）";
                        snapshot = snapshot + " | 结果=playingId(冲突采信)";
                        return hit;
                    }
                } else {
                    Diag.pickReason = "playingId 命中（" + (age / 1000) + "s 前）";
                    return hit;
                }
            } else if (hit != null) {
                Diag.pickReason = "playingId 过旧 " + (age / 1000) + "s，跳过";
                snapshot = "playing=" + shortVid(playing) + " age=" + (age / 1000) + "s"
                         + " | lastSeen=" + (lastSeen == null ? "-" : shortVid(AwemeModel.videoId(lastSeen)))
                         + " | 冲突=- | 结果=过旧跳过";
            } else {
                snapshot = "playing=" + shortVid(playing) + " | CACHE 未命中 | 结果=退化";
            }
        } else {
            snapshot = "playing=（未写入）| 结果=退化";
        }

        Object cur = lastSeen;
        if (cur != null) {
            Diag.pickReason = PANEL_OPEN_AT > 0 ? "lastSeen（时间窗与播放器均落空）"
                                                : "lastSeen（未开面板）";
            snapshot = snapshot + " | 结果=lastSeen";
            return cur;
        }

        Diag.pickReason = "无任何候选";
        snapshot = snapshot + " | 结果=无候选";
        return null;
    }

    /**
     * CACHE 全量清单，给诊断用。
     *
     * 为什么必须有：现在无法确认**照片对象到底进过 CACHE 没有**。
     * 若进了，是优先级问题（本版已改）；若没进，说明照片帖子走的是另一套
     * getter，那要换思路 —— 光改优先级没用。这一节能一次分辨两者。
     */
    /**
     * 在缓存里找「有图集、且最近被触碰」的作品。
     *
     * 用途：照片帖不经过播放器，pickCurrent() 会给出上一条视频，
     * 导致 WatermarkSwap 建不出图集地址表（真机表现为照片带水印）。
     * 这里按真实特征（有图集）在缓存里筛，而不是只信单一猜测。
     *
     * 筛选顺序：先按触碰时刻从新到旧，第一个「能解出图集」的即为候选。
     *
     * @return 图集作品；找不到返回 null
     */
    public static Object recentImageAweme() {
        java.util.List<String> keys;
        synchronized (CACHE) {
            keys = new java.util.ArrayList<>(CACHE.keySet());
        }
        // 按 TOUCH 时刻从新到旧排序
        final java.util.Map<String, Long> times = new java.util.LinkedHashMap<>();
        synchronized (TOUCH) {
            times.putAll(TOUCH);
        }
        java.util.Collections.sort(keys, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                Long ta = times.get(a), tb = times.get(b);
                long va = ta == null ? 0 : ta;
                long vb = tb == null ? 0 : tb;
                return Long.compare(vb, va);      // 新的在前
            }
        });

        for (String k : keys) {
            Object a = CACHE.get(k);
            if (a == null) continue;
            try {
                if (!AwemeModel.images(a).isEmpty()) return a;
            } catch (Throwable ignored) { }
        }
        return null;
    }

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
                // v4.11：Application 早已 onCreate，此时读账号才安全
                if (!acctRefreshed) {
                    acctRefreshed = true;
                    com.aplm123.dl.hooks.AccountFeature.refresh(loader);
                }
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
     * 供设置面板在开关切换时立即调用 —— 面板是 Dialog，关它不会走宿主
     * Activity 的 onPause→onResume，所以挂在 onResume 上的挂载/卸载
     * 永远等不到，这正是「诊断悬浮球关不掉」的原因。
     */
    public static void mountDiagBallNow(Activity a) {
        mountDiagBall(a);
    }

    private static void mountDiagBall(final Activity a) {
        try {
            // v1.88：球改成「下载期临时指示器」——只有下载进行中才显示。
            //
            // 原来由 Settings.diagBall 控制且默认开，球常驻在宿主界面上。
            // 用户要求不下载时不要有球。诊断入口不受影响：分享面板长按与
            // 设置面板都仍能打开诊断报告。
            //
            // 判据用 active()（CONNECTING/RUNNING）：DONE 之后 releaseProgressBall
            // 会拆球，这里若用 state()!=IDLE 会在收尾瞬间把球又挂回来。
            // 开关关闭时不挂球（用户可只靠 toast 获知结果）。
            if (!Progress.active() || !Settings.diagBall(a)) {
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
                            // v1.87：点球改为展开详细下载卡片。
                            //
                            // v1.36 曾按用户要求改成「下载中只弹 toast」，
                            // 于是 DownloadPanel（进度条/速度/剩余时间/取消）
                            // 在下载期间根本打不开。现在改回来：
                            //   有任务或是刚结束 → 开卡片，能看到进度与结果；
                            //   完全空闲 → 仍开诊断报告。
                            // 判据用 state() != IDLE 而非 active()：
                            // 下载完成后用户常想回看结果或失败原因。
                            // v1.88：球只在下载期存在，点击即展开详细下载卡片。
                            //
                            // 判据收敛的来由：v1.8 曾用 state() != IDLE，而 DONE
                            // 永不回 IDLE，导致球永久指向下载卡片、诊断入口失效
                            // （与 v1.4 修掉的死锁同型）。v1.88 起球由
                            // mountDiagBall 按 active() 挂/拆，球存在就说明正在
                            // 下载，无需再判状态。
                            DownloadPanel.show(a);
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
    /**
     * 取「用于展示图集」的作品。
     *
     * 与 pickCurrent 的区别：本方法只在明确要看图集的场景用。
     * 照片帖不经过播放器，pickCurrent 会返回上一条视频（真机表现为
     * 作品信息里图集项数 0、照片覆写拿不到地址）。
     *
     * 策略：
     *   1. pickCurrent 的结果本身有图集 → 用它
     *   2. 它没有图集，但在缓存里能找到有图集的作品 → 用那个
     *   3. 都不行 → 返回原结果（确实是视频场景）
     */
    private static Object pickForImages() {
        Object cur = pickCurrent();
        try {
            if (cur != null && !AwemeModel.images(cur).isEmpty()) return cur;
        } catch (Throwable ignored) { }

        Object img = recentImageAweme();
        if (img != null) return img;

        return cur;
    }

    public static java.util.Map<String, String> currentDetail(Context ctx) {
        java.util.Map<String, String> r = new java.util.LinkedHashMap<>();
        // v1.98：改用 pickForImages —— 照片帖场景下 pickCurrent 会给出上一条
        // 视频（照片不经过播放器），导致图集项数恒为 0。详见 pickForImages 注释。
        Object a = pickForImages();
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
    public static void saveCover(final Context ctx) {
        final Object aweme = pickCurrent();
        if (aweme == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        new Thread(new Runnable() { @Override public void run() {
            try {
                Object video = com.aplm123.dl.util.Refl.field(aweme, "video");
                String url = null;
                // 动态封面(dynamicCover)是 webp 动图，原图(originCover)清晰度最高
                for (String[] names : new String[][]{
                        {"originCover", "origin_cover"},
                        {"cover"},
                        {"dynamicCover", "dynamic_cover"}}) {
                    url = Urls.from(com.aplm123.dl.util.Refl.field(video, names));
                    if (url != null) break;
                }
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
            db.insert(WardEntity.KIND_VIDEO, aid, title, null);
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
        WardDatabase.Dao db = Ward.dao(ctx);
        if (db.exists(WardEntity.KIND_AUTHOR, uid)) {
            db.delete(WardEntity.KIND_AUTHOR, uid);
            toast(ctx, "已取消主页插眼");
        } else {
            db.insert(WardEntity.KIND_AUTHOR, uid, nick, null);
            toast(ctx, "已插眼作者：" + (nick == null ? uid : nick));
        }
    }

    /** 插眼列表文本。 */
    public static String pickListText(Context ctx) {
        return Ward.dao(ctx).listText();
    }

    /** 作者备注：对应 参考实现「设置备注」。 */
    public static void setAuthorNote(Context ctx, String note) {
        Object a = pickCurrent();
        Object user = a == null ? null : UserModel.of(a);
        if (user == null) { toast(ctx, "还没读到作者数据"); return; }
        String uid = UserModel.uid(user);
        if (uid == null) { toast(ctx, "读不到作者 id"); return; }
        WardDatabase.Dao db = Ward.dao(ctx);
        if (!db.exists(WardEntity.KIND_AUTHOR, uid)) {
            db.insert(WardEntity.KIND_AUTHOR, uid, UserModel.nickname(user), note);
        } else {
            db.updateNote(WardEntity.KIND_AUTHOR, uid, note);
        }
        toast(ctx, note == null || note.isEmpty() ? "已清除备注" : "备注已保存：" + note);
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
        // v1.98：本方法语义就是「当前作品有没有图集」，理应走图集优先判据。
        Object a = pickForImages();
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
     * 分享面板的窗口根。
     *
     * 用于点**原生**保存按钮时也能把进度球挂到面板所在窗口 ——
     * 原生按钮不经过我们注入格子的 onClick，ballAnchor 恒为 null，
     * 只能靠 SharePanelHook 识别面板时预先记下。
     * 挂 DecorView 会被面板窗口压住（v1.36 与 v1.88 各踩过一次）。
     */
    public static volatile java.lang.ref.WeakReference<View> panelAnchor;

    /**
     * v1.36 统一下载入口（我们加的按钮 + 接管的原生按钮都走这里）。
     *
     * 多图作品先弹「选择照片」——原生下载图片也是先选再存，
     * 用户明确要求保留这个选择环节；单图/视频直接下。
     */
    public static void saveCurrentUnified(final Context ctx) {
        final Object aweme = pickCurrent();
        if (aweme == null) { toast(ctx, "还没读到作品数据，滑一下再试"); return; }
        java.util.List<AwemeModel.Item> items = null;
        try { items = AwemeModel.images(aweme); } catch (Throwable ignored) { }
        final android.app.Activity act = activityOf(ctx);
        if (items == null || items.size() <= 1 || act == null) {
            saveCurrent(ctx);
            return;
        }
        final java.util.List<AwemeModel.Item> list = items;
        final String id = AwemeModel.awemeId(aweme);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try {
                    String[] opts = new String[list.size() + 1];
                    for (int i = 0; i < list.size(); i++) opts[i] = "照片 " + (i + 1);
                    opts[list.size()] = "全部";
                    new android.app.AlertDialog.Builder(
                            com.aplm123.dl.ui.Motion.dialogTheme(act))
                        .setTitle("选择照片")
                        .setItems(opts, new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                final int which = w;
                                new Thread(new Runnable() {
                                    @Override public void run() {
                                        java.util.List<AwemeModel.Item> pick =
                                                which >= list.size() ? list
                                                : java.util.Collections.singletonList(list.get(which));
                                        saveItems(ctx, aweme, id, pick);
                                    }
                                }, "aplm-dl-photo").start();
                            }
                        })
                        .show();
                } catch (Throwable t) {
                    Diag.error("pickPhoto", t);
                    saveCurrent(ctx);   // 弹框失败兜底：全下
                }
            }
        });
    }

    /**
     * v2.03：点开面板的那个格子，供卡片做缩放锚点。
     *
     * 用户要的是"点作品信息就从作品信息那个按键弹出来"，所以动画
     * 需要一个"从哪长出来"的原点。SharePanelHook 在格子 click 里赋值。
     *
     * 为什么用 static 字段而不传参：Actions.Item 的 action 是
     * Runnable（void run()），加参数要改 7 个功能项定义 + 全部调用点。
     * 只在主线程点击瞬间写、主线程开面板时读，无并发问题。
     *
     * ⚠️ 注意与上面的 panelAnchor 区分：那个是**面板窗口根**
     * （WeakReference，给原生下载路径挂进度球用）；
     * 这个是**被点击的格子**。两者生命周期与用途都不同，
     * 曾因重名被误覆盖，v2.03 起彻底分开命名。
     */
    public static volatile View triggerView;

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
                    // v1.88：下载结束无条件拆球（原来诊断球开着就不拆，
                    // 于是下载完球还留着，与「只在下载时显示」矛盾）。
                    FloatBall.detachProgress();
                    FloatBall.detach(a);
                } catch (Throwable ignored) { }
            }
        }, delay);
    }

    public static void saveCurrent(final Context ctx) {
        final Object aweme = pickCurrent();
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
            Progress.begin(name, "Movies/aplm-dl/" + name);
            // v1.89：锚点优先级 —— 注入格子的 v > 面板窗口根 > 退化到 Activity。
            //
            // 原生保存按钮不经过我们的 onClick，ballAnchor 恒为 null；
            // 此时若退化到 Activity 的 DecorView，球会被分享面板窗口压住
            // 而看不见。panelAnchor 由 SharePanelHook 识别面板时记下，
            // 正是这个场景的解。
            View anchor = ballAnchor;
            ballAnchor = null;
            java.lang.ref.WeakReference<View> pa = panelAnchor;
            View panelView = pa == null ? null : pa.get();
            final Activity actForBall = activityOf(ctx);
            final Runnable ballClick = (actForBall == null) ? null : new Runnable() {
                @Override public void run() { DownloadPanel.show(actForBall); }
            };
            if (anchor != null) {
                ballMine = FloatBall.attachProgress(anchor);
            } else if (panelView != null
                    && panelView.getRootView() instanceof android.view.ViewGroup) {
                ballMine = FloatBall.attachProgress(panelView);
            } else {
                ballMine = FloatBall.attachForProgress(actForBall, ballClick, null);
            }
            // v1.90：改走流式 + 重试。
            // 原来 Media.fetch 把整份读进 byte[]（上限 200MB），
            // 再交给 saveVideo 写盘 —— 大视频驻留整份内存，且失败要手点重来。
            // fetchToVideo 边读边写（恒定 32KB 缓冲），并对瞬时网络故障重试。
            Media.fetchToVideo(ctx, url, Hosts.current().referer, name, true);
            Progress.finish("Movies/aplm-dl/" + name);
            // v1.88：下载完成自动关掉详细卡片（若开着）。
            // 放在 finish 之后、拆球之前：卡片先关，再收球，视觉上干净。
            DownloadPanel.dismiss();
            releaseProgressBall(ctx, 900L, ballMine);
            ballMine = false;

            Diag.lastSave = "视频 " + id;
            Diag.saved(true);
            toast(ctx, "已保存：" + brief(aweme));
        } catch (Throwable t) {
            Progress.fail(t.getMessage());
            // v1.88：失败也关卡片。失败原因已由 toast 呈现，
            // 卡片留着无意义（且球已拆，用户也无法再打开它）。
            DownloadPanel.dismiss();
            releaseProgressBall(ctx, 900L, ballMine);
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
            String base = Hosts.current().filePrefix + id + "_" + (i + 1);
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
                } else {
                    Media.saveImage(ctx, base + "." + f.ext, f.mime, img);
                }
                ok++;
                Diag.lastFormat = f.ext;
            } catch (Throwable t) {
                Diag.error("item" + i, t);
                XposedBridge.log(TAG + ": item " + i + " failed " + t);
            }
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
