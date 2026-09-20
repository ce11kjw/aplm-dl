package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Ward;

import java.util.ArrayList;
import java.util.List;

/**
 * 独立 APP 主界面（v2.10 重构，v2.11 修正触控与滚动）。
 *
 * 重构原因（用户反馈「好像是两套UI」）：
 *   v2.07~v2.09 采用「只增不改」策略 —— 首页卡片流被插进 build()，
 *   而 v2.06 时代的 12 个元素（标题/状态卡/开关卡/列表卡/页脚…）
 *   一个都没删。结果是新卡片流和旧信息架构堆在同一页，
 *   视觉上就是两套东西。
 *
 * 新的信息架构：
 *   本页（首页）        = 纯入口页：卡片流 + 一行状态摘要
 *   HomePageActivity   = 5 个功能页，承接原来首页的一切
 *
 * 判定依据：首页只负责「把人送进该去的地方」，不再承担
 * 状态明细展示与开关操作 —— 那些属于「设置与诊断」页。
 * ─────────────────────────────────────────────────────────
 * v2.11 修掉三处硬伤（v2.10 装机后自查发现，均会导致功能不可用）：
 *
 * 1) 卡片流横滑不动。CardStrip 是 HorizontalScrollView，而卡片在
 *    ACTION_DOWN 里 requestDisallowInterceptTouchEvent(true) 抢走了手势；
 *    等判定为横滑再放开时，MOVE 事件的流向已经定死，父容器收不到，
 *    于是永远不滚。修法：HomeCardView 在交还手势的同时用
 *    setDispatchSink(strip) 把当前 MOVE 直接转发给 CardStrip，
 *    由它内部 onTouchEvent 消费 —— 滑动的第一帧就不会丢。
 *
 * 2) 卡片点不进页面。CardStrip.setListener 从来没被调用过，
 *    listener 一直是 null。修法：卡片自己 post(onTap) 进 openPage，
 *    把 setListener 也补上作为兜底（不会重复触发，见 openPage 注释）。
 *
 * 3) 指示点不跟随滑动。原实现只在「松手吸附落位」时回调，
 *    而且吸附动画走的是 Scroller，computeScroll 在手指还按着时
 *    根本不会被调用（onTouchEvent 直接接管了）。修法：CardStrip
 *    在每次 scroll 后按「离屏幕中心最近」算当前页并回调。
 */
public final class MainActivity extends Activity {

    private AppSkin skin;
    private LinearLayout rootColumn;
    private LinearLayout summaryRow;
    private LinearLayout dotsRow;
    private CardStrip homePager;
    private String homeError;

    /** openPage 防抖：按下抬起会走「卡片 post」和「strip 回调」两条路。 */
    private long lastOpenAt = 0L;

    private static final String[] HOME_ICONS  =
            { "\uD83D\uDCE5", "\uD83D\uDDBC", "\uD83D\uDC41", "\uD83D\uDCCA", "\u2699" };
    private static final String[] HOME_TITLES =
            { "下载历史", "媒体库", "插眼管理", "统计看板", "设置与诊断" };
    private static final String[] HOME_SUBS   =
            { "最近下载", "本地占用", "已插眼", "本周", "模块状态" };
    private static final String[] HOME_VALUES =
            { "—", "—", "—", "—", "—" };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);

        // v2.10：去掉系统 ActionBar。
        // 此前顶部一直有一条未染色的 "LumaFrame" 标题栏，与页面割裂。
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

    private View build() {
        ScrollView scroll = new ScrollView(this);
        // v2.12：玻璃拟态背景。卡片半透明，透出来的就是这层渐变。
        try {
            scroll.setBackground(skin.glassBg());
        } catch (Throwable t) {
            scroll.setBackgroundColor(skin.bg());   // 兜底：单色
            android.util.Log.e("aplm-diag", "GlassBg 失败", t);
        }
        scroll.setFillViewport(true);

        rootColumn = new LinearLayout(this);
        rootColumn.setOrientation(LinearLayout.VERTICAL);
        rootColumn.setPadding(skin.dp(20), skin.dp(34), skin.dp(20), skin.dp(24));
        scroll.addView(rootColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- 标题区 ----
        TextView appName = new TextView(this);
        appName.setText("LumaFrame");
        appName.setTextSize(26f);
        appName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        appName.setTextColor(skin.text());
        rootColumn.addView(appName);

        TextView tagline = new TextView(this);
        tagline.setText("TikTok 无水印保存 · 数据与工具");
        tagline.setTextSize(13f);
        tagline.setTextColor(skin.textSub());
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = skin.dp(5);
        rootColumn.addView(tagline, tagLp);

        // ---- 卡片流 ----
        buildCards();
        if (homePager != null) {
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int cardW = (int) (screenW * CARD_W_RATIO);
            // 高度要算上卡外投影的余量，否则投影会被 LinearLayout 裁掉
            int boxH = (int) (cardW * CARD_H_RATIO) + skin.dp(20);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, boxH);
            lp.topMargin = skin.dp(22);
            rootColumn.addView(homePager, lp);
        } else {
            TextView err = new TextView(this);
            err.setText("卡片流加载失败：" + (homeError == null ? "未知" : homeError));
            err.setTextSize(12f);
            err.setTextColor(skin.danger());
            rootColumn.addView(err);
        }

        // ---- 指示点 ----
        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dotsLp.topMargin = skin.dp(10);
        rootColumn.addView(dotsRow, dotsLp);
        rebuildDots(0);

        // ---- 状态摘要（一行，取代旧的整张状态卡）----
        summaryRow = new LinearLayout(this);
        summaryRow.setOrientation(LinearLayout.VERTICAL);
        summaryRow.setPadding(skin.dp(16), skin.dp(15), skin.dp(16), skin.dp(15));
        summaryRow.setBackground(skin.floatingCard());
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sumLp.topMargin = skin.dp(26);
        rootColumn.addView(summaryRow, sumLp);

        return scroll;
    }

    // ---- 卡片尺寸常量：MainActivity（布局）与 CardStrip（吸附）必须口径一致 ---- */
    private static final float CARD_W_RATIO = 0.68f;
    private static final float CARD_H_RATIO = 1.15f;

    /** 重建指示点。active 位置放大并染 accent 色。 */
    private void rebuildDots(int active) {
        if (dotsRow == null) return;
        if (active < 0 || active >= HOME_TITLES.length) return;
        dotsRow.removeAllViews();
        for (int i = 0; i < HOME_TITLES.length; i++) {
            View d = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    skin.dp(i == active ? 18 : 6), skin.dp(6));
            dlp.setMarginEnd(skin.dp(6));
            d.setLayoutParams(dlp);
            d.setBackground(skin.rounded(
                    i == active ? skin.accent() : skin.track(), 999f));
            dotsRow.addView(d);
        }
    }

    /** 建卡片流。用 CardStrip（手写横向滚动），不再用 RecyclerView。 */
    private void buildCards() {
        try {
            final int screenW = getResources().getDisplayMetrics().widthPixels;
            final int cardW = (int) (screenW * CARD_W_RATIO);
            final int cardH = (int) (cardW * CARD_H_RATIO);
            final int gap = skin.dp(16);
            final int pad = skin.dp(20);
            // v2.11：sidePad 传 0 —— 卡片流的左右内边距由外层 rootColumn 的
            // 20dp 提供；原来又减了一次 pad，首卡会偏左 20dp。
            // 吸附口径（CardStrip.snapToNearest 用 getWidth()/2）与布局口径
            // 因此一致：首卡中心 = pad + cardW/2，屏幕中心 = screenW/2，
            // 且 cardW = screenW*0.68 < screenW - 2*pad 时两边都成立。
            final int side = 0;

            homePager = new CardStrip(this);
            homePager.setCardSize(cardW);

            for (int i = 0; i < HOME_TITLES.length; i++) {
                final int idx = i;
                HomeCardView card = new HomeCardView(this);
                card.bind(HOME_ICONS[i], HOME_TITLES[i], HOME_SUBS[i], HOME_VALUES[i],
                        new Runnable() {
                            @Override public void run() { openPage(idx); }
                        });
                // v2.11：判定为横滑后，把 MOVE 直接交给卡片流消费
                card.setDispatchSink(homePager);
                homePager.addCard(card, cardW, cardH, gap, side);
            }
            homePager.finishCards();

            // v2.11：点击也走这条线程池。卡片自己会 post(onTap)，
            // 但 CardStrip 在手指抬起时还会转发一次点击，这里做同一入口。
            homePager.setListener(new CardStrip.Listener() {
                @Override public void onTap(int index) { openPage(index); }
            });
            // v2.11：滚动过程中就更新指示点（原来只在吸附落位时回调）
            homePager.setPageListener(new CardStrip.PageListener() {
                @Override public void onPage(int index) { rebuildDots(index); }
            });
        } catch (Throwable t) {
            homePager = null;
            homeError = t.toString();
            android.util.Log.e("aplm-diag", "卡片流创建失败", t);
        }
    }

    /**
     * 打开第 index 个功能页。
     *
     * v2.11 防抖：卡片点击有两条触发路径（HomeCardView 自己 post(onTap)、
     * 以及 CardStrip 的回调），两者可能在同一帧内先后到达。
     * 500ms 内只认第一次，避免 push 两个 Activity。
     */
    private void openPage(int index) {
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 500L) return;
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

    /** 把卡片上的「数值」填上真实数据（下载历史/媒体库/统计暂缺，保持 —）。 */
    private void refreshCardValues() {
        if (homePager == null) return;
        int wardCount = -1;
        try { wardCount = Ward.dao(this).count(); } catch (Throwable ignored) { }
        homePager.setCardValue(2, wardCount < 0 ? "—" : String.valueOf(wardCount));

        int hostCount = 0;
        try {
            for (Hosts.Profile p : Hosts.all()) {
                if (PlatformRegistry.installed(this, p.pkg)) hostCount++;
            }
        } catch (Throwable ignored) { }
        homePager.setCardValue(4, hostCount > 0 ? "就绪" : "未挂载");
    }

    /** 一行摘要：宿主状态 + 插眼数。取代旧的状态卡。 */
    private void refreshSummary() {
        if (summaryRow == null) return;
        summaryRow.removeAllViews();

        int hostCount = 0;
        List<String> names = new ArrayList<String>();
        try {
            for (Hosts.Profile p : Hosts.all()) {
                if (PlatformRegistry.installed(this, p.pkg)) {
                    hostCount++;
                    names.add(p.name);
                }
            }
        } catch (Throwable ignored) { }

        int wardCount = 0;
        try {
            wardCount = Ward.dao(this).count();
        } catch (Throwable ignored) { }

        final boolean ok = hostCount > 0;

        TextView line1 = new TextView(this);
        line1.setText(ok ? "宿主已就绪 · " + hostCount + " 个" : "未检测到宿主");
        line1.setTextSize(14f);
        line1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        line1.setTextColor(ok ? skin.accent() : skin.warn());
        summaryRow.addView(line1);

        StringBuilder sb = new StringBuilder();
        if (ok && !names.isEmpty()) {
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(names.get(i));
            }
            sb.append("\n");
        }
        sb.append("插眼记录 ").append(wardCount).append(" 条");

        TextView line2 = new TextView(this);
        line2.setText(sb.toString());
        line2.setTextSize(12f);
        line2.setTextColor(skin.textSub());
        line2.setLineSpacing(skin.dp(3), 1f);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = skin.dp(7);
        summaryRow.addView(line2, l2);
    }

    // ===== 保留的公开方法（避免与其他类断链）=====

    public SharedPreferences prefs() {
        return getSharedPreferences(Palette.PREFS, Context.MODE_PRIVATE);
    }

    public String listMode() {
        return prefs().getString(Palette.KEY_LIST_MODE, Palette.MODE_CAROUSEL);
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

    public static GradientDrawable rounded(int color, float radiusDp, Integer stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp);
        if (stroke != null) g.setStroke(strokePx, stroke.intValue());
        return g;
    }

    public static int mix(int a, int b, float t) {
        return AppSkin.mix(a, b, t);
    }
}
