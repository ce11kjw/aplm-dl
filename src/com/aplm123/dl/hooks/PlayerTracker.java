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
 * 为什么需要：抖音会预加载下一条作品，看 A 时 B 的 Aweme getter 已经被调用了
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
    /** 播放器收到的完整地址。setDirectURL 的入参本身就是真实可用的播放地址，
     *  旧版只从里面抠 video_id 就把它丢了 —— 字段被混淆时这是现成的取址通路。 */
    private static volatile String playingUrl;
    /** 最近一次看到的 mdl 代理地址原串，诊断用。 */
    private static volatile String playingMdl;
    /** 从 mdl 里解出的真实 CDN 地址，取址全落空时的兵家。 */
    private static volatile List<String> playingCdnUrls = Collections.emptyList();
    /** dump 只做一次，否则每次注入都刷日志。 */
    private static volatile boolean dumped;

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
            XposedBridge.log(TAG + ": 一个 setter 都没 hook 上，候选类=[" + tried.toString().trim() + "]");
            Diag.error("player", "候选类全部落空: " + tried.toString().trim());
            dumpCandidates(cl);
            XposedBridge.log(TAG + ": 回退到 getter 顺序判定（可能取到预加载的下一条）");
        }
        Diag.playerSetters = total;
        return total > 0;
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
            List<String> cdn = UrlUtil.mdlUrls(arg);
            if (!cdn.isEmpty()) {
                playingCdnUrls = cdn;
                playingUrl = cdn.get(0);      // u0 是宿主选定的优先线
            }
            String id = UrlUtil.mdlVideoId(arg);
            if (id != null) {
                playingId = id;
                Diag.playingId = id;
            }
            return;
        }

        String id = arg.startsWith("http") ? UrlUtil.videoIdFrom(arg) : arg;
        if (arg.startsWith("http")) playingUrl = arg;
        if (id != null && !id.isEmpty()) {
            playingId = id;
            Diag.playingId = id;
        }
    }

    /** 正在播放的 videoId；拿不到返回 null。 */
    static String playingId() {
        return playingId;
    }

    /** 播放器拿到的完整播放地址；反射取址全部落空时用它兜底。 */
    static String playingUrl() {
        return playingUrl;
    }

    /** mdl 代理地址原串，诊断用。 */
    static String playingMdl() {
        return playingMdl;
    }

    /** mdl 里解出的全部真实 CDN 地址，按优先级。 */
    static List<String> playingCdnUrls() {
        return playingCdnUrls;
    }
}
