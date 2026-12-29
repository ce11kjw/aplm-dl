package com.aplm123.dl2.feature;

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
import com.aplm123.dl2.core.Store;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 下载通知：右下角圆环，不是系统通知栏。
 *
 * 圆圈边框是进度。点一下展开文件名和大小，长按取消。
 * 挂在当前 Activity 的 DecorView 上，不申请悬浮窗权限。
 * 切页后靠 Activity.onResume 再贴一次。
 */
public final class DownloadProgress {

    private static final String TAG = "dlprog";
    private static final String K_TX = "ball_tx";
    private static final String K_TY = "ball_ty";
    private static final int BALL_ID = 0x7f0d0d12;
    private static final int BASE_DP = 64;
    private static final int PANEL_DP = 64;
    private static final int ARC = 0xFF34E3A0;
    private static final int TRACK = 0xFF3A4454;
    private static final int FAIL = 0xFFFF5C6C;

    private static final Handler UI = new Handler(Looper.getMainLooper());

    private static java.lang.ref.WeakReference<Activity> hostRef;
    private static BallView view;

    private static volatile int pct = -1;
    private static volatile String title = "";
    private static volatile String sub = "";
    private static volatile boolean failed;
    private static volatile boolean visible;
    private static volatile boolean expandedPref;
    private static volatile boolean cancelled;
    private static long hideAt;
    private static long lastNs;
    private static int lastPct = -1;
    /** 相对默认右下角的位移。进程内立刻生效，松手后写入配置，重启还在原处。 */
    private static boolean posLoaded;
    private static float posX;
    private static float posY;

    private static Runnable onCancel = new Runnable() {
        @Override public void run() { cancelled = true; }
    };

    private DownloadProgress() {}

    /** 记住当前页面，下载开始时才能把圆环贴上去。 */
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
            L.i(TAG, "下载圆环已挂上");
        } catch (Throwable t) {
            L.w(TAG, "下载圆环没挂上: " + t);
        }
    }

    public static void setOnCancel(Runnable r) {
        onCancel = r == null ? new Runnable() {
            @Override public void run() { cancelled = true; }
        } : r;
    }

    public static boolean cancelled() {
        return cancelled;
    }

    public static void begin(Context ctx, String name) {
        begin(name);
    }

    public static void begin(String name) {
        cancelled = false;
        expandedPref = false;
        failed = false;
        pct = 0;
        lastPct = -1;
        lastNs = 0L;
        title = name == null ? "" : name;
        sub = "准备下载…";
        visible = true;
        hideAt = 0;
        UI.post(new Runnable() {
            @Override public void run() { attach(current()); apply(); }
        });
    }

    public static void update(Context ctx, String name, long done, long total) {
        update(done, total);
    }

    public static void update(long done, long total) {
        long now = System.nanoTime();
        int p = total > 0 ? (int) (done * 100L / total) : -1;
        if (now - lastNs < 150_000_000L && lastPct >= 0 && p >= 0 && p - lastPct < 2) return;
        lastNs = now;
        lastPct = p;
        pct = p;
        sub = total > 0 ? human(done) + " / " + human(total) : human(done);
        UI.post(new Runnable() {
            @Override public void run() { apply(); }
        });
    }

    public static void ok(Context ctx, String name, long bytes) {
        done("已保存 " + human(bytes));
    }

    public static void done(String msg) {
        expandedPref = false;
        failed = false;
        pct = 100;
        sub = msg == null ? "已保存" : msg;
        hideAt = System.currentTimeMillis() + 2500;
        UI.post(new Runnable() {
            @Override public void run() {
                apply();
                scheduleHide(2600);
            }
        });
    }

    public static void fail(Context ctx, String name, String why) {
        if (name != null && name.length() > 0) title = name;
        fail(why == null ? "失败" : "失败：" + why);
    }

    public static void fail(String msg) {
        expandedPref = false;
        failed = true;
        visible = true;
        pct = -1;
        sub = msg == null ? "失败" : msg;
        hideAt = System.currentTimeMillis() + 4000;
        UI.post(new Runnable() {
            @Override public void run() {
                attach(current());
                apply();
                scheduleHide(4100);
            }
        });
    }

    private static void scheduleHide(int delay) {
        UI.postDelayed(new Runnable() {
            @Override public void run() {
                if (hideAt > 0 && System.currentTimeMillis() >= hideAt) hide();
            }
        }, delay);
    }

    private static Activity host() {
        java.lang.ref.WeakReference<Activity> r = hostRef;
        return r == null ? null : r.get();
    }

    /** onResume 还没走到时，从 ActivityThread 里找一个没暂停的页面。 */
    private static Activity current() {
        Activity h = host();
        if (h != null && !h.isFinishing()) return h;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Field f = at.getDeclaredField("mActivities");
            f.setAccessible(true);
            Object map = f.get(thread);
            if (map instanceof java.util.Map) {
                for (Object rec : ((java.util.Map<?, ?>) map).values()) {
                    java.lang.reflect.Field paused = rec.getClass().getDeclaredField("paused");
                    paused.setAccessible(true);
                    if (Boolean.TRUE.equals(paused.get(rec))) continue;
                    java.lang.reflect.Field actf = rec.getClass().getDeclaredField("activity");
                    actf.setAccessible(true);
                    Object a = actf.get(rec);
                    if (a instanceof Activity) {
                        hostRef = new java.lang.ref.WeakReference<Activity>((Activity) a);
                        return (Activity) a;
                    }
                }
            }
        } catch (Throwable ignored) { }
        return host();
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
            View old = root.findViewById(BALL_ID);
            if (old != null) {
                if (old instanceof BallView) {
                    view = (BallView) old;
                    apply();
                    return;
                }
                root.removeView(old);
            }
            BallView v = new BallView(a);
            v.setId(BALL_ID);
            int size = dp(a, BASE_DP);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.gravity = Gravity.BOTTOM | Gravity.END;
            lp.bottomMargin = dp(a, 150);
            lp.rightMargin = dp(a, 16);
            root.addView(v, lp);
            view = v;
            restore(v);
            apply();
        } catch (Throwable t) {
            L.w(TAG, "贴圆环失败: " + t);
        }
    }

    private static void loadPos() {
        if (posLoaded) return;
        posLoaded = true;
        posX = parse(Store.getStr(K_TX, "0"));
        posY = parse(Store.getStr(K_TY, "0"));
    }

    private static float parse(String s) {
        try { return Float.parseFloat(s); } catch (Throwable t) { return 0f; }
    }

    /** 球心必须留在屏幕内。展开时球仍贴在视图右下角，所以按球的直径算，不按整张卡片。 */
    private static void restore(final BallView v) {
        loadPos();
        applyPos(v, posX, posY);
        v.post(new Runnable() {
            @Override public void run() { applyPos(v, posX, posY); }
        });
    }

    private static void applyPos(BallView v, float x, float y) {
        float[] c = clamp(v, x, y);
        v.setTranslationX(c[0]);
        v.setTranslationY(c[1]);
        posX = c[0];
        posY = c[1];
    }

    private static void nudge(BallView v, float dx, float dy) {
        loadPos();
        applyPos(v, v.getTranslationX() + dx, v.getTranslationY() + dy);
    }

    private static void commitPos(BallView v) {
        applyPos(v, v.getTranslationX(), v.getTranslationY());
        final float x = posX;
        final float y = posY;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Store.setStr(K_TX, String.format(java.util.Locale.US, "%.1f", x));
                    Store.setStr(K_TY, String.format(java.util.Locale.US, "%.1f", y));
                } catch (Throwable ignored) { }
            }
        }, "aplm-ball-pos").start();
    }

    private static float[] clamp(View v, float x, float y) {
        View p = (View) v.getParent();
        int pw = p == null ? 0 : p.getWidth();
        int ph = p == null ? 0 : p.getHeight();
        if (pw <= 0 || ph <= 0) return new float[]{ x, y };
        int ball = dp(v.getContext(), BASE_DP);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        int rm = lp == null ? 0 : lp.rightMargin;
        int bm = lp == null ? 0 : lp.bottomMargin;
        float minX = rm + ball - pw;
        float maxX = rm;
        float minY = bm + ball - ph;
        float maxY = bm;
        if (x < minX) x = minX;
        if (x > maxX) x = maxX;
        if (y < minY) y = minY;
        if (y > maxY) y = maxY;
        return new float[]{ x, y };
    }

    private static int dp(Context c, int v) {
        return (int) (c.getResources().getDisplayMetrics().density * v + 0.5f);
    }

    static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return (n / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0);
    }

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
            bg.setColor(0xE612161D);
            label.setColor(Color.WHITE);
            label.setTextAlign(Paint.Align.CENTER);
            panel.setStyle(Paint.Style.FILL);
            panel.setColor(0xF2171C26);
        }

        void setPct(int p) { curPct = p; }
        void setTitle(String s) { curTitle = s == null ? "" : s; }
        void setSub(String s) { curSub = s == null ? "" : s; }
        void setFailed(boolean f) { curFailed = f; }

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
            float cx = w - r, cy = h - r;
            c.drawCircle(cx, cy, r - dp(getContext(), 2), bg);
            float inset = dp(getContext(), 5);
            arc.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset);
            ring.setColor(TRACK);
            c.drawArc(arc, 0, 360, false, ring);
            int p = curPct;
            if (p >= 0) {
                ring.setColor(curFailed ? FAIL : ARC);
                c.drawArc(arc, -90, 360f * Math.min(p, 100) / 100f, false, ring);
            } else {
                ring.setColor(curFailed ? FAIL : ARC);
                float start = (System.currentTimeMillis() / 8) % 360;
                c.drawArc(arc, start, 90, false, ring);
                if (isAttachedToWindow()) postInvalidateDelayed(60);
            }
            label.setColor(curFailed ? FAIL : 0xFFF1F5FA);
            label.setTextSize(dp(getContext(), 14));
            label.setFakeBoldText(true);
            label.setTextAlign(Paint.Align.CENTER);
            String mid = p >= 0 ? p + "%" : (curFailed ? "!" : "↓");
            c.drawText(mid, cx, cy + dp(getContext(), 5), label);
            if (!expanded) return;
            float pad = dp(getContext(), 10);
            label.setTextSize(dp(getContext(), 12));
            float wTitle = label.measureText(curTitle);
            label.setTextSize(dp(getContext(), 10));
            float wSub = label.measureText(curSub);
            float pw = Math.min(w - dp(getContext(), 8), Math.max(wTitle, wSub) + pad * 2);
            float ph = dp(getContext(), 50);
            float right = w - dp(getContext(), 2);
            RectF rf = new RectF(right - pw, h - basePx - ph - dp(getContext(), 6), right,
                    h - basePx - dp(getContext(), 6));
            c.drawRoundRect(rf, dp(getContext(), 12), dp(getContext(), 12), panel);
            label.setTextAlign(Paint.Align.LEFT);
            label.setTextSize(dp(getContext(), 12));
            label.setColor(0xFFF1F5FA);
            label.setFakeBoldText(false);
            c.drawText(clip(curTitle, pw - pad * 2), rf.left + pad, rf.top + dp(getContext(), 19), label);
            label.setTextSize(dp(getContext(), 10));
            label.setColor(0xFF98A3B5);
            c.drawText(clip(curSub, pw - pad * 2), rf.left + pad, rf.top + dp(getContext(), 37), label);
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
                        nudge(this, dx, dy);
                        downX = e.getRawX();
                        downY = e.getRawY();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (moved) {
                        commitPos(this);
                        return true;
                    }
                    if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
                    if (!moved) {
                        if (System.currentTimeMillis() - downAt > 600) {
                            cancelled = true;
                            try { onCancel.run(); } catch (Throwable ignored) { }
                            fail("已取消");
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
