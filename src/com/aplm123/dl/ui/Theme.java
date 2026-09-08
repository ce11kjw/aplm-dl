package com.aplm123.dl.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;

/**
 * 设计令牌 —— 宿主内的浮层与独立 APP 共用一套。
 *
 * 为什么不引库：构建链是 aapt2 + javac + d8，没有 Gradle/Compose，
 * Material 组件库与各家 Compose 设计系统都用不上。所以把 M3 / LibChecker /
 * Asgard 那些库的**规格**抄成常量，组件全部自绘。
 *
 * 层次用 1px hairline + 极轻 tint 表达，不用阴影（宿主浮层阴影不可靠）。
 */
public final class Theme {

    /** 强调色：TikTok 红。深浅两套同值，保证与宿主视觉同源。 */
    public static final int ACCENT   = 0xfffe2c55;
    public static final int SUCCESS  = 0xff16a34a;
    public static final int WARNING  = 0xffd97706;
    public static final int DANGER   = 0xffe11d48;

    public final boolean dark;
    public final int bg, surface, surfaceAlt, hair, text, text2, text3, chip;

    private Theme(boolean dark) {
        this.dark = dark;
        this.bg         = dark ? 0xff000000 : 0xffffffff;
        this.surface    = dark ? 0xff161823 : 0xffffffff;
        this.surfaceAlt = dark ? 0xff1f2229 : 0xfff5f5f7;
        this.hair       = dark ? 0x1affffff : 0x11000000;
        this.text       = dark ? 0xfff4f4f6 : 0xff12121a;
        this.text2      = dark ? 0xffb9bac2 : 0xff53545c;
        this.text3      = dark ? 0xff7f7f88 : 0xff8a8b91;
        this.chip       = dark ? 0x14ffffff : 0x0a000000;
    }

    public static Theme of(View v) { return of(v == null ? null : v.getContext()); }

    public static Theme of(Context c) {
        boolean dark = true;
        try {
            int m = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            dark = m != Configuration.UI_MODE_NIGHT_NO;
        } catch (Throwable ignored) { }
        return new Theme(dark);
    }

    // ---- 尺度（dp 值；用 dp() 换算）----
    public static final float R_CARD = 20f, R_SHEET = 28f, R_ROW = 14f, R_PILL = 999f;
    public static final float G_4 = 4f, G_8 = 8f, G_12 = 12f, G_16 = 16f, G_20 = 20f, G_24 = 24f;
    public static final float T_DISPLAY = 24f, T_TITLE = 20f, T_HEAD = 17f,
                              T_BODY = 15f, T_CAP = 13f, T_MICRO = 12f;
    public static final float ROW_H = 56f, ROW_H_SWITCH = 60f, ICON = 22f;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 卡片底：surface + 1px hairline 描边（代替阴影）。 */
    public static GradientDrawable card(Theme t, Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(t.surface);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 0.6f)), t.hair);
        return g;
    }

    /** 圆形图标底（浅灰/深灰，与原生面板同色感）。 */
    public static GradientDrawable disc(Theme t, Context c, int color, float alpha) {
        int a = Math.round(255 * alpha) << 24;
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00ffffff) | a);
        g.setCornerRadius(dp(c, R_PILL));
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
}
