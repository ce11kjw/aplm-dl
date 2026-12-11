package com.aplm123.dl2.feature.twitter;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.aplm123.dl2.core.L;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 下载悬浮球：圆圈边框就是环形进度条，点一下展开详情（文件名 / 已下 / 总大小 / 百分比），
 * 长按取消，拖动可挪位置。
 *
 * ===== 为什么这次用 View（而 DownloadProgress 用通知） =====
 * 通知栏那套在 TikTok 够用：保存由宿主自己完成。X 这边是模块自己的线程从头下到尾，
 * 用户又不愿意离开当前页 —— 悬浮球才是对的形态。代价是必须挂到 Activity 的 DecorView，
 * 并且每次 onResume 补挂一次（切页/旋转后 View 会被系统回收）。
 *
 * ===== 为什么不用 WindowManager 叠加层 =====
 * TYPE_APPLICATION_OVERLAY 需要 SYSTEM_ALERT_WINDOW，宿主（X）没有，模块也改不了它的权限表。
 *
 * ===== 展开时为什么要改 LayoutParams =====
 * View 的绘制被自己的 bounds 裁剪。详情面板画在球上方，如果 view 只有球的尺寸，
 * 面板会被裁掉一半 —— 所以展开时把 view 临时加高，球按其底边对齐，收起时还原。
 * 只加宽/加高、不改 gravity（BOTTOM|END），球的视觉位置就不会跳。
 */
public final class TwBall {

    private static final String TAG = "twball";
    private static final int BALL_ID = 0x7f0d0001;
    private static final int BASE_DP = 64;      // 球直径
    private static final int PANEL_DP = 64;     // 展开时额外加的高度

    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** 弱引用：下载可能持续几十秒，别把 Activity 钉在内存里。 */
    private static java.lang.ref.WeakReference<Activity> hostRef;
    private static BallView view;

    private static volatile int pct = -1;       // -1 = 不确定进度
    private static volatile String title = "";
    private static volatile String sub = "";
    private static volatile boolean failed;
    private static volatile boolean visible;
    /** 详情面板是否展开。按需求：开始下载只出圆圈，点一下才展开卡片。 */
    private static volatile boolean expandedPref = false;
    private static long hideAt;

    private TwBall() {}

    /** 挂在 Activity.onResume 上：每次回来都补挂一次。 */
    public static void install(ClassLoader cl) {
        try {
            Class<?> act = Class.forName("android.app.Activity", false, cl);
            XposedBridge.hookAllMethods(act, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (!(p.thisObject instanceof Activity)) return;
                        hostRef = new java.lang.ref.WeakReference<Activity>((Activity) p.thisObject);
                        if (visible) attach(host());
                    } catch (Throwable ignored) { }
                }
            });
            L.i(TAG, "悬浮球挂载点已装");
        } catch (Throwable t) {
            L.w(TAG, "悬浮球挂载点没装上: " + t);
        }
    }

    // ───────── 状态 ─────────

    public static void begin(String name) {
        expandedPref = false;      // 只要圆圈，不要卡片
        pct = 0;
        title = name;
        sub = "准备下载…";
        failed = false;
        visible = true;
        hideAt = 0;
        UI.post(new Runnable() {
            @Override public void run() { attach(host()); apply(); }
        });
    }

    public static void update(long done, long total) {
        pct = total > 0 ? (int) (done * 100L / total) : -1;
        sub = total > 0 ? human(done) + " / " + human(total) : human(done);
        UI.post(new Runnable() {
            @Override public void run() { apply(); }
        });
    }

    public static void done(String msg) {
        expandedPref = false;
        pct = 100;
        sub = msg;
        hideAt = System.currentTimeMillis() + 2500;
        UI.post(new Runnable() {
            @Override public void run() {
                apply();
                UI.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (hideAt > 0 && System.currentTimeMillis() >= hideAt) hide();
                    }
                }, 2600);
            }
        });
    }

    public static void fail(String msg) {
        expandedPref = false;
        failed = true;
        pct = -1;
        sub = msg;
        hideAt = System.currentTimeMillis() + 4000;
        UI.post(new Runnable() {
            @Override public void run() {
                apply();
                UI.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (hideAt > 0 && System.currentTimeMillis() >= hideAt) hide();
                    }
                }, 4100);
            }
        });
    }

    private static Activity host() {
        java.lang.ref.WeakReference<Activity> r = hostRef;
        return r == null ? null : r.get();
    }

    private static void hide() {
        visible = false;
        hideAt = 0;
        UI.post(new Runnable() {
            @Override public void run() {
                BallView v = view;
                view = null;
                if (v != null && v.getParent() instanceof ViewGroup) {
                    try { ((ViewGroup) v.getParent()).removeView(v); } catch (Throwable ignored) { }
                }
            }
        });
    }

    private static void apply() {
        BallView v = view;
        if (v == null) return;
        v.setPct(pct);
        v.setTitle(title);
        v.setSub(sub);
        v.setFailed(failed);
        v.setExpanded(expandedPref);
        v.invalidate();
    }

    private static void attach(Activity a) {
        if (a == null) return;
        try {
            ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
            if (view != null && view.getParent() == root) return;
            if (root.findViewById(BALL_ID) != null) return;

            BallView v = new BallView(a);
            v.setId(BALL_ID);
            int size = dp(a, BASE_DP);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.gravity = Gravity.BOTTOM | Gravity.END;
            lp.bottomMargin = dp(a, 150);
            lp.rightMargin = dp(a, 16);
            root.addView(v, lp);
            view = v;
            apply();
        } catch (Throwable t) {
            L.w(TAG, "贴球失败: " + t);
        }
    }

    private static int dp(Context c, int v) {
        return (int) (c.getResources().getDisplayMetrics().density * v + 0.5f);
    }

    private static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024f);
        return String.format("%.1f MB", b / 1048576f);
    }

    // ───────── 球本体 ─────────

    private static final class BallView extends View {

        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint panel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final int basePx;

        private int curPct = -1;
        private String curTitle = "";
        private String curSub = "";
        private boolean curFailed;
        private boolean expanded;

        private float downX, downY;
        private long downAt;
        private boolean moved;

        BallView(Context c) {
            super(c);
            basePx = dp(c, BASE_DP);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(c, 3));
            ring.setStrokeCap(Paint.Cap.ROUND);
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(0xE6211F26);            // M3 surfaceContainer
            label.setColor(Color.WHITE);
            label.setTextAlign(Paint.Align.CENTER);
            panel.setStyle(Paint.Style.FILL);
            panel.setColor(0xF22B2930);          // M3 surfaceContainerHigh
        }

        void setPct(int p) { curPct = p; }
        void setTitle(String s) { curTitle = s == null ? "" : s; }
        void setSub(String s) { curSub = s == null ? "" : s; }
        void setFailed(boolean f) { curFailed = f; }

        /** 用户点按由这里回写全局偏好；下载流程改状态走 TwBall.expandedPref。 */
        void setExpanded(boolean on) {
            if (expanded == on) return;
            expanded = on;
            expandedPref = on;
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp != null) {
                lp.width = on ? dp(getContext(), BASE_DP * 3) : basePx;
                lp.height = on ? basePx + dp(getContext(), PANEL_DP) : basePx;
                setLayoutParams(lp);
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float r = basePx / 2f;
            float cx = w - r, cy = h - r;        // 球贴右下角，展开时只往上长

            c.drawCircle(cx, cy, r - dp(getContext(), 2), bg);

            float inset = dp(getContext(), 5);
            arc.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset);
            ring.setColor(0xFF49454F);
            c.drawArc(arc, 0, 360, false, ring);

            int p = curPct;
            if (p >= 0) {
                ring.setColor(curFailed ? 0xFFFFB4AB : 0xFFFFB3B8);   // M3 primary / error
                c.drawArc(arc, -90, 360f * Math.min(p, 100) / 100f, false, ring);
            } else {
                ring.setColor(curFailed ? 0xFFFFB4AB : 0xFFFFB3B8);
                float start = (System.currentTimeMillis() / 8) % 360;
                c.drawArc(arc, start, 90, false, ring);
                if (isAttachedToWindow()) postInvalidateDelayed(60);
            }

            label.setColor(curFailed ? 0xFFFFB4AB : 0xFFE6E0E9);
            label.setTextSize(dp(getContext(), 14));
            label.setFakeBoldText(true);
            String mid = p >= 0 ? p + "%" : (curFailed ? "!" : "↓");
            c.drawText(mid, cx, cy + dp(getContext(), 5), label);

            if (!expanded) return;
            // 面板：球上方，右对齐球心
            float pad = dp(getContext(), 10);
            label.setTextSize(dp(getContext(), 12));
            float wTitle = label.measureText(curTitle);
            label.setTextSize(dp(getContext(), 10));
            float wSub = label.measureText(curSub);
            float pw = Math.min(w - dp(getContext(), 8),
                    Math.max(wTitle, wSub) + pad * 2);
            float ph = dp(getContext(), 50);
            float right = w - dp(getContext(), 2);
            RectF rf = new RectF(right - pw, h - basePx - ph - dp(getContext(), 6), right,
                    h - basePx - dp(getContext(), 6));
            c.drawRoundRect(rf, dp(getContext(), 12), dp(getContext(), 12), panel);

            label.setTextAlign(Paint.Align.LEFT);
            label.setTextSize(dp(getContext(), 12));
            label.setColor(0xFFE6E0E9);
            label.setFakeBoldText(false);
            c.drawText(clip(curTitle, pw - pad * 2), rf.left + pad, rf.top + dp(getContext(), 19), label);
            label.setTextSize(dp(getContext(), 10));
            label.setColor(0xFFCAC4D0);
            c.drawText(clip(curSub, pw - pad * 2), rf.left + pad, rf.top + dp(getContext(), 37), label);
            label.setTextAlign(Paint.Align.CENTER);
        }

        private String clip(String s, float maxW) {
            if (s == null || s.length() == 0) return "";
            if (label.measureText(s) <= maxW) return s;
            String t = s;
            while (t.length() > 4 && label.measureText(t + "…") > maxW) {
                t = t.substring(0, t.length() - 1);
            }
            return t + "…";
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    downAt = System.currentTimeMillis();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > dp(getContext(), 4) || Math.abs(dy) > dp(getContext(), 4)) moved = true;
                    if (moved) {
                        setTranslationX(getTranslationX() + dx);
                        setTranslationY(getTranslationY() + dy);
                        downX = e.getRawX();
                        downY = e.getRawY();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!moved) {
                        if (System.currentTimeMillis() - downAt > 600) {
                            TwSave.cancel();
                            curSub = "已取消";
                            invalidate();
                        } else {
                            setExpanded(!expanded);
                        }
                    }
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }
    }
}
