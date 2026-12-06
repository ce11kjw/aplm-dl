package com.aplm123.dl2.feature;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 墨存自己的二级弹窗：深色玻璃卡 + 品牌红强调，与模块 App 同一套视觉。
 *
 * 之前用 AlertDialog，出来是系统白底列表，跟底部面板完全脱节。
 * 间距统一走 4/8/12/16/24 这套比例。
 */
final class UiKit {

    private static final int BG_TOP = 0xff1d2230;
    private static final int BG_BOTTOM = 0xff17131a;
    private static final int TEXT = 0xfff2f4f8;
    private static final int TEXT_DIM = 0xff8b95a7;
    private static final int ACCENT = 0xfffe2c55;
    private static final int LINE = 0x1affffff;

    interface Pick { void onPick(int index); }

    private UiKit() { }

    /** 列表型菜单。 */
    static void menu(Context ctx, String title, String[] items, final Pick pick) {
        try {
            LinearLayout card = card(ctx);
            card.addView(title(ctx, title));
            final Dialog[] box = new Dialog[1];

            // 菜单项收进一个独立容器，再套 ScrollView ——
            // 「更多」已经 9 项，小屏上定高弹窗会被系统裁掉底部，且裁掉的部分还不能滚。
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);

            for (int i = 0; i < items.length; i++) {
                final int idx = i;

                TextView row = new TextView(ctx);
                row.setText(items[i]);
                row.setTextSize(15f);
                row.setTextColor(TEXT);
                row.setPadding(0, dp(ctx, 15), 0, dp(ctx, 15));
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (box[0] != null) box[0].dismiss();
                        pick.onPick(idx);
                    }
                });
                col.addView(row);
                if (i < items.length - 1) col.addView(line(ctx));
            }

            ScrollView sv = new ScrollView(ctx);
            sv.addView(col, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            int est = items.length * dp(ctx, 48) + dp(ctx, 6);
            int maxH = (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.6f);
            card.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.min(est, maxH)));
            box[0] = show(ctx, card);
        } catch (Throwable t) {
            toast(ctx, "打不开菜单");
        }
    }

    /** 信息卡：按「标签\\t值」渲染成两列，可复制。 */
    static void info(final Context ctx, String title, final String body) {
        info(ctx, title, body, null, null);
    }

    /**
     * 信息卡 + 一个额外动作（★ v2.7.0）。
     *
     * 目前只给「视频信息」用：原来的「复制」复制的是整份信息文本，
     * 粘到下载器里还得手动挑出 URL。多一个按钮直接给无水印直链。
     */
    static void info(final Context ctx, String title, final String body,
                     String extraLabel, final Runnable extra) {
        try {
            LinearLayout card = card(ctx);
            card.addView(title(ctx, title));

            ScrollView sv = new ScrollView(ctx);
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            sv.addView(col, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            for (String raw : body.split("\n")) {
                if (raw == null || raw.trim().length() == 0) continue;
                String label = "";
                String value = raw;
                int cut = raw.indexOf('\t');
                if (cut > 0) { label = raw.substring(0, cut); value = raw.substring(cut + 1).trim(); }

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, dp(ctx, 5), 0, dp(ctx, 5));

                if (label.length() > 0) {
                    TextView k = new TextView(ctx);
                    k.setText(label);
                    k.setTextSize(12f);
                    k.setTextColor(TEXT_DIM);
                    k.setMinWidth(dp(ctx, 48));
                    row.addView(k);
                }
                TextView v = new TextView(ctx);
                v.setText(value);
                v.setTextSize(14f);
                v.setTextColor(TEXT);
                v.setLineSpacing(dp(ctx, 2), 1f);
                row.addView(v, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                col.addView(row);
            }

            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(ctx, 8);
            card.addView(sv, slp);

            LinearLayout bar = new LinearLayout(ctx);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.END);
            bar.setPadding(0, dp(ctx, 12), 0, 0);

            final Dialog[] box = new Dialog[1];
            if (extraLabel != null && extraLabel.length() > 0 && extra != null) {
                TextView ex = btn(ctx, extraLabel, false);
                ex.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (box[0] != null) box[0].dismiss();
                        try { extra.run(); } catch (Throwable ignored) { }
                    }
                });
                bar.addView(ex);
                bar.addView(space(ctx, 8));
            }
            TextView copy = btn(ctx, "复制", true);
            copy.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        ClipboardManager cm = (ClipboardManager)
                                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("墨存", body));
                        toast(ctx, "已复制");
                    } catch (Throwable ignored) { }
                }
            });
            TextView close = btn(ctx, "关闭", false);
            close.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { if (box[0] != null) box[0].dismiss(); }
            });
            bar.addView(copy);
            bar.addView(space(ctx, 8));
            bar.addView(close);
            card.addView(bar);

            box[0] = show(ctx, card);
        } catch (Throwable t) {
            toast(ctx, "打不开信息卡");
        }
    }

    // ───────── 组件 ─────────

    private static Dialog show(Context ctx, LinearLayout card) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(card);
        d.setCanceledOnTouchOutside(true);
        d.show();

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.CENTER);
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            int wid = Math.min(sw - dp(ctx, 56), dp(ctx, 340));
            w.setLayout(wid, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return d;
    }

    private static LinearLayout card(Context ctx) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(ctx, 20);
        c.setPadding(p, dp(ctx, 18), p, dp(ctx, 14));
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{ BG_TOP, BG_BOTTOM });
        g.setCornerRadius(dp(ctx, 20));
        g.setStroke(1, 0x33ffffff);
        c.setBackground(g);
        return c;
    }

    private static TextView title(Context ctx, String s) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(16f);
        t.setTextColor(TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(ctx, 8));
        return t;
    }

    private static View line(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static View space(Context ctx, int v) {
        View s = new View(ctx);
        s.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, v), 1));
        return s;
    }

    private static TextView btn(Context ctx, String text, boolean accent) {
        TextView b = new TextView(ctx);
        b.setText(text);
        b.setTextSize(14f);
        b.setTextColor(accent ? ACCENT : TEXT_DIM);
        b.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        b.setClickable(true);
        return b;
    }

    private static void toast(Context ctx, String msg) {
        try {
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) { }
    }

    private static int dp(Context ctx, int v) {
        try { return Math.round(v * ctx.getResources().getDisplayMetrics().density); }
        catch (Throwable t) { return v * 3; }
    }
}
