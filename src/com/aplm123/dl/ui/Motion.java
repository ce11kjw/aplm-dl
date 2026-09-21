package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.ScrollView;

import com.aplm123.dl.hooks.Diag;

/**
 * v2.03 面板动效 + 弹窗皮肤。
 *
 * 两件事：
 *   1) 进出场动画。**从被点击的那个按钮长出来**，收回时缩回同一点。
 *      用户明确要的："我点作品信息，他就从作品信息那个按键弹出来，收回去也一样"。
 *   2) 弹窗皮肤统一。此前 AwemeHook / SharePanelHook 用裸
 *      `new AlertDialog.Builder(ctx)`（单参构造，走系统默认主题）→ 白底黑字，
 *      与模块深色卡完全脱节。这里提供 dialogTheme() 产出深色包装 Context。
 *
 * ── 为什么锚点要换算坐标系 ──
 * 面板是 Dialog，它有**自己的窗口**。触发按钮在宿主 Activity 的窗口里。
 * 两个窗口的坐标系原点不同，不能把按钮的 getX() 直接当 pivot 用。
 * 必须：按钮位置 → 屏幕坐标（getLocationOnScreen）→ 本 Dialog 窗口位置
 * （也是 getLocationOnScreen）→ 相减得到 Dialog 内的局部坐标。
 *
 * ── 为什么动画前要等下一次布局 ──
 * 视图刚 attach 时 getWidth()/getHeight() 还是 0，此时设 pivot 无效
 * （pivot 会被当成 0,0 → 从左上角缩放）。必须 post 到下一帧，
 * 让窗口完成首次 layout 后再设 pivot 起动画。这与 v1.92 踩的坑同源：
 * onAttachedToWindow 时 layout 未完成。
 */
public final class Motion {

    private Motion() {}

    /**
     * 强 ease-out 曲线。cubic-bezier(0.23, 1, 0.32, 1)
     *
     * 与独立 App 的 app/Motion.EASE_OUT 完全同参 —— 两边的手感要一致。
     * PathInterpolator 就是 CSS cubic-bezier 在 Android 的对应物。
     *
     * 系统自带的 DecelerateInterpolator 太弱（尾段收得不够缓），
     * 进场"落地感"不足；这也是一路以来动画显得"平"的原因之一。
     */
    private static final android.view.animation.Interpolator EASE_OUT =
            new android.view.animation.PathInterpolator(0.23f, 1f, 0.32f, 1f);

    // ================= 时长与曲线（v4.7 按 Emil 规范重定）=================
    //
    // 改了三处，都是量出来的、不是凭感觉调的：
    //
    // 1) 进场 300ms -> 240ms
    //    规范：UI 动画一律控制在 300ms 以内。浮层是"偶尔看到"的
    //    （不是键盘快捷那种高频操作），可以有动画，但不该到 300 ——
    //    那个时长在真机上读起来"慢半拍"，尤其连续开关时。
    //
    // 2) 进场曲线 Overshoot(0.6) -> 强 ease-out + 极轻回弹
    //    Overshoot 0.6 冲过量偏大，配合 0.86 的起始缩放，
    //    在大尺寸浮层上会看到明显的"弹两下"。
    //    规范建议 bounce 控制在 0.1~0.3。这里改用 0.25。
    //
    // 3) 出场曲线 Accelerate(1.6) -> 强 ease-out
    //    **这是最反直觉、也最重要的一条。**
    //    规范明确：UI 里不要用 ease-in/accelerate —— 它延迟起始运动，
    //    而起始瞬间正是用户盯着看的那一刻，所以 accelerate 190ms
    //    感觉比 ease-out 190ms 更慢。
    //    原来"出场用加速读起来像收回去"的思路是错的：
    //    收起已经由 scale 表达了，曲线不该再叠一层"慢起"。
    //
    // 出场仍比进场快（180 vs 240）：用户决定时慢，系统响应时快。

    /** 进场时长。 */
    private static final long IN_MS  = 240;
    /** 出场时长。 */
    private static final long OUT_MS = 180;

    /** 进场起始缩放。
     *  0.86 太深，配回弹会"弹两下"；0.92 起步更接近"本来就该在这儿"。
     *  规范：不要从 0 开始（世上没有东西从虚无里长出来），
     *  但也别从太小开始 —— 0.9 以上才像"展开"。 */
    private static final float IN_SCALE = 0.92f;
    /** 出场终止缩放。收到略小于 1 而非 0 —— 到 0 会看起来像"被吞掉"。 */
    private static final float OUT_SCALE = 0.96f;

    // ------------------------------------------------------------------
    // 按压反馈
    // ------------------------------------------------------------------

    /** 按压缩放：0.97。规范建议 0.95~0.98，过了显廉价。 */
    private static final float PRESS_SCALE = 0.97f;
    /** 按压时长。规范：100~160ms。 */
    private static final long PRESS_MS = 120L;

    /**
     * 给任意可点 View 挂按压反馈。
     *
     * 宿主内原来**一处按压反馈都没有** —— 点"保存""切换"这些按钮
     * 只有文字变一下，手感上像点了个死链接。这是整个宿主 UI
     * 最容易补、收益最大的一处。
     *
     * 用 OnTouchListener 而不是 StateListDrawable：
     * 后者只能换背景，换不了 scale；而 scale 是"界面听到了你"
     * 最直接的表达（也是规范里明确要求的那条）。
     *
     * 返回值永远 false —— 只观察 touch，不消费事件，
     * 否则会吃掉子 View 或 onClick 的点击。
     */
    public static void pressable(View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    animateScale(view, PRESS_SCALE);
                } else if (a == android.view.MotionEvent.ACTION_UP
                        || a == android.view.MotionEvent.ACTION_CANCEL) {
                    animateScale(view, 1f);
                }
                return false;
            }
        });
    }

    private static void animateScale(View v, float to) {
        try {
            v.animate().scaleX(to).scaleY(to)
                    .setDuration(PRESS_MS)
                    .setInterpolator(EASE_OUT)
                    .start();
        } catch (Throwable ignored) { }
    }

    /**
     * 递归给整棵子树里"看起来可点"的 View 挂按压反馈。
     *
     * 用于浮层构造完成后一次性补齐 —— 各浮层的按钮是分散 new 出来的，
     * 逐个加要改五个文件十几处，漏一个就不一致。
     */
    public static void pressableTree(View root) {
        if (root == null) return;
        if (root.isClickable()) pressable(root);
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                pressableTree(g.getChildAt(i));
            }
        }
    }

    // ------------------------------------------------------------------
    // 动画
    // ------------------------------------------------------------------

    /**
     * 进场：从 anchor 处放大 + 淡入 + 轻微上浮。
     *
     * @param card   要动画的卡片根视图
     * @param anchor 触发它的控件；为 null 时退化为居中缩放（居中卡片）
     * @param window 卡片所在的 Dialog 窗口；为 null 时按居中处理
     */
    public static void in(final View card, final View anchor, final Window window) {
        if (card == null) return;

        // 先设初始状态并隐藏，避免动画开始前闪一帧原尺寸。
        card.setAlpha(0f);
        card.setScaleX(IN_SCALE);
        card.setScaleY(IN_SCALE);

        card.post(new Runnable() {
            @Override public void run() {
                try {
                    applyPivot(card, anchor, window);

                    card.setAlpha(1f);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                    card.animate()
                        .setDuration(IN_MS)
                        // 回弹收到 0.25。规范建议 bounce 控制在 0.1~0.3：
                        // 低于 0.1 察觉不到，高于 0.3 在大尺寸浮层上会"弹两下"。
                        .setInterpolator(new OvershootInterpolator(0.25f))
                        .start();
                } catch (Throwable t) {
                    Diag.error("motionIn", t);
                    // 动画失败不能让卡片停在透明态 —— 那等于功能坏了。
                    card.setAlpha(1f);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                }
            }
        });
    }

    /**
     * 出场：缩回 anchor 并淡出，结束后再真正 dismiss。
     *
     * @param onEnd 动画结束回调 —— 在这里 dismiss，不能提前。
     */
    public static void out(final View card, final View anchor, final Window window,
                           final Runnable onEnd) {
        if (card == null) {
            if (onEnd != null) onEnd.run();
            return;
        }
        try {
            applyPivot(card, anchor, window);
            card.animate()
                .setDuration(OUT_MS)
                // 出场改用强 ease-out（cubic-bezier(0.23,1,0.32,1)）。
                //
                // 原来用的是 AccelerateInterpolator(1.6) —— 那是在 UI 里
                // 最该避免的曲线：它延迟起始运动，而起始瞬间正是用户
                // 盯着看的那一刻。同长度下 accelerate 感觉更慢。
                //
                // "收回去"这件事由 scale(0.96) 表达就够了，
                // 曲线不该再叠一层慢起。
                .setInterpolator(EASE_OUT)
                .alpha(0f)
                .scaleX(OUT_SCALE)
                .scaleY(OUT_SCALE)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
        } catch (Throwable t) {
            Diag.error("motionOut", t);
            if (onEnd != null) onEnd.run();
        }
    }

    /**
     * 把 anchor 在屏幕上的位置，换算成 card 所在窗口内的局部坐标，
     * 设为 card 的缩放中心。
     *
     * 拿不到 anchor（长按菜单、无触发源）时退回卡片中心 —— 居中卡片
     * 从自身中心缩放是正确表现。绝不退回 (0,0)：那是左上角，
     * 视觉上像卡片"从屏幕角落飞出来"，比不做动画还糟。
     */
    private static void applyPivot(View card, View anchor, Window window) {
        float pivotX = card.getWidth()  / 2f;
        float pivotY = card.getHeight() / 2f;

        if (anchor != null && window != null && anchor.isAttachedToWindow()) {
            try {
                int[] a = new int[2];
                int[] w = new int[2];
                anchor.getLocationOnScreen(a);
                window.getDecorView().getLocationOnScreen(w);

                // anchor 中心点（屏幕坐标）→ Dialog 窗口内局部坐标
                float ax = a[0] + anchor.getWidth()  / 2f - w[0];
                float ay = a[1] + anchor.getHeight() / 2f - w[1];

                // 触发点若落在卡片范围内，用触发点；否则夹到卡片边缘。
                // 不夹的话，按钮在屏幕底部而卡片在上方时，pivot 会跑到卡外
                // 很远，缩放看起来像"平移"而不是"长出"。
                pivotX = clamp(ax, 0f, Math.max(0f, card.getWidth()));
                pivotY = clamp(ay, 0f, Math.max(0f, card.getHeight()));
            } catch (Throwable ignored) {
                // 坐标系换算失败就用中心，不报错 —— 动画降级不影响功能。
            }
        }
        card.setPivotX(pivotX);
        card.setPivotY(pivotY);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /**
     * 贴底 sheet 的进场动画。
     *
     * 与居中卡不同：贴底 sheet 的 pivot 固定在**下缘中心**，表现为
     * "从屏幕底部升起"，不使用触发按钮坐标 —— 贴底容器从按钮那点缩放
     * 会让整块卡片在水平方向偏移，看起来像在乱窜。
     *
     * @param card 要动画的内容视图
     * @param win  所在窗口（设 pivot 用，可为 null）
     * @param host 窗口级容器；窗口背景已自带顶部圆角，这里只淡入它
     */
    public static void bindSheet(final View card, final Window win, final View host) {
        final View target = (host != null) ? host : card;
        if (target == null) return;
        target.setAlpha(0f);
        target.post(new Runnable() {
            @Override public void run() {
                try {
                    card.setPivotX(card.getWidth() / 2f);
                    card.setPivotY(Math.max(0f, card.getHeight()));  // 下缘
                    target.animate().setDuration(IN_MS)
                            .setInterpolator(EASE_OUT)
                            .alpha(1f).start();
                } catch (Throwable t) {
                    Diag.error("motionSheet", t);
                    target.setAlpha(1f);
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // 弹窗皮肤
    // ------------------------------------------------------------------

    /**
     * 给 AlertDialog 包一层深色主题，解决"白底黑字"。
     *
     * 为什么用 ContextThemeWrapper 而不是在 Builder 里传样式资源：
     * 模块 APK 走的是 aapt2 手写构建，加自定义 style 需要在 res/values
     * 里新增条目并确保 aapt2 链接正确。而系统自带的
     * Theme.DeviceDefault.Dialog.Alert 已存在，直接引用零构建风险。
     *
     * 深浅取自实际主题 —— 宿主深色时给深色弹窗，浅色时给浅色，
     * 不写死。
     */
    public static Context dialogTheme(Context ctx) {
        if (ctx == null) return null;
        try {
            int style = Theme.of(ctx).dark
                    ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                    : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
            return new ContextThemeWrapper(ctx, style);
        } catch (Throwable t) {
            Diag.error("dialogTheme", t);
            return ctx;
        }
    }

    /**
     * 弹出对话框并给它加同样的进出场动画。
     *
     * AlertDialog 是系统组件，拿不到"触发按钮"引用，所以 pivot 走卡片中心，
     * 但淡入 + 缩放依然让它不再是硬切出现。窗口位置在 show() 之后才确定，
     * 因此动画挂在 show() 之后。
     */
    public static void showAnimated(final android.app.AlertDialog dlg, final Window window) {
        if (dlg == null) return;
        try {
            dlg.show();
        } catch (Throwable t) {
            Diag.error("dlgShow", t);
            return;
        }
        // 系统弹窗自带窗口动画，这里只补内容视图的缩放/淡入，
        // 避免与窗口动画叠加成"双重动画"的抖动感。
        try {
            View content = window == null ? null : window.getDecorView();
            if (content != null) {
                content.setAlpha(0f);
                content.animate().setDuration(200)
                        .setInterpolator(EASE_OUT)
                        .alpha(1f).start();
            }
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------
    // Dialog 统一构建（5 个面板共用）
    // ------------------------------------------------------------------

    /**
     * 建一个无标题、透明背景、居中、带遮罩的 Dialog，并挂上进出场动画。
     *
     * 抽出来的原因：5 个面板各写一遍这段（VideoInfoSheet / SettingsSheet /
     * QualitySheet / DiagUi / DownloadPanel），参数已经漂移过（遮罩 0.45 /
     * 0.5、宽度 0.84 / 0.88 都有）。一份定义避免继续分叉，也保证动画
     * 只在**一个地方**接入 —— 否则改一处漏四处。
     *
     * @param content     卡片内容视图
     * @param widthRatio  宽度占屏比
     * @param heightRatio 高度占屏比，<=0 表示 WRAP_CONTENT
     * @param anchor      触发按钮，决定从哪长出来
     *
     * 注意：滚动容器由调用方自理（见下方注释），本方法只管窗口与动画。
     */
    public static Dialog panel(Activity act, View content, float widthRatio,
                               float heightRatio, View anchor) {
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        // ⚠️ 不要在这里再包一层 ScrollView。
        //
        // v2.03 初版就是这样写的，结果三个面板全崩：
        //   IllegalStateException: The specified child already has a parent.
        // 原因：VideoInfoSheet / QualitySheet / SettingsSheet 在**调用本方法
        // 之前**就已经建好 ScrollView 并 addView(root) 了，root 的父已经存在。
        // 再塞进新 ScrollView 必然抛异常。滚动由调用方按需自理。
        dlg.setContentView(content);

        Window w = dlg.getWindow();
        final float wr = widthRatio <= 0 ? 0.84f : widthRatio;
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(android.view.Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            int screenW = act.getResources().getDisplayMetrics().widthPixels;
            w.setLayout((int) (screenW * wr), ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        dlg.show();

        // show() 之后窗口真实尺寸才确定，heightRatio 与 pivot 都必须在此时设。
        Window shown = dlg.getWindow();
        if (shown != null) {
            try {
                int screenW = act.getResources().getDisplayMetrics().widthPixels;
                int screenH = act.getResources().getDisplayMetrics().heightPixels;
                shown.setLayout((int) (screenW * wr),
                        heightRatio > 0 ? (int) (screenH * heightRatio)
                                        : ViewGroup.LayoutParams.WRAP_CONTENT);
            } catch (Throwable ignored) { }
            in(content, anchor, shown);
        } else {
            in(content, anchor, null);
        }

        // 按压反馈统一在这里补。
        //
        // panel() 是五个浮层唯一的公共出口（VideoInfoSheet / QualitySheet /
        // DiagUi / SettingsSheet 都走它），在这里挂一次等于全覆盖。
        // 各浮层的按钮是分散 new 出来的，逐个改要动五个文件十几处。
        //
        // 放在 show() 之后：show() 之前 setOnTouchListener 会被
        // Window 的首次 layout 覆盖掉部分状态。
        pressableTree(content);
        return dlg;
    }

    /**
     * 关闭面板：先播出场动画，动画结束再 dismiss。
     *
     * 注意不能在动画里直接 dlg.dismiss() —— 窗口一销毁动画就中断，
     * 看起来是"啪地消失"，等于没做。
     */
    public static void closePanel(final Dialog dlg, View card, View anchor, Window window) {
        if (dlg == null) return;
        out(card, anchor, window, new Runnable() {
            @Override public void run() {
                try {
                    dlg.dismiss();
                } catch (Throwable ignored) { }
            }
        });
    }
}
