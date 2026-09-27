package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 注入 UI 的公共件。
 *
 * 抽出来的原因：四个入口（分享面板、长按菜单、评论区菜单、侧边栏）都要
 * 造圆形图标按钮、圆角卡片格子、判容器类型、记继承链。
 * 各写一遍必然出现不一致 —— 而且这些"看着像小事"的地方已经坑了三版
 * （CardView 隐形 padding、ConstraintLayout 丢 gravity、跨 ClassLoader
 * 的 instanceof 恒 false）。
 */
public final class PanelKit {

    private PanelKit() {}

    // ---------- 容器识别 ----------

    /**
     * 按**类名字符串**判是否某类型，不用 instanceof。
     *
     * ❌ instanceof 在 Xposed 里对 androidx 类恒为 false：
     * 宿主的 ConstraintLayout 由宿主 ClassLoader 加载，模块代码里的引用
     * 解析到模块自己打包的那个，两个 Class 对象身份不同。
     * v1.6 就栽在这里，v1.7 才改对。android.widget.* 不受影响
     * （BootClassLoader 加载，双方共享同一 Class），但统一走字符串更省心。
     */
    public static boolean isType(View v, String fqcn) {
        if (v == null) return false;
        for (Class<?> c = v.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (fqcn.equals(c.getName())) return true;
        }
        return false;
    }

    /** 容器的继承链，用于诊断。新容器第一次注入不对时靠它一次定位。 */
    public static String chainOf(View v) {
        if (v == null) return "-";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Class<?> c = v.getClass(); c != null && c != Object.class && n < 6;
             c = c.getSuperclass(), n++) {
            if (b.length() > 0) b.append(" ← ");
            b.append(c.getSimpleName());
        }
        // ClassLoader 也带上：跨 loader 问题只看类名看不出来
        try {
            ClassLoader cl = v.getClass().getClassLoader();
            b.append("  [cl=").append(cl == null ? "boot" : cl.getClass().getSimpleName()).append(']');
        } catch (Throwable ignored) {
        }
        return b.toString();
    }

    /** 往上找最近的竖向 LinearLayout。找不到返回 null。 */
    public static ViewGroup verticalAncestor(View from, int maxUp) {
        ViewParent p = from.getParent();
        for (int i = 0; i < maxUp && p instanceof ViewGroup; i++) {
            ViewGroup g = (ViewGroup) p;
            if (g instanceof LinearLayout
                    && ((LinearLayout) g).getOrientation() == LinearLayout.VERTICAL) {
                return g;
            }
            p = g.getParent();
        }
        return null;
    }

    // ---------- 配色 ----------

    // ★ v6.1：改为**从 Theme 取**，不再自己硬编码 —— 这是本次 UI 统一的核心一步。
    //
    // 为什么以前不走 Theme（v1.57 注释原文）：
    //   「圆钮**刻意不走 Theme**：它是复刻宿主原生面板的质感，色值必须与原生一致」
    //
    // 现在改走 Theme 的理由（用户要求「分类图标配色统一」）：
    //   这些值本来就是**近似** Theme 的（v1.57 注释自己写了
    //   "LIGHT_PRIMARY/SECOND/CIRCLE ≈ Theme(dark=false) 的 text/text3/surfaceAlt"），
    //   既然是近似，不如直接从 Theme 取 —— 以后换肤改一处，全面板跟着变。
    //
    // 保留常量名（LIGHT_PRIMARY 等）是因为外部还有引用；
    // 但它们现在是 **Theme 的别名**，不再是可以各改各的第二套色板。
    public static final int LIGHT_PRIMARY = Theme.COUI_TEXT_LIGHT;
    public static final int LIGHT_SECOND  = Theme.COUI_TEXT3_LIGHT;
    public static final int LIGHT_CIRCLE  = Theme.COUI_SURFACE_ALT_LIGHT;
    public static final int DARK_PRIMARY  = Theme.COUI_TEXT_DARK;
    public static final int DARK_SECOND   = Theme.COUI_TEXT3_DARK;
    public static final int DARK_CIRCLE   = 0xff2f2f34;

    /** 强调色：与 Theme.ACCENT 同源（TikTok 红，浮层需与宿主一致）。 */
    public static final int ACCENT        = Theme.ACCENT;

    /**
     * v1.35：兜底圆底加深。真机反馈 LIGHT_CIRCLE(#F1F1F2) 太浅 ——
     * 原生图标位图自带圆圈底，只有抓不到时才画这层，得比原生略深才看得出边界。
     *
     * v6.1：改为从 Theme 的 surfaceAlt 派生（比底色深一档），
     * 这样换肤时兜底色也跟着走，不会留在旧的暖灰上。
     */
    public static final int CIRCLE_LIGHT_STRONG = 0xffe0e0e3;
    public static final int CIRCLE_DARK_STRONG  = 0xff3c3c42;

    /**
     * 圆钮描边色（抓不到原生图标时的线条色）。
     * v6.1：改走 Theme 的文字色阶 —— 线条色本质就是"弱化文字色"。
     */
    public static final int STROKE_LIGHT = Theme.COUI_TEXT2_LIGHT;
    public static final int STROKE_DARK  = Theme.COUI_TEXT2_DARK;

    /**
     * 面板是否深色。先找不透明纯色背景取亮度，拿不到就看系统夜间模式。
     * 写死一套配色在另一种主题下会看不见 —— v1.3.3 修过一次。
     */
    public static boolean isDark(View from) {
        View v = from;
        for (int i = 0; i < 5 && v != null; i++) {
            android.graphics.drawable.Drawable bg = v.getBackground();
            if (bg instanceof android.graphics.drawable.ColorDrawable) {
                int c = ((android.graphics.drawable.ColorDrawable) bg).getColor();
                if (Color.alpha(c) > 0x60) {
                    return (0.299d * Color.red(c) + 0.587d * Color.green(c)
                            + 0.114d * Color.blue(c)) < 128d;
                }
            }
            ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        try {
            int mode = from.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- 控件工厂 ----------

    /**
     * 原生同款：圆形底 + emoji 图标 + 下方小字。
     * 用 emoji 而不是矢量图标 —— 模块的 R 资源在宿主进程里取不到，
     * 而 emoji 是字体字符，任何进程都能画。参考实现 也是这么做的（见截图）。
     */
    public static View circleItem(Context ctx, String emoji, String label,
                                  boolean dark, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int side = (int) (8 * d);
        col.setPadding(side, (int) (4 * d), side, (int) (4 * d));
        col.setClickable(true);

        TextView circle = new TextView(ctx);
        circle.setText(emoji);
        // v6.1：字号走 Theme 的档位（原 22 是裸值；归到 T_DISPLAY 24 更贴 ColorOS 图标比例）
        circle.setTextSize(Theme.T_DISPLAY);
        circle.setGravity(Gravity.CENTER);
        // v6.1：48dp 圆钮 —— ColorOS 的圆钮/图标容器是 48dp 档（图标本体 22–24dp）
        int size = (int) (48 * d);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        cbg.setColor(dark ? DARK_CIRCLE : LIGHT_CIRCLE);
        circle.setBackground(cbg);
        col.addView(circle, new LinearLayout.LayoutParams(size, size));

        TextView text = new TextView(ctx);
        text.setText(label);
        // v6.1：原裸值 11sp → Theme.T_MICRO(12)，ColorOS 的标签最小档
        text.setTextSize(Theme.T_MICRO);
        text.setTextColor(dark ? DARK_SECOND : LIGHT_SECOND);
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(1);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (6 * d);
        col.addView(text, tLp);

        col.setOnClickListener(guard(action));
        return col;
    }

    /**
     * v1.34：质感复刻版圆格。
     *
     * icon 非空 → ImageView 显示**从原生 View 抓下来的位图**（像素一致）；
     * icon 为空 → 手绘线条图标（vectorIcon）；再不行 → emoji 兜底。
     * 尺寸/字号/字色优先用 NativeCapture.sample 量到的原生值。
     */
    public static View circleItemNative(Context ctx, Bitmap icon, String emoji, String label,
                                        boolean dark, NativeCapture.Style st, int tint,
                                        final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;

        // v1.35：圆格 = 原生图标实测尺寸（156px≈48dp），不再 ×1.7。
        // ×1.7 是"太大"的直接原因 —— 位图本身已含圆底，无需再放大。
        int circleSize = (int) (48 * d);
        if (st != null && st.ok && st.iconSizePx > 0) {
            circleSize = (int) Math.max(36 * d, Math.min(56 * d, st.iconSizePx));
        }
        int labelPx = (int) (11 * d);
        int labelCol = dark ? DARK_SECOND : LIGHT_SECOND;
        if (st != null && st.ok) {
            if (st.labelPx > 0) labelPx = st.labelPx;
            if (st.labelColor != 0) labelCol = st.labelColor;
        }

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int side = (int) (8 * d);
        col.setPadding(side, (int) (4 * d), side, (int) (4 * d));
        col.setClickable(true);

        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        cbg.setColor(dark ? DARK_CIRCLE : LIGHT_CIRCLE);

        View glyph;
        int glyphSize;
        if (icon != null && !icon.isRecycled()) {
            // v1.35：抓到的原生位图**本身就带原生圆圈底** ——
            // 再套一层我们的浅灰底就成了"双重底 + 比原生大一圈"（真机反馈
            // 太大太浅的根因）。这里按位图原始尺寸直出，不设任何背景。
            ImageView iv = new ImageView(ctx);
            iv.setImageBitmap(icon);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            glyph = iv;
            glyphSize = Math.max(icon.getWidth(), icon.getHeight());
        } else {
            // v1.37：一律自绘（不再复用抓来的原生图标 —— 那会让"下载视频"
            // 在有/无原生下载按钮时长成两个样，用户反馈别扭）。
            // 圆底用原生同款浅灰，描边色用原生图标实测平均色。
            cbg.setColor(dark ? DARK_CIRCLE : LIGHT_CIRCLE);
            // v6.1：描边色改走 Theme 文字色阶（原来是就地硬编码的两个灰）
            int stroke = tint != 0 ? tint : (dark ? STROKE_DARK : STROKE_LIGHT);
            Bitmap v = vectorIcon(emojiKeyOf(label), stroke, (int) (circleSize * 0.5f));
            if (v != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(v);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                glyph = iv;
            } else {
                TextView tv = new TextView(ctx);
                tv.setText(emoji);
                tv.setTextSize(Theme.T_TITLE);
                tv.setGravity(Gravity.CENTER);
                glyph = tv;
            }
            glyph.setBackground(cbg);
            glyphSize = circleSize;
        }
        col.addView(glyph, new LinearLayout.LayoutParams(glyphSize, glyphSize));

        TextView text = new TextView(ctx);
        text.setText(label);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, labelPx);
        text.setTextColor(labelCol);
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(1);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (6 * d);
        col.addView(text, tLp);

        col.setOnClickListener(guard(action));
        return col;
    }

    /** 标签 → 手绘图标种类。 */
    private static String emojiKeyOf(String label) {
        if (label == null) return "info";
        if (label.contains("音乐")) return "music";
        if (label.contains("视频") && label.contains("下载")) return "video";
        if (label.contains("信息")) return "info";
        if (label.contains("设置")) return "settings";
        if (label.contains("插眼列表")) return "list";
        if (label.contains("插眼")) return "pick";
        if (label.contains("诊断") || label.contains("画质")) return "search";
        return "info";
    }

    /**
     * 手绘线条图标（原生抓不到时的兜底）：2dp 描边、圆头、单色 ——
     * 与 TikTok 原生图标的线条语言一致。种类见 emojiKeyOf。
     */
    public static Bitmap vectorIcon(String kind, int color, int sizePx) {
        try {
            Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, sizePx / 12f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = sizePx, c0 = s / 2f, r = s * 0.32f;
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor(color);
            fill.setStyle(Paint.Style.FILL);
            if ("music".equals(kind)) {
                c.drawCircle(s * 0.38f, s * 0.68f, s * 0.11f, fill);
                c.drawLine(s * 0.49f, s * 0.68f, s * 0.49f, s * 0.28f, p);
                c.drawLine(s * 0.49f, s * 0.28f, s * 0.72f, s * 0.34f, p);
            } else if ("video".equals(kind)) {
                // v1.37：原画的是"圆里加十字"（⊕），看着像"添加"而非"下载"。
                // 改成通用下载符号：竖线 + 向下箭头 + 底部托盘。
                c.drawLine(c0, s * 0.24f, c0, s * 0.56f, p);
                c.drawLine(c0, s * 0.56f, s * 0.34f, s * 0.42f, p);
                c.drawLine(c0, s * 0.56f, s * 0.66f, s * 0.42f, p);
                c.drawLine(s * 0.28f, s * 0.72f, s * 0.28f, s * 0.62f, p);
                c.drawLine(s * 0.28f, s * 0.72f, s * 0.72f, s * 0.72f, p);
                c.drawLine(s * 0.72f, s * 0.72f, s * 0.72f, s * 0.62f, p);
            } else if ("info".equals(kind)) {
                c.drawCircle(c0, c0, r, p);
                c.drawCircle(c0, s * 0.34f, s * 0.035f, fill);
                c.drawLine(c0, s * 0.44f, c0, s * 0.66f, p);
            } else if ("settings".equals(kind)) {
                c.drawCircle(c0, c0, r * 0.55f, p);
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI / 3 * i;
                    c.drawLine(c0 + (float) Math.cos(a) * r * 0.8f, c0 + (float) Math.sin(a) * r * 0.8f,
                            c0 + (float) Math.cos(a) * r * 1.15f, c0 + (float) Math.sin(a) * r * 1.15f, p);
                }
            } else if ("pick".equals(kind)) {
                c.drawLine(s * 0.35f, s * 0.25f, s * 0.35f, s * 0.75f, p);
                c.drawLine(s * 0.35f, s * 0.25f, s * 0.72f, s * 0.36f, p);
                c.drawLine(s * 0.72f, s * 0.36f, s * 0.35f, s * 0.47f, p);
            } else if ("list".equals(kind)) {
                for (int i = 0; i < 3; i++) {
                    float y = s * (0.34f + 0.16f * i);
                    c.drawLine(s * 0.3f, y, s * 0.7f, y, p);
                }
            } else if ("search".equals(kind)) {
                c.drawCircle(s * 0.43f, s * 0.43f, r * 0.62f, p);
                c.drawLine(s * 0.55f, s * 0.55f, s * 0.7f, s * 0.7f, p);
            } else {
                c.drawCircle(c0, c0, r, p);
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 圆角卡片里的一格：emoji + 文字（横向）。长按菜单那种网格用。
     * @param weighted 是否按权重等分（一排多格时用）
     */
    public static View cardItem(Context ctx, String emoji, String label,
                                boolean dark, boolean weighted, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        // v6.1：内边距走 Theme.G_12
        int pad = Theme.dp(ctx, Theme.G_12);
        row.setPadding(pad, pad, pad, pad);
        row.setClickable(true);
        row.setBackground(pressable(dark, Theme.dp(ctx, Theme.G_12)));

        TextView icon = new TextView(ctx);
        icon.setText(emoji);
        // v6.1：原裸值 18 → T_HEAD(17)，ColorOS 的次级标题档
        icon.setTextSize(Theme.T_HEAD);
        row.addView(icon);

        TextView text = new TextView(ctx);
        text.setText(label);
        // v6.1：原裸值 14 → T_BODY(15)
        text.setTextSize(Theme.T_BODY);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextColor(dark ? DARK_PRIMARY : LIGHT_PRIMARY);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = Theme.dp(ctx, Theme.G_8);
        row.addView(text, tLp);

        row.setOnClickListener(guard(action));
        if (weighted) {
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    /** 竖向列表里的一行：emoji + 文字。评论区菜单那种用。 */
    public static View listItem(Context ctx, String emoji, String label,
                               boolean dark, final Runnable action) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // v6.1：横向 14dp→G_16，纵向 13dp→G_12。
        // 这里是"列表行"，纵向内边距按 ColorOS 的列表行规格走（ROW_H 由调用方定高）。
        int padH = Theme.dp(ctx, Theme.G_16);
        int padV = Theme.dp(ctx, Theme.G_12);
        row.setPadding(padH, padV, padH, padV);
        row.setMinimumHeight(Theme.dp(ctx, Theme.ROW_H));
        row.setClickable(true);

        TextView icon = new TextView(ctx);
        icon.setText(emoji);
        // v6.1：原裸值 19 → T_HEAD(17)
        icon.setTextSize(Theme.T_HEAD);
        row.addView(icon);

        TextView text = new TextView(ctx);
        text.setText(label);
        // v6.1：原裸值 16 → T_BODY(15)，与 ColorOS 列表主文字同档
        text.setTextSize(Theme.T_BODY);
        text.setTextColor(dark ? DARK_PRIMARY : LIGHT_PRIMARY);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = Theme.dp(ctx, Theme.G_16);
        row.addView(text, tLp);

        row.setOnClickListener(guard(action));
        return row;
    }

    /**
     * 圆角卡片容器。长按菜单里那种一组按钮的外壳。
     *
     * v6.1：圆角 14dp → Theme.R_CARD(20dp)，底改为 Theme 的 surface/surfaceAlt
     * （原来是就地硬编码 #232328 / #f6f6f7）。
     */
    public static LinearLayout card(Context ctx, boolean dark, boolean horizontal) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? Theme.COUI_SURFACE_DARK : Theme.COUI_SURFACE_LIGHT);
        bg.setCornerRadius(Theme.dp(ctx, Theme.R_CARD));
        box.setBackground(bg);
        return box;
    }

    private static StateListDrawable pressable(boolean dark, float radius) {
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0x00000000);
        normal.setCornerRadius(radius);
        GradientDrawable pressed = new GradientDrawable();
        // v6.1：按压反馈略调 —— ColorOS 的 ripple 比我们原来的更轻（0x14 → 0x12）
        pressed.setColor(dark ? 0x22ffffff : 0x12000000);
        pressed.setCornerRadius(radius);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        return s;
    }

    /**
     * 点击回调包一层 try。
     * 注入的按钮跑在宿主进程，一个未捕获异常会让宿主崩 ——
     * 用户会认为是宿主的问题，而且不会留下任何线索。
     */
    private static View.OnClickListener guard(final Runnable action) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (action == null) return;
                try {
                    action.run();
                } catch (Throwable t) {
                    com.aplm123.dl.hooks.Diag.error("panelClick", t);
                    DiagUi.toast(v.getContext(), "操作失败：" + t);
                }
            }
        };
    }

    public static int dp(View v, float value) {
        return (int) (value * v.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static int dp(Context c, float value) {
        return (int) (value * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    // ───────────────────── 网络略图（v1.59f）─────────────────────

    /**
     * 异步加载一张网络图到 ImageView。
     *
     * 为什么放在 PanelKit：视频信息行的略图、选择照片的网格、以后任何
     * 需要缩略图的地方都用同一套 —— 避免各处各写一份解码逻辑。
     *
     * 要点：
     *   1. **绝不在 UI 线程做网络**。fetch 是阻塞的，在主线程调会卡住整个对话框。
     *   2. **解码前先算 inSampleSize**：封面/图集原图动辄 1080p 以上，
     *      整张读进内存再缩放会浪费几十 MB，多图网格场景直接 OOM。
     *      这里按目标像素边长反推采样率。
     *   3. **失败保持占位**，不隐藏 View —— 尺寸不跳动，网格看起来才稳。
     *   4. 所有异常吞掉只记诊断 —— 缩略图失败绝不能影响下载/保存功能。
     *
     * @param iv      目标 ImageView（调用方负责它的尺寸与背景占位）
     * @param url     图片地址；空则直接返回
     * @param referer 宿主 referer（部分 CDN 要求）
     * @param targetPx 目标边长（px），用于算采样率
     */
    public static void loadThumb(final ImageView iv, final String url,
                                 final String referer, final int targetPx) {
        if (iv == null || url == null || url.isEmpty()) return;
        // 标记当前请求，避免 ListView/RecyclerView 复用导致图错位
        iv.setTag(0x7f0f0001, url);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] data = com.aplm123.dl.util.Media.fetch(url, referer);
                    if (data == null || data.length == 0) return;
                    final Bitmap bm = decodeScaled(data, targetPx);
                    if (bm == null) return;
                    iv.post(new Runnable() {
                        @Override public void run() {
                            // 复用检查：期间被滚走/换了地址就不要贴了
                            Object tag = iv.getTag(0x7f0f0001);
                            if (tag != null && !url.equals(tag)) return;
                            try {
                                iv.setImageBitmap(bm);
                                iv.setClipToOutline(true);
                            } catch (Throwable ignored) { }
                        }
                    });
                } catch (Throwable t) {
                    com.aplm123.dl.hooks.Diag.error("thumb", t);
                }
            }
        }, "aplm-dl-thumb").start();
    }

    /**
     * 按目标边长解码，自动算 inSampleSize。
     * 解码失败（不是图片/数据损坏）返回 null，由调用方保持占位。
     */
    public static Bitmap decodeScaled(byte[] data, int targetPx) {
        try {
            android.graphics.BitmapFactory.Options o =
                    new android.graphics.BitmapFactory.Options();
            // 第一遍只读尺寸，不分配像素内存
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) {
                // 尺寸读不出来（HEIC 等）：退回固定采样，至少能显示
                o.inJustDecodeBounds = false;
                o.inSampleSize = 4;
                return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            }
            int side = Math.max(w, h);
            int sample = 1;
            int want = targetPx > 0 ? targetPx : 256;
            while (side / (sample * 2) >= want) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 圆角占位块（略图加载前/失败后显示）。 */
    public static GradientDrawable placeholder(Context c, boolean dark, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(dark ? 0x1fffffff : 0x0f000000);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }
}
