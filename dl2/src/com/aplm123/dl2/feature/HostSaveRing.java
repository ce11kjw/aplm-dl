package com.aplm123.dl2.feature;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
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
 * TikTok 原生保存的进度圆环。
 *
 * 只读系统通知里的进度条，下载、命名、入库仍是 TikTok 自己的。
 * 不调用 DownloadProgress，长按也只关掉这颗圆环，取消不了宿主下载。
 */
public final class HostSaveRing {

    private static final String TAG = "hostsave";
    private static final int BALL_ID = 0x7f0d0d13;
    private static final int BASE_DP = 64;
    private static final int ARC = 0xFF34E3A0;
    private static final int TRACK = 0xFF3A4454;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static java.lang.ref.WeakReference<Activity> hostRef;
    private static Ring view;
    private static int activeId = Integer.MIN_VALUE;
    private static boolean visible;
    private static int pct;
    private static String label = "";
    private static long hideAt;
    private static long lastNs;
    private static int lastPct = -1;
    private static boolean posLoaded;
    private static float posX;
    private static float posY;

    private HostSaveRing() {}

    public static void install(ClassLoader cl) {
        try {
            Class<?> act = Class.forName("android.app.Activity", false, cl);
            XposedBridge.hookAllMethods(act, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!(p.thisObject instanceof Activity)) return;
                    hostRef = new java.lang.ref.WeakReference<Activity>((Activity) p.thisObject);
                    if (visible) UI.post(new Runnable() {
                        @Override public void run() { attach(host()); }
                    });
                }
            });
            XposedBridge.hookAllMethods(NotificationManager.class, "notify", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) { read(p.args); }
            });
            XposedBridge.hookAllMethods(NotificationManager.class, "cancel", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) { onCancel(p.args); }
            });
            L.i(TAG, "原生保存圆环已挂上，只跟通知进度");
        } catch (Throwable t) {
            L.w(TAG, "原生保存圆环没挂上: " + t);
        }
    }

    private static void read(Object[] args) {
        if (args == null) return;
        Notification n = null;
        int id = Integer.MIN_VALUE;
        for (Object a : args) {
            if (a instanceof Notification) n = (Notification) a;
            else if (a instanceof Integer && id == Integer.MIN_VALUE) id = (Integer) a;
        }
        if (n == null || n.extras == null) return;
        Bundle ex = n.extras;
        boolean has = ex.containsKey(Notification.EXTRA_PROGRESS)
                || ex.containsKey(Notification.EXTRA_PROGRESS_MAX);
        if (!has) return;
        int max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
        int cur = ex.getInt(Notification.EXTRA_PROGRESS, 0);
        boolean ind = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false);
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        String name = title == null ? "" : title.toString();
        String sub = text == null ? "" : text.toString();
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        if (max <= 0 && !ind) {
            if (id == activeId) finish(sub.length() == 0 ? "已保存" : sub);
            return;
        }
        activeId = id;
        int p = ind || max <= 0 ? -1 : (int) (cur * 100L / max);
        if (!ongoing && p >= 100) {
            finish(sub.length() == 0 ? "已保存" : sub);
            return;
        }
        long now = System.nanoTime();
        if (now - lastNs < 150_000_000L && lastPct >= 0 && p >= 0 && p - lastPct < 2) return;
        lastNs = now;
        lastPct = p;
        show(name, sub, p);
    }

    private static void onCancel(Object[] args) {
        if (args == null || args.length == 0) {
            if (visible) finish("已保存");
            return;
        }
        for (Object a : args) {
            if (a instanceof Integer && ((Integer) a).intValue() == activeId) {
                finish("已保存");
                return;
            }
        }
    }

    private static void show(final String name, final String sub, final int p) {
        visible = true;
        hideAt = 0;
        pct = p;
        label = (sub == null || sub.length() == 0) ? name : sub;
        UI.post(new Runnable() {
            @Override public void run() {
                attach(current());
                if (view != null) {
                    view.pct = p;
                    view.text = label;
                    view.invalidate();
                }
            }
        });
    }

    private static void finish(final String msg) {
        if (!visible && activeId == Integer.MIN_VALUE) return;
        activeId = Integer.MIN_VALUE;
        lastPct = -1;
        pct = 100;
        label = msg == null ? "已保存" : msg;
        hideAt = System.currentTimeMillis() + 2000;
        UI.post(new Runnable() {
            @Override public void run() {
                if (view != null) {
                    view.pct = 100;
                    view.text = label;
                    view.invalidate();
                }
                UI.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (hideAt > 0 && System.currentTimeMillis() >= hideAt) hide();
                    }
                }, 2100);
            }
        });
    }

    private static void hide() {
        visible = false;
        hideAt = 0;
        UI.post(new Runnable() {
            @Override public void run() {
                Ring v = view;
                view = null;
                if (v != null && v.getParent() instanceof ViewGroup) {
                    ((ViewGroup) v.getParent()).removeView(v);
                }
            }
        });
    }

    private static Activity host() {
        java.lang.ref.WeakReference<Activity> r = hostRef;
        return r == null ? null : r.get();
    }

    private static Activity current() {
        Activity h = host();
        if (h != null && !h.isFinishing()) return h;
        return h;
    }

    private static void attach(Activity a) {
        if (a == null) return;
        try {
            ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
            if (view != null && view.getParent() == root) return;
            if (view != null && view.getParent() instanceof ViewGroup) {
                ((ViewGroup) view.getParent()).removeView(view);
            }
            View old = root.findViewById(BALL_ID);
            if (old != null && old != view) root.removeView(old);
            Ring v = view != null ? view : new Ring(a);
            v.setId(BALL_ID);
            if (v.getLayoutParams() == null) {
                int size = dp(a, BASE_DP);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
                lp.gravity = Gravity.BOTTOM | Gravity.END;
                lp.bottomMargin = dp(a, 150);
                lp.rightMargin = dp(a, 16);
                root.addView(v, lp);
            } else {
                root.addView(v);
            }
            view = v;
            place(v);
            v.pct = pct;
            v.text = label;
            v.invalidate();
        } catch (Throwable t) {
            L.w(TAG, "贴原生圆环失败: " + t);
        }
    }

    private static void place(final Ring v) {
        if (!posLoaded) {
            posLoaded = true;
            posX = parse(Store.getStr("ball_tx", "0"));
            posY = parse(Store.getStr("ball_ty", "0"));
        }
        v.setTranslationX(posX);
        v.setTranslationY(posY);
        v.post(new Runnable() {
            @Override public void run() {
                float[] c = clamp(v, posX, posY);
                posX = c[0];
                posY = c[1];
                v.setTranslationX(posX);
                v.setTranslationY(posY);
            }
        });
    }

    private static void remember(float x, float y) {
        posX = x;
        posY = y;
        final float sx = x;
        final float sy = y;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Store.setStr("ball_tx", String.format(java.util.Locale.US, "%.1f", sx));
                    Store.setStr("ball_ty", String.format(java.util.Locale.US, "%.1f", sy));
                } catch (Throwable ignored) { }
            }
        }, "aplm-host-ball").start();
    }

    private static float[] clamp(View v, float x, float y) {
        View p = v.getParent() instanceof View ? (View) v.getParent() : null;
        int pw = p == null ? 0 : p.getWidth();
        int ph = p == null ? 0 : p.getHeight();
        if (pw <= 0 || ph <= 0 || !(v.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return new float[]{ x, y };
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        int ball = dp(v.getContext(), BASE_DP);
        float minX = lp.rightMargin + ball - pw;
        float maxX = lp.rightMargin;
        float minY = lp.bottomMargin + ball - ph;
        float maxY = lp.bottomMargin;
        if (x < minX) x = minX;
        if (x > maxX) x = maxX;
        if (y < minY) y = minY;
        if (y > maxY) y = maxY;
        return new float[]{ x, y };
    }

    private static float parse(String s) {
        try { return Float.parseFloat(s); } catch (Throwable t) { return 0f; }
    }

    private static int dp(Context c, int v) {
        return (int) (c.getResources().getDisplayMetrics().density * v + 0.5f);
    }

    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        int pct = -1;
        String text = "";
        private float downX, downY;
        private long downAt;
        private boolean moved;

        Ring(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(c, 3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setColor(0xFFF1F5FA);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setFakeBoldText(true);
            textPaint.setTextSize(dp(c, 13));
        }

        @Override protected void onDraw(Canvas c) {
            float r = Math.min(getWidth(), getHeight()) / 2f;
            float cx = getWidth() - r;
            float cy = getHeight() - r;
            c.drawCircle(cx, cy, r - dp(getContext(), 2), paint(0xE612161D, Paint.Style.FILL));
            float inset = dp(getContext(), 5);
            arc.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(TRACK);
            c.drawArc(arc, 0, 360, false, paint);
            paint.setColor(ARC);
            if (pct >= 0) c.drawArc(arc, -90, 360f * Math.min(pct, 100) / 100f, false, paint);
            else {
                c.drawArc(arc, (System.currentTimeMillis() / 8f) % 360f, 90, false, paint);
                if (isAttachedToWindow()) postInvalidateDelayed(60);
            }
            String mid = pct >= 0 ? pct + "%" : "↓";
            c.drawText(mid, cx, cy + dp(getContext(), 5), textPaint);
        }

        private Paint fill;

        private Paint paint(int color, Paint.Style style) {
            if (fill == null) fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setStyle(style);
            fill.setColor(color);
            return fill;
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
                        float[] c = clamp(this, getTranslationX() + dx, getTranslationY() + dy);
                        setTranslationX(c[0]);
                        setTranslationY(c[1]);
                        posX = c[0];
                        posY = c[1];
                        downX = e.getRawX();
                        downY = e.getRawY();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (moved) {
                        remember(getTranslationX(), getTranslationY());
                        return true;
                    }
                    if (e.getActionMasked() == MotionEvent.ACTION_UP
                            && System.currentTimeMillis() - downAt > 600) {
                        hide();
                    }
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }
    }
}
