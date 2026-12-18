package com.aplm123.dl2.ui;

/**
 * 设计 token：配色 / 圆角 / 动效时长。
 *
 * 方向：Linear 式克制 —— 去饱和近黑基底 + 单一强调色 + 小圆角控件 + 快动效。
 * 颜色只在这里定义；界面里不再出现散落的 hex。
 */
public final class Tokens {

    private Tokens() { }

    public static boolean dark = true;

    // ── 语义角色（apply 时成对赋值）──
    public static int BG;          // 页面底
    public static int SURFACE;     // 卡片
    public static int SURFACE2;    // 次级容器（分段控件槽、sheet 内元素）
    public static int TEXT;
    public static int DIM;
    public static int FAINT;
    public static int LINE;
    public static int TRACK_OFF;
    public static int THUMB_OFF;
    public static int BAD;         // 不适配 / 错误
    public static int OK;          // 已适配 / 成功
    public static int ACCENT;
    public static int ON_ACCENT;
    public static int ACCENT_CTR;
    public static int ON_ACC_CTR;
    public static int NAV_BG;
    public static int LOG_BG;
    public static int LOG_FG;

    /** 五套强调色：深色 primary/onPrimary/primaryContainer/onPrimaryContainer，浅色同序。 */
    public static final int[][] THEMES = {
            { 0xffffb3b8, 0xff69001a, 0xff93002a, 0xffffd9dc,  0xff984061, 0xffffffff, 0xffffd9e2, 0xff3e001d }, // 玫瑰
            { 0xffa8c7fa, 0xff00325b, 0xff0842a0, 0xffd3e3fd,  0xff415f91, 0xffffffff, 0xffd6e3ff, 0xff001b3e }, // 蓝
            { 0xffb1d18a, 0xff0e2a00, 0xff354e16, 0xffcdeba4,  0xff4c662b, 0xffffffff, 0xffcdeba4, 0xff111f00 }, // 绿
            { 0xffd0bcff, 0xff381e72, 0xff4f378b, 0xffeaddff,  0xff6750a4, 0xffffffff, 0xffeaddff, 0xff21005d }, // 紫
            { 0xffffb68a, 0xff552100, 0xff783200, 0xffffdcc6,  0xff8b5000, 0xffffffff, 0xffffdcc6, 0xff2d1600 }, // 橙
    };
    public static final String[] THEME_NAMES = { "玫瑰", "蓝", "绿", "紫", "橙" };

    // ── 圆角（dp）──
    public static final int R_CARD = 16;
    public static final int R_CTRL = 10;
    public static final int R_SHEET = 24;

    // ── 动效（ms）──
    public static final int DUR_FAST = 120;
    public static final int DUR_BASE = 160;
    public static final int DUR_SHEET = 220;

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
            BG = 0xff0e0f12;
            SURFACE = 0xff15171b;
            SURFACE2 = 0xff1c1f24;
            TEXT = 0xffeceef2;
            DIM = 0xffa9afba;
            FAINT = 0xff8b909b;
            LINE = 0xff262a31;
            BAD = 0xffff6b6b;
            OK = 0xff4ade80;
            TRACK_OFF = 0xff2a2e36;
            THUMB_OFF = 0xff9aa0ac;
            NAV_BG = 0xff121418;
            LOG_BG = 0xff0a0b0e;
            LOG_FG = 0xffc9d1d9;
        } else {
            BG = 0xfff6f6f8;
            SURFACE = 0xffffffff;
            SURFACE2 = 0xffedeef2;
            TEXT = 0xff111318;
            DIM = 0xff5a6070;
            FAINT = 0xff6b7280;
            LINE = 0xffe3e5ea;
            BAD = 0xffd93025;
            OK = 0xff16a34a;
            TRACK_OFF = 0xffd6d9e0;
            THUMB_OFF = 0xff6b7280;
            NAV_BG = 0xffffffff;
            LOG_BG = 0xfff2f3f6;
            LOG_FG = 0xff1d1b20;
        }
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | ((alpha & 0xff) << 24);
    }

    /** 浅色底上把强调色压深一档，保证对比度。 */
    public static int ramp(int c) {
        if (dark) return c;
        int r = (int) (((c >> 16) & 0xff) * 0.68f);
        int g = (int) (((c >> 8) & 0xff) * 0.68f);
        int b = (int) ((c & 0xff) * 0.68f);
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }
}
