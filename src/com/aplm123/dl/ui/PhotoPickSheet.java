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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeModel;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 「选择照片」面板 —— 缩略图网格。
 *
 * ★ v1.59f 为什么重写：
 *   原实现（AwemeHook.saveCurrentUnified 里）是
 *   `new AlertDialog.Builder(act).setTitle("选择照片").setItems(...)`，
 *   列出的是「照片 1」「照片 2」…「全部」这样的**纯文字条目**。
 *   问题有两个，且都是用户直接反馈的：
 *     1. **盲选** —— 十几张图只给序号，根本不知道哪张是哪张；
 *     2. **风格割裂** —— 系统 AlertDialog 的灰白标题栏与其余浮层面板
 *        完全是两套观感（同一个抱怨在 v1.35 的 DiagUi 上也出现过）。
 *
 * 现在改为：与 VideoInfoSheet / QualitySheet 同一套视觉（居中悬浮卡、
 * 同一组色令牌、同一套 Motion 动效），内容换成**缩略图网格 + 序号角标**，
 * 底部一个「全部下载」。
 *
 * ⚠️ 保留原有交互语义（用户明确要求过）：
 *   - 多图时**先选再存**（原生也是这个流程）
 *   - 支持「全部」
 *   - 选完交给 AwemeHook.saveItems 落盘，本类不碰下载逻辑
 */
public final class PhotoPickSheet {

    private static final String TAG = "aplm-dl/photopick";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 每行几张。3 列在 1080p 竖屏上单格约 100dp，缩略图看得清又不挤。 */
    private static final int COLS = 3;

    private PhotoPickSheet() {}

    /** 选中回调：传入要下载的下标集合（null 表示全部）。 */
    public interface Picker {
        void onPick(List<AwemeModel.Item> chosen);
    }

    /**
     * 弹出选择面板。
     *
     * @param ctx    任意 Context（内部会解析成 Activity）
     * @param items  图集列表；空或 null 时不做任何事
     * @param picker 选中回调。**在 UI 线程回调**，调用方负责丢到后台线程去下。
     */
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
        float d = act.getResources().getDisplayMetrics().density;
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        // ★ v6.1：改走 Theme（原为硬编码，与 VideoInfoSheet/QualitySheet 重复）
        int cTitle = dark ? Theme.COUI_TEXT_DARK  : Theme.COUI_TEXT_LIGHT;
        int cLabel = dark ? Theme.COUI_TEXT3_DARK : Theme.COUI_TEXT3_LIGHT;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (16 * d), pad, (int) (16 * d));
        Theme.forDark(dark).applyPanelBg(root, act);   // ★ v1.59h：统一浮层卡底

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

        TextView count = new TextView(act);
        count.setText(items.size() + " 张");
        count.setTextSize(13);
        count.setTextColor(cLabel);
        bar.addView(count);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- 缩略图网格 ----
        // 用**纵向 LinearLayout 套多行横向 LinearLayout**，不用 GridView：
        // GridView 在宿主 Dialog 里常遇到测量/复用问题，而 14 张的规模
        // 手工排版零成本、行为完全可控。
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
            rowView.addView(cell(act, items.get(i), i + 1, dark, items.size()));
        }
        // 末行不足 COLS 时补空 View，保证每格等宽（否则最后一行会拉宽）
        if (items.size() % COLS != 0 && rowView != null) {
            for (int k = items.size() % COLS; k < COLS; k++) {
                View filler = new View(act);
                LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                        0, 1, 1f);
                filler.setLayoutParams(fLp);
                rowView.addView(filler);
            }
        }

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        // ---- 全部下载 ----
        // 放在滚动区**外**（固定底栏），十几张时不用滚到底才点得到。
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView all = new TextView(act);
        all.setText("全部下载");
        all.setTextSize(15);
        all.setTypeface(Typeface.DEFAULT_BOLD);
        all.setTextColor(Color.WHITE);
        all.setGravity(Gravity.CENTER);
        all.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        GradientDrawable abg = new GradientDrawable();
        abg.setColor(Theme.ACCENT);
        abg.setCornerRadius(14 * d);
        all.setBackground(abg);
        all.setClickable(true);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = (int) (12 * d);
        wrap.addView(all, aLp);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(wrap);
        Window w = dlg.getWindow();
        // ★ v1.59g：模块设置同款窗口皮肤 + 错峰动效。
        // ⚠️ 这里必须用**固定高度**（第四个参数 false）：本面板用 weight=1f
        // 让网格区占满剩余空间、底部按钮固定贴底。WRAP_CONTENT 会让
        // weight 失去参照高度，布局塌成一条。
        Motion.applySheetWindow(act, w, Theme.forDark(dark).bg, false);
        dlg.show();
        Motion.inStaggered(root, w);

        all.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                close(dlg, root, w);
                picker.onPick(items);      // null 语义 = 全部，这里直接给全表
            }
        });

        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            @Override public void onCancel(android.content.DialogInterface d) {
                Motion.out(root, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        });
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                try {
                    root.setAlpha(1f);
                    root.setScaleX(1f);
                    root.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });
    }

    /** 收场：先播退场动画再 dismiss。 */
    private static void close(final Dialog dlg, final View root, final Window w) {
        Motion.out(root, null, w, new Runnable() {
            @Override public void run() {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
            }
        });
    }

    /**
     * 单张缩略图格：图片 + 序号角标 + 实况标记。
     *
     * 点击 = 选这一张（与原来的「照片 N」等价，但现在看得见图）。
     */
    private static View cell(final Activity act, final AwemeModel.Item item,
                             final int index, boolean dark, final int total) {
        float d = act.getResources().getDisplayMetrics().density;

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        // 格间留白：左右各 4dp，形成 8dp 间隙
        lp.leftMargin = (int) (4 * d);
        lp.rightMargin = (int) (4 * d);
        col.setLayoutParams(lp);

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(PanelKit.placeholder(act, dark, 10));
        // 正方形格：用 1:1 固定高度。宽度由 weight 分配。
        int side = (int) ((act.getResources().getDisplayMetrics().widthPixels * 0.86f
                - 2 * 16 * d - (COLS - 1) * 8 * d) / COLS);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, side);
        iv.setLayoutParams(iLp);
        col.addView(iv);

        // 缩略图用**图片地址**加载（图集项本身是缩略图，尺寸已经不大）
        if (item.image != null && !item.image.isEmpty()) {
            PanelKit.loadThumb(iv, item.image, Hosts.current().referer, side);
        }

        // 序号 + 实况标记：叠在图片下方的窄条里，不遮图
        TextView tag = new TextView(act);
        StringBuilder sb = new StringBuilder();
        sb.append(index);
        if (item.isLive()) sb.append(" · 实况");
        tag.setText(sb.toString());
        // v6.1：字号归到 T_MICRO，色值走 Theme
        tag.setTextSize(Theme.T_MICRO);
        tag.setTextColor(dark ? Theme.COUI_TEXT2_DARK : Theme.COUI_TEXT2_LIGHT);
        tag.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (4 * d);
        col.addView(tag, tLp);

        return col;
    }

    /** 从任意 Context 解析 Activity（Dialog 的 View context 是 ContextThemeWrapper）。 */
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
