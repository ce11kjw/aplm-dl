package com.aplm123.dl2.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.WeakHashMap;

/**
 * 通用小件：实底圆角 / 水波纹 / 底部弹层 / 按压反馈 / 入场动效。
 * 弹层从底部滑入（240ms decelerate），实色底、顶部圆角 28。
 */
public final class Widgets {

    private Widgets() { }

    /** 弹层 → 内容根，供关闭时播退场动画。 */
    private static final WeakHashMap<Dialog, View> SHEETS = new WeakHashMap<>();
    /** 同一属性上一次弹簧，改目标前先停掉，避免两段抢。 */
    private static final WeakHashMap<View, SpringAnimation> SPRING_X = new WeakHashMap<>();
    private static final WeakHashMap<View, SpringAnimation> SPRING_SX = new WeakHashMap<>();
    private static final WeakHashMap<View, SpringAnimation> SPRING_SY = new WeakHashMap<>();

    /** 起步快、收尾长。对应贝塞尔 (0.16, 1, 0.3, 1)，不是匀速也不是回弹插值器。 */
    public static PathInterpolator easeOut() {
        return new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    }

    /**
     * 弹簧到位。damping 小于 1 会轻轻过一下再停，0.7 左右是开关那种回弹，0.85 几乎不超调。
     */
    public static void springTo(View v, DynamicAnimation.ViewProperty prop, float to,
                                float damping, float stiffness) {
        if (v == null || prop == null) return;
        if (reducedMotion(v.getContext())) {
            stopSpring(v);
            snap(v, prop, to);
            return;
        }
        WeakHashMap<View, SpringAnimation> bag = bag(prop);
        if (bag == null) {
            snap(v, prop, to);
            return;
        }
        SpringAnimation prev = bag.remove(v);
        if (prev != null) prev.cancel();
        SpringAnimation anim = new SpringAnimation(v, prop, to);
        anim.setSpring(new SpringForce(to)
                .setDampingRatio(damping)
                .setStiffness(stiffness));
        bag.put(v, anim);
        anim.start();
    }

    private static WeakHashMap<View, SpringAnimation> bag(DynamicAnimation.ViewProperty prop) {
        if (prop == DynamicAnimation.TRANSLATION_X) return SPRING_X;
        if (prop == DynamicAnimation.SCALE_X) return SPRING_SX;
        if (prop == DynamicAnimation.SCALE_Y) return SPRING_SY;
        return null;
    }

    /** 停掉这个 View 上还在跑的弹簧，避免和直接设值抢。 */
    public static void stopSpring(View v) {
        if (v == null) return;
        SpringAnimation a = SPRING_X.remove(v);
        if (a != null) a.cancel();
        a = SPRING_SX.remove(v);
        if (a != null) a.cancel();
        a = SPRING_SY.remove(v);
        if (a != null) a.cancel();
    }

    private static void snap(View v, DynamicAnimation.ViewProperty prop, float to) {
        if (prop == DynamicAnimation.TRANSLATION_X) v.setTranslationX(to);
        else if (prop == DynamicAnimation.SCALE_X) v.setScaleX(to);
        else if (prop == DynamicAnimation.SCALE_Y) v.setScaleY(to);
    }

    /** 把弹层内容登记进来，Widgets.dismiss 时才有东西可播退场。 */
    public static void bind(Dialog d, View box) {
        if (d != null && box != null) SHEETS.put(d, box);
    }

    public interface OnPick { void onPick(int which); }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 1px 级细线宽度（高密度屏也不至于粗成一条杠）。 */
    public static int hair(Context c) {
        return Math.max(1, Math.round(0.7f * c.getResources().getDisplayMetrics().density));
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable roundStroke(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable g = round(color, radiusPx);
        g.setStroke(strokePx, strokeColor);
        return g;
    }

    /** 竖向渐变（上亮下暗）：主按钮 / 高亮胶囊。 */
    public static GradientDrawable gradient(int top, int bottom, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ top, bottom });
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** 玻璃卡片：上亮下暗渐变 + 1px 细描边，圆角 R_CARD。 */
    public static GradientDrawable glass(Context c) {
        return glass(c, Tokens.R_CARD);
    }

    public static GradientDrawable glass(Context c, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Tokens.CARD_TOP, Tokens.CARD_BOT });
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(hair(c), Tokens.CARD_STROKE);
        return g;
    }

    /** 透明底 + 水波纹（圆角矩形遮罩）。 */
    public static Drawable ripple(float radiusPx, int rippleColor) {
        GradientDrawable mask = round(0xffffffff, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
    }

    /** 带底色的水波纹。 */
    public static Drawable rippleOn(int color, float radiusPx, int rippleColor) {
        GradientDrawable content = round(color, radiusPx);
        GradientDrawable mask = round(0xffffffff, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** 任意底图 + 圆角水波纹。 */
    public static Drawable rippleWrap(Drawable content, float radiusPx, int rippleColor) {
        GradientDrawable mask = round(0xffffffff, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /** 系统是否关了动画（开发者选项 / 无障碍 → 动画时长缩放 = 0）。 */
    public static boolean reducedMotion(Context c) {
        try {
            float s = android.provider.Settings.Global.getFloat(c.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return s == 0f;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 按下缩小、松手弹回。不消费触摸（返回 false），点击与 ripple 照常走。 */
    public static void press(final View v) { press(v, 0.97f); }

    public static void press(final View v, final float scale) {
        if (v == null) return;
        v.setClickable(true);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (reducedMotion(view.getContext())) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        stopSpring(view);
                        view.animate().cancel();
                        view.animate().scaleX(scale).scaleY(scale)
                                .setDuration(90)
                                .setInterpolator(new DecelerateInterpolator()).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        springTo(view, DynamicAnimation.SCALE_X, 1f, 0.72f, 520f);
                        springTo(view, DynamicAnimation.SCALE_Y, 1f, 0.72f, 520f);
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    /** 入场：从下方 10dp 淡入；delayMs 用于多元素错峰。 */
    public static void rise(View v, int delayMs) {
        if (v == null) return;
        Context c = v.getContext();
        if (reducedMotion(c)) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dp(c, 10));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(220)
                .setInterpolator(easeOut()).start();
    }

    /** 关闭弹层：先下滑淡出，再真正 dismiss。 */
    public static void dismiss(final Dialog dlg) {
        if (dlg == null || !dlg.isShowing()) return;
        final View box = SHEETS.remove(dlg);
        if (box == null || reducedMotion(box.getContext())) {
            try { dlg.dismiss(); } catch (Throwable ignored) { }
            return;
        }
        box.animate().cancel();
        box.animate().alpha(0f).translationY(dp(box.getContext(), 28))
                .setDuration(220)
                .setInterpolator(easeOut()).start();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) { }
            }
        }, 220);
    }

    /** 底部弹层外壳：拖柄 + 内容，返回已显示的 Dialog。 */
    public static Dialog sheet(Activity a, View content, float heightFrac) {
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(a, 20);
        box.setPadding(pad, dp(a, 6), pad, dp(a, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Tokens.SURFACE);
        float r = dp(a, Tokens.R_SHEET);
        bg.setCornerRadii(new float[]{ r, r, r, r, 0, 0, 0, 0 });
        bg.setStroke(hair(a), Tokens.CARD_STROKE);
        box.setBackground(bg);

        // 拖拽区：整条 26dp 高都能抓着往下拉，不只那根 4dp 的横杠
        FrameLayout dragZone = new FrameLayout(a);
        dragZone.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 26)));
        View grip = new View(a);
        grip.setBackground(round(Tokens.withAlpha(Tokens.TEXT, 0x45), dp(a, 100)));
        dragZone.addView(grip, new FrameLayout.LayoutParams(dp(a, 40), dp(a, 4), Gravity.CENTER));
        box.addView(dragZone);

        box.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean anim = !reducedMotion(a);
        // 先摆好起点再 show，否则会先闪一帧完整弹层再回落
        if (anim) {
            box.setAlpha(0f);
            box.setTranslationY(dp(a, 36));
        }
        Window w = dlg.getWindow();
        if (w != null) {
            // 关掉系统默认的弹窗窗口动画，只留我们自己这层上滑
            w.setWindowAnimations(0);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            try { w.setDimAmount(0.62f); } catch (Throwable ignored) { }
        }
        bind(dlg, box);
        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        if (w != null) {
            if (heightFrac > 0f) {
                int sh = a.getResources().getDisplayMetrics().heightPixels;
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (sh * heightFrac));
            } else {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        }
        if (anim) {
            box.post(new Runnable() {
                @Override public void run() {
                    box.animate().alpha(1f).translationY(0f)
                            .setDuration(Tokens.DUR_SHEET)
                            .setInterpolator(easeOut()).start();
                }
            });
        }
        dragDismiss(dlg, box, dragZone);
        haptic(a);
        return dlg;
    }

    /** 轻触感反馈（跟随系统「触感反馈」开关）。 */
    public static void haptic(Activity a) {
        if (a == null) return;
        try {
            a.getWindow().getDecorView().performHapticFeedback(
                    android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) { }
    }

    /**
     * 弹层下滑关闭（参数来自 Stringers multi-detent-spring-sheet 实测）：
     *   · 速度投影选档：projected = pos + v·0.145
     *   · 回弹/收起用闭式弹簧 ω17 / ζ0.78（快速甩动 ζ0.66）
     *   · 往上拖越界走橡皮筋 k = 1/(1 + |excess|/12)
     * 收掉阈值：投影位置超过自身高度 35%。
     */
    public static void dragDismiss(final Dialog dlg, final View box, final View handle) {
        if (dlg == null || box == null || handle == null) return;
        final android.view.VelocityTracker[] vtHolder = new android.view.VelocityTracker[1];
        handle.setOnTouchListener(new View.OnTouchListener() {
            float startY, startT;
            boolean drag;

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startY = e.getRawY();
                        startT = box.getTranslationY();
                        drag = true;
                        box.animate().cancel();
                        if (vtHolder[0] == null) {
                            vtHolder[0] = android.view.VelocityTracker.obtain();
                        } else {
                            vtHolder[0].clear();
                        }
                        vtHolder[0].addMovement(e);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (!drag) return false;
                        if (vtHolder[0] != null) vtHolder[0].addMovement(e);
                        float raw = startT + (e.getRawY() - startY);
                        float t;
                        if (raw < 0) {
                            // 向上越界：橡皮筋阻力
                            float k = 1f / (1f + Math.abs(raw) / dp(box.getContext(), 12));
                            t = raw * k;
                        } else {
                            t = raw;
                        }
                        float h = Math.max(1f, box.getHeight());
                        box.setTranslationY(t);
                        box.setAlpha(Math.max(0.35f, 1f - Math.max(0f, t) / h));
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (!drag) return false;
                        drag = false;
                        float vy = 0f;
                        if (vtHolder[0] != null) {
                            vtHolder[0].addMovement(e);
                            vtHolder[0].computeCurrentVelocity(1000);
                            vy = vtHolder[0].getYVelocity();
                            vtHolder[0].recycle();
                            vtHolder[0] = null;
                        }
                        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) vy = 0f;
                        // 速度钳位：|v| ≤ 1850 dp/s
                        float cap = dp(box.getContext(), 1850);
                        vy = Math.max(-cap, Math.min(cap, vy));

                        final float pos = box.getTranslationY();
                        final float h = Math.max(1f, box.getHeight());
                        float projected = pos + vy * 0.145f;
                        final boolean dismissNow = e.getActionMasked() == MotionEvent.ACTION_UP
                                && projected > h * 0.35f;
                        final Context ctx = box.getContext();

                        final Spring sp = new Spring(pos);
                        double target = dismissNow ? h * 1.05 : 0.0;
                        double zeta = Math.abs(vy) > dp(ctx, 580) ? 0.66 : 0.78;
                        sp.aim(target, 0, 17, zeta, vy);
                        runSpring(sp, 520, new SpringStep() {
                            @Override public void onStep(Spring s) {
                                box.setTranslationY((float) s.x);
                                float hh = Math.max(1f, box.getHeight());
                                box.setAlpha(dismissNow
                                        ? Math.max(0f, 1f - (float) s.x / hh)
                                        : Math.max(0.35f, 1f - Math.max(0f, (float) s.x) / hh));
                            }
                        }, new Runnable() {
                            @Override public void run() {
                                if (dismissNow) {
                                    SHEETS.remove(dlg);
                                    try { if (dlg.isShowing()) dlg.dismiss(); }
                                    catch (Throwable ignored) { }
                                } else {
                                    box.setTranslationY(0f);
                                    box.setAlpha(1f);
                                }
                            }
                        });
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });
    }

    /** 每帧把弹簧位置推给视图。 */
    public interface SpringStep {
        void onStep(Spring s);
    }

    /** 用线性时钟采样闭式弹簧；durationMs 取到 6.5/a 秒附近，弹簧自然落位。 */
    public static android.animation.ValueAnimator runSpring(final Spring sp, final long durationMs,
                                                            final SpringStep step, final Runnable end) {
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(durationMs);
        va.setInterpolator(null);
        va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                double t = a.getAnimatedFraction() * (durationMs / 1000.0);
                sp.sample(t);
                step.onStep(sp);
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (end != null) end.run();
            }
        });
        va.start();
        return va;
    }

    private static TextView sheetTitle(Activity a, String title) {
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Tokens.TEXT);
        t.setTextSize(Tokens.T_H2);
        t.setTypeface(Tokens.medium());
        t.setPadding(dp(a, 2), 0, 0, dp(a, 14));
        return t;
    }

    /** 单选弹层：标题 + 选项列表；选中项是强调色描边胶囊 + 对勾。 */
    public static Dialog options(Activity a, String title, final String[] labels,
                                 int selected, final OnPick cb) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(sheetTitle(a, title));

        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(a, 52));
            row.setPadding(dp(a, 14), 0, dp(a, 14), 0);
            if (on) {
                row.setBackground(rippleWrap(roundStroke(
                        Tokens.withAlpha(Tokens.ACCENT, 0x1c), dp(a, 14), hair(a) + 1,
                        Tokens.withAlpha(Tokens.ACCENT, 0x66)),
                        dp(a, 14), Tokens.withAlpha(Tokens.ACCENT, 0x30)));
            } else {
                row.setBackground(ripple(dp(a, 14), Tokens.withAlpha(Tokens.TEXT, 0x12)));
            }
            press(row, 0.985f);

            TextView tv = new TextView(a);
            tv.setText(labels[i]);
            tv.setTextSize(15);
            tv.setTextColor(on ? Tokens.ACCENT : Tokens.TEXT);
            tv.setTypeface(on ? Tokens.medium() : Typeface.DEFAULT);
            row.addView(tv, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Icons.IconView ck = new Icons.IconView(a, Icons.CHECK,
                    on ? Tokens.ACCENT : Tokens.FAINT);
            ck.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            row.addView(ck, new LinearLayout.LayoutParams(dp(a, 18), dp(a, 18)));

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismiss(holder[0]);
                    if (cb != null) cb.onPick(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(a, 8);
            col.addView(row, lp);
        }
        holder[0] = sheet(a, col, 0f);
        return holder[0];
    }

    /** 确认弹层：标题 + 说明 + 取消 / 主操作。 */
    public static Dialog confirm(Activity a, String title, String msg, String action, final Runnable onOk) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(sheetTitle(a, title));

        if (msg != null && msg.length() > 0) {
            TextView m = new TextView(a);
            m.setText(msg);
            m.setTextColor(Tokens.DIM);
            m.setTextSize(13);
            m.setLineSpacing(dp(a, 4), 1f);
            m.setPadding(dp(a, 2), 0, dp(a, 2), dp(a, 18));
            col.addView(m);
        }

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(a, 4), 0, 0);

        TextView cancel = pill(a, "取消", false);
        TextView ok = pill(a, action, true);

        final Dialog[] holder = new Dialog[1];
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismiss(holder[0]); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismiss(holder[0]);
                if (onOk != null) onOk.run();
            }
        });
        bar.addView(cancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(spacer(a, 10));
        bar.addView(ok, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(bar);
        holder[0] = sheet(a, col, 0f);
        return holder[0];
    }

    /** 信息弹层：标题 + 正文 + 知道了。 */
    public static Dialog message(Activity a, String title, String msg) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(sheetTitle(a, title));

        TextView m = new TextView(a);
        m.setText(msg);
        m.setTextColor(Tokens.DIM);
        m.setTextSize(13.5f);
        m.setLineSpacing(dp(a, 5), 1f);
        m.setPadding(dp(a, 2), 0, dp(a, 2), dp(a, 18));
        col.addView(m);

        TextView ok = pill(a, "知道了", true);
        final Dialog[] holder = new Dialog[1];
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismiss(holder[0]); }
        });
        col.addView(ok, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder[0] = sheet(a, col, 0f);
        return holder[0];
    }

    /** 胶囊按钮：primary = 强调色实底 + 深色字；否则浅底 + 描边。最小高度 46dp。 */
    public static TextView pill(Activity a, String text, boolean primary) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? Tokens.ON_ACCENT : Tokens.TEXT);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(a, 46));
        b.setPadding(dp(a, 16), dp(a, 11), dp(a, 16), dp(a, 11));
        float r = dp(a, 100);
        if (primary) {
            b.setBackground(rippleWrap(round(Tokens.ACCENT, r), r,
                    Tokens.withAlpha(Tokens.ON_ACCENT, 0x40)));
        } else {
            b.setBackground(rippleWrap(roundStroke(Tokens.PILL_BG, r, hair(a), Tokens.PILL_STROKE),
                    r, Tokens.withAlpha(Tokens.TEXT, 0x18)));
        }
        press(b, 0.96f);
        return b;
    }

    private static View spacer(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, dp), 1));
        return v;
    }
}
