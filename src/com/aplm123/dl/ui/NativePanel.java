package com.aplm123.dl.ui;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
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

    /** 克隆 anchor 的外观做一个我们的行。失败返回 null（调用方回落自绘样式）。 */
    public static View cloneRow(View anchor, String text, final Runnable action) {
        try {
            View row = anchor.getClass().getDeclaredConstructor().newInstance();
            row.setTag(PanelKit.INJECTED_TAG);

            // 布局参数与内边距
            row.setLayoutParams(anchor.getLayoutParams());
            row.setPadding(anchor.getPaddingLeft(), anchor.getPaddingTop(),
                    anchor.getPaddingRight(), anchor.getPaddingBottom());
            row.setBackground(anchor.getBackground());
            row.setMinimumHeight(anchor.getMinimumHeight());
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { action.run(); } catch (Throwable t) { Diag.error("cloneRow", t); }
                }
            });

            // 子 TextView：镜像文字属性，正文换成我们的
            if (row instanceof ViewGroup) {
                mirrorChildren((ViewGroup) row, (ViewGroup) anchor, text);
            }
            return row;
        } catch (Throwable t) {
            Diag.error("cloneRow", t);
            return null;
        }
    }

    /** 递归镜像：结构照抄 anchor，第一个非空 TextView 换成我们的文字，其余清空。 */
    private static void mirrorChildren(ViewGroup dst, ViewGroup src, String ourText) {
        dst.removeAllViews();
        boolean[] swapped = {false};
        mirrorInto(dst, src, ourText, swapped);
    }

    private static void mirrorInto(ViewGroup dst, ViewGroup src, String ourText, boolean[] swapped) {
        for (int i = 0; i < src.getChildCount(); i++) {
            View child = src.getChildAt(i);
            View copy;
            try {
                copy = child.getClass().getDeclaredConstructor().newInstance();
            } catch (Throwable t) {
                continue;   // 构造不了的子控件（自定义 View）跳过
            }
            copy.setPadding(child.getPaddingLeft(), child.getPaddingTop(),
                    child.getPaddingRight(), child.getPaddingBottom());
            copy.setBackground(child.getBackground());

            if (copy instanceof TextView && child instanceof TextView) {
                TextView sc = (TextView) child;
                TextView dc = (TextView) copy;
                dc.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sc.getTextSize());
                dc.setTextColor(sc.getCurrentTextColor());
                dc.setTypeface(sc.getTypeface());
                dc.setGravity(sc.getGravity());
                if (!swapped[0]) {
                    dc.setText(ourText);
                    swapped[0] = true;
                } else if (sc.getText().length() > 0) {
                    dc.setText("");   // 副标题/角标类：镜像结构但不复制原生文案
                }
            }
            if (copy instanceof ViewGroup && child instanceof ViewGroup) {
                mirrorInto((ViewGroup) copy, (ViewGroup) child, ourText, swapped);
            }
            dst.addView(copy);
        }
    }

    /**
     * 接管原生"下载/Save video"按钮：换 onClick 为无水印下载。
     * 文字、图标、位置不动。返回接管数。
     */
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
            if (c instanceof TextView && c.isClickable() && !isOurs(c)) {
                String t = String.valueOf(((TextView) c).getText()).trim();
                if (t.equals("下载") || t.equals("Save video")) {
                    final View clicked = c;
                    c.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            AwemeHook.saveCurrent(v.getContext());
                        }
                    });
                    n[0]++;
                    continue;
                }
            }
            if (c instanceof ViewGroup) hijack((ViewGroup) c, seen, n, depth + 1);
        }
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
