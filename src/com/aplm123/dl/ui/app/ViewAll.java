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
     * 下载：还没有 download 表。
     *
     * 这里不写「待接入」占位，而是把**已经能查到的真实状态**摆出来 ——
     * 一个写着「待接入」的页面和一个空页面没有区别，
     * 而列出「保存开关 / 画质 / 落盘目录」至少让人知道功能在哪。
     */
    private static void buildDownloads(PanelActivity act, AppSkin skin,
                                       UiData data, LinearLayout col) {
        col.addView(Ui.sectionLabel(act, skin, "保存"));

        LinearLayout g = Ui.group(act, skin);
        g.addView(Ui.row(act, skin, "视频",
                data.videoOn ? "已开启" : "已关闭", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "图片",
                data.imageOn ? "已开启" : "已关闭", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "音频",
                data.musicOn ? "已开启" : "已关闭", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "画质",
                data.qualitySmall ? "省流 540p" : "高清 1080p", null));
        g.addView(Ui.divider(act, skin, 16));
        g.addView(Ui.row(act, skin, "去水印",
                data.dewatermarkOn ? "已开启" : "已关闭", null));
        Ui.addCard(col, skin, g, 0);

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
