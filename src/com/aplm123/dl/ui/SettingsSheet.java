package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.PermCheck;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.WatermarkSwap;

/**
 * 模块设置 —— 宿主内的整页底部弹层（v1.65 重做）。
 *
 * 设计对齐 TikTok 原生面板：底部滑入、顶部圆角 28、拖拽把手、右上 ✕、
 * 分组标题 + 卡片行（图标圆底 + 标题 + 副标题 + 真开关 / 箭头），
 * 层次用 hairline 而不是阴影。全部走 Theme 令牌，与独立 APP 同源。
 *
 * 为什么不跳独立 APP：宿主侧开关只有跑在宿主进程里才即时生效。
 */
public final class SettingsSheet {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Dialog CURRENT;

    private SettingsSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try { build((Activity) ctx); }
                catch (Throwable t) {
                    Diag.error("settingsSheet", t);
                    DiagUi.toast(ctx, "设置打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act) {
        final Theme t = Theme.of(act);
        final Context c = act;
        final int pad = Theme.dp(c, Theme.G_20);

        LinearLayout sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(t.surface);
        float rr = Theme.dp(c, Theme.R_SHEET);
        bg.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
        sheet.setBackground(bg);

        // ---- 把手 ----
        View handle = new View(c);
        handle.setBackgroundColor(t.hair);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                Theme.dp(c, 36), Math.max(2, Theme.dp(c, 3.5f)));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = Theme.dp(c, 8);
        hp.bottomMargin = Theme.dp(c, 6);
        sheet.addView(handle, hp);

        // ---- 标题行 ----
        LinearLayout head = row(c, 0, pad);
        head.addView(icon(c, t, "settings", Theme.ACCENT));
        TextView title = Theme.text(c, "模块设置", Theme.T_TITLE, t.text, true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(title, tl);
        head.addView(iconButton(c, t, "close", new Runnable() {
            @Override public void run() { close(); }
        }));
        sheet.addView(head);

        final LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);

        // ---- 下载 ----
        cardTitle(c, t, body, "下载");
        LinearLayout dl = card(c, t, pad);
        dl.addView(switchRow(c, t, "shield", "无水印覆写",
                "把宿主写进相册的文件换成无水印那份", Settings.overwrite(act),
                new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleOverwrite(act);
                        DiagUi.toast(act, on ? "无水印覆写已开启" : "已关闭，存下来就是原生那份");
                    }
                }));
        hairline(c, t, dl);
        dl.addView(switchRow(c, t, "video", "省流画质",
                "开=低码率地址，关=高清地址", Settings.preferSmall(act),
                new Runnable() {
                    @Override public void run() { Settings.togglePreferSmall(act); }
                }));
        body.addView(dl);

        // ---- 界面 ----
        cardTitle(c, t, body, "界面");
        LinearLayout ui = card(c, t, pad);
        ui.addView(switchRow(c, t, "bell", "诊断悬浮球",
                "切换界面后自动挂上", Settings.diagBall(act),
                new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleDiagBall(act);
                        DiagUi.toast(act, on ? "悬浮球已开（下次回到界面生效）" : "悬浮球已关");
                    }
                }));
        body.addView(ui);

        // ---- 诊断 ----
        cardTitle(c, t, body, "诊断");
        LinearLayout dg = card(c, t, pad);
        dg.addView(switchRow(c, t, "stethoscope", "诊断报告",
                "球单击出报告；保存后自动写一份", Settings.diagReport(act),
                new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.toggleDiagReport(act);
                        DiagUi.toast(act, on ? "诊断报告已开" : "诊断报告已关（只留日志文件）");
                    }
                }));
        hairline(c, t, dg);
        dg.addView(actionRow(c, t, "info", "完整诊断报告", new Runnable() {
            @Override public void run() { close(); DiagUi.showReport(act); }
        }));
        hairline(c, t, dg);
        dg.addView(actionRow(c, t, "list", "复制诊断报告", new Runnable() {
            @Override public void run() { DiagUi.copyReport(act); }
        }));
        hairline(c, t, dg);
        dg.addView(switchRow(c, t, "search", "覆写调试明细",
                "记录候选大小与哈希距离", Settings.swapDebug(act),
                new Runnable() {
                    @Override public void run() { Settings.toggleSwapDebug(act); }
                }));
        body.addView(dg);

        // ---- 检测 ----
        cardTitle(c, t, body, "检测");
        LinearLayout det = card(c, t, pad);
        final TextView permSub = Theme.text(c, "点此扫描当前作品的下载权限字段",
                Theme.T_MICRO, t.text3, false);
        final LinearLayout result = new LinearLayout(c);
        result.setOrientation(LinearLayout.VERTICAL);
        det.addView(actionRowWith(c, t, "shield", "视频下载权限检测", permSub, new Runnable() {
            @Override public void run() {
                permSub.setText("扫描中…");
                result.removeAllViews();
                PermCheck.runAsync(AwemeHook.current(), new Runnable() {
                    @Override public void run() {
                        permSub.setText(PermCheck.stamp);
                        java.util.List<String> cand = PermCheck.candidates();
                        if (!cand.isEmpty()) {
                            result.addView(Theme.text(c, "建议翻的字段",
                                    Theme.T_CAP, Theme.ACCENT, true));
                            for (String s : cand) result.addView(mono(c, t, s));
                        }
                        java.util.Map<String, String> rows = PermCheck.rows();
                        result.addView(Theme.text(c, "全部字段", Theme.T_CAP, t.text3, true));
                        int i = 0;
                        for (java.util.Map.Entry<String, String> e : rows.entrySet()) {
                            if (i++ >= 40) { result.addView(mono(c, t, "…")); break; }
                            result.addView(mono(c, t, e.getKey() + " = " + e.getValue()));
                        }
                        if (rows.isEmpty()) result.addView(mono(c, t, "（没找到相关字段）"));
                    }
                });
            }
        }));
        det.addView(result);
        hairline(c, t, det);
        det.addView(infoRow(c, t, "覆写状态", WatermarkSwap.swOnText()));
        det.addView(infoRow(c, t, "原生下载按钮", Diag.nativeDownload));
        det.addView(infoRow(c, t, "地址表来源", WatermarkSwap.candSrcText()));
        det.addView(infoRow(c, t, "最近覆写", WatermarkSwap.lastOkText()));
        body.addView(det);

        // ---- 关于 ----
        cardTitle(c, t, body, "关于");
        LinearLayout ab = card(c, t, pad);
        ab.addView(actionRow(c, t, "settings", "打开独立 APP", new Runnable() {
            @Override public void run() { Actions.openApp(act); }
        }));
        body.addView(ab);

        body.addView(Theme.text(c, "开关即时生效，不用重启 TikTok。",
                Theme.T_MICRO, t.text3, false));
        ((TextView) body.getChildAt(body.getChildCount() - 1)).setPadding(pad, Theme.dp(c, 10), pad, Theme.dp(c, 10));

        ScrollView scroll = new ScrollView(c);
        scroll.setSmoothScrollingEnabled(true);
        scroll.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sheet.addView(scroll, slp);

        Dialog dlg = new Dialog(c);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (act.getResources().getDisplayMetrics().heightPixels * 0.92f));
        }
        CURRENT = dlg;
        dlg.show();
    }

    private static void close() {
        try { if (CURRENT != null && CURRENT.isShowing()) CURRENT.dismiss(); }
        catch (Throwable ignored) { }
        CURRENT = null;
    }

    // ---------- 组件 ----------

    private static LinearLayout row(Context c, int minHdp, int hpad) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int v = Theme.dp(c, minHdp > 0 ? minHdp : Theme.ROW_H);
        l.setMinimumHeight(v);
        l.setPadding(hpad, Theme.dp(c, 10), hpad, Theme.dp(c, 10));
        return l;
    }

    private static void cardTitle(Context c, Theme t, LinearLayout parent, String s) {
        TextView tv = Theme.text(c, s, Theme.T_CAP, t.text3, true);
        int p = Theme.dp(c, Theme.G_20);
        tv.setPadding(p, Theme.dp(c, 18), p, Theme.dp(c, 6));
        parent.addView(tv);
    }

    private static LinearLayout card(Context c, Theme t, int pad) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(Theme.card(t, c, Theme.R_CARD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = pad;
        lp.rightMargin = pad;
        l.setLayoutParams(lp);
        l.setClipChildren(false);
        return l;
    }

    private static void hairline(Context c, Theme t, LinearLayout card) {
        View v = new View(c);
        v.setBackgroundColor(t.hair);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(c, 0.7f)));
        lp.leftMargin = Theme.dp(c, Theme.G_20);
        v.setLayoutParams(lp);
        card.addView(v);
    }

    private static ImageView icon(Context c, Theme t, String kind, int color) {
        int size = Theme.dp(c, 36);
        View disc = new View(c);
        disc.setBackground(Theme.disc(t, c, color, t.dark ? 0.16f : 0.10f));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(size, size);
        dl.rightMargin = Theme.dp(c, Theme.G_12);
        // 用一个 FrameLayout 感的做法：图标直接画在 ImageView 上，底色用背景
        ImageView iv = new ImageView(c);
        iv.setLayoutParams(dl);
        iv.setBackground(disc.getBackground());
        Bitmap b = PanelKit.vectorIcon(kind, color, Theme.dp(c, Theme.ICON));
        if (b != null) iv.setImageBitmap(b);
        int p = Theme.dp(c, 8);
        iv.setPadding(p, p, p, p);
        return iv;
    }

    private static View iconButton(Context c, Theme t, String kind, final Runnable action) {
        ImageView iv = new ImageView(c);
        Bitmap b = PanelKit.vectorIcon(kind, t.text3, Theme.dp(c, 22));
        if (b != null) iv.setImageBitmap(b);
        int s = Theme.dp(c, 34);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        iv.setLayoutParams(lp);
        iv.setPadding(Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6));
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { action.run(); } catch (Throwable ignored) { }
            }
        });
        return iv;
    }

    private static View switchRow(Context c, final Theme t, String kind, String title, String sub,
                                  boolean on, final Runnable toggle) {
        LinearLayout l = row(c, (int) Theme.ROW_H_SWITCH, Theme.dp(c, Theme.G_20));
        l.addView(icon(c, t, kind, Theme.ACCENT));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Theme.text(c, title, Theme.T_BODY, t.text, false));
        if (sub != null && sub.length() > 0) col.addView(Theme.text(c, sub, Theme.T_MICRO, t.text3, false));
        l.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(c);
        sw.setChecked(on);
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setThumbTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
        sw.setTrackTintList(android.content.res.ColorStateList.valueOf(
                on ? Theme.ACCENT : (t.dark ? 0xff3a3a42 : 0xffdcdde2)));
        l.addView(sw);
        l.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggle.run();
                boolean now = !sw.isChecked();
                sw.setChecked(now);
                sw.setTrackTintList(android.content.res.ColorStateList.valueOf(
                        now ? Theme.ACCENT : (t.dark ? 0xff3a3a42 : 0xffdcdde2)));
            }
        });
        return l;
    }

    private static View actionRow(Context c, Theme t, String kind, String title, final Runnable action) {
        return actionRowWith(c, t, kind, title, null, action);
    }

    private static View actionRowWith(Context c, Theme t, String kind, String title, TextView sub,
                                      final Runnable action) {
        LinearLayout l = row(c, (int) Theme.ROW_H, Theme.dp(c, Theme.G_20));
        l.addView(icon(c, t, kind, t.text2));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Theme.text(c, title, Theme.T_BODY, t.text, false));
        if (sub != null) col.addView(sub);
        l.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        l.addView(icon(c, t, "chevron", t.text3));
        l.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { action.run(); } catch (Throwable ignored) { }
            }
        });
        return l;
    }

    private static View infoRow(Context c, Theme t, String k, String v) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setPadding(Theme.dp(c, Theme.G_20), Theme.dp(c, 7), Theme.dp(c, Theme.G_20), Theme.dp(c, 7));
        l.addView(Theme.text(c, k, Theme.T_CAP, t.text2, false),
                new LinearLayout.LayoutParams(Theme.dp(c, 96), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView val = Theme.text(c, v == null || v.length() == 0 ? "-" : v, Theme.T_MICRO, t.text3, false);
        l.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return l;
    }

    private static TextView mono(Context c, Theme t, String s) {
        TextView tv = Theme.text(c, s, Theme.T_MICRO, t.text2, false);
        tv.setTypeface(Typeface.MONOSPACE);
        int p = Theme.dp(c, Theme.G_20);
        tv.setPadding(p, Theme.dp(c, 2), p, Theme.dp(c, 2));
        return tv;
    }
}
