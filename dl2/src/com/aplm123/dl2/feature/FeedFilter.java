package com.aplm123.dl2.feature;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.Hosts;
import com.aplm123.dl2.core.L;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 关键词过滤打在内容上，不打在私信上。
 * TikTok：FeedItemList 返回前拿掉命中的视频和直播。
 * X：时间线格子绑上之后，正文命中就把这一格收起来。私信、输入框不动。
 */
public final class FeedFilter {

    private static final String TAG = "feed";
    private static final String[] TEXT_METHODS = {
            "getDesc", "getTitle", "getContentDesc", "getSearchDesc"
    };
    private static volatile boolean tt;
    private static volatile boolean x;
    private static final WeakHashMap<View, Integer> HIDDEN = new WeakHashMap<View, Integer>();

    private FeedFilter() {}

    public static int tiktok(ClassLoader cl) {
        if (tt) return 1;
        Class<?> list;
        try {
            list = Class.forName("com.ss.android.ugc.aweme.feed.model.FeedItemList", false, cl);
        } catch (Throwable t) {
            L.w(TAG, "没有 FeedItemList");
            return 0;
        }
        int n = 0;
        for (String name : new String[]{"getItems", "getAwemeList"}) {
            try {
                XposedBridge.hookAllMethods(list, name, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (!(r instanceof List)) return;
                        List<?> src = (List<?>) r;
                        if (src.isEmpty()) return;
                        ArrayList<Object> kept = new ArrayList<Object>();
                        int video = 0;
                        int live = 0;
                        boolean noisy = false;
                        for (int i = 0; i < src.size(); i++) {
                            Object item = src.get(i);
                            int kind = kindOf(item);
                            if (kind == 0) {
                                kept.add(item);
                                continue;
                            }
                            String text = textOf(item);
                            if (!AyuText.blocks(text, kind == 2)) {
                                kept.add(item);
                                continue;
                            }
                            if (kind == 2) live++;
                            else video++;
                            if (!AyuText.silent(text)) noisy = true;
                        }
                        if (video + live == 0) return;
                        param.setResult(kept);
                        if (noisy) {
                            L.r(TAG, "tt", "信息流拿掉 视频 " + video + " · 直播 " + live);
                        }
                    }
                });
                n++;
            } catch (Throwable t) {
                L.w(TAG, name + " 没挂上: " + t);
            }
        }
        if (n > 0) {
            tt = true;
            L.i(TAG, "TikTok 关键词过滤挂在 FeedItemList ×" + n);
        }
        return n > 0 ? 1 : 0;
    }

    /** 子类自己实现 onBind 时，父类钩子根本不会走到。改在正文 setText 时收起所在的那一格。 */
    public static int x() {
        if (x) return 1;
        x = true;
        L.i(TAG, "X 关键词过滤走正文");
        return 1;
    }

    public static void onCaption(TextView tv, String next) {
        try {
            android.content.Context c = Ctx.get();
            if (c == null || !Hosts.isX(c.getPackageName())) return;
            if (tv == null || isField(tv)) return;
            View row = rowOf(tv);
            if (row == null || direct(row)) return;
            StringBuilder sb = new StringBuilder();
            if (next != null) sb.append(next).append('\n');
            boolean live = collect(row, sb, 0);
            String text = sb.toString();
            if (AyuText.blocks(text, live)) {
                hide(row);
                if (!AyuText.silent(text)) L.r(TAG, "x", "收起一条内容");
            } else {
                show(row);
            }
        } catch (Throwable ignored) { }
    }

    private static View rowOf(View v) {
        View cur = v;
        android.view.ViewParent p = v.getParent();
        for (int i = 0; i < 8 && p instanceof View; i++) {
            String n = p.getClass().getName();
            if (n.contains("RecyclerView") || n.contains("ViewPager")) return cur;
            cur = (View) p;
            p = cur.getParent();
        }
        return null;
    }

    /** 0 不是作品，1 视频，2 直播。 */
    private static int kindOf(Object item) {
        if (item == null) return 0;
        String name = item.getClass().getName();
        if (!name.contains("Aweme")) return 0;
        try {
            Object room = XposedHelpers.callMethod(item, "getRoom");
            if (room != null) return 2;
        } catch (Throwable ignored) { }
        try {
            Object id = XposedHelpers.callMethod(item, "getLiveId");
            if (id instanceof Number && ((Number) id).longValue() > 0L) return 2;
        } catch (Throwable ignored) { }
        return 1;
    }

    private static String textOf(Object item) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < TEXT_METHODS.length; i++) {
            try {
                Object v = XposedHelpers.callMethod(item, TEXT_METHODS[i]);
                if (v instanceof String && ((String) v).length() > 0) {
                    sb.append(v).append('\n');
                }
            } catch (Throwable ignored) { }
        }
        try {
            Object room = XposedHelpers.callMethod(item, "getRoom");
            if (room != null) appendStrings(room, sb);
        } catch (Throwable ignored) { }
        return sb.toString();
    }

    private static void appendStrings(Object o, StringBuilder sb) {
        Class<?> c = o.getClass();
        int n = 0;
        while (c != null && c != Object.class && n < 12) {
            Field[] fs = c.getDeclaredFields();
            for (int i = 0; i < fs.length && n < 12; i++) {
                if (fs[i].getType() != String.class) continue;
                try {
                    fs[i].setAccessible(true);
                    Object v = fs[i].get(o);
                    if (v instanceof String && ((String) v).length() > 0) {
                        sb.append(v).append('\n');
                        n++;
                    }
                } catch (Throwable ignored) { }
            }
            c = c.getSuperclass();
        }
    }

    private static boolean direct(View item) {
        String blob = item.getClass().getName();
        android.view.ViewParent p = item.getParent();
        for (int i = 0; i < 4 && p != null; i++) {
            blob = blob + " " + p.getClass().getName();
            p = p.getParent();
        }
        String low = blob.toLowerCase(Locale.ROOT);
        return low.contains("dmv2") || low.contains("directmessage") || low.contains("xchat")
                || low.contains("composer") || low.contains("messagebubble");
    }

    /** 返回这一格看起来是不是直播。 */
    private static boolean collect(View v, StringBuilder sb, int depth) {
        if (v == null || depth > 8 || sb.length() > 900) return false;
        boolean live = false;
        String cn = v.getClass().getName().toLowerCase(Locale.ROOT);
        if (cn.contains("live") || cn.contains("space")) live = true;
        if (v instanceof TextView && !isField(v)) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.length() > 0) {
                sb.append(t).append('\n');
                String s = t.toString();
                if (s.contains("直播") || s.toLowerCase(Locale.ROOT).contains(" live")) live = true;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), 24);
            for (int i = 0; i < n; i++) {
                if (collect(g.getChildAt(i), sb, depth + 1)) live = true;
            }
        }
        return live;
    }

    private static boolean isField(View v) {
        try {
            return Class.forName("android.widget." + "Edit" + "Text").isInstance(v);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void hide(View item) {
        if (!HIDDEN.containsKey(item)) {
            ViewGroup.LayoutParams lp = item.getLayoutParams();
            HIDDEN.put(item, lp == null ? Integer.valueOf(-3) : Integer.valueOf(lp.height));
        }
        item.setVisibility(View.GONE);
        ViewGroup.LayoutParams lp = item.getLayoutParams();
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            item.setLayoutParams(lp);
        }
    }

    private static void show(View item) {
        Integer h = HIDDEN.remove(item);
        if (h == null) return;
        item.setVisibility(View.VISIBLE);
        ViewGroup.LayoutParams lp = item.getLayoutParams();
        if (lp != null) {
            lp.height = h.intValue();
            item.setLayoutParams(lp);
        }
    }
}
