package com.aplm123.dl.hooks;

import android.content.Context;
import com.aplm123.dl.util.Media;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;

/**
 * 取址体检 —— 目标是**一份日志就能定案**，不用为了一个问题再让用户存一次。
 *
 * 每次当前作品变化后，后台逐个试探图集与视频地址：HTTP 状态码、声明大小、
 * Content-Type、错误体摘要。再据此给出"可疑信号"结论。
 *
 * 全部探测在**单线程队列**里跑，报告只读缓存 —— 绝不在主线程做网络，
 * 否则一点诊断就卡住甚至 ANR。
 */
public final class Audit {

    private static final String TAG = "aplm-dl/audit";
    private static final int MAX_IMG = 6;
    private static final int MAX_VID = 8;

    public static volatile String owner = "-";
    public static volatile int imgCount, liveCount;
    public static volatile String imagesFrom = "-";
    public static volatile String videoFrom = "-";

    private static final StringBuilder IMG = new StringBuilder();
    private static final StringBuilder VID = new StringBuilder();
    private static final StringBuilder LIVE = new StringBuilder();
    private static final StringBuilder FLAGS = new StringBuilder();
    private static volatile boolean running;
    private static volatile Object queuedFor;

    private static final java.util.concurrent.ExecutorService EX =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private Audit() {}

    /** 当前作品换了就排队体检一次（同一对象不重复排队）。 */
    public static void refresh(final Context ctx, final Object aweme) {
        if (ctx == null || aweme == null) return;
        synchronized (Audit.class) {
            if (queuedFor == aweme) return;
            queuedFor = aweme;
        }
        final Context app = ctx.getApplicationContext();
        EX.execute(new Runnable() {
            @Override public void run() {
                try { probe(app, aweme); } catch (Throwable t) {
                    XposedBridge.log(TAG + ": probe failed " + t);
                }
            }
        });
    }

    private static void probe(Context ctx, Object aweme) {
        StringBuilder img = new StringBuilder();
        StringBuilder vid = new StringBuilder();
        StringBuilder live = new StringBuilder();
        StringBuilder flags = new StringBuilder();
        int imgs = 0, lives = 0;
        String vidFrom = "-", imFrom = "-";

        try {
            List<AwemeModel.Item> items = AwemeModel.images(aweme);
            imgs = items.size();
            imFrom = AwemeModel.imagesFrom;

            for (int i = 0; i < items.size(); i++) {
                AwemeModel.Item it = items.get(i);
                if (it.isLive()) lives++;
                if (i >= MAX_IMG) continue;
                Media.Probe p = Media.probe(it.image, Hosts.current().referer);
                img.append("#").append(i).append("  ").append(p.brief()).append('\n');
                img.append("      地址 ").append(cut(it.image)).append('\n');
                if (p.code / 100 != 2) img.append("      错误体 ").append(cut(p.body)).append('\n');
                if (p.code / 100 == 2 && p.len > 0 && p.len < 60 * 1024) {
                    flags.append("⚠ 图集#").append(i).append(" 只有 ")
                         .append(p.len).append("B —— 疑似预览版而非原图\n");
                }
            }
            for (int i = 0; i < items.size() && i < 3; i++) {
                AwemeModel.Item it = items.get(i);
                if (!it.isLive()) continue;
                Media.Probe pv = Media.probe(it.video, Hosts.current().referer);
                live.append("#").append(i).append(" 动图部分  ").append(pv.brief())
                        .append('\n').append("      ").append(cut(it.video)).append('\n');
                if (pv.code / 100 != 2) live.append("      错误体 ").append(cut(pv.body)).append('\n');
            }
            List<String> cands = AwemeModel.videoCandidates(aweme);
            vidFrom = AwemeModel.videoFrom;
            int ok = 0;
            for (int i = 0; i < cands.size() && i < MAX_VID; i++) {
                Media.Probe p = Media.probe(cands.get(i), Hosts.current().referer);
                boolean usable = (p.code == 200 || p.code == 206) && p.len > 20 * 1024;
                if (usable) ok++;
                vid.append("#").append(i).append("  ").append(p.brief())
                   .append(usable ? "  ✅可用" : "  ✗不可用").append('\n');
                vid.append("      地址 ").append(cut(cands.get(i))).append('\n');
                if (p.code / 100 != 2) vid.append("      错误体 ").append(cut(p.body)).append('\n');
            }
            if (cands.isEmpty()) flags.append("✗ 没有任何视频候选地址（该作品没给 play/download 结构）\n");
            else if (ok == 0) flags.append("✗ ").append(cands.size())
                    .append(" 条视频候选全部不可用 —— 视频无水印只能走我们自己的下载\n");
            if (imgs == 0) flags.append("✗ 本作品没有图集（视频作品或结构变化）\n");
            if (lives > 0) flags.append("● 含 ").append(lives).append(" 张实况，只有走我们的下载才能保配对\n");
        } catch (Throwable t) {
            flags.append("体检异常 ").append(t).append('\n');
        }

        synchronized (Audit.class) {
            owner = safeId(aweme);
            imgCount = imgs; liveCount = lives;
            imagesFrom = imFrom; videoFrom = vidFrom;
            swap(IMG, img); swap(VID, vid); swap(LIVE, live); swap(FLAGS, flags);
        }
    }

    private static void swap(StringBuilder to, StringBuilder from) {
        to.setLength(0);
        to.append(from);
    }

    private static String safeId(Object aweme) {
        try {
            String v = AwemeModel.videoId(aweme);
            return v != null ? v : AwemeModel.awemeId(aweme);
        } catch (Throwable t) { return "?"; }
    }

    private static String cut(String s) {
        if (s == null) return "-";
        return s.length() > 150 ? s.substring(0, 150) + "…" : s;
    }

    public static Map<String, String> rows() {
        Map<String, String> r = new LinkedHashMap<>();
        synchronized (Audit.class) {
            r.put("作品", owner + " · 图集 " + imgCount + " 张 · 实况 " + liveCount + " 张");
            r.put("图集来源", imagesFrom);
            r.put("视频来源", videoFrom);
            r.put("图集体检", IMG.length() == 0 ? "（未体检）" : IMG.toString());
            if (LIVE.length() > 0) r.put("实况体检", LIVE.toString());
            r.put("视频体检", VID.length() == 0 ? "（无候选）" : VID.toString());
            r.put("可疑信号", FLAGS.length() == 0 ? "（无）" : FLAGS.toString());
        }
        r.put("上次覆写", WatermarkSwap.lastCompare());
        return r;
    }
}
