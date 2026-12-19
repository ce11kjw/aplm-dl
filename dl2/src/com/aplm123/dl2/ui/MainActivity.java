package com.aplm123.dl2.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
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
 * 设计方向（Linear 式克制）：
 *   ① 去饱和近黑基底 + 单一强调色（只出现在开启态开关 / 选中 tab / 主按钮）
 *   ② 卡片圆角 16、无描边、靠底色分层；控件圆角 10；胶囊 999
 *   ③ 统一 Canvas 线性图标（Icons），不再用单字汉字块
 *   ④ 底栏为标准贴底 NavigationBar（M3：指示胶囊 + 图标 + 标签）
 *   ⑤ 所有弹层都是底部 sheet（Widgets.options / confirm / message）
 */
public final class MainActivity extends Activity {

    // ─────────── 设计 token（值来自 Tokens，applyTheme 时拷进来）───────────
    private int BG      = 0xff0e0f12;
    private int SURFACE = 0xff15171b;
    private int SURFACE2= 0xff1c1f24;
    private int TEXT    = 0xffeceef2;
    private int DIM     = 0xffa9afba;
    private int FAINT   = 0xff8b909b;
    private int LINE    = 0xff262a31;
    private int TRACK_OFF = 0xff2a2e36;
    private int THUMB_OFF = 0xff9aa0ac;
    private int BAD     = 0xffff6b6b;
    private int OK      = 0xff4ade80;
    private int ACCENT  = 0xffffb3b8;
    private int ON_ACCENT = 0xff69001a;
    private int ACCENT_CTR = 0xff93002a;
    private int ON_ACC_CTR = 0xffffd9dc;
    private int NAV_BG  = 0xff121418;
    private int LOG_BG  = 0xff0a0b0e;
    private int LOG_FG  = 0xffc9d1d9;

    /** 当前是不是深色。applyTheme 里定下来，供系统栏图标反色用。 */
    private boolean dark = true;

    /** 显示模式：跟随系统 / 按时间 / 浅色 / 深色。 */
    private static final String K_NIGHT = "ui_night";
    private static final String[] NIGHT_NAMES = { "跟随系统", "按时间", "浅色", "深色" };
    private static final String[] NIGHT_VALS  = { "system", "auto", "light", "dark" };
    /** 「按时间」的深色时段：晚 6 点到早 6 点。 */
    private static final int NIGHT_FROM = 18, NIGHT_TO = 6;
    private static final String K_THEME = "ui_theme";

    private static final String[] QUALITY_NAMES = { "最高", "720p", "最低" };

    private static final String HOST_A = "com.zhiliaoapp.musically";
    private static final String HOST_B = "com.ss.android.ugc.trill";
    private static final String HOST_X = "com.twitter.android";
    private static final String HOST_G = "com.google.android.apps.photos";
    private static final String[] PHOTOS_KEYS = { Store.K_GP_SPOOF };

    private static final String[] SWITCH_KEYS = {
            Store.K_SAVE_BUTTON, Store.K_ALBUM_CLEAN, Store.K_SHARE_PANEL,
            Store.K_PURIFY, Store.K_SIM_REGION
    };

    /** 装了哪一族宿主，决定下面显示哪些区块。只装 X 的人不该看到 TikTok 的开关。 */
    private boolean hasTt, hasX, hasPhotos;

    /** 五个页面：TikTok / X / 相册 / 日志 / 设置。 */
    private LinearLayout ttPage, xPage, photosPage, logPage, setPage;
    /** 构建目标容器：下面各 build* 方法都往这里加（避免每个方法都传容器）。 */
    private LinearLayout target;
    /** 底部导航：一张表管四个 tab 的页面和导航格。 */
    private final List<Tab> tabs = new ArrayList<>();
    private Tab logTab;
    /** 底栏共用的滑动指示胶囊（整条 nav 里只有一个，切 tab 时滑过去）。 */
    private View navInd;
    private FrameLayout navHost;
    private boolean navPlaced;
    private ScrollView scroll;
    private TextView logView;
    private TextView logSegTt, logSegX;
    private TextView updateVal;
    private boolean updating;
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
        getWindow().setNavigationBarColor(NAV_BG);
        int uiFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!dark) {
            // 浅色底上系统图标必须是深色，否则白字看不见
            uiFlags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);

        // 内容区铺满；底栏是标准贴底 NavigationBar（不再悬浮）。
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(BG);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int px = dp(18);
        // 底部多留一块：底栏是贴底盖在内容上的，不留白最后一张卡片会被压住
        root.setPadding(px, statusBarHeight() + dp(16), px, navBarHeight() + dp(56) + dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildHero();

        ttPage = page();
        xPage = page();
        photosPage = page();
        logPage = page();
        setPage = page();
        if (hasTt) fillTt();
        if (hasX)  fillX();
        if (hasPhotos) fillPhotos();
        fillLog();
        fillSettings();

        if (!hasTt && !hasX && !hasPhotos) root.addView(emptyCard());
        if (hasTt) tabs.add(new Tab(ttPage, "TikTok", Icons.PLAY));
        if (hasX)  tabs.add(new Tab(xPage, "X", Icons.X));
        if (hasPhotos) tabs.add(new Tab(photosPage, "相册", Icons.ALBUM));
        logTab = new Tab(logPage, "日志", Icons.LOG);
        tabs.add(logTab);
        tabs.add(new Tab(setPage, "设置", Icons.SET));
        for (Tab t : tabs) root.addView(t.page);

        outer.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.gravity = Gravity.BOTTOM;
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

    // ─────────── 头部（非对称：字标 + 状态行 / 版本号）───────────

    private void buildHero() {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(0, dp(2), 0, dp(18));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        name.setText("墨存");
        name.setTextColor(TEXT);
        name.setTextSize(24);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setLetterSpacing(-0.01f);
        top.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(versionChip());
        hero.addView(top);

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(0, dp(8), 0, 0);

        if (hasTt) status.addView(hostStatus(HOST_A, "TikTok"));
        if (hasX)  status.addView(hostStatus(HOST_X, "X"));
        if (hasPhotos) status.addView(hostStatus(HOST_G, "相册"));
        if (!hasTt && !hasX && !hasPhotos) {
            TextView none = new TextView(this);
            none.setText("未检测到宿主");
            none.setTextColor(FAINT);
            none.setTextSize(12);
            status.addView(none);
        }

        headerChip = new TextView(this);
        headerChip.setTextSize(11);
        headerChip.setTypeface(Typeface.DEFAULT_BOLD);
        headerChip.setGravity(Gravity.CENTER);
        headerChip.setPadding(dp(9), dp(3), dp(9), dp(3));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(10);
        status.addView(headerChip, hlp);

        hero.addView(status);
        root.addView(hero);
    }

    /** 宿主状态项：状态点 + 「名称 版本」。绿点=已适配，红点=不在适配表，灰点=未安装。 */
    private View hostStatus(String pkg, String label) {
        String ver = hostVersion(pkg);
        boolean installed = ver != null && ver.length() > 0;
        boolean ok = installed && Compat.adapted(pkg, ver);

        LinearLayout it = new LinearLayout(this);
        it.setOrientation(LinearLayout.HORIZONTAL);
        it.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(!installed ? FAINT : (ok ? OK : BAD));
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dlp.rightMargin = dp(5);
        it.addView(dot, dlp);

        TextView t = new TextView(this);
        t.setText(installed ? label + " " + ver : label + " 未安装");
        t.setTextColor(installed ? DIM : FAINT);
        t.setTextSize(12);
        it.addView(t);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        it.setLayoutParams(lp);
        return it;
    }

    private View versionChip() {
        TextView t = new TextView(this);
        t.setText("v" + versionName());
        t.setTextColor(ACCENT);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9), dp(4), dp(9), dp(4));
        t.setBackground(Widgets.round(withAlpha(ACCENT, 0x1f), dp(100)));
        return t;
    }

    // ─────────── 两页 ───────────

    private LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ─────────── 底部导航（标准贴底 NavigationBar）───────────

    /** 一个 tab = 一页内容 + 一格导航。 */
    private final class Tab {
        final View page;
        final String label;
        final int icon;
        View nav;
        Icons.IconView navIcon;
        TextView navLabel;

        Tab(View page, String label, int icon) {
            this.page = page;
            this.label = label;
            this.icon = icon;
        }
    }

    /** 贴底 NavigationBar：顶部分隔线 + 指示胶囊 + 图标 + 标签。 */
    private View bottomNav() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(NAV_BG);
        wrap.setElevation(dp(8));

        View hair = new View(this);
        hair.setBackgroundColor(LINE);
        wrap.addView(hair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, 0, 0, navBarHeight());

        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            Tab t = tabs.get(i);

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(8), 0, dp(6));
            item.setMinimumHeight(dp(56));
            item.setClickable(true);
            item.setBackground(Widgets.ripple(0, withAlpha(TEXT, 0x14)));

            FrameLayout box = new FrameLayout(this);
            box.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(28)));

            Icons.IconView ic = new Icons.IconView(this, t.icon, FAINT);
            box.addView(ic, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            item.addView(box);

            TextView lb = new TextView(this);
            lb.setText(t.label);
            lb.setTextSize(11);
            lb.setGravity(Gravity.CENTER);
            lb.setTextColor(FAINT);
            lb.setPadding(0, dp(2), 0, 0);
            item.addView(lb);

            t.nav = item;
            t.navIcon = ic;
            t.navLabel = lb;

            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(idx); }
            });
            Widgets.press(item, 0.94f);
            bar.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        // 指示胶囊：整条底栏共用一枚，靠 translationX 在 tab 之间滑动（放在 bar 下面一层，不压图标）
        navInd = new View(this);
        GradientDrawable ig = new GradientDrawable();
        ig.setCornerRadius(dp(100));
        ig.setColor(withAlpha(ACCENT, 0x28));
        navInd.setBackground(ig);
        navInd.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(48), dp(28));
        ilp.gravity = Gravity.TOP | Gravity.START;
        ilp.topMargin = dp(8);

        navHost = new FrameLayout(this);
        navHost.addView(navInd, ilp);
        navHost.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        navHost.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                if (r - l != or - ol && navInd != null) {
                    int cur = currentTab;
                    placeIndicator(cur, false);
                }
            }
        });
        wrap.addView(navHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    /** 当前选中的 tab 下标，供底栏宽度变化时复位指示胶囊。 */
    private int currentTab;

    /** 把指示胶囊挪到第 idx 格：中心对齐该格图标盒的中心。 */
    private void placeIndicator(int idx, boolean animate) {
        if (navInd == null || navHost == null) return;
        int w = navHost.getWidth();
        int n = Math.max(1, tabs.size());
        if (w <= 0) {
            navHost.post(new Runnable() {
                @Override public void run() { placeIndicator(currentTab, false); }
            });
            return;
        }
        int itemW = w / n;
        float target = itemW * idx + itemW / 2f - dp(24);
        navInd.setVisibility(View.VISIBLE);
        if (animate && !Widgets.reducedMotion(this)) {
            navInd.animate().cancel();
            navInd.animate().translationX(target)
                    .setDuration(230)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        } else {
            navInd.animate().cancel();
            navInd.setTranslationX(target);
        }
    }

    private void showPage(int which) {
        if (which < 0 || which >= tabs.size()) return;
        currentTab = which;
        boolean anim = !Widgets.reducedMotion(this);
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            boolean on = i == which;
            t.page.setVisibility(on ? View.VISIBLE : View.GONE);
            if (t.navIcon != null) {
                t.navIcon.setColor(on ? ACCENT : FAINT);
                if (on && anim && navPlaced) {
                    // 选中 icon 轻微弹一下
                    t.navIcon.animate().cancel();
                    t.navIcon.setScaleX(0.82f);
                    t.navIcon.setScaleY(0.82f);
                    t.navIcon.animate().scaleX(1f).scaleY(1f)
                            .setDuration(240)
                            .setInterpolator(new OvershootInterpolator(2f)).start();
                } else if (t.navIcon != null) {
                    t.navIcon.animate().cancel();
                    t.navIcon.setScaleX(1f);
                    t.navIcon.setScaleY(1f);
                }
            }
            if (t.navLabel != null) {
                t.navLabel.setTextColor(on ? ACCENT : FAINT);
                t.navLabel.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
        scroll.scrollTo(0, 0);
        Store.setStr("ui_tab", String.valueOf(which));
        placeIndicator(which, navPlaced && anim);
        navPlaced = true;

        View page = tabs.get(which).page;
        if (page instanceof ViewGroup) {
            // 卡片的错峰入场：第一张立刻出现，后面每张晚 24ms
            ViewGroup pv = (ViewGroup) page;
            for (int i = 0; i < pv.getChildCount(); i++) {
                View ch = pv.getChildAt(i);
                if (!anim || ch.getVisibility() != View.VISIBLE) continue;
                Widgets.rise(ch, Math.min(i, 6) * 24);
            }
        }
        if (page == logPage) refreshLog();
    }

    private void setVis(View v, boolean on) {
        if (v != null) v.setVisibility(on ? View.VISIBLE : View.GONE);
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

    /** Google 相册页：只有一个机型伪装开关。 */
    private void fillPhotos() {
        target = photosPage;
        LinearLayout card = card();
        card.addView(caption("功能"));
        card.addView(switchRow(Icons.ALBUM, "Pixel XL 伪装",
                "把设备伪装成 Pixel XL：解锁 Pixel 专属功能与原画质无限备份",
                Store.K_GP_SPOOF, true));
        card.addView(divider(0));
        card.addView(factRow("伪装机型", "Pixel XL · marlin · Android 10（QP1A.191005.007.A3）"));
        card.addView(divider(0));
        card.addView(factRow("生效方式", "改本进程 Build 字段 + hasSystemFeature 判定，不改系统属性、不影响其它 App"));
        target.addView(card);
        buildFooter("Google 相册", "开关改动后需要强停相册再打开；无限容量是否生效由 Google 服务端策略决定。");
    }

    private View emptyCard() {
        LinearLayout card = card();
        card.addView(caption("未检测到宿主"));
        TextView t = new TextView(this);
        t.setText("装好 TikTok、X 或 Google 相册之后回到这里，就会出现对应的页面。");
        t.setTextColor(DIM);
        t.setTextSize(12.5f);
        t.setLineSpacing(dp(4), 1f);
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
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Widgets.round(SURFACE2, dp(Tokens.R_CTRL)));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));

        if (hasTt) {
            logSegTt = segItem("TikTok");
            logSegTt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { logPkg = HOST_A; updateSeg(); refreshLog(); }
            });
            seg.addView(logSegTt);
        }
        if (hasX) {
            logSegX = segItem("X");
            logSegX.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { logPkg = HOST_X; updateSeg(); refreshLog(); }
            });
            seg.addView(logSegX);
        }
        bar.addView(seg);

        View flex = new View(this);
        bar.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView refresh = smallBtn("刷新");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshLog(); }
        });
        bar.addView(refresh);

        TextView copy = smallBtn("复制");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null && logView != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                "墨存日志", String.valueOf(logView.getText())));
                        toast("日志已复制");
                    }
                } catch (Throwable t) { toast("复制失败"); }
            }
        });
        bar.addView(copy);

        card.addView(bar);

        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(LOG_FG);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(2), 1.05f);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setText("点「刷新」读取。日志由宿主实时写进本 App 的私有目录，不需要 root。");

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(360)));
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackground(Widgets.round(LOG_BG, dp(12)));
        sv.addView(logView);
        card.addView(sv);

        card.addView(divider(0));
        card.addView(factRow("路径", "本 App 私有目录 files/aplm-dl2.log（宿主实时写入）"));
        target.addView(card);

        updateSeg();
        refreshLog();
    }

    /** 分段控件的一格（选中态由 updateSeg 统一刷）。 */
    private TextView segItem(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        t.setMinHeight(dp(38));
        t.setClickable(true);
        t.setBackground(Widgets.ripple(dp(8), withAlpha(TEXT, 0x14)));
        Widgets.press(t, 0.94f);
        return t;
    }

    private void updateSeg() {
        paintSeg(logSegTt, HOST_A);
        paintSeg(logSegX, HOST_X);
    }

    private void paintSeg(TextView t, String pkg) {
        if (t == null) return;
        boolean on = pkg.equals(logPkg);
        boolean was = Boolean.TRUE.equals(t.getTag());
        t.setTag(Boolean.valueOf(on));
        t.setTextColor(on ? ACCENT : FAINT);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (on) t.setBackground(Widgets.rippleOn(SURFACE, dp(8), withAlpha(ACCENT, 0x20)));
        else t.setBackground(Widgets.ripple(dp(8), withAlpha(TEXT, 0x14)));
        if (on && !was && !Widgets.reducedMotion(this)) {
            t.animate().cancel();
            t.setScaleX(0.9f);
            t.setScaleY(0.9f);
            t.animate().scaleX(1f).scaleY(1f).setDuration(210)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
        }
    }

    /** 小文字按钮（刷新 / 复制）。 */
    private TextView smallBtn(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ACCENT);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setBackground(Widgets.ripple(dp(8), withAlpha(ACCENT, 0x20)));
        t.setClickable(true);
        Widgets.press(t, 0.92f);
        return t;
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
        look.addView(actionRow("显示模式", NIGHT_NAMES[nightIndex()],
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickNight(); }
                }));
        setPage.addView(look);

        setPage.addView(group("下载"));
        LinearLayout dlq = card();
        dlq.addView(actionRow("下载清晰度", QUALITY_NAMES[qualityIndex()],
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
        View upd = actionRow("检查更新", "从 GitHub Releases 取最新版", new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(v); }
        });
        updateVal = (TextView) upd.findViewWithTag("value");
        a.addView(upd);
        a.addView(divider(0));
        a.addView(actionRow("项目主页", "github.com/ce11kjw/aplm-dl", new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl("https://github.com/ce11kjw/aplm-dl"); }
        }));
        a.addView(divider(0));
        a.addView(actionRow("免责声明", null, new View.OnClickListener() {
            @Override public void onClick(View v) { showDisclaimer(); }
        }));
        a.addView(divider(0));
        a.addView(actionRow("适配范围", "TikTok " + Compat.supportedList(HOST_A)
                + " · X " + Compat.supportedList(HOST_X)
                + " · 相册 " + Compat.supportedList(HOST_G), null));
        setPage.addView(a);

        LinearLayout note = card();
        note.addView(caption("说明"));
        TextView t = new TextView(this);
        t.setText("本 App 只是模块的界面：真正的下载逻辑跑在 LSPosed 注入的宿主进程里。"
                + "模块没启用时，这里能看能改，但 TikTok / X 不会有任何变化。");
        t.setTextColor(DIM);
        t.setTextSize(12);
        t.setLineSpacing(dp(4), 1f);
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
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(14), dp(4), dp(8));
        return t;
    }

    /** 设置项：标题 + 说明 + 右箭头；l 为 null 时是只读行（版本号那种）。 */
    private View actionRow(String label, String value, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        row.setMinimumHeight(dp(56));
        if (l != null) {
            row.setClickable(true);
            row.setBackground(Widgets.ripple(dp(Tokens.R_CTRL), withAlpha(TEXT, 0x14)));
            row.setOnClickListener(l);
            Widgets.press(row, 0.985f);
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
            v.setTextSize(12);
            v.setPadding(0, dp(2), 0, 0);
            v.setTag("value");
            col.addView(v);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (l != null) {
            Icons.IconView chev = new Icons.IconView(this, Icons.CHEV, FAINT);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(16), dp(16));
            clp.leftMargin = dp(8);
            row.addView(chev, clp);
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
        b.append("相册 ").append(hostState(HOST_G)).append('\n');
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

    /** 检查更新：行内 loading → 行内结果（不弹 toast）。 */
    private void checkUpdate(final View row) {
        if (updating) return;
        updating = true;
        if (row != null) { row.setEnabled(false); row.setAlpha(0.55f); }
        if (updateVal != null) updateVal.setText("检查中…");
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
                        updating = false;
                        if (row != null) { row.setEnabled(true); row.setAlpha(1f); }
                        if (updateVal == null) return;
                        if (v == null) updateVal.setText("检查失败 · 点按重试");
                        else if (v.equals(versionName())) updateVal.setText("已是最新 v" + v);
                        else updateVal.setText("发现新版本 v" + v);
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
        Widgets.message(this, "免责声明",
                "本工具仅用于备份自己有权访问的公开视频，不存储、不上传任何内容。"
                        + "请遵守当地法律与平台条款，不要用于二次分发或商业用途。");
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
        Tokens.apply(dark, themeIndex());
        BG = Tokens.BG;
        SURFACE = Tokens.SURFACE;
        SURFACE2 = Tokens.SURFACE2;
        TEXT = Tokens.TEXT;
        DIM = Tokens.DIM;
        FAINT = Tokens.FAINT;
        LINE = Tokens.LINE;
        TRACK_OFF = Tokens.TRACK_OFF;
        THUMB_OFF = Tokens.THUMB_OFF;
        BAD = Tokens.BAD;
        OK = Tokens.OK;
        ACCENT = Tokens.ACCENT;
        ON_ACCENT = Tokens.ON_ACCENT;
        ACCENT_CTR = Tokens.ACCENT_CTR;
        ON_ACC_CTR = Tokens.ON_ACC_CTR;
        NAV_BG = Tokens.NAV_BG;
        LOG_BG = Tokens.LOG_BG;
        LOG_FG = Tokens.LOG_FG;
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
            return false;   // 跟随系统，拿不到时按浅色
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
            return Math.max(0, Math.min(Tokens.THEMES.length - 1, i));
        } catch (Throwable t) {
            return 0;
        }
    }

    private void pickNight() {
        Widgets.options(this, "显示模式", NIGHT_NAMES, nightIndex(), new Widgets.OnPick() {
            @Override public void onPick(int which) {
                Store.setStr(K_NIGHT, NIGHT_VALS[which]);
                recreate();
            }
        });
    }

    private int qualityIndex() {
        try {
            return Math.max(0, Math.min(2, Integer.parseInt(Store.getStr(Store.K_QUALITY, "0"))));
        } catch (Throwable t) {
            return 0;
        }
    }

    private void pickQuality() {
        Widgets.options(this, "下载清晰度", QUALITY_NAMES, qualityIndex(), new Widgets.OnPick() {
            @Override public void onPick(int which) {
                Store.setStr(Store.K_QUALITY, String.valueOf(which));
                recreate();
            }
        });
    }

    /** 最近下载：TikTok 用 dl_history，X 用 x_history，两个键互不混。 */
    private View recentCard(final String key) {
        LinearLayout c = card();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView cap = caption("最近下载");
        cap.setPadding(0, 0, 0, 0);
        head.addView(cap, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextSize(12);
        clear.setTextColor(FAINT);
        clear.setGravity(Gravity.CENTER);
        clear.setMinHeight(dp(40));
        clear.setPadding(dp(12), dp(4), dp(8), dp(4));
        clear.setBackground(Widgets.ripple(dp(8), withAlpha(TEXT, 0x14)));
        clear.setClickable(true);
        Widgets.press(clear, 0.92f);
        head.addView(clear);
        c.addView(head);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, 0);
        c.addView(list);

        final Runnable fill = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                String v = Store.getStr(key, "");
                String[] lines = v == null ? new String[0] : v.split("\n");
                int n = 0;
                for (String ln : lines) {
                    if (ln == null || ln.trim().length() == 0) continue;
                    list.addView(historyRow(n + 1, ln.trim()));
                    n++;
                    if (n >= 30) break;
                }
                if (n == 0) {
                    TextView empty = new TextView(MainActivity.this);
                    empty.setText("还没有记录。下载成功后这里会列出最近 30 条。");
                    empty.setTextColor(FAINT);
                    empty.setTextSize(12);
                    empty.setPadding(0, dp(6), 0, dp(2));
                    list.addView(empty);
                }
            }
        };
        fill.run();

        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Widgets.confirm(MainActivity.this, "清空记录", "清空后无法恢复。", "清空",
                        new Runnable() {
                            @Override public void run() {
                                Store.setStr(key, "");
                                fill.run();
                            }
                        });
            }
        });
        return c;
    }

    /** 一条历史：序号 + 内容。 */
    private View historyRow(int idx, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView no = new TextView(this);
        no.setText(String.valueOf(idx));
        no.setTextColor(FAINT);
        no.setTextSize(11);
        no.setGravity(Gravity.TOP);
        no.setPadding(0, dp(1), dp(10), 0);
        row.addView(no, new LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(DIM);
        t.setTextSize(12.5f);
        t.setLineSpacing(dp(2), 1f);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 设置页「主题色」行：5 个色点横排，点一下直接切换。 */
    private View themeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        row.setMinimumHeight(dp(56));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText("主题色");
        t.setTextColor(TEXT);
        t.setTextSize(15);
        col.addView(t);

        TextView v = new TextView(this);
        v.setText(Tokens.THEME_NAMES[themeIndex()]);
        v.setTextColor(FAINT);
        v.setTextSize(12);
        v.setPadding(0, dp(2), 0, 0);
        col.addView(v);
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final int cur = themeIndex();
        for (int i = 0; i < Tokens.THEMES.length; i++) {
            final int idx = i;
            int c = Tokens.THEMES[i][dark ? 0 : 4];

            FrameLayout box = new FrameLayout(this);
            box.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            box.setClickable(true);
            box.setBackground(Widgets.ripple(dp(100), withAlpha(TEXT, 0x18)));
            Widgets.press(box, 0.84f);
            box.setContentDescription(Tokens.THEME_NAMES[i] + (i == cur ? "，当前" : ""));

            View dot = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(c);
            if (i == cur) dg.setStroke(dp(2), TEXT);
            dot.setBackground(dg);
            box.addView(dot, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

            box.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v2) {
                    if (idx == themeIndex()) return;
                    Store.setStr(K_THEME, String.valueOf(idx));
                    recreate();
                }
            });
            row.addView(box);
        }
        return row;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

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

        card.addView(switchRow(Icons.SAVE, "保存按钮",
                "作者关掉下载时，原生保存按钮仍然出现", Store.K_SAVE_BUTTON, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.ALBUM, "图集",
                "多图作品保存时去掉水印", Store.K_ALBUM_CLEAN, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.SHARE, "分享面板",
                "底栏加「存封面 / 存头像」", Store.K_SHARE_PANEL, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.PURIFY, "净化",
                "去信息流广告、赞助角标、付费墙", Store.K_PURIFY, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.GLOBE, "地区伪装",
                "改 SIM 归属地，刷出目标地区内容", Store.K_SIM_REGION, true));

        target.addView(card);
        target.addView(recentCard("dl_history"));
    }

    private void buildXFeatures() {
        LinearLayout card = card();
        card.addView(caption("功能"));

        card.addView(switchRow(Icons.DL, "视频下载",
                "点下载不再跳 Premium，直取最高码率 mp4", Store.K_TW_DOWNLOAD, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.EYE, "显示下载项",
                "服务端没给权限时，也让 X 菜单里出现「下载视频」", Store.K_TW_SHOW_DL, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.LINK, "复制即下载",
                "没有下载项时，长按复制链接就自动开始下载", Store.K_TW_CLIP, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.UNLOCK, "解锁权限",
                "本地伪造已订阅判定，付费墙不再出现", Store.K_TW_UNLOCK, true));
        card.addView(divider(34));
        card.addView(switchRow(Icons.BLOCK, "去推销",
                "拦掉「订阅以解锁」的跳转页", Store.K_TW_PAYWALL, false));

        card.addView(divider(0));
        card.addView(factRow("产物位置", "Movies/aplm-dl/x_<推文id>_<码率>k.mp4"));
        target.addView(card);
        target.addView(recentCard("x_history"));
    }

    /** 一行「名称 —— 值」，用于只读信息（不占一个开关的位置）。 */
    private View factRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(12), 0, dp(4));

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(13.5f);
        row.addView(t);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(FAINT);
        v.setTextSize(11.5f);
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
        row.setPadding(0, dp(4), 0, dp(16));

        regionBadge = new TextView(this);
        regionBadge.setTextSize(15);
        regionBadge.setTypeface(Typeface.DEFAULT_BOLD);
        regionBadge.setGravity(Gravity.CENTER);
        int bs = dp(52);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(bs, bs);
        blp.rightMargin = dp(14);
        regionBadge.setBackground(Widgets.round(withAlpha(ACCENT, 0x1f), dp(14)));
        regionBadge.setTextColor(ACCENT);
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
        regionMeta.setTextSize(12);
        regionMeta.setPadding(0, dp(3), 0, 0);
        regionMeta.setLineSpacing(dp(3), 1f);
        col.addView(regionMeta);
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        TextView pick = Widgets.pill(this, "切换地区", true);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRegionSheet(); }
        });
        TextView reset = Widgets.pill(this, "恢复默认", false);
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

    /** 底部弹层选地区。 */
    private void openRegionSheet() {
        try {
            final Dialog dlg = new Dialog(this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

            final LinearLayout sheet = new LinearLayout(this);
            sheet.setOrientation(LinearLayout.VERTICAL);
            int p = dp(20);
            sheet.setPadding(p, dp(10), p, dp(16));
            GradientDrawable sg = new GradientDrawable();
            sg.setColor(SURFACE);
            sg.setCornerRadii(new float[]{
                    dp(Tokens.R_SHEET), dp(Tokens.R_SHEET),
                    dp(Tokens.R_SHEET), dp(Tokens.R_SHEET), 0, 0, 0, 0 });
            sheet.setBackground(sg);

            View grip = new View(this);
            grip.setBackground(Widgets.round(withAlpha(TEXT, 0x33), dp(100)));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(36), dp(4));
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

            final boolean anim = !Widgets.reducedMotion(this);
            if (anim) {
                sheet.setTranslationY(dp(40));
                sheet.setAlpha(0f);
            }
            Window pw = dlg.getWindow();
            if (pw != null) {
                pw.setWindowAnimations(0);
                pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                pw.setGravity(Gravity.BOTTOM);
            }
            Widgets.bind(dlg, sheet);
            dlg.setContentView(sheet);
            dlg.setCanceledOnTouchOutside(true);
            dlg.show();

            Window w = dlg.getWindow();
            if (w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        (int) (screenH() * 0.72f));
            }
            if (anim) {
                sheet.post(new Runnable() {
                    @Override public void run() {
                        sheet.animate().translationY(0f).alpha(1f)
                                .setDuration(Tokens.DUR_SHEET)
                                .setInterpolator(new DecelerateInterpolator(1.5f)).start();
                    }
                });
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
        c.setMinimumHeight(dp(56));
        c.setBackground(cur
                ? Widgets.roundStroke(withAlpha(ACCENT, 0x24), dp(12), dp(1), withAlpha(ACCENT, 0xaa))
                : Widgets.round(SURFACE2, dp(12)));
        c.setClickable(true);
        Widgets.press(c, 0.96f);

        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(cur ? ACCENT : TEXT);
        t1.setTextSize(13.5f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        t1.setSingleLine(true);
        t1.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText(isoOf(code) + " · " + (p == null ? "" : p.carrier));
        t2.setTextColor(FAINT);
        t2.setTextSize(11);
        t2.setPadding(0, dp(2), 0, 0);
        t2.setSingleLine(true);
        t2.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(t2);

        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Store.setStr(Store.K_REGION_CODE, code);
                updateRegion();
                if (dlg != null) Widgets.dismiss(dlg);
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
        hasPhotos = hostVersion(HOST_G) != null;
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

    // ─────────── 页脚 ───────────

    private void buildFooter(String hostWord, String second) {
        TextView tip = new TextView(this);
        tip.setText("改完开关后，把" + hostWord + "从最近任务划掉再打开。\n" + second);
        tip.setTextColor(FAINT);
        tip.setTextSize(11.5f);
        tip.setLineSpacing(dp(5), 1f);
        tip.setPadding(dp(4), dp(6), dp(4), 0);
        target.addView(tip);

        TextView foot = new TextView(this);
        foot.setText("墨存 · 仅自用 · 不联网");
        foot.setTextColor(FAINT);
        foot.setTextSize(11);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(18), 0, 0);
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
        if (hasPhotos) {
            total += PHOTOS_KEYS.length;
            for (String k : PHOTOS_KEYS) if (Store.getBool(k, true)) on++;
        }
        if (total == 0) {
            headerChip.setText("未检测到宿主");
            headerChip.setTextColor(FAINT);
            headerChip.setBackground(Widgets.round(withAlpha(ACCENT, 0x14), dp(100)));
            return;
        }
        headerChip.setText(on + " / " + total + " 已开启");
        headerChip.setTextColor(on > 0 ? OK : FAINT);
        headerChip.setBackground(Widgets.roundStroke(
                on > 0 ? withAlpha(OK, 0x1f) : withAlpha(ACCENT, 0x14), dp(100),
                1, on > 0 ? withAlpha(OK, 0x44) : withAlpha(TEXT, 0x22)));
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
        c.setBackground(Widgets.round(SURFACE, dp(Tokens.R_CARD)));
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

    private View divider() { return divider(34); }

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

    private View switchRow(int icon, String label, String desc,
                           final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        row.setMinimumHeight(dp(56));
        // 整行可点，不必瞄准 48dp 的开关 —— 手机上一排开关最容易点空的就是这一步
        row.setClickable(true);
        row.setBackground(Widgets.ripple(dp(Tokens.R_CTRL), withAlpha(TEXT, 0x14)));
        Widgets.press(row, 0.985f);

        Icons.IconView ic = new Icons.IconView(this, icon, DIM);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(20), dp(20));
        ilp.rightMargin = dp(14);
        row.addView(ic, ilp);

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
        ds.setTextSize(12);
        ds.setPadding(0, dp(2), 0, 0);
        ds.setLineSpacing(dp(2), 1f);
        col.addView(ds);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = dp(12);
        row.addView(col, clp);

        final View sw = toggle(key, def, label);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.performClick(); }
        });
        return row;
    }

    /** 自绘胶囊开关：不依赖 OEM 的 Switch（实测在本机上被挤成两个字）。 */
    private View toggle(final String key, final boolean def, final String label) {
        final FrameLayout box = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(28));
        lp.leftMargin = dp(12);
        box.setLayoutParams(lp);
        box.setClickable(true);
        box.setBackground(Widgets.ripple(dp(100), withAlpha(ACCENT, 0x30)));
        Widgets.press(box, 0.9f);

        final View track = new View(this);
        box.addView(track, new FrameLayout.LayoutParams(dp(48), dp(28)));

        final View thumb = new View(this);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(dp(22), dp(22));
        tlp.leftMargin = dp(3);
        tlp.topMargin = dp(3);
        thumb.setLayoutParams(tlp);
        box.addView(thumb);

        final boolean[] cur = { Store.getBool(key, def) };
        paintToggle(track, thumb, box, cur[0], false, label);

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                cur[0] = !cur[0];
                Store.setBool(key, cur[0]);
                paintToggle(track, thumb, box, cur[0], true, label);
                updateHeader();
            }
        });

        painters.add(new Runnable() {
            @Override public void run() {
                cur[0] = Store.getBool(key, def);
                paintToggle(track, thumb, box, cur[0], true, label);
            }
        });
        return box;
    }

    private void paintToggle(View track, View thumb, View box, boolean on, boolean animate, String label) {
        final int toColor = on ? ACCENT : TRACK_OFF;
        boolean reduced = Widgets.reducedMotion(this);
        Object oldTag = track.getTag();
        boolean oldOn = Boolean.TRUE.equals(oldTag);
        if (animate && !reduced && oldTag instanceof Boolean && oldOn != on) {
            // 轨道底色在两态之间渐变，而不是直接跳
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofObject(
                    new android.animation.ArgbEvaluator(),
                    oldOn ? ACCENT : TRACK_OFF, toColor);
            va.setDuration(170);
            va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    track.setBackground(Widgets.round((Integer) a.getAnimatedValue(), dp(100)));
                }
            });
            va.start();
        } else {
            track.setBackground(Widgets.round(toColor, dp(100)));
        }
        track.setTag(Boolean.valueOf(on));

        GradientDrawable tg = new GradientDrawable();
        tg.setShape(GradientDrawable.OVAL);
        tg.setColor(on ? ON_ACCENT : THUMB_OFF);
        thumb.setBackground(tg);
        thumb.setElevation(on ? dp(1) : 0f);

        // 48 - 22 - 3 - 3 = 20
        float target = on ? dp(20) : 0f;
        if (animate && !reduced) {
            thumb.animate().cancel();
            thumb.setScaleX(0.86f);
            thumb.setScaleY(0.86f);
            thumb.animate().translationX(target).scaleX(1f).scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(new DecelerateInterpolator(1.8f)).start();
        } else {
            thumb.animate().cancel();
            thumb.setTranslationX(target);
            thumb.setScaleX(1f);
            thumb.setScaleY(1f);
        }
        box.setContentDescription(label + " 开关，" + (on ? "已开启" : "已关闭"));
    }

    private View space(int px) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(px, 1));
        return v;
    }

    private static int withAlpha(int color, int alpha) {
        return Tokens.withAlpha(color, alpha);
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
