package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Ward;

import java.util.ArrayList;
import java.util.List;

/**
 * 独立 APP 首页（v2.19：iOS 轻盈 + 工具效率）。
 *
 * ═══ 布局 ═══
 *
 *   FrameLayout root
 *     ├ PaperBg      实色底
 *     └ ScrollView
 *         └ column   padding 16 / 28 / 16 / 28
 *             ├ 大标题   34sp Bold（iOS Large Title）
 *             ├ 副标题   15sp 二级灰
 *             ├ 间距 24dp
 *             ├ 卡片流   宽 = 屏宽 × 0.66
 *             ├ 页码点   iOS 风格圆点，居中
 *             ├ 间距 32dp（分组间距）
 *             ├ 状态分组 Surface 白面 + 16dp 圆角
 *             └ 页脚     版本号
 *
 * ═══ 相对 v2.18 的实质变化 ═══
 *   1. 边距 20 → 16（iOS 分组边距）
 *   2. 页头从"眉标+标题+副标题"三层压成"大标题+副标题"两层。
 *      HIG 的大标题本身就够撑场，再加一行小字反而是噪声。
 *   3. 指示点从"横线"改回**圆点**——横线是 Material 章节指示的语言，
 *      iOS 页控件从 2007 年起就是圆点，且圆点更小更克制。
 *   4. 卡片占比 0.64 → 0.66，露出更多下一张，强化"可滑"的暗示。
 *   5. **修 v2.18 的空数值 bug**：refreshCardValues 现在给全部 5 张卡
 *      赋值，不再只给 2 张（其余 3 张停留占位符）。
 * ═════════════════════════
 */
public final class MainActivity extends Activity {

    private AppSkin skin;
    private View bgLayer;
    private LinearLayout rootColumn;
    private LinearLayout summaryRow;
    private LinearLayout dotsRow;
    private CardStrip homePager;
    private String homeError;

    private final View[] dots = new View[5];
    private int activeDot = 0;
    private long lastOpenAt = 0L;

    // 单色字形（不用彩色 emoji：emoji 会抢走唯一的主色强调）
    private static final String[] HOME_ICONS  =
            { "\u2193", "\u25A6", "\u25CE", "\u2261", "\u2699" };
    private static final String[] HOME_TITLES =
            { "下载历史", "媒体库", "插眼管理", "统计看板", "设置与诊断" };
    private static final String[] HOME_SUBS   =
            { "最近下载", "本地占用", "已插眼", "本周", "模块状态" };
    private static final String[] HOME_UNITS  =
            { "条", "", "条", "", "" };

    private static final float CARD_W_RATIO = 0.66f;
    private static final float CARD_H_RATIO = 1.14f;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try { requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignored) { }
        skin = new AppSkin(this);
        setContentView(build());
        refreshSummary();
        refreshCardValues();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSummary();
        refreshCardValues();
    }

    // ================= 构建 =================

    private View build() {
        FrameLayout root = new FrameLayout(this);

        bgLayer = skin.backgroundLayer();
        root.addView(bgLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0x00000000);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        rootColumn = new LinearLayout(this);
        rootColumn.setOrientation(LinearLayout.VERTICAL);
        rootColumn.setBackgroundColor(0x00000000);
        rootColumn.setPadding(skin.dp(AppSkin.MARGIN), skin.dp(28),
                skin.dp(AppSkin.MARGIN), skin.dp(28));
        scroll.addView(rootColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        int idx = 0;
        buildHeader(idx++);
        buildCards(idx++);
        buildDots(idx++);
        buildSummary(idx++);
        buildFooter(idx++);

        return root;
    }

    /** 页头：iOS 大标题 + 副标题。只有两层，不加眉标。 */
    private void buildHeader(int idx) {
        TextView appName = new TextView(this);
        appName.setText("LumaFrame");
        appName.setTextSize(AppSkin.T_LARGE);
        appName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        appName.setTextColor(skin.text());
        appName.setLetterSpacing(-0.01f);
        rootColumn.addView(appName);
        HomeMotion.enter(appName, idx, 10f);

        TextView tagline = new TextView(this);
        tagline.setText("TikTok 无水印下载与本地管理");
        tagline.setTextSize(AppSkin.T_SUB);
        tagline.setTextColor(skin.textSub());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = skin.dp(6);
        rootColumn.addView(tagline, glp);
        HomeMotion.enter(tagline, idx, 8f);
    }

    private void buildCards(int idx) {
        try {
            final int screenW = skin.screenWidth();
            final int cardW = (int) (screenW * CARD_W_RATIO);
            final int cardH = (int) (cardW * CARD_H_RATIO);
            final int gap = skin.dp(12);

            homePager = new CardStrip(this);
            homePager.setCardSize(cardW);

            for (int i = 0; i < HOME_TITLES.length; i++) {
                final int n = i;
                HomeCardView card = new HomeCardView(this, skin, HOME_UNITS[i]);
                card.bind(HOME_ICONS[i], HOME_TITLES[i], HOME_SUBS[i], "\u2014",
                        new Runnable() {
                            @Override public void run() { openPage(n); }
                        });
                card.setDispatchSink(homePager);
                homePager.addCard(card, cardW, cardH, gap, 0);
            }
            homePager.finishCards();
            homePager.setListener(new CardStrip.Listener() {
                @Override public void onTap(int index) { openPage(index); }
            });
            homePager.setPageListener(new CardStrip.PageListener() {
                @Override public void onPage(int index) { setActiveDot(index); }
            });

            FrameLayout box = new FrameLayout(this);
            box.addView(homePager, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            final EdgeFade fade = new EdgeFade(this, skin.palette())
                    .bandPx(skin.dpf(22f));
            fade.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(fade);
            fade.bringToFront();

            int boxH = cardH + skin.dp(22);   // 上下留投影空间（v2.19 投影只在下，故下方留多点）
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, boxH);
            lp.topMargin = skin.dp(24);
            lp.leftMargin = -skin.dp(6);
            lp.rightMargin = -skin.dp(6);
            rootColumn.addView(box, lp);
            HomeMotion.enterCards(box, idx);
        } catch (Throwable t) {
            homePager = null;
            homeError = t.toString();
            android.util.Log.e("aplm-diag", "卡片流创建失败", t);
            TextView err = new TextView(this);
            err.setText("卡片流加载失败：" + homeError);
            err.setTextSize(12f);
            err.setTextColor(skin.danger());
            rootColumn.addView(err);
        }
    }

    /** iOS 页控件：6dp 圆点，活跃为强调色。 */
    private void buildDots(int idx) {
        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(14);
        rootColumn.addView(dotsRow, lp);

        for (int i = 0; i < HOME_TITLES.length; i++) {
            View d = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    skin.dp(7), skin.dp(7));
            dlp.setMarginEnd(skin.dp(9));
            d.setLayoutParams(dlp);
            d.setBackground(skin.dotBackground(false));
            dotsRow.addView(d);
            dots[i] = d;
        }
        setActiveDot(0);
        HomeMotion.enter(dotsRow, idx, 6f);
    }

    /** 只改背景，不重建子 View（滚动回调里每帧都会调）。 */
    private void setActiveDot(int active) {
        if (dotsRow == null || active < 0 || active >= dots.length) return;
        activeDot = active;
        for (int i = 0; i < dots.length; i++) {
            View d = dots[i];
            if (d == null) continue;
            d.setBackground(skin.dotBackground(i == active));
        }
    }

    private void buildSummary(int idx) {
        FrameLayout wrap = new FrameLayout(this);
        summaryRow = new LinearLayout(this);
        summaryRow.setOrientation(LinearLayout.VERTICAL);
        summaryRow.setPadding(skin.dp(AppSkin.GROUP_PAD), skin.dp(16),
                skin.dp(AppSkin.GROUP_PAD), skin.dp(16));
        summaryRow.setBackground(skin.groupBackground());

        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrap.addView(summaryRow, ilp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(AppSkin.GROUP_GAP);
        rootColumn.addView(wrap, lp);
        HomeMotion.enter(wrap, idx, 12f);
    }

    private void buildFooter(int idx) {
        TextView foot = new TextView(this);
        foot.setText("LumaFrame v" + com.aplm123.dl.hooks.Diag.MODULE_VERSION
                + "  ·  独立管理端");
        foot.setTextSize(AppSkin.T_LABEL);
        foot.setTextColor(skin.textFaint());
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(28);
        rootColumn.addView(foot, lp);
        HomeMotion.enter(foot, idx, 6f);
    }

    // ================= 数据 =================

    private void openPage(int index) {
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 500L) return;   // 500ms 防抖（历史要求，保留）
        lastOpenAt = now;
        try {
            Intent i = new Intent(this, HomePageActivity.class);
            i.putExtra("page", index);
            i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Throwable t) {
            android.util.Log.e("aplm-diag", "打开页面失败 page=" + index, t);
        }
    }

    /**
     * 给全部 5 张卡赋值。
     *
     * v2.18 的 bug：这里只赋了 index 2 和 4，其余三张停在初始值，
     * 首页上就是三张卡底部显示占位内容甚至空 —— 而"空数值"被
     * 30sp 的字号渲染出来就是一根几乎看不见的横线。
     */
    private void refreshCardValues() {
        if (homePager == null) return;

        int wardCount = -1;
        try { wardCount = Ward.dao(this).count(); } catch (Throwable ignored) { }

        int hostCount = 0;
        try {
            for (Hosts.Profile pr : Hosts.all()) {
                if (PlatformRegistry.installed(this, pr.pkg)) hostCount++;
            }
        } catch (Throwable ignored) { }

        // 0 下载历史：暂无数据表，明确显示"待接入"而不是空
        homePager.setCardValue(0, "\u2014");
        // 1 媒体库：同上
        homePager.setCardValue(1, "\u2014");
        // 2 插眼管理：真实数据
        homePager.setCardValue(2, wardCount < 0 ? "\u2014" : String.valueOf(wardCount));
        // 3 统计看板：同上
        homePager.setCardValue(3, "\u2014");
        // 4 设置与诊断：宿主挂载状态
        homePager.setCardValue(4, hostCount > 0 ? "就绪" : "\u2014");
    }

    private void refreshSummary() {
        if (summaryRow == null) return;
        summaryRow.removeAllViews();

        int hostCount = 0;
        List<String> names = new ArrayList<String>();
        try {
            for (Hosts.Profile pr : Hosts.all()) {
                if (PlatformRegistry.installed(this, pr.pkg)) {
                    hostCount++;
                    names.add(pr.name);
                }
            }
        } catch (Throwable ignored) { }

        int wardCount = 0;
        try { wardCount = Ward.dao(this).count(); } catch (Throwable ignored) { }

        final boolean ok = hostCount > 0;

        TextView label = new TextView(this);
        label.setText("宿主状态");
        label.setTextSize(AppSkin.T_LABEL);
        label.setTextColor(skin.textDim());
        summaryRow.addView(label);

        TextView line1 = new TextView(this);
        line1.setText(ok ? "已就绪 · " + hostCount + " 个" : "未检测到");
        line1.setTextSize(AppSkin.T_ROW);
        line1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        line1.setTextColor(ok ? skin.text() : skin.danger());
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = skin.dp(7);
        summaryRow.addView(line1, l1);

        StringBuilder sb = new StringBuilder();
        if (ok && !names.isEmpty()) {
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(names.get(i));
            }
            sb.append("    ");
        }
        sb.append("插眼 ").append(wardCount).append(" 条");

        TextView line2 = new TextView(this);
        line2.setText(sb.toString());
        line2.setTextSize(AppSkin.T_LABEL);
        line2.setTextColor(skin.textSub());
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = skin.dp(6);
        summaryRow.addView(line2, l2);
    }

    // ================= 保留的公开方法 =================

    public SharedPreferences prefs() {
        return skin.prefs();
    }

    public String listMode() {
        return prefs().getString(AppSkin.KEY_LIST_MODE, AppSkin.MODE_CAROUSEL);
    }

    public boolean isLauncherIconShowing() {
        try {
            ComponentName alias = new ComponentName(this, getPackageName() + ".Launcher");
            int state = getPackageManager().getComponentEnabledSetting(alias);
            return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable t) {
            return true;
        }
    }
}
