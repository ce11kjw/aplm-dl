package com.aplm123.dl.ui;

import android.app.Activity;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;

import java.util.HashSet;
import java.util.Set;

/**
 * v1.27：原生面板 1:1 复刻工具 + 原生"下载"接管。
 *
 * 用户给了三张截图，要求注入的按钮与原生面板一模一样。
 * 自建行无论怎么调都是"像但不是"，可靠实现是**克隆原生行**：
 * 从同一面板挑一个真实存在的原生按钮行，反射实例化同类、
 * 拷贝 LayoutParams/background/padding/字号字色，只换文字与点击。
 * 克隆行与原生行同种类同排版 —— 不用逐像素猜样式。
 */
public final class NativePanel {
    private NativePanel() {}

    /**
     * 克隆 anchor 的外观做一个我们的行。
     *
     * v1.28：反射实例化整行**已证伪** —— 真机日志（214643）显示面板子类是
     * 混淆类（0HXr/0BJ0/TuxTextView），getDeclaredConstructor 要么不可达
     * 要么要求构造参数，cloneRow 全 null → 整体回落自绘，用户看到
     * "还不是一模一样"。
     *
     * 改为**模板 clone**：新建普通 LinearLayout 外壳，拷贝 anchor 的
     * padding/background/minimumHeight/可用 LP，内部图标位=emoji 占位、
     * 文字行按 anchor 里 TuxTextView 的实测字号字色新建。
     * 结构对齐牺牲混淆子类，外观（间距/底色/字样）保持。
     */
    public static View cloneRow(View anchor, String text, final Runnable action) {
        try {
            float d = anchor.getResources().getDisplayMetrics().density;
            android.content.Context ctx = anchor.getContext();

            LinearLayout row = new LinearLayout(ctx);
            row.setTag(PanelKit.INJECTED_TAG);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(anchor.getPaddingLeft(), anchor.getPaddingTop(),
                    anchor.getPaddingRight(), anchor.getPaddingBottom());
            android.graphics.drawable.Drawable bg = anchor.getBackground();
            if (bg != null) row.setBackground(bg.getConstantState() == null
                    ? bg : bg.getConstantState().newDrawable());
            int mh = anchor.getMinimumHeight();
            if (mh > 0) row.setMinimumHeight(mh);
            // LayoutParams：宿主 LP 类不可反射构造时退 MATCH_PARENT WRAP
            try {
                ViewGroup.LayoutParams lp = anchor.getLayoutParams();
                if (lp != null) {
                    @SuppressWarnings("deprecation")
                    ViewGroup.LayoutParams cp = lp.getClass()
                            .getConstructor(int.class, int.class)
                            .newInstance(ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT);
                    row.setLayoutParams(cp);
                }
            } catch (Throwable ig) {
                row.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { action.run(); } catch (Throwable t) { Diag.error("cloneRow", t); }
                }
            });

            // 从 anchor 里实测文字样式（TuxTextView 或任意 TextView）
            TextView sample = firstText(anchor);
            int px = sample != null ? (int) sample.getTextSize() : (int) (16 * d);
            int color = sample != null ? sample.getCurrentTextColor() : 0xffe8e8ec;
            int left = (int) (14 * d);

            TextView icon = new TextView(ctx);
            icon.setText("⬇");
            icon.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
            icon.setTextColor(color);
            row.addView(icon);

            TextView tv = new TextView(ctx);
            tv.setText(text);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
            tv.setTextColor(color);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = left;
            tv.setLayoutParams(lp);
            row.addView(tv);
            return row;
        } catch (Throwable t) {
            Diag.error("cloneRow", t);
            return null;
        }
    }

    private static TextView firstText(View root) {
        if (root instanceof TextView) return (TextView) root;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = firstText(g.getChildAt(i));
                if (t != null && t.getText().length() > 0) return t;
            }
        }
        return null;
    }

    /**
     * 接管原生下载按钮：换 onClick 为无水印下载，文字/图标/位置不动。
     *
     * v1.28：真机日志（214643）证实接管 0 个 —— TikTok 长按面板的下载项
     * 叫「保存至相册」，且文字在 TuxTextView 里、可点击在外层 LinearLayout
     * （截图1 结构）。旧逻辑找"文本=下载 且 TextView 自身可点击"必然落空。
     *
     * 改法：命中词加「保存至相册/保存本地」；TextView 命中后沿 parent 链
     * 向上找最近的可点击容器接管（文字在内、点击在外）。
     */
    private static final String[] HIJACK_WORDS = {
        "下载", "Save video", "保存至相册", "保存本地",
    };

    public static int hijackNativeDownload(ViewGroup panel) {
        Set<View> seen = new HashSet<>();
        int[] n = {0};
        hijack(panel, seen, n, 0);
        if (n[0] > 0) Diag.nativeHooked += n[0];
        return n[0];
    }

    private static void hijack(ViewGroup g, Set<View> seen, int[] n, int depth) {
        if (depth > 8) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null || !seen.add(c)) continue;
            if (c instanceof TextView && !isOurs(c)) {
                String t = String.valueOf(((TextView) c).getText()).trim();
                boolean hit = false;
                for (String w : HIJACK_WORDS) {
                    if (t.equals(w) || t.contains(w)) { hit = true; break; }
                }
                if (hit) {
                    View target = clickableUp(c);   // 文字在内、点击在外
                    if (target != null && !isOurs(target)) {
                        target.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                AwemeHook.saveCurrent(v.getContext());
                            }
                        });
                        n[0]++;
                    }
                    continue;
                }
            }
            if (c instanceof ViewGroup) hijack((ViewGroup) c, seen, n, depth + 1);
        }
    }

    /** 沿 parent 链向上找最近的可点击容器；都不行则回退 TextView 自身。 */
    private static View clickableUp(View from) {
        View v = from;
        for (int i = 0; i < 4 && v != null; i++) {
            if (v.isClickable()) return v;
            ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        return from.isClickable() ? from : null;
    }

    /** 我们注入的行（INJECTED_TAG / OWN_TAG）不接管。 */
    private static boolean isOurs(View v) {
        Object tag = v.getTag();
        return PanelKit.INJECTED_TAG.equals(tag) || PanelKit.OWN_TAG.equals(tag);
    }

    /** 面板子树摘要（每行：类名短名+文本前20字+可点击+缩进），进诊断。 */
    public static String subtreeDump(ViewGroup panel) {
        StringBuilder b = new StringBuilder();
        dump(panel, 0, b);
        int len = b.length();
        return len > 1600 ? b.substring(0, 1600) + " …" : b.toString();
    }

    private static void dump(ViewGroup g, int depth, StringBuilder b) {
        if (depth > 5 || b.length() > 1700) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null) continue;
            String cn = c.getClass().getSimpleName();
            String txt = "";
            if (c instanceof TextView) {
                txt = String.valueOf(((TextView) c).getText());
                if (txt.length() > 20) txt = txt.substring(0, 20) + "…";
            }
            for (int k = 0; k < depth; k++) b.append("  ");
            b.append(cn).append(txt.isEmpty() ? "" : " 「" + txt + "」")
             .append(c.isClickable() ? " [可点]" : "").append('\n');
            if (c instanceof ViewGroup) dump((ViewGroup) c, depth + 1, b);
        }
    }
}
