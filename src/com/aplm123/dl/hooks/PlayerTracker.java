package com.aplm123.dl.hooks;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

import com.aplm123.dl.util.UrlUtil;

/**
 * 跟踪播放器正在播哪个视频。
 *
 * 为什么需要：抖音会预加载下一条作品，看 A 时 B 的 Aweme getter 已经被调用了
 * （预取封面、预缓冲）。所以"最后调用 getter 的那条"不等于"屏幕上那条" ——
 * 只靠 getter hook 会存到下一个视频。
 *
 * 播放器（TTVideoEngine）拿到的 videoId 才是真正在播的那条。用它去
 * Aweme 缓存里精确取。
 */
final class PlayerTracker {
    private PlayerTracker() {}

    private static final String TAG = "aplm-dl/player";

    /** TTVideoEngine 是字节自研播放器 SDK，类名一般不混淆 */
    private static final String[] ENGINE_CLASSES = {
        "com.ss.ttvideoengine.TTVideoEngine",
        "com.ss.ttvideoengine.TTVideoEngineInterface",
    };
    /** 这些方法的入参能给出正在播的视频标识 */
    private static final String[] SETTERS = {
        "setVideoID", "setVideoId", "setDirectURL", "setDirectUrlUseDataLoader",
        "setLocalURL", "setDataSource", "setPlayAuthToken",
    };

    private static volatile String playingId;

    /** @return 是否成功装上 hook */
    static boolean install(ClassLoader cl) {
        Class<?> engine = null;
        for (String n : ENGINE_CLASSES) {
            try {
                engine = Class.forName(n, false, cl);
                break;
            } catch (ClassNotFoundException ignored) {
                // 试下一个
            }
        }
        if (engine == null) {
            XposedBridge.log(TAG + ": TTVideoEngine 未找到，回退到 getter 顺序判定");
            return false;
        }

        int n = 0;
        for (Method m : engine.getDeclaredMethods()) {
            if (!isSetter(m.getName())) continue;
            if (m.getParameterCount() == 0) continue;
            if (m.getParameterTypes()[0] != String.class) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        record((String) p.args[0]);
                    }
                });
                n++;
            } catch (Throwable ignored) {
                // 单个方法 hook 失败不影响其他
            }
        }
        XposedBridge.log(TAG + ": engine = " + engine.getName() + "，hooked " + n + " 个 setter");
        return n > 0;
    }

    /** 入参可能是裸 videoId，也可能是完整播放地址。 */
    private static void record(String arg) {
        if (arg == null || arg.isEmpty()) return;
        String id = arg.startsWith("http") ? UrlUtil.videoIdFrom(arg) : arg;
        if (id != null && !id.isEmpty()) playingId = id;
    }

    /** 正在播放的 videoId；拿不到返回 null。 */
    static String playingId() {
        return playingId;
    }

    private static boolean isSetter(String name) {
        for (String s : SETTERS) if (s.equals(name)) return true;
        return false;
    }
}
