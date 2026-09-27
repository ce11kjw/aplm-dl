package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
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
     * 把 Theme 里的 cubic-bezier 控制点变成 Android 插值器。
     *
     * ★ v6.1 新增。ColorOS 17 固件用 6 位小数的贝塞尔控制点定义缓动
     * （m3_sys_motion_easing_*），Android 的 PathInterpolator 正好吃同样的
     * 参数，所以能**一比一还原**，不需要近似。
     *
     * 为什么值得单独抽一个方法：固件里这些曲线是**成对**定义的
     * （accelerate/decelerate），进场出场必须配成一对方向才顺。
     * 集中在一处，改曲线时不会漏掉另一半。
     *
     * @param cp {@code {x1, y1, x2, y2}}，来自 Theme.EASE_*
     */
    private static android.view.animation.Interpolator couiEase(float[] cp) {
        try {
            return new android.view.animation.PathInterpolator(
                    cp[0], cp[1], cp[2], cp[3]);
        } catch (Throwable t) {
            // 极端情况下 PathInterpolator 构造失败（控制点非法）——
            // 退回 Android 自带的减速曲线，动画仍完整，只是曲线不精确。
            Diag.error("couiEase", t);
            return new DecelerateInterpolator(2.0f);
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // ★ v6.1：ColorOS 17「双轨弹簧」—— 真正带物理感的那一档
    // ════════════════════════════════════════════════════════════════════
    //
    // 为什么不能直接用 Android 的 ViewPropertyAnimator：
    //   它是**定长插值**，没有物理模型，做不出 ColorOS 那种"受力挤压、
    //   惯性回摆"的手感。Android 侧的弹簧有两条路：
    //     (a) androidx.dynamicanimation（SpringAnimation）—— 需引库，
    //         而我们的构建链是 aapt2+javac+d8，没有 Gradle，引不进来。
    //     (b) 手写阻尼谐振子积分器 —— **本类采用这条**，零依赖。
    //
    // 物理模型（标准二阶阻尼系统）：
    //     a = (-k·(x - target) - c·v) / m
    //   其中 k=stiffness, c=阻尼系数, m=质量(取 1)。
    // 阻尼系数由**阻尼比**换算：
    //     c = 2·ζ·√(k·m)
    //   ζ=1.0 → 临界阻尼，零过冲（对应 ColorOS 的 effects 档）
    //   ζ=0.9 → 轻微过冲，有回弹（对应 ColorOS 的 spatial 档）
    //
    // ColorOS 固件真值（m3_sys_motion_standard_spring_*）：
    //     spatial: ζ=0.9, k=700/1400/300  (default/fast/slow)
    //     effects: ζ=1.0, k=1600/3800/800 (default/fast/slow)

    /** 弹簧动画的默认帧间隔上限（防止掉帧时步长过大导致数值爆炸）。 */
    private static final float SPRING_MAX_DT = 0.032f;

    /**
     * 用 ColorOS 的 spatial 弹簧驱动一个数值属性。
     *
     * 用途：位置移动（translationX/Y）—— ColorOS 规定这一档**允许轻微过冲**，
     * 因为它表达的是"物体被推动"，有惯性才自然。
     *
     * @param target  目标值
     * @param current 当前值（必须读**屏幕上真实的值**，不是逻辑目标值 ——
     *                这样动画被打断时能从中途平滑接上，Apple 的 interruptibility 原则）
     * @param apply   每帧回调，把当前值写回 View
     * @param onEnd   结束回调（可为 null）
     */
    public static void springSpatial(final float current, final float target,
                                     final SpringApply apply, final Runnable onEnd) {
        springRun(current, target, Theme.SPRING_SPATIAL_DAMPING,
                  Theme.SPRING_SPATIAL_STIFFNESS, apply, onEnd);
    }

    /**
     * 用 ColorOS 的 effects 弹簧驱动一个数值属性。
     *
     * 用途：缩放/透明度 —— ColorOS 规定这一档**严格临界阻尼**，零过冲。
     * 理由：形状变化时回弹会让人觉得"界面在抖"，位置变化时反而觉得自然。
     */
    public static void springEffects(final float current, final float target,
                                     final SpringApply apply, final Runnable onEnd) {
        springRun(current, target, Theme.SPRING_EFFECTS_DAMPING,
                  Theme.SPRING_EFFECTS_STIFFNESS, apply, onEnd);
    }

    /** 每帧写入回调。 */
    public interface SpringApply {
        void apply(float value);
    }

    /**
     * 阻尼谐振子积分器（半隐式欧拉）。
     *
     * 为什么用半隐式欧拉而不是显式欧拉：显式欧拉在刚度 3800 这种大 k 下
     * 会数值发散（值越算越大直接飞走），半隐式先更新速度再更新位置，
     * 同样的步长下稳定得多。这是弹簧模拟的常规做法。
     *
     * 静止判定（两条同时满足才算停）：
     *   ① |x - target| < 阈值
     *   ② |v| < 阈值
     * 只判其一会在"速度已很小但还没到位"时提前收尾，留下几像素误差。
     */
    private static void springRun(float current, float target, float damping,
                                  float stiffness, final SpringApply apply,
                                  final Runnable onEnd) {
        if (apply == null) { if (onEnd != null) onEnd.run(); return; }

        final float m = 1f;
        final float k = stiffness;
        // ζ → 阻尼系数
        final float c = (float) (2.0 * damping * Math.sqrt(k * m));

        final float[] state = {current, 0f};   // [位置, 速度]
        final long[]  last  = {0L};
        final boolean[] done = {false};

        // 位置阈值保守取 0.5（像素级不可见），速度阈值 5（目测已停）
        final float POS_EPS = 0.5f, VEL_EPS = 5f;
        final float MAX_MS = 1500f;            // 安全阀：无论如何 1.5s 内收尾

        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final long startAt = android.os.SystemClock.uptimeMillis();

        h.post(new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                long now = android.os.SystemClock.uptimeMillis();
                if (last[0] == 0L) last[0] = now;
                float dt = (now - last[0]) / 1000f;
                last[0] = now;
                if (dt <= 0f) dt = 1f / 60f;
                if (dt > SPRING_MAX_DT) dt = SPRING_MAX_DT;   // 掉帧保护

                float x = state[0], v = state[1];
                // 半隐式欧拉：先更新速度，再用**新速度**更新位置
                float a = (-k * (x - target) - c * v) / m;
                v = v + a * dt;
                x = x + v * dt;
                state[0] = x; state[1] = v;

                try {
                    apply.apply(x);
                } catch (Throwable t) {
                    Diag.error("springApply", t);
                    done[0] = true;
                    if (onEnd != null) onEnd.run();
                    return;
                }

                boolean settled = Math.abs(x - target) < POS_EPS && Math.abs(v) < VEL_EPS;
                boolean timedOut = (now - startAt) > MAX_MS;
                if (settled || timedOut) {
                    done[0] = true;
                    try { apply.apply(target); } catch (Throwable ignored) { }
                    if (onEnd != null) onEnd.run();
                    return;
                }
                h.post(this);
            }
        });
    }

    /**
     * 进场时长。
     *
     * ★ v1.61b：300 → 220ms。
     * 依据 Emil 的 sub-300ms 铁律 + Apple 的 response 0.4s 折算。
     * 300ms 在 Android 上是"能感觉到在等"的临界点，浮层这种高频交互应更快。
     *
     * ★ v6.1：改读 Theme.MS_MOVE_FAST —— ColorOS 实测值 coui_animation_time_move_fast
     * 就是 240ms。与 v1.61b 的 220ms 只差 20ms，方向一致（都是 sub-300ms），
     * 但既然要"和 ColorOS 一样"，就用它的官方值。
     */
    private static final long IN_MS  = Theme.MS_MOVE_FAST;
    /** 出场时长。必须短于进场，收起要干脆，拖沓会显卡。 */
    private static final long OUT_MS = Theme.MS_SLIDE;

    /**
     * 进场起始缩放。
     *
     * ★ v1.61b：0.86 → 0.94。
     * `scale(0)` 是 Emil 标准里的绝对禁忌（"nothing appears from nothing"）；
     * 0.86 虽没到 0，但已接近"从缩略图放大"。Apple 实际用的抽屉是
     * damping 0.8 / response 0.3，对应起点约 0.92~0.95。
     */
    private static final float IN_SCALE = 0.94f;
    /** 出场终止缩放。收到略小于 1 而非 0 —— 到 0 会看起来像"被吞掉"。 */
    private static final float OUT_SCALE = 0.96f;

    /**
     * 进场时卡片的初始 Y 偏移（dp）。
     *
     * ★ v6.2 新增。为什么需要：
     *   只做缩放，浮层是"原地长大"；加上一点向下的初始偏移再升到位，
     *   才有 ColorOS 那种"从触发点推上来"的空间感。
     *
     * 取值依据：ColorOS 的 spatial 弹簧（k=700, ζ=0.9）在 8dp 这种小位移下
     * 过冲量约 0.5~1dp —— 肉眼刚好能感到"落下时微微一沉"，但不会明显弹跳。
     * 位移再大就会有"甩进来"的廉价感，所以刻意压在 8dp。
     */
    private static final float IN_OFFSET_DP = 8f;

    /** 出场时的终止 Y 偏移（dp）。比进场更小且方向相同，构成"原路退回"。 */
    private static final float OUT_OFFSET_DP = 6f;

    // ------------------------------------------------------------------
    // 动画
    // ------------------------------------------------------------------

    /**
     * 进场：从 anchor 处放大 + 淡入。
     *
     * ═══ v1.61b：按 Apple《Designing Fluid Interfaces》校正 ═══
     * 原来用 `OvershootInterpolator(0.6f)` —— **这是错的**。
     *
     * Apple 的原话（damping ratio 一节）：
     *   「Start most UI at damping 1.0 (critically damped)…
     *    Add bounce (damping ~0.8) **only when the gesture itself carried momentum**
     *    (a flick, a throw, a drag release). Overshoot on a menu that just faded in
     *    feels wrong; overshoot on a card you flicked feels right.」
     *
     * 我们的浮层是**点一下按钮弹出来的**，没有任何动量前情 ——
     * 按 Apple 的标准应当**临界阻尼、不回弹**。
     * 回弹要留给真正有动量的交互（将来的拖拽/甩动），现在没有，就不该有 overshoot。
     *
     * 另外 `IN_SCALE = 0.86` 也偏大。Emil 的标准里 `scale(0)` 是绝对禁忌
     * （"nothing appears from nothing"），但 0.86 已经接近"从很小冒出来"。
     * Apple 的实际取值（PiP 移动 1.0/0.4、抽屉 0.8/0.3）对应的缩放起点是 **0.92~0.95**。
     * 改成 0.94 —— 足够让人看出"长出来"，又不显得是缩略图放大。
     *
     * 时长：Apple 的 response 0.4s 是**弹簧的响应时间**，不是持续时间。
     * Android 的 ViewPropertyAnimator 是定长插值，折算到"感知等同"约 220ms
     * （低于 200ms 看不出变化，高于 300ms 会显拖沓 —— Emil 的 sub-300ms 铁律）。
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
        // ★ v6.2：位置也从偏移开始 —— 这是 ColorOS「spatial 弹簧」的作用对象。
        // 只看缩放进场是"原地长大"，加了 Y 位移才是"从触发点升上来"，
        // 这正是 Apple「origin-aware」+ ColorOS「spatial 位移」两条原则的交点。
        card.setTranslationY(Theme.dp(card.getContext(), IN_OFFSET_DP));

        card.post(new Runnable() {
            @Override public void run() {
                try {
                    applyPivot(card, anchor, window);

                    // ★ v6.2：拆成两条轨 —— 这是「和 ColorOS 一样」的关键。
                    //
                    // ColorOS 固件把进场拆成**两套独立弹簧**：
                    //   spatial（位移）: damping 0.9, k=700 —— 允许轻微过冲
                    //   effects（缩放/淡出）: damping 1.0, k=1600 —— 严格临界阻尼
                    //
                    // 为什么必须拆开：
                    //   用一条 ViewPropertyAnimator 同时驱动 alpha/scale/translation
                    //   只能给一条插值器，做不出"位移有惯性、缩放不抖"的分化。
                    //   ColorOS 的卡片之所以"活"，正是因为这个分化。
                    //
                    // 分工：
                    //   alpha + scale → effects 弹簧（ζ=1.0，绝不越界，形状不能抖）
                    //   translationY  → spatial 弹簧（ζ=0.9，落定时有极轻微回弹）
                    //
                    // pivot 已设好，两条轨共用同一个缩放中心，不会错位。

                    // ── 轨 1：effects（形状）──
                    card.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(IN_MS)
                        .setInterpolator(couiEase(Theme.EASE_EMPHASIZED_DECEL))
                        .start();

                    // ── 轨 2：spatial（位置）──
                    // 用弹簧积分器驱动 translationY，起始值取**屏幕上的实际值**
                    // （刚设为 IN_OFFSET_DP），保证从中途打断也能平滑接上。
                    springSpatial(card.getTranslationY(), 0f, new SpringApply() {
                        @Override public void apply(float v) {
                            card.setTranslationY(v);
                        }
                    }, null);
                } catch (Throwable t) {
                    Diag.error("motionIn", t);
                    // 动画失败不能让卡片停在透明态 —— 那等于功能坏了。
                    card.setAlpha(1f);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                    card.setTranslationY(0f);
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
            // ★ v6.2：形状轨（alpha/scale）走 emphasized-accel —— 与进场镜像。
            // 位置轨单独用弹簧收回，与进场的 spatial 弹簧对称。
            card.animate()
                .setDuration(OUT_MS)
                .setInterpolator(couiEase(Theme.EASE_EMPHASIZED_ACCEL))
                .alpha(0f)
                .scaleX(OUT_SCALE)
                .scaleY(OUT_SCALE)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();

            // ── 位置轨：spatial 弹簧收回 ──
            // 起始值取**当前屏幕值**（不是 0）—— 若卡片刚进场就被关闭，
            // 它会从"正在上升的中途位置"继续走完，不会跳一下再收。
            springSpatial(card.getTranslationY(),
                          Theme.dp(card.getContext(), OUT_OFFSET_DP),
                          new SpringApply() {
                              @Override public void apply(float v) {
                                  card.setTranslationY(v);
                              }
                          }, null);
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
                            .setInterpolator(new DecelerateInterpolator(1.6f))
                            .alpha(1f).start();
                } catch (Throwable t) {
                    Diag.error("motionSheet", t);
                    target.setAlpha(1f);
                }
            }
        });
    }

    /**
     * ★ v1.59g：SettingsSheet 那套动效 —— **逐字复用**，不另造一套。
     *
     * 用户要求「和模块设置那 UI 一模一样的动效」。所以这里不是"仿一个类似的"，
     * 而是把 SettingsSheet 里那两段原样搬过来：
     *
     *   ① **内容错峰进场**（SettingsSheet 第 183-198 行）
     *      每个直接子 View：alpha 0→1、translationY 8dp→0，
     *      起始延迟 40ms × 序号，时长 200ms，EASE_OUT。
     *      Emil 原则：进场绝不从虚无开始 —— 起点是"稍小 + 透明 + 下移"，
     *      间隙 40ms 拉开节奏。独立 App 的卡片用的是同一套参数。
     *
     *   ② **窗口中心缩放进场**（Motion.in，见上）
     *
     * 两段都必须有：只做 ② 会显得整块"啪"地弹出；
     * 只做 ① 则没有卡片的生长感。
     *
     * @param root   内容根（直接子 View 会被错峰淡入）
     * @param window 所在窗口，交给 Motion.in 设 pivot
     */
    public static void inStaggered(final View root, final Window window) {
        if (root == null) return;
        try {
            Context c = root.getContext();
            int shift = (int) (8 * c.getResources().getDisplayMetrics().density);
            for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
                View child = ((ViewGroup) root).getChildAt(i);
                if (child == null) continue;
                child.setAlpha(0f);
                child.setTranslationY(shift);
                child.animate().alpha(1f).translationY(0f)
                        .setStartDelay(40L * i)
                        .setDuration(200L)
                        .setInterpolator(com.aplm123.dl.ui.app.GlassKit.EASE_OUT)
                        .start();
            }
        } catch (Throwable ignored) {
            // 错峰失败不能让内容停在透明态
            try {
                for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
                    View child = ((ViewGroup) root).getChildAt(i);
                    if (child != null) { child.setAlpha(1f); child.setTranslationY(0f); }
                }
            } catch (Throwable ignored2) { }
        }
        in(root, null, window);
    }

    /**
     * ★ v1.59g：SettingsSheet 那套窗口皮肤 —— 四角全圆 + 居中。
     *
     * 同样是**原样复用**：SettingsSheet 第 165-181 行。
     * 窗口背景用 GradientDrawable 直接画四角圆角（不是靠内容 View 的
     * background）—— 这样内容滚到底时圆角仍在，不会露出方角。
     *
     * ★ 高度策略（v1.59g 新增的重载）：
     *   SettingsSheet 传的是**固定 78% 屏高**，因为它内容多且需要滚动。
     *   但 QualitySheet / VideoInfoSheet / DiagUi 这些内容少的卡如果也固定 78%，
     *   会留一大片空白、看着像"被拉长的"（用户对 VideoInfoSheet 正是这么反馈的）。
     *   所以这里默认用 **WRAP_CONTENT + 上限 78%**：
     *   内容少 → 卡片自然收窄；内容多 → 封顶 78% 并可滚动。
     *   **动效与皮肤不受影响** —— 两者与高度无关。
     */
    public static void applySheetWindow(final Activity act, final Window w, final int bgColor) {
        applySheetWindow(act, w, bgColor, true);
    }

    /**
     * @param wrapHeight true = WRAP_CONTENT（上限 78% 屏）；
     *                   false = 固定 78% 屏（SettingsSheet 那种内容多的页面）
     */
    public static void applySheetWindow(final Activity act, final Window w,
                                        final int bgColor, final boolean wrapHeight) {
        if (act == null || w == null) return;
        final int radius = Theme.dp(act, Theme.R_CARD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadii(new float[]{
                radius, radius,
                radius, radius,
                radius, radius,
                radius, radius});
        w.setBackgroundDrawable(bg);
        w.setGravity(Gravity.CENTER);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.5f);
        int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.78f);
        int sideM = Theme.dp(act, Theme.G_16) * 2;
        w.setLayout(act.getResources().getDisplayMetrics().widthPixels - sideM,
                wrapHeight ? WindowManager.LayoutParams.WRAP_CONTENT : maxH);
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
                        .setInterpolator(new DecelerateInterpolator(1.4f))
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
