package com.aplm123.dl.ui.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * 通用单选浮层（★ v6.6 新增）。
 *
 * ===== 为什么需要它 =====
 * 模块里有两组「预设」是代码完整、界面为零的：
 *   · {@link com.aplm123.dl.hooks.RegionPresets} —— 30 个国家，各带自洽的
 *     语言 / 时区 / 代表城市坐标
 *   · {@link com.aplm123.dl.hooks.DeviceProfiles} —— 8 个机型指纹
 *
 * 两个引擎都按 `Settings.K_REGION` / `K_DEVICE_PROFILE` 取值，默认值写死成
 * "US" 和 "pixel_8_pro"。也就是说用户能开「地区伪装」「设备指纹伪装」，
 * 却**永远只能伪装成美国和 Pixel 8 Pro** —— 预设表躺在那里没人用。
 *
 * 与其写两个几乎一样的列表弹窗，不如这一个组件两处复用：
 * 传进去 [{key, label, detail}, ...]，回调交出选中的 key，业务侧自己落盘。
 *
 * ===== 视觉 =====
 * 与模块内其它浮层同一套语言：居中、20dp 圆角、深色卡面、遮罩 0.5、
 * 进场从"稍小 + 透明 + 下移"长出来（GlassKit.enter）。
 * 不用系统 AlertDialog：那套浅色 Holo/Material 底色压在这套玻璃页面上像外挂控件。
 */
public final class OptionPicker {

    /** 选中回调。交出的是所选行的 key（第一列）。 */
    public interface OnPick {
        void picked(String key);
    }

    private OptionPicker() {}

    /**
     * @param items    {key, label, detail}，详情可为 null
     * @param selected 当前选中的 key（用于高亮，可为 null）
     * @param onPick   选中后回调（主线程，已在 dismiss 之后）
     */
    public static void show(Context ctx, String title, String note,
                            List<String[]> items, String selected, final OnPick onPick) {
        if (ctx == null || items == null || items.isEmpty()) return;

        final Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 18);
        root.setPadding(pad, dp(ctx, 16), pad, dp(ctx, 14));
        // 不透明卡面：浮层下面是首页的玻璃卡与光晕，半透明会糊成一片
        root.setBackground(MainActivity.rounded(Palette.CARD_HI, dp(ctx, 20), null, 0));

        TextView t = new TextView(ctx);
        t.setText(title == null ? "选择" : title);
        t.setTextSize(16);
        t.setTextColor(Palette.TEXT_MAIN);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(t);

        if (note != null && note.length() > 0) {
            TextView n = new TextView(ctx);
            n.setText(note);
            n.setTextSize(11);
            n.setTextColor(Palette.TEXT_DIM);
            n.setPadding(0, dp(ctx, 4), 0, dp(ctx, 10));
            root.addView(n);
        } else {
            t.setPadding(0, 0, 0, dp(ctx, 10));
        }

        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);

        for (final String[] row : items) {
            if (row == null || row.length < 2) continue;
            list.addView(item(ctx, row, row[0].equals(selected), dlg, onPick));
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(root);
        Window w = dlg.getWindow();
        if (w != null) {
            // 去掉系统默认的对话框底板，圆角由内容卡自己画
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setGravity(Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);

            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
            int width = screenW - dp(ctx, 48);
            // 30 个国家 × 44dp 会顶穿屏幕，先按内容估高再夹到 70% 屏
            int estimate = dp(ctx, 74) + dp(ctx, 44) * items.size();
            int maxH = (int) (screenH * 0.7f);
            w.setLayout(width, Math.min(estimate, maxH));
        }

        dlg.show();
        GlassKit.enter(root, 0, 10f);
    }

    /** 一行：左 label、右 detail，当前项用主色 + 左侧竖条标记。 */
    private static View item(final Context ctx, final String[] row, boolean chosen,
                             final Dialog dlg, final OnPick onPick) {
        LinearLayout line = new LinearLayout(ctx);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(ctx, 2), dp(ctx, 12), dp(ctx, 2), dp(ctx, 12));

        TextView label = new TextView(ctx);
        label.setText(row[1]);
        label.setTextSize(14);
        label.setTextColor(chosen ? Palette.ACCENT : Palette.TEXT_MAIN);
        label.setTypeface(label.getTypeface(),
                chosen ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        line.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (row.length > 2 && row[2] != null && row[2].length() > 0) {
            TextView detail = new TextView(ctx);
            detail.setText(row[2]);
            detail.setTextSize(11);
            detail.setTextColor(Palette.TEXT_DIM);
            line.addView(detail);
        }

        line.setClickable(true);
        line.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
                if (onPick != null) {
                    try { onPick.picked(row[0]); } catch (Throwable ignored) { }
                }
            }
        });
        // 选中态给一层淡主色底 —— 只靠字色区分，一屏 30 行时容易漏看
        if (chosen) {
            line.setBackground(MainActivity.rounded(
                    GlassKit.withAlpha(Palette.ACCENT, 0.12f), dp(ctx, 8), null, 0));
        }
        return line;
    }

    private static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }
}
