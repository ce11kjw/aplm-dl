package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.Switch;
import android.widget.TextView;

/**
 * 独立 APP 视觉层（v2.14 重写）。
 *
 * 与 v2.06 版本的区别：
 *   - 不再依赖 ui.Theme（宿主内浮层的配色源），改用自带 AppPalette
 *   - 不再有 card() 返回纯白的问题：cardTop/cardBottom 都是带 alpha 的
 *     半透明色，玻璃感来自"透出背景"而不是"画一个白框"
 *   - floatingCard() 不再用 ui.CardBg（那是宿主的径向聚光），
 *     改用本包的 GlassCard
 *
 * 说明：本类只管"取色 + 造常用背景"，具体卡片交给 GlassCard。
 */
final class AppSkin {

    static final float R_CARD = 22f;

    /** 独立 APP 自己的 SharedPreferences（原 Palette.PREFS 迁移至此）。 */
    static final String PREFS = "aplm_app";
    static final String KEY_LIST_MODE = "list_mode";
    static final String MODE_CAROUSEL = "carousel";

    private final Context ctx;
    private final AppPalette p;

    AppSkin(Context ctx) {
        this.ctx = ctx;
        this.p = AppPalette.of(ctx);
    }

    AppPalette palette() { return p; }
    boolean isDark() { return p.dark; }

    // ================= 色 =================

    /** 背景基色（纯色兜底，正常走 GlassBg）。 */
    int bg()      { return p.bgBase(); }
    int card()    { return p.card; }
    int accent()  { return p.accent(); }
    int text()    { return p.text; }
    int textSub() { return p.text2; }
    int textDim() { return p.text3; }
    int divider() { return p.hair; }
    int track()   { return p.chip; }
    int warn()    { return p.warn(); }
    int danger()  { return p.danger(); }

    // ================= 背景 =================

    /** 背景层（要交给 Blur 模糊的那层）。 */
    GlassBg backgroundLayer() { return new GlassBg(ctx, p); }

    // ================= Drawable =================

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

    /** 列表行底：半透明，透出背景。 */
    GradientDrawable rowBackground() {
        return rounded(p.dark ? 0xcc1c1c30 : 0xd0ffffff, 16f);
    }

    /** 强调胶囊。 */
    GradientDrawable pillBackground() {
        return rounded(AppPalette.alpha(p.accent(), 0.16f), 999f);
    }

    GradientDrawable dividerBackground() { return rounded(p.hair, 1f); }

    GradientDrawable barBackground(int color) { return rounded(color, 3f); }

    /** 状态点等小圆点。 */
    GradientDrawable dotBackground(boolean active) {
        return rounded(active ? p.accent()
                : (p.dark ? 0x40ffffff : 0x33000000), 999f);
    }

    StateListDrawable pressable() {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable pressed = rounded(
                AppPalette.mix(p.card, p.accent(), p.dark ? 0.22f : 0.10f), 16f);
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, rowBackground());
        return s;
    }

    // ================= 控件 =================

    TextView title(String text, boolean bold, int sizeSp) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(sizeSp);
        v.setTextColor(p.text);
        v.setTypeface(android.graphics.Typeface.DEFAULT,
                bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    void tintSwitch(Switch sw) {
        if (sw == null) return;
        try {
            int on = p.accent();
            int onTrack = AppPalette.mix(p.accent(), 0xffffffff, 0.5f);
            int offThumb = AppPalette.mix(p.chip, 0xffffffff, 0.4f);
            sw.setThumbTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ on, offThumb }));
            sw.setTrackTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ AppPalette.alpha(onTrack, 0.7f), p.chip }));
        } catch (Throwable ignored) { }
    }

    // ================= 尺寸 =================

    int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    float dpf(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    // ================= 存储 =================

    SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
