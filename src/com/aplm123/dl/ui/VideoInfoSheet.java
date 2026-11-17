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

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.MusicModel;
import com.aplm123.dl.hooks.StatsModel;
import com.aplm123.dl.util.Media;

import de.robv.android.xposed.XposedBridge;

/**
 * 视频信息面板。对照 参考实现 双击作品弹出的那个底部卡片：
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

    // 一次 build 的调色板。helpers 是 static 的，传参要一路穿过四层 ——
    // 收进字段省得签名全改。UI 单线程，这里没有并发问题。
    private static int sBg, sTitle, sValue, sLabel, sDiv;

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

        // ❌ 原来是贴底 BottomSheet 样式（白底、只有上两角圆、顶部拖拽条）。
        // 用户要的是**居中悬浮卡**（参照图：四角圆角 + 周围留空 + 背景压暗），
        // 贴底样式在深色 TikTok 里还刺眼 —— 白卡是从宿主深色界面上突然弹出的。
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        // ★ v6.1：这五个色原本是本文件就地硬编码的局部调色板（与 QualitySheet
        // / PhotoPickSheet 三处复制粘贴了同一组值）。现统一改走 Theme ——
        // 换肤只改 Theme 一处，三个面板同时生效，不会再各飘各的。
        sBg     = dark ? Theme.COUI_SURFACE_DARK  : Theme.COUI_SURFACE_LIGHT;
        sTitle  = dark ? Theme.COUI_TEXT_DARK     : Theme.COUI_TEXT_LIGHT;
        sValue  = dark ? Theme.COUI_TEXT2_DARK    : Theme.COUI_TEXT2_LIGHT;
        sLabel  = dark ? Theme.COUI_TEXT3_DARK    : Theme.COUI_TEXT3_LIGHT;
        sDiv    = dark ? Theme.COUI_HAIR_DARK     : Theme.COUI_HAIR_LIGHT;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        // v1.57-UI：内边距统一收紧到 v4.2 标准（左右 18dp / 上 16dp / 下 20dp）。
        // 原来各浮层 18~20dp 不等，观感"卡片太大、四周太空"。
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (13 * d), pad, (int) (16 * d));
        // v1.57-UI：改回**实色精致风**（Emil/Apple 原则：层次靠材质分层，
        // 不靠描边与半透明）。玻璃在宿主浮层上功耗偏高，且宿主面板
        // 底色不可控，实色反而更干净。
        Theme.forDark(dark).applyPanelBg(root, act);   // ★ v1.59h：统一浮层卡底

        TextView title = text(act, "视频信息", Theme.T_DISPLAY, sTitle);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        // ---- 元信息 ----
        // ★ v6.3（C5）：补上「作者」与「播放量」。
        // 原本只有地址/时间/时长 —— 看不出这是谁发的、红不红。
        String authorName = "-";
        try {
            Object au = com.aplm123.dl.hooks.UserModel.of(aweme);
            if (au != null) {
                String nick = com.aplm123.dl.hooks.UserModel.nickname(au);
                if (nick != null && !nick.isEmpty()) authorName = nick;
            }
        } catch (Throwable ignored) { }
        root.addView(infoRow(act, "作者", authorName));
        root.addView(divider(act));
        root.addView(infoRow(act, "播放量",
                StatsModel.countText(StatsModel.playCount(aweme))));
        root.addView(divider(act));
        root.addView(infoRow(act, "发布地址", StatsModel.ipLocationText(aweme)));
        root.addView(divider(act));
        root.addView(infoRow(act, "发布时间", StatsModel.createTimeText(aweme)));
        root.addView(divider(act));
        root.addView(infoRow(act, "视频时长", StatsModel.durationText(aweme)));
        root.addView(divider(act));

        // ---- 四列统计 ----
        LinearLayout stats = new LinearLayout(act);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        // ★ v1.59 紧凑化：14→10dp
        stats.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.diggCount(aweme)), "点赞"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.commentCount(aweme)), "评论"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.collectCount(aweme)), "收藏"));
        // ★ v6.3（C5）：第四列由「分享」换为「播放」。
        // 分享数对下载场景几乎无意义，而播放量是用户判断要不要存的主要依据。
        stats.addView(statCell(act, StatsModel.countText(StatsModel.playCount(aweme)), "播放"));
        root.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(divider(act));

        // ---- 三行下载入口 ----
        // ★ v1.59c：前两行左侧加略图（用户要求）。
        // 「视频信息」= 视频首帧位图地址；「封面图片」= 封面图地址。
        // 地址在 UI 线程同步取（都是反射读已有字段，很快），
        // 真正的网络下载在 thumb() 内部异步做。
        final String coverU = AwemeHook.coverUrl(aweme);
        final String videoU = AwemeHook.currentVideoUrl(act);
        root.addView(actionRow(act, "视频信息", null, videoU, dark, new Runnable() {
            @Override public void run() { AwemeHook.saveCurrent(act, aweme); }
        }));
        root.addView(divider(act));
        root.addView(actionRow(act, "封面图片", null, coverU, dark, new Runnable() {
            @Override public void run() { AwemeHook.saveCover(act); }
        }));
        root.addView(divider(act));
        root.addView(actionRow(act, "音乐信息", MusicModel.title(aweme), null, dark, new Runnable() {
            @Override public void run() { AwemeHook.saveMusic(act); }
        }));
        root.addView(divider(act));

        // ---- 完整文案 ----
        final String desc = nz(AwemeHook.currentDescription());
        TextView body = text(act, desc, Theme.T_BODY, sValue);
        body.setLineSpacing(0f, 1.2f);
        body.setTextIsSelectable(true);
        // 悬浮卡高度随内容走（WRAP_CONTENT），不限行的话长文案会把卡撑过整屏。
        // ★ v1.59 紧凑化：折到 4 行（原 8 行）—— 用户反馈"卡片太长"。
        // 4 行足够看出内容，看不全点一下展开。
        body.setMaxLines(4);
        body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.setOnClickListener(new View.OnClickListener() {
            boolean expanded;
            @Override public void onClick(View v) {
                expanded = !expanded;
                body.setMaxLines(expanded ? 1000 : 4);
                body.setEllipsize(expanded ? null : android.text.TextUtils.TruncateAt.END);
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = (int) (10 * d);
        root.addView(body, bLp);

        // ---- 复制文案 ----
        TextView copy = new TextView(act);
        copy.setText("复制文案");
        copy.setTextSize(15);
        copy.setTypeface(Typeface.DEFAULT_BOLD);
        copy.setTextColor(Color.WHITE);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, (int) (11 * d), 0, (int) (11 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Theme.ACCENT);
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
        cpLp.topMargin = (int) (12 * d);
        root.addView(copy, cpLp);

        // 文案可能很长，整体套滚动
        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        // ★ v1.59g：改用「模块设置」那套窗口皮肤 + 动效（原样复用，不再自造）
        Motion.applySheetWindow(act, w, Theme.forDark(dark).bg);
        dlg.show();
        Motion.inStaggered(root, w);

        // ★ v1.59b：点卡片外的悬空处收起（用户要求）。
        //
        // 为什么不能只给 scroll 挂 onClick：窗口是 WRAP_CONTENT，
        // **窗口本身就等于卡片大小**，ScrollView 没有任何"卡片之外"的空白，
        // 那个 onClick 永远不会被触发。卡片外的压暗区属于系统窗口，
        // 点击不会传进来。
        //
        // 正确做法：用 setCanceledOnTouchOutside(true) —— 这正是它存在的意义，
        // 系统会在判定"点击落在窗口外"时触发 onCancel，
        // 而我们把它接到 Motion.out 上，先播收拢动画再真正 dismiss。
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            @Override public void onCancel(android.content.DialogInterface d) {
                // 动画播完再真正移除窗口，否则会先消失再动，很突兀。
                Motion.out(root, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        });
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                // dialog 已被系统关掉，把动画态复位，避免视图被复用时有残留。
                try {
                    root.setAlpha(1f);
                    root.setScaleX(1f);
                    root.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });
    }

    // ---------- 组件 ----------

    /**
     * ★ v1.59c：网络图略图。用于「视频信息」「封面图片」两行的左侧小图。
     * ★ v1.59f：实际加载逻辑移到 PanelKit.loadThumb（与照片选择网格共用），
     *   这里只负责搭 View 与占位块。
     */
    private static View thumb(Context ctx, String url, boolean dark, int sizeDp) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int size = (int) (sizeDp * d);

        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(PanelKit.placeholder(ctx, dark, 10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.rightMargin = (int) (10 * d);
        iv.setLayoutParams(lp);

        if (url != null && !url.isEmpty()) {
            PanelKit.loadThumb(iv, url, com.aplm123.dl.hooks.Hosts.current().referer, size);
        }
        return iv;
    }

    private static View infoRow(Context ctx, String k, String v) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        // ★ v1.59 紧凑化：行内上下留白 14→10dp，标签列 96→84dp。
        // 用户反馈"卡片太长"，这里三行元信息各减 8dp、统计行减 8dp、
        // 下载入口三行各减 4dp，累计约省下 60dp（≈ 8% 屏高）。
        row.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        row.addView(text(ctx, k, Theme.T_BODY, sTitle),
                new LinearLayout.LayoutParams((int) (84 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(text(ctx, v, Theme.T_BODY, sValue),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 一列统计。数字在上、名称在下，四列等宽。 */
    private static View statCell(Context ctx, String n, String name) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        // ★ v1.59 紧凑化：数字 21→19sp、名称 12→11sp
        TextView num = text(ctx, n, Theme.T_HEAD, sTitle);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        col.addView(num);
        TextView lb = text(ctx, name, Theme.T_MICRO, sLabel);
        lb.setGravity(Gravity.CENTER);
        col.addView(lb);
        col.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return col;
    }

    /**
     * 带右侧红色「下载」按钮的一行。sub 非空时显示为副标题。
     *
     * ★ v1.59c：新增 thumbUrl/dark 两个参数 —— thumbUrl 非空时在行首放一个略图。
     * 略图尺寸固定，加载失败保持占位块，行高不会跳。
     */
    private static View actionRow(Context ctx, String label, String sub, String thumbUrl,
                                  boolean dark, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // ★ v1.59 紧凑化：12→8dp，三行共省 24dp
        row.setPadding(0, (int) (8 * d), 0, (int) (8 * d));

        // ★ v1.59c：行首略图（有地址才放）
        if (thumbUrl != null && !thumbUrl.isEmpty()) {
            row.addView(thumb(ctx, thumbUrl, dark, 44));
        }

        LinearLayout labels = new LinearLayout(ctx);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(ctx, label, Theme.T_BODY, sTitle));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(ctx, sub, Theme.T_MICRO, sLabel);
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
        bbg.setColor(Theme.ACCENT);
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
        v.setBackgroundColor(sDiv);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static TextView text(Context ctx, String s, float sp, int color) {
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
