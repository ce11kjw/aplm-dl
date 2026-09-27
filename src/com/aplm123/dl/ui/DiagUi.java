package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.util.DiagLog;

import de.robv.android.xposed.XposedBridge;

/**
 * 诊断的展示层。
 *
 * 单独成类，因为有两个入口要用：悬浮球（单击看、长按复制）和分享面板长按菜单。
 * 原先这两个方法是 SharePanelHook 的 private，悬浮球没法复用。
 *
 * 点击即落盘 —— 排查时最需要的是"把文件发过来"，而不是让用户在弹窗里滚动截图。
 * 报告内容与落盘内容完全一致，避免"我看到的和你收到的不一样"。
 */
public final class DiagUi {
    private static final String TAG = "aplm-dl/diag";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private DiagUi() {}

    /**
     * 生成完整报告 → 落盘 → 弹窗展示（含文件路径）。
     *
     * 报告用等宽字体的自定义 TextView 而非 setMessage：内容有十节、
     * 上百行，AlertDialog 默认的 message 不滚动，超出屏幕的部分直接看不到。
     */
    public static void showReport(final Context ctx) {
        final String content;
        final DiagLog.Result saved;
        try {
            content = Diag.report(ctx);
            saved = DiagLog.write(ctx, Diag.host, content);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": report failed " + t);
            toast(ctx, "生成诊断失败：" + t);
            return;
        }

        final String shown = content + "\n"
                + "================================================\n"
                + saved.describe() + "\n";

        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    // v1.35：系统 AlertDialog（灰白标题栏）与其余悬浮卡不协调，
                    // 改成同一套居中悬浮卡。非 Activity 场景保留旧弹窗兜底。
                    if (ctx instanceof Activity) {
                        showCard((Activity) ctx, shown, saved);
                    } else {
                        legacyDialog(ctx, shown);
                    }
                } catch (Throwable t) {
                    // 拿不到窗口时至少把落盘结果告诉用户 —— 文件已经写了
                    XposedBridge.log(TAG + ": dialog failed " + t);
                    toast(ctx, saved.ok() ? ("诊断已存：" + saved.fileName)
                                          : ("诊断弹窗与落盘均失败：" + t));
                }
            }
        });
    }

    /** 悬浮卡版报告页：标题+✕ / 落盘信息 / 等宽滚动体 / 复制全文+关闭。 */
    private static void showCard(final Activity act, final String shown,
                                 final DiagLog.Result saved) {
        float d = act.getResources().getDisplayMetrics().density;
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        int cBg    = Theme.forDark(dark).bg;   // ★ v1.59h：与内容卡底统一
        int cTitle = dark ? PanelKit.DARK_PRIMARY : PanelKit.LIGHT_PRIMARY;
        int cBody  = dark ? Theme.COUI_TEXT2_DARK : Theme.COUI_TEXT2_LIGHT;
        int cSub   = dark ? PanelKit.DARK_SECOND : PanelKit.LIGHT_SECOND;
        int cDiv   = dark ? Theme.COUI_HAIR_DARK : Theme.COUI_HAIR_LIGHT;

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * d);
        card.setPadding(pad, (int) (16 * d), pad, pad);
        // ★ v1.59h：统一浮层卡底（实色面 + 顶边品牌条 + 1px 描边）
        Theme.forDark(dark).applyPanelBg(card, act);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("运行诊断");
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cTitle);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView x = new TextView(act);
        x.setText("✕");
        x.setTextSize(16);
        x.setTextColor(cSub);
        x.setPadding((int) (10 * d), (int) (4 * d), 0, (int) (4 * d));
        x.setClickable(true);
        head.addView(x);
        card.addView(head);

        TextView sub = new TextView(act);
        sub.setText(saved.describe());
        sub.setTextSize(12);
        sub.setTextColor(cSub);
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int) (4 * d);
        card.addView(sub, subLp);

        TextView tv = new TextView(act);
        tv.setText(shown);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(cBody);
        tv.setTextIsSelectable(true);
        tv.setMovementMethod(new ScrollingMovementMethod());
        int tpad = (int) (12 * d);
        tv.setPadding(tpad, tpad, tpad, tpad);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(dark ? Theme.COUI_HAIR_DARK : Theme.COUI_HAIR_LIGHT);
        tbg.setCornerRadius(12 * d);
        tv.setBackground(tbg);
        ScrollView sv = new ScrollView(act);
        sv.addView(tv);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (400 * d));
        svLp.topMargin = (int) (10 * d);
        card.addView(sv, svLp);

        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams footLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footLp.topMargin = (int) (14 * d);
        card.addView(foot, footLp);

        TextView copyBtn = new TextView(act);
        copyBtn.setText("复制全文");
        copyBtn.setTextSize(15);
        copyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        copyBtn.setTextColor(0xffffffff);
        copyBtn.setGravity(Gravity.CENTER);
        copyBtn.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(PanelKit.ACCENT);
        cbg.setCornerRadius(14 * d);
        copyBtn.setBackground(cbg);
        copyBtn.setClickable(true);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copy(act, shown); }
        });
        foot.addView(copyBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(act);
        closeBtn.setText("关闭");
        closeBtn.setTextSize(15);
        closeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        closeBtn.setTextColor(cBody);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        GradientDrawable gbg = new GradientDrawable();
        gbg.setColor(0x00000000);
        gbg.setStroke((int) Math.max(1, d), cDiv);
        gbg.setCornerRadius(14 * d);
        closeBtn.setBackground(gbg);
        closeBtn.setClickable(true);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clLp.leftMargin = (int) (10 * d);
        foot.addView(closeBtn, clLp);

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(card);
        Window w = dlg.getWindow();
        // ★ v1.59g：模块设置同款窗口皮肤 + 错峰动效
        Motion.applySheetWindow(act, w, cBg);
        View.OnClickListener close = new View.OnClickListener() {
            @Override public void onClick(View v) {
                // ★ v1.59f：退场也走动效（原来直接 dismiss，生硬）
                Motion.out(card, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        };
        x.setOnClickListener(close);
        closeBtn.setOnClickListener(close);
        dlg.show();
        // ★ v1.59f：入场/退场动效
        Motion.inStaggered(card, w);
        // 点外部收起
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            @Override public void onCancel(android.content.DialogInterface d) {
                Motion.out(card, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        });
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                try {
                    card.setAlpha(1f);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });
    }

    /** 非 Activity 场景的兜底弹窗（原实现）。 */
    private static void legacyDialog(final Context ctx, final String shown) {
        TextView tv = new TextView(ctx);
        tv.setText(shown);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setMovementMethod(new ScrollingMovementMethod());
        int pad = (int) (16 * ctx.getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);

        ScrollView sv = new ScrollView(ctx);
        sv.addView(tv);

        new AlertDialog.Builder(ctx)
            .setTitle("aplm下载 · 运行诊断")
            .setView(sv)
            .setPositiveButton("关闭", null)
            .setNeutralButton("复制", new android.content.DialogInterface.OnClickListener() {
                @Override public void onClick(android.content.DialogInterface d, int w) {
                    copy(ctx, shown);
                }
            })
            .show();
    }

    /** 长按悬浮球走这里：生成 + 落盘 + 复制，不弹窗。 */
    public static void copyReport(Context ctx) {
        try {
            String content = Diag.report(ctx);
            DiagLog.Result saved = DiagLog.write(ctx, Diag.host, content);
            copy(ctx, content);
            if (saved.ok()) {
                toast(ctx, "诊断已复制，并存到 "
                        + (saved.publicPath != null ? saved.publicPath : saved.fileName));
            } else {
                toast(ctx, "诊断已复制（落盘失败：" + saved.error + "）");
            }
        } catch (Throwable t) {
            toast(ctx, "复制失败：" + t);
        }
    }

    /** 复制任意文本。给「复制文案」这类场景用，与诊断复制区分开。 */
    public static void copyText(Context ctx, String text, String toastMsg) {
        if (text == null || text.isEmpty()) {
            toast(ctx, "没有可复制的内容");
            return;
        }
        copy(ctx, text);
        toast(ctx, toastMsg == null ? "已复制" : toastMsg);
    }

    private static void copy(Context ctx, String text) {
        try {
            ClipboardManager cm =
                    (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("aplm-dl", text));
        } catch (Throwable t) {
            toast(ctx, "写剪贴板失败：" + t.getMessage());
        }
    }

    public static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    Toast.makeText(ctx, "aplm下载: " + msg, Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                    // 宿主 Context 异常时静默 —— toast 失败不该影响主流程
                }
            }
        });
    }
}
