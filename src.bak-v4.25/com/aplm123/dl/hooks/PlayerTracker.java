package com.aplm123.dl.hooks;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

import com.aplm123.dl.util.UrlUtil;

/**
 * 跟踪播放器正在播哪个视频。
 *
 * 为什么需要：宿主会预加载下一条作品，看 A 时 B 的 Aweme getter 已经被调用了
 * （预取封面、预缓冲）。"最后调用 getter 的那条"不等于"屏幕上那条"。
 * 播放器拿到的 videoId 才是真正在播的那条。
 *
 * 上一版为什么 hook 到 0 个：
 *   1. 类名只试两个，TikTok 侧播放器封装类名不同
 *   2. 方法名白名单太窄（7 个），字节各分支命名不一致
 *   3. 只收第一个参数是 String 的，实际有 setVideoID(String, int) 这类重载
 * 这版改成：多类名候选 + 名字前缀匹配 + 任意位置 String 参数，
 * 全都落空时把候选类的方法名 dump 到日志，下次照名字加白名单，不再靠猜。
 */
final class PlayerTracker {
    private PlayerTracker() {}

    private static final String TAG = "aplm-dl/player";

    /** 候选播放器类。前两个是字节自研 SDK，后面是各宿主的包装层。 */
    private static final String[] ENGINE_CLASSES = {
        "com.ss.ttvideoengine.TTVideoEngine",
        "com.ss.ttvideoengine.TTVideoEngineInterface",
        "com.ss.android.ugc.aweme.player.sdk.impl.TTPlayerImpl",
        "com.ss.android.ugc.playerkit.simapicommon.SimContext",
        "com.ss.android.ugc.aweme.simkit.impl.player.PlayerManager",
    };

    /**
     * 方法名前缀。用 startsWith 而不是等值匹配 ——
     * setVideoID / setVideoId / setVideoModel / setDirectURL / setDataSource
     * 各分支拼写不同，前缀能一网打尽。
     */
    private static final String[] NAME_PREFIXES = {
        "setVideoID", "setVideoId", "setVideoModel", "setDirect", "setLocalURL",
        "setDataSource", "setPlayAuthToken", "setSource", "prepareWithVideoId",
    };

    private static volatile String playingId;

    // ─────────────────────────────────────────────
    // v4.7-fix：实例级播放绑定
    //
    // 见文件头注释。简述：
    //   引擎实例 -> 它最近被 set 的 videoId（弱引用，避免泄漏）
    //   play()/start() 触发时，把该实例当前绑定的 id 记为「权威正在播」
    // ─────────────────────────────────────────────

    /** 引擎实例 -> 最近绑定的 videoId。 */
    private static final java.util.Map<Object, String> INSTANCE_BIND =
            java.util.Collections.synchronizedMap(
                    new java.util.WeakHashMap<Object, String>());

    /** 权威「正在播」的 videoId（由 play()/start() 确认）。 */
    private static volatile String playingVerifiedId = null;

    /** 权威 id 的确认时刻。 */
    private static volatile long playingVerifiedAt = 0L;

    /** 权威 id 的确认次数，诊断用。 */
    private static volatile int verifiedCount = 0;

    /** 诊断：play()/start() 被调用的总次数。 */
    private static volatile int playSignalCalls = 0;

    /** 诊断：被调用时实例有绑定的次数。 */
    private static volatile int playSignalBound = 0;

    /** 取权威「正在播」id；超过 maxAgeMs 视为失效返回 null。 */
    public static String playingVerifiedId(long maxAgeMs) {
        String id = playingVerifiedId;
        if (id == null) return null;
        long at = playingVerifiedAt;
        if (at <= 0) return null;
        if (System.currentTimeMillis() - at > maxAgeMs) return null;
        return id;
    }

    /** 诊断用：播放信号统计。 */
    public static String playSignalStatus() {
        return "调用 " + playSignalCalls + " 次 / 有绑定 " + playSignalBound + " 次 / 确认 " + verifiedCount + " 次";
    }

    /** 诊断用：权威通道是否可用。 */
    public static String verifiedStatus() {
        String id = playingVerifiedId;
        if (id == null) return "未确认";
        long age = (System.currentTimeMillis() - playingVerifiedAt) / 1000;
        return shortOf(id) + " (" + age + "s 前, 共 " + verifiedCount + " 次)";
    }

    private static String shortOf(String v) {
        if (v == null) return "-";
        return v.length() <= 10 ? v : "\u2026" + v.substring(v.length() - 10);
    }

    /** 记录「某引擎实例最近设置了某 id」。 */
    private static void bindInstance(Object engine, String id) {
        if (engine == null || id == null) return;
        try {
            INSTANCE_BIND.put(engine, id);
        } catch (Throwable ignored) {
        }
    }

    /** 引擎开始播放：把它绑定的 id 提为权威值。 */
    private static void markPlaying(Object engine) {
        playSignalCalls++;
        try {
            String id = INSTANCE_BIND.get(engine);
            if (id != null) playSignalBound++;
            if (id != null) {
                playingVerifiedId = id;
                playingVerifiedAt = System.currentTimeMillis();
                verifiedCount++;
                Diag.playingId = id;
            }
        } catch (Throwable ignored) {
        }
    }


    /**
     * playingId 的写入时刻。
     *
     * 为什么需要：照片帖子（photo mode）**不经过播放器**，
     * 于是 playingId 会一直停在上一条视频上。pickCurrent 无条件优先
     * playingId 的话，看照片时会稳定返回那条陈旧的视频 ——
     * v1.11 修好播放器 hook 后这个回归立刻暴露了。
     * 有了时刻就能与"aweme 最后被 getter 触碰的时刻"比较，谁新用谁。
     */
    private static volatile long playingAt;
    /** 播放器收到的完整地址。setDirectURL 的入参本身就是真实可用的播放地址，
     *  旧版只从里面抠 video_id 就把它丢了 —— 字段被混淆时这是现成的取址通路。 */
    private static volatile String playingUrl;
    /** 最近一次看到的 mdl 代理地址原串，诊断用。 */
    private static volatile String playingMdl;

    /**
     * ★ v4.25：playingMdl 的写入时刻 + 稳定门槛。
     *
     * 真机证据（diag 11:45:28）：下载时 picking 到的是预加载的下一条。
     * 轨迹显示 8 秒内 mdl 被写了 6 次：
     *   17.995 v1c025…verb18gig
     *   18.476 v29025…qcrafu0   (+479ms)
     *   20.050 v1c025…verb18gig (+1573ms)
     *   21.094 v29025…qcrafu0   (+1043ms)
     *   21.557 v292ffg…tcp6dr20  (+462ms)
     *   25.452 v24044…vqnkunbf0  (+3894ms)  ← “最后写入”
     *
     * 旧代码取的就是“最后写入”，而 TikTok 预加载时会连续 set
     * 后面几条 —— 于是永远命中“下一条”（用户反馈：固定偏下一条）。
     *
     * 现在加一道前提：只有“写入后 N 毫秒内没再被覆盖”的那条才算真正在播。
     * 预加载是快速连续 set（间隔几百毫秒），真起播后会稳定
     * 下来 —— 上例里 25.452 那条稳定了 3.9 秒。
     */
    private static volatile long playingMdlAt;
    /**
     * 稳定门槛（毫秒）。
     *
     * 取 1500ms：预加载间隔实测 460–1580ms，1500 能把它们多数挡在外；
     * 而用户“看到画面→点下载”通常超 2 秒，稳定条能被采信。
     */
    private static final long MDL_STABLE_MS = 1500L;
    /** 从 mdl 里解出的真实 CDN 地址，取址全落空时的兵家。 */
    private static volatile List<String> playingCdnUrls = Collections.emptyList();
    /** dump 只做一次，否则每次注入都刷日志。 */
    private static volatile boolean dumped;
    /** 上一次 playingId 写入的时刻，算间隔用。 */
    private static volatile long lastWriteAt;
    /** 最近 24 次 playingId 写入轨迹，诊断用。 */
    private static final Trace PLAY_TRACE = new Trace();

    /** @return 是否成功装上 hook */
    static boolean install(ClassLoader cl) {
        int total = 0;
        StringBuilder tried = new StringBuilder();

        for (String name : ENGINE_CLASSES) {
            Class<?> engine;
            try {
                engine = Class.forName(name, false, cl);
            } catch (Throwable ignored) {
                continue;
            }
            tried.append(name).append(' ');
            int n = hookClass(engine);
            total += n;
            XposedBridge.log(TAG + ": " + engine.getName() + " -> hooked " + n);
            if (n > 0 && Diag.playerClass.equals("-")) Diag.playerClass = engine.getName();
        }

        if (total == 0) {
            // 真机日志（TikTok 46.6.3）证实：TTVideoEngine **类存在**（Class.forName 成功，
            // 所以它出现在 tried 里），但 hookClass 返回 0 —— 即没有任何方法叫
            // setVideoID / setDirectURL 之类。TikTok 的 R8 把方法名混淆了。
            //
            // 猜混淆后的名字是徒劳的。改换判据：**不看方法名，看参数值的形状**。
            // setVideoID(String) / setDirectURL(String) 的签名不会因混淆改变，
            // 而它们的入参一定是 videoId（v + 31 位字母数字）或 http/mdl 地址。
            // 于是把所有带 String 参数的方法都 hook 上，在回调里按值形状过滤 ——
            // 混淆改名它也躲不掉，因为值的样子不会变。
            XposedBridge.log(TAG + ": 名字匹配全落空，改走值形状过滤");
            total = hookByValueShape(cl, tried);
            if (total == 0) {
                Diag.error("player", "值形状过滤也落空: " + tried.toString().trim());
                XposedBridge.log(TAG + ": 回退到 getter 热度判定");
            } else {
                Diag.playerMode = "值形状过滤（方法名被混淆）";
            }
        } else {
            Diag.playerMode = "方法名匹配";
        }
        Diag.playerSetters = total;
        Diag.playerMethods = collectMethodNames(cl);

        // v4.7-fix：补挂 play()/start() —— 这两个方法名未被混淆，
        // 且是「真正起播」的必经点，用来确认哪个视频在播。
        hookPlaySignals(cl);

        return total > 0;
    }

    /**
     * 兜底通路：hook 所有带 String 参数的方法，靠**值的形状**筛出视频源。
     *
     * 为什么可行：混淆改方法名，但不改方法签名，也不改入参的内容。
     * videoId 形如 v14044g50000d9m6857og65jtbp45v6g（TikTok 真机实测），
     * 旧版实测 v0300fg10000da9dmhvog65oenqla6ug —— 都是 v + 31 位字母数字。
     * 地址则以 http 或 mdl:// 开头。这三种形状之外的字符串一律忽略。
     *
     * 代价：会 hook 到一批无关方法（setTag / setSubTag 这类）。
     * 但 record() 只做两三次字符检查，开销可忽略，且不匹配就直接丢弃。
     */
    private static int hookByValueShape(ClassLoader cl, StringBuilder tried) {
        int total = 0;
        for (String name : ENGINE_CLASSES) {
            Class<?> engine;
            try {
                engine = Class.forName(name, false, cl);
            } catch (Throwable ignored) {
                continue;
            }
            Method[] methods;
            try {
                methods = engine.getDeclaredMethods();
            } catch (Throwable t) {
                continue;
            }
            int n = 0;
            for (Method m : methods) {
                final int idx = firstStringParam(m);
                if (idx < 0) continue;
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            Diag.playerCalls++;
                            if (p.args == null || idx >= p.args.length) return;
                            Object v = p.args[idx];
                            if (v instanceof String && looksLikeSource((String) v)) {
                                // v4.7-fix：同时记录「实例 -> id」绑定，
                                // 供 play()/start() 时确认真正在播的是哪条。
                                bindInstance(p.thisObject, (String) v);
                                record((String) v);
                            }
                        }
                    });
                    n++;
                } catch (Throwable ignored) {
                    // 单个方法 hook 失败不影响其他
                }
            }
            total += n;
            XposedBridge.log(TAG + ": [值形状] " + engine.getName() + " -> hooked " + n);
            if (n > 0 && Diag.playerClass.equals("-")) Diag.playerClass = engine.getName();
        }
        return total;
    }

    /** 是不是"视频源"形状的字符串：videoId / http 地址 / mdl 代理地址。 */
    private static boolean looksLikeSource(String s) {
        if (s == null || s.length() < 16) return false;
        if (s.startsWith("http") || s.startsWith("mdl://")) return true;
        // videoId：v 开头，其余全字母数字，长度 20 以上（实测 32）
        if (s.charAt(0) != 'v' || s.length() < 20 || s.length() > 64) return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 候选类的方法清单，写进诊断报告。
     *
     * 原来只 dump 到 XposedBridge 日志 —— 而看 LSPosed 日志要另开 app、
     * 还得从几万行里翻。方法名是下一轮精确适配的唯一依据，
     * 必须落在能直接读到的地方。只取带 String 参数的，其余无关。
     */
    private static java.util.Map<String, String> collectMethodNames(ClassLoader cl) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String name : ENGINE_CLASSES) {
            Class<?> c;
            try {
                c = Class.forName(name, false, cl);
            } catch (Throwable ignored) {
                continue;
            }
            StringBuilder b = new StringBuilder();
            int n = 0;
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (firstStringParam(m) < 0) continue;
                    if (b.length() > 0) b.append(", ");
                    b.append(m.getName()).append('(');
                    Class<?>[] ps = m.getParameterTypes();
                    for (int i = 0; i < ps.length; i++) {
                        if (i > 0) b.append(',');
                        b.append(ps[i].getSimpleName());
                    }
                    b.append(')');
                    n++;
                    if (b.length() > 1200) { b.append(" …"); break; }
                }
            } catch (Throwable t) {
                b.append("列举失败 ").append(t);
            }
            out.put(shortName(name), n == 0 ? "（无带 String 参的方法）" : (n + " 个: " + b));
        }
        if (out.isEmpty()) out.put("(无)", "候选类在本宿主中都不存在");
        return out;
    }

    private static String shortName(String fq) {
        int i = fq.lastIndexOf('.');
        return i < 0 ? fq : fq.substring(i + 1);
    }

    /** hook 一个类里所有形似"设置视频源"的方法。 */
    private static int hookClass(Class<?> engine) {
        int n = 0;
        Method[] methods;
        try {
            methods = engine.getDeclaredMethods();
        } catch (Throwable t) {
            return 0;
        }
        for (Method m : methods) {
            if (!nameMatches(m.getName())) continue;
            final int idx = firstStringParam(m);
            if (idx < 0) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (p.args != null && idx < p.args.length && p.args[idx] instanceof String) {
                            record((String) p.args[idx]);
                        }
                    }
                });
                n++;
            } catch (Throwable ignored) {
                // 单个方法 hook 失败不影响其他
            }
        }
        return n;
    }

    /** 任意位置的 String 参数下标；没有返回 -1。 */
    private static int firstStringParam(Method m) {
        Class<?>[] ps;
        try {
            ps = m.getParameterTypes();
        } catch (Throwable t) {
            return -1;
        }
        for (int i = 0; i < ps.length; i++) {
            if (ps[i] == String.class) return i;
        }
        return -1;
    }

    private static boolean nameMatches(String name) {
        for (String p : NAME_PREFIXES) {
            if (name.startsWith(p)) return true;
        }
        return false;
    }

    /**
     * 全落空时把候选类的方法名打出来。
     * 这不是修复，是为下一版提供事实依据 —— 有真名字再加白名单，不猜。
     */
    private static void dumpCandidates(ClassLoader cl) {
        if (dumped) return;
        dumped = true;
        for (String name : ENGINE_CLASSES) {
            Class<?> c;
            try {
                c = Class.forName(name, false, cl);
            } catch (Throwable ignored) {
                continue;
            }
            XposedBridge.log(TAG + ": --- methods of " + name + " ---");
            try {
                for (Method m : c.getDeclaredMethods()) {
                    Class<?>[] ps = m.getParameterTypes();
                    StringBuilder sb = new StringBuilder("  ").append(m.getName()).append('(');
                    for (int i = 0; i < ps.length; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(ps[i].getSimpleName());
                    }
                    sb.append(") -> ").append(m.getReturnType().getSimpleName());
                    XposedBridge.log(TAG + ":" + sb);
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": dump " + name + " failed " + t);
            }
        }
    }

    /**
     * 入参可能是裸 videoId、完整 http 地址，也可能是 mdl:// 代理地址。
     *
     * 旧版只判 startsWith("http")，于是整串 mdl 地址被当成 videoId 存进 playingId，
     * CACHE.get(playingId) 永远未命中 —— “按正在播的 id 精确取作品”彻底失效，
     * 一直在走“退回最后见到的”路径，而那可能是预加载的下一条。
     */
    private static void record(String arg) {
        if (arg == null || arg.isEmpty()) return;

        if (UrlUtil.isMdl(arg)) {
            playingMdl = arg;
            playingMdlAt = System.currentTimeMillis();   // ★ v4.25：记下写入时刻
            List<String> cdn = UrlUtil.mdlUrls(arg);
            if (!cdn.isEmpty()) {
                playingCdnUrls = cdn;
                playingUrl = cdn.get(0);      // u0 是宿主选定的优先线
            }
            String id = UrlUtil.mdlVideoId(arg);
            if (id != null) {
                setPlayingId(id, "mdl");
            }
            return;
        }

        String id = arg.startsWith("http") ? UrlUtil.videoIdFrom(arg) : arg;
        if (arg.startsWith("http")) playingUrl = arg;
        if (id != null && !id.isEmpty()) {
            setPlayingId(id, arg.startsWith("http") ? "url" : "raw");
        }
    }

    /**
     * 统一的 playingId 写入口：校验 + 轨迹 + 触碰累计。
     *
     * v1.91 加两道：
     *   1. 形状校验 —— 真机日志出现过 [mdl] 7669539365831461639（纯数字），
     *      是 item_id 被当成 videoId。不校验就会污染判据。
     *   2. 触碰累计 —— 记录每个 id 被写入的次数与最近时刻，供
     *      mostActiveId() 区分「正在播」与「预加载扫过」。
     */
    private static void setPlayingId(String id, String src) {
        if (!UrlUtil.looksLikeVideoId(id)) {
            // 非法 id 不进 playingId，但留轨迹便于事后排查
            PLAY_TRACE.add(System.currentTimeMillis(), -2, src + "!非法", String.valueOf(id));
            return;
        }
        long now = System.currentTimeMillis();
        long gap = (playingAt == 0) ? -1 : (now - lastWriteAt);
        lastWriteAt = now;
        playingId = id;
        playingAt = now;
        Diag.playingId = id;

        synchronized (TOUCH_COUNT) {
            Integer c = TOUCH_COUNT.get(id);
            TOUCH_COUNT.put(id, (c == null ? 0 : c) + 1);
            TOUCH_LAST.put(id, now);
            // 限制规模，避免长时间运行后无限增长
            if (TOUCH_COUNT.size() > 64) {
                java.util.Iterator<java.util.Map.Entry<String, Integer>> it =
                        TOUCH_COUNT.entrySet().iterator();
                if (it.hasNext()) { it.next(); it.remove(); }
            }
        }

        PLAY_TRACE.add(now, gap, src, id);
    }

    /** 每个 id 被 set 的累计次数。 */
    private static final java.util.Map<String, Integer> TOUCH_COUNT =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** 每个 id 最后一次被 set 的时刻。 */
    private static final java.util.Map<String, Long> TOUCH_LAST =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 时间窗内被触碰次数最多的 id —— 用来区分「正在播」与「预加载扫过」。
     *
     * 依据：正在播放的那条会被反复引用（缓冲、seek、埋点都会重新 set
     * 同一个 id），而预加载的下一条写完就安静了。真机轨迹里相邻写入
     * 间隔一度降到 1 秒，正是宿主批量准备后续作品的痕迹。
     *
     * @param windowMs 只看这个时间窗内的触碰；<=0 表示不限
     * @return 最活跃的 id；没有记录返回 null
     */
    /**
     * 取「最近被触碰过、且被反复引用」的 id。
     *
     * v1.95 修正：原来纯按触碰次数排序，导致一条 28 秒前被触碰 4 次的旧作品
     * 压过 6 秒前被触碰 2 次的当前作品 —— 用户下载两个不同视频，结果都是
     * 同一个（真机日志 diag-musically-20260918-140920）。
     *
     * 原来的推理「正在播的会被反复引用」方向是对的，但漏了更强的约束：
     * **正在播的一定是最近被触碰的**。次数多只说明它曾被反复引用
     * （可能是一分钟前的循环播放），新鲜度才是「此刻在播」的必要条件。
     *
     * 现在的排序：新鲜度优先，次数只做同刻度上的决胜。
     * 判定用「时间桶」实现 —— 落在同一个 N 毫秒桶里的按次数比，
     * 跨桶的一律以更新的桶为准。
     *
     * @param windowMs 时间窗；<=0 表示不限
     */
    static String mostActiveId(long windowMs) {
        long now = System.currentTimeMillis();
        // 同桶宽度：2 秒内的触碰视作同一时刻，再比次数。
        // 取 2s 是因为宿主对同一条作品的连续操作（缓冲、seek、埋点）
        // 通常集中在一两秒内。
        final long BUCKET = 2000L;

        String best = null;
        long bestAge = Long.MAX_VALUE;
        int bestN = 0;

        synchronized (TOUCH_COUNT) {
            for (java.util.Map.Entry<String, Integer> e : TOUCH_COUNT.entrySet()) {
                String id = e.getKey();
                Long last = TOUCH_LAST.get(id);
                if (last == null) continue;
                long age = now - last;
                if (windowMs > 0 && age > windowMs) continue;

                int n = e.getValue() == null ? 0 : e.getValue();

                if (best == null) {
                    best = id; bestAge = age; bestN = n;
                    continue;
                }
                // 更新一档以上（超过一个桶）→ 直接取代
                if (age + BUCKET < bestAge) {
                    best = id; bestAge = age; bestN = n;
                } else if (age <= bestAge + BUCKET && age + BUCKET >= bestAge) {
                    // 同一档内 → 比次数
                    if (n > bestN) { best = id; bestAge = age; bestN = n; }
                }
                // 否则（明显更旧）忽略
            }
        }
        return best;
    }

    /** 触碰次数明细，写进诊断报告。 */
    static String touchStats() {
        StringBuilder b = new StringBuilder();
        long now = System.currentTimeMillis();
        synchronized (TOUCH_COUNT) {
            java.util.List<java.util.Map.Entry<String, Integer>> list =
                    new java.util.ArrayList<>(TOUCH_COUNT.entrySet());
            java.util.Collections.sort(list,
                    new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
                @Override public int compare(java.util.Map.Entry<String, Integer> a,
                                             java.util.Map.Entry<String, Integer> c) {
                    return (c.getValue() == null ? 0 : c.getValue())
                         - (a.getValue() == null ? 0 : a.getValue());
                }
            });
            for (int i = 0; i < list.size() && i < 8; i++) {
                java.util.Map.Entry<String, Integer> e = list.get(i);
                Long last = TOUCH_LAST.get(e.getKey());
                long age = last == null ? -1 : (now - last) / 1000;
                b.append(e.getKey()).append(" × ").append(e.getValue())
                 .append("  (最近 ").append(age).append("s 前)\n");
            }
        }
        return b.length() == 0 ? "(无)" : b.toString().trim();
    }

    /** 正在播放的 videoId；拿不到返回 null。 */
    static String playingId() {
        return playingId;
    }

    /** playingId 的写入时刻（epoch ms）；从未写过返回 0。 */
    static long playingAt() {
        return playingAt;
    }

    /** 播放器拿到的完整播放地址；反射取址全部落空时用它兜底。 */
    static String playingUrl() {
        return playingUrl;
    }

    /**
     * 取当前 mdl 代理地址里的 item_id（rk 参数）。
     *
     * v4.17：这是判定「正在播哪个作品」最可靠的信号。
     * mdl 是播放器实际去请求的地址；预加载只预拉数据、不发起 mdl 请求，
     * 所以它不会像 playingId 那样被预加载覆盖。
     */
    public static String mdlItemId() {
        try {
            String m = playingMdl;
            if (m == null) return null;
            return com.aplm123.dl.util.UrlUtil.mdlItemId(m);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * ★ v4.25：只在 mdl “已稳定”时才给出 item_id，否则返回 null 让判据退化。
     *
     * 为什么不直接改 mdlItemId()：诊断里“mdl 代理”那行还要看到原始值，
     * 改掉会丢诊断信息。这里单独给一个带门槛的口。
     */
    public static String mdlItemIdStable() {
        try {
            if (playingMdlAt == 0) return null;
            long age = System.currentTimeMillis() - playingMdlAt;
            if (age < MDL_STABLE_MS) return null;      // 刚写入的，大概率是预加载
            String m = playingMdl;
            if (m == null) return null;
            return com.aplm123.dl.util.UrlUtil.mdlItemId(m);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** mdl 自上次写入已过多少毫秒（诊断用）。从未写过返回 -1。 */
    public static long mdlAgeMs() {
        if (playingMdlAt == 0) return -1;
        return System.currentTimeMillis() - playingMdlAt;
    }

    /** mdl 代理地址原串，诊断用。 */
    static String playingMdl() {
        return playingMdl;
    }

    /** mdl 里解出的全部真实 CDN 地址，按优先级。 */
    static List<String> playingCdnUrls() {
        return playingCdnUrls;
    }

    /** 环形轨迹：记录每次 playingId 写入的时刻、间隔、来源、值。 */
    static final class Trace {
        private static final int CAP = 24;
        private final java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();

        synchronized void add(long now, long gap, String src, String id) {
            String t = new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                    .format(new java.util.Date(now));
            String g = gap < 0 ? "  first" : String.format(java.util.Locale.US, "%+6dms", gap);
            lines.addLast(t + " " + g + " [" + src + "] " + id);
            while (lines.size() > CAP) lines.removeFirst();
        }

        synchronized String dump() {
            if (lines.isEmpty()) return "(无)";
            StringBuilder b = new StringBuilder();
            for (String s : lines) b.append(s).append('\n');
            return b.toString().trim();
        }
    }

    /** 给诊断报告用。 */
    static String traceText() {
        return PLAY_TRACE.dump();
    }


    /**
     * 挂 play()/start()。
     *
     * 这两个方法在 TTVideoEngine 里**没有被混淆**（方法体是转发给内部实现的
     * 两行代码），是「真正开始播放」的可靠信号。
     *
     * 预加载下一条时只会 set ID、不会 play —— 所以用它们做判据，
     * 能从根本上消除「记到最近写入而非正在播」的问题。
     */
    private static int hookPlaySignals(ClassLoader cl) {
        int n = 0;
        for (String name : ENGINE_CLASSES) {
            Class<?> engine;
            try {
                engine = Class.forName(name, false, cl);
            } catch (Throwable ignored) {
                continue;
            }
            for (String mName : new String[]{ "play", "start" }) {
                try {
                    final java.lang.reflect.Method m =
                            engine.getDeclaredMethod(mName);
                    m.setAccessible(true);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            markPlaying(p.thisObject);
                        }
                    });
                    n++;
                } catch (Throwable ignored) {
                    // 该方法在这个版本不存在，跳过
                }
            }
            if (n > 0) {
                XposedBridge.log(TAG + ": 播放信号已挂 " + engine.getName() + " -> " + n);
                Diag.playerMode = Diag.playerMode + " +播放信号";
            }
        }
        if (n == 0) XposedBridge.log(TAG + ": play/start 未找到，权威通道不可用");
        return n;
    }
}
