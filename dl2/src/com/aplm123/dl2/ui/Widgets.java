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
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.WeakHashMap;

/**
 * 通用小件：圆角 / 水波纹 / 底部弹层 / 按压反馈 / 入场动效。
 * 弹层统一从底部滑入（220ms decelerate），背景 Tokens.SURFACE、顶部圆角 24。
 */
public final class Widgets {

    private Widgets() { }

    /** 弹层 → 内容根，供关闭时播退场动画。 */
    private static final WeakHashMap<Dialog, View> SHEETS = new WeakHashMap<>();

    /** 把弹层内容登记进来，Widgets.dismiss 时才有东西可播退场。 */
    public static void bind(Dialog d, View box) {
        if (d != null && box != null) SHEETS.put(d, box);
    }

    public interface OnPick { void onPick(int which); }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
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
                        view.animate().cancel();
                        view.animate().scaleX(scale).scaleY(scale)
                                .setDuration(90)
                                .setInterpolator(new DecelerateInterpolator()).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(190)
                                .setInterpolator(new OvershootInterpolator(1.8f)).start();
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
                .setDuration(190)
                .setInterpolator(new DecelerateInterpolator(1.4f)).start();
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
                .setDuration(150)
                .setInterpolator(new DecelerateInterpolator()).start();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) { }
            }
        }, 150);
    }

    /** 底部弹层外壳：拖柄 + 内容，返回已显示的 Dialog。 */
    public static Dialog sheet(Activity a, View content, float heightFrac) {
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(a, 20);
        box.setPadding(pad, dp(a, 10), pad, dp(a, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Tokens.SURFACE);
        bg.setCornerRadii(new float[]{
                dp(a, Tokens.R_SHEET), dp(a, Tokens.R_SHEET),
                dp(a, Tokens.R_SHEET), dp(a, Tokens.R_SHEET), 0, 0, 0, 0 });
        box.setBackground(bg);

        View grip = new View(a);
        grip.setBackground(round(Tokens.withAlpha(Tokens.TEXT, 0x33), dp(a, 100)));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(a, 36), dp(a, 4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.bottomMargin = dp(a, 14);
        box.addView(grip, glp);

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
                            .setInterpolator(new DecelerateInterpolator(1.5f)).start();
                }
            });
        }
        return dlg;
    }

    private static TextView sheetTitle(Activity a, String title) {
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Tokens.TEXT);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(a, 4), 0, 0, dp(a, 12));
        return t;
    }

    /** 单选弹层：标题 + 选项列表，选中项用强调色 + 圆点。 */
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
            row.setPadding(dp(a, 12), 0, dp(a, 12), 0);
            row.setBackground(ripple(dp(a, Tokens.R_CTRL), Tokens.withAlpha(Tokens.TEXT, 0x18)));
            press(row, 0.985f);

            TextView tv = new TextView(a);
            tv.setText(labels[i]);
            tv.setTextSize(15);
            tv.setTextColor(on ? Tokens.ACCENT : Tokens.TEXT);
            tv.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.addView(tv, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            View dot = new View(a);
            dot.setBackground(round(Tokens.ACCENT, dp(a, 100)));
            dot.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            row.addView(dot, new LinearLayout.LayoutParams(dp(a, 8), dp(a, 8)));

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismiss(holder[0]);
                    if (cb != null) cb.onPick(idx);
                }
            });
            col.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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
            m.setPadding(dp(a, 4), 0, dp(a, 4), dp(a, 16));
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
        m.setPadding(dp(a, 4), 0, dp(a, 4), dp(a, 18));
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

    /** 胶囊按钮：primary = 强调色实底，否则 tonal。最小高度 48dp。 */
    public static TextView pill(Activity a, String text, boolean primary) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? Tokens.ON_ACCENT : Tokens.ACCENT);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(a, 48));
        b.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 12));
        b.setBackground(rippleOn(primary ? Tokens.ACCENT : Tokens.withAlpha(Tokens.ACCENT, 0x1f),
                dp(a, 24), Tokens.withAlpha(Tokens.ON_ACCENT, primary ? 0x40 : 0x20)));
        press(b, 0.96f);
        return b;
    }

    private static View spacer(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, dp), 1));
        return v;
    }
}
