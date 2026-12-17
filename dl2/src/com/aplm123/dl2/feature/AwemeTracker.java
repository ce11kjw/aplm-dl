package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 当前作品跟踪：缓存最近一次被读取的 Aweme 对象。
 *
 * 用途：分享面板注入「保存封面/头像」时，需要知道用户当前看的是哪个作品。
 * dl2 没有 v1 的 AwemeHook/PlayerTracker，这里用最轻的方式兜住：
 * hook `Aweme.getAid()`（48.x 与 47.x 均为 getAid，无 getAwemeId），记下 thisObject。
 *
 * 已知局限：预加载的下一条也会调 getAid，可能污染。
 * 缓解：只保留最近 3 秒内的，且分享面板打开时会再读一次当前对象的 id 做校验。
 */
public final class AwemeTracker implements Feature {

    private static final String TAG = "aweme";
    private static final String AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme";

    /** 最近一次读到的作品对象。 */
    private static volatile Object latest;
    private static volatile long latestAtMs;
    private static volatile String latestId = "-";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    @Override public String id() { return "aweme_tracker"; }
    @Override public String title() { return "当前作品跟踪"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            Class<?> aweme = XposedHelpers.findClass(AWEME, cl);
            // 单 hook getAid 命中率太低（TikTok 内部多用字段直读），
            // 这里挂一组高频 getter，任一被调即缓存。
            // ★ 作品 id 的 getter 叫 getAid（不是 getAwemeId；48.2.4/48.3.2 均无 getAwemeId）
            String[] probes = {"getAid", "getDesc", "getStatistics", "getAuthor",
                               "getVideo", "getMusic", "getStatus"};
            for (String mn : probes) {
                try {
                    XposedBridge.hookAllMethods(aweme, mn, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object self = p.thisObject;
                        if (self == null) return;
                        Object id = p.getResult();
                        latest = self;
                        latestAtMs = System.currentTimeMillis();
                        latestId = String.valueOf(id);
                    } catch (Throwable ignored) { }
                }
                    });
                } catch (Throwable ignored) { }
            }
            state = State.OK;
            note = "Aweme getter 已挂 " + probes.length + " 个";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.NOT_FOUND;
            note = "找不到 Aweme";
            L.e(TAG, "安装失败", t);
            return false;
        }
    }

    /** 最近一次读到的作品；超过 3 秒视为过期。 */
    public static Object current() {
        Object o = latest;
        if (o == null) return null;
        if (System.currentTimeMillis() - latestAtMs > 3000L) return null;
        return o;
    }

    /** 不过期版本，分享面板打开时用。 */
    public static Object last() { return latest; }

    public static String lastId() { return latestId; }
}
