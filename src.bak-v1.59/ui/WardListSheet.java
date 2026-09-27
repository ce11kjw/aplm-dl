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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;

import de.robv.android.xposed.XposedBridge;

/**
 * 插眼列表面板。
 *
 * 之前 WardDatabase 那套是照 参考实现 复刻的，pickVideo/pickAuthor 也能写库，
 * 但**没有任何界面能看到库里有什么** —— pickListText() 只返回一段纯文本，
 * 从没被调用过。这个面板补上出口。
 *
 * 与 VideoInfoSheet 同构：Dialog + BOTTOM gravity，不往宿主 View 树塞东西。
 */
public final class WardListSheet {
    private static final String TAG = "aplm-dl/ward";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WardListSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx);
                } catch (Throwable t) {
                    Diag.error("wardSheet", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "插眼列表打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act) {
        float d = act.getResources().getDisplayMetrics().density;
        // v1.57-UI：改固定深色。原为「自带白底、不跟随宿主」——
        // 真机反馈里「只有它是白的」，与其余浮层割裂。
        // 宿主面板是深色，内嵌浮层跟随宿主观感才对。
        boolean dark = true;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        // v1.57-UI：内边距统一收紧到 v4.2 标准（左右 18dp / 上 16dp / 下 20dp）。
        // 原来各浮层 18~20dp 不等，观感"卡片太大、四周太空"。
        int pad = (int) (18 * d);
        root.setPadding(pad, (int) (16 * d), pad, (int) (20 * d));
        // v1.57-UI：玻璃拟态。原为纯白底，现改为「白实底 + 玻璃渐变 + 棱线」。
        // 这个面板自带白底、不跟随宿主主题（dark=false），所以玻璃参数
        // 也固定用浅色一套，保持观感一致。
        // v1.57-UI：改回实色精致风（玻璃在宿主浮层功耗偏高）。
        // 这个面板固定浅色，用浅色主题的 card 底。
        root.setBackground(Theme.card(Theme.forDark(false), act, Theme.R_CARD));

        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(0x22000000);
        hbg.setCornerRadius(3 * d);
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams((int) (38 * d), (int) (4 * d));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = (int) (14 * d);
        root.addView(handle, hLp);

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("插眼列表");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(PanelKit.LIGHT_PRIMARY);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final String text = load(act);
        TextView copy = pill(act, "复制");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                DiagUi.copyText(act, text, "插眼列表已复制");
            }
        });
        bar.addView(copy);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView body = new TextView(act);
        body.setText(text);
        body.setTextSize(14);
        body.setTextColor(PanelKit.LIGHT_PRIMARY);
        body.setLineSpacing(0f, 1.3f);
        body.setTextIsSelectable(true);
        body.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = (int) (14 * d);
        root.addView(body, bLp);

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (act.getResources().getDisplayMetrics().heightPixels * 0.7f));
        }
        dlg.show();
    }

    private static String load(Context ctx) {
        try {
            String s = AwemeHook.pickListText(ctx);
            return (s == null || s.trim().isEmpty())
                    ? "（还没有插眼记录）\n\n在分享面板或长按菜单里点「视频插眼」即可添加。"
                    : s;
        } catch (Throwable t) {
            return "读取失败：" + t;
        }
    }

    private static TextView pill(Context ctx, String s) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding((int) (18 * d), (int) (7 * d), (int) (18 * d), (int) (7 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PanelKit.ACCENT);
        bg.setCornerRadius(999f);
        t.setBackground(bg);
        t.setClickable(true);
        return t;
    }
}
