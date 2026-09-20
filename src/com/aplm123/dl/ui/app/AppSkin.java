package com.aplm123.dl.ui.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;

/**
 * 独立 APP 视觉层（v2.19：iOS 语义色 + 工具效率）。
 *
 * ═══ 尺寸体系的来源 ═══
 * 全部对齐 iOS 的实测值，不再自创：
 *   行高 44dp     —— iOS 列表行标准（够点，看得清，不浪费）
 *   外边距 16dp   —— iOS 分组列表左右边距
 *   分组内距 16dp
 *   分组间距 32dp —— iOS 分组之间的呼吸
 *   卡片圆角 16dp —— iOS 的连续圆角观感（24dp 太"气球"）
 *   面板圆角 12dp
 *
 * ═══ 字体（按 HIG 的字阶，全部上提一档）═══
 *   34sp Large Title    页面大标题
 *   17sp Body           列表项主文（iOS 基准，HIG 默认值）
 *   15sp Subheadline    列表项副文
 *   13sp Footnote       分组小标题 / 辅助标签（HIG 底线是 11pt）
 *   28sp Title 2        数据数值
 *
 * ═══ 两个"看不见但要命"的细节 ═══
 *   1. 分隔线**左缩进**：HIG / Material 都要求，相关内容用 inset divider，
 *      全宽分隔线是"内容块边界"的语言，用在同类行之间太重。
 *   2. 滚动边缘淡出（scroll edge effect）：内容滚到栏下柔和淡出，
 *      而不是给工具栏铺实色背景 —— 这是 HIG 现在的明确建议。
 */
public final class AppSkin {

    // ---- 圆角（收窄，24dp 太软）----
    static final float R_CARD  = 16f;
    static final float R_GROUP = 16f;
    static final float R_ROW   = 12f;
    static final float R_ICON  = 7f;

    // ---- 间距（iOS 实测）----
    static final int MARGIN      = 16;
    static final int GROUP_PAD   = 16;
    static final int GROUP_GAP   = 32;
    static final int ROW_H       = 44;
    static final int ICON_SIZE   = 28;

    // ---- 字阶 ----
    static final float T_LARGE   = 34f;
    static final float T_METRIC  = 28f;
    static final float T_ROW     = 17f;
    static final float T_SUB     = 15f;
    static final float T_LABEL   = 13f;

    static final String PREFS = "aplm_app";
    static final String KEY_LIST_MODE = "list_mode";
    static final String MODE_CAROUSEL = "carousel";
    static final String KEY_THEME = "theme_mode";

    private final Context ctx;
    private final AppPalette p;

    public AppSkin(Context ctx) {
        this.ctx = ctx;
        this.p = AppPalette.of(ctx, themePref(ctx));
    }

    private static int themePref(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getInt(KEY_THEME, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    AppPalette palette() { return p; }
    boolean isDark() { return p.dark; }

    // ================= 色 =================

    public int bg()        { return p.bg; }
    public int paper()     { return p.paper; }
    int paperAlt()  { return p.paperAlt; }
    public int accent()    { return p.accent(); }
    public int glow2()     { return p.glow2(); }
    public int numTop()    { return p.numTop(); }
    public int text()      { return p.text; }
    public int textSub()   { return p.text2; }
    public int textDim()   { return p.text3; }
    public int textFaint() { return p.text4; }
    int divider()   { return p.hair; }
    int dividerSoft() { return p.hairSoft; }
    int track()     { return p.chip; }
    public int warn()      { return p.warn(); }
    int danger()    { return p.danger(); }
    public int ok()        { return p.ok(); }

    // ================= 背景 =================

    /** 背景层：实色 + 极淡纵向过渡。整个页面唯一的"装饰"。 */
    View backgroundLayer() { return new PaperBg(ctx, p); }

    // ================= Drawable =================

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dpf(radiusDp));
        return g;
    }

    /** 卡片面（纯白 / 深灰）。 */
    GradientDrawable cardBackground() {
        return rounded(p.paper, R_CARD);
    }

    /** 列表行（不单独成面，直接贴分组容器）。 */
    GradientDrawable rowBackground() {
        return rounded(p.paper, R_ROW);
    }

    /** 分组容器：iOS 分组列表的核心元素（白面 + 16dp 圆角）。 */
    GradientDrawable groupBackground() {
        return rounded(p.paper, R_GROUP);
    }

    /** 强调胶囊。 */
    GradientDrawable pillBackground() {
        return rounded(AppPalette.alpha(p.accent(), 0.12f), 999f);
    }

    /** 图标底（iOS 设置风格：纯色圆角方块）。 */
    GradientDrawable iconBackground(int color) {
        return rounded(color, R_ICON);
    }

    GradientDrawable dividerBackground() { return rounded(p.hair, 1f); }

    /** 指示点：iOS 页控件（不活跃是暗圆点，活跃是强调色圆点）。 */
    GradientDrawable dotBackground(boolean active) {
        return rounded(active ? p.accent()
                : (p.dark ? 0x3dffffff : 0x33000000), 999f);
    }

    StateListDrawable pressable() {
        StateListDrawable s = new StateListDrawable();
        // iOS 列表行按下：面色轻微下沉（向主色偏一点点）
        GradientDrawable pressed = rounded(
                AppPalette.mix(p.paper, p.accent(), p.dark ? 0.16f : 0.05f), R_ROW);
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

    /**
     * iOS 风格行：左图标色块 + 主文 + 可选副文 + 右值 + chevron。
     * 行高 44dp，分隔线左缩进到内容起点。
     */
    void tintSwitch(Switch sw) {
        if (sw == null) return;
        try {
            int on = p.accent();
            int offThumb = p.dark ? 0xff8e8e93 : 0xffffffff;
            int offTrack = p.dark ? 0xff39393d : 0xffe9e9ea;
            sw.setThumbTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ 0xffffffff, offThumb }));
            sw.setTrackTintList(new ColorStateList(
                    new int[][]{ {android.R.attr.state_checked}, {} },
                    new int[]{ on, offTrack }));
        } catch (Throwable ignored) { }
    }

    /**
     * 把文字刷成渐变（横向：numTop -> accent -> glow2）。
     *
     * 只在总览卡的大数字上用。这是全页唯一的"彩色"，
     * 别处用会让强调失效 —— 一页里到处都是重点，就等于没有重点。
     *
     * 用 LinearGradient 做 shader 刷到 Paint 上，而不是逐字上色：
     * 前者颜色在整行数字上连续过渡，后者每个字一块纯色，
     * 放大到 48sp 一眼就能看出断带。
     */
    void gradientText(final android.widget.TextView v) {
        v.post(new Runnable() {
            @Override public void run() {
                int w = v.getWidth();
                if (w <= 0) return;
                android.graphics.LinearGradient g = new android.graphics.LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] { p.numTop(), p.accent(), p.glow2() },
                        new float[] { 0f, 0.55f, 1f },
                        android.graphics.Shader.TileMode.CLAMP);
                v.getPaint().setShader(g);
                v.invalidate();
            }
        });
    }

    // ================= 尺寸 =================

    int dp(int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    float dpf(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    int screenWidth() {
        return ctx.getResources().getDisplayMetrics().widthPixels;
    }

    // ================= 主题 =================

    void setThemeMode(int mode) {
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_THEME, mode).apply();
        } catch (Throwable ignored) { }
    }

    int themeMode() { return themePref(ctx); }

    SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ================= 背景绘制 =================

    /**
     * 页面底：实色 + 极淡纵向过渡。
     * 幅度控制在 3% 以内，肉眼不该"看出渐变"，只该感到不透气。
     */
    /**
     * 背景（v3.2：与宿主浮层同源）。
     *
     * 手法直接对齐 ui/CardBg.java 那套 —— 宿主里的悬浮卡之所以有"厚度"，
     * 靠的不是阴影，是两件事：
     *
     *   1. 竖直微渐变：顶部略亮、底部略暗。
     *      模拟厚玻璃上下表面折射路径不同造成的明度差。
     *      没有这层，半透明面会像一张贴纸。
     *
     *   2. 左上径向聚光：光从左上打过来，受光面提亮。
     *
     * 页面上用同样的手法，且强度只有卡片的几分之一 ——
     * 背景是承托，不是主角。
     */
    static final class PaperBg extends View {
        private final AppPalette p;
        private final Paint paint = new Paint();

        /** 竖直落差：顶亮 / 底暗。比卡片（5%/4%）更轻。 */
        private static final float V_TOP_LIFT = 0.030f;
        private static final float V_BOT_DROP = 0.020f;

        PaperBg(Context ctx, AppPalette palette) {
            super(ctx);
            this.p = palette;
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            int top = AppPalette.shift(p.bgTop(), V_TOP_LIFT);
            int bot = AppPalette.shift(p.bgBottom(), -V_BOT_DROP);

            // 1) 竖直微渐变（0 -> 62% -> 100%，与 CardBg 同节奏）
            paint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[] { top, top, bot },
                    new float[] { 0f, 0.62f, 1f },
                    Shader.TileMode.CLAMP));
            c.drawRect(0f, 0f, w, h, paint);

            // 2) 左上聚光。半径取屏宽 0.78，从左上角散开
            paint.setShader(new RadialGradient(
                    w * 0.22f, h * 0.04f, Math.max(1f, w * 0.78f),
                    new int[] {
                            AppPalette.alpha(0xffffffff, p.dark ? 14 : 0),
                            AppPalette.alpha(0xffffffff, p.dark ? 4 : 0),
                            0x00000000 },
                    new float[] { 0f, 0.5f, 1f },
                    Shader.TileMode.CLAMP));
            c.drawRect(0f, 0f, w, h * 0.55f, paint);

            // 3) 底部收口：越往下越沉，把视线压回内容
            paint.setShader(new LinearGradient(
                    0f, h * 0.6f, 0f, h,
                    0x00000000,
                    AppPalette.alpha(0xff000000, p.dark ? 0.22f : 0.03f),
                    Shader.TileMode.CLAMP));
            c.drawRect(0f, h * 0.6f, w, h, paint);

            paint.setShader(null);
        }
    }
}
