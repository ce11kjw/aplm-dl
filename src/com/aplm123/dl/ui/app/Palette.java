package com.aplm123.dl.ui.app;

/**
 * 配色常量（★ v6.1 重写：青绿玻璃拟态 → ColorOS 17）。
 *
 * 全部为 ARGB 常量，无逻辑，改动不会影响任何业务代码。
 *
 * ===== 为什么换掉原来的青绿玻璃拟态 =====
 * 旧版主色是 `#6ff0dc`（青绿），与宿主内的浮层（TikTok 红 #fe2c55）
 * **完全是两个物种** —— 打开模块 App 再回到 TikTok 面板，像两个产品。
 * 用户要求「和 ColorOS 一样」，故整体换成 ColorOS 17 的品牌色体系。
 *
 * 真值来源：ColorOS 17 固件 SystemUI.apk 的 `coui_color_*`（见项目记忆
 * `coloros17-design-tokens`）。
 *
 * ⚠️ 为什么这个页面可以用 ColorOS 蓝，而宿主内浮层不行：
 *   本 App 是**独立页面**（自己的 Activity、自己的窗口），没有宿主参照物，
 *   用 ColorOS 的配色语言完全成立。
 *   而宿主内的浮层压在 TikTok 视频上、与原生面板并排 —— 那里必须与宿主
 *   同源，否则像"另一个 App 盖上来"。所以两处的主色**有意不同**。
 */
public final class Palette {

    // ───────────── ColorOS 17 品牌色（coui_color_*）─────────────

    /** ColorOS 品牌蓝（浅色）。 */
    public static final int COUI_BLUE = 0xff0080ff;
    /** ColorOS 品牌蓝（深色，比浅色亮一档）。 */
    public static final int COUI_BLUE_DARK = 0xff1a8cff;
    /** 天蓝。 */
    public static final int COUI_AZURE = 0xff00a1ff;

    // ───────────── 背景层（ColorOS 色阶）─────────────

    /**
     * 页面底色。
     *
     * ColorOS: coui_color_background_dark = #000000。
     * 原来用 #070a12（带蓝深黑），是为了配合青绿玻璃的冷调；
     * 换 ColorOS 蓝之后不再需要蓝底，用纯黑让品牌蓝更跳。
     */
    public static final int BG = 0xff000000;

    /** 页面底部（纵向渐变终点）。ColorOS 深色页底同值，渐变只作极轻微起伏。 */
    public static final int BG_DEEP = 0xff0a0a0c;

    /** 兼容旧字段（光晕色改为品牌蓝系）。 */
    public static final int BG_GLOW = 0x1a0080ff;

    // ───────────── 光晕（PageGlowView 用）─────────────
    //
    // ⚠️ 血泪教训（v1.57 注释原文）：
    //   「第二版光晕开得太猛（0x38 + 0x1a），两层径向渐变在屏幕中上部叠加后
    //     与深底混成浅灰白，整页失去深色调性」
    // 所以这里**保持低 alpha**，只换色相（青绿 → 品牌蓝），不放大强度。

    /** 光晕核心：极淡，只作隐约辉光。 */
    public static final int GLOW_CENTER = 0x2b0080ff;

    /** 光晕中段。 */
    public static final int GLOW_MID = 0x120080ff;

    /** 冷光层已停用（保留常量以免引用报错，alpha 置 0）。 */
    public static final int GLOW_COOL = 0x00000000;

    // ───────────── 玻璃卡面 ─────────────

    /** 玻璃顶面（受光面）。 */
    public static final int GLASS_TOP = 0x2bffffff;

    /** 玻璃底面（背光面）。 */
    public static final int GLASS_BOT = 0x0fffffff;

    /** 强调态顶面。 */
    public static final int GLASS_TOP_ACC = 0x330080ff;

    /** 强调态底面。 */
    public static final int GLASS_BOT_ACC = 0x120080ff;

    /** 棱线：中性态。 */
    public static final int EDGE_HI = 0x3dffffff;

    /** 棱线：强调态。 */
    public static final int EDGE_HI_ACC = 0x660080ff;

    // ───────────── 兼容旧字段 ─────────────

    // v1.57-UI: 由不透明实灰改为**半透明**（保留该决策：层次靠材质本身）。
    // v6.1: 色相从青绿 #10241f 换成 ColorOS 的深色浮起面 #1e1e1e。
    public static final int CARD = 0xcc1e1e1e;
    public static final int CARD_HI = 0xff1e1e1e;

    // ───────────── 语义色 ─────────────

    /** 主色：ColorOS 品牌蓝。 */
    public static final int ACCENT = COUI_BLUE_DARK;
    /** 主色暗调（未选中态/次要按钮）。 */
    public static final int ACCENT_DIM = 0xff5c93e5;
    /** ColorOS: coui_color_additional_yellow = #ffb200（原 #ffc26b 是它的淡化版）。 */
    public static final int WARN = 0xffffb200;
    /** ColorOS: coui_color_additional_red = #eb3b2f。 */
    public static final int DANGER = 0xffeb3b2f;

    // ───────────── 文字 ─────────────

    // 文字色对齐 Theme 的 ColorOS 档位，保证 App 内与浮层观感一致。
    public static final int TEXT_MAIN = 0xfff5f6f7;
    public static final int TEXT_SUB = 0xffa0a3ab;
    public static final int TEXT_DIM = 0xff6e7178;

    // ───────────── 线条 / 轨道 ─────────────

    public static final int DIVIDER = 0x14ffffff;
    public static final int TRACK = 0xff333333;

    public static final String PREFS = "com.aplm123.dl.ui.app.MainActivity";
    public static final String KEY_LIST_MODE = "app_list_mode";
    public static final String MODE_CAROUSEL = "carousel";
    public static final String MODE_LIST = "list";

    private Palette() {}
}
