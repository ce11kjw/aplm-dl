package com.aplm123.dl.ui.app;

/**
 * 配色常量（v1.57-UI 重写：玻璃拟态 · 第三次调整）。
 *
 * 全部为 ARGB 常量，无逻辑，改动不会影响任何业务代码。
 *
 * ===== 第三次调整说明 =====
 * 第二版光晕开得太猛（GLOW_CENTER 0x38 + GLOW_COOL 0x1a），
 * 两层径向渐变在屏幕中上部叠加后与深底混成**浅灰白**，
 * 整页失去"深色玻璃"的调性 —— 真机截图确认。
 *
 * 本版：
 *   - 光晕 alpha 降到 0x0f~0x1a（约原来的 1/3），只作"隐约的辉光"
 *   - 去掉冷光层（第二色相在低透明度下仍会拉低饱和，得不偿失）
 *   - 底色保持深，玻璃靠"卡片棱线 + 内部渐变"表达，不靠背景亮度
 */
public final class Palette {

    // ───────────── 背景层 ─────────────

    /** 页面底色。 */
    public static final int BG = 0xff070a12;

    /** 页面底部（纵向渐变终点）。 */
    public static final int BG_DEEP = 0xff03050a;

    /** 兼容旧字段。 */
    public static final int BG_GLOW = 0x1a5eead4;

    // ───────────── 光晕（PageGlowView 用）─────────────

    /** 光晕核心：极淡，只作隐约辉光。 */
    public static final int GLOW_CENTER = 0x2b5eead4;

    /** 光晕中段。 */
    public static final int GLOW_MID = 0x125eead4;

    /** 冷光层已停用（保留常量以免引用报错，alpha 置 0）。 */
    public static final int GLOW_COOL = 0x00000000;

    // ───────────── 玻璃卡面 ─────────────

    /** 玻璃顶面（受光面）。 */
    public static final int GLASS_TOP = 0x2bffffff;

    /** 玻璃底面（背光面）。 */
    public static final int GLASS_BOT = 0x0fffffff;

    /** 强调态顶面。 */
    public static final int GLASS_TOP_ACC = 0x335eead4;

    /** 强调态底面。 */
    public static final int GLASS_BOT_ACC = 0x125eead4;

    /** 棱线：中性态。 */
    public static final int EDGE_HI = 0x3dffffff;

    /** 棱线：强调态。 */
    public static final int EDGE_HI_ACC = 0x665eead4;

    // ───────────── 兼容旧字段 ─────────────

    // v1.57-UI: 由不透明实灰 0xff111820 改为**半透明**。
    // 原先它不透底，玻璃层的纵向渐变叠在它上等于叠在实色上，
    // 看不出透光；改成半透明后背景光晕才透得出来
    // （Apple/Emil 原则：层次靠材质本身，而不是描边）。
    public static final int CARD = 0xcc111820;
    public static final int CARD_HI = 0xff10241f;

    // ───────────── 语义色 ─────────────

    public static final int ACCENT = 0xff6ff0dc;
    public static final int ACCENT_DIM = 0xff2bb8a3;
    public static final int WARN = 0xffffc26b;
    public static final int DANGER = 0xffe87878;

    // ───────────── 文字 ─────────────

    public static final int TEXT_MAIN = 0xfff6f9fc;
    public static final int TEXT_SUB = 0xffa8b9cd;
    public static final int TEXT_DIM = 0xff75859a;

    // ───────────── 线条 / 轨道 ─────────────

    public static final int DIVIDER = 0x2effffff;
    public static final int TRACK = 0xff1a2330;

    public static final String PREFS = "com.aplm123.dl.ui.app.MainActivity";
    public static final String KEY_LIST_MODE = "app_list_mode";
    public static final String MODE_CAROUSEL = "carousel";
    public static final String MODE_LIST = "list";

    private Palette() {}
}
