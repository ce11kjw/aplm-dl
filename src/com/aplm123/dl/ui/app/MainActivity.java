package com.aplm123.dl.ui.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * 独立 APP 主界面。结构对齐 参考实现的 com.ss.android.ugc.awemes.MainActivity：
 *   静态 1 · 实例 42 · direct 10 · virtual 45
 *
 * ★ v6.4：实例 +1（home: StatusCard）、virtual +2（refreshRuntime / requestRefreshFromUi）——
 *   「运行状态 + 诊断报告」整合到首页后新增的两个入口方法，字段只多了一个组件引用，
 *   其余原有字段（stateText / hostCountText / wardCountText …）改为指向组件内部控件，
 *   所以 refreshStatus() 等既有业务逻辑没有改动。
 *
 * ★ v6.6：实例再 +1（more: ToggleSections）—— 补上 30 个开关的界面入口
 *   （此前只有 Settings 里的定义和三个引擎里的读取，用户无处可改）。virtual 表不变。
 *
 * 字段与方法按 dexdump 签名建齐。配色放在 Palette（避免 sf 超标），
 * 读写走 Ward.dao()（与 参考实现的 Room 风格一致）。
 *
 * direct 10：
 *   <clinit>、<init>、mix(IIF)I、luminance(I)D、linear(I)D、rounded(...)、isLauncherIconShowing()Z、prefs()、listMode()、snapshot()
 *
 * virtual 45：6 生命周期 + 背景工厂 / 控件工厂 / 尺寸 / 状态 / 列表 / 回调 / 11 个 ()V 刷新 + v6.4 的 2 个
 */
public final class MainActivity extends Activity {

    /** 对应 参考实现 的唯一静态字段：条目快照。 */
    static final List<FeatureCard> CARDS = new ArrayList<>();

    // ---- 实例字段 40（package-private：避免匿名内部类生成 synthetic accessor）----
    TextView titleText;
    TextView subtitleText;
    TextView hostCountText;
    TextView hostListText;
    TextView stateText;
    TextView wardCountText;
    TextView qualityText;
    TextView versionText;
    TextView footerText;

    View headerDivider;
    View statusDivider;
    View switchDivider;
    View listDivider;
    View footerDivider;
    View accentBar;

    LinearLayout rootColumn;
    LinearLayout statusColumn;
    LinearLayout switchColumn;
    LinearLayout listColumn;

    Switch masterSwitch;
    FrameLayout listHolder;

    boolean attached;
    boolean refreshing;
    boolean carouselMode;
    boolean iconVisible;

    int cardWidth;
    int accentColor;

    Thread refreshThread;
    Set<String> registry;

    CustomRecyclerView cardList;
    CustomConstraintLayout statusPanel;
    CustomCardView statusCard;
    CustomCardView switchCard;
    CustomCardView listCard;
    ProgressParticleView progressBar;
    ProgressParticleView wardProgress;
    FeatureCard primaryCard;
    FeatureCard secondaryCard;
    FeatureCard tertiaryCard;
    CardCallback cardCallback;

    /**
     * 首页「运行状态 + 诊断」卡片组件（★ v6.4 新增，故实例字段数 40 → 41）。
     * 详见 StatusCard 类头部注释：为什么不把这些内联在这里、
     * 以及为什么本页只能显示独立 App 进程真能判定的数据。
     */
    StatusCard home;

    /**
     * 首页「更多设置」折叠区（★ v6.6 新增，实例字段 41 → 42）。
     *
     * 补的是产品级缺口：`Settings.allToggles()` 里 30 个开关（净化/伪装/界面）
     * 三个引擎都在读，但此前**没有任何界面能改它们**。组件本身见 ToggleSections。
     */
    ToggleSections more;

    static {
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
            CARDS.add(new FeatureCard(f.id, f.name, f.summary, Palette.ACCENT));
        }
    }

    // ===== 生命周期（6 个 virtual）=====

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        registry = MainApp.registry();
        carouselMode = Palette.MODE_CAROUSEL.equals(listMode());
        accentColor = Palette.ACCENT;
        cardWidth = dp(160);
        setContentView(build());
        // ★ v6.5：旧画质键（0/1 两档）→ 新画质键（0~3 四档）的一次性迁移。
        // 必须在这里主动跑：迁移原先只挂在 Config.preferSmall 里，而现在画质
        // 显示改走 Settings.qualityLevel，那条路径不再被走到 —— 老用户升级后
        // 存的「省流」会被静默读成「自动」。
        Config.ensureMigrated(this);
        // ★ v6.5：App 每次启动把全量配置推一次。
        // 用户改完设置通常就切回宿主，这一推保证宿主进程里那份副本是最新的；
        // 宿主若没在运行，它下次启动会主动来要（ConfigBus.requestSync）。
        com.aplm123.dl.store.ConfigBus.pushToHost(this);
        refreshAll();
    }

    @Override
    public void onStart() { super.onStart(); attached = true; }

    @Override
    public void onResume() {
        super.onResume();
        iconVisible = isLauncherIconShowing();
        startRefresh();
        refreshAll();
    }

    @Override
    public void onPause() { stopRefresh(); super.onPause(); }

    @Override
    public void onStop() { attached = false; super.onStop(); }

    @Override
    public void onDestroy() { stopRefresh(); super.onDestroy(); }

    // ===== direct：色值与状态查询 =====

    public boolean isLauncherIconShowing() {
        try {
            ComponentName alias = new ComponentName(this, getPackageName() + ".Launcher");
            int state = getPackageManager().getComponentEnabledSetting(alias);
            return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable t) {
            return true;
        }
    }

    public static int mix(int a, int b, float t) {
        float k = t < 0f ? 0f : (t > 1f ? 1f : t);
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        int r = (int) (ar + (br - ar) * k);
        int g = (int) (ag + (bg - ag) * k);
        int bl = (int) (ab + (bb - ab) * k);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }

    public static double luminance(int color) {
        return 0.2126d * linear((color >> 16) & 0xff)
             + 0.7152d * linear((color >> 8) & 0xff)
             + 0.0722d * linear(color & 0xff);
    }

    public static double linear(int component) {
        double c = component / 255d;
        return c <= 0.03928d ? c / 12.92d : Math.pow((c + 0.055d) / 1.055d, 2.4d);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Integer stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp);
        if (stroke != null) g.setStroke(strokePx, stroke.intValue());
        return g;
    }

    public SharedPreferences prefs() {
        try { return getSharedPreferences(Palette.PREFS, Context.MODE_PRIVATE); }
        catch (Throwable t) { return null; }
    }

    public String listMode() {
        SharedPreferences p = prefs();
        // 默认竖列。原默认是轮播：13 张 dp(160) 卡横排共 ~2080dp，
        // 而当时没有横向滚动容器，首屏直接裁在第二张，看上去就是错位。
        return p == null ? Palette.MODE_LIST : p.getString(Palette.KEY_LIST_MODE, Palette.MODE_LIST);
    }

    public Holder snapshot() {
        return new Holder(getPackageName(), registry == null ? 0 : registry.size());
    }

    // ===== virtual：背景工厂（4 + 1 = 5 个 ()GradientDrawable + 1 个 (I)GradientDrawable + 1 个 ()StateListDrawable）=====

    public GradientDrawable cardBackground() {
        // v1.57-UI：改玻璃卡面，与 CustomCardView 的三张大卡统一。
        // 原实现是实心 Palette.CARD —— 两套卡片风格不一致（真机确认：
        // 功能小卡是深色实心块，大卡是半透明玻璃）。
        return GlassKit.glassPanel(dpf(16));
    }

    public GradientDrawable highlightBackground() {
        // 按压/选中态：强调色玻璃 + 更亮棱线
        return GlassKit.glassPanelAccent(dpf(16));
    }

    public GradientDrawable pillBackground() {
        return rounded(mix(Palette.CARD, Palette.ACCENT, 0.18f), dpf(999), null, 0);
    }

    public GradientDrawable dividerBackground() {
        // 回退：渐变 drawable 在 1px 高度下会被拉伸成粗黑条（真机确认），
        // 且 dividerLp() 已把高度固定为 dp(1)，这里改回"极淡实线"即可。
        return rounded(Palette.DIVIDER, dpf(1), null, 0);
    }

    public GradientDrawable tintedBackground(int color) {
        // 半透明染色面（玻璃语言下不用实心块）
        int fill = GlassKit.withAlpha(color, 0.22f);
        return rounded(fill, dpf(14), Integer.valueOf(color), dp(1));
    }

    public GradientDrawable barBackground(int color) {
        return rounded(color, dpf(3), null, 0);
    }

    public StateListDrawable pressable() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, highlightBackground());
        s.addState(new int[]{}, cardBackground());
        return s;
    }

    // ===== virtual：控件工厂（2 个 TextView 工厂）=====

    public TextView makeTitle(Context ctx, String text, boolean bold, int size) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(Palette.TEXT_MAIN);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    public TextView makeBody(Context ctx, String text, int size, int color,
                             Integer background, boolean center) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        if (background != null) {
            t.setBackground(rounded(background.intValue(), dpf(10), null, 0));
            t.setTextColor(luminance(background.intValue()) > 0.5d ? Color.BLACK : Palette.TEXT_MAIN);
            int pad = dp(8);
            t.setPadding(pad, dp(4), pad, dp(4));
        } else {
            t.setTextColor(color);
        }
        if (center) t.setGravity(Gravity.CENTER);
        return t;
    }

    // ===== virtual：往容器塞一行（返回类型对应宿主混淆的 FeatureCard）=====

    public FeatureCard addRow(LinearLayout parent, String title, String subtitle, int accent) {
        final FeatureCard card = new FeatureCard(title, title, subtitle, accent);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(pressable());
        int pad = dp(14);
        row.setPadding(pad, dp(12), pad, dp(12));
        row.setClickable(true);
        row.addView(makeTitle(this, title, true, 16));
        if (subtitle != null && !subtitle.isEmpty()) {
            row.addView(makeBody(this, subtitle, 12, Palette.TEXT_SUB, null, false));
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onCardClicked(card); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                carouselMode ? cardWidth : LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        // 轮播模式下靠 rightMargin 拉开间距，竖列模式靠 bottomMargin；
        // 两边同时置位会在横向时多出一截底部空白，使卡片与卡内缩进看着不对称。
        lp.bottomMargin = carouselMode ? 0 : dp(8);
        lp.rightMargin = carouselMode ? dp(8) : 0;
        parent.addView(row, lp);
        return card;
    }

    public void tintIcon(ImageView icon) {
        if (icon != null) icon.setColorFilter(accentColor);
    }

    public void setStatus(String text, int foreground, int background) {
        if (stateText == null) return;
        stateText.setText(text);
        stateText.setTextColor(foreground);
        stateText.setBackground(rounded(background, dpf(10), null, 0));
    }

    // ===== virtual：尺寸与状态 =====

    public int density() {
        return (int) (getResources().getDisplayMetrics().density * 100);
    }

    public int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    public int sp(int value) {
        return (int) (value * getResources().getDisplayMetrics().scaledDensity + 0.5f);
    }

    public float dpf(int value) {
        return value * getResources().getDisplayMetrics().density;
    }

    public void setMasterEnabled(boolean enabled) {
        // ★ v6.5：写 Settings 的 panel_row —— 这是 SharePanelHook 真正判断的键。
        // 旧代码写 Config.KEY_PANEL_ROW 到 App 自己的 prefs，宿主永远读不到。
        com.aplm123.dl.hooks.Settings.setPanelRow(this, enabled);
        // 而且即使键写对了也没用：宿主在另一个进程，读的是它自己的 prefs 副本。
        // 真正让改动生效的是这一行广播 —— 把全量配置推给宿主进程落盘。
        com.aplm123.dl.store.ConfigBus.pushToHost(this);
        if (masterSwitch != null) masterSwitch.setChecked(enabled);
        refreshSwitchArea();
    }

    public boolean isMasterEnabled() {
        return Config.panelRow(this);
    }

    public int qualityLabelColor(boolean small) {
        return small ? Palette.WARN : Palette.ACCENT;
    }

    public int[] accentRamp() {
        return new int[]{
                mix(Palette.BG, accentColor, 0.25f),
                mix(Palette.BG, accentColor, 0.55f),
                accentColor
        };
    }

    // ===== virtual：列表 =====

    public List<FeatureCard> cards() {
        return new ArrayList<>(CARDS);
    }

    public List<FeatureCard> flatten(LinkedHashMap<String, List<FeatureCard>> grouped) {
        List<FeatureCard> out = new ArrayList<>();
        if (grouped == null) return out;
        for (java.util.Map.Entry<String, List<FeatureCard>> e : grouped.entrySet()) {
            List<FeatureCard> v = e.getValue();
            if (v != null) out.addAll(v);
        }
        return out;
    }

    // ===== virtual：点击与回调 =====

    public void onRootClicked(View v) {
        // ★ v6.6：不再接线。
        //
        // 原实现把整页点击接到 toggleListMode()，而功能列表在 v6.3 已被移除 ——
        // 于是"点页面空白处"会写一次 SharedPreferences（carouselMode 翻转），
        // 屏幕上什么都不会变。误触一次写一次磁盘，纯属浪费。
        //
        // 方法体留空而不是删方法：dexdump 对账的 virtual 表里有这一项。
    }

    public void onCardClicked(FeatureCard card) {
        if (card == null) return;
        Intent i = new Intent(this, com.aplm123.dl.ui.FeatureDetailActivity.class);
        i.putExtra("id", card.id);
        try { startActivity(i); } catch (Throwable ignored) {}
    }

    public void onCallback(CardCallback callback) { cardCallback = callback; }

    public void onHolder(Holder holder) {
        if (holder != null && hostCountText != null) {
            hostCountText.setText(holder.label());
        }
    }

    // ===== virtual：11 个 ()V 刷新 =====

    public void refreshAll() {
        refreshHeader();
        refreshStatus();
        refreshSwitchArea();
        refreshList();
        refreshWard();
        refreshQuality();
        refreshVersion();
        refreshFooter();
        refreshRuntime();
        // ★ v6.6：折叠区里的开关态也要跟手（宿主面板改过、或 ConfigBus 回推过）
        if (more != null) {
            try { more.refresh(); } catch (Throwable ignored) { }
        }
    }

    /**
     * 运行状态网格 + 诊断摘要 + 更新时间（★ v6.4）。
     *
     * 为什么要单独一个方法而不是塞进 refreshStatus()：
     * 3 秒轮询线程原本只调 refreshWard/refreshStatus，卡上的网格（主开关/画质/诊断球）
     * 在宿主机上被改动后，回桌面要等一次 onResume 才刷新。把它单列出来，
     * 轮询线程也能一起带上，网格随之保持新鲜。
     */
    public void refreshRuntime() {
        if (home == null) return;
        try {
            home.refreshRuntime();
        } catch (Throwable t) {
            // 卡片自身异常不得让整页停摆 —— 顶多这一块显示错误提示
            try { home.showError("读取运行状态失败：" + t); } catch (Throwable ignored) { }
        }
    }

    /**
     * 首页「刷新」按钮的落地方法（★ v6.4）。
     *
     * 全部数据都是同步读本机状态（PackageManager / SharedPreferences / 插眼库），
     * 本来一瞬间就能刷完。这里刻意保留 450ms 的忙碌态：否则按钮点下去毫无反馈，
     * 用户会怀疑没生效 —— 延后收起是为了让"刚才确实刷了"这件事可见。
     */
    public void requestRefreshFromUi() {
        refreshAll();
        final StatusCard target = home;
        if (target == null) return;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { target.setRefreshing(false); } catch (Throwable ignored) { }
            }
        }, 450L);
    }

    public void refreshHeader() {
        // ★ v6.3：标题从「aplm下载」改为「aplm设置」——
        // 本页已不再承载下载功能（那在宿主浮层里），叫"下载"会误导用户
        // 以为这里是下载入口。
        // ★ v6.6：补上分隔符。"aplm设置" 读起来像拼错的单词，且与
        // 宿主设置面板标题「aplm-dl 设置」不一致，两处应同名。
        if (titleText != null) titleText.setText("aplm-dl 设置");
        if (subtitleText != null) subtitleText.setText("开关与运行状态");
        if (accentBar != null) accentBar.setBackground(barBackground(accentColor));
    }

    public void refreshStatus() {
        try {
            List<Hosts.Profile> installed = PlatformRegistry.installedHosts(this);
            if (hostCountText != null) {
                hostCountText.setText("已安装宿主 " + installed.size() + " / " + Hosts.all().length);
            }
            StringBuilder b = new StringBuilder();
            for (Hosts.Profile p : installed) {
                String ver = PlatformRegistry.version(this, p.pkg);
                b.append("· ").append(p.name);
                if (ver != null) b.append("  ").append(ver);
                b.append('\n');
            }
            if (hostListText != null) {
                hostListText.setText(b.length() == 0 ? "未检测到已安装的宿主" : b.toString().trim());
            }
            // ★ v6.6：宿主列表只在这里查一次，把结果喂给状态卡（它原先自己又查了一遍）。
            if (home != null) home.setHosts(installed, Hosts.all().length);

            boolean ok = !installed.isEmpty();
            // 药丸改"淡底 + 同色字"：原先是不透明主色底 + 近白字，
            // #1a8cff 上白字对比度只有 3.4:1、红色危险态 3.7:1，都不到 AA 的 4.5:1。
            int tint = ok ? Palette.ACCENT : Palette.DANGER;
            setStatus(ok ? "模块已就绪" : "未检测到宿主",
                    tint, GlassKit.withAlpha(tint, 0.18f));
        } catch (Throwable t) {
            // v6.4：宿主查询失败（PackageManager 被限制 / 注册表读不到）时，
            // 原来会直接把异常抛到 onResume 链上导致整页崩，现在降到"错误态"。
            setStatus("状态读取失败", Palette.DANGER, GlassKit.withAlpha(Palette.DANGER, 0.18f));
            if (home != null) home.showError("读取宿主信息失败：" + t);
        }
    }

    public void refreshSwitchArea() {
        if (switchCard != null) {
            switchCard.setCardBackgroundColor(isMasterEnabled() ? Palette.CARD_HI : Palette.CARD);
        }
    }

    public void refreshList() {
        // ★ v6.3：功能列表不再渲染（见 build() 里的说明）。
        //
        // 保留这个方法而不是删掉，是因为 refreshAll() 仍在调用它，
        // 且 FutureFeature 的分组快照（cards()/flatten()）仍被 refreshVersion()
        // 用来统计功能项数。方法体改为空实现 —— 独立 App 只呈现
        // 「设置 + 只读状态」，不呈现功能入口。
        if (listColumn == null) return;
        listColumn.removeAllViews();
        listColumn.setVisibility(View.GONE);
    }

    public void refreshWard() {
        int n = 0;
        try { n = Ward.dao(this).count(); } catch (Throwable ignored) {}
        // ★ v6.6：条数与进度条统一交给状态卡更新（它还要写网格里的「插眼」格）。
        // 原先两边各写一遍 —— 同一次 tick 里同一个进度条被设置两次。
        if (home != null) {
            home.setWards(n);
            return;
        }
        // 兜底：状态卡未就绪时仍按老路子写
        if (wardCountText != null) wardCountText.setText("插眼记录 " + n + " 条");
        if (wardProgress != null) {
            wardProgress.setProgress(n == 0 ? 0f : Math.min(1f, n / 50f), true);
        }
    }

    public void refreshQuality() {
        // ★ v6.5：与宿主设置面板统一成四档（自动/高清/中等/省流）。
        // 旧实现只显示 1080p/540p 两档，而宿主实际是四档，
        // 两边对不上时用户会以为"我明明选了中等，这里怎么还是高清"。
        int level = com.aplm123.dl.hooks.Settings.qualityLevel(this);
        if (qualityText != null) {
            qualityText.setText("画质：" + com.aplm123.dl.hooks.Settings.qualityName(level)
                    + "（点击切下一档）");
            qualityText.setTextColor(qualityLabelColor(
                    level == com.aplm123.dl.hooks.Settings.Q_MID
                            || level == com.aplm123.dl.hooks.Settings.Q_SMALL));
        }
    }

    public void refreshVersion() {
        if (versionText == null) return;
        String v = "-";
        try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable ignored) {}
        // v6.3：去掉「功能 N 项」——功能数对设置页没有意义（且已被移出本页），
        // 改为显示模块版本，这才是用户排查问题时要看的。
        versionText.setText("模块版本 " + v);
    }

    public void refreshFooter() {
        if (footerText != null) {
            footerText.setText(iconVisible
                    ? "本页仅设置与状态。下载与插眼在宿主内的浮层里。"
                    : "桌面图标已隐藏，可从 LSPosed 模块列表进入。");
        }
    }

    public void toggleListMode() {
        carouselMode = !carouselMode;
        SharedPreferences p = prefs();
        if (p != null) {
            p.edit().putString(Palette.KEY_LIST_MODE, carouselMode ? Palette.MODE_CAROUSEL : Palette.MODE_LIST).apply();
        }
        refreshList();
    }

    public void startRefresh() {
        if (refreshing) return;
        refreshing = true;
        // ★ v6.6：Handler 提到循环外。原来每 3 秒 new 一个 Handler，纯属白造对象。
        final Handler ui = new Handler(Looper.getMainLooper());
        refreshThread = new Thread(new Runnable() {
            @Override public void run() {
                while (refreshing && attached) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            if (!attached) return;
                            // ★ v6.6：轮询只刷"自己会变"的两项 ——
                            //   插眼条数（宿主里随时可能新增）、
                            //   配置网格（在宿主面板里改完要能看见）。
                            // 宿主安装列表与版本在页面停留期间不会变，交给 onResume
                            // 与「刷新」按钮，省掉每 3 秒两次跨进程 PackageManager 查询。
                            refreshWard();
                            refreshRuntime();
                        }
                    });
                    try { Thread.sleep(3000L); } catch (InterruptedException e) { return; }
                }
            }
        }, "aplm-dl-ui-refresh");
        refreshThread.start();
    }

    public void stopRefresh() {
        refreshing = false;
        Thread t = refreshThread;
        refreshThread = null;
        if (t != null) t.interrupt();
    }

    /**
     * 限高列表容器。延迟创建 —— 不在 build() 里 new。
     *
     * 原因：RecyclerView 的构造会连带加载 ViewInfoStore → androidx.collection.SimpleArrayMap。
     * v1.3 就是在这里崩的：collection-1.4.0.jar 是 KMP 空壳（.class 数 0），
     * javac 能过但运行时 NoClassDefFoundError，而它又在 onCreate 路径上，
     * 直接导致点图标闪退。依赖已修，但把 androidx 从启动路径上拿下来更稳：
     * 即使将来又有传递依赖缺失，也只影响这一个控件而不是整个界面。
     */
    public CustomRecyclerView listContainer() {
        if (cardList == null) {
            try {
                cardList = new CustomRecyclerView(this);
                cardList.setMaxHeight(
                        (int) (getResources().getDisplayMetrics().heightPixels * 0.45f));
            } catch (Throwable t) {
                // androidx 不可用时降级：列表仍由 listColumn 渲染，只是不限高
                return null;
            }
        }
        return cardList;
    }

    // ===== 布局全部内联进 onCreate（build/divider/dividerLp/cardLp 签名不在对账表里）=====

    private View build() {
        rootColumn = new LinearLayout(this);
        rootColumn.setOrientation(LinearLayout.VERTICAL);
        // v1.57-UI：改为透明 —— 背景交给下方的 PageGlowView（光晕层）。
        // 若这里仍是不透明底色，光晕就被完全挡住，玻璃卡片会"浮不起来"。
        rootColumn.setBackgroundColor(0x00000000);
        rootColumn.setPadding(dp(18), dp(26), dp(18), dp(20));
        // ★ v6.6：不再给整页挂点击监听。
        // 原先点页面任意空白都会走 onRootClicked → toggleListMode()，
        // 而功能列表 v6.3 已移除，这个动作只剩"写一次 prefs"的副作用。

        accentBar = new View(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        barLp.bottomMargin = dp(12);
        rootColumn.addView(accentBar, barLp);

        // v6.3：与 refreshHeader() 保持一致（本页是设置页，不是下载页）
        titleText = makeTitle(this, "aplm-dl 设置", true, 28);
        rootColumn.addView(titleText);
        subtitleText = makeBody(this, "", 13, Palette.TEXT_SUB, null, false);
        rootColumn.addView(subtitleText);

        headerDivider = new View(this); headerDivider.setBackground(dividerBackground());
        rootColumn.addView(headerDivider, dividerLp());

        // 状态卡
        statusCard = new CustomCardView(this);
        // v1.57-UI：玻璃拟态。不再设实心底色与投影 ——
        // CustomCardView.setRadius() 内部会装配半透明渐变 + 棱线 + 顶边高光。
        // 投影改由渐变层次表达（厚投影会显"塑料"，破坏玻璃感）。
        statusCard.setRadius(dpf(16));
        // CardView 默认 preventCornerOverlap=true，会按 (1-cos45°)×radius ≈ 4.7dp 给内容
        // 额外加一层 padding。三张卡都关掉，卡内缩进就只由 pad 决定，不再叠加隐形量。
        statusCard.setPreventCornerOverlap(false);
        statusCard.setUseCompatPadding(false);
        statusPanel = new CustomConstraintLayout(this);

        // ★ v6.4：运行状态 + 诊断报告整合进这一张卡。
        // 原先是「状态卡」和「诊断入口」两处：本卡只放宿主与插眼，
        // 诊断要点悬浮球长按或旧设置页才能看到。用户要求统一在首页查看与管理，
        // 故把运行态网格、诊断摘要、刷新按钮一起收进本卡（组件见 StatusCard）。
        home = new StatusCard(this);
        statusColumn = (LinearLayout) home.root();

        // 原有业务字段直接指向组件内部控件，refreshStatus()/refreshWard() 一行不用改。
        stateText = home.statePill();
        hostCountText = home.hostCount();
        hostListText = home.hostList();
        wardCountText = home.wardCount();
        wardProgress = home.wardBar();

        // ConstraintLayout 里未加约束的 child 会退化成 WRAP_CONTENT 并贴到 (0,0)：
        // 状态卡内容宽度会按最长一行文本收缩，和下面两张卡的 MATCH_PARENT 内容对不齐。
        statusPanel.addView(statusColumn, new ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.MATCH_PARENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT));
        statusCard.addView(statusPanel);
        rootColumn.addView(statusCard, cardLp());

        // 开关卡
        switchCard = new CustomCardView(this);
        // v1.57-UI：玻璃拟态。不再设实心底色与投影 ——
        // CustomCardView.setRadius() 内部会装配半透明渐变 + 棱线 + 顶边高光。
        // 投影改由渐变层次表达（厚投影会显"塑料"，破坏玻璃感）。
        switchCard.setRadius(dpf(16));
        switchCard.setPreventCornerOverlap(false);
        switchCard.setUseCompatPadding(false);
        switchColumn = new LinearLayout(this);
        switchColumn.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        switchColumn.setPadding(pad, pad, pad, pad);
        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.addView(makeTitle(this, "分享面板保存按钮", false, 15),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        masterSwitch = new Switch(this);
        // v1.57-UI：把系统默认紫色开关染成主色，与整体配色统一
        // v6.1：未选中轨道的 #2a3441 改走 Palette.TRACK（ColorOS #333333）——
        //       原来那个蓝灰是青绿配色时代的遗留，换成品牌蓝后不搭。
        try {
            android.content.res.ColorStateList on =
                    android.content.res.ColorStateList.valueOf(Palette.ACCENT);
            android.content.res.ColorStateList off =
                    android.content.res.ColorStateList.valueOf(Palette.TRACK);
            masterSwitch.setThumbTintList(on);
            masterSwitch.setTrackTintList(
                    new android.content.res.ColorStateList(
                            new int[][]{ {android.R.attr.state_checked}, {}},
                            new int[]{ GlassKit.withAlpha(Palette.ACCENT, 0.45f),
                                       Palette.TRACK }));
        } catch (Throwable ignored) { }
        masterSwitch.setChecked(isMasterEnabled());
        masterSwitch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                setMasterEnabled(masterSwitch.isChecked());
            }
        });
        switchRow.addView(masterSwitch);
        switchColumn.addView(switchRow);
        switchDivider = new View(this); switchDivider.setBackground(dividerBackground());
        switchColumn.addView(switchDivider, dividerLp());
        qualityText = makeBody(this, "", 13, Palette.ACCENT, null, false);
        qualityText.setClickable(true);
        qualityText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // ★ v6.5：画质与宿主设置面板统一为四档循环（自动/高清/中等/省流）。
                // 旧代码在两档之间切，且写的是 Config 的 "quality" 键 —— 宿主读不到。
                com.aplm123.dl.hooks.Settings.cycleQuality(MainActivity.this);
                // 同上：跨进程必须靠推送，宿主才看得见新档位。
                com.aplm123.dl.store.ConfigBus.pushToHost(MainActivity.this);
                refreshQuality();
            }
        });
        switchColumn.addView(qualityText);

        // ★ v6.6：下载子目录。
        // 此前 Config.KEY_SUBDIR 是**死配置** —— 键存在、诊断里也显示、reset 还会清，
        // 但 Media.save() 的 RELATIVE_PATH 一直硬编码 "dir/aplm-dl"，改了等于没改
        //（与 v6.5 的 panel_row 完全同型）。现在 Media.dirOf() 会读它。
        final TextView subdirText = makeBody(this, "", 13, Palette.TEXT_SUB, null, false);
        subdirText.setPadding(0, dp(8), 0, 0);
        {
            String sub = Config.subdir(this);
            subdirText.setText("下载子目录：" + (sub.isEmpty() ? "（根目录）" : sub));
        }
        subdirText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InputDialog.show(MainActivity.this, "下载子目录",
                        "留空 = 直接放 aplm-dl 根下。路径分隔符和点号会被自动去掉。",
                        "例如 收藏 或 2026-12",
                        Config.subdir(MainActivity.this), 32,
                        new InputDialog.OnDone() {
                            @Override public void done(String text) {
                                Config.setSubdir(MainActivity.this, text);
                                // 宿主进程那份也要更新，否则下载仍往根目录写
                                com.aplm123.dl.store.ConfigBus.pushToHost(MainActivity.this);
                                String sub = Config.subdir(MainActivity.this);
                                subdirText.setText("下载子目录："
                                        + (sub.isEmpty() ? "（根目录）" : sub));
                            }
                        });
            }
        });
        switchColumn.addView(subdirText);
        progressBar = new ProgressParticleView(this);
        switchColumn.addView(progressBar,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));
        switchCard.addView(switchColumn);
        rootColumn.addView(switchCard, cardLp());

        // ★ v6.6：「更多设置」折叠区。
        // 30 个开关（净化 17 + 页面净化 5 + 伪装 5 + 界面 3）此前只有 Settings 里的
        // 定义和引擎里的读取，没有任何界面入口 —— 用户一个都打不开。
        // 默认收起，分组头显示「已开 N/M」，不展开也不会把首页撑长。
        more = new ToggleSections(this);
        rootColumn.addView(more.root(), cardLp());

        // ★ v6.3：此处原为「功能列表卡」—— 把 FeatureRegistry 的 13 个功能
        // （视频下载/作品信息/图集下载/插眼列表…）在独立 App 里又铺了一遍。
        //
        // 用户明确要求：**这些功能只属于宿主内的浮层，独立 App 不得重复呈现**。
        // 独立 App 的定位是「设置 + 只读状态」：
        //   状态卡（上）→ 宿主是否接入 / 已装版本 / 插眼条数   ← 只读
        //   开关卡（中）→ 主开关 + 画质等                     ← 可操作
        //   版本/页脚（下）→ 版本号与说明
        // 功能入口一律留在宿主里（长按菜单 / 分享面板 / 侧边栏）。
        //
        // 注意：listColumn / listCard / listHolder / listDivider 这几个字段
        // 保留声明（字段数与参考实现 40 对齐，且 cards()/flatten() 等
        // 快照方法仍引用它们），但不再往屏幕上挂任何东西。
        listDivider = new View(this); listDivider.setBackground(dividerBackground());
        listDivider.setVisibility(View.GONE);
        rootColumn.addView(listDivider, dividerLp());
        versionText = makeBody(this, "", 12, Palette.TEXT_SUB, null, false);
        rootColumn.addView(versionText);
        footerDivider = new View(this); footerDivider.setBackground(dividerBackground());
        rootColumn.addView(footerDivider, dividerLp());
        footerText = makeBody(this, "", 12, Palette.TEXT_DIM, null, false);
        rootColumn.addView(footerText);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(rootColumn, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        // v1.57-UI：玻璃拟态的底座 —— 先铺光晕，再叠内容。
        //
        // 为什么不直接给 rootColumn 加背景：ScrollView 只画一个孩子，
        // 且滚动时背景不跟着走。光晕必须在**滚动层之下**固定不动，
        // 卡片滑过时才像"浮在光上"。所以用 FrameLayout 分两层。
        FrameLayout stage = new FrameLayout(this);
        stage.addView(new PageGlowView(this), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        stage.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return stage;
    }

    /**
     * 分割线 LayoutParams。每次新建——
     * 原先一个 divLp 实例被 5 条分割线共用，而它们分属三个不同的 LinearLayout。
     * LayoutParams 是 per-child 状态，addView 后五个 child 的 mLayoutParams 指向同一对象，
     * 任何一处对 margin 的后续修改都会串到其余四条。目前代码路径上未观测到具体失效，
     * 但这是造成间距不一致的潜在陷阱，顺手拆开。
     */
    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(10);
        return lp;
    }

    /** 卡片 LayoutParams。同样不共用实例，理由同 dividerLp()。 */
    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }
}
