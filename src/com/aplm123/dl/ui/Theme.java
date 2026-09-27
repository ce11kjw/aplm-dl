package com.aplm123.dl.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;

/**
 * 设计令牌 —— 宿主内的浮层与独立 APP 共用一套。
 *
 * 为什么不引库：构建链是 aapt2 + javac + d8，没有 Gradle/Compose，
 * Material 组件库与各家 Compose 设计系统都用不上。所以把 M3 / LibChecker /
 * Asgard 那些库的**规格**抄成常量，组件全部自绘。
 *
 * 层次用 1px hairline + 极轻 tint 表达，不用阴影（宿主浮层阴影不可靠）。
 *
 * ════════════════════════════════════════════════════════════════════
 * ★ v6.1：全面对齐 ColorOS 17 设计体系（coui_ Design System）
 * ════════════════════════════════════════════════════════════════════
 *
 * 真值来源（非近似）：OnePlus 13 / ColorOS 17 固件 `op13_c17_qcom`，
 * system_ext.img → /priv-app/SystemUI/SystemUI.apk → jadx 解出
 * res/values/{colors,dimens,integers}.xml，筛出 `coui_` 命名体系
 * （784 个 dimens + 605 个 colors）。
 *
 * 命名对照：
 *   COUI_*   ← ColorOS 官方设计 token（coui_ 前缀）
 *   R_*      ← 圆角（对齐 coui_ 的 radius 体系）
 *   T_*      ← 字号
 *   ROW_*    ← 行高
 *
 * ★ 为什么强调色仍是 TikTok 红而不是 ColorOS 蓝：
 *   ColorOS 17 的语义色是 **Material You 动态取色**（materialColorPrimary
 *   指向 @android:color/system_primary_light），没有固定主色 —— 用户壁纸
 *   决定主色。我们的浮层是**压在 TikTok 视频画面上**的，主色必须与宿主
 *   同源，否则会像"另一个 App 盖在上面"。所以：
 *     · 结构/圆角/阴影/动效 ← 抄 ColorOS 17（本文所有 COUI_* 常量）
 *     · 强调色             ← 保持 TikTok 红（与宿主视觉同源）
 *   ColorOS 的品牌蓝 #0080ff 保留为 COUI_BLUE，供独立 App 页使用。
 */
public final class Theme {

    /** 强调色：TikTok 红。深浅两套同值，保证与宿主视觉同源。 */
    public static final int ACCENT   = 0xfffe2c55;

    // ───────────── ColorOS 17 品牌色（coui_color_*）─────────────
    /** ColorOS 品牌蓝（浅色）。独立 App 页可选用。 */
    public static final int COUI_BLUE         = 0xff0080ff;
    /** ColorOS 品牌蓝（深色）。 */
    public static final int COUI_BLUE_DARK    = 0xff1a8cff;
    public static final int COUI_AZURE        = 0xff00a1ff;
    public static final int COUI_BLUE_ASSIST  = 0xff5c93e5;
    public static final int COUI_GREEN        = 0xff00bd13;
    public static final int COUI_ORANGE       = 0xffff7700;
    public static final int COUI_PURPLE       = 0xffa723ff;
    public static final int COUI_RED          = 0xffeb3b2f;
    public static final int COUI_YELLOW       = 0xffffb200;
    /** 焦散色（"凝光"视效的高光色，coui_caustic_color_1）。 */
    public static final int COUI_CAUSTIC      = 0x2effffff;

    public static final int SUCCESS  = 0xff16a34a;
    public static final int WARNING  = 0xffd97706;
    public static final int DANGER   = 0xffe11d48;

    // ───────────── ColorOS 17 色阶（coui_color_background* / _top / _bar）─────────────
    //
    // 全部为固件实测真值。改这里即全局换肤 —— 各 Sheet 不再各自硬编码。

    /** 页底（浅色）。ColorOS: coui_color_background_with_card = #f0f1f2 */
    public static final int COUI_BG_LIGHT      = 0xfff0f1f2;
    /** 页底（深色）。ColorOS: coui_color_background_dark = #000000 */
    public static final int COUI_BG_DARK       = 0xff000000;

    /** 卡片面（浅色）。ColorOS: coui_color_background = #ffffff */
    public static final int COUI_SURFACE_LIGHT = 0xffffffff;
    /** 卡片面（深色）。ColorOS: coui_color_background_elevated_dark = #1e1e1e */
    public static final int COUI_SURFACE_DARK  = 0xff1e1e1e;

    /** 次级面（浅色）。 */
    public static final int COUI_SURFACE_ALT_LIGHT = 0xfff0f1f2;
    /** 次级面（深色）。ColorOS: coui_color_background_top_dark = #333333 */
    public static final int COUI_SURFACE_ALT_DARK  = 0xff333333;

    /** 分割线（浅色）：极淡，ColorOS 的分割线几乎看不见。 */
    public static final int COUI_HAIR_LIGHT    = 0x0f000000;
    /** 分割线（深色）。 */
    public static final int COUI_HAIR_DARK     = 0x14ffffff;

    /** 主文字（浅色）。 */
    public static final int COUI_TEXT_LIGHT    = 0xff0a0a0c;
    /** 主文字（深色）。 */
    public static final int COUI_TEXT_DARK     = 0xfff5f6f7;
    /** 次文字（浅色）。 */
    public static final int COUI_TEXT2_LIGHT   = 0xff6b6e76;
    /** 次文字（深色）。 */
    public static final int COUI_TEXT2_DARK    = 0xffa0a3ab;
    /** 三级文字（浅色）。 */
    public static final int COUI_TEXT3_LIGHT   = 0xff9da0a8;
    /** 三级文字（深色）。 */
    public static final int COUI_TEXT3_DARK    = 0xff6e7178;

    /**
     * 底部抽屉的拖拽把手色（Sheet 顶部那根短横条）。
     *
     * v6.1：抽出成 token。此前 WardListSheet / WardStatsSheet / WardTagSheet
     * **三个文件各自硬编码了完全相同的** {@code dark ? 0x33ffffff : 0x22000000}，
     * 是典型的复制粘贴遗迹 —— 改色时要改三处，必然漏。
     */
    public static final int COUI_HANDLE_LIGHT  = 0x22000000;
    public static final int COUI_HANDLE_DARK   = 0x33ffffff;

    public final boolean dark;
    public final int bg, surface, surfaceAlt, hair, text, text2, text3, chip;

    private Theme(boolean dark) {
        this.dark = dark;
        // ★ v6.1：色阶对齐 ColorOS 17（coui_color_*）。
        //
        // ColorOS 的分层逻辑（实测）：**不靠阴影分层，靠色阶差**。
        //   页底 bg          —— 浅色 #f0f1f2 / 深色 #000000
        //   卡片 surface     —— 浅色 #ffffff / 深色 #1e1e1e
        //   次级 surfaceAlt  —— 浅色 #f0f1f2 / 深色 #333333
        // 即"白卡压在浅灰底上"（浅色）与"深灰卡压在纯黑底上"（深色）。
        //
        // ⚠️ 与 v1.59h 旧设计的差异（有意为之，已权衡）：
        //   旧版深色底用的是带蓝的 #14151a —— 目的是"嵌进视频画面不像挖洞"。
        //   ColorOS 17 的深色底是纯黑 #000000。纯黑压在视频上确实更"像洞"，
        //   但这是 ColorOS 的官方选择，且卡片用 #1e1e1e 拉开层次后观感成立。
        //   若真机上觉得"挖洞"过于明显，把 COUI_BG_DARK 常量改成 0xff14151a
        //   即可一键回退，不影响其它 token。
        this.bg         = dark ? COUI_BG_DARK      : COUI_BG_LIGHT;
        this.surface    = dark ? COUI_SURFACE_DARK : COUI_SURFACE_LIGHT;
        this.surfaceAlt = dark ? COUI_SURFACE_ALT_DARK : COUI_SURFACE_ALT_LIGHT;
        this.hair       = dark ? COUI_HAIR_DARK    : COUI_HAIR_LIGHT;
        this.text       = dark ? COUI_TEXT_DARK    : COUI_TEXT_LIGHT;
        this.text2      = dark ? COUI_TEXT2_DARK   : COUI_TEXT2_LIGHT;
        this.text3      = dark ? COUI_TEXT3_DARK   : COUI_TEXT3_LIGHT;
        this.chip       = dark ? 0x14ffffff : 0x0a000000;
    }

    /**
     * 按指定的深浅构造主题，不读 Configuration。
     *
     * 用于「宿主观感优先」的场景：宿主 DecorView 的实际底色可能与
     * Configuration 的夜间标志不一致（用户给宿主单独设了主题），
     * 此时各弹层应跟随宿主，而不是跟随系统。
     */
    public static Theme forDark(boolean dark) {
        return new Theme(dark);
    }

    public static Theme of(View v) { return of(v == null ? null : v.getContext()); }

    public static Theme of(Context c) {
        boolean dark = true;
        try {
            int m = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            dark = m != Configuration.UI_MODE_NIGHT_NO;
        } catch (Throwable ignored) { }
        return new Theme(dark);
    }

    // ---- 圆角（★ v6.1 全面对齐 ColorOS 17 的 coui_ radius 体系）----
    //
    // ColorOS 的圆角是**成体系**的，不是随手一个值：
    //   Sheet / 按钮 / 菜单 / 媒体面板 → 28dp（标志性大圆角）
    //   Toast 双行 / 生物识别对话框    → 32dp
    //   子面板 / Toast 多行            → 24dp
    //   QS 磁贴 / 进度胶囊             → 20dp
    //   通知卡                         → 16dp
    //
    // 本模块的浮层扮演的是「Sheet / 菜单 / 面板」角色 → 统一 28dp。
    public static final float R_CARD  = 20f;   // 内部卡片（ColorOS 通知卡同档）
    public static final float R_SHEET = 28f;   // ★ Sheet / 面板 / 菜单（coui 标志值）
    public static final float R_ROW   = 14f;   // 列表行
    public static final float R_PILL  = 999f;

    /** ColorOS: coui_alert_dialog_button_height = 44dp / bottom_sheet 也用它。 */
    public static final float R_BUTTON = 28f;
    /** ColorOS: oplus_toast_double_line_radius = 32dp。 */
    public static final float R_TOAST  = 32f;
    /** ColorOS: oplus_sub_auth_panel_corner_radius = 24dp。 */
    public static final float R_SUB    = 24f;
    /** ColorOS: qs_tile_corner_radius_default = 20dp。 */
    public static final float R_TILE   = 20f;
    /** ColorOS: notification_corner_radius = 16dp。 */
    public static final float R_NOTIF  = 16f;

    public static final float G_4 = 4f, G_8 = 8f, G_12 = 12f, G_16 = 16f, G_20 = 20f, G_24 = 24f;
    public static final float T_DISPLAY = 24f, T_TITLE = 20f, T_HEAD = 17f,
                              T_BODY = 15f, T_CAP = 13f, T_MICRO = 12f;

    // ---- 行高（v6.1 起真正启用，此前定义了 0 处引用）----
    /** 普通列表行。 */
    public static final float ROW_H = 56f;
    /** 带开关的列表行。 */
    public static final float ROW_H_SWITCH = 60f;
    /** ColorOS: coui_action_menu_item_min_height = 40dp。 */
    public static final float ROW_H_MENU = 40f;
    /** ColorOS: coui_alert_dialog_button_height = 44dp。 */
    public static final float H_BUTTON = 44f;
    public static final float ICON = 22f;

    /**
     * 触控热区扩展。ColorOS: coui_additional_pressable_area = 32dp。
     *
     * Apple HIG 也强调这一点（"Add ~10px of hysteresis/hit padding"）——
     * 视觉尺寸不变，但可点区域向外扩，小图标的误触率显著下降。
     */
    public static final float HIT_PAD = 32f;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    // ════════════════════════════════════════════════════════════════════
    // 动效令牌（★ v6.1 —— ColorOS 17 的「双轨弹簧」体系）
    // ════════════════════════════════════════════════════════════════════
    //
    // 真值来自固件 m3_sys_motion_standard_spring_*：
    //
    //   ┌ 空间位移 spatial —— damping 0.9（允许轻微过冲，有物理感）
    //   │   default  stiffness  700
    //   │   fast     stiffness 1400
    //   └   slow     stiffness  300
    //
    //   ┌ 视觉效果 effects —— damping 1.0（严格临界阻尼，零过冲）
    //   │   default  stiffness 1600
    //   │   fast     stiffness 3800
    //   └   slow     stiffness  800
    //
    // ★ 这套规则比 Apple 的「有动量才回弹」更精细：
    //     Apple  : 有动量 → 回弹；无动量 → 不回弹
    //     ColorOS: **移动**（spatial）→ 回弹；**缩放/淡出**（effects）→ 不回弹
    //   即回弹与否取决于「动的是位置还是形变」，与触发方式无关。
    //   我们的浮层是「点一下按钮弹出来」——位置在动（可回弹），
    //   同时在缩放（不回弹），所以两档都用得到。

    /** 位移弹簧阻尼比（过冲系数）。 */
    public static final float SPRING_SPATIAL_DAMPING = 0.9f;
    /** 视觉弹簧阻尼比（临界阻尼）。 */
    public static final float SPRING_EFFECTS_DAMPING = 1.0f;

    /** 位移刚度：默认。 */
    public static final float SPRING_SPATIAL_STIFFNESS       = 700f;
    /** 位移刚度：快（小浮层用）。 */
    public static final float SPRING_SPATIAL_STIFFNESS_FAST  = 1400f;
    /** 位移刚度：慢（大面板用）。 */
    public static final float SPRING_SPATIAL_STIFFNESS_SLOW  = 300f;

    /** 视觉刚度：默认。 */
    public static final float SPRING_EFFECTS_STIFFNESS       = 1600f;
    /** 视觉刚度：快。 */
    public static final float SPRING_EFFECTS_STIFFNESS_FAST  = 3800f;
    /** 视觉刚度：慢。 */
    public static final float SPRING_EFFECTS_STIFFNESS_SLOW  = 800f;

    /**
     * 缓动曲线控制点（cubic-bezier），ColorOS 实测值。
     *
     * M3 官方名 → ColorOS 用法：
     *   standard            (0.2, 0, 0, 1)      默认（进出场通用）
     *   standard accelerate (0.3, 0, 1, 1)      出场（加速离开）
     *   standard decelerate (0, 0, 0, 1)        进场（减速就位）
     *   emphasized accel    (0.3, 0, 0.8, 0.2)  强调加速
     *   emphasized decel    (0.1, 0.7, 0.1, 1)  强调减速
     *
     * 存成 {@code float[4]} = {x1, y1, x2, y2}，供 PathInterpolator 直接消费。
     */
    public static final float[] EASE_STANDARD            = {0.2f, 0f,    0f,   1f};
    public static final float[] EASE_STANDARD_ACCEL      = {0.3f, 0f,    1f,   1f};
    public static final float[] EASE_STANDARD_DECEL      = {0f,   0f,    0f,   1f};
    public static final float[] EASE_EMPHASIZED_ACCEL    = {0.3f, 0f,    0.8f, 0.2f};
    public static final float[] EASE_EMPHASIZED_DECEL    = {0.1f, 0.7f,  0.1f, 1f};

    // ---- 时长（ColorOS 实测）----
    /** ColorOS: coui_animation_time_move_fast = 240ms。 */
    public static final long MS_MOVE_FAST = 240L;
    /** ColorOS: bottom_sheet_slide_duration = 150ms —— 用于短距离、高频交互。 */
    public static final long MS_SLIDE     = 150L;

    /**
     * 卡片底：surface + 1px hairline 描边。
     *
     * v2.00 起外面再包一层 CardBg（v2.01: 表面渐变 + 棱线/内描/底收口），五张悬浮卡统一生效。
     * 内部卡片（SettingsSheet 的分组卡、DownloadPanel 的文件框等）仍用
     * 不带装饰的裸 GradientDrawable —— 套两层阴影会显脏。
     */
    public static GradientDrawable card(Theme t, Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(t.surface);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 0.6f)), t.hair);
        return g;
    }

    /**
     * v2.00/v2.01 悬浮卡底：在裸卡底上叠表面渐变与玻璃棱线。
     *
     * 为什么是装饰器而不是把 Theme.card() 改掉：后者被五处调用，改签名
     * 会散弹式波及；而且内部次级卡片不该有投影。这里让"是不是悬浮卡"
     * 由调用方显式决定。
     */
    public static CardBg floatingCard(Theme t, Context c, int color, float radiusDp) {
        return new CardBg(c, color, radiusDp);
    }

    /** floatingCard 的重载：取当前主题的 surface 作底。 */
    public CardBg floatingCard(Context c, float radiusDp) {
        return floatingCard(this, c, surface, radiusDp);
    }

    /**
     * ★ v1.59h：面板内容根的统一卡底 —— 一处调用即得到 SettingsSheet 那种质感。
     *
     * 为什么加这个：此前只有 SettingsSheet 用 floatingCard，
     * 其余五个面板（VideoInfo / Quality / WardList / PhotoPick / Download）
     * 用的是裸 `Theme.card()`（只有 surface 色 + 细描边），
     * 于是同一套浮层里观感分两档 —— 用户说的"卡片样式还有底色美化一遍"
     * 就是这个不一致。
     *
     * 现在统一走这里：实色面（bg，已改为非纯黑/纯白）+ 顶边品牌色强调条 + 1px 描边。
     * 注意底用 **bg** 而非 surface：bg 是"整块浮层的底色"，
     * surface 是"浮层内部次级卡片"的色，层次才拉得开。
     */
    public Theme applyPanelBg(View root, Context c) {
        if (root != null) root.setBackground(floatingCard(this, c, bg, R_CARD));
        return this;
    }

    /** 圆形图标底（浅灰/深灰，与原生面板同色感）。 */
    public static GradientDrawable disc(Theme t, Context c, int color, float alpha) {
        int a = Math.round(255 * alpha) << 24;
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00ffffff) | a);
        g.setCornerRadius(dp(c, R_PILL));
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    // ---- v1.86 语义别名：给各 Sheet 统一入口，避免同一色值散落多处 ----

    /** 卡片底（与 surface 同，语义更明确）。 */
    public int cardColor() { return surface; }
    /** 次级卡片底。 */
    public int cardAltColor() { return surfaceAlt; }
    /** 卡片上的主文字。 */
    public int onCard() { return text; }
    /** 卡片上的次级文字。 */
    public int onCardSecond() { return text2; }
    /** 卡片上的弱化文字。 */
    public int onCardThird() { return text3; }
    /** 分隔线。 */
    public int hairColor() { return hair; }

    /**
     * 弹层背景：底部抽屉样式，上方两角圆角、下方直角。
     *
     * 各 Sheet 原先各自 new GradientDrawable 手写圆角，半径与颜色不一致；
     * 统一到这里后改一处即全局生效。
     */
    public GradientDrawable sheetBackground(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        float r = dp(c, R_SHEET);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    /**
     * 卡片背景（全圆角 + hairline 描边）。
     * 与静态 card() 等价，但作为实例方法调用更顺手。
     */
    public GradientDrawable cardBackground(Context c) {
        return card(this, c, R_CARD);
    }

    /** 强调色文字用的画笔色（保持与 ACCENT 同源）。 */
    public int accentColor() { return ACCENT; }

    // ════════════════════════════════════════════════════════════════════
    // 「凝光视效」—— ColorOS 17 的液态玻璃材质（v6.1 新增）
    // ════════════════════════════════════════════════════════════════════
    //
    // ★ 这是本次反编译最有价值的发现之一：ColorOS 17 的浮层**真的用实时模糊**，
    //   而且固件给了具体数值（此前我判断"宿主浮层不敢用模糊"，是错的）：
    //
    //     coui_bottomdialog_blur_radius = 400   底部对话框
    //     coui_dialog_blur_radius       = 200   普通对话框
    //     coui_backgroundDimAmount      = 0.2   背景压暗量
    //     coui_caustic_color_1          = #2effffff  焦散高光
    //
    // ⚠️ Android 侧的可用 API 与 ColorOS 原生不是一个东西：
    //   · ColorOS 用的是系统级 RenderEffect（模糊半径 400 是像素量级）
    //   · 我们在宿主进程里只能用 `View.setRenderEffect(RenderEffect.createBlurEffect)`
    //     —— **API 31+ 才有**，且宿主浮层里性能/兼容性未知。
    //   所以这几个常量**先只作为规格记录**，是否启用由 Motion/GlassHost 侧
    //   真机验证后决定（不贸然打开，避免宿主卡顿或崩）。

    /** ColorOS: coui_dialog_blur_radius。普通对话框模糊半径。 */
    public static final float BLUR_DIALOG = 200f;
    /** ColorOS: coui_bottomdialog_blur_radius。底部抽屉模糊半径。 */
    public static final float BLUR_SHEET  = 400f;
    /** ColorOS: coui_backgroundDimAmount。背景压暗量（0~1）。 */
    public static final float DIM_AMOUNT  = 0.2f;

    /**
     * 当前是否启用实时模糊。
     *
     * 默认 **false** —— 理由：宿主浮层里 setRenderEffect 的风险（性能、崩溃、
     * 部分机型不支持）尚未在真机验证。ColorOS 的观感里模糊是重要一环，但它
     * **必须先在真机上跑通**才能打开，不能靠猜。
     *
     * 验证方式：改成 true 出一版，在真机上开 7 个浮层逐个看帧率与稳定性。
     */
    public static final boolean ENABLE_BLUR = false;

    /**
     * 阴影分级：ColorOS 用**分级 alpha** 表达层深，不是单一 elevation。
     *
     * 实测值：lv1=20 lv2=10 lv3a=34 lv3b=40 lv4=48 lv5=46（单位：0-255 alpha）
     * 另有焦散阴影 caustic_down=45 / caustic_upper=30。
     *
     * 本模块浮层不用阴影（Theme 顶部注释已说明：宿主浮层阴影不可靠），
     * 这里保留常量作为规格记录，供独立 App 页或将来需要时取用。
     */
    public static final int SHADOW_LV1 = 20, SHADOW_LV2 = 10, SHADOW_LV3 = 34;
    public static final int SHADOW_LV4 = 40, SHADOW_LV5 = 48;
    public static final int SHADOW_CAUSTIC_DOWN  = 45;
    public static final int SHADOW_CAUSTIC_UPPER = 30;
}
