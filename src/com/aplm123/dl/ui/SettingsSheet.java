package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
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
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.WatermarkSwap;

/**
 * 模块设置 —— 画在 TikTok 进程里的居中卡片。
 *
 * 为什么不跳独立 APP：用户要求设置就在宿主里改，切出去再切回来很割裂；
 * 而且宿主侧的开关只有跑在宿主进程里才即时生效。
 * 样式沿用画质诊断那张卡（深浅自适应、原生字号、圆角 20dp），
 * 窗口是独立 Dialog，天然盖在分享面板之上（v1.41 的窗口层级教训）。
 */
public final class SettingsSheet {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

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
        float d = act.getResources().getDisplayMetrics().density;
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        int cBg    = dark ? 0xff1f1f24 : 0xffffffff;
        int cTitle = dark ? 0xffe8e8ec : 0xff161823;
        int cValue = dark ? 0xffb9bac2 : 0xff53545c;
        int cLabel = dark ? 0xff9a9aa2 : 0xff8a8b91;
        int cDiv   = dark ? 0x1fffffff : 0x14000000;
        int cOn    = 0xfffe2c55;      // TikTok 红
        int cOff   = dark ? 0xff4a4a52 : 0xffc9cad1;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        root.setPadding(pad, (int) (18 * d), pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cBg);
        bg.setCornerRadius(20 * d);
        root.setBackground(bg);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(act, "模块设置", 22, cTitle);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(title, tp);
        head.addView(pill(act, "关闭", cLabel, cDiv, new Runnable() {
            @Override public void run() { close(); }
        }));
        root.addView(head);

        // ---- 开关区 ----
        root.addView(switchRow(act, "无水印覆写",
                Settings.overwrite(act), dark, cTitle, cValue, cOn, cOff, new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleOverwrite(act);
                        DiagUi.toast(act, on ? "无水印覆写已开启" : "已关闭，存下来的就是原生带水印那份");
                    }
                }));

        root.addView(switchRow(act, "省流画质", Settings.preferSmall(act),
                dark, cTitle, cValue, cOn, cOff, new Runnable() {
                    @Override public void run() { Settings.togglePreferSmall(act); }
                }));

        root.addView(switchRow(act, "诊断悬浮球", Settings.diagBall(act),
                dark, cTitle, cValue, cOn, cOff, new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleDiagBall(act);
                        // 挂/摘由 Activity.onResume 里的 mountDiagBall 按开关处理，
                        // 这里只改状态并提示，避免自己拼 attach 的参数签名。
                        DiagUi.toast(act, on ? "悬浮球已开（下次回到界面生效）" : "悬浮球已关");
                    }
                }));

        root.addView(switchRow(act, "覆写调试明细", Settings.swapDebug(act),
                dark, cTitle, cValue, cOn, cOff, new Runnable() {
                    @Override public void run() { Settings.toggleSwapDebug(act); }
                }));

        root.addView(divider(act, cDiv));

        // ---- 只读状态：出问题时先看这里 ----
        root.addView(text(act, "当前状态", 15, cLabel));
        root.addView(info(act, "覆写", WatermarkSwap.swOnText(), cTitle, cValue));
        root.addView(info(act, "原生下载按钮", Diag.nativeDownload, cTitle, cValue));
        root.addView(info(act, "地址表来源", WatermarkSwap.candSrcText(), cTitle, cValue));
        root.addView(info(act, "最近覆写", WatermarkSwap.lastOkText(), cTitle, cValue));
        root.addView(info(act, "最近跳过", WatermarkSwap.lastSkipText(), cTitle, cValue));

        root.addView(divider(act, cDiv));

        // ---- 动作 ----
        LinearLayout pills = new LinearLayout(act);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.addView(pill(act, "完整诊断报告", cOn, dark ? 0x22fe2c55 : 0x11fe2c55,
                new Runnable() {
                    @Override public void run() { close(); DiagUi.showReport(act); }
                }));
        pills.addView(pill(act, "复制报告", cLabel, cDiv, new Runnable() {
            @Override public void run() { DiagUi.copyReport(act); }
        }));
        pills.addView(pill(act, "打开独立 APP", cLabel, cDiv, new Runnable() {
            @Override public void run() { Actions.openApp(act); }
        }));
        root.addView(pills);

        root.addView(text(act, "开关即时生效，不用重启 TikTok。"
                + "「独立 APP」只用来看功能状态与更新，下载操作都在宿主里。",
                12, cLabel));

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setLayout((int) (act.getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        CURRENT = dlg;
        dlg.show();
    }

    private static Dialog CURRENT;

    private static void close() {
        try { if (CURRENT != null && CURRENT.isShowing()) CURRENT.dismiss(); }
        catch (Throwable ignored) { }
        CURRENT = null;
    }

    /** 一行开关：标题 + 右侧圆角胶囊，点击整行切换。 */
    private static View switchRow(final Activity act, final String label, boolean on,
                                  boolean dark, int cTitle, int cValue, int cOn, int cOff,
                                  final Runnable toggle) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (11 * act.getResources().getDisplayMetrics().density),
                0, (int) (11 * act.getResources().getDisplayMetrics().density));
        TextView t = text(act, label, 16, cTitle);
        row.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView state = text(act, on ? "开" : "关", 15, on ? cOn : cValue);
        state.setGravity(Gravity.CENTER);
        paint(state, on ? cOn : cOff, dark);
        row.addView(state);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggle.run();
                boolean now = !("开".equals(state.getText().toString()));
                state.setText(now ? "开" : "关");
                state.setTextColor(now ? cOn : cValue);
                paint(state, now ? cOn : cOff, dark);
            }
        });
        return row;
    }

    private static void paint(TextView chip, int ring, boolean dark) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(dark ? 0x14ffffff : 0x0a000000);
        g.setCornerRadius(999);
        g.setStroke(2, ring);
        chip.setBackground(g);
        int pad = (int) (10 * chip.getResources().getDisplayMetrics().density);
        chip.setPadding(pad * 2, pad / 2, pad * 2, pad / 2);
    }

    private static View info(Context ctx, String k, String v, int cTitle, int cValue) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView a = text(ctx, k, 14, cTitle);
        a.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(a, new LinearLayout.LayoutParams((int) (88 * ctx.getResources()
                .getDisplayMetrics().density), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView b = text(ctx, v == null || v.length() == 0 ? "-" : v, 13, cValue);
        row.addView(b, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setPadding(0, (int) (5 * ctx.getResources().getDisplayMetrics().density),
                0, (int) (5 * ctx.getResources().getDisplayMetrics().density));
        return row;
    }

    private static TextView pill(Context ctx, String label, final int color,
                                 int bg, final Runnable action) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextSize(14);
        btn.setTextColor(color);
        btn.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(999);
        btn.setBackground(g);
        int p = (int) (12 * ctx.getResources().getDisplayMetrics().density);
        btn.setPadding(p * 2, p, p * 2, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = p;
        btn.setLayoutParams(lp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { action.run(); } catch (Throwable ignored) { }
            }
        });
        return btn;
    }

    private static TextView text(Context ctx, String s, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static View divider(Context ctx, int color) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (1 * d));
        lp.topMargin = (int) (10 * d);
        lp.bottomMargin = (int) (10 * d);
        v.setLayoutParams(lp);
        return v;
    }
}
