package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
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
import com.aplm123.dl.ui.Theme;

import java.util.List;

/**
 * v2.10 首页 5 个入口的落地页。
 *
 * 重构背景：原 MainActivity 把「入口」和「设置」混在一页，
 * 用户反馈「好像是两套UI」。现在设置项与状态明细全部搬到这里。
 *
 * 页面分工：
 *   0 下载历史   下载记录（依赖 download 表，见后续批次）
 *   1 媒体库     本地文件（Movies/Music/Pictures 下 aplm-dl 目录）
 *   2 插眼管理   Ward 表（数据现成，本轮已接）
 *   3 统计看板   下载统计（依赖 download 表）
 *   4 设置与诊断 原首页的状态/开关/画质/功能列表（本轮已接）
 */
public final class HomePageActivity extends Activity {

    static final String[] TITLES = { "下载历史", "媒体库", "插眼管理", "统计看板", "设置与诊断" };
    private static final String[] ICONS = { "\uD83D\uDCE5", "\uD83D\uDDBC", "\uD83D\uDC41", "\uD83D\uDCCA", "\u2699" };

    private AppSkin skin;
    private int page = 0;
    private LinearLayout body;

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
        ScrollView scroll = new ScrollView(this);
        try {
            scroll.setBackground(skin.glassBg());
        } catch (Throwable t) {
            scroll.setBackgroundColor(skin.bg());
            android.util.Log.e("aplm-diag", "GlassBg 失败(子页)", t);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(skin.dp(20), skin.dp(30), skin.dp(20), skin.dp(28));
        scroll.addView(col);

        TextView icon = new TextView(this);
        icon.setText(ICONS[page]);
        icon.setTextSize(28f);
        col.addView(icon);

        TextView title = new TextView(this);
        title.setText(TITLES[page]);
        title.setTextSize(23f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(skin.text());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = skin.dp(6);
        col.addView(title, tLp);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = skin.dp(20);
        col.addView(body, bLp);

        return scroll;
    }

    private void fill() {
        switch (page) {
            case 2:  fillWard();       break;
            case 4:  fillSettings();   break;
            case 0:  fillDownload();   break;
            case 1:  fillMedia();      break;
            case 3:  fillStats();      break;
            default: break;
        }
    }

    // ==================== 页 2：插眼管理 ====================

    private void fillWard() {
        int n = 0;
        try { n = Ward.dao(this).count(); } catch (Throwable ignored) { }

        body.addView(card("已插眼", n + " 条",
                n == 0 ? "还没有插眼记录。在 TikTok 分享面板里点「插眼」添加。" : "点条目可查看详情",
                skin.accent()));

        if (n == 0) return;

        String list = null;
        try { list = Ward.dao(this).listText(); } catch (Throwable ignored) { }
        if (list == null || list.length() == 0) return;

        body.addView(sectionLabel("最近记录"));
        for (String s : list.split("\n")) {
            body.addView(row(s));
        }
    }

    // ==================== 页 4：设置与诊断 ====================

    private void fillSettings() {
        // --- 状态 ---
        body.addView(sectionLabel("状态"));

        int installed = 0, total = 0;
        StringBuilder hosts = new StringBuilder();
        try {
            for (Hosts.Profile p : Hosts.all()) {
                total++;
                if (PlatformRegistry.installed(this, p.pkg)) {
                    installed++;
                    String ver = PlatformRegistry.version(this, p.pkg);
                    hosts.append("· ").append(p.name);
                    if (ver != null) hosts.append("  ").append(ver);
                    hosts.append("\n");
                }
            }
        } catch (Throwable ignored) { }

        boolean ok = installed > 0;
        body.addView(card(ok ? "模块已就绪" : "未检测到宿主",
                "已安装宿主 " + installed + " / " + total,
                hosts.length() == 0 ? "未检测到已安装的宿主" : hosts.toString().trim(),
                ok ? skin.accent() : skin.danger()));

        // --- 下载开关 ---
        body.addView(sectionLabel("下载"));
        body.addView(switchRow("分享面板保存按钮", true));
        body.addView(switchRow("下载时显示悬浮球", false));

        boolean small = false;
        try { small = Config.preferSmall(this); } catch (Throwable ignored) { }
        body.addView(infoRow("画质", small ? "省流 540p" : "高清 1080p"));

        // --- 功能列表 ---
        body.addView(sectionLabel("功能适配"));
        try {
            for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
                body.addView(row(f.name + "  ·  " + f.summary));
            }
        } catch (Throwable ignored) { }

        // --- 关于 ---
        body.addView(sectionLabel("关于"));
        body.addView(infoRow("版本", "v" + Diag.MODULE_VERSION));
        body.addView(infoRow("插眼记录", wardCountText()));
    }

    private String wardCountText() {
        try { return Ward.dao(this).count() + " 条"; } catch (Throwable t) { return "—"; }
    }

    // ==================== 占位页（后续批次填）====================

    private void fillDownload() {
        body.addView(card("下载历史", "待接入",
                "需要新建 download 表并在保存成功后埋点。\n下一步实现。", skin.textDim()));
    }

    private void fillMedia() {
        body.addView(card("媒体库", "待接入",
                "扫描 Movies/Music/Pictures 下的 aplm-dl 目录。\n下一步实现。", skin.textDim()));
    }

    private void fillStats() {
        body.addView(card("统计看板", "待接入",
                "依赖 download 表的聚合查询。\n下一步实现。", skin.textDim()));
    }

    // ==================== 通用组件 ====================

    /** 卡片：标题 + 大字数值 + 说明。 */
    private View card(String title, String value, String note, int accent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(skin.dp(16), skin.dp(15), skin.dp(16), skin.dp(15));
        c.setBackground(skin.floatingCard());

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14f);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setTextColor(accent);
        c.addView(t);

        if (value != null) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextSize(20f);
            v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            v.setTextColor(skin.text());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = skin.dp(6);
            c.addView(v, lp);
        }

        if (note != null && note.length() > 0) {
            TextView n = new TextView(this);
            n.setText(note);
            n.setTextSize(12f);
            n.setTextColor(skin.textSub());
            n.setLineSpacing(skin.dp(3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = skin.dp(6);
            c.addView(n, lp);
        }
        return c;
    }

    private View sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setTextColor(skin.textDim());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = skin.dp(24);
        lp.bottomMargin = skin.dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private View row(String text) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(skin.dp(14), skin.dp(12), skin.dp(14), skin.dp(12));
        r.setBackground(skin.rounded(skin.card(), 12f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = skin.dp(6);
        r.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13f);
        t.setTextColor(skin.text());
        r.addView(t);
        return r;
    }

    private View infoRow(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(14), skin.dp(12), skin.dp(14), skin.dp(12));
        r.setBackground(skin.rounded(skin.card(), 12f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = skin.dp(6);
        r.setLayoutParams(lp);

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
        r.addView(v);
        return r;
    }

    private View switchRow(String label, boolean on) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(skin.dp(14), skin.dp(8), skin.dp(14), skin.dp(8));
        r.setBackground(skin.rounded(skin.card(), 12f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = skin.dp(6);
        r.setLayoutParams(lp);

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
}
