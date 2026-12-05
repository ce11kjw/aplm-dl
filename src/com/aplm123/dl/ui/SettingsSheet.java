package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.util.FloatBall;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.SysFix;
import com.aplm123.dl.hooks.WatermarkSwap;

/**
 * v1.80 设置面板（重制视觉）。
 *
 * 相比 v1.77 的三点改动：
 *   1. 全部颜色/圆角/间距改走 Theme 设计令牌，不再硬编码色值 —— 深色模式下
 *      原先写死的 0xff161823 正文色在深色面板上几乎不可读。
 *   2. 开关从 Switch 控件改为自绘胶囊，避免宿主主题把 Switch 染成品牌色。
 *   3. 新增「修复系统滑动卡顿」开关（system_server 通路，见 MiMemFix）。
 *
 * 面板仍是底部抽屉形态，高度 0.78 屏高，外层滚动。
 */
public final class SettingsSheet {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 属性名与 SysFix 保持一致。 */
    private static final String PROP_MIMEM = "persist.aplm.mimem_fix";

    private SettingsSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        final Activity act = (Activity) ctx;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try { build(act); } catch (Throwable t) { Diag.error("settingsSheet", t); }
            }
        });
    }

    private static void build(Activity act) {
        // v1.57-UI：**固定深色**，不再跟随系统。
        // Theme.of() 读的是 Configuration.uiMode（系统夜间标志），
        // 于是在浅色系统上整个设置浮层是纯白 —— 真机反馈里
        //「别的浮层都是深色、只有模块设置是白的」就是这个原因。
        // 宿主 TikTok 面板本身是深色的，内嵌浮层跟随宿主观感才对。
        Theme th = Theme.forDark(true);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(th.bg);
        // 居中卡比贴底 sheet 窄，左右各留 18dp 即可（原来 20）
        root.setPadding(Theme.dp(act, 18), Theme.dp(act, Theme.G_16),
                        Theme.dp(act, 18), Theme.dp(act, Theme.G_20));

        // ---- 标题 ----
        TextView title = Theme.text(act, "aplm-dl 设置", Theme.T_TITLE, th.text, true);
        root.addView(title);

        TextView sub = Theme.text(act, "v" + Diag.MODULE_VERSION
                + " · " + safe(Diag.host), Theme.T_MICRO, th.text3, false);
        // 副标题到第一组内容的距离：16 -> 10，对齐独立 App 收紧后的节奏
        sub.setPadding(0, Theme.dp(act, Theme.G_4), 0, Theme.dp(act, 10));
        root.addView(sub);

        // ---- 卡片一：下载 ----
        root.addView(groupLabel(act, th, "下载"));
        LinearLayout card1 = card(act, th);
        // ★ v6.5：与独立 App 统一成四档（自动/高清/中等/省流）。
        // 原先这里是两档开关（省流/高清），而 App 侧是四档 —— 同一个概念、
        // 两个界面各说一套，用户改完发现另一处显示没变，只能当成 bug。
        card1.addView(tapRow(act, th, "画质",
                "点一次切下一档 · 决定取哪一路码率",
                qualityLabel(Settings.qualityLevel(act)),
                new Stepper() {
                    @Override public String next() {
                        int lv = Settings.cycleQuality(act);
                        // 宿主改完必须告诉 App，否则 App 首页画的还是旧档位
                        com.aplm123.dl.store.ConfigBus.publishToApp(act);
                        return qualityLabel(lv);
                    }
                }));
        card1.addView(hair(act, th));
        card1.addView(toggleRow(act, th, "下载时显示悬浮球",
                "开 = 下载中挂球，点它看进度卡片",
                Settings.diagBall(act),
                new Runnable() {
                    @Override public void run() {
                        // v1.85：改完开关立刻挂/拆，不等下一次 onResume。
                        // 设置面板是 Dialog，关它不会走宿主 Activity 的
                        // onPause→onResume，所以挂在 onResume 上的 detach
                        // 永远等不到 —— 这就是「关不掉」的原因。
                        boolean on = Settings.toggleDiagBall(act);
                        try {
                            if (on) {
                                AwemeHook.mountDiagBallNow(act);
                            } else {
                                FloatBall.detach(act);
                            }
                        } catch (Throwable ignored) { }
                    }
                }));
        root.addView(card1);

        // ---- 卡片二：分享面板 ----
        // ★ v6.5 新增。此前"面板按钮"这个开关只活在独立 App 里，而
        // SharePanelHook 根本没有按它判断 —— 拨了等于没拨。现在开关接线了，
        // 宿主侧必须有入口，否则用户在 TikTok 里想临时要回原生面板只能退出 App。
        root.addView(groupLabel(act, th, "分享面板"));
        LinearLayout cardShare = card(act, th);
        cardShare.addView(toggleRow(act, th, "注入面板按钮",
                "关 = 分享面板保持原生，不带我们那排圆圈",
                Settings.panelRow(act),
                new Runnable() {
                    @Override public void run() {
                        boolean on = Settings.togglePanelRow(act);
                        // 关的时候要立刻拆掉已经插进去的那一行 ——
                        // 它是贴在 DecorView 上的，不拆会一直跟着当前窗口。
                        SharePanelHook.applyPanelRow(act);
                        com.aplm123.dl.store.ConfigBus.publishToApp(act);
                        DiagUi.toast(act, on ? "已恢复面板按钮" : "已还原为原生分享面板");
                    }
                }));
        cardShare.addView(hair(act, th));
        cardShare.addView(tapRow(act, th, "按钮位置",
                "点一次换一处落点 · 下次打开分享面板生效",
                Settings.rowPositionText(Settings.rowPosition(act)),
                new Stepper() {
                    @Override public String next() {
                        int pos = Settings.cycleRowPosition(act);
                        // 这里**不**去拆已注入的行：落点只在注入那一刻被读取，
                        // 拆掉当前这一行反而让用户眼前的面板突然少一排按钮。
                        // 位置与 DONE 去重都会在下一次打开面板时自然重算。
                        com.aplm123.dl.store.ConfigBus.publishToApp(act);
                        return Settings.rowPositionText(pos);
                    }
                }));
        root.addView(cardShare);

        // ---- 卡片三：系统优化 ----
        root.addView(groupLabel(act, th, "系统优化"));
        LinearLayout card2 = card(act, th);
        final boolean mimemOn = SysFix.enabled();
        card2.addView(toggleRow(act, th, "修复滑动卡顿",
                mimemOn ? "已屏蔽 MIUI 内存调度异常刷屏 · 改后需重启手机"
                        : "已关闭 · 滑动时系统仍会抛异常刷日志",
                mimemOn,
                new Runnable() { @Override public void run() { toggleMiMem(act); } }));
        root.addView(card2);

        // ---- 卡片四：状态 ----
        root.addView(groupLabel(act, th, "运行状态"));
        LinearLayout card3 = card(act, th);
        // v1.57-UI：这三个方法在 v4.2 的 WatermarkSwap 里才有，当前版本（回滚到
        // v1.57 底座）没有。改用已有的 rows() —— 它就是给诊断用的完整状态表，
        // 取同名键即可，不必为设置浮层再往 WatermarkSwap 里加方法。
        java.util.Map<String, String> wm = WatermarkSwap.rows();
        card3.addView(kvRow(act, th, "覆写开关", safe(wm.get("覆写开关"))));
        card3.addView(hair(act, th));
        card3.addView(kvRow(act, th, "干净表", safe(wm.get("干净表"))));
        card3.addView(hair(act, th));
        card3.addView(kvRow(act, th, "最近成功", safe(wm.get("最近成功"))));
        root.addView(card3);

        // ---- 诊断报告 ----
        TextView report = Theme.text(act, "完整诊断报告", Theme.T_HEAD, Theme.ACCENT, true);
        report.setGravity(Gravity.CENTER);
        report.setPadding(0, Theme.dp(act, Theme.G_20), 0, Theme.dp(act, Theme.G_16));
        report.setClickable(true);
        report.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { DiagUi.copyReport(act); } catch (Throwable ignored) { }
            }
        });
        root.addView(report);

        ScrollView scroll = new ScrollView(act);
        scroll.setBackgroundColor(th.bg);
        scroll.addView(root);

        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(scroll);
        Window w = dlg.getWindow();
        if (w != null) {
            // v4.2：从贴底 sheet 改为居中卡片。
            //
            // 原来是 BOTTOM 对齐 + 四角只有上方圆角 + 高 78% 屏，
            // 观感是个"抽屉"。但这一页的内容（三组开关 + 状态）
            // 是**独立的一屏内容**，不是"从底部拉出来的附属面板"，
            // 贴底会让人以为还能往下拉。
            //
            // 改成四角全圆 + 居中 + 高度随内容（上限 78% 屏），
            // 跟作品信息浮层同一形态。
            final int radius = Theme.dp(act, Theme.R_CARD);
            w.setBackgroundDrawable(new GradientDrawable() {{
                setColor(th.bg);
                setCornerRadii(new float[]{
                        radius, radius,
                        radius, radius,
                        radius, radius,
                        radius, radius});
            }});
            w.setGravity(Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);

            int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.78f);
            int sideM = Theme.dp(act, Theme.G_16) * 2;
            // 居中卡片：左右各留 16dp，高度上限 78% 屏（内容少时自然收窄）
            w.setLayout(act.getResources().getDisplayMetrics().widthPixels - sideM, maxH);
        }
        // v1.57-UI：内容错峰进场（Emil 原则：进场绝不从虚无开始，
        // 起点是"稍小 + 透明 + 下移"，200ms 内走完，间隙 40ms 拉开节奏）。
        // 独立 App 的卡片用的是同一套参数，两边手感一致。
        try {
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (child == null) continue;
                child.setAlpha(0f);
                child.setTranslationY(Theme.dp(act, 8));
                child.animate().alpha(1f).translationY(0f)
                        .setStartDelay(40L * i)
                        .setDuration(200L)
                        .setInterpolator(com.aplm123.dl.ui.app.GlassKit.EASE_OUT)
                        .start();
            }
        } catch (Throwable ignored) { }

        dlg.show();
        // v4.2：居中卡片用中心缩放进场。
        //
        // v2.03 那套（bindSheet）是给贴底 sheet 做的「从下缘升起」，
        // pivot 固定在下缘中心。改成居中后那个 pivot 就不对了 ——
        // 会看到卡片从下往上弹再归位。
        //
        // Motion.in(card, anchor, window) 传 null anchor 时 pivot 取卡片中心，
        // 正是居中卡片要的「从中心长出」。
        Motion.in(root, null, dlg.getWindow());
    }

    /** MIUI 修复开关：写系统属性，system_server 下次启动时读取。 */
    private static void toggleMiMem(final Activity act) {
        final boolean next = !SysFix.enabled();
        SysFix.invalidate();
        try {
            // 需要 root：setprop persist.* 在 LSPosed 模块进程内通常无权限，
            // 失败时退化为写标记文件（SysFix 会读）。
            Runtime.getRuntime().exec(new String[]{
                    "su", "-c", "setprop " + PROP_MIMEM + " " + (next ? "1" : "0")
            });
        } catch (Throwable ignored) { }
        try {
            Process p = Runtime.getRuntime().exec(new String[]{
                    "su", "-c", "echo " + (next ? "1" : "0")
                            + " > /data/adb/aplm_mimem_fix"
            });
            p.waitFor();
        } catch (Throwable ignored) { }
        DiagUi.toast(act, next ? "已开启，重启手机后生效" : "已关闭，重启手机后生效");
    }

    // ---------------- 组件 ----------------

    /**
     * 「点一次切一档」的行为接口。
     *
     * 返回值就是右侧要显示的**新值** —— 让组件不必知道它切的是什么，
     * 调用方也不用回头再读一次（读的时机和落盘时机容易错开）。
     */
    private interface Stepper {
        String next();
    }

    /** 画质档位的中文标签。四档口径与 Settings 的 Q_* 一一对应。 */
    private static String qualityLabel(int level) {
        switch (level) {
            case Settings.Q_HIGH:  return "高清 1080p";
            case Settings.Q_MID:   return "中等 720p";
            case Settings.Q_SMALL: return "省流 540p";
            default:               return "自动";
        }
    }

    private static TextView groupLabel(Activity act, Theme th, String s) {
        // 对齐独立 App 的 Ui.sectionLabel：12sp、字距 0.08、段距 14/6。
        // 原来是 16/8，间距偏松，跟独立 App 摆在一起像两套东西。
        TextView t = Theme.text(act, s, Theme.T_MICRO, th.text3, false);
        t.setLetterSpacing(0.08f);
        t.setPadding(Theme.dp(act, Theme.G_4), Theme.dp(act, 14),
                     Theme.dp(act, Theme.G_4), Theme.dp(act, 6));
        return t;
    }

    private static LinearLayout card(Activity act, Theme th) {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        // v2.00：分组卡也带投影，与其它四张悬浮卡视觉一致。
        c.setBackground(th.floatingCard(act, Theme.R_CARD));
        // 内边距对齐独立 App 的卡片：横向 16、纵向 4（行自己带 12）
        int p = Theme.dp(act, Theme.G_16);
        c.setPadding(p, Theme.dp(act, 4), p, Theme.dp(act, 4));
        return c;
    }

    private static View hair(Activity act, Theme th) {
        View v = new View(act);
        v.setBackgroundColor(th.hair);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Theme.dp(act, 0.6f))));
        return v;
    }

    /** 开关行：左侧标签 + 副标题，右侧自绘胶囊。 */
    private static View toggleRow(Activity act, Theme th, String label, String subStr,
                                  boolean on, final Runnable toggle) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(act, Theme.G_12), 0, Theme.dp(act, Theme.G_12));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Theme.text(act, label, Theme.T_BODY, th.text, false));
        if (!TextUtils.isEmpty(subStr)) {
            TextView s = Theme.text(act, subStr, Theme.T_MICRO, th.text3, false);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setPadding(0, Theme.dp(act, 2), 0, 0);
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Pill pill = new Pill(act, th);
        pill.setChecked(on);
        row.addView(pill);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    toggle.run();
                    pill.toggle();
                } catch (Throwable ignored) { }
            }
        });
        return row;
    }

    /**
     * 点击循环行：左标签 + 副标题，右侧显示当前值。点一次切一档。
     *
     * 与 toggleRow 的区别只在于右侧 —— 布尔开关画胶囊，多档值画文字。
     * 两者共用同一套行高与内边距，叠在一张卡里不会看出是两套组件。
     */
    private static View tapRow(Activity act, Theme th, String label, String subStr,
                               String value, final Stepper stepper) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(act, Theme.G_12), 0, Theme.dp(act, Theme.G_12));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Theme.text(act, label, Theme.T_BODY, th.text, false));
        if (!TextUtils.isEmpty(subStr)) {
            TextView s = Theme.text(act, subStr, Theme.T_MICRO, th.text3, false);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setPadding(0, Theme.dp(act, 2), 0, 0);
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView val = Theme.text(act, value, Theme.T_CAP, Theme.ACCENT, false);
        val.setGravity(Gravity.END);
        val.setMaxLines(1);
        val.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(val, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    String next = stepper.next();
                    if (next != null) val.setText(next);
                } catch (Throwable ignored) { }
            }
        });
        return row;
    }

    /** 键值行：左标签右值，值右对齐。 */
    private static View kvRow(Activity act, Theme th, String k, String v) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Theme.dp(act, Theme.G_12), 0, Theme.dp(act, Theme.G_12));

        row.addView(Theme.text(act, k, Theme.T_BODY, th.text2, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = Theme.text(act, v, Theme.T_CAP, th.text, false);
        val.setMaxLines(1);
        val.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        val.setGravity(Gravity.END);
        row.addView(val, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        return row;
    }

    /** 自绘胶囊开关：不依赖宿主主题，颜色完全由 Theme 决定。 */
    private static final class Pill extends View {
        private final Theme th;
        private boolean on;

        Pill(Context c, Theme t) {
            super(c);
            this.th = t;
            setLayoutParams(new LinearLayout.LayoutParams(
                    Theme.dp(c, 46), Theme.dp(c, 28)));
        }

        void setChecked(boolean v) { on = v; invalidate(); }

        void toggle() { on = !on; invalidate(); }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            // v6.1：开关轨道色改走 Theme 的次级面（原来是就地硬编码的两个灰）
            p.setColor(on ? Theme.ACCENT
                          : (th.dark ? Theme.COUI_SURFACE_ALT_DARK
                                     : Theme.COUI_SURFACE_ALT_LIGHT));
            canvas.drawRoundRect(0, 0, w, h, r, r, p);

            float kr = r - Theme.dp(getContext(), 2);
            float cx = on ? (w - r) : r;
            // 滑块永远是白 —— 这是 ColorOS / 原生都遵守的（与主题无关）。
            p.setColor(0xffffffff);
            canvas.drawCircle(cx, h / 2f, kr, p);
        }
    }

    private static String safe(String s) {
        return s == null || s.length() == 0 ? "-" : s;
    }
}
