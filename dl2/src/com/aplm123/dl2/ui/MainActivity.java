package com.aplm123.dl2.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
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
 * 墨存 4.0 控制台界面（纯代码 View，无 XML、无第三方库）。
 *
 * 视觉：近黑底 + 环境光晕 / 玻璃卡片（上亮下暗渐变 + 1px 描边）/ 翠绿渐变胶囊 /
 * 彩色图标徽章 / 大数字指标 + 胶囊 chip / 标准贴底 NavigationBar（滑动指示胶囊）。
 */
public final class MainActivity extends Activity {

    // ─────────── 设计 token（值来自 Tokens，applyTheme 时拷进来）───────────
    private int BG = 0xff05070b;
    private int SURFACE = 0xff12161d;
    private int SURFACE2 = 0xff171c26;
    private int CARD_TOP = 0xff161b25;
    private int CARD_BOT = 0xff0c1017;
    private int CARD_STROKE = 0x1cffffff;
    private int PILL_BG = 0x0dffffff;
    private int PILL_STROKE = 0x1affffff;
    private int TEXT = 0xfff1f5fa;
    private int DIM = 0xff98a3b5;
    private int FAINT = 0xff6c7789;
    private int LINE = 0xff1e2532;
    private int TRACK_OFF = 0xff242c39;
    private int THUMB_OFF = 0xff8e98a9;
    private int THUMB_ON = 0xffffffff;
    private int BAD = 0xffff5c6c;
    private int OK = 0xff34e3a0;
    private int WARN = 0xffffb454;
    private int ACCENT = 0xff34e3a0;
    private int ON_ACCENT = 0xff03261a;
    private int ACCENT_CTR = 0xff0e5a41;
    private int ON_ACC_CTR = 0xffc9ffe9;
    private int NAV_BG = 0xff080b10;
    private int LOG_BG = 0xff05070b;
    private int LOG_FG = 0xffb9c5d6;
    private int BLUE = 0xff6f9bff;
    private int AMBER = 0xffffb454;
    private int VIOLET = 0xffb08cff;
    private int ROSE = 0xffff6f91;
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

    /** 装了哪一族宿主，决定下面显示哪些区块。 */
    private boolean hasTt, hasX, hasPhotos;

    /** 五个页面：TikTok / X / 相册 / 日志 / 设置。 */
    private LinearLayout ttPage, xPage, photosPage, logPage, setPage;
    /** 构建目标容器：下面各 build* 方法都往这里加。 */
    private LinearLayout target;
    private final List<Tab> tabs = new ArrayList<>();
    private Tab logTab;

    /** 底栏共用的滑动指示胶囊。 */
    private View navInd;
    private FrameLayout navHost;
    private boolean navPlaced;
    private int currentTab;

    private ScrollView scroll;
    private TextView logView;
    private TextView logSegTt, logSegX;
    private TextView updateVal;
    private boolean updating;
    private String logPkg;
    private volatile boolean bridgeGot;
    private long bridgeSeq;

    /** Hero 指标区。 */
    private TextView heroBig, heroTotal, heroChip;
    private Flow heroPills;

    private float d;
    private LinearLayout root;
    private TextView regionBadge;
    private TextView regionName;
    private TextView regionMeta;
    private final List<Runnable> painters = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = density();
        Store.init(this);
        com.aplm123.dl2.core.Ctx.set(getApplicationContext());
        applyTheme();
        detectHosts();

        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(NAV_BG);
        int uiFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!dark) {
            uiFlags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(BG);
        outer.addView(new Art.Aura(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int px = dp(18);
        root.setPadding(px, statusBarHeight() + dp(12), px, navBarHeight() + dp(66) + dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(topBar());
        root.addView(heroCard());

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

    // ─────────── 顶部：品牌标 + 字标 + 版本胶囊 ───────────

    private View topBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(2), 0, dp(16));

        FrameLayout logo = new FrameLayout(this);
        GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ ACCENT, BLUE });
        lg.setCornerRadius(dp(12));
        logo.setBackground(lg);
        Icons.IconView mark = new Icons.IconView(this, Icons.BRAND, ON_ACCENT);
        logo.addView(mark, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bar.addView(logo, llp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(11), 0, 0, 0);

        TextView name = new TextView(this);
        name.setText("墨存");
        name.setTextColor(TEXT);
        name.setTextSize(21);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setLetterSpacing(-0.01f);
        name.setIncludeFontPadding(false);
        col.addView(name);

        TextView sub = new TextView(this);
        sub.setText("模块控制台");
        sub.setTextColor(FAINT);
        sub.setTextSize(11);
        sub.setLetterSpacing(0.1f);
        sub.setPadding(0, dp(4), 0, 0);
        col.addView(sub);
        bar.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(versionPill());
        return bar;
    }

    private View versionPill() {
        TextView t = new TextView(this);
        t.setText("v" + versionName());
        t.setTextColor(ACCENT);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(11), dp(5), dp(11), dp(5));
        t.setBackground(Widgets.roundStroke(withAlpha(ACCENT, 0x14), dp(100),
                Widgets.hair(this), withAlpha(ACCENT, 0x3d)));
        return t;
    }

    // ─────────── Hero：大数字 + 圆环 + 宿主胶囊 ───────────

    private View heroCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(16));
        card.setBackground(Widgets.glass(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        card.setLayoutParams(lp);

        FrameLayout stage = new FrameLayout(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView label = new TextView(this);
        label.setText("已开启功能");
        label.setTextColor(DIM);
        label.setTextSize(11.5f);
        label.setLetterSpacing(0.08f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(label);

        LinearLayout numRow = new LinearLayout(this);
        numRow.setOrientation(LinearLayout.HORIZONTAL);
        numRow.setPadding(0, dp(6), 0, 0);

        heroBig = new TextView(this);
        heroBig.setText("--");
        heroBig.setTextColor(TEXT);
        heroBig.setTextSize(36);
        heroBig.setTypeface(Typeface.DEFAULT_BOLD);
        heroBig.setLetterSpacing(-0.02f);
        heroBig.setIncludeFontPadding(false);
        numRow.addView(heroBig);

        heroTotal = new TextView(this);
        heroTotal.setText("/ 0");
        heroTotal.setTextColor(FAINT);
        heroTotal.setTextSize(14);
        heroTotal.setPadding(dp(7), 0, 0, dp(4));
        numRow.addView(heroTotal);
        col.addView(numRow);

        heroChip = chip("未检测到宿主", FAINT);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        hlp.leftMargin = 0;
        col.addView(heroChip, hlp);

        stage.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Art.Ring ring = new Art.Ring(this);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(96), dp(96));
        rlp.gravity = Gravity.END | Gravity.TOP;
        rlp.topMargin = -dp(6);
        rlp.rightMargin = -dp(4);
        ring.setAlpha(0.95f);
        stage.addView(ring, rlp);

        card.addView(stage);

        heroPills = new Flow(this, dp(8), dp(8));
        heroPills.setPadding(0, dp(14), 0, 0);
        card.addView(heroPills, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    /** 宿主状态胶囊：状态点 + 名称 + 版本；当前所在页高亮为渐变实底。 */
    private TextView hostPill(final String label, final String pkg, final LinearLayout page) {
        String ver = hostVersion(pkg);
        boolean installed = ver != null && ver.length() > 0;
        boolean ok = installed && Compat.adapted(pkg, ver);
        int idx = -1;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).page == page) { idx = i; break; }
        }
        final int fi = idx;
        boolean active = fi >= 0 && fi == currentTab;

        TextView t = new TextView(this);
        float r = dp(100);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(11), dp(6), dp(12), dp(6));
        t.setGravity(Gravity.CENTER);

        String s = "● " + label + (installed ? " " + ver : " 未安装");
        SpannableString sp = new SpannableString(s);
        int dotColor = !installed ? FAINT : (ok ? OK : BAD);
        sp.setSpan(new ForegroundColorSpan(active ? ON_ACCENT : dotColor), 0, 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(sp);

        if (active) {
            t.setTextColor(ON_ACCENT);
            t.setBackground(Widgets.gradient(ACCENT,
                    Tokens.mix(ACCENT, 0xff000000, 0.16f), r));
        } else {
            t.setTextColor(DIM);
            t.setBackground(Widgets.roundStroke(PILL_BG, r, Widgets.hair(this), PILL_STROKE));
        }
        t.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (fi >= 0) {
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(fi); }
            });
            Widgets.press(t, 0.95f);
        }
        return t;
    }

    private void rebuildHostPills() {
        if (heroPills == null) return;
        heroPills.removeAllViews();
        int n = 0;
        if (hasTt) { heroPills.addView(hostPill("TikTok", HOST_A, ttPage)); n++; }
        if (hasX)  { heroPills.addView(hostPill("X", HOST_X, xPage)); n++; }
        if (hasPhotos) { heroPills.addView(hostPill("相册", HOST_G, photosPage)); n++; }
        heroPills.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
    }

    private void updateHeader() {
        if (heroBig == null) return;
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
            heroBig.setText("--");
            heroTotal.setText("/ 0");
            heroChip.setText("未检测到宿主");
            heroChip.setTextColor(FAINT);
            heroChip.setBackground(Widgets.round(withAlpha(FAINT, 0x1c), dp(100)));
        } else {
            heroBig.setText(String.valueOf(on));
            heroTotal.setText("/ " + total);
            boolean all = on == total;
            int c = all ? OK : (on > 0 ? ACCENT : FAINT);
            heroChip.setText(all ? "全部开启" : (on > 0 ? "运行中" : "全部关闭"));
            heroChip.setTextColor(c);
            heroChip.setBackground(Widgets.round(withAlpha(c, 0x1c), dp(100)));
        }
        rebuildHostPills();
    }

    // ─────────── 页面容器 ───────────

    private LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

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

    /** 简易流式布局：宿主胶囊放不下就自动换行，不裁切。 */
    private static final class Flow extends ViewGroup {
        private final int gapX, gapY;

        Flow(Context c, int gapXpx, int gapYpx) {
            super(c);
            gapX = gapXpx;
            gapY = gapYpx;
        }

        @Override protected void onMeasure(int ws, int hs) {
            int width = MeasureSpec.getSize(ws);
            int maxW = Math.max(1, width - getPaddingLeft() - getPaddingRight());
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                ch.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = ch.getMeasuredWidth(), chh = ch.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) {
                    x = 0;
                    y += rowH + gapY;
                    rowH = 0;
                }
                x += cw + gapX;
                rowH = Math.max(rowH, chh);
            }
            int height = y + rowH + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(resolveSize(width, ws), resolveSize(height, hs));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxW = Math.max(1, (r - l) - getPaddingLeft() - getPaddingRight());
            int x = 0, y = getPaddingTop(), rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                int cw = ch.getMeasuredWidth(), chh = ch.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) {
                    x = 0;
                    y += rowH + gapY;
                    rowH = 0;
                }
                ch.layout(getPaddingLeft() + x, y, getPaddingLeft() + x + cw, y + chh);
                x += cw + gapX;
                rowH = Math.max(rowH, chh);
            }
        }
    }

    // ─────────── 底部导航（贴底玻璃栏）───────────

    private View bottomNav() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(NAV_BG);
        wrap.setElevation(dp(12));

        // 顶部细线：中间亮、两端透明
        View hair = new View(this);
        GradientDrawable hg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Tokens.withAlpha(LINE, 0), Tokens.withAlpha(LINE, 0xee),
                        Tokens.withAlpha(LINE, 0) });
        hair.setBackground(hg);
        wrap.addView(hair, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Widgets.hair(this)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, 0, 0, navBarHeight());

        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            Tab t = tabs.get(i);

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(9), 0, dp(6));
            item.setMinimumHeight(dp(58));
            item.setClickable(true);
            item.setBackground(Widgets.ripple(dp(18), withAlpha(TEXT, 0x12)));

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
            lb.setPadding(0, dp(3), 0, 0);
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

        navInd = new View(this);
        GradientDrawable ig = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ withAlpha(ACCENT, 0x3a), withAlpha(ACCENT, 0x14) });
        ig.setCornerRadius(dp(100));
        ig.setStroke(Widgets.hair(this), withAlpha(ACCENT, 0x45));
        navInd.setBackground(ig);
        navInd.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(52), dp(30));
        ilp.gravity = Gravity.TOP | Gravity.START;
        ilp.topMargin = dp(7);

        navHost = new FrameLayout(this);
        navHost.addView(navInd, ilp);
        navHost.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        navHost.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                if (r - l != or - ol && navInd != null) placeIndicator(currentTab, false);
            }
        });
        wrap.addView(navHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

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
        float target = itemW * idx + itemW / 2f - dp(26);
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
                t.navIcon.animate().cancel();
                if (on && anim && navPlaced) {
                    t.navIcon.setScaleX(0.82f);
                    t.navIcon.setScaleY(0.82f);
                    t.navIcon.animate().scaleX(1f).scaleY(1f)
                            .setDuration(240)
                            .setInterpolator(new OvershootInterpolator(2f)).start();
                } else {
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
        rebuildHostPills();

        View page = tabs.get(which).page;
        if (page instanceof ViewGroup) {
            ViewGroup pv = (ViewGroup) page;
            for (int i = 0; i < pv.getChildCount(); i++) {
                View ch = pv.getChildAt(i);
                if (!anim || ch.getVisibility() != View.VISIBLE) continue;
                Widgets.rise(ch, Math.min(i, 6) * 24);
            }
        }
        if (page == logPage) refreshLog();
    }

    // ─────────── 各宿主页装配 ───────────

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

    /** Google 相册页：机型伪装。 */
    private void fillPhotos() {
        target = photosPage;
        target.addView(group("伪装"));
        LinearLayout card = card();
        card.addView(caption("Pixel XL 伪装"));

        LinearLayout dev = new LinearLayout(this);
        dev.setOrientation(LinearLayout.HORIZONTAL);
        dev.setGravity(Gravity.CENTER_VERTICAL);
        dev.setPadding(0, 0, 0, dp(12));

        FrameLayout ib = new FrameLayout(this);
        GradientDrawable bgd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ withAlpha(ACCENT, 0x33), withAlpha(BLUE, 0x1c) });
        bgd.setCornerRadius(dp(15));
        bgd.setStroke(Widgets.hair(this), withAlpha(ACCENT, 0x40));
        ib.setBackground(bgd);
        ib.addView(new Icons.IconView(this, Icons.ALBUM, ACCENT),
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
        blp.rightMargin = dp(14);
        dev.addView(ib, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView m = new TextView(this);
        m.setText("Pixel XL");
        m.setTextColor(TEXT);
        m.setTextSize(20);
        m.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(m);
        TextView meta = new TextView(this);
        meta.setText("marlin · Android 10 · QP1A.191005.007.A3");
        meta.setTextColor(DIM);
        meta.setTextSize(11.5f);
        meta.setPadding(0, dp(3), 0, 0);
        col.addView(meta);
        dev.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(dev);

        card.addView(divider(0));
        card.addView(switchRow(Icons.ALBUM, ACCENT, "启用伪装",
                "把设备伪装成 Pixel XL：解锁 Pixel 专属功能与原画质无限备份",
                Store.K_GP_SPOOF, true));
        card.addView(divider(50));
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
        logPkg = hasTt ? HOST_A : (hasX ? HOST_X : HOST_A);

        target.addView(group("诊断"));
        LinearLayout card = card();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView cap = caption("运行日志");
        cap.setPadding(0, 0, 0, 0);
        head.addView(cap, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(chip(logSizeText(), FAINT));
        card.addView(head);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        card.addView(bar, blp);

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(Widgets.round(SURFACE2, dp(14)));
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

        FrameLayout refresh = iconBtn(Icons.REFRESH, "刷新日志", new View.OnClickListener() {
            @Override public void onClick(View v) { refreshLog(); }
        });
        bar.addView(refresh);
        View gap = new View(this);
        bar.addView(gap, new LinearLayout.LayoutParams(dp(8), 1));

        FrameLayout copy = iconBtn(Icons.COPY, "复制日志", new View.OnClickListener() {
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

        // 终端面板：三色圆点 + 文件名 + 等宽正文
        LinearLayout term = new LinearLayout(this);
        term.setOrientation(LinearLayout.VERTICAL);
        term.setBackground(Widgets.roundStroke(LOG_BG, dp(16), Widgets.hair(this), LINE));
        term.setPadding(dp(12), dp(10), dp(12), dp(12));

        LinearLayout thead = new LinearLayout(this);
        thead.setOrientation(LinearLayout.HORIZONTAL);
        thead.setGravity(Gravity.CENTER_VERTICAL);
        thead.setPadding(0, 0, 0, dp(8));
        thead.addView(dot(BAD, 7));
        thead.addView(space(dp(5)));
        thead.addView(dot(AMBER, 7));
        thead.addView(space(dp(5)));
        thead.addView(dot(OK, 7));

        View fflex = new View(this);
        thead.addView(fflex, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView fname = new TextView(this);
        fname.setText("aplm-dl2.log");
        fname.setTextColor(FAINT);
        fname.setTextSize(10.5f);
        fname.setTypeface(Typeface.MONOSPACE);
        thead.addView(fname);
        term.addView(thead);

        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(LOG_FG);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(2), 1.08f);
        logView.setPadding(dp(2), dp(2), dp(2), dp(2));
        logView.setText("点刷新读取。日志由宿主实时写进本 App 的私有目录，不需要 root。");

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340)));
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(logView);
        term.addView(sv);

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(12);
        card.addView(term, tlp);

        card.addView(divider(0));
        card.addView(factRow("路径", "本 App 私有目录 files/aplm-dl2.log（宿主实时写入）"));
        target.addView(card);

        updateSeg();
        refreshLog();
    }

    private TextView segItem(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(7), dp(14), dp(7));
        t.setMinHeight(dp(34));
        t.setClickable(true);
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
        float r = dp(11);
        if (on) {
            t.setTextColor(ON_ACCENT);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setBackground(Widgets.rippleWrap(
                    Widgets.gradient(ACCENT, Tokens.mix(ACCENT, 0xff000000, 0.16f), r),
                    r, withAlpha(ON_ACCENT, 0x30)));
        } else {
            t.setTextColor(FAINT);
            t.setTypeface(Typeface.DEFAULT);
            t.setBackground(Widgets.ripple(r, withAlpha(TEXT, 0x12)));
        }
        if (on && !was && !Widgets.reducedMotion(this)) {
            t.animate().cancel();
            t.setScaleX(0.9f);
            t.setScaleY(0.9f);
            t.animate().scaleX(1f).scaleY(1f).setDuration(210)
                    .setInterpolator(new OvershootInterpolator(2f)).start();
        }
    }

    // ─────────── 设置页 ───────────

    private void fillSettings() {
        target = setPage;

        setPage.addView(group("外观"));
        LinearLayout look = card();
        look.addView(themeRow());
        look.addView(divider(0));
        look.addView(actionRow(Icons.CONTRAST, VIOLET, "显示模式", NIGHT_NAMES[nightIndex()],
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickNight(); }
                }));
        setPage.addView(look);

        setPage.addView(group("下载"));
        LinearLayout dlq = card();
        dlq.addView(actionRow(Icons.DL, ACCENT, "下载清晰度", QUALITY_NAMES[qualityIndex()],
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickQuality(); }
                }));
        setPage.addView(dlq);

        setPage.addView(group("维护"));
        LinearLayout m = card();
        m.addView(actionRow(Icons.LOG, BLUE, "打开日志", "查看宿主最近的运行记录",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (logTab != null) showPage(tabs.indexOf(logTab));
                    }
                }));
        m.addView(divider(50));
        m.addView(actionRow(Icons.BLOCK, ROSE, "清空日志", "只删本机这份副本，不影响宿主",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { clearLog(); }
                }));
        m.addView(divider(50));
        m.addView(actionRow(Icons.COPY, AMBER, "复制诊断信息", "版本 / 宿主 / 日志通道状态",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { copyDiag(); }
                }));
        setPage.addView(m);

        setPage.addView(group("关于"));
        LinearLayout a = card();
        a.addView(actionRow(Icons.SHIELD, ACCENT, "版本",
                versionName() + "  (" + versionCode() + ")", null));
        a.addView(divider(50));
        View upd = actionRow(Icons.REFRESH, BLUE, "检查更新", "从 GitHub Releases 取最新版",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { checkUpdate(v); }
                });
        updateVal = (TextView) upd.findViewWithTag("value");
        a.addView(upd);
        a.addView(divider(50));
        a.addView(actionRow(Icons.LINK, VIOLET, "项目主页", "github.com/ce11kjw/aplm-dl",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openUrl("https://github.com/ce11kjw/aplm-dl"); }
                }));
        a.addView(divider(50));
        a.addView(actionRow(Icons.INFO, FAINT, "免责声明", null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showDisclaimer(); }
                }));
        a.addView(divider(50));
        a.addView(actionRow(Icons.BOLT, AMBER, "适配范围",
                "TikTok " + Compat.supportedList(HOST_A)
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

    /** 分组标题（卡片外，左对齐）。 */
    private View group(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(FAINT);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.14f);
        t.setPadding(dp(4), dp(14), dp(4), dp(8));
        return t;
    }

    /** 设置项：彩色徽章 + 标题 + 说明 + 右箭头；l 为 null 时是只读行。 */
    private View actionRow(int icon, int tint, String label, String value, final View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(11), 0, dp(11));
        row.setMinimumHeight(dp(60));
        if (l != null) {
            row.setClickable(true);
            row.setBackground(Widgets.ripple(dp(14), withAlpha(TEXT, 0x12)));
            row.setOnClickListener(l);
            Widgets.press(row, 0.985f);
        }

        if (icon != 0) {
            View b = badge(icon, tint);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(38), dp(38));
            blp.rightMargin = dp(13);
            row.addView(b, blp);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);

        if (value != null && value.length() > 0) {
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextColor(FAINT);
            v.setTextSize(11.5f);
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
            if (!f.exists()) return "无日志";
            long n = f.length();
            if (n < 1024) return n + " B";
            if (n < 1048576) return (n / 1024) + " KB";
            return (n / 1048576) + " MB";
        } catch (Throwable t) { return "?"; }
    }

    // ─────────── 主题 ───────────

    private void applyTheme() {
        dark = isDarkNow();
        Tokens.apply(dark, themeIndex());
        BG = Tokens.BG;
        SURFACE = Tokens.SURFACE;
        SURFACE2 = Tokens.SURFACE2;
        CARD_TOP = Tokens.CARD_TOP;
        CARD_BOT = Tokens.CARD_BOT;
        CARD_STROKE = Tokens.CARD_STROKE;
        PILL_BG = Tokens.PILL_BG;
        PILL_STROKE = Tokens.PILL_STROKE;
        TEXT = Tokens.TEXT;
        DIM = Tokens.DIM;
        FAINT = Tokens.FAINT;
        LINE = Tokens.LINE;
        TRACK_OFF = Tokens.TRACK_OFF;
        THUMB_OFF = Tokens.THUMB_OFF;
        THUMB_ON = Tokens.THUMB_ON;
        BAD = Tokens.BAD;
        OK = Tokens.OK;
        WARN = Tokens.WARN;
        ACCENT = Tokens.ACCENT;
        ON_ACCENT = Tokens.ON_ACCENT;
        ACCENT_CTR = Tokens.ACCENT_CTR;
        ON_ACC_CTR = Tokens.ON_ACC_CTR;
        NAV_BG = Tokens.NAV_BG;
        LOG_BG = Tokens.LOG_BG;
        LOG_FG = Tokens.LOG_FG;
        BLUE = Tokens.BLUE;
        AMBER = Tokens.AMBER;
        VIOLET = Tokens.VIOLET;
        ROSE = Tokens.ROSE;
    }

    private boolean isDarkNow() {
        // 默认深色：整套视觉是按暗色仪表盘设计的；想跟随系统去设置里改
        String m = Store.getStr(K_NIGHT, "dark");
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
            return false;
        }
    }

    private int nightIndex() {
        String m = Store.getStr(K_NIGHT, "dark");
        for (int i = 0; i < NIGHT_VALS.length; i++) if (NIGHT_VALS[i].equals(m)) return i;
        return 3;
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

    // ─────────── 最近下载 ───────────

    private View recentCard(final String key) {
        LinearLayout c = card();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView cap = caption("最近下载");
        cap.setPadding(0, 0, 0, 0);
        head.addView(cap, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView count = chip("0 条", ACCENT);
        head.addView(count);

        final TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextSize(11.5f);
        clear.setTypeface(Typeface.DEFAULT_BOLD);
        clear.setTextColor(DIM);
        clear.setGravity(Gravity.CENTER);
        clear.setMinHeight(dp(38));
        clear.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(8);
        clear.setBackground(Widgets.rippleWrap(
                Widgets.roundStroke(PILL_BG, dp(100), Widgets.hair(this), PILL_STROKE),
                dp(100), withAlpha(TEXT, 0x18)));
        clear.setClickable(true);
        Widgets.press(clear, 0.92f);
        head.addView(clear, clp);
        c.addView(head);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(8), 0, 0);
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
                count.setText(n + " 条");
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

    /** 一条历史：序号徽章 + 内容。 */
    private View historyRow(int idx, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView no = new TextView(this);
        no.setText(String.valueOf(idx));
        no.setTextColor(ACCENT);
        no.setTextSize(10.5f);
        no.setTypeface(Typeface.DEFAULT_BOLD);
        no.setGravity(Gravity.CENTER);
        no.setBackground(Widgets.round(withAlpha(ACCENT, 0x1c), dp(8)));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(24), dp(24));
        nlp.rightMargin = dp(10);
        no.setLayoutParams(nlp);
        row.addView(no);

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(DIM);
        t.setTextSize(12.5f);
        t.setLineSpacing(dp(2), 1f);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 主题色行：5 颗色点横排，当前那颗带外圈。 */
    private View themeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(11), 0, dp(11));
        row.setMinimumHeight(dp(60));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText("主题色");
        t.setTextColor(TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);

        TextView v = new TextView(this);
        v.setText(Tokens.THEME_NAMES[themeIndex()]);
        v.setTextColor(FAINT);
        v.setTextSize(11.5f);
        v.setPadding(0, dp(2), 0, 0);
        col.addView(v);
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final int cur = themeIndex();
        for (int i = 0; i < Tokens.SWATCH.length; i++) {
            final int idx = i;
            int c = Tokens.SWATCH[i];

            FrameLayout box = new FrameLayout(this);
            box.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            box.setClickable(true);
            box.setBackground(Widgets.ripple(dp(100), withAlpha(TEXT, 0x18)));
            Widgets.press(box, 0.84f);
            box.setContentDescription(Tokens.THEME_NAMES[i] + (i == cur ? "，当前" : ""));

            if (i == cur) {
                View ring = new View(this);
                ring.setBackground(Widgets.roundStroke(0x00000000, dp(100),
                        dp(2), withAlpha(TEXT, 0xcc)));
                box.addView(ring, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
            }

            View dot = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(c);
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

    // ─────────── 日志读取 ───────────

    private void refreshLog() {
        if (logView == null) return;
        final String pkg = logPkg;
        final long seq = ++bridgeSeq;
        bridgeGot = false;

        String local = com.aplm123.dl2.core.L.tail(400);
        if (local != null && local.trim().length() > 0) {
            logView.setText(local);
        } else {
            logView.setText("读取中…");
        }

        com.aplm123.dl2.core.LogBridge.pull(this, pkg);
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (seq != bridgeSeq || bridgeGot) return;
                if (seq == bridgeSeq && logView != null) logView.setText(readLog(pkg));
            }
        }, 1200);
    }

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

    // ─────────── 功能卡片 ───────────

    private void buildTtFeatures() {
        target.addView(group("功能"));
        LinearLayout card = card();
        card.addView(caption("下载与净化"));

        card.addView(switchRow(Icons.SAVE, ACCENT, "保存按钮",
                "作者关掉下载时，原生保存按钮仍然出现", Store.K_SAVE_BUTTON, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.ALBUM, BLUE, "图集",
                "多图作品保存时去掉水印", Store.K_ALBUM_CLEAN, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.SHARE, AMBER, "分享面板",
                "底栏加「存封面 / 存头像」", Store.K_SHARE_PANEL, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.PURIFY, VIOLET, "净化",
                "去信息流广告、赞助角标、付费墙", Store.K_PURIFY, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.GLOBE, ROSE, "地区伪装",
                "改 SIM 归属地，刷出目标地区内容", Store.K_SIM_REGION, true));

        target.addView(card);
        target.addView(recentCard("dl_history"));
    }

    private void buildXFeatures() {
        target.addView(group("功能"));
        LinearLayout card = card();
        card.addView(caption("下载与解锁"));

        card.addView(switchRow(Icons.DL, ACCENT, "视频下载",
                "点下载不再跳 Premium，直取最高码率 mp4", Store.K_TW_DOWNLOAD, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.EYE, BLUE, "显示下载项",
                "服务端没给权限时，也让 X 菜单里出现「下载视频」", Store.K_TW_SHOW_DL, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.LINK, AMBER, "复制即下载",
                "没有下载项时，长按复制链接就自动开始下载", Store.K_TW_CLIP, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.UNLOCK, VIOLET, "解锁权限",
                "本地伪造已订阅判定，付费墙不再出现", Store.K_TW_UNLOCK, true));
        card.addView(divider(51));
        card.addView(switchRow(Icons.BLOCK, ROSE, "去推销",
                "拦掉「订阅以解锁」的跳转页", Store.K_TW_PAYWALL, false));

        card.addView(divider(0));
        card.addView(factRow("产物位置", "Movies/aplm-dl/x_<推文id>_<码率>k.mp4"));
        target.addView(card);
        target.addView(recentCard("x_history"));
    }

    private View factRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(12), 0, dp(2));

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(DIM);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(t);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(FAINT);
        v.setTextSize(11.5f);
        v.setLineSpacing(dp(3), 1f);
        v.setPadding(0, dp(4), 0, 0);
        row.addView(v);
        return row;
    }

    // ─────────── 地区 ───────────

    private void buildRegion() {
        if (!hasTt) return;
        target.addView(group("地区"));
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(16));

        regionBadge = new TextView(this);
        regionBadge.setTextSize(16);
        regionBadge.setTypeface(Typeface.DEFAULT_BOLD);
        regionBadge.setGravity(Gravity.CENTER);
        int bs = dp(54);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(bs, bs);
        blp.rightMargin = dp(14);
        GradientDrawable rbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ withAlpha(ACCENT, 0x30), withAlpha(BLUE, 0x16) });
        rbg.setCornerRadius(dp(17));
        rbg.setStroke(Widgets.hair(this) + 1, withAlpha(ACCENT, 0x55));
        regionBadge.setBackground(rbg);
        regionBadge.setTextColor(ACCENT);
        row.addView(regionBadge, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        regionName = new TextView(this);
        regionName.setTextColor(TEXT);
        regionName.setTextSize(19);
        regionName.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(regionName);

        regionMeta = new TextView(this);
        regionMeta.setTextColor(DIM);
        regionMeta.setTextSize(11.5f);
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
            GradientDrawable sg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{ SURFACE, Tokens.mix(SURFACE, BG, 0.55f) });
            float rr = dp(Tokens.R_SHEET);
            sg.setCornerRadii(new float[]{ rr, rr, rr, rr, 0, 0, 0, 0 });
            sg.setStroke(Widgets.hair(this), CARD_STROKE);
            sheet.setBackground(sg);

            View grip = new View(this);
            grip.setBackground(Widgets.round(withAlpha(TEXT, 0x40), dp(100)));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(38), dp(4));
            glp.gravity = Gravity.CENTER_HORIZONTAL;
            glp.bottomMargin = dp(16);
            sheet.addView(grip, glp);

            TextView t = new TextView(this);
            t.setText("选择地区");
            t.setTextColor(TEXT);
            t.setTextSize(17);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(dp(2), 0, 0, dp(14));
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
                try { pw.setDimAmount(0.62f); } catch (Throwable ignored) { }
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
        c.setMinimumHeight(dp(58));
        if (cur) {
            c.setBackground(Widgets.roundStroke(withAlpha(ACCENT, 0x1e), dp(14),
                    Widgets.hair(this) + 1, withAlpha(ACCENT, 0x88)));
        } else {
            c.setBackground(Widgets.roundStroke(SURFACE2, dp(14), Widgets.hair(this), LINE));
        }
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
        tip.setPadding(dp(4), dp(8), dp(4), 0);
        target.addView(tip);

        TextView foot = new TextView(this);
        foot.setText("墨存 · 仅自用 · 不联网");
        foot.setTextColor(FAINT);
        foot.setTextSize(11);
        foot.setLetterSpacing(0.06f);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(18), 0, dp(6));
        target.addView(foot);
    }

    // ─────────── 行为 ───────────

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

    /** 玻璃卡片：渐变底 + 1px 描边 + 圆角 22。 */
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(Widgets.glass(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    /** 卡片内小标题。 */
    private TextView caption(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(TEXT);
        t.setTextSize(13.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    /** 小胶囊 chip：浅色底 + 同色字。 */
    private TextView chip(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(color);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        t.setBackground(Widgets.round(withAlpha(color, 0x1c), dp(100)));
        return t;
    }

    private View dot(int color, int dpSize) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpSize), dp(dpSize)));
        return v;
    }

    /** 小圆形图标按钮（日志页刷新 / 复制）。 */
    private FrameLayout iconBtn(int icon, String cd, View.OnClickListener l) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Widgets.rippleWrap(
                Widgets.roundStroke(PILL_BG, dp(100), Widgets.hair(this), PILL_STROKE),
                dp(100), withAlpha(TEXT, 0x18)));
        Icons.IconView iv = new Icons.IconView(this, icon, DIM);
        b.addView(iv, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        b.setClickable(true);
        b.setContentDescription(cd);
        b.setOnClickListener(l);
        Widgets.press(b, 0.92f);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return b;
    }

    /** 彩色圆角徽章：图标放在淡化底色的圆角方里。 */
    private View badge(int icon, int tint) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Widgets.roundStroke(withAlpha(tint, 0x22), dp(12),
                Widgets.hair(this), withAlpha(tint, 0x3a)));
        Icons.IconView iv = new Icons.IconView(this, icon, tint);
        b.addView(iv, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        return b;
    }

    private View divider() { return divider(0); }

    private View divider(int insetDp) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Widgets.hair(this)));
        lp.leftMargin = dp(insetDp);
        v.setLayoutParams(lp);
        return v;
    }

    private View switchRow(int icon, int tint, String label, String desc,
                           final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        row.setMinimumHeight(dp(58));
        row.setClickable(true);
        row.setBackground(Widgets.ripple(dp(14), withAlpha(TEXT, 0x10)));
        Widgets.press(row, 0.985f);

        View b = badge(icon, tint);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(38), dp(38));
        blp.rightMargin = dp(13);
        row.addView(b, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);

        TextView ds = new TextView(this);
        ds.setText(desc);
        ds.setTextColor(DIM);
        ds.setTextSize(11.5f);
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

    /** 自绘胶囊开关：开 = 翠绿渐变轨 + 白钮；关 = 深灰轨 + 灰钮。 */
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
        float r = dp(100);
        if (on) {
            track.setBackground(Widgets.gradient(ACCENT,
                    Tokens.mix(ACCENT, 0xff000000, 0.16f), r));
        } else {
            track.setBackground(Widgets.round(TRACK_OFF, r));
        }

        GradientDrawable tg = new GradientDrawable();
        tg.setShape(GradientDrawable.OVAL);
        tg.setColor(on ? THUMB_ON : THUMB_OFF);
        thumb.setBackground(tg);
        thumb.setElevation(on ? dp(1) : 0f);

        // 48 - 22 - 3 - 3 = 20
        float target = on ? dp(20) : 0f;
        boolean reduced = Widgets.reducedMotion(this);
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
