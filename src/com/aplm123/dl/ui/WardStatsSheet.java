package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.WardQuery;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 插眼统计面板（v1.60b）。
 *
 * 参考 yyds 模块的 `ward_stats_dialog_layout.xml`：
 *   底部 sheet + handle + 「插眼统计」标题 + 关闭
 *   + 双 tab（分类统计 / 用户统计）
 *   + RecyclerView + 空态（📊「暂无统计数据」）
 * 与 `ward_stats_item_layout.xml`：
 *   卡片 + 名称 + 导出按钮 + **进度条** + 大号条数 + 百分比 chip
 *
 * 我们的实现差异（有意为之）：
 *   1. **不做独立分类表** —— 分类 = 备注里的 `#标签`（见 WardQuery 的说明）。
 *   2. 不用 RecyclerView —— 统计项数量有限（标签/用户通常几十个），
 *      纵向 LinearLayout 装进 ScrollView 足够，且避免宿主 RecyclerView 的
 *      测量问题（同类取舍在 PhotoPickSheet 里也做过）。
 *   3. 「导出」放在**标题行右侧**（全局一个），不逐项放 ——
 *      参考实现是逐项导出单个分类，我们认为整表导出更有用。
 */
public final class WardStatsSheet {

    private static final String TAG = "aplm-dl/wardstats";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WardStatsSheet() {}

    /** 点某项统计后的回调：把筛选条件下发回列表页。 */
    public interface Filter {
        /** @param kind "tag" 或 "user"；@param value 标签名或用户名 */
        void onFilter(String kind, String value);
    }

    public static void show(final Context ctx) {
        show(ctx, null);
    }

    public static void show(final Context ctx, final Filter filter) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx, filter);
                } catch (Throwable t) {
                    Diag.error("wardStats", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "统计打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act, final Filter filter) {
        final float d = act.getResources().getDisplayMetrics().density;
        final boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        final Theme th = Theme.forDark(dark);

        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (10 * d), pad, (int) (12 * d));
        th.applyPanelBg(root, act);

        root.addView(handle(act, dark, d));

        // ---- 标题行：标题 + 导出 + 关闭 ----
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(act);
        title.setText("插眼统计");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(th.text);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(iconBtn(act, th, d, "⇪", "导出"));   // 点击在下方绑定
        final TextView closeBtn = iconBtn(act, th, d, "✕", null);
        bar.addView(closeBtn);
        root.addView(bar);

        // ---- 总计 ----
        final TextView totalView = new TextView(act);
        totalView.setTextSize(12);
        totalView.setTextColor(th.text3);
        LinearLayout.LayoutParams totLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        totLp.topMargin = (int) (6 * d);
        root.addView(totalView, totLp);

        // ---- 双 tab ----
        LinearLayout tabs = new LinearLayout(act);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(round(th.surfaceAlt, 12 * d, th.hair, d));
        int tp = (int) (4 * d);
        tabs.setPadding(tp, tp, tp, tp);
        LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (42 * d));
        tabLp.topMargin = (int) (12 * d);
        root.addView(tabs, tabLp);

        final TextView tabTag = tab(act, th, d, "分类统计");
        final TextView tabUser = tab(act, th, d, "用户统计");
        LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        h1.rightMargin = (int) (3 * d);
        tabs.addView(tabTag, h1);
        LinearLayout.LayoutParams h2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        h2.leftMargin = (int) (3 * d);
        tabs.addView(tabUser, h2);

        // ---- 内容区（可滚） ----
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(act);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);
        Window w = dlg.getWindow();
        Motion.applySheetWindow(act, w, th.bg, false);   // 列表有 weight → 固定高
        dlg.show();
        Motion.inStaggered(root, w);

        // ---- tab 切换与数据装载 ----
        final int[] currentTab = {0};    // 0 = 分类，1 = 用户
        final String[] currentText = {""};

        final Runnable load = new Runnable() {
            @Override public void run() {
                boolean byUser = currentTab[0] == 1;
                List<WardQuery.Stat> stats = byUser
                        ? WardQuery.statsByUser(act)
                        : WardQuery.statsByTag(act);
                int total = WardQuery.totalCount(act);

                styleTab(tabTag, th, d, !byUser);
                styleTab(tabUser, th, d, byUser);
                totalView.setText("共 " + total + " 条插眼"
                        + (byUser ? " · 按作者聚合" : " · 一条可属多个分类"));
                currentText[0] = WardQuery.statsToText(
                        byUser ? "插眼统计 · 用户" : "插眼统计 · 分类", stats);

                list.removeAllViews();
                if (stats.isEmpty()) {
                    list.addView(empty(act, th, d));
                    return;
                }
                for (WardQuery.Stat s : stats) {
                    list.addView(row(act, th, dark, d, s, byUser, filter, dlg));
                }
            }
        };

        tabTag.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { currentTab[0] = 0; load.run(); }
        });
        tabUser.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { currentTab[0] = 1; load.run(); }
        });

        // 导出按钮（标题行第 2 个 icon）
        try {
            View export = bar.getChildAt(1);
            export.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    DiagUi.copyText(act, currentText[0], "统计数据已复制");
                }
            });
        } catch (Throwable ignored) { }

        // 关闭（标题行第 3 个 icon）
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(dlg, root, w); }
        });

        // 首屏先渲染 tab 样式 + 空态占位，数据走后台
        styleTab(tabTag, th, d, true);
        styleTab(tabUser, th, d, false);
        totalView.setText("统计中…");
        new Thread(new Runnable() {
            @Override public void run() {
                MAIN.post(load);
            }
        }, "aplm-dl-wardstats").start();

        // 点外部收起
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface dd) { close(dlg, root, w); }
        });
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dd) {
                try {
                    root.setAlpha(1f);
                    root.setScaleX(1f);
                    root.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });
    }

    /** 退场：先播动画再 dismiss。 */
    private static void close(final Dialog dlg, final View root, final Window w) {
        Motion.out(root, null, w, new Runnable() {
            @Override public void run() {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
            }
        });
    }

    // ══════════════════ 行 ══════════════════

    /**
     * 一条统计。照 yyds 的 ward_stats_item_layout.xml：
     * 名称 + 导出按钮 / 进度条 / 大号条数 + 百分比 chip。
     * 用户统计时名称左侧带头像。
     */
    private static View row(final Activity act, final Theme th, final boolean dark,
                            float d, final WardQuery.Stat s, final boolean byUser,
                            final Filter filter, final Dialog parent) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int px = (int) (14 * d), py = (int) (12 * d);
        card.setPadding(px, py, px, py);
        card.setBackground(round(th.surface, 12 * d, th.hair, d));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = (int) (8 * d);
        card.setLayoutParams(cLp);

        // ---- 名称行 ----
        LinearLayout nameRow = new LinearLayout(act);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        if (byUser) {
            ImageView av = new ImageView(act);
            av.setScaleType(ImageView.ScaleType.CENTER_CROP);
            av.setBackground(PanelKit.placeholder(act, dark, 999f));
            int side = (int) (28 * d);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(side, side);
            aLp.rightMargin = (int) (8 * d);
            av.setLayoutParams(aLp);
            if (s.avatar != null && !s.avatar.isEmpty()) {
                PanelKit.loadThumb(av, s.avatar, Hosts.current().referer, side);
            }
            nameRow.addView(av);
        }

        TextView name = new TextView(act);
        name.setText(byUser ? s.name : (s.name.equals("未分类") ? "未分类" : "#" + s.name));
        name.setTextSize(15);
        name.setTextColor(th.text);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pct = new TextView(act);
        pct.setText(Math.round(s.ratio * 100) + "%");
        pct.setTextSize(12);
        pct.setTextColor(Theme.ACCENT);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        pct.setPadding((int) (10 * d), (int) (3 * d), (int) (10 * d), (int) (3 * d));
        pct.setBackground(round(withAlpha(Theme.ACCENT, 0x14), 11 * d, withAlpha(Theme.ACCENT, 0x55), d));
        nameRow.addView(pct);
        card.addView(nameRow);

        // ---- 进度条（自绘，不用 ProgressBar 的默认样式）----
        View bar = new View(act);
        LinearLayout barWrap = new LinearLayout(act);
        barWrap.setOrientation(LinearLayout.HORIZONTAL);
        barWrap.setBackground(round(th.surfaceAlt, 3 * d, null, d));
        View fill = new View(act);
        GradientDrawable fg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Theme.ACCENT, 0xffff8c42});     // 品牌红 → 橙（照 yyds 的视频徽章渐变）
        fg.setCornerRadius(3 * d);
        fill.setBackground(fg);
        final int barH = (int) (6 * d);
        LinearLayout barView = new LinearLayout(act);
        barView.setOrientation(LinearLayout.HORIZONTAL);
        barView.setBackground(round(th.surfaceAlt, 3 * d, null, d));
        int pctInt = Math.max(2, Math.round(s.ratio * 100));
        barView.addView(fill, new LinearLayout.LayoutParams(0, barH, pctInt));
        if (pctInt < 100) {
            View rest = new View(act);
            barView.addView(rest, new LinearLayout.LayoutParams(0, barH, 100 - pctInt));
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barH);
        barLp.topMargin = (int) (12 * d);
        card.addView(barView, barLp);

        // ---- 条数 ----
        LinearLayout numRow = new LinearLayout(act);
        numRow.setOrientation(LinearLayout.HORIZONTAL);
        numRow.setGravity(Gravity.BOTTOM);
        TextView num = new TextView(act);
        num.setText(String.valueOf(s.count));
        num.setTextSize(24);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setTextColor(Theme.ACCENT);
        numRow.addView(num);
        TextView unit = new TextView(act);
        unit.setText("条");
        unit.setTextSize(12);
        unit.setTextColor(th.text3);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.leftMargin = (int) (4 * d);
        uLp.bottomMargin = (int) (4 * d);
        numRow.addView(unit, uLp);
        numRow.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));

        // 点击 → 回列表页按该条件筛选
        if (filter != null) {
            TextView go = new TextView(act);
            go.setText("查看");
            go.setTextSize(13);
            go.setTypeface(Typeface.DEFAULT_BOLD);
            go.setTextColor(Color.WHITE);
            go.setGravity(Gravity.CENTER);
            go.setPadding((int) (16 * d), (int) (6 * d), (int) (16 * d), (int) (6 * d));
            go.setBackground(round(Theme.ACCENT, 15 * d, null, d));
            go.setClickable(true);
            go.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    close(parent, parent.getWindow().getDecorView(), parent.getWindow());
                    filter.onFilter(byUser ? "user" : "tag", s.name);
                }
            });
            numRow.addView(go);
        }
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.topMargin = (int) (6 * d);
        card.addView(numRow, nLp);

        return card;
    }

    private static View empty(Activity act, Theme th, float d) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(0, (int) (50 * d), 0, (int) (50 * d));

        TextView em = new TextView(act);
        em.setText("📊");
        em.setTextSize(44);
        em.setAlpha(0.6f);
        em.setGravity(Gravity.CENTER);
        col.addView(em);

        TextView t = new TextView(act);
        t.setText("暂无统计数据");
        t.setTextSize(15);
        t.setTextColor(th.text2);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (16 * d);
        col.addView(t, tLp);

        TextView s = new TextView(act);
        s.setText("开始插眼后将显示统计信息");
        s.setTextSize(12);
        s.setTextColor(th.text3);
        s.setAlpha(0.7f);
        s.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = (int) (6 * d);
        col.addView(s, sLp);
        return col;
    }

    // ══════════════════ 小部件 ══════════════════

    private static TextView tab(Activity act, Theme th, float d, String label) {
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        return t;
    }

    private static void styleTab(TextView t, Theme th, float d, boolean selected) {
        t.setTextColor(selected ? Color.WHITE : th.text2);
        t.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setBackground(selected
                ? round(Theme.ACCENT, 9 * d, null, d)
                : round(0x00000000, 9 * d, null, d));
    }

    private static TextView iconBtn(Activity act, Theme th, float d, String glyph,
                                    String contentDesc) {
        TextView t = new TextView(act);
        t.setText(glyph);
        t.setTextSize(15);
        t.setTextColor(th.text2);
        t.setGravity(Gravity.CENTER);
        int s = (int) (30 * d);
        t.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        t.setClickable(true);
        return t;
    }

    private static View handle(Activity act, boolean dark, float d) {
        View v = new View(act);
        GradientDrawable g = new GradientDrawable();
        // v6.1：改用 Theme token（与 WardListSheet / WardTagSheet 统一）
        g.setColor(dark ? Theme.COUI_HANDLE_DARK : Theme.COUI_HANDLE_LIGHT);
        g.setCornerRadius(3 * d);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                (int) (36 * d), (int) (4 * d));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = (int) (10 * d);
        v.setLayoutParams(lp);
        return v;
    }

    private static GradientDrawable round(int color, float radiusPx, Integer stroke, float d) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (stroke != null) g.setStroke(Math.max(1, (int) (0.6f * d)), stroke);
        return g;
    }

    private static int withAlpha(int color, int alpha) {
        return ((alpha & 0xff) << 24) | (color & 0x00ffffff);
    }
}
