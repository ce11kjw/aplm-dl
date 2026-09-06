package com.aplm123.dl.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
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
                    TextView tv = new TextView(ctx);
                    tv.setText(shown);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    tv.setTypeface(android.graphics.Typeface.MONOSPACE);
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
                } catch (Throwable t) {
                    // 拿不到窗口时至少把落盘结果告诉用户 —— 文件已经写了
                    XposedBridge.log(TAG + ": dialog failed " + t);
                    toast(ctx, saved.ok() ? ("诊断已存：" + saved.fileName)
                                          : ("诊断弹窗与落盘均失败：" + t));
                }
            }
        });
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
