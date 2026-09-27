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
        // v4.5：深色档 bg 不再是纯黑。
        //
        // 原来 bg = #000000。v4.3 修好深浅判据后，走 th.bg 的浮层
        // （设置 / 画质诊断）第一次真正拿到深色，结果整块渲染成纯黑 ——
        // 压在 TikTok 的深色界面（通常 #121212~#1a1a1a）上像挖了个黑洞，
        // 边界反而比浅色时更突兀。
        //
        // 现在 bg 取"比 surface 沉一档"的同族灰（#0f1017）：
        // 卡片 #161823 贴上去仍有明度差，但整块不会再是死黑。
        // 这与独立 App 的 AppPalette 处理一致（bg #0b0c11 / paper #191b26，
        // 两者相差约半档）。
        this.bg         = dark ? 0xff0f1017 : 0xffffffff;
        this.surface    = dark ? 0xff161823 : 0xffffffff;
        this.surfaceAlt = dark ? 0xff1f2229 : 0xfff5f5f7;
        this.hair       = dark ? 0x1affffff : 0x11000000;
        this.text       = dark ? 0xfff4f4f6 : 0xff12121a;
        this.text2      = dark ? 0xffb9bac2 : 0xff53545c;
        this.text3      = dark ? 0xff7f7f88 : 0xff8a8b91;
        this.chip       = dark ? 0x14ffffff : 0x0a000000;
    }

    /**
     * 按指定的深浅构造主题，不读 Configuration。
     *
     * 用于「宿主观感优先」的场景：宿主 DecorView 的实际底色可能与
     * Configuration 的夜间标志不一致（用户给宿主单独设了主题），
     * 此时各弹层应跟随宿主，而不是跟随系统。
     */
    public static Theme forDark(boolean dark) {
        return new Theme(dark);
    }

    /**
     * 从宿主 View 取主题。
     *
     * **这是唯一可靠的入口。** 浮层挂在 TikTok 里时，必须用这个重载：
     * 它交给 PanelKit.isDark() 沿 View 树反推宿主真实底色。
     */
    public static Theme of(View v) {
        if (v == null) return new Theme(true);
        try {
            return new Theme(PanelKit.isDark(v));
        } catch (Throwable t) {
            return new Theme(true);
        }
    }

    /**
     * 从宿主 Activity 取主题。
     *
     * v4.3 修：原来这里读的是系统 uiMode，而 **TikTok 自己的深浅
     * 与系统配置是脱钩的**（TikTok 有独立的主题设置）。所以用户在
     * TikTok 深色模式下点开设置浮层，拿到的却是"浅色" -> 白底。
     *
     * 现象：同一个 TikTok 里，作品信息浮层是深色的（它用
     * PanelKit.isDark(decorView)），设置浮层却是纯白的（用的这个
     * 方法）。同一个宿主、同一时刻、两个浮层两个色，根因就在这里。
     *
     * 现在改成走 decorView 反推，与 VideoInfoSheet 一致。
     */
    public static Theme of(Context c) {
        try {
            if (c instanceof android.app.Activity) {
                View decor = ((android.app.Activity) c).getWindow().getDecorView();
                if (decor != null) return new Theme(PanelKit.isDark(decor));
            }
        } catch (Throwable ignored) { }
        // 非 Activity（比如 Application context）没有宿主 View 可反推，
        // 退回系统判据。这条路径只在没有宿主时走到。
        boolean dark = true;
        try {
            int m = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            dark = m != Configuration.UI_MODE_NIGHT_NO;
        } catch (Throwable ignored) { }
        return new Theme(dark);
    }

    // ================= 尺度（dp / sp 值；用 dp() 换算）=================
    //
    // v4.3：宿主内所有浮层共用这一份。改这里 = 改全部。
    //
    // 圆角：分成三级，不再各处随手写。
    //   卡片（大容器）   20
    //   行 / 小卡        14
    //   胶囊 / 圆点      999
    // 原本还有个 R_SHEET=28 给贴底 sheet 用；v4.2 起弹层统一为居中卡片，
    // 那个尺寸没有用户了，保留常量只为兼容，不要再新增引用。
    public static final float R_CARD = 20f, R_SHEET = 28f, R_ROW = 14f, R_PILL = 999f;

    // 间距：4 的倍数。段间距用 14 / 卡间距用 8，跟独立 App 一致。
    public static final float G_4 = 4f, G_8 = 8f, G_12 = 12f, G_16 = 16f, G_20 = 20f, G_24 = 24f;
    public static final float G_SECTION_TOP = 14f;
    public static final float G_SECTION_BOTTOM = 6f;
    public static final float G_CARD_GAP = 8f;

    // 字体：六档。正文 15 / 次级 13 / 说明 12，是宿主浮层的主力三档。
    public static final float T_DISPLAY = 24f, T_TITLE = 20f, T_HEAD = 17f,
                              T_BODY = 15f, T_CAP = 13f, T_MICRO = 12f;

    public static final float ROW_H = 56f, ROW_H_SWITCH = 60f, ICON = 22f;
    /** 图标块尺寸（与独立 App 的 AppSkin.ICON_SIZE 对齐）。 */
    public static final float ICON_BOX = 28f;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * 卡片底：surface + 1px hairline 描边。
     *
     * v2.00 起外面再包一层 CardBg（v2.01: 表面渐变 + 棱线/内描/底收口），五张悬浮卡统一生效。
     * 内部卡片（SettingsSheet 的分组卡、DownloadPanel 的文件框等）仍用
     * 不带装饰的裸 GradientDrawable —— 套两层阴影会显脏。
     */
    public static GradientDrawable card(Theme t, Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(t.surface);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 0.6f)), t.hair);
        return g;
    }

    /**
     * v2.00/v2.01 悬浮卡底：在裸卡底上叠表面渐变与玻璃棱线。
     *
     * 为什么是装饰器而不是把 Theme.card() 改掉：后者被五处调用，改签名
     * 会散弹式波及；而且内部次级卡片不该有投影。这里让"是不是悬浮卡"
     * 由调用方显式决定。
     */
    public static CardBg floatingCard(Theme t, Context c, int color, float radiusDp) {
        return new CardBg(c, color, radiusDp);
    }

    /** floatingCard 的重载：取当前主题的 surface 作底。 */
    public CardBg floatingCard(Context c, float radiusDp) {
        return floatingCard(this, c, surface, radiusDp);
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

    // ---- v1.86 语义别名：给各 Sheet 统一入口，避免同一色值散落多处 ----

    /** 卡片底（与 surface 同，语义更明确）。 */
    public int cardColor() { return surface; }
    /** 次级卡片底。 */
    public int cardAltColor() { return surfaceAlt; }
    /** 卡片上的主文字。 */
    public int onCard() { return text; }
    /** 卡片上的次级文字。 */
    public int onCardSecond() { return text2; }
    /** 卡片上的弱化文字。 */
    public int onCardThird() { return text3; }
    /** 分隔线。 */
    public int hairColor() { return hair; }

    /**
     * 弹层背景：底部抽屉样式，上方两角圆角、下方直角。
     *
     * 各 Sheet 原先各自 new GradientDrawable 手写圆角，半径与颜色不一致；
     * 统一到这里后改一处即全局生效。
     */
    public GradientDrawable sheetBackground(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        float r = dp(c, R_SHEET);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    /**
     * 卡片背景（全圆角 + hairline 描边）。
     * 与静态 card() 等价，但作为实例方法调用更顺手。
     */
    public GradientDrawable cardBackground(Context c) {
        return card(this, c, R_CARD);
    }

    /** 强调色文字用的画笔色（保持与 ACCENT 同源）。 */
    public int accentColor() { return ACCENT; }
}
