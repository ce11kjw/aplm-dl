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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.aplm123.dl.util.Progress;

import de.robv.android.xposed.XposedBridge;

/**
 * 下载卡片。对照 Dyyds 的「文件下载」弹窗：
 *   标题栏：文件下载  [状态徽章]  [—] [×]
 *   保存文件：文件名 / 完整路径
 *   下载进度  ……  大号百分比
 *   进度条
 *   已下载 X / Y
 *   速度 X/s · 剩余 X
 *   [取消下载]
 *
 * 用 Dialog 而不是 addView 到 DecorView：Dialog 自带窗口层级与外部点击处理，
 * 最小化只需 hide()，也避开了分享面板那类"往宿主容器塞 View"的落点问题
 * （那个坑已经连错两版）。
 *
 * 刷新用 Handler 每 200ms 轮询 Progress 单例，而不是让下载线程回调 UI：
 * 下载线程不该知道有没有 UI 在看，卡片关掉后也不该继续被回调。
 */
public final class DownloadPanel {
    private static final String TAG = "aplm-dl/panel";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 同时只允许一个卡片。再次下载复用它。 */
    private static Dialog current;
    private static Runnable ticker;

    private DownloadPanel() {}

    /** 下载开始时调。已在显示就只刷新内容。 */
    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    if (current != null && current.isShowing()) return;
                    build((Activity) ctx);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": show failed " + t);
                }
            }
        });
    }

    private static void build(Activity act) {
        float d = act.getResources().getDisplayMetrics().density;
        // v1.16 统一调色板：下载卡此前是写死浅色，TikTok 深色界面里突兀
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        int[] pl = PanelKit.palette(dark);

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(false);

        LinearLayout root = new LinearLayout(act);
        root.setTag(PanelKit.OWN_TAG);   // v1.26：自有弹窗标记（不走 floatDialog，手动打）
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * d);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xf71f1f24 : 0xf7ffffff);
        bg.setCornerRadius(20 * d);
        root.setBackground(bg);

        // ---- 标题栏 ----
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(act);
        title.setText("文件下载");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(pl[1]);
        bar.addView(title);

        final TextView badge = new TextView(act);
        badge.setTextSize(12);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(0xfffe2c55);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        badgeLp.leftMargin = (int) (12 * d);
        badge.setGravity(Gravity.CENTER);
        bar.addView(badge, badgeLp);

        TextView mini = iconButton(act, "—");
        mini.setOnClickListener(new View.OnClickListener() {
            // 最小化：卡片藏起来，下载继续，悬浮球的进度环还在转
            @Override public void onClick(View v) { dlg.hide(); }
        });
        bar.addView(mini);

        TextView close = iconButton(act, "×");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismiss(); }
        });
        bar.addView(close);

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- 保存文件 ----
        LinearLayout fileBox = new LinearLayout(act);
        fileBox.setOrientation(LinearLayout.VERTICAL);
        int fp = (int) (14 * d);
        fileBox.setPadding(fp, fp, fp, fp);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setColor(dark ? 0x1fffffff : 0x0d000000);
        fbg.setCornerRadius(14 * d);
        fileBox.setBackground(fbg);

        fileBox.addView(label(act, "保存文件", 12, pl[3]));
        final TextView fname = label(act, "-", 16, pl[1]);
        fname.setMaxLines(1);
        fname.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        fileBox.addView(fname);
        final TextView fpath = label(act, "-", 11, pl[3]);
        fpath.setMaxLines(1);
        fpath.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        fileBox.addView(fpath);

        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.topMargin = (int) (14 * d);
        root.addView(fileBox, fbLp);

        // ---- 进度标题行 ----
        LinearLayout pRow = new LinearLayout(act);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        pRow.setGravity(Gravity.CENTER_VERTICAL);
        pRow.addView(label(act, "下载进度", 15, pl[1]),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView pct = label(act, "0%", 26, 0xfffe2c55);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        pRow.addView(pct);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = (int) (16 * d);
        root.addView(pRow, prLp);

        // ---- 进度条 ----
        final ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (8 * d));
        pbLp.topMargin = (int) (8 * d);
        root.addView(pb, pbLp);

        // ---- 字节与速度 ----
        final TextView bytes = label(act, "已下载 0 B / 未知", 15, pl[1]);
        LinearLayout.LayoutParams byLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        byLp.topMargin = (int) (14 * d);
        root.addView(bytes, byLp);

        final TextView speed = label(act, "速度 -- /s · 剩余 --", 12, pl[3]);
        root.addView(speed);

        // ---- 取消按钮 ----
        final TextView cancel = new TextView(act);
        cancel.setText("取消下载");
        cancel.setTextSize(17);
        cancel.setTypeface(Typeface.DEFAULT_BOLD);
        cancel.setTextColor(Color.WHITE);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0xfffe2c55);
        cbg.setCornerRadius(14 * d);
        cancel.setBackground(cbg);
        cancel.setClickable(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Progress.active()) {
                    Progress.cancel();          // 读循环下一片就会中止
                } else {
                    dismiss();                  // 已结束时这个按钮当"关闭"用
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = (int) (18 * d);
        root.addView(cancel, cLp);

        // v1.27 P0：补回 setContentView —— v1.17 改居中时这行丢失，
        // Dialog 显示空内容 = "点下载没弹窗"的根因。
        dlg.setContentView(root);
        // v1.17：贴底改居中悬浮卡（用户要求所有卡片统一居中）；
        // 不用 floatDialog：下载卡要长期持有 dlg 引用（hide/dismiss），
        // 而它在内部类里被引用，必须 final —— 就地补配置比绕开 final 简单
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.CENTER);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setLayout((int) (act.getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
        current = dlg;

        // ---- 轮询刷新 ----
        ticker = new Runnable() {
            @Override public void run() {
                if (current != dlg) return;              // 已被新卡片取代
                try {
                    badge.setText(Progress.stateText());
                    fname.setText(Progress.fileName());
                    fpath.setText(Progress.filePath());

                    float r = Progress.ratio();
                    if (r < 0f) {
                        pb.setIndeterminate(true);
                        pct.setText("--");
                    } else {
                        pb.setIndeterminate(false);
                        pb.setProgress(Progress.percent());
                        pct.setText(Progress.percent() + "%");
                    }

                    bytes.setText("已下载 " + Progress.humanBytes(Progress.done())
                            + " / " + Progress.humanBytes(Progress.total()));
                    speed.setText("速度 " + Progress.humanBytes(Progress.speed())
                            + " /s · 剩余 " + Progress.etaText());

                    if (Progress.active()) {
                        cancel.setText("取消下载");
                    } else {
                        // 结束态：按钮转成"关闭"，并把失败原因显示出来
                        cancel.setText("关闭");
                        if (Progress.state() == Progress.FAILED) {
                            speed.setText("失败：" + Progress.error());
                        }
                    }
                } catch (Throwable ignored) {
                    // 刷新失败不该让卡片崩掉
                }
                MAIN.postDelayed(this, 200L);
            }
        };
        MAIN.post(ticker);
    }

    public static void dismiss() {
        MAIN.post(new Runnable() {
            @Override public void run() {
                if (ticker != null) { MAIN.removeCallbacks(ticker); ticker = null; }
                try {
                    if (current != null) current.dismiss();
                } catch (Throwable ignored) {
                }
                current = null;
            }
        });
    }

    private static TextView label(Context ctx, String s, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static TextView iconButton(Context ctx, String s) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(20);
        t.setTextColor(0xff8a8b91);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        int w = (int) (34 * d);
        t.setLayoutParams(new LinearLayout.LayoutParams(w, w));
        return t;
    }
}
