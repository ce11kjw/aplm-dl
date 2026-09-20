package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 独立 APP 色板（v3.1：iOS 语义色 + 冷调渐变层）。
 *
 * ═══ 方向沿革（重要，不要再走回头路）═══
 * v2.14~2.17 玻璃拟态      → 否决（"什么玻璃就不要了"）
 * v2.18     印刷质感        → 否决（投影画成灰框）
 * v2.19     iOS 语义色      → 否决（要求整体重写）
 * v3.x      深色仪表盘 + 冷调渐变 → 当前
 *
 * 三次被否的共同原因：**都在改外观，没动骨架**。
 * 现在骨架已经换掉，配色恢复克制路线：
 *   - 色相数量压到最少：品牌红 + 一个冷调辅助色
 *   - 渐变只出现在背景和数字上，卡片面永远是实色
 *   - 强调色只用于数字、激活态，别处一律不抢
 * ══════════════════════════════════════
 */
final class AppPalette {

    final boolean dark;

    final int bg;
    final int paper;
    final int paperAlt;
    final int hair;
    final int hairSoft;
    final int text, text2, text3, text4;
    final int chip;

    private AppPalette(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg       = 0xff0a0a0c;
            paper    = 0xff16161a;
            paperAlt = 0xff22222a;
            hair     = 0x1fffffff;
            hairSoft = 0x0fffffff;
            text     = 0xfff5f5f7;
            text2    = 0x99f5f5f7;
            text3    = 0x5cf5f5f7;
            text4    = 0x33f5f5f7;
            chip     = 0x1fffffff;
        } else {
            bg       = 0xfff7f7fa;
            paper    = 0xffffffff;
            paperAlt = 0xfff0f0f5;
            hair     = 0x1f000000;
            hairSoft = 0x0f000000;
            text     = 0xff0a0a0c;
            text2    = 0x990a0a0c;
            text3    = 0x5c0a0a0c;
            text4    = 0x330a0a0c;
            chip     = 0x0f000000;
        }
    }

    static AppPalette of(Context ctx) {
        boolean dark;
        try {
            int mode = ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = (mode == Configuration.UI_MODE_NIGHT_YES);
        } catch (Throwable ignored) {
            dark = false;
        }
        return new AppPalette(dark);
    }

    static AppPalette of(Context ctx, int force) {
        if (force == 1) return new AppPalette(true);
        if (force == 2) return new AppPalette(false);
        return of(ctx);
    }

    // ================= 派生 =================

    /** 品牌红。深浅各调一档，保证在对应底色上都够亮够稳。 */
    int accent() { return dark ? 0xffff4d6d : 0xffe11d48; }

    /**
     * 冷调辅助色（渐变用）。
     * 深色下用偏青的蓝紫，浅色下压暗一档。整页只有这两个色相。
     */
    int glow2()  { return dark ? 0xff4d7cff : 0xff3b5bdb; }

    /**
     * 数字渐变的上端色。比 accent 略偏暖，
     * 与 glow2 拉开色相距离，渐变才有"光"的感觉而不是一团同色。
     */
    int numTop() { return dark ? 0xffff8a5c : 0xffd94a2b; }

    int warn()   { return dark ? 0xffff9f0a : 0xffb25000; }
    int danger() { return dark ? 0xffff453a : 0xffd70015; }
    int ok()     { return dark ? 0xff30d158 : 0xff248a3d; }

    /** 页面底主渐变的两个端点。 */
    int bgTop()    { return dark ? 0xff131320 : 0xfffbfbfe; }
    int bgBottom() { return dark ? 0xff07070a : 0xffeef0f6; }

    int shadow() { return dark ? 0x4d000000 : 0x0f000000; }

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
