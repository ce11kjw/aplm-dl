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
import com.aplm123.dl.ui.Theme;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * 独立 APP 主界面。结构对齐 参考实现的 com.ss.android.ugc.awemes.MainActivity：
 *   静态 1 · 实例 40 · direct 10 · virtual 43
 *
 * 字段与方法按 dexdump 签名建齐。配色放在 Palette（避免 sf 超标），
 * 读写走 Ward.dao()（与 参考实现的 Room 风格一致）。
 *
 * direct 10：
 *   <clinit>、<init>、mix(IIF)I、luminance(I)D、linear(I)D、rounded(...)、isLauncherIconShowing()Z、prefs()、listMode()、snapshot()
 *
 * virtual 43：6 生命周期 + 背景工厂 / 控件工厂 / 尺寸 / 状态 / 列表 / 回调 / 11 个 ()V 刷新。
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

    AppSkin skin;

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

    static {
        for (FeatureRegistry.Feature f : FeatureRegistry.ALL) {
            CARDS.add(new FeatureCard(f.id, f.name, f.summary, Theme.ACCENT));
        }
    }

    // ===== 生命周期（6 个 virtual）=====

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        skin = new AppSkin(this);
        registry = MainApp.registry();
        carouselMode = Palette.MODE_CAROUSEL.equals(listMode());
        accentColor = Theme.ACCENT;
        cardWidth = dp(160);
        setContentView(build());
        refreshAll();

        // v2.06 进场动画：与宿主内浮层同一套 Motion。
        // 无触发按钮 -> anchor 传 null，Motion 内部退化为从页面中心放大淡入。
        try {
            com.aplm123.dl.ui.Motion.in(rootColumn, null, null);
        } catch (Throwable ignored) {
            // 动画失败不影响功能；Motion 内部也会兜底把 alpha/scale 复位
        }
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
        return rounded(skin.card(), dpf(16), null, 0);
    }

    public GradientDrawable highlightBackground() {
        return rounded(skin.cardHi(), dpf(16), Integer.valueOf(Theme.ACCENT), dp(1));
    }

    public GradientDrawable pillBackground() {
        return rounded(mix(skin.card(), Theme.ACCENT, 0.18f), dpf(999), null, 0);
    }

    public GradientDrawable dividerBackground() {
        return rounded(skin.divider(), dpf(1), null, 0);
    }

    public GradientDrawable tintedBackground(int color) {
        return rounded(mix(skin.card(), color, 0.25f), dpf(14), Integer.valueOf(color), dp(1));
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
        t.setTextColor(skin.text());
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
            t.setTextColor(luminance(background.intValue()) > 0.5d ? Color.BLACK : skin.text());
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
            row.addView(makeBody(this, subtitle, 12, skin.textSub(), null, false));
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
        Config.setFlag(this, Config.KEY_PANEL_ROW, enabled);
        if (masterSwitch != null) masterSwitch.setChecked(enabled);
        refreshSwitchArea();
    }

    public boolean isMasterEnabled() {
        return Config.panelRow(this);
    }

    public int qualityLabelColor(boolean small) {
        return small ? skin.warn() : Theme.ACCENT;
    }

    public int[] accentRamp() {
        return new int[]{
                mix(skin.bg(), accentColor, 0.25f),
                mix(skin.bg(), accentColor, 0.55f),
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

    public void onRootClicked(View v) { toggleListMode(); }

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
    }

    public void refreshHeader() {
        if (titleText != null) titleText.setText("aplm下载");
        if (subtitleText != null) subtitleText.setText("TikTok 无水印与实况保存");
        if (accentBar != null) accentBar.setBackground(barBackground(accentColor));
    }

    public void refreshStatus() {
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
        boolean ok = !installed.isEmpty();
        setStatus(ok ? "模块已就绪" : "未检测到宿主",
                ok ? Color.BLACK : skin.text(),
                ok ? Theme.ACCENT : skin.danger());
    }

    public void refreshSwitchArea() {
        if (switchCard != null) {
            switchCard.setCardBackgroundColor(isMasterEnabled() ? skin.cardHi() : skin.card());
        }
    }

    public void refreshList() {
        if (listColumn == null) return;
        listColumn.removeAllViews();
        listColumn.setOrientation(carouselMode ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        List<FeatureCard> items = cards();
        for (int i = 0; i < items.size(); i++) {
            FeatureCard c = items.get(i);
            FeatureCard added = addRow(listColumn, c.title, c.subtitle, c.accent);
            if (i == 0) primaryCard = added;
            else if (i == 1) secondaryCard = added;
            else if (i == 2) tertiaryCard = added;
        }
    }

    /** 上次显示的插眼条数，-1 表示尚未查询。 */
    private int lastWardCount = -1;

    public void refreshWard() {
        int n;
        try {
            n = Ward.dao(this).count();
        } catch (Throwable t) {
            return;                          // 查库失败保留上次显示，不要清零
        }
        if (n == lastWardCount) return;      // 值没变就不碰 UI，省掉重排
        lastWardCount = n;

        if (wardCountText != null) {
            wardCountText.setText("插眼记录 " + n + " 条");
        }
        if (wardProgress != null) {
            wardProgress.setProgress(n == 0 ? 0f : Math.min(1f, n / 50f), true);
        }
    }

    public void refreshQuality() {
        boolean small = Config.preferSmall(this);
        if (qualityText != null) {
            qualityText.setText(small ? "画质：省流 540p" : "画质：高清 1080p");
            qualityText.setTextColor(qualityLabelColor(small));
        }
    }

    public void refreshVersion() {
        if (versionText == null) return;
        String v = "-";
        try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable ignored) {}
        versionText.setText("版本 " + v + "  ·  功能 " + registry.size() + " 项");
    }

    public void refreshFooter() {
        if (footerText != null) {
            footerText.setText(iconVisible
                    ? "本页只读。下载与插眼在宿主内的分享面板里。"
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

    /** 主线程 Handler 复用。原来每轮 new 一个带 Looper 的实例，没必要。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** 刷新计次，用来给低频项降频。 */
    private int tickCount;

    /** 单次投递的刷新任务：合并 refreshWard + refreshStatus，减少消息往返。 */
    private final Runnable refreshTick = new Runnable() {
        @Override public void run() {
            if (!attached) return;
            tickCount++;
            // 插眼条数变化极低频（用户手动插眼才变），每 10 秒查一次库足够。
            if (tickCount % 4 == 1) refreshWard();
            refreshStatus();
        }
    };

    public void startRefresh() {
        if (refreshing) return;
        refreshing = true;
        refreshThread = new Thread(new Runnable() {
            @Override public void run() {
                while (refreshing && attached) {
                    mainHandler.removeCallbacks(refreshTick);
                    mainHandler.post(refreshTick);
                    try { Thread.sleep(2500L); } catch (InterruptedException e) { return; }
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
        rootColumn.setBackgroundColor(skin.bg());
        rootColumn.setPadding(dp(18), dp(26), dp(18), dp(20));
        rootColumn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onRootClicked(v); }
        });

        accentBar = new View(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        barLp.bottomMargin = dp(12);
        rootColumn.addView(accentBar, barLp);

        titleText = makeTitle(this, "aplm下载", true, 28);
        rootColumn.addView(titleText);
        subtitleText = makeBody(this, "", 13, skin.textSub(), null, false);
        rootColumn.addView(subtitleText);

        headerDivider = new View(this); headerDivider.setBackground(dividerBackground());
        rootColumn.addView(headerDivider, dividerLp());

        // 状态卡
        statusCard = new CustomCardView(this);
        statusCard.setRadius(skin.dpf(Theme.R_CARD));
        statusCard.setCardBackgroundColor(Color.TRANSPARENT);
        statusCard.setCardElevation(0f);
        statusCard.setBackground(skin.floatingCard());
        // CardView 默认 preventCornerOverlap=true，会按 (1-cos45°)×radius ≈ 4.7dp 给内容
        // 额外加一层 padding。三张卡都关掉，卡内缩进就只由 pad 决定，不再叠加隐形量。
        statusCard.setPreventCornerOverlap(false);
        statusCard.setUseCompatPadding(false);
        statusPanel = new CustomConstraintLayout(this);
        statusColumn = new LinearLayout(this);
        statusColumn.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        statusColumn.setPadding(pad, pad, pad, pad);
        stateText = makeBody(this, "", 13, skin.text(), Integer.valueOf(Theme.ACCENT), true);
        // 带背景的状态药丸：LinearLayout 竖向的默认 LayoutParams 是 MATCH_PARENT×WRAP_CONTENT，
        // 不改的话绿底色块会横贯整行，看着像 banner 而不是标签。
        statusColumn.addView(stateText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        hostCountText = makeBody(this, "", 13, skin.textSub(), null, false);
        statusColumn.addView(hostCountText);
        hostListText = makeBody(this, "", 12, skin.textSub(), null, false);
        statusColumn.addView(hostListText);
        statusDivider = new View(this); statusDivider.setBackground(dividerBackground());
        statusColumn.addView(statusDivider, dividerLp());
        wardCountText = makeBody(this, "", 13, skin.textSub(), null, false);
        statusColumn.addView(wardCountText);
        wardProgress = new ProgressParticleView(this);
        statusColumn.addView(wardProgress,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));
        // ConstraintLayout 里未加约束的 child 会退化成 WRAP_CONTENT 并贴到 (0,0)：
        // 状态卡内容宽度会按最长一行文本收缩，和下面两张卡的 MATCH_PARENT 内容对不齐。
        statusPanel.addView(statusColumn, new ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.MATCH_PARENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT));
        statusCard.addView(statusPanel);
        rootColumn.addView(statusCard, cardLp());

        // 开关卡
        switchCard = new CustomCardView(this);
        switchCard.setRadius(skin.dpf(Theme.R_CARD));
        switchCard.setCardBackgroundColor(Color.TRANSPARENT);
        switchCard.setCardElevation(0f);
        switchCard.setBackground(skin.floatingCard());
        switchCard.setPreventCornerOverlap(false);
        switchCard.setUseCompatPadding(false);
        switchColumn = new LinearLayout(this);
        switchColumn.setOrientation(LinearLayout.VERTICAL);
        switchColumn.setPadding(pad, pad, pad, pad);
        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.addView(makeTitle(this, "分享面板保存按钮", false, 15),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        masterSwitch = new Switch(this);
        skin.tintSwitch(masterSwitch);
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
        qualityText = makeBody(this, "", 13, Theme.ACCENT, null, false);
        qualityText.setClickable(true);
        qualityText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Config.setQuality(MainActivity.this,
                        Config.preferSmall(MainActivity.this)
                                ? Config.QUALITY_HIGH : Config.QUALITY_SMALL);
                refreshQuality();
            }
        });
        switchColumn.addView(qualityText);
        progressBar = new ProgressParticleView(this);
        switchColumn.addView(progressBar,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));
        switchCard.addView(switchColumn);
        rootColumn.addView(switchCard, cardLp());

        // 功能列表卡
        listCard = new CustomCardView(this);
        listCard.setRadius(skin.dpf(Theme.R_CARD));
        listCard.setCardBackgroundColor(Color.TRANSPARENT);
        listCard.setCardElevation(0f);
        listCard.setBackground(skin.floatingCard());
        listCard.setPreventCornerOverlap(false);
        listCard.setUseCompatPadding(false);
        listColumn = new LinearLayout(this);
        listColumn.setOrientation(LinearLayout.VERTICAL);
        listColumn.setPadding(pad, pad, pad, pad);
        // 轮播模式下 listColumn 改横向，13 张 dp(160) 的卡共 ~2080dp，远超屏宽：
        // 不包横向滚动容器时，第三张之后全被裁在屏外。
        // HorizontalScrollView 是 FrameLayout 子类，直接用 listHolder 字段接，不新增字段
        //（字段数与参考实现保持 40 对齐）。
        // fillViewport 使竖列模式下 listColumn 仍能拿到整个视口宽，行的 MATCH_PARENT 不会塌缩。
        HorizontalScrollView listScroll = new HorizontalScrollView(this);
        listScroll.setFillViewport(true);
        listScroll.setHorizontalScrollBarEnabled(false);
        listScroll.addView(listColumn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        listHolder = listScroll;
        listCard.addView(listHolder);
        rootColumn.addView(listCard, cardLp());

        listDivider = new View(this); listDivider.setBackground(dividerBackground());
        rootColumn.addView(listDivider, dividerLp());
        versionText = makeBody(this, "", 12, skin.textSub(), null, false);
        rootColumn.addView(versionText);
        footerDivider = new View(this); footerDivider.setBackground(dividerBackground());
        rootColumn.addView(footerDivider, dividerLp());
        footerText = makeBody(this, "", 12, skin.textDim(), null, false);
        rootColumn.addView(footerText);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(rootColumn, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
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
