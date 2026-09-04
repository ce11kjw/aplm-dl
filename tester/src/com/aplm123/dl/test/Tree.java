package com.aplm123.dl.test;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;

/**
 * View 树序列化。
 *
 * 关键改进：读 View.mListenerInfo 判断到底挂了哪些监听器。
 * 上一版没这个信息，所以不知道长按面板里哪个容器是可插入的，
 * 结果把按钮塞到了标题栏 —— 那里根本收不到点击。
 */
public final class Tree {
    private static Field fListenerInfo;
    private static Field fClick, fLongClick, fTouch;

    static {
        try {
            fListenerInfo = View.class.getDeclaredField("mListenerInfo");
            fListenerInfo.setAccessible(true);
            Class<?> li = Class.forName("android.view.View$ListenerInfo");
            fClick = li.getDeclaredField("mOnClickListener");
            fLongClick = li.getDeclaredField("mOnLongClickListener");
            fTouch = li.getDeclaredField("mOnTouchListener");
            fClick.setAccessible(true);
            fLongClick.setAccessible(true);
            fTouch.setAccessible(true);
        } catch (Throwable ignored) {
            // 不同 ROM 字段名可能不同；拿不到就退化为只报 isClickable
        }
    }

    private Tree() {}

    static String dump(View root, String why) {
        StringBuilder b = new StringBuilder(32768);
        b.append("{\"why\":").append(Json.q(why)).append(",\"root\":");
        node(root, b, 0);
        return b.append('}').toString();
    }

    private static void node(View v, StringBuilder b, int depth) {
        if (v == null || depth > 22) { b.append("null"); return; }
        b.append('{');
        b.append("\"c\":").append(Json.q(v.getClass().getName()));
        b.append(",\"id\":").append(Json.q(idOf(v)));

        String label = labelOf(v);
        if (!label.isEmpty()) b.append(",\"txt\":").append(Json.q(Safe.text(label)));

        Rect r = new Rect();
        v.getGlobalVisibleRect(r);
        b.append(",\"b\":\"").append(r.left).append(',').append(r.top)
         .append(',').append(r.right).append(',').append(r.bottom).append('"');

        b.append(",\"vis\":").append(v.getVisibility() == View.VISIBLE);
        b.append(",\"shown\":").append(v.isShown());
        if (v.isClickable()) b.append(",\"clk\":true");
        if (v.isLongClickable()) b.append(",\"lclk\":true");
        if (!v.isEnabled()) b.append(",\"disabled\":true");

        // 真正挂了监听器的 View 才是可用的插入锚点
        String l = listeners(v);
        if (!l.isEmpty()) b.append(",\"ln\":\"").append(l).append('"');

        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = g.getChildCount();
            if (n > 0) {
                b.append(",\"n\":").append(n).append(",\"ch\":[");
                for (int i = 0; i < n; i++) {
                    if (i > 0) b.append(',');
                    node(g.getChildAt(i), b, depth + 1);
                }
                b.append(']');
            }
        }
        b.append('}');
    }

    /** 返回 "c" / "l" / "t" 的组合：click / longClick / touch 各挂了没。 */
    private static String listeners(View v) {
        if (fListenerInfo == null) return "";
        try {
            Object li = fListenerInfo.get(v);
            if (li == null) return "";
            StringBuilder s = new StringBuilder(3);
            if (fClick != null && fClick.get(li) != null) s.append('c');
            if (fLongClick != null && fLongClick.get(li) != null) s.append('l');
            if (fTouch != null && fTouch.get(li) != null) s.append('t');
            return s.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    static String idOf(View v) {
        try {
            int i = v.getId();
            if (i == View.NO_ID) return "";
            String full = v.getResources().getResourceName(i);
            int slash = full.indexOf('/');
            return slash < 0 ? full : full.substring(slash + 1);
        } catch (Throwable t) {
            return "";
        }
    }

    static String labelOf(View v) {
        CharSequence cd = v.getContentDescription();
        if (cd != null && cd.length() > 0) return cd.toString();
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null) return t.toString();
        }
        return "";
    }
}
