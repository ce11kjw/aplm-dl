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
    // ── 下面这一组都随明暗切换在 applyTheme() 里成对赋值 ──
    private int BG_TOP      = 0xff141218;   // surface
    private int BG_BOTTOM   = 0xff141218;
    private int CARD_TOP    = 0xff211f26;   // surfaceContainer
    private int CARD_BOTTOM = 0xff2b2930;   // surfaceContainerHigh
    private int CARD_STROKE = 0x00000000;   // M3 filled card 无描边
    private int TEXT        = 0xffe6e0e9;   // onSurface
    private int DIM         = 0xffcac4d0;   // onSurfaceVariant
    private int FAINT       = 0xff938f99;   // outline
    private int LINE        = 0xff49454f;   // outlineVariant
    private int TRACK_OFF   = 0xff49454f;   // 开关轨道（关）
    private int THUMB_OFF   = 0xffcac4d0;   // 开关滑块（关）
    private int BAD         = 0xffffb4ab;   // error
    private int NAV_BG      = 0xff1f1f26;   // 悬浮底栏
    // 主色：applyTheme 里按「明暗 + 色板」取值，开关/导航/按钮都引用它们
    private int ACCENT      = 0xffffb3b8;
    private int ON_ACCENT   = 0xff69001a;
    private int ACCENT_CTR  = 0xff93002a;
    private int ON_ACC_CTR  = 0xffffd9dc;
    private int LOG_BG      = 0xff0b0c10;   // 日志框
    private int LOG_FG      = 0xffc9d1d9;

    /** 当前是不是深色。applyTheme 里定下来，供系统栏图标反色用。 */
    private boolean dark = true;

    private static final int CYAN        = 0xff25f4ee;
    private static final int GREEN       = 0xff3ddc84;

    /** M3 深色色板：primary / onPrimary / primaryContainer / onPrimaryContainer。 */
    private static final int[][] THEMES = {
            //                                  ── 深色（tonal 80/20/30/90）──    ── 浅色（tonal 40/100/90/10）──
            { 0xffffb3b8, 0xff69001a, 0xff93002a, 0xffffd9dc,  0xff984061, 0xffffffff, 0xffffd9e2, 0xff3e001d }, // 玫瑰
            { 0xffa8c7fa, 0xff00325b, 0xff0842a0, 0xffd3e3fd,  0xff415f91, 0xffffffff, 0xffd6e3ff, 0xff001b3e }, // 蓝
            { 0xffb1d18a, 0xff0e2a00, 0xff354e16, 0xffcdeba4,  0xff4c662b, 0xffffffff, 0xffcdeba4, 0xff111f00 }, // 绿
            { 0xffd0bcff, 0xff381e72, 0xff4f378b, 0xffeaddff,  0xff6750a4, 0xffffffff, 0xffeaddff, 0xff21005d }, // 紫
            { 0xffffb68a, 0xff552100, 0xff783200, 0xffffdcc6,  0xff8b5000, 0xffffffff, 0xffffdcc6, 0xff2d1600 }, // 橙
    };

    /** 显示模式：跟随系统 / 浅色 / 深色。跟随系统时白天浅、晚上深（系统夜间模式按时段切）。 */
    private static final String K_NIGHT = "ui_night";
    private static final String[] NIGHT_NAMES = { "跟随系统", "按时间", "浅色", "深色" };
    private static final String[] NIGHT_VALS  = { "system", "auto", "light", "dark" };
    /** 「按时间」的深色时段：晚 6 点到早 6 点。 */
    private static final int NIGHT_FROM = 18, NIGHT_TO = 6;
    private static final String[] THEME_NAMES = { "玫瑰", "蓝", "绿", "紫", "橙" };
    private static final String K_THEME = "ui_theme";

    private static final String[] QUALITY_NAMES = { "最高", "720p", "最低" };

    private static final String HOST_A = "com.zhiliaoapp.musically";
    private static final String HOST_B = "com.ss.android.ugc.trill";
    private static final String HOST_X = "com.twitter.android";

    private static final String[] SWITCH_KEYS = {
            Store.K_SAVE_BUTTON, Store.K_ALBUM_CLEAN, Store.K_SHARE_PANEL,
            Store.K_PURIFY, Store.K_SIM_REGION
    };

    /** 装了哪一族宿主，决定下面显示哪些区块。只装 X 的人不该看到 TikTok 的开关。 */
    private boolean hasTt, hasX;

    /** 四个页面：TikTok / X / 日志 / 设置。 */
    private LinearLayout ttPage, xPage, logPage, setPage;
    /** 构建目标容器：下面各 build* 方法都往这里加（避免每个方法都传容器）。 */
    private LinearLayout target;
    /** 底部导航：一张表管四个 tab 的页面和导航格。 */
    private final List<Tab> tabs = new ArrayList<>();
    private Tab logTab;
    private ScrollView scroll;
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
        // ★ 让 L 在这个进程也能定位到自己的私有目录：App 自己打的日志、
        //   以及宿主投递进来的日志，都落在 files/aplm-dl2.log
        com.aplm123.dl2.core.Ctx.set(getApplicationContext());
        applyTheme();
        detectHosts();

        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(BG_BOTTOM);
        int uiFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!dark) {
            // 浅色底上系统图标必须是深色，否则白字看不见
            uiFlags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);

        // 竖着分两段：可滚的内容区 + 固定在底部的导航栏。
        // 导航放下面是因为「设置」类 App 的操作都在下半屏，手指够得着；
        // 顶部只留标题，不再放页签。
        // FrameLayout：内容铺满，导航浮在内容上面（不占一条通栏）
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(BG_TOP);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int px = dp(18);
        // 底部多留一块：悬浮栏是浮在内容上的，不留白最后一张卡片会被压住
        root.setPadding(px, statusBarHeight() + dp(14), px, dp(104) + navBarHeight());
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildHero();
        root.addView(hostStrip());

        ttPage = page();
        xPage = page();
        logPage = page();
        setPage = page();
        if (hasTt) fillTt();
        if (hasX)  fillX();
        fillLog();
        fillSettings();

        if (!hasTt && !hasX) root.addView(emptyCard());
        if (hasTt) tabs.add(new Tab(ttPage, "TikTok", I_PLAY));
        if (hasX)  tabs.add(new Tab(xPage, "X", I_X));
        logTab = new Tab(logPage, "日志", I_LOG);
        tabs.add(logTab);
        tabs.add(new Tab(setPage, "设置", I_SET));
        for (Tab t : tabs) root.addView(t.page);

        outer.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.gravity = Gravity.BOTTOM;
        nlp.leftMargin = dp(14);
        nlp.rightMargin = dp(14);
        nlp.bottomMargin = navBarHeight() + dp(12);
        outer.addView(bottomNav(), nlp);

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

        setContentView(outer);
        updateHeader();
        updateRegion();
        // 换主题会 recreate，回来还停在原来那页
        int last = 0;
        try { last = Integer.parseInt(Store.getStr("ui_tab", "0")); } catch (Throwable ignored) { }
        showPage(Math.max(0, Math.min(last, tabs.size() - 1)));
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
        ib.setColor(withAlpha(TEXT, dark ? 0x12 : 0x0c));
        ib.setStroke(1, withAlpha(TEXT, 0x22));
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
        t.setTextColor(dark ? 0xffff8aa3 : 0xffc2185b);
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

    // ─────────── 底部导航 ───────────

    private static final int I_PLAY = 0, I_X = 1, I_LOG = 2, I_SET = 3;

    /** 一个 tab = 一页内容 + 一格导航。 */
    private final class Tab {
        final View page;
        final String label;
        final int icon;
        View nav;
        NavIcon navIcon;
        TextView navLabel;

        Tab(View page, String label, int icon) {
            this.page = page;
            this.label = label;
            this.icon = icon;
        }
    }

    /** 悬浮底栏：圆角卡片浮在内容上，四周留边，不贴屏幕底边。 */
    private View bottomNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(5), dp(6), dp(5));

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(26));
        g.setColor(NAV_BG);                  // 悬浮栏比页面底色亮一档
        g.setStroke(1, withAlpha(TEXT, dark ? 0x18 : 0x10));   // 浮起来才看得出边界
        bar.setBackground(g);
        bar.setElevation(dp(12));

        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            Tab t = tabs.get(i);

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(6), 0, dp(6));
            item.setClickable(true);
            item.setBackground(touchable());

            NavIcon ic = new NavIcon(this, t.icon);
            item.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView lb = new TextView(this);
            lb.setText(t.label);
            lb.setTextSize(10);
            lb.setGravity(Gravity.CENTER);
            lb.setPadding(0, dp(3), 0, 0);
            item.addView(lb);

            t.nav = item;
            t.navIcon = ic;
            t.navLabel = lb;

            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(idx); }
            });
            bar.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return bar;
    }

    private void showPage(int which) {
        if (which < 0 || which >= tabs.size()) return;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            boolean on = i == which;
            t.page.setVisibility(on ? View.VISIBLE : View.GONE);
            if (t.navIcon != null) t.navIcon.setColor(on ? ACCENT : FAINT);
            if (t.navLabel != null) {
                t.navLabel.setTextColor(on ? ACCENT : FAINT);
                t.navLabel.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
        scroll.scrollTo(0, 0);
        Store.setStr("ui_tab", String.valueOf(which));
        if (tabs.get(which).page == logPage) refreshLog();
    }

    private void setVis(View v, boolean on) {
        if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** 导航图标：不引 res，Canvas 直绘，随选中态换色。 */
    private final class NavIcon extends View {
        private final int kind;
        private int color = FAINT;
        private final android.graphics.Paint p =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        NavIcon(android.content.Context c, int kind) { super(c); this.kind = kind; }

        void setColor(int c) { color = c; invalidate(); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float s = Math.min(w, h) * 0.30f;

            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, d * 1.6f));
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            p.setColor(color);

            switch (kind) {
                case I_PLAY:
                    c.drawRoundRect(new android.graphics.RectF(
                            cx - s, cy - s * 0.82f, cx + s, cy + s * 0.82f), dp(4), dp(4), p);
                    android.graphics.Path tri = new android.graphics.Path();
                    tri.moveTo(cx - s * 0.30f, cy - s * 0.42f);
                    tri.lineTo(cx + s * 0.44f, cy);
                    tri.lineTo(cx - s * 0.30f, cy + s * 0.42f);
                    tri.close();
                    c.drawPath(tri, p);
                    break;
                case I_X:
                    c.drawLine(cx - s, cy - s, cx + s, cy + s, p);
                    c.drawLine(cx + s, cy - s, cx - s, cy + s, p);
                    break;
                case I_LOG:
                    c.drawLine(cx - s, cy - s, cx + s, cy - s, p);
                    c.drawLine(cx - s, cy, cx + s * 0.45f, cy, p);
                    c.drawLine(cx - s, cy + s, cx + s * 0.72f, cy + s, p);
                    break;
                default:
                    c.drawLine(cx - s, cy - s * 0.55f, cx + s, cy - s * 0.55f, p);
                    c.drawLine(cx - s, cy + s * 0.55f, cx + s, cy + s * 0.55f, p);
                    c.drawCircle(cx + s * 0.34f, cy - s * 0.55f, s * 0.30f, p);
                    c.drawCircle(cx - s * 0.34f, cy + s * 0.55f, s * 0.30f, p);
                    break;
            }
        }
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

        card.addView(bar);

        logView = new TextView(this);
        logView.setTextSize(9);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(LOG_FG);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(1), 1f);
        logView.setPadding(dp(10), dp(10), dp(10), dp(10));
        logView.setText("点「刷新」读取。日志由宿主实时写进本 App 的私有目录，不需要 root。");

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(LOG_BG);
        sv.setBackground(bg);
        sv.addView(logView);
        card.addView(sv);

        card.addView(divider());
        card.addView(factRow("路径", "本 App 私有目录 files/aplm-dl2.log（宿主实时写入）"));
        target.addView(card);

        refreshLog();
    }

    // ─────────── 设置页 ───────────

    /**
     * 设置页只放「App 自己的事」：日志、诊断、更新、关于。
     * 功能开关留在 TikTok / X 页 —— 那里才有「开了会发生什么」的上下文。
     */
    private void fillSettings() {
        target = setPage;

        setPage.addView(group("外观"));
        LinearLayout look = card();
        look.addView(themeRow());
        look.addView(divider(0));
        look.addView(actionRow("显示模式", NIGHT_NAMES[nightIndex()] + " · 点按切换",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickNight(); }
                }));
        setPage.addView(look);

        setPage.addView(group("下载"));
        LinearLayout dlq = card();
        dlq.addView(actionRow("下载清晰度", QUALITY_NAMES[qualityIndex()] + " · 点按切换",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickQuality(); }
                }));
        setPage.addView(dlq);

        setPage.addView(group("维护"));

        LinearLayout m = card();
        m.addView(actionRow("打开日志", "查看宿主最近的运行记录", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (logTab != null) showPage(tabs.indexOf(logTab));
            }
        }));
        m.addView(divider(0));
        m.addView(actionRow("清空日志", "只删本机这份副本，不影响宿主", new View.OnClickListener() {
            @Override public void onClick(View v) { clearLog(); }
        }));
        m.addView(divider(0));
        m.addView(actionRow("复制诊断信息", "版本 / 宿主 / 日志通道状态", new View.OnClickListener() {
            @Override public void onClick(View v) { copyDiag(); }
        }));
        setPage.addView(m);

        setPage.addView(group("关于"));

        LinearLayout a = card();
        a.addView(actionRow("版本", versionName() + "  (" + versionCode() + ")", null));
        a.addView(divider(0));
        a.addView(actionRow("检查更新", "从 GitHub Releases 取最新版", new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(); }
        }));
        a.addView(divider(0));
        a.addView(actionRow("项目主页", "github.com/ce11kjw/aplm-dl", new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl("https://github.com/ce11kjw/aplm-dl"); }
        }));
        a.addView(divider(0));
        a.addView(actionRow("免责声明", null, new View.OnClickListener() {
            @Override public void onClick(View v) { showDisclaimer(); }
        }));
        setPage.addView(a);

        LinearLayout note = card();
        note.addView(caption("说明"));
        TextView t = new TextView(this);
        t.setText("本 App 只是模块的界面：真正的下载逻辑跑在 LSPosed 注入的宿主进程里。"
                + "模块没启用时，这里能看能改，但 TikTok / X 不会有任何变化。");
        t.setTextColor(DIM);
        t.setTextSize(11.5f);
        t.setLineSpacing(dp(3), 1f);
        note.addView(t);
        setPage.addView(note);
    }

    /** 分组标题（卡片外，左对齐，类似系统设置的 section header）。 */
    private View group(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(FAINT);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(4), dp(10), dp(4), dp(8));
        return t;
    }

    /** 设置项：标题 + 说明 + 右箭头；l 为 null 时是只读行（版本号那种）。 */
    private View actionRow(String label, String value, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));
        if (l != null) {
            row.setClickable(true);
            row.setBackground(touchable());
            row.setOnClickListener(l);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(15);
        col.addView(t);

        if (value != null && value.length() > 0) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextColor(FAINT);
            v.setTextSize(11);
            v.setPadding(0, dp(3), 0, 0);
            col.addView(v);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (l != null) {
            TextView chev = new TextView(this);
            chev.setText("\u203A");
            chev.setTextColor(FAINT);
            chev.setTextSize(20);
            chev.setPadding(dp(8), 0, 0, 0);
            row.addView(chev);
        }
        return row;
    }

    // ── 设置页的三个动作 ──

    private void clearLog() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "aplm-dl2.log");
            boolean ok = !f.exists() || f.delete();
            if (ok && logView != null) logView.setText("日志已清空");
            toast(ok ? "日志已清空" : "删除失败");
        } catch (Throwable t) {
            toast("删除失败：" + t.getMessage());
        }
    }

    private void copyDiag() {
        StringBuilder b = new StringBuilder();
        b.append("墨存 ").append(versionName()).append(" (").append(versionCode()).append(")\n");
        b.append("包名 ").append(getPackageName()).append('\n');
        b.append("TikTok ").append(hostState(HOST_A)).append('\n');
        b.append("X ").append(hostState(HOST_X)).append('\n');
        b.append("日志 ").append(logSizeText()).append('\n');
        b.append("日志通道 ").append(bridgeGot ? "广播有回信" : "本地副本");
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("墨存诊断", b.toString()));
            toast("诊断信息已复制");
        } catch (Throwable t) {
            toast("复制失败：" + t.getMessage());
        }
    }

    private void checkUpdate() {
        toast("正在检查…");
        new Thread(new Runnable() {
            @Override public void run() {
                String latest = null;
                java.net.HttpURLConnection c = null;
                try {
                    java.net.URL u = new java.net.URL(
                            "https://api.github.com/repos/ce11kjw/aplm-dl/releases/latest");
                    c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    if (c.getResponseCode() == 200) {
                        java.io.InputStream in = c.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        in.close();
                        org.json.JSONObject o = new org.json.JSONObject(bo.toString("UTF-8"));
                        String tag = o.optString("tag_name", null);
                        if (tag != null) latest = tag.startsWith("dl2-v") ? tag.substring(5) : tag;
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
                final String v = latest;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (v == null) { toast("检查失败，稍后再试"); return; }
                        if (v.equals(versionName())) toast("已是最新版本 " + v);
                        else toast("发现新版本 " + v + "，去项目主页下载");
                    }
                });
            }
        }, "upd").start();
    }

    private void openUrl(String url) {
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)));
        } catch (Throwable t) {
            toast("没有可用的浏览器");
        }
    }

    private void showDisclaimer() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("免责声明")
                .setMessage("本工具仅用于备份自己有权访问的公开视频，不存储、不上传任何内容。"
                        + "请遵守当地法律与平台条款，不要用于二次分发或商业用途。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private String hostState(String pkg) {
        String v = hostVersion(pkg);
        return (v == null || v.length() == 0) ? "未安装" : "v" + v;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) { return "-"; }
    }

    private int versionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28
                    ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) { return 0; }
    }

    private String logSizeText() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "aplm-dl2.log");
            if (!f.exists()) return "无";
            long n = f.length();
            if (n < 1024) return n + " B";
            if (n < 1048576) return (n / 1024) + " KB";
            return (n / 1048576) + " MB";
        } catch (Throwable t) { return "?"; }
    }

    // ─────────── 主题 ───────────

    /** 把明暗 + 色板写进 token；必须在建视图之前调用。 */
    private void applyTheme() {
        dark = isDarkNow();
        int[] t = THEMES[themeIndex()];
        ACCENT = dark ? t[0] : t[4];
        ON_ACCENT = dark ? t[1] : t[5];
        ACCENT_CTR = dark ? t[2] : t[6];
        ON_ACC_CTR = dark ? t[3] : t[7];

        if (dark) {
            BG_TOP = 0xff141218; BG_BOTTOM = 0xff141218;
            CARD_TOP = 0xff211f26; CARD_BOTTOM = 0xff2b2930;
            TEXT = 0xffe6e0e9; DIM = 0xffcac4d0; FAINT = 0xff938f99;
            LINE = 0xff49454f; BAD = 0xffffb4ab;
            TRACK_OFF = 0xff49454f; THUMB_OFF = 0xffcac4d0;
            NAV_BG = 0xff1f1f26; LOG_BG = 0xff0b0c10; LOG_FG = 0xffc9d1d9;
        } else {
            BG_TOP = 0xfff7f7fa; BG_BOTTOM = 0xfff7f7fa;
            CARD_TOP = 0xffffffff; CARD_BOTTOM = 0xfff2f2f7;
            TEXT = 0xff1a1a1e; DIM = 0xff5a5a63; FAINT = 0xff8a8a94;
            LINE = 0xffe3e3ea; BAD = 0xffb3261e;
            TRACK_OFF = 0xffdcdce4; THUMB_OFF = 0xff8a8a94;
            NAV_BG = 0xffffffff; LOG_BG = 0xfff4f4f8; LOG_FG = 0xff1d1b20;
        }
    }

    private boolean isDarkNow() {
        String m = Store.getStr(K_NIGHT, "system");
        if ("light".equals(m)) return false;
        if ("dark".equals(m)) return true;
        if ("auto".equals(m)) {
            int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            return h >= NIGHT_FROM || h < NIGHT_TO;
        }
        try {
            int ui = getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return ui == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return true;
        }
    }

    private int nightIndex() {
        String m = Store.getStr(K_NIGHT, "system");
        for (int i = 0; i < NIGHT_VALS.length; i++) if (NIGHT_VALS[i].equals(m)) return i;
        return 0;
    }

    private int themeIndex() {
        try {
            int i = Integer.parseInt(Store.getStr(K_THEME, "0"));
            return Math.max(0, Math.min(THEMES.length - 1, i));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 换主题只能重建界面：颜色分散在几十个已创建的 View 背景里，逐个刷不如重来。 */
    private void pickTheme() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("主题色")
                .setSingleChoiceItems(THEME_NAMES, themeIndex(),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                Store.setStr(K_THEME, String.valueOf(which));
                                d.dismiss();
                                recreate();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private int qualityIndex() {
        try {
            return Math.max(0, Math.min(2, Integer.parseInt(Store.getStr(Store.K_QUALITY, "0"))));
        } catch (Throwable t) {
            return 0;
        }
    }

    private void pickQuality() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("下载清晰度")
                .setSingleChoiceItems(QUALITY_NAMES, qualityIndex(),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                Store.setStr(Store.K_QUALITY, String.valueOf(which));
                                d.dismiss();
                                recreate();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 最近下载：TikTok 用 dl_history，X 用 x_history，两个键互不混。 */
    private View recentCard(final String key) {
        LinearLayout c = card();
        c.addView(caption("最近下载"));
        final TextView body = new TextView(this);
        String v = Store.getStr(key, "");
        body.setText(v.trim().length() == 0 ? "还没有记录。下载成功后这里会列出最近 30 条。" : v);
        body.setTextColor(DIM);
        body.setTextSize(11.5f);
        body.setLineSpacing(dp(3), 1f);
        c.addView(body);

        TextView clear = chip("清空记录");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Store.setStr(key, "");
                body.setText("还没有记录。");
            }
        });
        c.addView(space(dp(10)));
        c.addView(clear);
        return c;
    }

    private void pickNight() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("显示模式")
                .setSingleChoiceItems(NIGHT_NAMES, nightIndex(),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                Store.setStr(K_NIGHT, NIGHT_VALS[which]);
                                d.dismiss();
                                recreate();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 设置页的「主题色」行：左边一个当前主色的圆点。 */
    private View themeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));
        row.setClickable(true);
        row.setBackground(touchable());
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickTheme(); }
        });

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(ACCENT);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(18), dp(18));
        dlp.rightMargin = dp(12);
        row.addView(dot, dlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText("主题色");
        t.setTextColor(TEXT);
        t.setTextSize(15);
        col.addView(t);

        TextView v = new TextView(this);
        v.setText(THEME_NAMES[themeIndex()] + " · 点按更换");
        v.setTextColor(FAINT);
        v.setTextSize(11);
        v.setPadding(0, dp(3), 0, 0);
        col.addView(v);

        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(this);
        chev.setText("\u203A");
        chev.setTextColor(FAINT);
        chev.setTextSize(20);
        chev.setPadding(dp(8), 0, 0, 0);
        row.addView(chev);
        return row;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private TextView chip(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12);
        t.setTextColor(TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(36));
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(CARD_BOTTOM);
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

        // ① 本地副本：宿主进程通过 LogProvider 已经写进来的那份，直接读，秒出
        String local = com.aplm123.dl2.core.L.tail(400);
        if (local != null && local.trim().length() > 0) {
            logView.setText(local);
        } else {
            logView.setText("读取中…");
        }

        // ② 顺手问一次还在运行的宿主进程 —— 比本地文件更新（能拿到最后 400ms 内的行）
        com.aplm123.dl2.core.LogBridge.pull(this, pkg);
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (seq != bridgeSeq || bridgeGot) return;
                if (seq == bridgeSeq && logView != null) logView.setText(readLog(pkg));
            }
        }, 1200);
    }

    /**
     * 读的是**本 App 自己的私有文件**：宿主进程把日志实时写进
     * getFilesDir()/aplm-dl2.log，App 读自己的文件天然有权限。
     * 不需要 root，也不需要「所有文件访问」—— 之前那条路是被 Android 11+
     * 的分区存储封死的，给多大权限都读不到别的 App 的 Android/data。
     */
    private String readLog(String pkg) {
        String local = com.aplm123.dl2.core.L.tail(400);
        if (local != null && local.trim().length() > 0) return local;
        return "还没有日志。\n\n"
                + "日志是宿主跑起来之后才有的，先确认两件事：\n"
                + "1) LSPosed 里勾选了「墨存」，作用域勾上 " + pkg + "\n"
                + "2) 强停 " + pkg + " 再打开，随便刷两下\n\n"
                + "日志由宿主进程写进本 App 私有目录，不需要 root，也不用授「所有文件访问」。";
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

        card.addView(switchRow("存", 0xffff8aa3, "保存按钮",
                "作者关掉下载时，原生保存按钮仍然出现", Store.K_SAVE_BUTTON, true));
        card.addView(divider());
        card.addView(switchRow("图", 0xff9aa8ff, "图集",
                "多图作品保存时去掉水印", Store.K_ALBUM_CLEAN, true));
        card.addView(divider());
        card.addView(switchRow("享", 0xff5ad2a0, "分享面板",
                "底栏加「存封面 / 存头像」", Store.K_SHARE_PANEL, true));
        card.addView(divider());
        card.addView(switchRow("净", 0xff4fc3d9, "净化",
                "去信息流广告、赞助角标、付费墙", Store.K_PURIFY, true));
        card.addView(divider());
        card.addView(switchRow("区", 0xffe0a35a, "地区伪装",
                "改 SIM 归属地，刷出目标地区内容", Store.K_SIM_REGION, true));

        target.addView(card);
        target.addView(recentCard("dl_history"));
    }

    private void buildXFeatures() {
        LinearLayout card = card();
        card.addView(caption("功能"));

        card.addView(switchRow("下", 0xffff8aa3, "视频下载",
                "点下载不再跳 Premium，直取最高码率 mp4", Store.K_TW_DOWNLOAD, true));
        card.addView(divider());
        card.addView(switchRow("显", 0xff9aa8ff, "显示下载项",
                "服务端没给权限时，也让 X 菜单里出现「下载视频」", Store.K_TW_SHOW_DL, true));
        card.addView(divider());
        card.addView(switchRow("链", 0xff5ad2a0, "复制即下载",
                "没有下载项时，长按复制链接就自动开始下载", Store.K_TW_CLIP, true));
        card.addView(divider());
        card.addView(switchRow("锁", 0xff4fc3d9, "解锁权限",
                "本地伪造已订阅判定，付费墙不再出现", Store.K_TW_UNLOCK, true));
        card.addView(divider());
        card.addView(switchRow("墙", 0xffe0a35a, "去推销",
                "拦掉「订阅以解锁」的跳转页", Store.K_TW_PAYWALL, false));

        card.addView(divider());
        card.addView(factRow("产物位置", "Movies/aplm-dl/x_<推文id>_<码率>k.mp4"));
        target.addView(card);
        target.addView(recentCard("x_history"));
    }

    /** 一行「名称 —— 值」，用于只读信息（不占一个开关的位置）。 */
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
        regionBadge.setTextColor(dark ? 0xffff8aa3 : 0xffc2185b);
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
                    new int[]{ CARD_BOTTOM, BG_TOP });
            sg.setCornerRadii(new float[]{
                    dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0 });
            sg.setStroke(1, withAlpha(TEXT, 0x28));
            sheet.setBackground(sg);

            View grip = new View(this);
            GradientDrawable gg = new GradientDrawable();
            gg.setCornerRadius(dp(100));
            gg.setColor(FAINT);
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
                cur ? new int[]{ withAlpha(ACCENT, 0x38), withAlpha(ACCENT, 0x1c) }
                    : new int[]{ CARD_BOTTOM, CARD_TOP });
        g.setCornerRadius(dp(14));
        g.setStroke(1, cur ? withAlpha(ACCENT, 0xaa) : withAlpha(TEXT, 0x1c));
        c.setBackground(g);
        c.setClickable(true);

        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(cur ? ACCENT : TEXT);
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
        scope.setTextColor(FAINT);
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
        bg.setColor(withAlpha(TEXT, dark ? 0x0f : 0x08));
        bg.setStroke(1, LINE);
        pill.setBackground(bg);

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(!installed ? FAINT : (ok ? GREEN : BAD));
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
        foot.setTextColor(FAINT);
        foot.setTextSize(10);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(16), 0, 0);
        target.addView(foot);
    }

    // ─────────── 行为 ───────────

    private void updateHeader() {
        if (headerChip == null) return;
        // 只统计「这台机器上真的存在」的开关：只装 X 的人不该看到 5/10
        int on = 0, total = 0;
        if (hasTt) {
            total += SWITCH_KEYS.length;
            for (String k : SWITCH_KEYS) if (Store.getBool(k, true)) on++;
        }
        if (hasX) {
            String[] xk = { Store.K_TW_DOWNLOAD, Store.K_TW_SHOW_DL, Store.K_TW_CLIP,
                    Store.K_TW_UNLOCK, Store.K_TW_PAYWALL };
            boolean[] xd = { true, true, true, true, false };
            total += xk.length;
            for (int i = 0; i < xk.length; i++) if (Store.getBool(xk[i], xd[i])) on++;
        }
        if (total == 0) {
            headerChip.setText("未检测到宿主");
            headerChip.setTextColor(FAINT);
            GradientDrawable eg = new GradientDrawable();
            eg.setCornerRadius(dp(100));
            eg.setColor(withAlpha(ACCENT, 0x14));
            headerChip.setBackground(eg);
            return;
        }
        headerChip.setText(on + " / " + total + " 已开启");
        headerChip.setTextColor(on > 0 ? CYAN : FAINT);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(100));
        g.setColor(on > 0 ? withAlpha(GREEN, 0x1a) : withAlpha(ACCENT, 0x14));
        g.setStroke(1, on > 0 ? withAlpha(GREEN, 0x44) : withAlpha(TEXT, 0x22));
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

    private View divider() { return divider(54); }

    /** insetDp=0 用于设置页（没有图标列，线要通到边）。 */
    private View divider(int insetDp) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(insetDp);
        v.setLayoutParams(lp);
        return v;
    }

    /** 浅色底上把强调色压深一档，否则淡粉/淡青在白色卡片上对比不够。 */
    private int ramp(int c) {
        if (dark) return c;
        int r = (int) (((c >> 16) & 0xff) * 0.68f);
        int g = (int) (((c >> 8) & 0xff) * 0.68f);
        int b = (int) ((c & 0xff) * 0.68f);
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    private View iconBlock(String glyph, int color) {
        color = ramp(color);
        TextView v = new TextView(this);
        v.setText(glyph);
        v.setTextSize(14);
        v.setTextColor(color);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        int s = dp(40);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(withAlpha(color, 0x22));
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return v;
    }

    private View switchRow(String glyph, int iconColor, String label, String desc,
                           final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));
        // 整行可点，不必瞄准 52dp 的开关 —— 手机上一排开关最容易点空的就是这一步
        row.setClickable(true);
        row.setBackground(touchable());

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
        ds.setTextSize(11.5f);
        ds.setPadding(0, dp(3), 0, 0);
        ds.setLineSpacing(dp(2), 1f);
        col.addView(ds);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(14);
        clp.rightMargin = dp(12);
        row.addView(col, clp);

        final View sw = toggle(key, def);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.performClick(); }
        });
        return row;
    }

    /** 40dp 高的触控反馈区：点按有底色变化，避免「点了没反应」的错觉。 */
    private Drawable touchable() {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(0x00000000);
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setCornerRadius(dp(10));
        pressed.setColor(withAlpha(TEXT, dark ? 0x16 : 0x0c));
        s.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        s.addState(new int[]{}, g);
        return s;
    }

    /** 自绘胶囊开关：不依赖 OEM 的 Switch（实测在本机上被挤成两个字）。 */
    private View toggle(final String key, final boolean def) {
        final FrameLayout box = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(32));
        lp.leftMargin = dp(12);
        box.setLayoutParams(lp);

        final View track = new View(this);
        box.addView(track, new FrameLayout.LayoutParams(dp(52), dp(32)));

        final View thumb = new View(this);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(dp(26), dp(26));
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
        if (!on) g.setStroke(1, withAlpha(TEXT, 0x33));
        track.setBackground(g);

        GradientDrawable tg = new GradientDrawable();
        tg.setShape(GradientDrawable.OVAL);
        tg.setColor(on ? ON_ACCENT : FAINT);
        thumb.setBackground(tg);
        thumb.setElevation(on ? dp(1) : 0f);

        // 52 - 26 - 3 - 3 = 20：写死 23 会滑出轨道 3dp
        float target = on ? dp(20) : 0f;
        if (animate) thumb.animate().translationX(target).setDuration(150).start();
        else thumb.setTranslationX(target);
    }

    /** M3 按钮：filled（primary）/ tonal（secondary），统一 48dp 高。 */
    private TextView pillButton(String text, boolean primary) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? ON_ACCENT : ACCENT);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setPadding(dp(18), dp(12), dp(18), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor(primary ? ACCENT : withAlpha(ACCENT, 0x1f));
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
