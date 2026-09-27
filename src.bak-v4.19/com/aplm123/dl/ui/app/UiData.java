package com.aplm123.dl.ui.app;

import android.content.Context;

import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;
import com.aplm123.dl.store.WardEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * 三栏视图的数据聚合。
 *
 * v3.0 的目标是把「全部 / 插眼 / 设置」三栏都接上真实数据。
 * 旧版三张卡写死「—」（待接入），用户看到的就是空数值。
 * 这里把所有能查到的真实值集中到一个对象，视图层只负责画。
 *
 * 每条查询都单独 try/catch：宿主表、Ward 表、配置各属不同
 * 存储，一个坏了不该拖垮整页（旧版一次性 try 吞掉全部）。
 */
final class UiData {

    int wardTotal;
    int wardVideos;
    int wardAuthors;
    List<WardEntity> wards = new ArrayList<WardEntity>();

    int hostsTotal;
    int hostsInstalled;
    List<String> hostNames = new ArrayList<String>();
    List<String> hostLines = new ArrayList<String>();

    boolean qualitySmall;
    boolean ballOn;
    boolean videoOn;
    boolean imageOn;
    boolean musicOn;
    boolean dewatermarkOn;

    String version;

    String mediaDir = "Movies/aplm-dl/";
    int mediaVideos;
    int mediaAudio;
    long mediaBytes;

    static UiData load(Context ctx) {
        UiData d = new UiData();
        d.loadHosts(ctx);
        d.loadWards(ctx);
        d.loadConfig(ctx);
        d.loadMedia(ctx);
        return d;
    }

    private void loadHosts(Context ctx) {
        try {
            for (Hosts.Profile p : Hosts.all()) {
                hostsTotal++;
                if (PlatformRegistry.installed(ctx, p.pkg)) {
                    hostsInstalled++;
                    hostNames.add(p.name);
                    String ver = null;
                    try { ver = PlatformRegistry.version(ctx, p.pkg); } catch (Throwable ignored) { }
                    hostLines.add(p.name + (ver == null ? "" : "  " + ver));
                }
            }
        } catch (Throwable ignored) { }
    }

    private void loadWards(Context ctx) {
        try {
            Ward.dao(ctx);
            wards = Ward.dao(ctx).query();
            wardTotal = wards.size();
            for (WardEntity w : wards) {
                if (w.isVideo()) wardVideos++;
                else if (w.isAuthor()) wardAuthors++;
            }
        } catch (Throwable ignored) { }
    }

    private void loadConfig(Context ctx) {
        try { qualitySmall = Config.quality(ctx) == Config.QUALITY_SMALL; } catch (Throwable ignored) { }
        try { ballOn = Config.flag(ctx, Config.KEY_DIAG_BALL, false); } catch (Throwable ignored) { }
        try { videoOn = Config.flag(ctx, Config.KEY_VIDEO, true); } catch (Throwable ignored) { }
        try { imageOn = Config.flag(ctx, Config.KEY_IMAGE, true); } catch (Throwable ignored) { }
        try { musicOn = Config.flag(ctx, Config.KEY_MUSIC, true); } catch (Throwable ignored) { }
        try { dewatermarkOn = Config.flag(ctx, Config.KEY_DEWATERMARK, true); } catch (Throwable ignored) { }
        version = com.aplm123.dl.hooks.Diag.MODULE_VERSION;
    }

    /**
     * 扫描落盘目录。
     *
     * 只统计一级目录下的文件数：这里要的是「有没有东西、占多大」，
     * 递归全盘扫描放在主线程会把开屏卡住。v3.2 的媒体库再做后台归集。
     */
    private void loadMedia(Context ctx) {
        try {
            String sub = Config.subdir(ctx);
            if (sub != null && sub.length() > 0) mediaDir = sub;
        } catch (Throwable ignored) { }
        try {
            java.io.File dir = new java.io.File(
                    android.os.Environment.getExternalStorageDirectory(),
                    "Movies/aplm-dl");
            if (!dir.isDirectory()) return;
            java.io.File[] files = dir.listFiles();
            if (files == null) return;
            for (java.io.File f : files) {
                if (f == null || !f.isFile()) continue;
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                mediaBytes += f.length();
                if (n.endsWith(".mp4") || n.endsWith(".webm")) mediaVideos++;
                else if (n.endsWith(".mp3") || n.endsWith(".m4a")) mediaAudio++;
            }
        } catch (Throwable ignored) { }
    }

    /** 占用文本。不足 1MB 显示 KB，否则显示一位小数的 MB/GB。 */
    String mediaSizeText() {
        if (mediaBytes <= 0) return "0 MB";
        double mb = mediaBytes / 1048576.0;
        if (mb < 1.0) return (mediaBytes / 1024) + " KB";
        if (mb < 1024.0) return round1(mb) + " MB";
        return round1(mb / 1024.0) + " GB";
    }

    private static String round1(double v) {
        return String.valueOf(Math.round(v * 10.0) / 10.0);
    }

    boolean hostReady() { return hostsInstalled > 0; }

    String hostSummary() {
        return hostNames.isEmpty() ? "无" : join(hostNames, " / ");
    }

    static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
