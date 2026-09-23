package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.AwemeModel;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.hooks.StatsModel;
import com.aplm123.dl.util.Refl;

import de.robv.android.xposed.XposedBridge;

/**
 * 画质诊断面板。居中悬浮卡（与 VideoInfoSheet 同一套视觉）。
 *
 * 为什么此前一直指向运行诊断：v1.9 起这个类就没写，Actions 里挂账 ——
 * 注释写明「QualitySheet 未实现，暂指向运行诊断」。用户问起才补上。
 *
 * 内容：当前画质档（可切换）、分辨率、时长、高清/省流两档地址（点击复制）、
 * 保存按钮。地址是点击复制而不是全文展示 —— CDN 签名串四百多字符，
 * 展示出来既看不清也撑爆卡片。
 */
public final class QualitySheet {
    private static final String TAG = "aplm-dl/quality";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private QualitySheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx);
                } catch (Throwable t) {
                    Diag.error("qualitySheet", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "画质诊断打开失败：" + t);
                }
            }
        });
    }

    private static void build(final Activity act) {
        final Object aweme = AwemeHook.current();
        if (aweme == null) {
            DiagUi.toast(act, "还没读到作品数据，滑一下再试");
            return;
        }
        float d = act.getResources().getDisplayMetrics().density;
        // v1.86：色值改走 Theme，不再各写一套。
        // 深浅判据仍用 PanelKit.isDark（它读宿主 DecorView，
        // 在宿主强制主题时比 Configuration 更准），但取 Theme 的对应表。
        boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        Theme thDark = Theme.of(act);
        // Theme.of 按 Configuration 判深浅；若与 PanelKit 结论不一致，
        // 用同值构造一个符合宿主观感的主题对象。
        Theme th = (thDark.dark == dark) ? thDark : Theme.forDark(dark);
        int cBg    = th.bg;
        int cTitle = th.text;
        int cValue = th.text2;
        int cLabel = th.text3;
        int cDiv   = th.hair;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        root.setPadding(pad, (int) (18 * d), pad, pad);
        // v2.00/v2.01：磨砂玻璃卡底。
        root.setBackground(Theme.floatingCard(th, act, cBg, Theme.R_CARD));

        TextView title = text(act, "画质诊断", 22, cTitle);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        // ---- 画质：一个分组容器包住全部行 ----
        //
        // v4.6（做法 A）：原来是裸行直接排在 root 上，全文只有一条分隔线，
        // 看起来像"列表漏了容器"。现在与模块设置、作品信息同构：
        // 分组标题 + 卡片容器 + 内缩分隔线。
        root.addView(sectionLabel(act, "画质", cLabel));
        LinearLayout qCard = group(act, th);

        final TextView qualityValue = text(act, qualityText(act), 16, cValue);
        qCard.addView(row(act, "当前画质", qualityValue, cTitle));
        qCard.addView(actionPill(act, Settings.preferSmall(act) ? "切换到高清" : "切换到省流",
                new Runnable() {
                    @Override public void run() {
                        boolean small = Settings.togglePreferSmall(act);
                        qualityValue.setText(qualityText(act));
                        DiagUi.toast(act, small ? "已切到省流画质" : "已切到高清画质");
                    }
                }));
        qCard.addView(dividerIn(act, cDiv));

        // ---- 分辨率 / 时长 ----
        String res = "-";
        try {
            Object video = Refl.field(aweme, "video");
            Object w = video == null ? null : Refl.field(video, "width");
            Object h = video == null ? null : Refl.field(video, "height");
            if (w != null && h != null) res = w + " × " + h;
        } catch (Throwable ignored) { }
        qCard.addView(row(act, "分辨率", text(act, res, 16, cValue), cTitle));
        qCard.addView(dividerIn(act, cDiv));
        qCard.addView(row(act, "视频时长", text(act, StatsModel.durationText(aweme), 16, cValue), cTitle));
        root.addView(qCard, cardLp(act));

        // ---- 两档地址（点击复制全文）----
        final String hq = AwemeModel.videoUrl(aweme, false);
        final String sq = AwemeModel.videoUrl(aweme, true);
        root.addView(sectionLabel(act, "下载地址", cLabel));
        LinearLayout uCard = group(act, th);
        uCard.addView(urlRow(act, "高清地址", hq, cTitle, cValue, cLabel));
        uCard.addView(dividerIn(act, cDiv));
        uCard.addView(urlRow(act, "省流地址", sq, cTitle, cValue, cLabel));
        root.addView(uCard, cardLp(act));

        root.addView(actionPill(act, "保存当前视频", new Runnable() {
            @Override public void run() { AwemeHook.saveCurrent(act); }
        }));

        ScrollView scroll = new ScrollView(act);
        scroll.addView(root);

        // v2.03：动画 + 窗口参数统一走 Motion.panel（高度自适应）。
        Motion.panel(act, scroll, 0.86f, 0f, AwemeHook.triggerView);
    }

    private static String qualityText(Context ctx) {
        return Settings.preferSmall(ctx) ? "省流（playAddrLowbr）" : "高清（playAddr）";
    }

    /** label 在左、给定 value View 在右的一行。 */
    private static View row(Context ctx, String label, TextView value, int cTitle) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (13 * d), 0, (int) (13 * d));
        r.addView(text(ctx, label, 16, cTitle),
                new LinearLayout.LayoutParams((int) (96 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(value, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    /** 地址行：label 上、单行截断的地址下，点击复制全文。 */
    private static View urlRow(Context ctx, final String label, final String url,
                               int cTitle, int cValue, int cLabel) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        col.addView(text(ctx, label, 14, cLabel));
        TextView u = text(ctx, brief(url), 13, cValue);
        u.setMaxLines(1);
        u.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        col.addView(u);
        if (url != null && !url.isEmpty()) {
            col.setClickable(true);
            col.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    DiagUi.copyText(v.getContext(), url, label + "已复制");
                }
            });
        }
        return col;
    }

    /** 红色胶囊按钮（与 VideoInfoSheet 的复制文案同款）。 */
    private static View actionPill(Context ctx, String label, final Runnable action) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextSize(Theme.T_BODY);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(0xffffffff);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(Theme.ACCENT);
        bbg.setCornerRadius((int) (Theme.R_ROW * d));
        btn.setBackground(bbg);
        btn.setClickable(true);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    action.run();
                } catch (Throwable t) {
                    Diag.error("qualityAction", t);
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (10 * d);
        btn.setLayoutParams(lp);
        return btn;
    }

    /** 地址太长，卡片里只给个样子；点一下复制全文。 */
    private static String brief(String url) {
        if (url == null) return "（取不到 —— 停在视频上再开一次）";
        return url.length() <= 72 ? url : url.substring(0, 36) + " … " + url.substring(url.length() - 24);
    }

    /** 分组标题：12sp、字距 0.08，与模块设置一致。 */
    private static TextView sectionLabel(Context ctx, String s, int color) {
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(Theme.T_MICRO);
        t.setTextColor(color);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, (int) (Theme.G_SECTION_TOP * d), 0,
                (int) (Theme.G_SECTION_BOTTOM * d));
        return t;
    }

    /** 内缩分隔线：让线"属于行"而不是"属于面板"。 */
    private static View dividerIn(Context ctx, int color) {
        float d = ctx.getResources().getDisplayMetrics().density;
        View v = new View(ctx);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = (int) (14 * d);
        v.setLayoutParams(lp);
        return v;
    }

    /** 分组容器：surfaceAlt 平铺，与外层 floatingCard 拉开一档。 */
    private static LinearLayout group(Context ctx, Theme th) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding((int) (16 * d), (int) (4 * d), (int) (16 * d), (int) (4 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(th.surfaceAlt);
        g.setCornerRadius((int) (Theme.R_ROW * d));
        c.setBackground(g);
        return c;
    }

    /** 分组容器的外边距。 */
    private static LinearLayout.LayoutParams cardLp(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (Theme.G_CARD_GAP * d);
        return lp;
    }

    private static View divider(Context ctx, int color) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static TextView text(Context ctx, String s, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
}
