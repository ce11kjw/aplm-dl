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
    static final float R_CARD  = 20f;
    static final float R_CARD_SM = 14f;   // 独立小卡：圆角收一档，20 会显得圆滚滚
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
    public boolean isDark() { return p.dark; }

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

    /**
     * 卡片面。
     *
     * 方案 A：浅色下靠"边缘厚度"而不是阴影。
     * 顶边描白（受光面）、底边描暖灰（背光面），卡片的"厚度"
     * 就出来了 —— 这是纸卡的物理感，比投一层灰框干净得多
     * （v2.18 就是死在投影上）。
     */
    GradientDrawable cardBackground() {
        return glassFace(R_CARD);
    }

    /**
     * 拟态玻璃面（路线 2：高透 + 棱线 + 内描，**不做模糊**）。
     *
     * ═══ 为什么不真做模糊 ═══
     * v2.14~v2.17 用过 RenderEffect 真模糊，被否了两次：
     *   1) 模糊每帧重算，卡片在滚动列表里会持续掉帧
     *   2) Android 12 以下没有 RenderEffect，要维护两套降级
     * 玻璃感其实来自三件**静态**的事，跟模糊无关：
     *
     *   a) 透过率：面孔降到 90%，底下那层暖底会透上来
     *   b) 顶边棱线：模拟受光的上边缘，只亮这一道
     *   c) 内描：卡片内圈一圈极淡白线，模拟玻璃截面
     *
     * 三样都是 drawable 静态属性，所以零性能成本。
     */
    GradientDrawable glassFace(float radiusDp) {
        // a) 透过率。深色不降（深色底透出来只会发灰），浅色 90%。
        int face = p.dark ? p.paper : AppPalette.alpha(p.paper, 0.90f);
        GradientDrawable g = rounded(face, radiusDp);

        // b) 棱线 + 内描合成一道描边。
        //
        // GradientDrawable 只能设一道 stroke，画不了"外亮内淡"两层，
        // 所以这里取一个折中值：比纯白弱、比灰边亮。
        // 真正要两层的话得在 CardBg 那种自绘 View 里做，
        // 但那是宿主浮层才需要的精细度，这里的卡片不值得。
        g.setStroke(Math.max(1, dp(1)),
                p.dark ? 0x1fffffff : 0x59ffffff);
        return g;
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
    /**
     * 激活胶囊底。
     *
     * 原来是把品牌红兑到 12% 透明度 —— 在冷白底上还行，
     * 落到暖白底就变成一块土粉，显脏。
     * 改成不带色相的暖灰：激活态靠文字颜色（brand red）表达，
     * 底色只负责"托一下"，不参与配色。
     */
    GradientDrawable pillBackground() {
        return rounded(p.dark ? 0x1fffffff : 0x0f3d3830, 999f);
    }

    /** 图标底（iOS 设置风格：纯色圆角方块）。 */
    public GradientDrawable iconBackground(int color) {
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
                // 三段：玫红 -> 品牌红 -> 暖砂
                // 浅色下末段用暖砂（#b08d6a）收尾，跟纸底同族；
                // 深色下末段偏冷，避免在近黑底上发脏。
                android.graphics.LinearGradient g = new android.graphics.LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] { p.numTop(), p.accent(), p.glow2() },
                        new float[] { 0f, 0.5f, 1f },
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
     * 背景（v3.3：去掉光晕，改为纯粹的层深）。
     *
     * v3.2 我照搬了 ui/CardBg.java 的"左上径向聚光"，结果在整屏尺度上
     * 糊成一块灰白斑，还盖住了标题——那套参数是给**卡片**用的
     * （半径 1.15 倍卡宽），放大到全屏就变成漏光。
     *
     * 教训：背景是承托，不该有"光源"。它只需要做一件事——
     * 把页面分成上下两段，让视线上重下轻。
     *
     * 现在只剩一层竖直渐变：
     *   顶部比卡片面略亮一点（衬托卡片边界）
     *   底部收到最深（把视线压回内容）
     * 全屏对比度约 12%，只在边缘可见，中间近乎察觉不到。
     */
    static final class PaperBg extends View {
        private final AppPalette p;
        private final Paint paint = new Paint();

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

            // 1) 主渐变。顶 -> 底走完全程，中间不给停顿点，
            //    避免出现 v3.2 那种"上半块明显亮"的断带。
            paint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    p.bgTop(), p.bgBottom(),
                    Shader.TileMode.CLAMP));
            c.drawRect(0f, 0f, w, h, paint);

            // 2) 暖光晕 —— 只在浅色下开。
            //
            // v3.2 那次的教训：径向光晕在深色底上会糊成漏光斑。
            // 根因有两个，这里都避开了：
            //   a) 深色底明度低，一点白就是强对比 → 浅色底才承受得住
            //   b) 半径太小（当时 0.78 屏宽）成了"一颗球"
            //      → 这里放到 1.6 倍屏宽，让它散开成"一片光"而不是一个点
            //   c) 强度从 14/255 降到 10/255
            // 深色下直接跳过，保持 v3.3 那张干净的底。
            if (!p.dark) {
                paint.setShader(new RadialGradient(
                        w * 0.30f, -h * 0.05f, Math.max(1f, w * 1.6f),
                        new int[] {
                                AppPalette.alpha(0xfffff3e2, 0.16f),
                                AppPalette.alpha(0xfffff3e2, 0.05f),
                                0x00000000 },
                        new float[] { 0f, 0.45f, 1f },
                        Shader.TileMode.CLAMP));
                c.drawRect(0f, 0f, w, h, paint);
            }

            paint.setShader(null);
        }
    }
}
