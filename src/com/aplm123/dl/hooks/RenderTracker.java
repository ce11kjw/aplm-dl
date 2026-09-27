/*
 * RenderTracker.java —— 「真正上屏的那条」
 * ============================================================================
 *
 * 为什么需要（真机证据）：
 *   诊断的「作品切换轨迹」节显示 lastSeen 被两条视频在**同一毫秒内交替覆盖**：
 *     18:12:47.739 v14044g50000dar29cvog65vsa7nnr9g
 *     18:12:47.739 v24044gl0000da0vm6fog65iljd8hsn0   ← 同一毫秒
 *     18:12:47.740 v14044g50000dar29cvog65vsa7nnr9g
 *     18:12:47.740 v24044gl0000da0vm6fog65iljd8hsn0
 *   其中 v24044gl… 是**预加载目标**（屏幕上在播的是另一条）。
 *   lastSeen 是"最近被 256 个 getter 读过的对象"，没有"正在播"的语义，
 *   被预加载污染是必然的 —— 不是概率问题，是设计问题。
 *
 * 正确信号（反编译确认，TikTok 46.8.3 / smali_classes10）：
 *   com.ss.android.ugc.aweme.feed.controller.PlayerController
 *     .onRenderFirstFrame(LX/0oYy;)V          ← 真的上屏了
 *   参数 LX/0oYy.getSourceId() : String       ← 播放会话 key
 *   PlayerController 内部自己就打
 *     "onRenderFirstFrame aid: <aid> ,duration: <ms>"
 *   所以这条回调里拿得到 awemeId。
 *
 *   PlayerController 的调用点（76915 起）已经确认存在，且它把事件 post 到
 *   主线程（ARunnableS83S0200000_9），说明这是稳定的公开回调点。
 *
 * ===== 策略：只认"渲染"，不认"设置" =====
 *   onRenderFirstFrame  → 上屏，**写入** renderId
 *   onPlayCompleted     → 播完，**清空**（防止停留在已播完的那条）
 *   onPlayStop/onPause  → 不清空（暂停时用户看的还是这条）
 *
 * 取 awemeId 的两条路（先试 A，失败退 B）：
 *   A. sourceId 直接就是 awemeId（诊断里 `onRenderFirstFrame aid:` 拼的就是它）
 *   B. 用 sourceId 去 AwemeHook 的 CACHE 反查
 *   两条都拿不到 → 不写入，绝不猜。
 *
 * ⚠️ 本类只此一个职责：记录"真正上屏的那条 awemeId"。
 */

package com.aplm123.dl.hooks;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 跟踪"真正渲染上屏"的作品。
 *
 * 与 PlayerTracker 的区别：
 *   PlayerTracker  —— hook setter，记"播放器被要求播什么"（会被预加载写）
 *   RenderTracker  —— hook 渲染回调，记"实际渲染了什么"（预加载不触发）
 */
final class RenderTracker {

    private static final String TAG = "aplm-dl/render";

    /** PlayerController 及其渲染回调。类名未混淆（跨版本稳定）。 */
    private static final String CONTROLLER =
            "com.ss.android.ugc.aweme.feed.controller.PlayerController";

    /**
     * 渲染相关回调。**只挂非抽象的 public 方法**，
     * 且参数里含 LX/0oYy 或 String 的 —— 其余与我们无关。
     */
    private static final String[] RENDER_METHODS = {
        "onRenderFirstFrame",          // ★ 主信号：第一帧上屏
        "onRenderFirstFrameFromResume",
        "onPlayCompleted",             // 播完 → 清空
        "onPlayCompletedFirstTime",
    };

    // ───────────── 状态 ─────────────
    /** 真正上屏的 awemeId。null = 未知（尚未渲染过任何一条）。 */
    private static volatile String renderAid;
    /** 上屏时刻（epoch ms）。 */
    private static volatile long renderAt;
    /** 上屏时的 sourceId 原串（诊断用，可能是 videoId 而非 aid）。 */
    private static volatile String renderSourceId;
    /** 播完时置位，供诊断区分"停在已播完的条上"。 */
    private static volatile long completedAt;

    // ───────────── 诊断 ─────────────
    static volatile int hooked;
    static volatile int renderEvents;
    static volatile int completedEvents;
    /** 最近 8 次渲染事件轨迹，形如 "HH:mm:ss.SSS aid=... src=..."。 */
    private static final java.util.ArrayDeque<String> TRACE =
            new java.util.ArrayDeque<>();
    static volatile String state = "未尝试";

    private RenderTracker() {}

    /** 由 AwemeHook.install 调用。 */
    static void install(ClassLoader cl) {
        if (cl == null) {
            state = "ClassLoader 为 null";
            return;
        }
        Class<?> c;
        try {
            c = Class.forName(CONTROLLER, false, cl);
        } catch (Throwable t) {
            state = "找不到 " + shortName(CONTROLLER)
                    + "（" + t.getClass().getSimpleName() + "）";
            XposedBridge.log(TAG + ": " + state);
            return;
        }

        int n = 0;
        StringBuilder hit = new StringBuilder();
        for (Method m : c.getDeclaredMethods()) {
            if (!nameMatches(m.getName())) continue;
            // 只挂实例方法（渲染回调是 public final 实例方法）
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
            hit.append(m.getName()).append('/')
               .append(m.getParameterCount()).append(' ');
            try {
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            onRender(m.getName(), p.args);
                        } catch (Throwable t) {
                            // 观测失败绝不能影响宿主播放
                        }
                    }
                });
                n++;
            } catch (Throwable t) {
                // 单个失败不影响其他
            }
        }

        hooked = n;
        if (n == 0) {
            state = "未找到可挂的渲染回调（签名: " + hit.toString().trim() + "）";
        } else {
            state = "已挂渲染回调 ×" + n + " → " + CONTROLLER;
        }
        XposedBridge.log(TAG + ": " + state);
    }

    /**
     * 渲染回调统一入口。
     *
     * 从参数里把 sourceId / aid 抠出来。参数形状：
     *   onRenderFirstFrame(LX/0oYy;)             ← 主
     *   onRenderFirstFrame(Ljava/lang/String;LX/0oYy;)  ← synthetic 变体
     *   onPlayCompleted(Ljava/lang/String;)I     ← 清空用
     */
    private static void onRender(String method, Object[] args) {
        if (args == null || args.length == 0) return;

        // ① 先从 String 参数里直接找 aid
        String aidFromString = null;
        for (Object a : args) {
            if (a instanceof String) {
                String s = (String) a;
                if (looksLikeAid(s)) { aidFromString = s; break; }
            }
        }

        // ② 再从 LX/0oYy（或任意带 getSourceId 的对象）里取
        String sourceId = null;
        long duration = 0;
        for (Object a : args) {
            if (a == null) continue;
            String sid = tryGetSourceId(a);
            if (sid != null) {
                sourceId = sid;
                duration = tryGetTid(a);
                break;
            }
        }

        // ❌ v1.58 首版在这里无条件 renderAid = null —— 真机实测是错的。
        // 证据（diag-20260926-111659）：事件 24 / 播完 10，当前 aid 被清成 "-"，
        // 于是 pickCurrent 退回 lastSeen，又回到了错的条上。
        // 原因：TikTok 在**下一条开始播**的同一时刻，才把上一条的
        // onPlayCompleted 回调出来（帧对齐），清空动作会擦掉刚写入的新值。
        //
        // 正确做法：只清"确实是当前这条播完"。判据 —— 播完事件的 aid
        // 与当前 renderAid **相同**才清；不同则说明是上一条的迟到回调，忽略。
        if (method.startsWith("onPlayCompleted")) {
            completedEvents++;
            completedAt = System.currentTimeMillis();
            String doneAid = aidFromString != null ? aidFromString
                           : (looksLikeAid(sourceId) ? sourceId : null);
            String cur = renderAid;
            if (doneAid != null && doneAid.equals(cur)) {
                renderAid = null;
                trace("播完(当前条) aid=" + doneAid);
            } else {
                // 迟到回调：播完的是别的条，别动当前值
                trace("播完(他条,忽略) aid=" + (doneAid == null ? sourceId : doneAid)
                      + " 保留=" + (cur == null ? "-" : cur));
            }
            return;
        }

        renderEvents++;
        String aid = aidFromString != null ? aidFromString
                   : (looksLikeAid(sourceId) ? sourceId : null);

        // 都拿不到 → 不写入。宁可不给，也不给错的。
        if (aid == null) {
            trace("渲染但未解出 aid src=" + sourceId);
            renderSourceId = sourceId;
            return;
        }

        renderAid = aid;
        renderSourceId = sourceId;
        renderAt = System.currentTimeMillis();
        completedAt = 0;
        trace("上屏 aid=" + aid
              + (sourceId != null && !aid.equals(sourceId) ? " src=" + sourceId : "")
              + (duration != 0 ? " tid=" + duration : ""));
    }

    /** 反射调 getSourceId()。任何失败返回 null。 */
    private static String tryGetSourceId(Object o) {
        try {
            Method m = o.getClass().getMethod("getSourceId");
            Object r = m.invoke(o);
            return (r instanceof String) ? (String) r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射调 getTid()（播放会话 id，诊断用）。失败返回 0。 */
    private static long tryGetTid(Object o) {
        try {
            Method m = o.getClass().getMethod("getTid");
            Object r = m.invoke(o);
            return (r instanceof Number) ? ((Number) r).longValue() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** awemeId 形状：19 位纯数字（真机实测 7689374598789401876）。 */
    private static boolean looksLikeAid(String s) {
        if (s == null || s.length() != 19) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') return false;
        }
        return true;
    }

    private static boolean nameMatches(String name) {
        for (String p : RENDER_METHODS) {
            if (name.equals(p)) return true;
        }
        return false;
    }

    private static void trace(String what) {
        synchronized (TRACE) {
            String t = new java.text.SimpleDateFormat("HH:mm:ss.SSS",
                    java.util.Locale.US).format(new java.util.Date());
            TRACE.addLast(t + " " + what);
            while (TRACE.size() > 8) TRACE.removeFirst();
        }
    }

    private static String shortName(String fq) {
        int i = fq.lastIndexOf('.');
        return i < 0 ? fq : fq.substring(i + 1);
    }

    // ───────────── 对外 ─────────────

    /** 真正上屏的 awemeId；未知返回 null。 */
    static String renderAid() {
        return renderAid;
    }

    /** 上屏时刻（epoch ms）；从未上屏返回 0。 */
    static long renderAt() {
        return renderAt;
    }

    /** 是否刚刚播完（用于不把已播完的当"当前"）。 */
    static boolean justCompleted() {
        return completedAt != 0 && renderAid == null;
    }

    /** 诊断轨迹。 */
    static String traceText() {
        synchronized (TRACE) {
            if (TRACE.isEmpty()) return "（无）";
            StringBuilder b = new StringBuilder();
            for (String x : TRACE) b.append(x).append('\n');
            return b.toString().trim();
        }
    }

    /** 诊断单行。 */
    static String status() {
        return state + " | 事件 " + renderEvents + " / 播完 " + completedEvents
                + " | 当前 aid=" + (renderAid == null ? "-" : renderAid);
    }
}
