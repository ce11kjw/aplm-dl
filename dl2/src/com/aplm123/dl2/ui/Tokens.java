package com.aplm123.dl2.ui;

/**
 * 设计 token：墨存 4.0「暗夜仪表盘」。
 *
 * 方向（参考现代 B 端控制台）：
 *   ① 近黑底 + 环境光晕（Art.Aura 画）；卡片用「上亮下暗的玻璃渐变 + 1px 细描边」
 *   ② 主色翠绿，仅出现在：开启态开关、主按钮、选中 tab、关键数字徽章
 *   ③ 图标一律放在彩色圆角徽章里（翠绿 / 星蓝 / 琥珀 / 紫罗兰 / 玫红 轮转）
 *   ④ 大数字 + 小标签 + 胶囊 chip 的指标层级；卡片圆角 22、tile 16、胶囊 999、sheet 顶部 28
 * 颜色只在这里定义；界面里不再出现散落的 hex。
 */
public final class Tokens {

    private Tokens() { }

    public static boolean dark = true;

    // ── 语义角色（apply 时成对赋值）──
    public static int BG;          // 页面底
    public static int SURFACE;     // 卡片实底（弹层 / 选中态）
    public static int SURFACE2;    // 次级容器（tile / 分段槽 / 输入槽）
    public static int CARD_TOP;    // 玻璃卡片渐变上端
    public static int CARD_BOT;    // 玻璃卡片渐变下端
    public static int CARD_STROKE; // 卡片 1px 描边
    public static int PILL_BG;     // 次级胶囊底
    public static int PILL_STROKE; // 次级胶囊描边
    public static int TEXT;
    public static int DIM;
    public static int FAINT;
    public static int LINE;
    public static int TRACK_OFF;
    public static int THUMB_OFF;
    public static int THUMB_ON;
    public static int BAD;         // 不适配 / 错误
    public static int OK;          // 已适配 / 成功
    public static int WARN;        // 提示
    public static int ACCENT;
    public static int ON_ACCENT;
    public static int ACCENT_CTR;
    public static int ON_ACC_CTR;
    public static int NAV_BG;
    public static int LOG_BG;
    public static int LOG_FG;
    public static int GLOW_A;      // 背景光晕：只留一处（右上翠绿），"one light per screen"
    public static int BLUE;        // 徽章 / 装饰用的多彩色
    public static int AMBER;
    public static int VIOLET;
    public static int ROSE;

    /**
     * 五套强调色：深色 accent/onAccent/accentDim/onAccentContainer，
     * 浅色 accent/onAccent/accentDim/onAccentContainer。
     */
    public static final int[][] THEMES = {
            { 0xff34e3a0, 0xff03261a, 0xff0e5a41, 0xffc9ffe9,  0xff0a8058, 0xffffffff, 0xffb8f5dd, 0xff003524 }, // 翡翠
            { 0xff6f9bff, 0xff04173d, 0xff2148a8, 0xffd9e3ff,  0xff2d5bd0, 0xffffffff, 0xffd6e2ff, 0xff001a45 }, // 星蓝
            { 0xffffb454, 0xff2b1600, 0xff8a4a00, 0xffffe3c2,  0xffa85a00, 0xffffffff, 0xffffe0c2, 0xff301700 }, // 琥珀
            { 0xffb08cff, 0xff200a4d, 0xff5a36b8, 0xffe9dcff,  0xff6a45d0, 0xffffffff, 0xffe6dbff, 0xff1d0a4a }, // 紫罗兰
            { 0xffff6f91, 0xff3d0014, 0xff9c1f45, 0xffffd9e1,  0xffc2405f, 0xffffffff, 0xffffd9e1, 0xff400016 }, // 玫红
    };
    public static final String[] THEME_NAMES = { "翡翠", "星蓝", "琥珀", "紫罗兰", "玫红" };
    /** 主题色取色盘（不随明暗变的那颗点）。 */
    public static final int[] SWATCH = { 0xff34e3a0, 0xff6f9bff, 0xffffb454, 0xffb08cff, 0xffff6f91 };

    // ── 字号阶（sp）──
    public static final float T_HERO = 36f;   // Hero 大数字（每屏唯一大数字）
    public static final float T_H1   = 21f;   // 顶栏字标
    public static final float T_H2   = 19f;   // 地区名 / 设备名
    public static final float T_H3   = 17f;   // 弹层标题
    public static final float T_LEAD = 16f;   // 徽章大字
    public static final float T_ROW  = 14.5f; // 行标题
    public static final float T_BODY = 13.5f; // 卡片小标题 / 引导标题
    public static final float T_SUB  = 12.5f; // 说明正文 / 列表内容
    public static final float T_META = 11.5f; // 副标题 / 元信息 / 按钮
    public static final float T_CAP  = 11f;   // chip / 角标 / 分组头
    public static final float T_MICRO= 10.5f; // 终端文件名

    // ── 间距阶（dp）──
    public static final int S1 = 4, S2 = 8, S3 = 12, S4 = 16, S5 = 20, S6 = 24;

    /** CJK 标题用 medium(500) 而不是 bold —— 粗黑在中文大字号上会显得笨重。 */
    public static android.graphics.Typeface medium() {
        return android.graphics.Typeface.create("sans-serif-medium",
                android.graphics.Typeface.NORMAL);
    }

    // ── 圆角（dp）──
    public static final int R_CARD = 22;
    public static final int R_TILE = 16;
    public static final int R_CTRL = 12;
    public static final int R_SHEET = 28;

    // ── 动效（ms）──
    public static final int DUR_FAST = 120;
    public static final int DUR_BASE = 170;
    public static final int DUR_SHEET = 240;

    /** 写定一套配色。themeIdx 越界时钳到合法范围。 */
    public static void apply(boolean d, int themeIdx) {
        dark = d;
        int i = Math.max(0, Math.min(THEMES.length - 1, themeIdx));
        int[] t = THEMES[i];
        ACCENT = d ? t[0] : t[4];
        ON_ACCENT = d ? t[1] : t[5];
        ACCENT_CTR = d ? t[2] : t[6];
        ON_ACC_CTR = d ? t[3] : t[7];

        if (d) {
            BG = 0xff05070b;
            SURFACE = 0xff12161d;
            SURFACE2 = 0xff171c26;
            CARD_TOP = 0xff161b25;
            CARD_BOT = 0xff0c1017;
            CARD_STROKE = 0x1cffffff;
            PILL_BG = 0x0dffffff;
            PILL_STROKE = 0x1affffff;
            TEXT = 0xfff1f5fa;
            DIM = 0xff98a3b5;
            FAINT = 0xff7c8798;
            LINE = 0xff1e2532;
            TRACK_OFF = 0xff242c39;
            THUMB_OFF = 0xff8e98a9;
            THUMB_ON = 0xffffffff;
            BAD = 0xffff5c6c;
            OK = 0xff34e3a0;
            WARN = 0xffffb454;
            NAV_BG = 0xff080b10;
            LOG_BG = 0xff05070b;
            LOG_FG = 0xffb9c5d6;
            GLOW_A = 0x2b34e3a0;
            BLUE = 0xff6f9bff;
            AMBER = 0xffffb454;
            VIOLET = 0xffb08cff;
            ROSE = 0xffff6f91;
        } else {
            BG = 0xfff1f4f9;
            SURFACE = 0xffffffff;
            SURFACE2 = 0xffeaeef6;
            CARD_TOP = 0xffffffff;
            CARD_BOT = 0xfff6f9fd;
            CARD_STROKE = 0x1c000000;
            PILL_BG = 0x0d000000;
            PILL_STROKE = 0x24000000;
            TEXT = 0xff0a0e14;
            DIM = 0xff48525f;
            FAINT = 0xff647082;
            LINE = 0xffd8dfea;
            TRACK_OFF = 0xffcdd5e1;
            THUMB_OFF = 0xff6f7a8b;
            THUMB_ON = 0xffffffff;
            BAD = 0xffd92d3a;
            OK = 0xff097a54;
            WARN = 0xffb26a00;
            NAV_BG = 0xffffffff;
            LOG_BG = 0xffeef2f8;
            LOG_FG = 0xff17202c;
            GLOW_A = 0x1734e3a0;
            BLUE = 0xff3b66e0;
            AMBER = 0xffa35f00;
            VIOLET = 0xff7c55e6;
            ROSE = 0xffcf3a60;
        }
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | ((alpha & 0xff) << 24);
    }

    /** 把颜色朝某方向调一点（f=0 原色，f=1 到 target）。 */
    public static int mix(int a, int b, float f) {
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        int r = (int) (ar + (br - ar) * f);
        int g = (int) (ag + (bg - ag) * f);
        int bl = (int) (ab + (bb - ab) * f);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }

    /** 浅色底上把强调色压深一档，保证对比度。 */
    public static int ramp(int c) {
        if (dark) return c;
        return mix(c, 0xff000000, 0.32f);
    }
}
