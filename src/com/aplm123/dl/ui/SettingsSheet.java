package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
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

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.WatermarkSwap;

/**
 * v1.77 设置面板(简化版): 只用 v1.57 hooks 接口。
 *
 * 之前 v1.65+ 依赖的 Settings.overwrite/diagReport/swapDebug/PermCheck
 * 都已随 hooks 一起回滚,这里只保留两个 v1.57 时代就有的开关。
 */
public final class SettingsSheet {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SettingsSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        final Activity act = (Activity) ctx;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try { build(act); } catch (Throwable t) { Diag.error("settingsSheet", t); }
            }
        });
    }

    private static void build(Activity act) {
        float d = act.getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        root.setPadding(pad, (int) (18 * d), pad, pad);

        TextView title = new TextView(act);
        title.setText("aplm-dl 设置");
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(0xff161823);
        root.addView(title);

        TextView note = new TextView(act);
        note.setText("v1.77 简化版;只保留省流画质 + 诊断悬浮球");
        note.setTextSize(12);
        note.setTextColor(0xff8a8b91);
        note.setPadding(0, (int) (4 * d), 0, (int) (12 * d));
        root.addView(note);

        root.addView(switchRow(act, "省流画质",
                "开=低码率地址(540p), 关=高清(1080p bytevc1)",
                Settings.preferSmall(act),
                new Runnable() {
                    @Override public void run() { Settings.togglePreferSmall(act); }
                }, d));

        root.addView(switchRow(act, "诊断悬浮球",
                "切换界面后自动挂上;默认开",
                Settings.diagBall(act),
                new Runnable() {
                    @Override public void run() { Settings.toggleDiagBall(act); }
                }, d));

        root.addView(divider(act, d));
        TextView probe = new TextView(act);
        probe.setText("覆写开关: " + WatermarkSwap.swOnText());
        probe.setTextSize(13);
        probe.setTextColor(0xff53545c);
        probe.setPadding(0, (int) (6 * d), 0, 0);
        root.addView(probe);

        TextView clean = new TextView(act);
        clean.setText("干净表: " + WatermarkSwap.candSrcText());
        clean.setTextSize(13);
        clean.setTextColor(0xff53545c);
        root.addView(clean);

        TextView last = new TextView(act);
        last.setText("最近覆写: " + WatermarkSwap.lastOkText());
        last.setTextSize(13);
        last.setTextColor(0xff53545c);
        root.addView(last);

        root.addView(divider(act, d));
        TextView reportBtn = new TextView(act);
        reportBtn.setText("完整诊断报告");
        reportBtn.setTextSize(16);
        reportBtn.setTextColor(0xfffe2c55);
        reportBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        reportBtn.setPadding(0, (int) (14 * d), 0, (int) (10 * d));
        reportBtn.setClickable(true);
        reportBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { DiagUi.copyReport(act); } catch (Throwable ignored) { }
            }
        });
        root.addView(reportBtn);

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (act.getResources().getDisplayMetrics().heightPixels * 0.78f));
        }
        dlg.show();
    }

    private static View switchRow(Activity act, String label, String sub,
                                  boolean on, final Runnable toggle, float d) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (12 * d), 0, (int) (12 * d));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextSize(16);
        t.setTextColor(0xff161823);
        col.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(act);
            s.setText(sub);
            s.setTextSize(12);
            s.setTextColor(0xff8a8b91);
            s.setMaxLines(2);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(act);
        sw.setChecked(on);
        sw.setClickable(false);
        sw.setFocusable(false);
        row.addView(sw);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    toggle.run();
                    sw.setChecked(!sw.isChecked());
                } catch (Throwable ignored) { }
            }
        });
        return row;
    }

    private static View divider(Activity act, float d) {
        View v = new View(act);
        v.setBackgroundColor(0x14000000);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = (int) (16 * d);
        v.setLayoutParams(lp);
        return v;
    }
}
