package com.aplm123.dl2.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.aplm123.dl2.core.Compat;
import com.aplm123.dl2.core.Store;
import com.aplm123.dl2.feature.RegionPresets;

import java.util.ArrayList;
import java.util.List;

/**
 * 墨存 设置界面。
 *
 * 设计约束（沿用 v1 的教训）：
 *   ① 卡片用渐变 + 棱线，不透明做主，保证可读（不做真透明）
 *   ② 主色只做强调，不大面积铺
 *   ③ 每个开关都带一句说明，避免「不知道开了会发生什么」
 *   ④ 状态用灯点 / 徽章表达，而不是只有开关
 *   ⑤ 同一份信息只出现一次
 */
public final class MainActivity extends Activity {

    // ─────────── 设计 token ───────────
    // ── Material 3 · dark 角色映射（品牌红作为 primary，取 tonal 80/20）
    private static final int BG_TOP      = 0xff141218;   // surface
    private static final int BG_BOTTOM   = 0xff141218;   // surface（M3 不做渐变底）
    private static final int CARD_TOP    = 0xff211f26;   // surfaceContainer
    private static final int CARD_BOTTOM = 0xff2b2930;   // surfaceContainerHigh
    private static final int CARD_STROKE = 0x00000000;   // M3 filled card 无描边
    private static final int TEXT        = 0xffe6e0e9;   // onSurface
    private static final int DIM         = 0xffcac4d0;   // onSurfaceVariant
    private static final int FAINT       = 0xff938f99;   // outline
    private static final int ACCENT      = 0xffffb3b8;   // primary（tonal 80）
    private static final int ON_ACCENT   = 0xff69001a;   // onPrimary（tonal 20）
    private static final int ACCENT_CTR  = 0xff93002a;   // primaryContainer（tonal 30）
    private static final int ON_ACC_CTR  = 0xffffd9dc;   // onPrimaryContainer（tonal 90）
    private static final int CYAN        = 0xff25f4ee;
    private static final int GREEN       = 0xff3ddc84;
    private static final int BAD         = 0xffffb4ab;   // error（tonal 80）
    private static final int TRACK_OFF   = 0xff49454f;   // surfaceVariant
    private static final int THUMB_OFF   = 0xffcac4d0;
    private static final int LINE        = 0xff49454f;   // outline（M3 用实色而非半透明白）

    private static final String HOST_A = "com.zhiliaoapp.musically";
    private static final String HOST_B = "com.ss.android.ugc.trill";
    private static final String HOST_X = "com.twitter.android";

    private static final String[] SWITCH_KEYS = {
            Store.K_SAVE_BUTTON, Store.K_ALBUM_CLEAN, Store.K_SHARE_PANEL,
            Store.K_PURIFY, Store.K_SIM_REGION
    };

    /** 装了哪一族宿主，决定下面显示哪些区块。只装 X 的人不该看到 TikTok 的开关。 */
    private boolean hasTt, hasX;

    /** 两个宿主都装时分成两页：ttPage / xPage；只装一个时直接挂那一页。 */
    private LinearLayout ttPage, xPage, logPage;
    /** 构建目标容器：下面各 build* 方法都往这里加（避免每个方法都传容器）。 */
    private LinearLayout target;
    private TextView segTt, segX, segLog;
    private TextView logView;
    /** 日志页当前显示哪个宿主的日志（包名）。 */
    private String logPkg;
    /** 广播通道是否已经拿到回信（拿到就不再退回文件/su）。 */
    private volatile boolean bridgeGot;
    private long bridgeSeq;

    private float d;
    private LinearLayout root;
    private TextView headerChip;
    private TextView regionBadge;
    private TextView regionName;
    private TextView regionMeta;
    private final List<Runnable> painters = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = density();
        Store.init(this);
        detectHosts();

        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(BG_BOTTOM);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{ BG_TOP, BG_BOTTOM }));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int px = dp(18);
        root.setPadding(px, statusBarHeight() + dp(14), px, navBarHeight() + dp(22));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildHero();
        root.addView(hostStrip());

        ttPage = page();
        xPage = page();
        logPage = page();
        if (hasTt) fillTt();
        if (hasX)  fillX();
        fillLog();

        if (hasTt || hasX) {
            root.addView(segmented());      // 宿主页签（只列已装的）+ 日志
            root.addView(ttPage);
            root.addView(xPage);
            root.addView(logPage);
            showPage(hasTt ? 0 : 1);
        } else {
            root.addView(emptyCard());
            root.addView(logPage);
            showPage(2);
        }

        com.aplm123.dl2.core.LogBridge.installApp(getApplicationContext(),
                new com.aplm123.dl2.core.LogBridge.Sink() {
                    @Override public void onLog(final String pkg, final String text) {
                        if (pkg == null || !pkg.equals(logPkg)) return;
                        if (text == null || text.trim().length() == 0) return;
                        bridgeGot = true;
                        final String body = tail(text, 400);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (logView != null) logView.setText(body);
                            }
                        });
                    }
                });

        setContentView(scroll);
        updateHeader();
        updateRegion();
    }

    @Override protected void onResume() {
        super.onResume();
        updateHeader();
        updateRegion();
        for (Runnable r : painters) {
            try { r.run(); } catch (Throwable ignored) { }
        }
    }

    // ─────────── 头部 ───────────

    private void buildHero() {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(0, dp(2), 0, dp(16));

        int sz = dp(52);
        FrameLayout iconBox = new FrameLayout(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
        ilp.rightMargin = dp(14);
        GradientDrawable ib = new GradientDrawable();
        ib.setCornerRadius(dp(16));
        ib.setColor(0xff1d2230);
        ib.setStroke(1, 0x2Affffff);
        iconBox.setBackground(ib);
        try {
            ImageView iv = new ImageView(this);
            Drawable app = getPackageManager().getApplicationIcon(getPackageName());
            iv.setImageDrawable(app);
            int inset = dp(9);
            iconBox.addView(iv, new FrameLayout.LayoutParams(
                    sz - inset * 2, sz - inset * 2, Gravity.CENTER));
        } catch (Throwable ignored) { }
        hero.addView(iconBox, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(this);
        name.setText("墨存");
        name.setTextColor(TEXT);
        name.setTextSize(22);                       // M3 titleLarge
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setLetterSpacing(0f);
        col.addView(name);

        TextView sub = new TextView(this);
        if (hasTt && hasX) sub.setText("TikTok / X 无水印 · 原生下载");
        else if (hasX)     sub.setText("X 视频下载 · 绕过 Premium");
        else               sub.setText("TikTok 无水印 · 原生下载");
        sub.setTextColor(DIM);
        sub.setTextSize(13);
        sub.setPadding(0, dp(3), 0, dp(8));
        col.addView(sub);

        headerChip = new TextView(this);
        headerChip.setTextSize(11);
        headerChip.setTypeface(Typeface.DEFAULT_BOLD);
        headerChip.setGravity(Gravity.CENTER);
        headerChip.setPadding(dp(11), dp(5), dp(11), dp(5));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(2);
        col.addView(headerChip, hlp);

        hero.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(versionChip());
        root.addView(hero);
    }

    private View versionChip() {
        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) { }
        TextView t = new TextView(this);
        t.setText("v" + ver);
        t.setTextColor(0xffff8aa3);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(100));
        g.setColor(0x1Afe2c55);
        g.setStroke(1, 0x44fe2c55);
        t.setBackground(g);
        return t;
    }

    // ─────────── 功能开关 ───────────

    // ─────────── 两页 ───────────

    private LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** 页签：已装宿主各一段 + 日志，只切可见性，不重建视图。 */
    private View segmented() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, 0, 0, dp(12));

        if (hasTt) {
            segTt = pill("TikTok");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            bar.addView(segTt, lp);
            segTt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(0); }
            });
        }
        if (hasX) {
            segX = pill("X");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(8);
            bar.addView(segX, lp);
            segX.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(1); }
            });
        }
        segLog = pill("日志");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp3.leftMargin = dp(8);
        bar.addView(segLog, lp3);
        segLog.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(2); refreshLog(); }
        });
        return bar;
    }

    private TextView pill(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(10), 0, dp(10));
        t.setMinHeight(dp(40));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 0=TikTok 1=X 2=日志 */
    private void showPage(int which) {
        setVis(ttPage, which == 0);
        setVis(xPage, which == 1);
        setVis(logPage, which == 2);
        paintPill(segTt, which == 0);
        paintPill(segX, which == 1);
        paintPill(segLog, which == 2);
    }

    private void setVis(View v, boolean on) {
        if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void paintPill(TextView t, boolean on) {
        if (t == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));                 // M3 segmented button
        bg.setColor(on ? ACCENT_CTR : 0x00000000);
        bg.setStroke(1, on ? 0x00000000 : LINE);
        t.setBackground(bg);
        t.setTextColor(on ? ON_ACC_CTR : DIM);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setTextSize(13);
    }

    private void fillTt() {
        target = ttPage;
        buildTtFeatures();
        buildRegion();
        buildFooter("TikTok", "SIM 相关属性只在进程启动时读一次。");
    }

    private void fillX() {
        target = xPage;
        buildXFeatures();
        buildFooter("X", "X 的开关在下次打开 X 时生效。");
    }

    private View emptyCard() {
        LinearLayout card = card();
        card.addView(caption("未检测到宿主"));
        TextView t = new TextView(this);
        t.setText("装好 TikTok 或 X 之后回到这里，就会出现对应的页面。");
        t.setTextColor(DIM);
        t.setTextSize(12);
        t.setLineSpacing(dp(4), 1f);
        t.setPadding(0, dp(4), 0, dp(8));
        card.addView(t);
        return card;
    }

    // ─────────── 日志页 ───────────

    private void fillLog() {
        target = logPage;
        logPkg = hasTt ? HOST_A : HOST_X;

        LinearLayout card = card();
        card.addView(caption("日志"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        if (hasTt) {
            TextView b = chip("TikTok");
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { logPkg = HOST_A; refreshLog(); }
            });
            bar.addView(b);
        }
        if (hasX) {
            TextView b = chip("X");
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { logPkg = HOST_X; refreshLog(); }
            });
            bar.addView(b);
        }
        TextView r = chip("刷新");
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshLog(); }
        });
        bar.addView(r);

        TextView perm = chip("授权读取");
        perm.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ensureAllFiles(); }
        });
        bar.addView(perm);
        card.addView(bar);

        logView = new TextView(this);
        logView.setTextSize(9);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(0xffc9d1d9);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(1), 1f);
        logView.setPadding(dp(10), dp(10), dp(10), dp(10));
        logView.setText("点「刷新」读取。需要 root（su）才能读宿主目录。");

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(0x33000000);
        sv.setBackground(bg);
        sv.addView(logView);
        card.addView(sv);

        card.addView(divider());
        card.addView(factRow("路径", "/data/data/<宿主>/files/aplm-dl2.log"));
        target.addView(card);

        refreshLog();
    }

    private TextView chip(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(11);
        t.setTextColor(TEXT);
        t.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(100));
        bg.setColor(0x14202836);
        t.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void refreshLog() {
        if (logView == null) return;
        final String pkg = logPkg;
        final long seq = ++bridgeSeq;
        bridgeGot = false;
        logView.setText("读取中…");

        // ① 零权限通道：问宿主进程要，1.2 秒内没回信再走文件
        com.aplm123.dl2.core.LogBridge.pull(this, pkg);
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (seq != bridgeSeq || bridgeGot) return;
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String txt = readLog(pkg);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (seq == bridgeSeq && logView != null) logView.setText(txt);
                            }
                        });
                    }
                }, "read-log").start();
            }
        }, 1200);
    }

    /** 先直接读文件（App 有「所有文件访问」时不需要 root），读不到再退回 su。 */
    private String readLog(String pkg) {
        String[] paths = {
                "/storage/emulated/0/Android/data/" + pkg + "/files/aplm-dl2.log",
                "/data/data/" + pkg + "/files/aplm-dl2.log",
                "/data/local/tmp/aplm-dl2.log"
        };
        for (String p : paths) {
            String txt = readFile(p);
            if (txt != null && txt.trim().length() > 0) return tail(txt, 400);
        }
        for (String p : paths) {
            String out = su("cat " + p);
            if (out != null && out.trim().length() > 0) return tail(out, 400);
        }
        return "读不到日志。\n\n可能原因：\n"
                + "1) su 授权被拒（模块没有 root 权限）\n"
                + "2) 模块还没在 " + pkg + " 里跑过 —— 先打开一次该应用\n"
                + "3) 日志落在 /data/local/tmp/aplm-dl2.log\n\n"
                + "手工看：su -c \"tail -n 200 /data/local/tmp/aplm-dl2.log\"";
    }

    private String readFile(String path) {
        java.io.FileInputStream in = null;
        try {
            java.io.File f = new java.io.File(path);
            if (!f.exists() || !f.canRead()) return null;
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[8192];
            StringBuilder b = new StringBuilder();
            int n;
            while ((n = in.read(buf)) > 0) b.append(new String(buf, 0, n, "UTF-8"));
            return b.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    /** 没有「所有文件访问」→ 引导用户去系统设置授予（否则读不到 Android/data）。 */
    private void ensureAllFiles() {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        try {
            if (android.os.Environment.isExternalStorageManager()) return;
            startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) { }
    }

    private String su(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) b.append(line).append('\n');
            br.close();
            p.waitFor();
            return b.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private String tail(String s, int lines) {
        String[] arr = s.split("\n");
        if (arr.length <= lines) return s;
        StringBuilder b = new StringBuilder();
        for (int i = arr.length - lines; i < arr.length; i++) b.append(arr[i]).append('\n');
        return b.toString();
    }

    // ─────────── 功能 ───────────

    private void buildTtFeatures() {
        LinearLayout card = card();
        card.addView(caption("功能"));
        TextView hint = featureHint("五个开关都在这里横着排，点一下切换，下面的说明会跟着变。");
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(toggleChip("存", "保存按钮", "作者关掉下载时，原生保存按钮仍然出现", Store.K_SAVE_BUTTON, true, hint));
        row.addView(toggleChip("图", "图集", "多图作品保存时去掉水印", Store.K_ALBUM_CLEAN, true, hint));
        row.addView(toggleChip("享", "分享面板", "底栏加「存封面 / 存头像」", Store.K_SHARE_PANEL, true, hint));
        row.addView(toggleChip("净", "净化", "去信息流广告、赞助角标、付费墙", Store.K_PURIFY, true, hint));
        row.addView(toggleChip("区", "地区伪装", "改 SIM 归属地，刷出目标地区内容", Store.K_SIM_REGION, true, hint));
        hs.addView(row);
        card.addView(hs);
        card.addView(hint);
        target.addView(card);
    }

    private void buildXFeatures() {
        LinearLayout card = card();
        card.addView(caption("功能"));
        TextView hint = featureHint("下载相关的四个开关，横着排。默认只开了「视频下载」和「复制链接」。");
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(toggleChip("下", "视频下载", "点下载不再跳 Premium，直取最高码率 mp4", Store.K_TW_DOWNLOAD, true, hint));
        row.addView(toggleChip("显", "显示下载项", "让 X 菜单里出现「下载视频」（服务端没给权限时也显示）", Store.K_TW_SHOW_DL, true, hint));
        row.addView(toggleChip("链", "复制即下载", "没有「下载」项的推文：长按复制链接就会自动下", Store.K_TW_CLIP, true, hint));
        row.addView(toggleChip("锁", "解锁权限", "本地伪造已订阅判定，付费墙不再出现", Store.K_TW_UNLOCK, true, hint));
        row.addView(toggleChip("墙", "去推销", "拦掉「订阅以解锁」的跳转页", Store.K_TW_PAYWALL, false, hint));
        hs.addView(row);
        card.addView(hs);
        card.addView(hint);

        card.addView(divider());
        card.addView(factRow("产物位置", "Movies/aplm-dl/x_<推文id>_<码率>k.mp4"));
        target.addView(card);
    }

    private TextView featureHint(String init) {
        TextView t = new TextView(this);
        t.setText(init);
        t.setTextColor(FAINT);
        t.setTextSize(10.5f);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(0, dp(11), 0, dp(4));
        return t;
    }

    /** 横向分段里的一格。点一下 = 翻转开关 + 更新下方说明。 */
    private View toggleChip(String glyph, String label, final String desc,
                            final String key, final boolean def, final TextView hint) {
        final TextView t = new TextView(this);
        boolean on = Store.getBool(key, def);
        t.setText(on ? "\u2713 " + label : label);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        // M3 filter chip：32dp 高、8dp 圆角；为保证可点，外面套 44dp 的触控高度
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setMinHeight(dp(44));
        t.setMinWidth(dp(44));
        t.setContentDescription(label + "，当前" + (on ? "已开启" : "已关闭"));
        paintChip(t, on);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);

        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean next = !Store.getBool(key, def);
                Store.setBool(key, next);
                paintChip(t, next);
                t.setText(next ? "\u2713 " + label : label);
                t.setContentDescription(label + "，当前" + (next ? "已开启" : "已关闭"));
                if (hint != null) hint.setText((next ? "已开 · " : "已关 · ") + desc);
            }
        });
        return t;
    }

    private void paintChip(TextView t, boolean on) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));                  // M3 chip: small shape
        bg.setColor(on ? ACCENT_CTR : 0x00000000);
        bg.setStroke(1, on ? 0x00000000 : LINE);
        t.setBackground(bg);
        t.setTextColor(on ? ON_ACC_CTR : DIM);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /** 一行「名称 —— 值」，用于 X 区里的只读信息（不占一个开关的位置）。 */
    private View factRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(13);
        row.addView(t);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(FAINT);
        v.setTextSize(10);
        v.setPadding(0, dp(3), 0, 0);
        row.addView(v);
        return row;
    }

    // ─────────── 地区 ───────────

    private void buildRegion() {
        // 地区伪装改的是 TikTok 的 SIM 归属地，X 那边没有对应概念 —— 没装 TikTok 就不显示
        if (!hasTt) return;
        LinearLayout card = card();
        card.addView(caption("地区"));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(14));

        regionBadge = new TextView(this);
        regionBadge.setTextSize(15);
        regionBadge.setTypeface(Typeface.DEFAULT_BOLD);
        regionBadge.setGravity(Gravity.CENTER);
        int bs = dp(48);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(bs, bs);
        blp.rightMargin = dp(14);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0x1Afe2c55);
        bg.setStroke(1, 0x55fe2c55);
        regionBadge.setBackground(bg);
        regionBadge.setTextColor(0xffff8aa3);
        row.addView(regionBadge, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        regionName = new TextView(this);
        regionName.setTextColor(TEXT);
        regionName.setTextSize(20);
        regionName.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(regionName);

        regionMeta = new TextView(this);
        regionMeta.setTextColor(DIM);
        regionMeta.setTextSize(11);
        regionMeta.setPadding(0, dp(3), 0, 0);
        regionMeta.setLineSpacing(dp(3), 1f);
        col.addView(regionMeta);
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        TextView pick = pillButton("切换地区", true);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRegionSheet(); }
        });
        TextView reset = pillButton("恢复默认", false);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { resetAll(); }
        });
        bar.addView(pick, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(space(dp(10)));
        bar.addView(reset, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(bar);
        target.addView(card);
    }

    private void updateRegion() {
        String code = Store.getStr(Store.K_REGION_CODE, "US");
        RegionPresets.P p = RegionPresets.get(code);
        if (p == null) { p = RegionPresets.def(); }
        if (regionBadge != null) regionBadge.setText(isoOf(code));
        if (regionName != null) regionName.setText(p.label);
        if (regionMeta != null) {
            regionMeta.setText("MCC/MNC  " + p.mcc + " / " + p.mnc + "    " + p.carrier
                    + "\n时区  " + p.timezone + "    语言  " + p.language);
        }
    }

    private static String isoOf(String code) {
        if (code == null) return "--";
        String c = code.trim().toUpperCase();
        return c.length() > 2 ? c.substring(0, 2) : c;
    }

    /** 底部弹层选地区，替代系统白底 AlertDialog。 */
    private void openRegionSheet() {
        try {
            final Dialog dlg = new Dialog(this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout sheet = new LinearLayout(this);
            sheet.setOrientation(LinearLayout.VERTICAL);
            int p = dp(18);
            sheet.setPadding(p, dp(12), p, dp(16));
            GradientDrawable sg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{ 0xff1e2433, 0xff16121a });
            sg.setCornerRadii(new float[]{
                    dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0 });
            sg.setStroke(1, 0x2Affffff);
            sheet.setBackground(sg);

            View grip = new View(this);
            GradientDrawable gg = new GradientDrawable();
            gg.setCornerRadius(dp(100));
            gg.setColor(0xff3a4150);
            grip.setBackground(gg);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(38), dp(4));
            glp.gravity = Gravity.CENTER_HORIZONTAL;
            glp.bottomMargin = dp(14);
            sheet.addView(grip, glp);

            TextView t = new TextView(this);
            t.setText("选择地区");
            t.setTextColor(TEXT);
            t.setTextSize(17);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(0, 0, 0, dp(12));
            sheet.addView(t);

            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);

            String[] codes = RegionPresets.codes();
            String[] labels = RegionPresets.labels();
            LinearLayout rowBox = null;
            for (int i = 0; i < codes.length; i++) {
                if (i % 2 == 0) {
                    rowBox = new LinearLayout(this);
                    rowBox.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rlp.topMargin = dp(8);
                    grid.addView(rowBox, rlp);
                }
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i % 2 == 0) clp.rightMargin = dp(4); else clp.leftMargin = dp(4);
                rowBox.addView(regionChip(codes[i], labels[i], dlg), clp);
            }
            sv.addView(grid);
            sheet.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            dlg.setContentView(sheet);
            dlg.setCanceledOnTouchOutside(true);
            dlg.show();

            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        (int) (screenH() * 0.72f));
            }
        } catch (Throwable t) {
            Toast.makeText(this, "打不开地区列表", Toast.LENGTH_SHORT).show();
        }
    }

    private View regionChip(final String code, final String label, final Dialog dlg) {
        RegionPresets.P p = RegionPresets.get(code);
        boolean cur = code.equals(Store.getStr(Store.K_REGION_CODE, "US"));

        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                cur ? new int[]{ 0xff3a1c28, 0xff2a1620 }
                    : new int[]{ 0xff232937, 0xff1b1822 });
        g.setCornerRadius(dp(14));
        g.setStroke(1, cur ? 0x88fe2c55 : 0x1affffff);
        c.setBackground(g);
        c.setClickable(true);

        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(cur ? 0xffff8aa3 : TEXT);
        t1.setTextSize(13);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setSingleLine(true);
        t1.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(isoOf(code) + " · " + (p == null ? "" : p.carrier));
        t2.setTextColor(FAINT);
        t2.setTextSize(10);
        t2.setPadding(0, dp(2), 0, 0);
        t2.setSingleLine(true);
        t2.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(t2);

        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Store.setStr(Store.K_REGION_CODE, code);
                updateRegion();
                if (dlg != null) dlg.dismiss();
                Toast.makeText(MainActivity.this,
                        "已选 " + label + "，重启 TikTok 生效",
                        Toast.LENGTH_SHORT).show();
            }
        });
        return c;
    }

    // ─────────── 宿主检测 ───────────

    /** 装了哪些宿主；读不到就当没装（<queries> 里已声明，正常都能读到）。 */
    private void detectHosts() {
        hasTt = hostVersion(HOST_A) != null || hostVersion(HOST_B) != null;
        hasX = hostVersion(HOST_X) != null;
    }

    private String hostVersion(String pkg) {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
            if (pi != null && pi.versionName != null) return pi.versionName;
        } catch (Throwable ignored) { }
        try {
            for (PackageInfo pi : getPackageManager().getInstalledPackages(0)) {
                if (pkg.equals(pi.packageName) && pi.versionName != null) return pi.versionName;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /**
     * 顶部宿主状态条：一行说清「装了谁、什么版本、适不适配」。
     * 原来是页内两张宿主卡，占掉半屏还没信息量；现在压成一条，功能区成了主角。
     */
    private View hostStrip() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, 0, 0, dp(12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        if (hasTt) row.addView(hostPill(HOST_A, "TikTok"));
        if (hasX)  row.addView(hostPill(HOST_X, "X"));
        if (!hasTt && !hasX) {
            TextView none = new TextView(this);
            none.setText("未检测到宿主");
            none.setTextColor(FAINT);
            none.setTextSize(12);
            row.addView(none);
        }
        box.addView(row);

        TextView scope = new TextView(this);
        scope.setText("适配 " + Compat.supportedList(HOST_A) + "（TikTok） / "
                + Compat.supportedList(HOST_X) + "（X）");
        scope.setTextColor(0xff4b5361);
        scope.setTextSize(9.5f);
        scope.setPadding(dp(2), dp(7), 0, 0);
        box.addView(scope);
        return box;
    }

    /** 单个宿主胶囊：绿点 = 已适配，红点 = 版本不在适配表里，灰点 = 未安装。 */
    private View hostPill(String pkg, String label) {
        String ver = hostVersion(pkg);
        boolean installed = ver != null;
        boolean ok = installed && Compat.adapted(pkg, ver);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(10), dp(6), dp(12), dp(6));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(100));
        bg.setColor(0x0dffffff);
        bg.setStroke(1, LINE);
        pill.setBackground(bg);

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(!installed ? 0xff3a4150 : (ok ? GREEN : BAD));
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dlp.rightMargin = dp(7);
        pill.addView(dot, dlp);

        TextView t = new TextView(this);
        t.setText(installed ? label + "  " + ver : label + " 未安装");
        t.setTextColor(installed ? TEXT : FAINT);
        t.setTextSize(11.5f);
        pill.addView(t);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        pill.setLayoutParams(lp);
        return pill;
    }

    // ─────────── 页脚 ───────────

    private void buildFooter(String hostWord, String second) {
        TextView tip = new TextView(this);
        tip.setText("改完开关后，把" + hostWord + "从最近任务划掉再打开。\n" + second);
        tip.setTextColor(FAINT);
        tip.setTextSize(11);
        tip.setLineSpacing(dp(5), 1f);
        tip.setPadding(dp(4), dp(4), dp(4), 0);
        target.addView(tip);

        TextView foot = new TextView(this);
        foot.setText("墨存 · 仅自用 · 不联网");
        foot.setTextColor(0xff3d4453);
        foot.setTextSize(10);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(16), 0, 0);
        target.addView(foot);
    }

    // ─────────── 行为 ───────────

    private void updateHeader() {
        if (headerChip == null) return;
        int on = 0;
        for (String k : SWITCH_KEYS) if (Store.getBool(k, true)) on++;
        headerChip.setText(on + " / " + SWITCH_KEYS.length + " 已开启");
        headerChip.setTextColor(on > 0 ? CYAN : FAINT);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(100));
        g.setColor(on > 0 ? 0x1A25f4ee : 0x14202836);
        g.setStroke(1, on > 0 ? 0x4425f4ee : 0x22ffffff);
        headerChip.setBackground(g);
    }

    private void resetAll() {
        Store.setBool(Store.K_SAVE_BUTTON, true);
        Store.setBool(Store.K_ALBUM_CLEAN, true);
        Store.setBool(Store.K_SHARE_PANEL, true);
        Store.setBool(Store.K_PURIFY, true);
        Store.setBool(Store.K_SIM_REGION, true);
        Store.setBool(Store.K_VIDEO_CLEAN, false);
        Store.setBool(Store.K_SAVE_OVERRIDE, false);
        Store.setStr(Store.K_REGION_CODE, "US");
        for (Runnable r : painters) {
            try { r.run(); } catch (Throwable ignored) { }
        }
        updateHeader();
        updateRegion();
        Toast.makeText(this, "已恢复默认", Toast.LENGTH_SHORT).show();
    }

    // ─────────── 组件 ───────────

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD_TOP);
        g.setCornerRadius(dp(12));          // M3 shape: medium
        g.setStroke(1, CARD_STROKE);
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView caption(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(DIM);
        t.setTextSize(12);
        t.setLetterSpacing(0.01f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(44);
        v.setLayoutParams(lp);
        return v;
    }

    private View iconBlock(String glyph, int color) {
        TextView v = new TextView(this);
        v.setText(glyph);
        v.setTextSize(13);
        v.setTextColor(color);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        int s = dp(32);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(withAlpha(color, 0x24));
        g.setStroke(1, withAlpha(color, 0x44));
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return v;
    }

    private View switchRow(String glyph, int iconColor, String label, String desc,
                           final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));

        row.addView(iconBlock(glyph, iconColor));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(15);
        col.addView(t);

        TextView ds = new TextView(this);
        ds.setText(desc);
        ds.setTextColor(DIM);
        ds.setTextSize(11);
        ds.setPadding(0, dp(3), 0, 0);
        ds.setLineSpacing(dp(2), 1f);
        col.addView(ds);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(12);
        row.addView(col, clp);
        row.addView(toggle(key, def));
        return row;
    }

    /** 自绘胶囊开关：不依赖 OEM 的 Switch（实测在本机上被挤成两个字）。 */
    private View toggle(final String key, final boolean def) {
        final FrameLayout box = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(50), dp(30));
        lp.leftMargin = dp(12);
        box.setLayoutParams(lp);

        final View track = new View(this);
        box.addView(track, new FrameLayout.LayoutParams(dp(50), dp(30)));

        final View thumb = new View(this);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(dp(24), dp(24));
        tlp.leftMargin = dp(3);
        tlp.topMargin = dp(3);
        thumb.setLayoutParams(tlp);
        box.addView(thumb);

        final boolean[] cur = { Store.getBool(key, def) };
        paintToggle(track, thumb, cur[0], false);

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                cur[0] = !cur[0];
                Store.setBool(key, cur[0]);
                paintToggle(track, thumb, cur[0], true);
                updateHeader();
            }
        });

        painters.add(new Runnable() {
            @Override public void run() {
                cur[0] = Store.getBool(key, def);
                paintToggle(track, thumb, cur[0], true);
            }
        });
        return box;
    }

    private void paintToggle(View track, View thumb, boolean on, boolean animate) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(100));
        g.setColor(on ? ACCENT : TRACK_OFF);
        if (!on) g.setStroke(1, 0x33ffffff);
        track.setBackground(g);

        GradientDrawable tg = new GradientDrawable();
        tg.setShape(GradientDrawable.OVAL);
        tg.setColor(on ? 0xffffffff : THUMB_OFF);
        thumb.setBackground(tg);
        thumb.setElevation(on ? dp(1) : 0f);

        float target = on ? dp(23) : 0f;
        if (animate) thumb.animate().translationX(target).setDuration(150).start();
        else thumb.setTranslationX(target);
    }

    private TextView pillButton(String text, boolean primary) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? 0xffffffff : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(100));
        if (primary) {
            g.setColors(new int[]{ 0xffff4d70, ACCENT });
            g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        } else {
            g.setColor(0xff262c3a);
            g.setStroke(1, 0x22ffffff);
        }
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    private View space(int px) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(px, 1));
        return v;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | ((alpha & 0xff) << 24);
    }

    // ─────────── 尺寸 ───────────

    private float density() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float dd = dm.density;
        if (dd < 1.5f && dm.widthPixels > 0) dd = dm.widthPixels / 411f;
        return dd;
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(28);
    }

    private int navBarHeight() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private int screenH() {
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getMetrics(dm);
            return dm.heightPixels;
        } catch (Throwable t) { return dp(640); }
    }

    private int dp(int v) {
        return Math.round(v * d);
    }
}
