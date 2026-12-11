package com.aplm123.dl2.feature.twitter;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.aplm123.dl2.core.L;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 「下载」浮标：贴在视频页左下角，点一下直接下当前看的这条。
 *
 * ===== 为什么需要它 =====
 * 有些推文服务端没下发下载权限，X 的「…」菜单里根本没有「下载视频」这一项 ——
 * 没有按钮就没有点击，任何 hook 都拦不到。复制链接那条路能用，但要用户先知道能这么干。
 * 这个浮标把入口摆到台面上：看得见、点得着，不需要任何权限判定。
 *
 * ===== 显示条件 =====
 * 只在「刚刚打开过一条含视频的推文」时出现（默认 180 秒内），避免在首页信息流里
 * 挂一个永远点不动的按钮。过期后再点会给一句提示，而不是静默失败。
 *
 * ===== 与悬浮球的关系 =====
 * 两者都贴在 Activity 的 DecorView 上（没有 SYSTEM_ALERT_WINDOW），
 * 所以都用 onResume 补挂。悬浮球在下载时出现，这个浮标在浏览时出现，互不遮挡：
 * 球在右下，浮标在左下。
 */
public final class TwFab {

    private static final String TAG = "twfab";
    private static final int ID = 0x7f0d0002;
    private static final long FRESH_MS = 180_000L;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static java.lang.ref.WeakReference<Activity> hostRef;
    private static View fab;

    private TwFab() {}

    /** 视频被打开时调用（k0#p / k0#g 里已经有同样的时机）。 */
    public static void touch(ClassLoader cl) {
        try {
            Class<?> act = Class.forName("android.app.Activity", false, cl);
            XposedBridge.hookAllMethods(act, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (!(p.thisObject instanceof Activity)) return;
                        hostRef = new java.lang.ref.WeakReference<Activity>((Activity) p.thisObject);
                        if (TwDownload.hasFreshVideo()) attach(host());
                    } catch (Throwable ignored) { }
                }
            });
            L.i(TAG, "下载浮标挂载点已装");
        } catch (Throwable t) {
            L.w(TAG, "浮标挂载点没装上: " + t);
        }
    }

    private static Activity host() {
        java.lang.ref.WeakReference<Activity> r = hostRef;
        return r == null ? null : r.get();
    }

    /** 每次抓到新视频时调用：把浮标挂上去（如果还没挂）。 */
    public static void show() {
        UI.post(new Runnable() {
            @Override public void run() {
                Activity a = host();
                if (a != null) attach(a);
            }
        });
    }

    private static void attach(Activity a) {
        if (a == null) return;
        try {
            final ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
            if (root.findViewById(ID) != null) return;

            TextView v = new TextView(a);
            v.setId(ID);
            v.setText("\u2193 下载");
            v.setTextSize(12);
            v.setTextColor(0xff69001a);
            v.setGravity(Gravity.CENTER);
            v.setPadding(dp(a, 14), dp(a, 9), dp(a, 14), dp(a, 9));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(a, 20));
            bg.setColor(0xffffb3b8);
            v.setBackground(bg);
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (!TwDownload.hasFreshVideo()) {
                        Toast.makeText(view.getContext(), "先打开一条带视频的推文", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(view.getContext(), "开始下载…", Toast.LENGTH_SHORT).show();
                    TwDownload.downloadCurrent();
                }
            });

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.START;
            lp.leftMargin = dp(a, 16);
            lp.bottomMargin = dp(a, 150);
            root.addView(v, lp);
            fab = v;
        } catch (Throwable t) {
            L.w(TAG, "贴浮标失败: " + t);
        }
    }

    /** 过期就撤掉，避免在首页留一个点不动的按钮。 */
    public static void refresh() {
        UI.post(new Runnable() {
            @Override public void run() {
                View v = fab;
                if (v == null) return;
                if (TwDownload.hasFreshVideo()) {
                    v.setVisibility(View.VISIBLE);
                } else {
                    v.setVisibility(View.GONE);
                }
            }
        });
    }

    private static int dp(Context c, int v) {
        return (int) (c.getResources().getDisplayMetrics().density * v + 0.5f);
    }
}
