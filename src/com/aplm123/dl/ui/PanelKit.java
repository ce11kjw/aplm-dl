package com.aplm123.dl.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.app.Activity;
import android.app.Dialog;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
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

    /**
     * v1.24 跨 hook 去重。v1.23 的 claimWindow 永久认领是**错误设计**：
     * 认领发生在面板判定之前，主窗口 DecorView 被认领后，同窗口内
     * 后续面板（TikTok 的弹窗并非都是独立 window）全部让位 ——
     * 真机日志：分享面板检测 0 次、长按命中 0 次、让位 1848 次，按钮全没了。
     *
     * 改为查标记视图：同一 root 下已有注入内容（任意 hook 的）就不再插。
     * 面板关闭视图销毁，findViewWithTag 自然失效，下次打开能重新注入 ——
     * 没有永久占坑的问题。两个 hook 共用同一个 TAG。
     */
    public static final String INJECTED_TAG = "aplm-dl-injected";

    /**
     * 模块自有弹窗标记（v1.26）。诊断卡/视频信息/画质诊断/下载卡的根 View
     * 都打这个 tag，三个面板 hook 的 alreadyInjected 会连带检查 ——
     * 物理性排除"诊断卡上出现下载按钮"这类误注入（词表永远可能被
     * 卡内文本偶然凑中，标记是唯一可靠排除源）。
     */
    public static final String OWN_TAG = "aplm-dl-own";

    /** 该窗口是否已被任一 hook 注入过，或是模块自有弹窗（视图还在才有效）。 */
    public static boolean alreadyInjected(View root) {
        if (root == null) return false;
        return root.findViewWithTag(INJECTED_TAG) != null
                || root.findViewWithTag(OWN_TAG) != null;
    }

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

    public static final int LIGHT_PRIMARY = 0xff161823;
    public static final int LIGHT_SECOND  = 0xff8a8b91;
    public static final int LIGHT_CIRCLE  = 0xfff1f1f2;
    public static final int DARK_PRIMARY  = 0xffe8e8ec;
    public static final int DARK_SECOND   = 0xff9a9aa2;
    public static final int DARK_CIRCLE   = 0xff2f2f34;
    public static final int ACCENT        = 0xfffe2c55;

    /**
     * 统一调色板。v1.16 起所有面板走这一份，不再各写各的。
     * 0 卡底 1 标题 2 正文 3 次要 4 分隔 5 强调。
     * 深浅切换以 PanelKit.isDark 为准。
     */
    public static int[] palette(boolean dark) {
        return dark
            ? new int[]{0xff1f1f24, 0xffe8e8ec, 0xffb9bac2, 0xff9a9aa2, 0x1fffffff, ACCENT}
            : new int[]{0xffffffff, 0xff161823, 0xff53545c, 0xff8a8b91, 0x14000000, ACCENT};
    }

    /**
     * 统一悬浮 Dialog：居中或贴底、背景压暗、86% 屏宽、窗口透明（圆角由内容画）。
     * 返回未 show 的 Dialog —— DownloadPanel 需要 hide()/dismiss() 引用，
     * 其余调用方 show() 即可。
     */
    public static Dialog floatDialog(Activity act, View content, boolean bottom) {
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        content.setTag(OWN_TAG);   // v1.26：自有弹窗标记，面板 hook 据此跳过
        dlg.setContentView(content);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(bottom ? Gravity.BOTTOM : Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(bottom ? 0.35f : 0.45f);
            w.setLayout((int) (act.getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dlg;
    }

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
     * 抖音原生同款：圆形底 + emoji 图标 + 下方小字。
     * 用 emoji 而不是矢量图标 —— 模块的 R 资源在宿主进程里取不到，
     * 而 emoji 是字体字符，任何进程都能画。Dyyds 也是这么做的（见截图）。
     */
    public static View circleItem(Context ctx, String emoji, String label,
                                  boolean dark, final Runnable action) {
        return circleItem(ctx, emoji, label, dark, 0, action);
    }

    /** tint ≠ 0 时圆格底色用半透明同色相 —— 每个功能一个色相，一眼区分。 */
    public static View circleItem(Context ctx, String emoji, String label,
                                  boolean dark, int tint, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int side = (int) (8 * d);
        col.setPadding(side, (int) (4 * d), side, (int) (4 * d));
        col.setClickable(true);

        TextView circle = new TextView(ctx);
        circle.setText(emoji);
        // v1.17：26sp / 54dp —— 用户要"饱满一点"，旧 22/48 偏小气
        circle.setTextSize(26);
        circle.setGravity(Gravity.CENTER);
        int size = (int) (54 * d);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        // v1.17：专属色相的半透明底，替换统一灰格 —— 与 Dyyds 区分
        // v1.19：用户定稿 —— 纯 emoji，**不要任何底色**。
        // tint/灰底通路保留（cbg 还在，只是不设色不挂背景），
        // 万一后续要强调色直接 setColor 回来。
        cbg.setColor(0x00000000);
        // v1.21：用户拍板 —— 和 TikTok 原生格一致，实心圆底、深浅自适应。
        // v1.19/v1.20 的透明实验作废；emoji 尺寸保持 26sp。
        cbg.setColor(dark ? DARK_CIRCLE : LIGHT_CIRCLE);
        circle.setBackground(cbg);
        col.addView(circle, new LinearLayout.LayoutParams(size, size));

        TextView text = new TextView(ctx);
        text.setText(label);
        text.setTextSize(11);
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
     * 圆角卡片里的一格：emoji + 文字（横向）。长按菜单那种网格用。
     * @param weighted 是否按权重等分（一排多格时用）
     */
    public static View cardItem(Context ctx, String emoji, String label,
                                boolean dark, boolean weighted, final Runnable action) {
        return cardItem(ctx, emoji, label, dark, weighted, 0, action);
    }

    public static View cardItem(Context ctx, String emoji, String label,
                                boolean dark, boolean weighted, int tint, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        int pad = (int) (12 * d);
        row.setPadding(pad, pad, pad, pad);
        row.setClickable(true);
        // tint 半透明底，与圆格同一套色相语言
        GradientDrawable cbg = new GradientDrawable();
        cbg.setCornerRadius(12 * d);
        cbg.setColor(0x00000000);   // v1.19 定稿：纯 emoji 无底色
        android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(dark ? 0x22ffffff : 0x14000000);
        pressed.setCornerRadius(12 * d);
        sld.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sld.addState(new int[]{}, cbg);
        row.setBackground(sld);

        TextView icon = new TextView(ctx);
        icon.setText(emoji);
        icon.setTextSize(21);
        row.addView(icon);

        TextView text = new TextView(ctx);
        text.setText(label);
        text.setTextSize(14);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextColor(dark ? DARK_PRIMARY : LIGHT_PRIMARY);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = (int) (8 * d);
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
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (14 * d);
        row.setPadding(pad, (int) (13 * d), pad, (int) (13 * d));
        row.setClickable(true);

        TextView icon = new TextView(ctx);
        icon.setText(emoji);
        icon.setTextSize(19);
        row.addView(icon);

        TextView text = new TextView(ctx);
        text.setText(label);
        text.setTextSize(16);
        text.setTextColor(dark ? DARK_PRIMARY : LIGHT_PRIMARY);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = (int) (14 * d);
        row.addView(text, tLp);

        row.setOnClickListener(guard(action));
        return row;
    }

    /** 圆角卡片容器。长按菜单里那种一组按钮的外壳。 */
    public static LinearLayout card(Context ctx, boolean dark, boolean horizontal) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xff232328 : 0xfff6f6f7);
        bg.setCornerRadius(14 * d);
        box.setBackground(bg);
        return box;
    }

    private static StateListDrawable pressable(boolean dark, float radius) {
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0x00000000);
        normal.setCornerRadius(radius);
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(dark ? 0x22ffffff : 0x14000000);
        pressed.setCornerRadius(radius);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        return s;
    }

    /**
     * 点击回调包一层 try。
     * 注入的按钮跑在宿主进程，一个未捕获异常会让整个抖音崩 ——
     * 用户会认为是抖音的问题，而且不会留下任何线索。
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
}
