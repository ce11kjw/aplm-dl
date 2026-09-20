package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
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
 * 独立 APP 首页（v2.14 全套重写）。
 *
 * 分层结构（这是真模糊能生效的前提）：
 *
 *   FrameLayout root
 *     ├─ GlassBg  背景层   ← 色块拼图，被 Blur 模糊
 *     └─ ScrollView 内容层 ← 半透明玻璃卡片叠在上面
 *
 * 旧版（v2.12/v2.13）把 GlassBg 当 Drawable 铺在 ScrollView 上，
 * 而 ScrollView 的子 View（rootColumn）是不透明的 —— 背景被整个盖住，
 * 所以"永远是纯白/纯黑"。现在背景是独立的兄弟层，不存在被盖的问题。
 *
 * 首页职责不变（v2.10 定的）：只做入口 —— 卡片流 + 一行状态摘要。
 */
public final class MainActivity extends Activity {

    private AppSkin skin;
    private GlassBg bgLayer;
    private LinearLayout rootColumn;
    private LinearLayout summaryRow;
    private LinearLayout dotsRow;
    private CardStrip homePager;
    private String homeError;
    private boolean blurred;

    private long lastOpenAt = 0L;

    private static final String[] HOME_ICONS  =
            { "\uD83D\uDCE5", "\uD83D\uDDBC", "\uD83D\uDC41", "\uD83D\uDCCA", "\u2699" };
    private static final String[] HOME_TITLES =
            { "下载历史", "媒体库", "插眼管理", "统计看板", "设置与诊断" };
    private static final String[] HOME_SUBS   =
            { "最近下载", "本地占用", "已插眼", "本周", "模块状态" };

    private static final float CARD_W_RATIO = 0.68f;
    private static final float CARD_H_RATIO = 1.15f;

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
        // 若首帧模糊没成功（比如 View 还没 attach），补一次
        if (!blurred) applyBlur();
    }

    // ================= 构建 =================

    private View build() {
        FrameLayout root = new FrameLayout(this);

        // ---- 背景层 ----
        bgLayer = skin.backgroundLayer();
        root.addView(bgLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 内容层 ----
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        // 关键：内容层透明，不能盖住背景
        scroll.setBackgroundColor(0x00000000);
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        rootColumn = new LinearLayout(this);
        rootColumn.setOrientation(LinearLayout.VERTICAL);
        // 同样必须透明 —— 这是旧版"纯白"的直接原因
        rootColumn.setBackgroundColor(0x00000000);
        rootColumn.setPadding(skin.dp(20), skin.dp(34), skin.dp(20), skin.dp(24));
        scroll.addView(rootColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        buildTitle();
        buildCards();
        buildDots();
        buildSummary();

        // 首帧后糊背景
        root.post(new Runnable() {
            @Override public void run() { applyBlur(); }
        });

        return root;
    }

    /** 给背景层加模糊。必须在 View 测量后调用，否则没内容可糊。 */
    private void applyBlur() {
        if (bgLayer == null) return;
        blurred = Blur.apply(bgLayer, Blur.RADIUS_BG);
    }

    private void buildTitle() {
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
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = skin.dp(5);
        rootColumn.addView(tagline, tagLp);
    }

    private void buildCards() {
        try {
            final int screenW = getResources().getDisplayMetrics().widthPixels;
            final int cardW = (int) (screenW * CARD_W_RATIO);
            final int cardH = (int) (cardW * CARD_H_RATIO);
            final int gap = skin.dp(16);
            final int side = 0;

            homePager = new CardStrip(this);
            homePager.setCardSize(cardW);

            for (int i = 0; i < HOME_TITLES.length; i++) {
                final int idx = i;
                HomeCardView card = new HomeCardView(this, skin);
                card.bind(HOME_ICONS[i], HOME_TITLES[i], HOME_SUBS[i], "—",
                        new Runnable() {
                            @Override public void run() { openPage(idx); }
                        });
                card.setDispatchSink(homePager);
                homePager.addCard(card, cardW, cardH, gap, side);
            }
            homePager.finishCards();

            homePager.setListener(new CardStrip.Listener() {
                @Override public void onTap(int index) { openPage(index); }
            });
            homePager.setPageListener(new CardStrip.PageListener() {
                @Override public void onPage(int index) { rebuildDots(index); }
            });

            int boxH = cardH + skin.dp(20);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, boxH);
            lp.topMargin = skin.dp(22);
            rootColumn.addView(homePager, lp);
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

    private void buildDots() {
        dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(12);
        rootColumn.addView(dotsRow, lp);
        rebuildDots(0);
    }

    private void buildSummary() {
        summaryRow = new LinearLayout(this);
        summaryRow.setOrientation(LinearLayout.VERTICAL);
        summaryRow.setPadding(skin.dp(16), skin.dp(15), skin.dp(16), skin.dp(15));
        summaryRow.setBackground(skin.rowBackground());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(26);
        rootColumn.addView(summaryRow, lp);
    }

    /** 指示点。v2.14：未激活点改用带 alpha 的实色，不再依赖可能透明的 track。 */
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
            d.setBackground(skin.dotBackground(i == active));
            dotsRow.addView(d);
        }
    }

    // ================= 数据 =================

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

    private void refreshCardValues() {
        if (homePager == null) return;
        int wardCount = -1;
        try { wardCount = Ward.dao(this).count(); } catch (Throwable ignored) { }
        homePager.setCardValue(2, wardCount < 0 ? "—" : String.valueOf(wardCount));

        int hostCount = 0;
        try {
            for (Hosts.Profile pr : Hosts.all()) {
                if (PlatformRegistry.installed(this, pr.pkg)) hostCount++;
            }
        } catch (Throwable ignored) { }
        homePager.setCardValue(4, hostCount > 0 ? "就绪" : "未挂载");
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
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = skin.dp(7);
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
