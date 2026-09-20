package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 单 Activity 三栏主视图（v3.0 骨架）。
 *
 * 旧版：首页 5 张卡，点一张 startActivity 打开一个独立页面（5 个页面）。
 * 新版：一个 Activity，底部三栏切换，切栏是同一 Activity 内换 view。
 *
 *   FrameLayout root
 *     |-- 背景层
 *     `-- LinearLayout 竖向
 *         |-- TopBar       滚动淡出的标题栏
 *         |-- ScrollView
 *         |   `-- ContentHost   当前栏的内容（换栏只换这里）
 *         |-- FilterBar    仅「全部」栏显示，切换 下载/媒体
 *         `-- BottomTabs   全部 / 插眼 / 设置
 */
public final class PanelActivity extends Activity {

    private AppSkin skin;
    private UiData data;

    private LinearLayout topBar;
    private TextView titleView;
    private TextView subView;
    private ScrollView scroller;
    private FrameLayout host;
    private LinearLayout filterBar;
    private LinearLayout tabsBar;

    private int viewIndex = 0;
    private int filterIndex = 0;
    private View currentContent;
    private final TextView[] tabLabels = new TextView[3];

    private static final String[] TAB_NAMES = { "全部", "插眼", "设置" };
    private static final String[] FILTER_NAMES = { "下载", "媒体" };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try { requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignored) { }
        skin = new AppSkin(this);
        applySystemBars();
        data = UiData.load(this);
        setContentView(build());
        showView(0, false);
    }

    /**
     * 状态栏：铺到页面底下，不再留一条黑边。
     *
     * 之前完全没处理 —— 顶部那块黑是系统默认状态栏，压在页面之上，
     * 所以页面顶部永远断一条。
     *
     * 做法分三件（缺一不可）：
     *   1. 状态栏本身透明，让页面背景透上去
     *   2. 图标文字按当前深浅切色（浅色底用深色图标，反之亦然）
     *   3. 内容顶部补一圈 padding = 状态栏高度
     *      否则标题会被状态栏盖住 —— 这是沉浸式最常见的翻车点
     *
     * 注意 3 要放在 build() 之后、拿到 topBar 再补，
     * 所以这里只做 1 和 2，padding 在 build() 里补。
     */
    private void applySystemBars() {
        try {
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            w.setStatusBarColor(0x00000000);

            // 图标明暗：浅色背景要深色图标，反之浅色图标。
            // 这里用 skin 判断，保证跟页面底色一致（用户可能强制了深浅）。
            int flags = w.getDecorView().getSystemUiVisibility();
            if (skin.isDark()) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        } catch (Throwable ignored) { }
    }

    /** 状态栏高度（px）。取不到时给一个保守值，别让标题贴顶。 */
    private int statusBarHeight() {
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) { }
        return skin.dp(24);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 回到前台重新取数：切完主题、改完开关，回来必须是新的
        data = UiData.load(this);
        showView(viewIndex, false);
    }

    // ================= 骨架 =================

    private View build() {
        FrameLayout root = new FrameLayout(this);

        View bg = skin.backgroundLayer();
        root.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(0x00000000);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // 顺序要紧：buildTopBar() 内部要往 scroller 上挂滚动监听，
        // 先把 scroller 建出来，否则字段还是 null，onCreate 直接 NPE。
        scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setClipToPadding(false);
        scroller.setBackgroundColor(0x00000000);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setVerticalScrollBarEnabled(false);

        column.addView(buildTopBar());

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        column.addView(scroller, slp);

        host = new FrameLayout(this);
        host.setBackgroundColor(0x00000000);
        scroller.addView(host, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 筛选胶囊不再挂在底部：它跟 tab 栏叠在一起会成两块板。
        // 现在由各视图自己在内容顶部画（见 ViewAll），这里只留一个占位。
        filterBar = buildFilterBar();
        filterBar.setVisibility(View.GONE);

        tabsBar = buildTabs();
        column.addView(tabsBar);

        return root;
    }

    /**
     * TopBar：大标题 + 副标题。
     * 滚动时淡出并轻微上移——HIG 的 scroll edge effect，
     * 内容滚到栏下用渐变淡出，而不是给栏铺一块实色背景。
     */
    private View buildTopBar() {
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(0x00000000);
        // 顶部多留一圈状态栏高度：状态栏透明后页面会铺到它底下，
        // 不补的话标题会被时间和信号图标压住。
        // 标题区收紧（v3.6）：原来 statusBar +18 / bottom 12，
        // 加上 sectionLabel 的 top 18，标题到第一张卡之间有近 90dp 空白，
        // 那是"没排好"不是"留白"。这里把底部收到 2。
        topBar.setPadding(skin.dp(20), statusBarHeight() + skin.dp(14),
                skin.dp(20), skin.dp(2));

        titleView = new TextView(this);
        titleView.setTextSize(AppSkin.T_LARGE);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(skin.text());
        topBar.addView(titleView);

        subView = new TextView(this);
        subView.setTextSize(AppSkin.T_SUB);
        subView.setTextColor(skin.textSub());
        // 副标题给足行高，避免和下方卡片挤在一起
        subView.setLineSpacing(skin.dpf(2f), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = skin.dp(5);
        topBar.addView(subView, slp);

        // 滚一点就把标题压下去，给内容让出高度；回顶再淡回来。
        // 用透明度和位移而不是 visibility，滚动手感才连续。
        scroller.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override public void onScrollChange(View v, int x, int y, int ox, int oy) {
                float k = y / (float) skin.dp(64);
                if (k > 1f) k = 1f;
                titleView.setAlpha(1f - k * 0.55f);
                subView.setAlpha(1f - k * 0.85f);
                float rise = -k * skin.dpf(6f);
                titleView.setTranslationY(rise);
                subView.setTranslationY(rise);
            }
        });
        return topBar;
    }

    /** FilterBar：仅「全部」栏显示，在两个数据源之间切换。 */
    private LinearLayout buildFilterBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0x00000000);
        bar.setPadding(skin.dp(20), skin.dp(4), skin.dp(20), skin.dp(4));
        bar.setVisibility(View.GONE);
        return bar;
    }

    private void renderFilterBar() {
        if (filterBar == null) return;
        filterBar.removeAllViews();
        if (viewIndex != 0) {
            filterBar.setVisibility(View.GONE);
            return;
        }
        filterBar.setVisibility(View.VISIBLE);
        for (int i = 0; i < FILTER_NAMES.length; i++) {
            final int idx = i;
            final boolean active = (i == filterIndex);
            TextView chip = new TextView(this);
            chip.setText(FILTER_NAMES[i]);
            chip.setTextSize(AppSkin.T_LABEL);
            chip.setGravity(Gravity.CENTER);
            chip.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            chip.setTextColor(active ? skin.accent() : skin.textSub());
            chip.setPadding(skin.dp(16), skin.dp(8), skin.dp(16), skin.dp(8));
            chip.setBackground(active
                    ? skin.pillBackground()
                    : skin.rounded(0x00000000, 999f));
            chip.setClickable(true);
            chip.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) Motion.press(v, true);
                    else if (e.getAction() == MotionEvent.ACTION_UP
                            || e.getAction() == MotionEvent.ACTION_CANCEL) {
                        Motion.press(v, false);
                    }
                    return false;
                }
            });
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx == filterIndex) return;
                    filterIndex = idx;
                    Motion.press(v, false);
                    renderFilterBar();
                    renderContent(true);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = skin.dp(8);
            filterBar.addView(chip, lp);
        }
    }

    /**
     * BottomTabs：三栏切换。
     *
     * 切栏是同一 Activity 内换 view，不再 startActivity。
     * 独立页面之间切会整页重建（背景闪一下、滚动位置丢失），
     * 三栏共享一个窗口后，切换只在 ContentHost 里换内容。
     */
    private LinearLayout buildTabs() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(skin.groupBackground());
        bar.setPadding(skin.dp(6), skin.dp(6), skin.dp(6), skin.dp(6));
        // 顶部一条极细边线：底栏与内容区之间的分界。
        // 深色下不能靠明度差分层（差太大会像两块板），靠一条线更干净。
        bar.setElevation(skin.dpf(0.5f));

        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(TAB_NAMES[i]);
            t.setTextSize(AppSkin.T_LABEL);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, skin.dp(11), 0, skin.dp(11));
            t.setClickable(true);
            // 按压反馈：所有可点元素都该有，这是"界面听到了你"最便宜的表达
            t.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) Motion.press(v, true);
                    else if (e.getAction() == MotionEvent.ACTION_UP
                            || e.getAction() == MotionEvent.ACTION_CANCEL) {
                        Motion.press(v, false);
                    }
                    return false;
                }
            });
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx == viewIndex) return;
                    showView(idx, true);
                }
            });
            tabLabels[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return bar;
    }

    /** 渲染 tab 的激活态。只改颜色与底，不重建子 View。 */
    private void renderTabs() {
        for (int i = 0; i < tabLabels.length; i++) {
            TextView t = tabLabels[i];
            if (t == null) continue;
            boolean active = (i == viewIndex);
            t.setTextColor(active ? skin.accent() : skin.textSub());
            t.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            if (active) {
                t.setBackground(skin.pillBackground());
                // 激活态淡入 + 微微"胀"一下，切换时有落点感
                t.setAlpha(0.6f);
                t.setScaleX(0.96f);
                t.setScaleY(0.96f);
                t.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(Motion.STATE)
                        .setInterpolator(Motion.easeOut()).start();
            } else {
                t.setBackground(null);
                t.setAlpha(1f);
                t.setScaleX(1f);
                t.setScaleY(1f);
            }
        }
    }

    // ================= 切换 =================

    private void showView(int index, boolean animate) {
        viewIndex = index;
        titleView.setText(TAB_NAMES[index]);
        subView.setText(viewSubtitle(index));
        renderTabs();
        renderFilterBar();
        renderContent(animate);
    }

    private String viewSubtitle(int index) {
        if (index == 0) {
            return data.wardTotal + " 条插眼  ·  " + data.hostsInstalled + " 个宿主";
        }
        if (index == 1) {
            return data.wardVideos + " 个作品  ·  " + data.wardAuthors + " 位作者";
        }
        return data.hostReady() ? "模块已就绪" : "未检测到宿主";
    }

    /** 换栏只换 ContentHost 的内容，顶部与底部栏原地不动。 */
    private void renderContent(boolean animate) {
        View next;
        if (viewIndex == 0)      next = ViewAll.build(this, skin, data, filterIndex);
        else if (viewIndex == 1) next = ViewWard.build(this, skin, data);
        else                     next = ViewSettings.build(this, skin, data);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);

        if (animate) {
            final View old = currentContent;
            if (old != null) {
                // 旧内容当场淡出并从布局摘掉：留在树上会和新的叠在一起，
                // 又因为外层是 FrameLayout(wrap) 把高度撑成两者之和。
                old.animate().alpha(0f).setDuration(Motion.STATE)
                        .setInterpolator(Motion.easeOut()).start();
                host.removeView(old);
            }
            host.addView(next, lp);
            currentContent = next;
            // 换数据源时给一点水平位移，建立「在一列里移动」的空间模型
            float dir = (viewIndex == 0) ? -1f : 1f;
            Motion.slideIn(next, dir * 12f, Motion.VIEW);
        } else {
            host.removeAllViews();
            host.addView(next, lp);
            currentContent = next;
            Motion.enter(next, 0L, Motion.RISE_PANEL, Motion.ENTER_PANEL);
        }
        scroller.scrollTo(0, 0);
    }

    // ================= 保留的公开方法（旧调用方依赖） =================

    /** 供内容区切换数据源（下载 / 媒体）。筛选 UI 现在画在内容顶部。 */
    void setFilter(int index) {
        if (index == filterIndex) return;
        filterIndex = index;
        renderFilterBar();
        renderContent(true);
    }

    public SharedPreferences prefs() {
        return skin.prefs();
    }

    public String listMode() {
        return prefs().getString(AppSkin.KEY_LIST_MODE, AppSkin.MODE_CAROUSEL);
    }

    public boolean isLauncherIconShowing() {
        try {
            ComponentName alias = new ComponentName(this, getPackageName() + ".Launcher");
            int state = getPackageManager().getComponentEnabledSetting(alias);
            return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable t) {
            return true;
        }
    }
}
