package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 独立 APP 色板（v2.19：iOS 语义色 + 工具效率）。
 *
 * ═══ 第三次方向重定 ═══
 * v2.14~v2.17 玻璃拟态 → 用户否决（"什么玻璃就不要了"）
 * v2.18 印刷质感 → 仍然不对，投影画成灰框、层级挤在一起
 * v2.19 定为：**iOS 的轻盈 + 工具的效率**
 *
 * 参考对象不是 Instagram，是 iOS 自带的「设置」和「文件」App ——
 * 系统里最"工具"的那几个，恰恰是 iOS 视觉语言的原点。
 *
 * ═══ 从 Apple HIG 直接落地的四条 ═══
 *   1. 视觉层级靠"对齐 + 缩进"，不靠阴影。
 *      HIG 原文：对齐的元素被感知为同级，缩进的元素被感知为从属。
 *   2. 正文最小 11pt、默认 17pt，禁用 Light 字重（可读性底线）。
 *   3. 控制项与内容分开：内容滚到栏下用渐变淡出（scroll edge effect），
 *      而不是给工具栏铺一块实色背景。
 *   4. 不透明背景不要压在控制项下面。
 *
 * ═══ iOS 高级感真正的来源 ═══
 * 不是阴影，是**底色与卡片的微差**：
 *   窗口底 #f2f2f7（浅灰） vs 卡片 #ffffff（纯白）
 * 卡片靠这点明度差"浮"起来，再配 16dp 圆角和 44dp 行高，
 * 就得到了 iOS 分组列表那种干净。阴影在这套里是多余的。
 *
 * 深色不是把浅色反相，是独立的第二套：
 *   浅色 = 系统分组灰，深色 = 真黑底 + 逐级提亮的面。
 * ══════════════════════════════════════════
 */
final class AppPalette {

    final boolean dark;

    // ---- 基色（对照 iOS 系统语义色）----
    final int bg;        // 窗口底 systemGroupedBackground
    final int paper;     // 卡片/分组 secondarySystemGroupedBackground
    final int paperAlt;  // 分组内次级 tertiarySystemGroupedBackground
    final int hair;      // 分隔线 separator
    final int hairSoft;  // 更弱的分隔
    final int text, text2, text3, text4;   // label / secondary / tertiary / quaternary
    final int chip;      // 控件轨道 fill

    private AppPalette(boolean dark) {
        this.dark = dark;
        if (dark) {
            // 深色 = 真黑底（iOS 深色分组列表就是纯黑）
            bg       = 0xff000000;
            paper    = 0xff1c1c1e;
            paperAlt = 0xff2c2c2e;
            hair     = 0x5c545458;   // iOS separator dark
            hairSoft = 0x2e545458;
            text     = 0xffffffff;
            text2    = 0x99ebebf5;   // iOS secondaryLabel dark 60%
            text3    = 0x4debebf5;   // iOS tertiaryLabel dark 30%
            text4    = 0x29ebebf5;   // quaternary 16%
            chip     = 0x1fffffff;   // fill
        } else {
            // 浅色 = 系统分组灰底 + 纯白卡片（iOS 的标志性组合）
            bg       = 0xfff2f2f7;
            paper    = 0xffffffff;
            paperAlt = 0xfff2f2f7;
            hair     = 0x1f3c3c43;   // iOS separator light
            hairSoft = 0x0f3c3c43;
            text     = 0xff000000;
            text2    = 0x993c3c43;   // iOS secondaryLabel light 60%
            text3    = 0x4d3c3c43;   // tertiary 30%
            text4    = 0x293c3c43;   // quaternary 16%
            chip     = 0x0f767680;   // fill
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

    /** 允许设置页强制深浅。0 跟随 / 1 强制深 / 2 强制浅。 */
    static AppPalette of(Context ctx, int force) {
        if (force == 1) return new AppPalette(true);
        if (force == 2) return new AppPalette(false);
        return of(ctx);
    }

    // ================= 派生 =================

    /** 品牌红。深浅各调一档，保证在对应底色上都够亮够稳。 */
    int accent() { return dark ? 0xffff375f : 0xfffe2c55; }
    int warn()   { return dark ? 0xffff9f0a : 0xffb25000; }
    int danger() { return dark ? 0xffff453a : 0xffd70015; }
    int ok()     { return dark ? 0xff30d158 : 0xff248a3d; }

    /** 页面底的受光渐变端点。极淡（≤3%），只为避免大色块"死板"。 */
    int bgTop()    { return dark ? 0xff0a0a0c : 0xfff7f7fa; }
    int bgBottom() { return dark ? 0xff000000 : 0xffeeeff3; }

    /**
     * 阴影色。iOS 分组列表**几乎不用卡片阴影**——层次来自明度差。
     * 这里保留一个极淡的值，只给少量真正需要"浮起"的元素（如卡片流）。
     */
    int shadow() { return dark ? 0x4d000000 : 0x14000000; }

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
