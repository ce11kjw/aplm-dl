package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 独立 APP 色板（v2.16：科技高级感 + 对齐宿主）。
 *
 * 目标（用户）：带点科技的高级感。
 *
 * 设计原则：
 *   1) 冷色基调 —— 科技感来自冷色（蓝紫），不是中性灰。
 *      即使浅色模式也带一点冷调，而不是纯灰白。
 *   2) 强层次 —— 背景必须有明显的明暗结构，玻璃才有东西可透。
 *   3) 精确点缀 —— 主色只出现在数值/激活态，其余克制。
 *   4) 与宿主同源 —— 主色 #fe2c55、深色底 #161823 系，不动。
 *
 * 浅色方案（浅色科技风）：
 *   底   #eef0f7 冷调浅灰（不是白！）
 *   面   半透明白玻璃
 *   主色 #fe2c55
 *   辅助冷色 #4a5ac8（用于背景光影，制造冷调科技感）
 *
 * 深色方案：
 *   底   #0b0d14 冷黑
 *   面   #161a26 系玻璃
 *   主色 #fe2c55
 *   辅助冷色 #5b6bff
 */
final class AppPalette {

    final boolean dark;

    // ---- 基色 ----
    final int bg;        // 最深底
    final int surface;   // 宿主同源面
    final int alt;       // 次级面
    final int hair;      // 描边
    final int text, text2, text3;
    final int chip;

    // ---- 玻璃卡片 ----
    final int card;

    // ---- 科技冷调辅助色 ----
    final int cool;

    private AppPalette(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg      = 0xff0a0c13;
            surface = 0xff161823;      // 宿主同值
            alt     = 0xff1f2430;
            hair    = 0x24ffffff;
            text    = 0xfff4f5f9;
            text2   = 0xffb9bcc9;
            text3   = 0xff83879a;
            chip    = 0x18ffffff;
            cool    = 0xff5b6bff;

            card    = 0xb01a1f2e;
        } else {
            bg      = 0xffe9ecf5;      // 冷调浅灰
            surface = 0xffffffff;
            alt     = 0xfff3f5fb;
            hair    = 0x14000000;
            text    = 0xff10121c;
            text2   = 0xff565a6e;
            text3   = 0xff8a8ea3;
            chip    = 0x0d000000;
            cool    = 0xff4a5ac8;

            card    = 0xc8fbfcff;
        }
    }

    static AppPalette of(Context ctx) {
        boolean dark = true;
        try {
            int mode = ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = (mode == Configuration.UI_MODE_NIGHT_YES);
        } catch (Throwable ignored) {
            dark = false;
        }
        return new AppPalette(dark);
    }

    // ================= 派生 =================

    int accent() { return 0xfffe2c55; }
    int warn()   { return 0xffd97706; }
    int danger() { return 0xffe11d48; }

    /** 背景基准色。 */
    int bgBase() { return dark ? 0xff0d1018 : 0xffe9ecf5; }
    /** 背景提亮处。 */
    int bgLift() { return dark ? 0xff1c2233 : 0xfff8faff; }
    /** 背景压暗处。 */
    int bgSink() { return dark ? 0xff05060b : 0xffd8dcea; }

    /** 玻璃卡片顶面。 */
    int cardTop() {
        return dark ? 0xc6222840 : 0xd8ffffff;
    }

    /** 玻璃卡片底面。 */
    int cardBottom() {
        return dark ? 0xa8121722 : 0xc0eef1fa;
    }

    // ================= 工具 =================

    static int mix(int a, int b, float k) {
        float f = k < 0f ? 0f : (k > 1f ? 1f : k);
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg2 = (b >> 8) & 0xff, bb = b & 0xff;
        int r = (int) (ar + (br - ar) * f);
        int g = (int) (ag + (bg2 - ag) * f);
        int bl = (int) (ab + (bb - ab) * f);
        return (a & 0xff000000) | (r << 16) | (g << 8) | bl;
    }

    static int alpha(int color, float a) {
        int v = (int) (a * 255f + 0.5f);
        if (v < 0) v = 0;
        if (v > 255) v = 255;
        return (v << 24) | (color & 0x00ffffff);
    }

    static double luminance(int c) {
        return (0.2126 * ((c >> 16) & 0xff)
                + 0.7152 * ((c >> 8) & 0xff)
                + 0.0722 * (c & 0xff)) / 255.0;
    }
}
