package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;

/**
 * 栏一：全部。
 *
 * 旧版是「下载历史」和「媒体库」两个独立页面，各自 startActivity。
 * 这里合并成一栏，用顶部 FilterBar 在两个数据源之间切换 ——
 * 两者都是「罗列文件」的同一类视图，分成两个页面只是历史原因。
 */
final class ViewAll {

    private ViewAll() { }

    static View build(final PanelActivity act, final AppSkin skin,
                      final UiData data, int filter) {
        LinearLayout col = Ui.column(act, skin);

        // 筛选胶囊放在内容顶部（v3.6）。
        // 原来它挂在底部 tab 栏上方，两块带底色的横条叠在一起很重；
        // 而且"切换数据源"在语义上属于内容，不属于导航。
        col.addView(filterRow(act, skin, filter));

        // ---- 总览卡：整页唯一的视觉重心 ----
        if (filter == 0) {
            Ui.addCard(col, skin, Ui.statCard(act, skin,
                    "已插眼记录", String.valueOf(data.wardTotal), "条",
                    data.wardTotal == 0
                            ? "还没有记录。在 TikTok 分享面板里点「插眼」添加。"
                            : data.wardVideos + " 个作品 · " + data.wardAuthors + " 位作者"), 16);
        } else {
            Ui.addCard(col, skin, Ui.statCard(act, skin,
                    "宿主状态", String.valueOf(data.hostsInstalled), "/ " + data.hostsTotal,
                    data.hostReady() ? UiData.join(data.hostNames, " · ") : "未检测到已安装的宿主"), 16);
        }

        // ---- 列表 ----
        if (filter == 0) buildDownloads(act, skin, data, col);
        else buildMedia(act, skin, data, col);

        return col;
    }

    /**
     * 筛选胶囊行：下载 / 媒体。
     *
     * 跟底部 tab 的分工：tab 换的是"哪一栏"，这里换的是
     * "这一栏里看哪份数据"。层级不同，所以不能都堆在底部。
     */
    private static View filterRow(final PanelActivity act, final AppSkin skin,
                                  final int filter) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, skin.dp(2), 0, skin.dp(4));

        String[] names = { "下载", "媒体" };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            boolean active = (i == filter);
            android.widget.TextView chip = new android.widget.TextView(act);
            chip.setText(names[i]);
            chip.setTextSize(AppSkin.T_LABEL);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setTypeface(android.graphics.Typeface.DEFAULT,
                    active ? android.graphics.Typeface.BOLD
                           : android.graphics.Typeface.NORMAL);
            chip.setTextColor(active ? skin.accent() : skin.textSub());
            chip.setPadding(skin.dp(16), skin.dp(7), skin.dp(16), skin.dp(7));
            chip.setBackground(active ? skin.pillBackground() : null);
            chip.setClickable(true);
            chip.setOnClickListener(new android.view.View.OnClickListener() {
                @Override public void onClick(android.view.View v) {
                    act.setFilter(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = skin.dp(8);
            row.addView(chip, lp);
        }
        return row;
    }

    /**
     * 下载：还没有 download 表。
     *
     * 这里不写「待接入」占位，而是把**已经能查到的真实状态**摆出来 ——
     * 一个写着「待接入」的页面和一个空页面没有区别，
     * 而列出「保存开关 / 画质 / 落盘目录」至少让人知道功能在哪。
     */
    private static void buildDownloads(PanelActivity act, AppSkin skin,
                                       UiData data, LinearLayout col) {
        col.addView(Ui.sectionLabel(act, skin, "保存"));

        // 方案 2：能改的、要看状态的条目，一条一张独立小卡。
        // 这些是高频扫视对象，"视频 / 图片 / 音频"三条并排比
        // 挤在一个容器里更容易一眼看完。
        // 一条一张独立小卡，配图标 + 状态着色。
        //
        // 图标用单色字形，不用 emoji：emoji 自带彩色，
        // 会把唯一的主色（品牌红）挤掉，且各平台渲染不一致。
        int on = skin.ok();
        int off = skin.textDim();
        Ui.addSmallCard(col, skin, Ui.smallCard(act, skin, "\u25BC", "视频",
                null, data.videoOn ? "已开启" : "已关闭",
                data.videoOn ? Integer.valueOf(on) : Integer.valueOf(off), null));
        Ui.addSmallCard(col, skin, Ui.smallCard(act, skin, "\u25A6", "图片",
                null, data.imageOn ? "已开启" : "已关闭",
                data.imageOn ? Integer.valueOf(on) : Integer.valueOf(off), null));
        Ui.addSmallCard(col, skin, Ui.smallCard(act, skin, "\u266B", "音频",
                null, data.musicOn ? "已开启" : "已关闭",
                data.musicOn ? Integer.valueOf(on) : Integer.valueOf(off), null));
        Ui.addSmallCard(col, skin, Ui.smallCard(act, skin, "\u25D0", "画质",
                null, data.qualitySmall ? "省流 540p" : "高清 1080p", null, null));
        Ui.addSmallCard(col, skin, Ui.smallCard(act, skin, "\u25CE", "去水印",
                null, data.dewatermarkOn ? "已开启" : "已关闭",
                data.dewatermarkOn ? Integer.valueOf(on) : Integer.valueOf(off), null));

        col.addView(Ui.sectionLabel(act, skin, "记录"));
        col.addView(Ui.emptyState(act, skin, "下载历史还没有建立",
                "保存成功后写入 download 表，这里会按时间倒序列出\n每次保存的作品、画质与文件大小。"));
    }

    /**
     * 媒体库：扫描落盘目录。
     *
     * v3.0 骨架先接上真实目录状态（落盘根目录是否可读），
     * 逐文件归集留到 v3.2。
     */
    private static void buildMedia(PanelActivity act, AppSkin skin,
                                   UiData data, LinearLayout col) {
        col.addView(Ui.sectionLabel(act, skin, "存储"));

        LinearLayout g = Ui.group(act, skin);
        g.addView(Ui.row(act, skin, "下载目录", data.mediaDir, null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "视频文件", data.mediaVideos + " 个", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "音频文件", data.mediaAudio + " 个", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "占用", data.mediaSizeText(), null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "宿主", data.hostSummary(), null));
        Ui.addCard(col, skin, g, 0);

        col.addView(Ui.sectionLabel(act, skin, "文件"));
        col.addView(Ui.emptyState(act, skin, "媒体库还没有接入",
                "会扫描下载目录，按作品与时间归集，\n并显示每个文件的占用与可清理项。"));
    }
}
