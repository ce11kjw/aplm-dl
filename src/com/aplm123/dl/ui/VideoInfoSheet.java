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

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.MusicModel;
import com.aplm123.dl.hooks.StatsModel;

import de.robv.android.xposed.XposedBridge;

/**
 * 视频信息面板。对照 Dyyds 双击作品弹出的那个底部卡片：
 *   视频信息
 *   发布地址  湖南 长沙市
 *   发布时间  2026-09-02 17:26:55
 *   视频时长  9分50秒
 *   [5746 点赞] [500 评论] [475 收藏] [284 分享]
 *   视频信息            [下载]
 *   封面图片  [缩略图]  [下载]
 *   音乐信息            [下载]
 *   <完整文案>
 *   [复制文案]
 *
 * 从底部升起，所以用 Dialog + BOTTOM gravity —— 与 DownloadPanel 同理，
 * 不往宿主 View 树塞东西，避开容器落点问题。
 *
 * ⚠️ 统计数与发布地址的字段名尚未真机实证（见 StatsModel 的注释）。
 * 取不到时显示「-」而不是「0」：两者含义完全不同，
 * 显示 0 会让人以为这条作品真的零点赞。
 */
public final class VideoInfoSheet {
    private static final String TAG = "aplm-dl/info";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private VideoInfoSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx);
                } catch (Throwable t) {
                    Diag.error("infoSheet", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "视频信息打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act) {
        final Object aweme = AwemeHook.current();
        if (aweme == null) {
            DiagUi.toast(act, "还没读到作品数据，滑一下再试");
            return;
        }
        float d = act.getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        root.setPadding(pad, (int) (14 * d), pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xffffffff);
        // 只有上方两角圆 —— 底部贴着屏幕边，圆角会露出黑边
        bg.setCornerRadii(new float[]{20 * d, 20 * d, 20 * d, 20 * d, 0, 0, 0, 0});
        root.setBackground(bg);

        // 顶部小横条，跟宿主 BottomSheet 的视觉语言一致
        View handle = new View(act);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(0x22000000);
        hbg.setCornerRadius(3 * d);
        handle.setBackground(hbg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams((int) (38 * d), (int) (4 * d));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = (int) (14 * d);
        root.addView(handle, hLp);

        TextView title = text(act, "视频信息", 22, 0xff161823);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        // ---- 三行元信息 ----
        root.addView(infoRow(act, "发布地址", StatsModel.ipLocationText(aweme)));
        root.addView(divider(act));
        root.addView(infoRow(act, "发布时间", StatsModel.createTimeText(aweme)));
        root.addView(divider(act));
        root.addView(infoRow(act, "视频时长", StatsModel.durationText(aweme)));
        root.addView(divider(act));

        // ---- 四列统计 ----
        LinearLayout stats = new LinearLayout(act);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.diggCount(aweme)), "点赞"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.commentCount(aweme)), "评论"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.collectCount(aweme)), "收藏"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.shareCount(aweme)), "分享"));
        root.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(divider(act));

        // ---- 三行下载入口 ----
        root.addView(actionRow(act, "视频信息", null, new Runnable() {
            @Override public void run() { AwemeHook.saveCurrent(act); }
        }));
        root.addView(divider(act));
        root.addView(actionRow(act, "封面图片", null, new Runnable() {
            @Override public void run() { AwemeHook.saveCover(act); }
        }));
        root.addView(divider(act));
        root.addView(actionRow(act, "音乐信息", MusicModel.title(aweme), new Runnable() {
            @Override public void run() { AwemeHook.saveMusic(act); }
        }));
        root.addView(divider(act));

        // ---- 完整文案 ----
        final String desc = nz(AwemeHook.currentDescription());
        TextView body = text(act, desc, 15, 0xff161823);
        body.setLineSpacing(0f, 1.25f);
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = (int) (14 * d);
        root.addView(body, bLp);

        // ---- 复制文案 ----
        TextView copy = new TextView(act);
        copy.setText("复制文案");
        copy.setTextSize(17);
        copy.setTypeface(Typeface.DEFAULT_BOLD);
        copy.setTextColor(Color.WHITE);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0xfffe2c55);
        cbg.setCornerRadius(14 * d);
        copy.setBackground(cbg);
        copy.setClickable(true);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                DiagUi.copyText(act, desc, "文案已复制");
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = (int) (18 * d);
        root.addView(copy, cpLp);

        // 文案可能很长，整体套滚动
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
                    (int) (act.getResources().getDisplayMetrics().heightPixels * 0.78f));
        }
        dlg.show();
    }

    // ---------- 组件 ----------

    private static View infoRow(Context ctx, String k, String v) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        row.addView(text(ctx, k, 16, 0xff161823),
                new LinearLayout.LayoutParams((int) (96 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(text(ctx, v, 16, 0xff53545c),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 一列统计。数字在上、名称在下，四列等宽。 */
    private static View statCell(Context ctx, String n, String name) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView num = text(ctx, n, 21, 0xff161823);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        col.addView(num);
        TextView lb = text(ctx, name, 12, 0xff8a8b91);
        lb.setGravity(Gravity.CENTER);
        col.addView(lb);
        col.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return col;
    }

    /** 带右侧红色「下载」按钮的一行。sub 非空时显示为副标题。 */
    private static View actionRow(Context ctx, String label, String sub, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (12 * d), 0, (int) (12 * d));

        LinearLayout labels = new LinearLayout(ctx);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(ctx, label, 16, 0xff161823));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(ctx, sub, 12, 0xff8a8b91);
            s.setMaxLines(1);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(s);
        }
        row.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btn = new TextView(ctx);
        btn.setText("下载");
        btn.setTextSize(14);
        btn.setTextColor(Color.WHITE);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding((int) (22 * d), (int) (8 * d), (int) (22 * d), (int) (8 * d));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(0xfffe2c55);
        bbg.setCornerRadius(8 * d);
        btn.setBackground(bbg);
        btn.setClickable(true);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    action.run();
                } catch (Throwable t) {
                    Diag.error("infoAction", t);
                }
            }
        });
        row.addView(btn);
        return row;
    }

    private static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(0x14000000);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static TextView text(Context ctx, String s, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static String nz(String s) {
        return (s == null || s.isEmpty()) ? "（无文案）" : s;
    }
}
