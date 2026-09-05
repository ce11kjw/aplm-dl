package com.aplm123.dl.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.aplm123.dl.hooks.Diag;

import de.robv.android.xposed.XposedBridge;

/**
 * 诊断的展示层。
 *
 * 单独成类，因为现在有两个入口要用它：悬浮球（单击看、长按复制）和
 * 分享面板长按菜单里的兜底项。原先这两个方法是 SharePanelHook 的 private，
 * 悬浮球没法复用。
 */
public final class DiagUi {
    private static final String TAG = "aplm-dl/diag";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private DiagUi() {}

    /** 弹诊断报告。ctx 必须是 Activity，否则 AlertDialog 加不上窗口。 */
    public static void showReport(final Context ctx) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    new AlertDialog.Builder(ctx)
                        .setTitle("aplm下载 · 运行诊断")
                        .setMessage(Diag.report())
                        .setPositiveButton("关闭", null)
                        .setNeutralButton("复制", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                copyReport(ctx);
                            }
                        })
                        .show();
                } catch (Throwable t) {
                    // 拿不到窗口时退化为 toast，至少让用户知道点到了
                    XposedBridge.log(TAG + ": dialog failed " + t);
                    toast(ctx, "诊断弹窗失败：" + t.getMessage());
                }
            }
        });
    }

    public static void copyReport(Context ctx) {
        try {
            ClipboardManager cm =
                    (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("aplm-dl", Diag.report()));
            toast(ctx, "诊断已复制");
        } catch (Throwable t) {
            toast(ctx, "复制失败：" + t.getMessage());
        }
    }

    public static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    Toast.makeText(ctx, "aplm下载: " + msg, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                    // 宿主 Context 异常时静默 —— toast 失败不该影响主流程
                }
            }
        });
    }
}
