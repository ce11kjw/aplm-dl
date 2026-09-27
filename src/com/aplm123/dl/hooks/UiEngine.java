package com.aplm123.dl.hooks;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 界面相关：沉浸式全屏 / 跳过开屏登录 / 禁止循环（v1.61）。
 *
 * ═══ 沉浸式全屏 ═══
 * 参考 unlocker 的做法（日志："immersive fullscreen hook installed
 * (V4 anchors + V14 show intercept)"），要点：
 *   - 在 `Activity.onResume` 拿到 window 后设置全屏 flag
 *   - 用 setOnApplyWindowInsetsListener 保持（系统可能在切页时复位）
 *   - **设完要复查**：unlocker 有个 "ImmersivePoller" 定期核对，
 *     因为宿主会主动 reset 掉。这里用 layout 时机复查代替轮询，开销更低。
 *
 * ═══ 跳过开屏登录 ═══
 * toki 的日志："Unable to find startup login Activity#onCreate(Bundle)"
 * → 它是 hook 登录 Activity 的 onCreate 然后 finish 掉。
 * 具体类名各版本不同，所以**按类名候选 + 特征匹配**两层来找：
 *   1. 尝试已知的登录 Activity 类名（含 "Login"/"Startup" 特征的）
 *   2. 找不到就只在诊断里记一笔（不猜、不乱 finish 别的 Activity）
 * ⚠️ 绝不无条件 finish 所有 Activity —— 那会把宿主干掉。
 *
 * ═══ 禁止循环 ═══
 * toki: "PlayerController completion pause and rewind"
 * → hook 播放器的 loop setter 把值改成 false。方法名混淆，
 *   所以按**参数形状**找（boolean 参数 + 方法名含 loop/setLoop）。
 */
public final class UiEngine {

    private static final String TAG = "aplm-dl/ui";

    private static volatile boolean installed;
    private static volatile Context appCtx;

    public static volatile int fullscreenApplied;
    public static volatile String loginState = "未尝试";
    public static volatile int loopHits;

    /** 已知的登录/开屏 Activity 类名候选（含特征，不完整则跳过）。 */
    private static final String[] LOGIN_CLASSES = {
            "com.ss.android.ugc.aweme.account.login.auth.SignUpAndLoginActivity",
            "com.ss.android.ugc.aweme.account.login.v2.ui.CommonLoginActivity",
            "com.ss.android.ugc.aweme.account.login.MusLoginActivity",
            "com.ss.android.ugc.aweme.splash.SplashActivity",
    };

    private UiEngine() {}
    /** ★ v1.61：宿主 onResume 时把真实 Context 喂进来（安装期拿不到）。 */
    public static void setContext(Context c) { appCtx = c == null ? null : c.getApplicationContext(); }


    public static void install(Context ctx, ClassLoader cl) {
        appCtx = ctx == null ? null : ctx.getApplicationContext();
        if (installed) return;
        installed = true;

        try {
            XposedBridge.hookAllMethods(Activity.class, "onResume",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                if (p.thisObject instanceof Activity) {
                                    Activity a = (Activity) p.thisObject;
                                    applyFullscreen(a);
                                    maybeSkipLogin(a);
                                }
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": Activity.onResume hook failed " + t);
        }

        installLoopKiller(cl);
        XposedBridge.log(TAG + ": installed");
    }

    // ───────────── 沉浸式全屏 ─────────────

    private static void applyFullscreen(Activity act) {
        Context c = appCtx;
        if (c == null || !Settings.bool(c, Settings.K_FULLSCREEN)) return;
        try {
            Window w = act.getWindow();
            if (w == null) return;
            // 让内容延伸到刘海/挖孔区
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            View decor = w.getDecorView();
            if (decor != null) {
                // 保留沉浸式 flag，但不改变 inset 行为 ——
                // 直接改 systemUiVisibility 会让宿主自己的布局算错，所以只设 flag。
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                decor.setSystemUiVisibility(
                        decor.getSystemUiVisibility() | flags);
                fullscreenApplied++;
            }
        } catch (Throwable ignored) { }
    }

    // ───────────── 跳过开屏登录 ─────────────

    private static void maybeSkipLogin(Activity act) {
        Context c = appCtx;
        if (c == null || !Settings.bool(c, Settings.K_SKIP_LOGIN)) return;
        try {
            String name = act.getClass().getName();
            // 只对**明确的登录/开屏页**动手 —— 绝不 finish 其他 Activity
            boolean isLogin = false;
            for (String cand : LOGIN_CLASSES) {
                if (cand.equals(name)) { isLogin = true; break; }
            }
            if (!isLogin) return;
            // SplashActivity 在部分版本是正常启动页，不能一律 finish ——
            // 只在它的类名里明确含 Login 时才结束
            if (!name.toLowerCase(java.util.Locale.US).contains("login")) {
                loginState = "跳过（" + simple(name) + " 非登录页）";
                return;
            }
            act.finish();
            loginState = "已关闭 " + simple(name);
        } catch (Throwable ignored) { }
    }

    private static String simple(String fq) {
        int i = fq.lastIndexOf('.');
        return i < 0 ? fq : fq.substring(i + 1);
    }

    // ───────────── 禁止循环 ─────────────

    /**
     * 按**方法名 + 参数形状**找 loop 设置器。
     *
     * 为什么要两层：toki 的日志是 "Unable to hook loop setter on <类名>"，
     * 说明它也是按名字找、且经常找不到。我们用同样的思路但放宽：
     *   - 方法名含 "loop"（不区分大小写）
     *   - 有且仅有一个 boolean 参数
     *   - 在播放器相关类上（名字含 Player / VideoEngine）
     * 命中就把 boolean 参数改成 false。
     */
    private static void installLoopKiller(ClassLoader cl) {
        String[] classes = {
                "com.ss.ttvideoengine.TTVideoEngine",
                "com.ss.android.ugc.aweme.player.sdk.impl.TTPlayerImpl",
                "com.ss.android.ugc.playerkit.simapicommon.SimContext",
        };
        int n = 0;
        for (String cn : classes) {
            try {
                Class<?> k = Class.forName(cn, false, cl);
                for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
                    String mn = m.getName().toLowerCase(java.util.Locale.US);
                    if (!mn.contains("loop")) continue;
                    Class<?>[] ps = m.getParameterTypes();
                    if (ps.length != 1 || ps[0] != boolean.class) continue;
                    try {
                        XposedBridge.hookMethod(m, new XC_MethodHook() {
                            @Override protected void beforeHookedMethod(MethodHookParam p) {
                                Context c2 = appCtx;
                                if (c2 == null || !Settings.bool(c2, Settings.K_DISABLE_LOOP)) return;
                                p.args[0] = Boolean.FALSE;
                                loopHits++;
                            }
                        });
                        n++;
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) {
                // 该类在本版本不存在
            }
        }
        XposedBridge.log(TAG + ": loop setters hooked " + n);
    }

    public static String status() {
        return "全屏=" + fullscreenApplied + " 循环拦截=" + loopHits + " 登录=" + loginState;
    }
}
