package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;

/**
 * 落地页（v2.18：印刷质感重构）。业务逻辑沿用 v2.14，视觉与结构全部重排。
 *
 * ═══ 页面骨架（5 页共用）═══
 *   PaperBg 实色底
 *   ScrollView
 *     column  padding 20 / 28 / 20 / 34
 *       ├ 返回 + 眉标（圆点 + 分区名，11sp 字距 0.16，极弱）
 *       ├ 大标题（26sp Bold）
 *       ├ 距离 22dp
 *       ├ body：各页内容
 *
 * ═══ 条目体系（相对上一版的核心改动）═══
 *   上一版每一条都是独立圆角卡片，十来个条目堆出"气泡感"。
 *   这一版引入分组容器：
 *     - 同一语义的多行共享一个实色面板，面板整体一层投影
 *     - 行与行之间用 1px 内缩分隔线，而不是留白断开
 *   这是系统设置页在用的结构，长列表显"整"，是高级感最省力的来源。
 *
 * 页面分工：
 *   0 下载历史   待接入（依赖 download 表）
 *   1 媒体库     待接入
 *   2 插眼管理   Ward 表（真实数据）
 *   3 统计看板   待接入
 *   4 设置与诊断 状态 / 外观 / 下载 / 功能 / 关于（真实数据）
 * ═══════════════════════════
 */
public final class HomePageActivity extends Activity {

    static final String[] TITLES = { "下载历史", "媒体库", "插眼管理", "统计看板", "设置与诊断" };
    private static final String[] EYEBROWS =
            { "LIBRARY", "MEDIA", "MARKS", "STATS", "SETTINGS" };
    private static final String[] ICONS = { "\uD83D\uDCE5", "\uD83D\uDDBC", "\uD83D\uDC41", "\uD83D\uDCCA", "\u2699" };

    private AppSkin skin;
    private View bgLayer;
    private int page = 0;
    private LinearLayout body;
    private int animIndex = 0;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try { requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignored) { }
        skin = new AppSkin(this);
        if (getIntent() != null) page = getIntent().getIntExtra("page", 0);
        if (page < 0 || page >= TITLES.length) page = 0;
        setContentView(build());
        fill();
    }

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

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(0x00000000);
        col.setPadding(skin.dp(20), skin.dp(28), skin.dp(20), skin.dp(34));
        scroll.addView(col);

        // ---- 返回 + 眉标 ----
        LinearLayout topLine = new LinearLayout(this);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("\u2039");
        back.setTextSize(26f);
        back.setTextColor(skin.textSub());
        back.setPadding(0, 0, skin.dp(12), skin.dp(2));
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topLine.addView(back);

        TextView icon = new TextView(this);
        icon.setText(ICONS[page]);
        icon.setTextSize(14f);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.rightMargin = skin.dp(7);
        topLine.addView(icon, ilp);

        TextView eyebrow = new TextView(this);
        eyebrow.setText(EYEBROWS[page]);
        eyebrow.setTextSize(11f);
        eyebrow.setLetterSpacing(0.16f);
        eyebrow.setTextColor(skin.textFaint());
        topLine.addView(eyebrow);

        col.addView(topLine);
        HomeMotion.enter(topLine, animIndex++, 6f);

        TextView title = new TextView(this);
        title.setText(TITLES[page]);
        title.setTextSize(26f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(skin.text());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = skin.dp(14);
        col.addView(title, tLp);
        HomeMotion.enter(title, animIndex++, 10f);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = skin.dp(22);
        col.addView(body, bLp);

        return root;
    }

    private void add(View v) {
        body.addView(v);
        HomeMotion.enter(v, animIndex++, 10f);
    }

    /** 分组容器由 wrap（承载投影）与 group（承载内容）两层组成。 */
    private LinearLayout groupOf(View wrap) {
        Object tag = wrap.getTag();
        return (tag instanceof LinearLayout) ? (LinearLayout) tag : null;
    }

    private void fill() {
        switch (page) {
            case 2:  fillWard();     break;
            case 4:  fillSettings(); break;
            case 0:  fillDownload(); break;
            case 1:  fillMedia();    break;
            case 3:  fillStats();    break;
            default: break;
        }
    }

    // ==================== 页 2：插眼管理 ====================

    private void fillWard() {
        int n = 0;
        try { n = Ward.dao(this).count(); } catch (Throwable ignored) { }

        add(heroCard("已插眼", String.valueOf(n), "条",
                n == 0 ? "还没有插眼记录。在 TikTok 分享面板里点「插眼」添加。"
                       : "共 " + n + " 条记录"));

        if (n == 0) return;

        String list = null;
        try { list = Ward.dao(this).listText(); } catch (Throwable ignored) { }
        if (list == null || list.length() == 0) return;

        add(sectionLabel("最近记录"));
        View wrap = newGroup();
        LinearLayout g = groupOf(wrap);
        if (g == null) return;
        int i = 0;
        for (String s : list.split("\n")) {
            if (s.trim().length() == 0) continue;
            if (i > 0) g.addView(divider());
            g.addView(textRow(s));
            i++;
        }
        add(wrap);
    }

    // ==================== 页 4：设置与诊断 ====================

    private void fillSettings() {
        // ---- 外观 ----
        add(sectionLabel("外观"));
        View wrapLook = newGroup();
        LinearLayout look = groupOf(wrapLook);
        if (look != null) {
            look.addView(themeRow());
            add(wrapLook);
        }

        // ---- 状态 ----
        add(sectionLabel("状态"));

        int installed = 0, total = 0;
        StringBuilder hosts = new StringBuilder();
        try {
            for (Hosts.Profile p : Hosts.all()) {
                total++;
                if (PlatformRegistry.installed(this, p.pkg)) {
                    installed++;
                    String ver = PlatformRegistry.version(this, p.pkg);
                    hosts.append(p.name);
                    if (ver != null) hosts.append("  ").append(ver);
                    hosts.append("\n");
                }
            }
        } catch (Throwable ignored) { }

        boolean ok = installed > 0;
        add(heroCard(ok ? "模块已就绪" : "未检测到宿主",
                String.valueOf(installed), "/ " + total,
                hosts.length() == 0 ? "未检测到已安装的宿主" : hosts.toString().trim(),
                ok));

        // ---- 下载 ----
        add(sectionLabel("下载"));
        View wrapDl = newGroup();
        LinearLayout dl = groupOf(wrapDl);
        if (dl != null) {
            dl.addView(switchRow("分享面板保存按钮", true));
            dl.addView(divider());
            dl.addView(switchRow("下载时显示悬浮球", false));
            dl.addView(divider());
            boolean small = false;
            try { small = Config.preferSmall(this); } catch (Throwable ignored) { }
            dl.addView(infoRow("画质", small ? "省流 540p" : "高清 1080p"));
            add(wrapDl);
        }

        // ---- 功能适配 ----
        add(sectionLabel("功能适配"));
        View wrapFt = newGroup();
        LinearLayout ft = groupOf(wrapFt);
        if (ft != null) {
            try {
                int i = 0;
                for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
                    if (i > 0) ft.addView(divider());
                    ft.addView(twoLineRow(f.name, f.summary));
                    i++;
                }
            } catch (Throwable ignored) { }
            add(wrapFt);
        }

        // ---- 关于 ----
        add(sectionLabel("关于"));
        View wrapAbout = newGroup();
        LinearLayout about = groupOf(wrapAbout);
        if (about != null) {
            about.addView(infoRow("版本", "v" + Diag.MODULE_VERSION));
            about.addView(divider());
            about.addView(infoRow("插眼记录", wardCountText()));
            about.addView(divider());
            about.addView(infoRow("宿主", hostNames()));
            add(wrapAbout);
        }
    }

    private String hostNames() {
        try {
            StringBuilder sb = new StringBuilder();
            for (Hosts.Profile p : Hosts.all()) {
                if (PlatformRegistry.installed(this, p.pkg)) {
                    if (sb.length() > 0) sb.append(" / ");
                    sb.append(p.name);
                }
            }
            return sb.length() == 0 ? "无" : sb.toString();
        } catch (Throwable t) {
            return "—";
        }
    }

    private String wardCountText() {
        try { return Ward.dao(this).count() + " 条"; } catch (Throwable t) { return "—"; }
    }

    /** 主题：跟随系统 → 深色 → 浅色 循环。 */
    private View themeRow() {
        final TextView value = new TextView(this);
        value.setTextSize(13f);
        value.setTextColor(skin.textSub());
        value.setText(themeLabel(skin.themeMode()));

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(16), skin.dp(15), skin.dp(16), skin.dp(15));
        r.setBackground(skin.pressable());
        r.setClickable(true);
        r.setFocusable(true);

        TextView l = new TextView(this);
        l.setText("主题");
        l.setTextSize(13f);
        l.setTextColor(skin.text());
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(value);

        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int next = (skin.themeMode() + 1) % 3;
                skin.setThemeMode(next);
                value.setText(themeLabel(next));
                recreateSafe();
            }
        });
        return r;
    }

    private String themeLabel(int mode) {
        if (mode == 1) return "深色";
        if (mode == 2) return "浅色";
        return "跟随系统";
    }

    private void recreateSafe() {
        try {
            recreate();
        } catch (Throwable t) {
            try {
                Intent i = new Intent(this, HomePageActivity.class);
                i.putExtra("page", page);
                startActivity(i);
                finish();
            } catch (Throwable ignored) { }
        }
    }

    // ==================== 占位页 ====================

    private void fillDownload() {
        add(placeholder("\uD83D\uDCE5", "还没有下载记录",
                "下载历史需要在保存成功后埋点，并新建一张 download 表。\n下一步实现。"));
    }

    private void fillMedia() {
        add(placeholder("\uD83D\uDDBC", "媒体库待接入",
                "将扫描 Movies / Music / Pictures 下的 aplm-dl 目录，\n按作品与时间归集。下一步实现。"));
    }

    private void fillStats() {
        add(placeholder("\uD83D\uDCCA", "统计看板待接入",
                "依赖 download 表的聚合查询，展示下载量、\n节省空间与近 7 天趋势。下一步实现。"));
    }

    // ==================== 组件 ====================

    private View heroCard(String label, String value, String unit, String note) {
        return heroCard(label, value, unit, note, true);
    }

    /** 大数字卡：一页里最重要的那个数，字号 40sp。 */
    private View heroCard(String label, String value, String unit, String note, boolean good) {
        FrameLayout wrap = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(skin.dp(20), skin.dp(20), skin.dp(20), skin.dp(20));
        card.setBackground(skin.cardBackground());

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(11f);
        l.setLetterSpacing(0.14f);
        l.setTextColor(skin.textFaint());
        card.addView(l);

        LinearLayout num = new LinearLayout(this);
        num.setOrientation(LinearLayout.HORIZONTAL);
        num.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = skin.dp(10);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(40f);
        v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        v.setTextColor(good ? skin.accent() : skin.warn());
        v.setSingleLine(true);
        num.addView(v);

        if (unit != null && unit.length() > 0) {
            TextView u = new TextView(this);
            u.setText(unit);
            u.setTextSize(13f);
            u.setTextColor(skin.textDim());
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.leftMargin = skin.dp(8);
            ulp.bottomMargin = skin.dp(7);
            num.addView(u, ulp);
        }
        card.addView(num, nlp);

        if (note != null && note.length() > 0) {
            TextView n = new TextView(this);
            n.setText(note);
            n.setTextSize(12f);
            n.setTextColor(skin.textSub());
            n.setLineSpacing(skin.dp(5), 1f);
            LinearLayout.LayoutParams nlp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp2.topMargin = skin.dp(12);
            card.addView(n, nlp2);
        }

        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.leftMargin = skin.dp(2);
        ilp.rightMargin = skin.dp(2);
        ilp.bottomMargin = skin.dp(8);
        wrap.addView(card, ilp);
        return wrap;
    }

    private View sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11f);
        t.setLetterSpacing(0.14f);
        t.setTextColor(skin.textFaint());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(26);
        lp.bottomMargin = skin.dp(10);
        lp.leftMargin = skin.dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * 分组容器：外层 wrap 承载投影余量，内层是真正的面板。
     * wrap.getTag() 拿回内层面板往里面加行。
     */
    private View newGroup() {
        FrameLayout wrap = new FrameLayout(this);
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(skin.groupBackground());

        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.leftMargin = skin.dp(2);
        ilp.rightMargin = skin.dp(2);
        ilp.bottomMargin = skin.dp(8);
        wrap.addView(g, ilp);
        wrap.setTag(g);
        return wrap;
    }

    private View divider() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, skin.dp(1)));
        lp.leftMargin = skin.dp(16);
        lp.rightMargin = skin.dp(16);
        v.setLayoutParams(lp);
        v.setBackground(skin.dividerBackground());
        return v;
    }

    private View textRow(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13f);
        t.setTextColor(skin.text());
        t.setPadding(skin.dp(16), skin.dp(14), skin.dp(16), skin.dp(14));
        return t;
    }

    private View twoLineRow(String title, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(skin.dp(16), skin.dp(13), skin.dp(16), skin.dp(13));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(13f);
        t.setTextColor(skin.text());
        r.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(11f);
        s.setTextColor(skin.textDim());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = skin.dp(4);
        r.addView(s, slp);
        return r;
    }

    private View infoRow(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(16), skin.dp(15), skin.dp(16), skin.dp(15));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(13f);
        l.setTextColor(skin.text());
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(13f);
        v.setTextColor(skin.textSub());
        v.setGravity(Gravity.END);
        r.addView(v);
        return r;
    }

    private View switchRow(String label, boolean on) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(16), skin.dp(9), skin.dp(16), skin.dp(9));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(13f);
        l.setTextColor(skin.text());
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(on);
        skin.tintSwitch(sw);
        r.addView(sw);
        return r;
    }

    /** 空态：图标 + 一句说明，充足留白。 */
    private View placeholder(String icon, String title, String note) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(skin.dp(20), skin.dp(46), skin.dp(20), skin.dp(46));

        TextView i = new TextView(this);
        i.setText(icon);
        i.setTextSize(34f);
        i.setAlpha(0.5f);
        c.addView(i);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15f);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setTextColor(skin.text());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = skin.dp(16);
        c.addView(t, tlp);

        TextView n = new TextView(this);
        n.setText(note);
        n.setTextSize(12f);
        n.setTextColor(skin.textSub());
        n.setGravity(Gravity.CENTER);
        n.setLineSpacing(skin.dp(6), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = skin.dp(12);
        c.addView(n, nlp);

        return c;
    }
}
