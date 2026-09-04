package com.aplm123.dl.ui.dyyds;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 自绘底部功能面板。
 *
 * 为什么要它：AwemePanel 往宿主已有容器里插按钮，前提是能匹配到宿主的
 * LongPressLayout / MoleCommonView 这些类名或 qbw / wqm 这些 id。宿主换版本、
 * 走 AB 实验，匹配就落空，功能等于没有。
 *
 * 这个面板由悬浮球唤起，从 Dialog 起自己的窗口，只用 android.widget 原生控件，
 * 不碰宿主任何 View。宿主怎么改都不影响可用性。
 *
 * AwemePanel 保留为「匹配成功时的额外便利」——两条路互不依赖。
 */
public final class ActionSheet {
    private ActionSheet() {}

    /** 一个功能项：标题 + 副标题 + 点击动作。 */
    public static final class Item {
        final String title;
        final String subtitle;
        final Runnable action;
        final boolean primary;

        public Item(String title, String subtitle, Runnable action) {
            this(title, subtitle, action, false);
        }

        public Item(String title, String subtitle, Runnable action, boolean primary) {
            this.title = title;
            this.subtitle = subtitle;
            this.action = action;
            this.primary = primary;
        }
    }

    private static final int BG        = 0xff141d2b;
    private static final int CARD      = 0xff1c2a3c;
    private static final int CARD_HI   = 0xff17493d;
    private static final int TITLE     = 0xffffffff;
    private static final int SUB       = 0xff8fa5b8;
    private static final int ACCENT    = 0xff45d6a8;

    /**
     * 弹出面板。
     * @param header 顶部说明（当前作品信息 / 状态），null 则不显示
     */
    public static void show(final Activity act, String header, Item... items) {
        if (act == null || act.isFinishing()) return;
        try {
            final Dialog dlg = new Dialog(act);
            Window w = dlg.getWindow();
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dlg.setContentView(build(act, dlg, header, items));
            dlg.setCanceledOnTouchOutside(true);
            if (w != null) {
                w.setBackgroundDrawable(null);
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            dlg.show();
        } catch (Throwable ignored) {
            // 宿主 Activity 主题异常时不崩，静默放弃
        }
    }

    private static View build(Activity act, final Dialog dlg, String header, Item[] items) {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG);
        bg.setCornerRadii(new float[]{
                dp(act, 18), dp(act, 18), dp(act, 18), dp(act, 18), 0, 0, 0, 0});
        root.setBackground(bg);
        root.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 18));

        // 顶部拖动条示意
        View handle = new View(act);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(0xff2c3e52);
        hb.setCornerRadius(dp(act, 2));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp =
                new LinearLayout.LayoutParams(dp(act, 36), dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(act, 10);
        root.addView(handle, hlp);

        TextView brand = text(act, "aplm-dl", 17, ACCENT, true);
        root.addView(brand);

        if (header != null && !header.isEmpty()) {
            TextView h = text(act, header, 12, SUB, false);
            h.setPadding(0, dp(act, 4), 0, dp(act, 8));
            root.addView(h);
        }

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        for (final Item it : items) {
            if (it == null) continue;
            list.addView(row(act, dlg, it), rowLp(act));
        }

        ScrollView sv = new ScrollView(act);
        sv.addView(list);
        // 最多占屏高 55%，超出可滚
        int max = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.55f);
        BoundedRecyclerView box = new BoundedRecyclerView(act);
        box.setMaxHeight(max);
        box.addView(sv);
        root.addView(box);

        return root;
    }

    private static View row(Activity act, final Dialog dlg, final Item it) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(it.primary ? CARD_HI : CARD);
        bg.setCornerRadius(dp(act, 12));
        if (it.primary) bg.setStroke(dp(act, 1), ACCENT);
        card.setBackground(bg);
        card.setPadding(dp(act, 14), dp(act, 11), dp(act, 14), dp(act, 11));
        card.setClickable(true);

        card.addView(text(act, it.title, 15, TITLE, true));
        if (it.subtitle != null && !it.subtitle.isEmpty()) {
            card.addView(text(act, it.subtitle, 11, SUB, false));
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { dlg.dismiss(); } catch (Throwable ignored) {}
                if (it.action != null) {
                    try { it.action.run(); } catch (Throwable ignored) {}
                }
            }
        });
        return card;
    }

    private static LinearLayout.LayoutParams rowLp(Activity act) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(act, 8);
        return lp;
    }

    private static TextView text(Activity act, String s, float size, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    private static int dp(Activity a, float v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + .5f);
    }
}
