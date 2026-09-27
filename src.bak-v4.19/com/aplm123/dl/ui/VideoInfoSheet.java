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
import com.aplm123.dl.hooks.AwemeModel;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.MusicModel;
import com.aplm123.dl.hooks.StatsModel;

import de.robv.android.xposed.XposedBridge;

/**
 * 作品信息面板。对照 参考实现 双击作品弹出的那个底部卡片：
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
    /** 深浅标志，供行底色判断。原来拿 sBg 与纯白比较，脆弱。 */
    private static boolean sDark;

    private VideoInfoSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        // 打开面板这一刻冻结作品对象。按钮点击时禁止重新走全局 current()，
        // 因为 TikTok 预加载会在面板停留期间改写 lastSeen。
        // v1.77: hooks 回滚到 v1.57 后没有 currentFromPlayId,用 current()。
        // 已知 v1.57 的 bug: 滑到下一条时打开信息卡可能拿到下一条数据。
        // v1.73 信息卡里调的是 saveCurrentUnified(ctx, aweme) 用 snapshot,仍是正确的。
        final Object snapshot = AwemeHook.current();
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx, snapshot);
                } catch (Throwable t) {
                    Diag.error("infoSheet", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "视频信息打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act, final Object aweme) {
        if (aweme == null) {
            DiagUi.toast(act, "还没读到作品数据，滑一下再试");
            return;
        }
        float d = act.getResources().getDisplayMetrics().density;

        // ❌ 原来是贴底 BottomSheet 样式（白底、只有上两角圆、顶部拖拽条）。
        // 用户要的是**居中悬浮卡**（参照图：四角圆角 + 周围留空 + 背景压暗），
        // 贴底样式在深色 TikTok 里还刺眼 —— 白卡是从宿主深色界面上突然弹出的。
        // v1.86：色值改走 Theme（深浅判据仍用 PanelKit，贴近宿主观感）。
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        Theme thDark = Theme.of(act);
        Theme th = (thDark.dark == dark) ? thDark : Theme.forDark(dark);
        sBg     = th.surface;
        sTitle  = th.text;
        sValue  = th.text2;
        sLabel  = th.text3;
        sDiv    = th.hair;
        sDark   = dark;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        root.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (12 * d));
        // v2.00/v2.01：改用磨砂玻璃卡底（表面渐变 + 棱线，去掉原来的裸 GradientDrawable）
        root.setBackground(Theme.floatingCard(th, act, sBg, Theme.R_CARD));

        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(act, "作品信息", 18, sTitle);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView locked = text(act, "已锁定", 12, Color.WHITE);
        locked.setGravity(Gravity.CENTER);
        locked.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
        GradientDrawable lockBg = new GradientDrawable();
        lockBg.setColor(0xff16a34a);
        lockBg.setCornerRadius(999 * d);
        locked.setBackground(lockBg);
        header.addView(locked, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        TextView identity = text(act, "作品 " + AwemeModel.awemeId(aweme), 12, sLabel);
        identity.setMaxLines(1);
        identity.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams idLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        idLp.topMargin = (int) (5 * d);
        root.addView(identity, idLp);
        root.addView(sectionLabel(act, "作品信息"));

        // ---- 作品信息：一个分组容器包住全部行 ----
        //
        // v4.6（做法 A）：行不再裸排在 root 上，统一放进卡片容器。
        // 行与行之间用**内缩**分隔线（原来是从头通到底）。
        LinearLayout infoCard = group(act);
        infoCard.addView(infoRow(act, "发布地址", StatsModel.ipLocationText(aweme)));
        infoCard.addView(dividerIn(act));
        infoCard.addView(infoRow(act, "发布时间", StatsModel.createTimeText(aweme)));
        infoCard.addView(dividerIn(act));
        infoCard.addView(infoRow(act, "视频时长", StatsModel.durationText(aweme)));
        infoCard.addView(dividerIn(act));

        // 四列统计
        LinearLayout stats = new LinearLayout(act);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.diggCount(aweme)), "点赞"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.commentCount(aweme)), "评论"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.collectCount(aweme)), "收藏"));
        stats.addView(statCell(act, StatsModel.countText(StatsModel.shareCount(aweme)), "分享"));
        infoCard.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(infoCard, cardLp(act));

        // ---- 作品保存入口 ----
        final boolean photo = !AwemeModel.images(aweme).isEmpty();
        root.addView(sectionLabel(act, "保存到设备"));
        LinearLayout saveCard = group(act);
        saveCard.addView(actionRow(act, photo ? "保存照片" : "保存视频",
                photo ? "当前作品照片，可选择单张或全部" : "当前作品视频",
                new Runnable() {
            @Override public void run() { AwemeHook.saveCurrentUnified(act); }
        }));
        saveCard.addView(dividerIn(act));
        saveCard.addView(actionRow(act, "保存封面", "当前作品封面", new Runnable() {
            @Override public void run() { AwemeHook.saveCover(act); }
        }));
        saveCard.addView(dividerIn(act));
        saveCard.addView(actionRow(act, "保存音乐", MusicModel.title(aweme), new Runnable() {
            @Override public void run() { AwemeHook.saveMusic(act); }
        }));
        root.addView(saveCard, cardLp(act));

        // ---- 完整文案 ----
        root.addView(sectionLabel(act, "文案"));
        final String desc = nz(AwemeHook.currentDescription());
        TextView body = text(act, desc, 15, sValue);
        body.setLineSpacing(0f, 1.25f);
        body.setTextIsSelectable(true);
        // 悬浮卡高度随内容走（WRAP_CONTENT），不限行的话长文案会把卡撑过整屏。
        // 折到 8 行，点击展开 —— 比"固定高度、短内容留一片空白"好看。
        body.setMaxLines(3);
        body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.setOnClickListener(new View.OnClickListener() {
            boolean expanded;
            @Override public void onClick(View v) {
                expanded = !expanded;
                body.setMaxLines(expanded ? 1000 : 3);
                body.setEllipsize(expanded ? null : android.text.TextUtils.TruncateAt.END);
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = (int) (8 * d);
        root.addView(body, bLp);

        // ---- 复制文案 ----
        TextView copy = new TextView(act);
        copy.setText("复制文案");
        copy.setTextSize(Theme.T_HEAD);
        copy.setTypeface(Typeface.DEFAULT_BOLD);
        copy.setTextColor(Color.WHITE);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0xfffe2c55);
        cbg.setCornerRadius((int) (Theme.R_ROW * d));
        copy.setBackground(cbg);
        copy.setClickable(true);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                DiagUi.copyText(act, desc, "文案已复制");
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = (int) (10 * d);
        root.addView(copy, cpLp);

        // 文案可能很长，整体套滚动
        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        // v2.03：Dialog 构建 + 进出场动画统一走 Motion.panel。
        // anchor 是点开本卡的那个格子 —— 卡片从它位置长出来。
        Motion.panel(act, scroll, 0.84f, 0.78f, AwemeHook.triggerView);
    }

    // ---------- 组件 ----------

    private static View infoRow(Context ctx, String k, String v) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        row.addView(text(ctx, k, 16, sTitle),
                new LinearLayout.LayoutParams((int) (96 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(text(ctx, v, 16, sValue),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 一列统计。数字在上、名称在下，四列等宽。 */
    private static View statCell(Context ctx, String n, String name) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView num = text(ctx, n, 21, sTitle);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        col.addView(num);
        TextView lb = text(ctx, name, 12, sLabel);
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

        // v4.6（做法 A）：去掉行自带的卡底，改为普通行。
        //
        // 原来每一行都是一张独立小卡（底色 #29292f + 描边 + 14 圆角），
        // 于是"保存视频 / 保存封面 / 保存音乐"三张卡叠在一起。
        // 现在跟信息行一样是裸行，由外层分组容器承载面，
        // 行与行之间用内缩分隔线 —— 与模块设置的结构一致。
        row.setPadding(0, (int) (11 * d), 0, (int) (11 * d));

        LinearLayout labels = new LinearLayout(ctx);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(ctx, label, 16, sTitle));
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(ctx, sub, 12, sLabel);
            s.setMaxLines(1);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(s);
        }
        LinearLayout.LayoutParams labelsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelsLp.leftMargin = (int) (4 * d);
        row.addView(labels, labelsLp);

        TextView btn = new TextView(ctx);
        btn.setText("保存");
        btn.setTextSize(Theme.T_CAP);
        btn.setTextColor(Color.WHITE);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding((int) (18 * d), (int) (8 * d), (int) (18 * d), (int) (8 * d));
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
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.leftMargin = (int) (10 * d);
        row.addView(btn, btnLp);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = (int) (8 * d);
        row.setLayoutParams(rowLp);
        return row;
    }

    private static View sectionLabel(Context ctx, String label) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView t = text(ctx, label, 12, sLabel);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        return t;
    }

    private static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(sDiv);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    /** 内缩分隔线：左缩进到文字起点，让线"属于行"而不是"属于面板"。 */
    private static View dividerIn(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        View v = new View(ctx);
        v.setBackgroundColor(sDiv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = (int) (14 * d);
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * 分组容器：一组行共享一个面。
     *
     * 与模块设置（SettingsSheet.card）同一形态 —— 这是 v4.6 做法 A
     * 要达到的"三个界面看起来一样"。
     */
    private static LinearLayout group(Context ctx) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * ctx.getResources().getDisplayMetrics().density);
        c.setPadding(p, (int) (4 * ctx.getResources().getDisplayMetrics().density),
                     p, (int) (4 * ctx.getResources().getDisplayMetrics().density));
        // 分组面：**实色平铺，不是又一层 floatingCard**。
        //
        // 外层 root 已经是 floatingCard（带顶边强调条 + 描边）。
        // 里层再套一层 floatingCard 会出现两条顶边线 + 双重描边，
        // 看起来像卡片贴卡片。
        //
        // 这里用 surfaceAlt 做底 —— 比 root 的 surface 亮一档，
        // 靠这点明度差分组，与模块设置的 card() 同理
        // （SettingsSheet 的 card 也是直接 floatingCard，但它的 root
        //  不是 floatingCard，所以那边没这个问题）。
        GradientDrawable g = new GradientDrawable();
        g.setColor(sDark ? 0xff1f2229 : 0xfff5f5f7);
        g.setCornerRadius((int) (Theme.R_ROW * ctx.getResources().getDisplayMetrics().density));
        c.setBackground(g);
        return c;
    }

    /** 分组容器放到 root 上的外边距。 */
    private static LinearLayout.LayoutParams cardLp(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * ctx.getResources().getDisplayMetrics().density);
        return lp;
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
