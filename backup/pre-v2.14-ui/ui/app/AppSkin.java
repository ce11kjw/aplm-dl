package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.Switch;
import android.widget.TextView;

import com.aplm123.dl.ui.CardBg;
import com.aplm123.dl.ui.Theme;


/**
 * v2.06 独立 APP 的视觉层。
 *
 * 为什么要这个类：
 *   v2.05 及以前，独立 APP 走 Palette（深蓝 #0d1622 + 薄荷绿 #45d6a8），
 *   宿主内浮层走 Theme（抖音红 #fe2c55）。两套配色 + 两套卡片底 + 两种
 *   控件风格，同一个模块的两个入口看起来像两个 App。
 *
 *   用户要求（v2.06）：「两个入口视觉完全一致」。
 *
 * 做法：
 *   不把 Palette 的常量值直接改成 Theme 的值 —— 那样只统一了色号，
 *   卡片底（CardView 原生阴影 vs CardBg 径向聚光）、开关（原生紫 vs
 *   染色）、动效（无 vs Motion）仍然分裂。
 *   这里把「取色 + 造背景 + 造控件」全部改由 Theme 派生，MainActivity
 *   只跟 AppSkin 打交道，不再有第二套配色常量。
 */
final class AppSkin {

    /** 卡片圆角。与宿主内浮层的 Theme.R_CARD 对齐。 */
    static final float R_CARD = Theme.R_CARD;

    private final Theme t;
    private final Context ctx;

    AppSkin(Context ctx) {
        this.ctx = ctx;
        this.t = Theme.of(ctx);
    }

    /**
     * 背景基色（单色兜底）。
     *
     * v2.12：真正的背景改用 GlassBg（渐变 + 主色渗透），这里只作为
     * 退路 —— GlassBg 构造失败或某些容器需要纯色时用。
     */
    int bg()        { return t.bg; }

    /** v2.12：玻璃拟态背景。铺在 Activity 根容器上，卡片半透明透出它。 */
    GlassBg glassBg() { return new GlassBg(ctx, t.dark); }

    /** 当前主题是否深色 —— 卡片透明度、阴影强度等都跟着它走。 */
    boolean isDark() { return t.dark; }
    /**
     * 卡片基色。
     *
     * v2.12：玻璃拟态下这个值不再是"卡片最终颜色"，而是玻璃里混的
     * 那层色 —— CardBg 会以 0.58/0.62 的不透明度把它叠在 GlassBg 上，
     * 背景透上来的部分才让卡片"是玻璃"。
     *
     * 所以这里取的是「比背景亮一档的中性色」：深色下 #1c1c34（比
     * GlassBg 基色 #141428 亮），浅色下纯白（比 #f2f2f7 亮）。
     * 玻璃在暗背景上应该显得更亮，这是正确的物理直觉。
     */
    int card()      { return t.dark ? 0xff1c1c34 : 0xffffffff; }
    int accent()    { return Theme.ACCENT; }
    int text()      { return t.text; }
    int textSub()   { return t.text2; }
    int textDim()   { return t.text3; }
    int divider()   { return t.hair; }
    int track()     { return t.chip; }
    int warn()      { return Theme.WARNING; }
    int danger()    { return Theme.DANGER; }

    int cardHi() { return mix(card(), accent(), 0.18f); }

    static int mix(int a, int b, float k) {
        float f = k < 0f ? 0f : (k > 1f ? 1f : k);
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        int r = (int) (ar + (br - ar) * f);
        int g = (int) (ag + (bg - ag) * f);
        int bl = (int) (ab + (bb - ab) * f);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }

    static double luminance(int c) {
        return (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0;
    }

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dpf(radiusDp));
        return g;
    }

    GradientDrawable rounded(int color, float radiusDp, Integer stroke, int strokePx) {
        GradientDrawable g = rounded(color, radiusDp);
        if (stroke != null) g.setStroke(strokePx, stroke.intValue());
        return g;
    }

    GradientDrawable cardBackground() { return rounded(card(), R_CARD); }

    GradientDrawable highlightBackground() {
        return rounded(cardHi(), R_CARD, Integer.valueOf(accent()), dp(1));
    }

    GradientDrawable pillBackground() {
        return rounded(mix(card(), accent(), 0.18f), 999f);
    }

    GradientDrawable dividerBackground() { return rounded(divider(), 1f); }

    GradientDrawable tintedBackground(int color) {
        return rounded(mix(card(), color, 0.25f), 14f, Integer.valueOf(color), dp(1));
    }

    GradientDrawable barBackground(int color) { return rounded(color, 3f); }

    /** 悬浮卡底：径向聚光玻璃。宿主内五张卡用的是同一个 CardBg。 */
    CardBg floatingCard() { return new CardBg(ctx, card(), R_CARD); }

    StateListDrawable pressable() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, highlightBackground());
        s.addState(new int[]{}, cardBackground());
        return s;
    }

    TextView title(String text, boolean bold, int sizeSp) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(sizeSp);
        v.setTextColor(text());
        v.setTypeface(android.graphics.Typeface.DEFAULT,
                bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    TextView body(String text, int sizeSp, int color, Integer background, boolean center) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(sizeSp);
        if (background != null) {
            v.setBackground(rounded(background.intValue(), 10f));
            v.setTextColor(luminance(background.intValue()) > 0.5 ? Color.BLACK : text());
            int pad = dp(8);
            v.setPadding(pad, dp(4), pad, dp(4));
        } else {
            v.setTextColor(color);
        }
        if (center) v.setGravity(Gravity.CENTER);
        return v;
    }

    /**
     * 染色开关。
     *
     * 这是图2 里那个紫色开关的来源修复 —— 原生 android.widget.Switch
     * 的 thumb/track 吃主题 colorPrimary，独立 APP 没覆盖，于是显示
     * Material 默认紫。这里显式染色到 accent。
     *
     * 开态轨道用 accent 掺白：直接拿 accent 当轨道色时，深色主题下
     * 拇指（白）与轨道（红）对比过强，掺白后接近 iOS 开关观感。
     */
    void tintSwitch(Switch sw) {
        if (sw == null) return;
        try {
            int on = accent();
            int onTrack = mix(accent(), 0xffffffff, 0.55f);
            int offThumb = mix(track(), 0xffffffff, 0.35f);
            sw.setThumbTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ on, offThumb }));
            sw.setTrackTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ onTrack, track() }));
        } catch (Throwable ignored) {
            // 极老版本没有 tint API，保持原生 —— 观感降级不影响功能
        }
    }

    int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    float dpf(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    Theme theme() { return t; }
}
