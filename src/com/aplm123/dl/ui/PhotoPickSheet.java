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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeModel;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 「选择照片」面板 —— 缩略图网格，支持多选。
 *
 * ★ v6.3（C1）：从「点一张存一张」改成多选。
 *   原实现点任意一张就立即开下、关面板，十几张图要重复打开十几次。
 *   现在：点格子切换勾选，底部「保存已选 N 张」，另留「全部下载」。
 *
 * ★ v1.59f 的设计仍然保留：
 *   原实现是 AlertDialog 的「照片 1 / 照片 2 / 全部」文字列表，问题有两个
 *   （都是用户直接反馈的）：
 *     1. 盲选 —— 十几张图只给序号，不知道哪张是哪张；
 *     2. 风格割裂 —— 系统 AlertDialog 的灰白标题栏与其余浮层面板是两套观感。
 *   改为与 VideoInfoSheet / QualitySheet 同一套视觉（居中悬浮卡、同一组
 *   色令牌、同一套 Motion 动效），内容换成缩略图网格 + 序号角标。
 *
 * ⚠️ 保留原有交互语义（用户明确要求过）：多图时先选再存；选完交给
 *    AwemeHook.saveItems 落盘，本类不碰下载逻辑。
 */
public final class PhotoPickSheet {

    private static final String TAG = "aplm-dl/photopick";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 每行几张。3 列在 1080p 竖屏上单格约 100dp，缩略图看得清又不挤。 */
    private static final int COLS = 3;

    private PhotoPickSheet() {}

    /** 选中回调：传入要下载的项集合。 */
    public interface Picker {
        void onPick(List<AwemeModel.Item> chosen);
    }

    public static void show(final Context ctx, final List<AwemeModel.Item> items,
                            final Picker picker) {
        if (ctx == null || items == null || items.isEmpty() || picker == null) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build(activityOf(ctx), items, picker);
                } catch (Throwable t) {
                    Diag.error("photoPick", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                }
            }
        });
    }

    private static void build(final Activity act, final List<AwemeModel.Item> items,
                              final Picker picker) {
        if (act == null) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        final int cTitle = dark ? Theme.COUI_TEXT_DARK  : Theme.COUI_TEXT_LIGHT;
        final int cLabel = dark ? Theme.COUI_TEXT3_DARK : Theme.COUI_TEXT3_LIGHT;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (16 * d), pad, (int) (16 * d));
        Theme.forDark(dark).applyPanelBg(root, act);

        // ---- 标题 ----
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("选择照片");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTitle);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView count = new TextView(act);
        count.setTextSize(13);
        count.setTextColor(cLabel);
        final TextView selectAll = new TextView(act);
        selectAll.setTextSize(13);
        selectAll.setTextColor(Theme.ACCENT);
        selectAll.setPadding((int) (10 * d), (int) (6 * d), (int) (6 * d), (int) (6 * d));
        selectAll.setClickable(true);
        bar.addView(selectAll);
        bar.addView(count);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- 多选状态 ----
        final LinkedHashSet<Integer> chosen = new LinkedHashSet<>();
        // refresh 在后面才定义（依赖 cells 和 saveSel），
        // 但格子的点击回调要提前引用它 → 用一个 final 数组占位。
        final Runnable[] refreshRef = new Runnable[1];
        // 每个格子的选中描边，刷新时统一重绘
        final List<View> cells = new ArrayList<>();

        // ---- 缩略图网格 ----
        LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gLp.topMargin = (int) (12 * d);
        root.addView(grid, gLp);

        LinearLayout rowView = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % COLS == 0) {
                rowView = new LinearLayout(act);
                rowView.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rLp.topMargin = (int) (8 * d);
                grid.addView(rowView, rLp);
            }
            final int index0 = i;
            View cell = cell(act, items.get(i), i + 1, dark, items.size(), d);
            cell.setTag(Integer.valueOf(i));
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Integer key = Integer.valueOf(index0);
                    if (chosen.contains(key)) chosen.remove(key);
                    else chosen.add(key);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }
            });
            cells.add(cell);
            rowView.addView(cell);
        }
        if (items.size() % COLS != 0 && rowView != null) {
            for (int k = items.size() % COLS; k < COLS; k++) {
                View filler = new View(act);
                filler.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                rowView.addView(filler);
            }
        }

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        // ---- 底栏：保存已选 / 全部下载 ----
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final TextView saveSel = new TextView(act);
        saveSel.setTextSize(15);
        saveSel.setTypeface(Typeface.DEFAULT_BOLD);
        saveSel.setTextColor(Color.WHITE);
        saveSel.setGravity(Gravity.CENTER);
        saveSel.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(Theme.ACCENT);
        sbg.setCornerRadius(14 * d);
        saveSel.setBackground(sbg);
        saveSel.setClickable(true);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = (int) (12 * d);
        wrap.addView(saveSel, sLp);

        final TextView all = new TextView(act);
        all.setText("全部下载");
        all.setTextSize(14);
        all.setTextColor(cLabel);
        all.setGravity(Gravity.CENTER);
        all.setPadding(0, (int) (12 * d), 0, (int) (6 * d));
        all.setClickable(true);
        wrap.addView(all, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- 刷新：选中计数 + 描边 + 按钮文案 ----
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                count.setText("已选 " + chosen.size() + "/" + items.size());
                selectAll.setText(chosen.size() == items.size() ? "全不选" : "全选");
                for (View c : cells) {
                    Object t = c.getTag();
                    boolean on = t instanceof Integer && chosen.contains(t);
                    applySelected(c, on, dark, d);
                }
                if (chosen.isEmpty()) {
                    saveSel.setText("请先勾选照片");
                    saveSel.setAlpha(0.45f);
                    saveSel.setEnabled(false);
                } else {
                    saveSel.setText("保存已选 " + chosen.size() + " 张");
                    saveSel.setAlpha(1f);
                    saveSel.setEnabled(true);
                }
            }
        };

        refreshRef[0] = refresh;

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(wrap);
        final Window w = dlg.getWindow();
        // ⚠️ 必须固定高度：本面板用 weight=1f 让网格区占满剩余空间、
        // 底部按钮贴底。WRAP_CONTENT 会让 weight 失去参照高度，布局塌成一条。
        Motion.applySheetWindow(act, w, Theme.forDark(dark).bg, false);
        dlg.show();
        Motion.inStaggered(root, w);

        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (chosen.size() == items.size()) chosen.clear();
                else for (int i = 0; i < items.size(); i++) chosen.add(Integer.valueOf(i));
                refresh.run();
            }
        });

        saveSel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (chosen.isEmpty()) return;
                List<AwemeModel.Item> out = new ArrayList<>();
                for (Integer idx : chosen) {
                    if (idx != null && idx >= 0 && idx < items.size()) out.add(items.get(idx));
                }
                if (out.isEmpty()) return;
                close(dlg, root, w);
                picker.onPick(out);
            }
        });

        all.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                close(dlg, root, w);
                picker.onPick(items);      // 全表
            }
        });

        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            @Override public void onCancel(android.content.DialogInterface dd) {
                Motion.out(root, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        });
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dd) {
                try {
                    root.setAlpha(1f);
                    root.setScaleX(1f);
                    root.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });

        refresh.run();
    }

    /** 选中态：外圈描边 + 右上角对勾。直接用 setBackground 会覆盖占位底色，故套一层。 */
    private static void applySelected(View cell, boolean on, boolean dark, float d) {
        try {
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.TRANSPARENT);
            g.setCornerRadius(10 * d);
            if (on) {
                g.setStroke((int) (2 * d), Theme.ACCENT);
            } else {
                g.setStroke((int) (1 * d),
                        dark ? Theme.COUI_HAIR_DARK : Theme.COUI_HAIR_LIGHT);
            }
            cell.setBackground(g);
        } catch (Throwable ignored) { }
    }

    private static void close(final Dialog dlg, final View root, final Window w) {
        Motion.out(root, null, w, new Runnable() {
            @Override public void run() {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
            }
        });
    }

    /** 单张缩略图格：图片 + 序号角标 + 实况标记。 */
    private static View cell(Activity act, final AwemeModel.Item item,
                             final int index, boolean dark, final int total, float d) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = (int) (4 * d);
        lp.rightMargin = (int) (4 * d);
        col.setLayoutParams(lp);

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(PanelKit.placeholder(act, dark, 10));
        int side = (int) ((act.getResources().getDisplayMetrics().widthPixels * 0.86f
                - 2 * 16 * d - (COLS - 1) * 8 * d) / COLS);
        iv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, side));
        col.addView(iv);

        if (item.image != null && !item.image.isEmpty()) {
            PanelKit.loadThumb(iv, item.image, Hosts.current().referer, side);
        }

        TextView tag = new TextView(act);
        StringBuilder sb = new StringBuilder();
        sb.append(index);
        if (item.isLive()) sb.append(" · 实况");
        tag.setText(sb.toString());
        tag.setTextSize(Theme.T_MICRO);
        tag.setTextColor(dark ? Theme.COUI_TEXT2_DARK : Theme.COUI_TEXT2_LIGHT);
        tag.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (4 * d);
        col.addView(tag, tLp);

        return col;
    }

    private static Activity activityOf(Context c) {
        while (c instanceof android.content.ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            Context base = ((android.content.ContextWrapper) c).getBaseContext();
            if (base == c) break;
            c = base;
        }
        return null;
    }
}
