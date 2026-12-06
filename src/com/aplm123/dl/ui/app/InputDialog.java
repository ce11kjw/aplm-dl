package com.aplm123.dl.ui.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 单行文本输入浮层（★ v6.6 新增）。
 *
 * 目前只有「下载子目录」在用，但刻意做成通用件：模块里需要输入的地方
 * （将来的文件名模板、自定义 Referer 之类）不必再各写一套弹窗。
 *
 * 与 {@link OptionPicker} 同一套外壳：居中、20dp 圆角、深色卡面、遮罩 0.5、
 * 从"稍小 + 透明 + 下移"长出来。不用系统 AlertDialog —— 那套浅色底板
 * 压在这页玻璃上像外挂控件，而且 EditText 的默认下划线在深底上几乎看不见。
 */
public final class InputDialog {

    /** 回调。text 已经过调用方自己的校验/清洗。 */
    public interface OnDone {
        void done(String text);
    }

    private InputDialog() {}

    /**
     * @param note    说明文字（可空）
     * @param hint    输入框 placeholder
     * @param initial 初值
     * @param maxLen  最大长度（按字符计，超出的输入直接拦掉）
     */
    public static void show(final Context ctx, String title, String note,
                            String hint, String initial, int maxLen, final OnDone onDone) {
        if (ctx == null) return;

        final Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 18);
        root.setPadding(pad, dp(ctx, 16), pad, dp(ctx, 12));
        // 不透明卡面：下面是页面的玻璃卡与光晕，半透明会糊成一片
        root.setBackground(MainActivity.rounded(Palette.CARD_HI, dp(ctx, 20), null, 0));

        TextView t = new TextView(ctx);
        t.setText(title == null ? "输入" : title);
        t.setTextSize(16);
        t.setTextColor(Palette.TEXT_MAIN);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(t);

        if (note != null && note.length() > 0) {
            TextView n = new TextView(ctx);
            n.setText(note);
            n.setTextSize(11);
            n.setTextColor(Palette.TEXT_DIM);
            n.setPadding(0, dp(ctx, 4), 0, dp(ctx, 12));
            root.addView(n);
        } else {
            t.setPadding(0, 0, 0, dp(ctx, 12));
        }

        final EditText et = new EditText(ctx);
        et.setSingleLine(true);
        // 键盘右下角显示"完成"而不是换行符 —— 单行输入框上换行没有意义
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setText(initial == null ? "" : initial);
        et.setHint(hint == null ? "" : hint);
        et.setTextSize(15);
        et.setTextColor(Palette.TEXT_MAIN);
        et.setHintTextColor(Palette.TEXT_DIM);
        if (maxLen > 0) {
            et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        }
        // 深底上默认的下划线几乎看不见，换成一块淡白底
        et.setBackground(MainActivity.rounded(
                GlassKit.withAlpha(0xffffffff, 0.08f), dp(ctx, 10), null, 0));
        et.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));
        root.addView(et, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 按钮行：取消（灰）在左，确定（主色）在右 —— 与系统对话框的
        // "确定的视觉权重更高"一致，但颜色跟着本页的 Palette 走
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(ctx, 10), 0, 0);

        TextView cancel = new TextView(ctx);
        cancel.setText("取消");
        cancel.setTextSize(14);
        cancel.setTextColor(Palette.TEXT_SUB);
        cancel.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));
        cancel.setClickable(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
            }
        });
        bar.addView(cancel);

        View gap = new View(ctx);
        bar.addView(gap, new LinearLayout.LayoutParams(0, dp(ctx, 1), 1f));

        // 回车 = 确定。单行输入框上摆一个"确定"却要用户去点，
        // 是移动端最常见的一处多余操作。
        et.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(android.widget.TextView v, int actionId,
                                                    android.view.KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_DONE
                        || (e != null && e.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    commit(dlg, et, onDone);
                    return true;
                }
                return false;
            }
        });

        TextView ok = new TextView(ctx);
        ok.setText("确定");
        ok.setTextSize(14);
        ok.setTextColor(Palette.ACCENT);
        ok.setTypeface(ok.getTypeface(), android.graphics.Typeface.BOLD);
        ok.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
        ok.setClickable(true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                commit(dlg, et, onDone);
            }
        });
        bar.addView(ok);

        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(root);

        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setGravity(Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);
            // 键盘弹起时把内容顶上去，别让输入框被盖住；同时打开就弹键盘。
            // 两个 flag 必须一次设完 —— setSoftInputMode 是覆盖不是合并，
            // 分两次调用会把 ADJUST_RESIZE 冲掉。
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(screenW - dp(ctx, 48), WindowManager.LayoutParams.WRAP_CONTENT);
        }

        dlg.show();
        // 打开即聚焦并弹键盘：这个弹窗唯一的目的就是输入，
        // 再让用户点一下输入框纯属多余
        try { et.requestFocus(); } catch (Throwable ignored) { }
        GlassKit.enter(root, 0, 10f);
    }

    /** 提交：先关窗再回调 —— 回调里可能又弹一个浮层，顺序反了会闪一下。 */
    private static void commit(Dialog dlg, EditText et, OnDone onDone) {
        String text = et.getText() == null ? "" : et.getText().toString();
        try { dlg.dismiss(); } catch (Throwable ignored) { }
        if (onDone != null) {
            try { onDone.done(text); } catch (Throwable ignored) { }
        }
    }

    private static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }
}
