package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 三栏共用的视觉元件。
 *
 * 全部是手写 View —— 不用 RecyclerView（customview 1.1.0 缺
 * PoolingContainer，运行时 NoClassDefFoundError 会让页面空白，
 * 这是 v2.09 花了一整轮才定位到的坑）。
 *
 * 布局用 LinearLayout + ScrollView，三栏最多几十行，回收没有价值。
 */
final class Ui {

    private Ui() { }

    /** 分组标题：小字号、字距拉开、极弱色。 */
    static TextView sectionLabel(Context ctx, AppSkin skin, String text) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(12f);
        v.setLetterSpacing(0.08f);
        v.setTextColor(skin.textDim());
        v.setPadding(skin.dp(4), skin.dp(18), skin.dp(4), skin.dp(8));
        return v;
    }

    /**
     * 分组容器。同一语义的多行共享一个面，行与行用内缩分隔线断开。
     * 这是系统设置页在用的结构，长列表显「整」。
     */
    static LinearLayout group(Context ctx, AppSkin skin) {
        LinearLayout g = new LinearLayout(ctx);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(skin.groupBackground());
        g.setClipToOutline(true);
        return g;
    }

    /**
     * 内缩分隔线。左缩进到文字起点，让分隔线「属于行」而不是「属于面板」。
     */
    static View divider(Context ctx, AppSkin skin, int indentDp) {
        View line = new View(ctx);
        line.setBackgroundColor(skin.divider());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) skin.dpf(0.5f)));
        lp.leftMargin = skin.dp(indentDp);
        line.setLayoutParams(lp);
        return line;
    }

    /**
     * 列表行：主文 + 可选副文 + 可选右值。
     *
     * 高 52dp（比 iOS 的 44 略高）：这里的行都带一行副文，
     * 44 会把两行文字挤到贴边。
     */
    static LinearLayout row(Context ctx, AppSkin skin,
                            String title, String sub, String value) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(16), skin.dp(13), skin.dp(16), skin.dp(13));
        r.setMinimumHeight(skin.dp(52));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(AppSkin.T_ROW);
        t.setTextColor(skin.text());
        col.addView(t);

        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(ctx);
            s.setText(sub);
            s.setTextSize(AppSkin.T_LABEL);
            s.setTextColor(skin.textDim());
            s.setMaxLines(2);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = skin.dp(3);
            col.addView(s, slp);
        }

        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null) {
            TextView v = new TextView(ctx);
            v.setText(value);
            v.setTextSize(AppSkin.T_LABEL);
            v.setTextColor(skin.textSub());
            r.addView(v);
        }
        return r;
    }

    /**
     * 可点行。按压反馈走 Motion.press(0.97)：这是「界面听到了你」
     * 最便宜也最有效的表达，所有可点元素都该有。
     */
    static LinearLayout tapRow(Context ctx, AppSkin skin, String title,
                               String sub, String value, View.OnClickListener click) {
        final LinearLayout r = row(ctx, skin, title, sub, value);
        r.setClickable(true);
        r.setFocusable(true);
        r.setBackground(skin.pressable());
        r.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) Motion.press(v, true);
                else if (e.getAction() == MotionEvent.ACTION_UP
                        || e.getAction() == MotionEvent.ACTION_CANCEL) Motion.press(v, false);
                return false;
            }
        });
        if (click != null) r.setOnClickListener(click);
        return r;
    }

    /**
     * 总览卡：一个大数字 + 单位 + 说明。
     *
     * 数字 48sp Bold —— 整页的视觉重心就靠这一处，
     * 强调色只用在数字上，别处一律不抢。
     */
    static LinearLayout statCard(Context ctx, AppSkin skin, String label,
                                 String value, String unit, String note) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(skin.cardBackground());
        card.setClipToOutline(true);
        card.setPadding(skin.dp(18), skin.dp(14), skin.dp(18), skin.dp(16));

        // 顶边细条：整卡宽，从强调色淡出到透明。
        //
        // 迭代过程（每次都是用户截图打回来的）：
        //   v3.3 满宽 0.9 不透明 -> 像一条分隔条压在卡顶上
        //   v3.4 收到 40% 宽 0.55 -> 像一根没画完的短横线
        //   v3.6 回到满宽，但只 0.35 起手（几乎察觉不到）
        //
        // 结论：这条线要么做满，要么不做。做一半最难看。
        View edge = new View(ctx);
        edge.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { AppPalette.alpha(skin.accent(), 0.35f),
                            AppPalette.alpha(skin.accent(), 0.10f),
                            0x00000000 }));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) skin.dpf(1.5f)));
        elp.bottomMargin = skin.dp(12);
        card.addView(edge, elp);

        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextSize(AppSkin.T_LABEL);
        l.setTextColor(skin.textSub());
        card.addView(l);

        LinearLayout numLine = new LinearLayout(ctx);
        numLine.setOrientation(LinearLayout.HORIZONTAL);
        numLine.setGravity(Gravity.BOTTOM);

        // 大数字必须留在自己的行里，且不能关 includeFontPadding。
        //
        // v2.19 那个"卡片空数值 = 一根红横线"的真正原因就在这里：
        // 48sp 的字在 WRAP_CONTENT 的横向 LinearLayout 里做 BOTTOM 对齐，
        // 父级给的高度按"不含字体上下留白"算，数字的基线被裁到只剩一横。
        // 关掉 padding 会让它更容易被裁（看起来就是一条横线 + 单位）。
        // 所以：保留 padding，并让数字独占一行。
        TextView val = new TextView(ctx);
        val.setText(value);
        val.setTextSize(48f);
        val.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        val.setTextColor(skin.accent());   // 渐变未就绪前的兜底色
        skin.gradientText(val);            // 布局完成后刷成渐变
        numLine.addView(val);

        if (unit != null && unit.length() > 0) {
            TextView u = new TextView(ctx);
            u.setText(unit);
            u.setTextSize(AppSkin.T_SUB);
            u.setTextColor(skin.textSub());
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.leftMargin = skin.dp(6);
            ulp.bottomMargin = skin.dp(7);
            numLine.addView(u, ulp);
        }

        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = skin.dp(6);
        card.addView(numLine, nlp);

        if (note != null && note.length() > 0) {
            TextView n = new TextView(ctx);
            n.setText(note);
            n.setTextSize(AppSkin.T_LABEL);
            n.setTextColor(skin.textDim());
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = skin.dp(8);
            card.addView(n, olp);
        }
        return card;
    }

    /**
     * 独立小卡（方案 2：一条一卡）。
     *
     * 跟 group() 的分工：
     *   - 能改的、要点的条目 → 一条一张独立小卡（这里）
     *   - 只读信息（版本、宿主、目录）→ 仍用 group() 分组容器
     *
     * 为什么不全拆：把"关于"那几条也拆成 9 张卡，会显得
     * 什么都想独立，是一种轻浮。分类要有依据。
     */
    static LinearLayout smallCard(Context ctx, AppSkin skin,
                                  String title, String sub, String value,
                                  View.OnClickListener click) {
        return smallCard(ctx, skin, null, title, sub, value, null, click);
    }

    /**
     * 独立小卡（带图标 + 状态着色）。
     *
     * icon 为 null 时不占位。stateTint 非 null 时右值着色 ——
     * 这是"效率工具"的关键：开关状态必须一眼能扫出来，
     * 全部用灰字等于没有状态。
     */
    static LinearLayout smallCard(Context ctx, AppSkin skin,
                                  String icon, String title, String sub,
                                  String value, Integer stateTint,
                                  View.OnClickListener click) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(skin.glassFace(AppSkin.R_CARD_SM));
        card.setClipToOutline(true);
        card.setPadding(skin.dp(14), skin.dp(13), skin.dp(16), skin.dp(13));
        card.setMinimumHeight(skin.dp(56));

        // 图标位：28dp 圆角色块。扫读时靠形状分类，比读字快。
        if (icon != null && icon.length() > 0) {
            TextView ic = new TextView(ctx);
            ic.setText(icon);
            ic.setTextSize(14f);
            ic.setGravity(Gravity.CENTER);
            ic.setTextColor(skin.accent());
            ic.setBackground(skin.iconBackground(
                    AppPalette.alpha(skin.accent(), skin.isDark() ? 0.18f : 0.10f)));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    skin.dp(AppSkin.ICON_SIZE), skin.dp(AppSkin.ICON_SIZE));
            ilp.rightMargin = skin.dp(12);
            card.addView(ic, ilp);
        }

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(AppSkin.T_ROW);
        t.setTextColor(skin.text());
        col.addView(t);

        if (sub != null && sub.length() > 0) {
            TextView sv = new TextView(ctx);
            sv.setText(sub);
            sv.setTextSize(AppSkin.T_LABEL);
            sv.setTextColor(skin.textDim());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = skin.dp(3);
            col.addView(sv, slp);
        }

        card.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null) {
            TextView v = new TextView(ctx);
            v.setText(value);
            v.setTextSize(AppSkin.T_LABEL);
            v.setTextColor(stateTint == null ? skin.textSub() : stateTint.intValue());
            if (stateTint != null) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            card.addView(v);
        }

        if (click != null) {
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) Motion.press(v, true);
                    else if (e.getAction() == MotionEvent.ACTION_UP
                            || e.getAction() == MotionEvent.ACTION_CANCEL) {
                        Motion.press(v, false);
                    }
                    return false;
                }
            });
            card.setOnClickListener(click);
        }
        return card;
    }

    /** 独立小卡之间固定 8dp 间距。 */
    static void addSmallCard(LinearLayout col, AppSkin skin, View card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(8);
        col.addView(card, lp);
    }

    /** 带外边距地把卡片塞进纵向列。 */
    static void addCard(LinearLayout col, AppSkin skin, View card, int topGapDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(topGapDp);
        col.addView(card, lp);
    }

    /** 空态：一个词 + 一句解释。不画插画，不摆 emoji。 */
    static LinearLayout emptyState(Context ctx, AppSkin skin, String title, String body) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(skin.dp(4), skin.dp(28), skin.dp(4), skin.dp(20));

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(AppSkin.T_ROW);
        t.setTextColor(skin.textSub());
        box.addView(t);

        TextView b = new TextView(ctx);
        b.setText(body);
        b.setTextSize(AppSkin.T_LABEL);
        b.setTextColor(skin.textDim());
        b.setLineSpacing(skin.dpf(4f), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(8);
        box.addView(b, lp);
        return box;
    }

    /** 内容列：三栏统一的边距与底部留白。 */
    static LinearLayout column(Context ctx, AppSkin skin) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(0x00000000);
        col.setPadding(skin.dp(16), 0, skin.dp(16), skin.dp(24));
        return col;
    }
}
