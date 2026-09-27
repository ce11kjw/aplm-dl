package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.store.WardQuery;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 分类（`#标签`）管理面板（v1.60b）。
 *
 * ═══ 设计取舍：为什么不做独立的分类表 ═══
 * 参考实现（yyds）有一张独立的分类表 + 分类管理页，插眼时要手动选分类。
 * 我们**不做表**：分类就是备注里的 `#标签`。理由：
 *   1. **零额外存储**，也不用维护"分类表 ↔ 记录"的关联；
 *   2. 用户写备注时顺手就打上标签，**不需要多一步选择**；
 *   3. yyds 那张表带来的复杂度（分类增删改查 + 记录迁移）远大于收益。
 *
 * 所以这个「管理页」管理的对象就是**已经出现过的标签**：
 *   - 重命名 → 批量改写所有备注里的该标签
 *   - 删除   → 从所有备注里摘掉该标签
 * 两个操作都**只动备注文本**，不删任何插眼记录。
 *
 * ⚠️ 批量操作前一律二次确认，并告知会影响多少条 ——
 * 这类"一次改一片"的操作，用户必须知道范围。
 */
public final class WardTagSheet {

    private static final String TAG = "aplm-dl/wardtag";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WardTagSheet() {}

    public static void show(final Context ctx) {
        show(ctx, null);
    }

    /** @param onChanged 有任何改动后回调（让列表页刷新） */
    public static void show(final Context ctx, final Runnable onChanged) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx, onChanged);
                } catch (Throwable t) {
                    Diag.error("wardTag", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "分类管理打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act, final Runnable onChanged) {
        final float d = act.getResources().getDisplayMetrics().density;
        final boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        final Theme th = Theme.forDark(dark);

        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (10 * d), pad, (int) (12 * d));
        th.applyPanelBg(root, act);

        root.addView(handle(act, dark, d));

        // ---- 标题行 ----
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("分类管理");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(th.text);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView closeBtn = iconBtn(act, th, d, "✕");
        bar.addView(closeBtn);
        root.addView(bar);

        // ---- 说明 ----
        TextView tip = new TextView(act);
        tip.setText("分类就是备注里的 #标签。重命名/删除只改备注文字，不会删掉插眼记录。");
        tip.setTextSize(12);
        tip.setTextColor(th.text3);
        tip.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = (int) (8 * d);
        root.addView(tip, tipLp);

        // ---- 列表 ----
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(act);
        scroll.addView(list);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sLp.topMargin = (int) (12 * d);
        root.addView(scroll, sLp);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);
        Window w = dlg.getWindow();
        Motion.applySheetWindow(act, w, th.bg, false);
        dlg.show();
        Motion.inStaggered(root, w);

        // 供行回调刷新列表。用单元素数组转发，因为回调需要引用自身。
        final Runnable[] refreshRef = new Runnable[1];
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                List<String> tags = WardQuery.tags(act);
                if (tags.isEmpty()) {
                    list.addView(empty(act, th, d));
                    return;
                }
                for (final String t : tags) {
                    list.addView(row(act, th, dark, d, t, refreshRef[0], onChanged));
                }
            }
        };
        refreshRef[0] = refresh;

        // 首屏：标签统计要走 DB，丢后台再回主线程画
        new Thread(new Runnable() {
            @Override public void run() {
                MAIN.post(refreshRef[0]);
            }
        }, "aplm-dl-wardtag").start();

        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(dlg, root, w); }
        });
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



    private static void close(final Dialog dlg, final View root, final Window w) {
        Motion.out(root, null, w, new Runnable() {
            @Override public void run() {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
            }
        });
    }

    // ══════════════════ 行 ══════════════════

    private static View row(final Activity act, final Theme th, final boolean dark,
                            float d, final String tag,
                            final Runnable onChanged, final Runnable outerChanged) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int px = (int) (14 * d), py = (int) (11 * d);
        card.setPadding(px, py, px, py);
        card.setBackground(round(th.surface, 12 * d, th.hair, d));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = (int) (8 * d);
        card.setLayoutParams(cLp);

        TextView name = new TextView(act);
        name.setText("#" + tag);
        name.setTextSize(15);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Theme.ACCENT);
        card.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(smallBtn(act, th, d, "✏️", new View.OnClickListener() {
            @Override public void onClick(View v) { rename(act, th, tag, onChanged, outerChanged); }
        }));
        card.addView(smallBtn(act, th, d, "🗑️", new View.OnClickListener() {
            @Override public void onClick(View v) { remove(act, th, tag, onChanged, outerChanged); }
        }));
        return card;
    }

    /** 重命名：输入新名 → 二次确认（告知影响条数）→ 批量改。 */
    private static void rename(final Activity act, final Theme th, final String tag,
                               final Runnable onChanged, final Runnable outerChanged) {
        int affected = countWith(act, tag);
        final EditText input = new EditText(act);
        input.setText(tag);
        input.setTextSize(15);
        input.setHint("新的分类名");
        input.setTextColor(th.text);
        input.setHintTextColor(th.text3);
        int p = (int) (14 * act.getResources().getDisplayMetrics().density);
        input.setPadding(p, p, p, p);

        new AlertDialog.Builder(act)
                .setTitle("重命名分类")
                .setMessage("将影响 " + affected + " 条插眼的备注")
                .setView(input)
                .setPositiveButton("重命名", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dg, int which) {
                        final String next = input.getText() == null
                                ? "" : input.getText().toString().trim().replace("#", "");
                        if (next.isEmpty()) {
                            DiagUi.toast(act, "新名字不能为空");
                            return;
                        }
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final int n = WardQuery.renameTag(act, tag, next);
                                MAIN.post(new Runnable() {
                                    @Override public void run() {
                                        DiagUi.toast(act, n > 0
                                                ? "已重命名，改动 " + n + " 条" : "没有改动");
                                        if (n > 0 && outerChanged != null) outerChanged.run();
                                        onChanged.run();
                                    }
                                });
                            }
                        }, "aplm-dl-tagrename").start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 删除标签：二次确认后从所有备注里摘掉（不删记录）。 */
    private static void remove(final Activity act, final Theme th, final String tag,
                               final Runnable onChanged, final Runnable outerChanged) {
        final int affected = countWith(act, tag);
        new AlertDialog.Builder(act)
                .setTitle("删除分类 #" + tag)
                .setMessage("将从 " + affected + " 条插眼的备注里移除这个标签。\n插眼记录本身不会被删除。")
                .setPositiveButton("删除标签", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dg, int which) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final int n = WardQuery.removeTag(act, tag);
                                MAIN.post(new Runnable() {
                                    @Override public void run() {
                                        DiagUi.toast(act, n > 0
                                                ? "已移除标签，改动 " + n + " 条" : "没有改动");
                                        if (n > 0 && outerChanged != null) outerChanged.run();
                                        onChanged.run();
                                    }
                                });
                            }
                        }, "aplm-dl-tagremove").start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 有多少条记录的备注里含该标签。 */
    private static int countWith(Activity act, String tag) {
        try {
            int n = 0;
            for (com.aplm123.dl.store.WardEntity e
                    : com.aplm123.dl.store.Ward.dao(act).query()) {
                if (WardQuery.extractTags(e.note).contains(tag)) n++;
            }
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static View empty(Activity act, Theme th, float d) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(0, (int) (50 * d), 0, (int) (50 * d));

        TextView em = new TextView(act);
        em.setText("🏷️");
        em.setTextSize(44);
        em.setAlpha(0.6f);
        em.setGravity(Gravity.CENTER);
        col.addView(em);

        TextView t = new TextView(act);
        t.setText("还没有分类");
        t.setTextSize(15);
        t.setTextColor(th.text2);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (16 * d);
        col.addView(t, tLp);

        TextView s = new TextView(act);
        s.setText("在插眼备注里写 #标签 就会出现在这里");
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

    private static TextView iconBtn(Activity act, Theme th, float d, String glyph) {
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

    private static TextView smallBtn(Activity act, Theme th, float d, String glyph,
                                     View.OnClickListener l) {
        TextView t = new TextView(act);
        t.setText(glyph);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        int s = (int) (30 * d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.leftMargin = (int) (6 * d);
        t.setLayoutParams(lp);
        t.setBackground(round(th.surfaceAlt, 999f, null, d));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    private static View handle(Activity act, boolean dark, float d) {
        View v = new View(act);
        GradientDrawable g = new GradientDrawable();
        // v6.1：改用 Theme token（与 WardListSheet / WardStatsSheet 统一）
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
}
