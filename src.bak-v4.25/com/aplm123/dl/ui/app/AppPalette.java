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
            // 与宿主内嵌浮层同源（ui/Theme.java 的 surface #161823 家族）。
            // 这里不是随手挑的深灰：宿主浮层用的就是这套带蓝调的灰，
            // 独立 App 跟它保持一致，两边的卡片看起来才像同一个产品。
            bg       = 0xff0b0c11;   // 沉一档，和卡片拉开明度差（v3.2 两者太近，卡片糊在底上）
            paper    = 0xff191b26;   // 比 Theme.surface 略亮半档，让卡片明确浮起来
            paperAlt = 0xff1f2229;   // = Theme.surfaceAlt
            hair     = 0x1affffff;   // = Theme.hair(dark)
            hairSoft = 0x0fffffff;
            text     = 0xfff4f4f6;   // = Theme.text(dark)
            text2    = 0xffb9bac2;   // = Theme.text2(dark)
            text3    = 0xff7f7f88;   // = Theme.text3(dark)
            text4    = 0x66a0a1aa;
            chip     = 0x14ffffff;   // = Theme.chip(dark)
        } else {
            // ---- 方案 A：暖白纸感（浅色的性格是"暖"，与深色的"冷"对照）----
            //
            // 不用中性灰 #f7f7fa：那是系统设置页的灰，中性、无性格。
            // 换成带暖黄的纸色，卡片纯白往上一贴，"浮起"是自然发生的，
            // 不需要阴影。
            bg       = 0xfffaf8f5;   // 纸面（偏暖）
            paper    = 0xffffffff;   // 卡片纯白
            paperAlt = 0xfff2efe9;   // 次级面（暖灰）
            hair     = 0x1a3d3830;   // 暖调分隔线，不用纯黑（黑线在暖底上发脏）
            hairSoft = 0x0d3d3830;
            text     = 0xff1c1917;   // 暖黑，比纯黑柔和
            text2    = 0x991c1917;
            text3    = 0x5c1c1917;
            text4    = 0x331c1917;
            chip     = 0x0f3d3830;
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
    int accent() { return 0xfffe2c55; }   // = Theme.ACCENT，与宿主同源

    /**
     * 冷调辅助色（渐变用）。
     * 深色下用偏青的蓝紫，浅色下压暗一档。整页只有这两个色相。
     */
    int glow2()  { return dark ? 0xff8a6b78 : 0xffb08d6a; }   // 浅色下用暖砂色，与纸底同族

    /**
     * 数字渐变的上端色。比 accent 略偏暖，
     * 与 glow2 拉开色相距离，渐变才有"光"的感觉而不是一团同色。
     */
    int numTop() { return dark ? 0xffff6b8a : 0xffe11d48; }   // 玫红起手

    int warn()   { return dark ? 0xffff9f0a : 0xffb25000; }
    int danger() { return dark ? 0xffff453a : 0xffd70015; }
    int ok()     { return dark ? 0xff30d158 : 0xff248a3d; }

    /**
     * 页面底主渐变的两个端点。
     *
     * 深色端跟着 surface 家族走（微带蓝调），不用纯黑：
     * 纯黑底配深灰卡，卡片会"浮"得过头，像贴在黑洞上；
     * 底色本身有一点亮度，卡片那点明度差才显得克制。
     */
    int bgTop()    { return dark ? 0xff101219 : 0xfffdfcfa; }   // 顶部更亮（受光）
    int bgBottom() { return dark ? 0xff08090d : 0xfff2efe9; }   // 底部收到纸灰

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

    /**
     * 按比例提亮 / 收暗一个颜色（k 为正提亮，为负收暗）。
     *
     * 与 ui/CardBg.java 的 shift() 同一套算法：
     * 往 0xffffff 或 0x000000 插值，而不是改亮度值 ——
     * 后者会把带蓝调的灰洗成中性灰，色相就跑了。
     */
    static int shift(int color, float k) {
        int target = k >= 0f ? 0xffffffff : 0xff000000;
        float f = Math.abs(k);
        if (f > 1f) f = 1f;
        return mix(color, (color & 0xff000000) | (target & 0x00ffffff), f);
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
