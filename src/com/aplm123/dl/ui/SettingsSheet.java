package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.WatermarkSwap;

/**
 * 模块设置 —— 画在 TikTok 进程里的**底部弹层**。
 *
 * 形态对齐宿主自己的面板：从底部滑入、顶部圆角、拖拽把手、右上 ✕、
 * 分组标题 + 左标题右真开关的行、动作是整行文字带箭头。
 * 上一版是居中卡片 + 文字胶囊，用户反馈"太抽象"，这版按原生弹层重做。
 *
 * 不跳独立 APP：宿主侧开关只有跑在宿主进程里才即时生效。
 */
public final class SettingsSheet {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Dialog CURRENT;

    private SettingsSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx);
                } catch (Throwable t) {
                    Diag.error("settingsSheet", t);
                    DiagUi.toast(ctx, "设置打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act) {
        final float d = act.getResources().getDisplayMetrics().density;
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        final int cBg     = dark ? 0xff1c1c21 : 0xffffffff;
        final int cTitle  = dark ? 0xfff4f4f6 : 0xff12121a;
        final int cSub    = dark ? 0xff9a9aa2 : 0xff8a8b91;
        final int cDiv    = dark ? 0x1affffff : 0x11000000;
        final int cGroup  = dark ? 0xff7f7f88 : 0xff9b9ba3;
        final int cRed    = 0xfffe2c55;
        final int cTrackOff = dark ? 0xff3a3a42 : 0xffdcdde2;

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, (int) (6 * d), 0, (int) (10 * d));

        // ---- 把手 ----
        View handle = new View(act);
        handle.setBackground(round(cDiv, 2 * d));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                (int) (36 * d), (int) (4 * d));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = (int) (8 * d);
        hp.bottomMargin = (int) (8 * d);
        body.addView(handle, hp);

        // ---- 标题行 ----
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding((int) (20 * d), (int) (4 * d), (int) (14 * d), (int) (10 * d));
        TextView title = text(act, "模块设置", 20, cTitle, true);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = text(act, "✕", 19, cSub, false);
        close.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        head.addView(close);
        body.addView(head);

        body.addView(divider(act, cDiv));

        // ---- 下载 ----
        body.addView(group(act, "下载", cGroup, d));
        body.addView(switchRow(act, "无水印覆写",
                "存到相册时把内容换成无水印那份", Settings.overwrite(act),
                cTitle, cSub, cRed, cTrackOff, dark, d, new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleOverwrite(act);
                        DiagUi.toast(act, on ? "无水印覆写已开启" : "已关闭，存下来的就是原生那份");
                    }
                }));
        body.addView(switchRow(act, "省流画质",
                "开=低码率地址，关=高清地址", Settings.preferSmall(act),
                cTitle, cSub, cRed, cTrackOff, dark, d, new Runnable() {
                    @Override public void run() { Settings.togglePreferSmall(act); }
                }));

        body.addView(divider(act, cDiv));

        // ---- 界面 ----
        body.addView(group(act, "界面", cGroup, d));
        body.addView(switchRow(act, "诊断悬浮球",
                "切换界面后自动挂上", Settings.diagBall(act),
                cTitle, cSub, cRed, cTrackOff, dark, d, new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleDiagBall(act);
                        DiagUi.toast(act, on ? "悬浮球已开（下次回到界面生效）" : "悬浮球已关");
                    }
                }));

        body.addView(divider(act, cDiv));

        // ---- 调试 ----
        body.addView(group(act, "调试", cGroup, d));
        body.addView(switchRow(act, "覆写调试明细",
                "记录候选大小与哈希距离，默认关", Settings.swapDebug(act),
                cTitle, cSub, cRed, cTrackOff, dark, d, new Runnable() {
                    @Override public void run() { Settings.toggleSwapDebug(act); }
                }));
        body.addView(statusRow(act, "覆写状态", WatermarkSwap.swOnText(), cTitle, cSub, d));
        body.addView(statusRow(act, "原生下载按钮", Diag.nativeDownload, cTitle, cSub, d));
        body.addView(statusRow(act, "地址表来源", WatermarkSwap.candSrcText(), cTitle, cSub, d));
        body.addView(statusRow(act, "最近覆写", WatermarkSwap.lastOkText(), cTitle, cSub, d));
        body.addView(statusRow(act, "最近跳过", WatermarkSwap.lastSkipText(), cTitle, cSub, d));

        body.addView(divider(act, cDiv));

        // ---- 动作 ----
        body.addView(group(act, "操作", cGroup, d));
        body.addView(actionRow(act, "完整诊断报告", cTitle, d, new Runnable() {
            @Override public void run() { close(); DiagUi.showReport(act); }
        }));
        body.addView(actionRow(act, "复制诊断报告", cTitle, d, new Runnable() {
            @Override public void run() { DiagUi.copyReport(act); }
        }));
        body.addView(actionRow(act, "打开独立 APP", cSub, d, new Runnable() {
            @Override public void run() { Actions.openApp(act); }
        }));

        ScrollView scroll = new ScrollView(act);
        scroll.setBackgroundColor(cBg);
        scroll.addView(body);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.42f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            android.view.animation.Animation a =
                    android.view.animation.AnimationUtils.loadAnimation(act,
                            android.R.anim.slide_in_left);
            scroll.startAnimation(a);
        }
        CURRENT = dlg;
        dlg.show();
    }

    private static void close() {
        try { if (CURRENT != null && CURRENT.isShowing()) CURRENT.dismiss(); }
        catch (Throwable ignored) { }
        CURRENT = null;
    }

    /** 分组小标题。 */
    private static View group(Context ctx, String s, int color, float d) {
        TextView t = text(ctx, s, 13, color, true);
        t.setPadding((int) (20 * d), (int) (14 * d), (int) (20 * d), (int) (4 * d));
        return t;
    }

    /** 一行开关：左标题+说明，右真开关；整行可点。 */
    private static View switchRow(final Activity act, String label, String sub, boolean on,
                                  final int cTitle, final int cSub, final int cRed,
                                  final int cTrackOff, final boolean dark, final float d,
                                  final Runnable toggle) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (20 * d), (int) (13 * d), (int) (20 * d), (int) (13 * d));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(act, label, 16, cTitle, false));
        if (sub != null && sub.length() > 0) col.addView(text(act, sub, 12, cSub, false));
        row.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch sw = new Switch(act);
        sw.setChecked(on);
        sw.setClickable(false);
        sw.setFocusable(false);
        tint(sw, on, cRed, cTrackOff, dark);
        row.addView(sw);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggle.run();
                boolean now = !sw.isChecked();
                sw.setChecked(now);
                tint(sw, now, cRed, cTrackOff, dark);
            }
        });
        return row;
    }

    private static void tint(Switch sw, boolean on, int cRed, int cTrackOff, boolean dark) {
        int thumb = on ? 0xffffffff : (dark ? 0xffb9bac2 : 0xffffffff);
        int track = on ? cRed : cTrackOff;
        sw.setThumbTintList(ColorStateList.valueOf(thumb));
        sw.setTrackTintList(ColorStateList.valueOf(track));
    }

    /** 只读状态行。 */
    private static View statusRow(Context ctx, String k, String v, int cTitle, int cSub, float d) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding((int) (20 * d), (int) (9 * d), (int) (20 * d), (int) (9 * d));
        row.addView(text(ctx, k, 14, cTitle, false), new LinearLayout.LayoutParams(
                (int) (104 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView val = text(ctx, v == null || v.length() == 0 ? "-" : v, 13, cSub, false);
        row.addView(val, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 动作行：整行文字 + 右箭头。 */
    private static View actionRow(Context ctx, String label, final int color, float d,
                                  final Runnable action) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (20 * d), (int) (15 * d), (int) (20 * d), (int) (15 * d));
        row.addView(text(ctx, label, 16, color, false), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(text(ctx, "›", 20, color, false));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { action.run(); } catch (Throwable ignored) { }
            }
        });
        return row;
    }

    private static TextView text(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static View divider(Context ctx, int color) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (1 * d));
        lp.leftMargin = (int) (20 * d);
        lp.rightMargin = (int) (20 * d);
        v.setLayoutParams(lp);
        return v;
    }

    private static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }
}
