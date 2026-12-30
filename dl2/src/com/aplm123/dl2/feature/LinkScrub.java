package com.aplm123.dl2.feature;

import android.content.ClipData;
import android.content.ClipboardManager;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.util.Locale;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 复制分享链接时去掉追踪参数。只改查询串，不动域名和路径。
 * 认不出的文本原样放行。
 */
public final class LinkScrub implements Feature {

    private static final String TAG = "link";
    private static final String[] HOSTS = {
            "tiktok.com", "tiktokv.com", "x.com", "twitter.com"
    };
    private static final String[] DROP = {
            "utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term",
            "is_from_webapp", "sender_device", "sender_web_id",
            "ug_source", "ug_medium", "ug_campaign",
            "share_app_id", "share_link_id", "ref_src", "ref_url", "si", "_r", "_t"
    };

    private boolean hooked;

    @Override public String id() { return "link_scrub"; }
    @Override public String title() { return "分享链接去追踪"; }
    @Override public State state() { return hooked ? State.OK : State.NOT_FOUND; }
    @Override public String statusText() { return hooked ? "复制时会去掉追踪参数" : "没挂上"; }

    @Override public boolean install(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(ClipboardManager.class, "setPrimaryClip", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!Store.getBool(Store.K_LINK_SCRUB, true)) return;
                    if (param.args == null || param.args.length == 0) return;
                    if (!(param.args[0] instanceof ClipData)) return;
                    ClipData next = clean((ClipData) param.args[0]);
                    if (next != null) param.args[0] = next;
                }
            });
            hooked = true;
            L.i(TAG, "剪贴板已挂上");
            return true;
        } catch (Throwable t) {
            L.w(TAG, "剪贴板没挂上", t);
            return false;
        }
    }

    static ClipData clean(ClipData in) {
        if (in == null || in.getItemCount() == 0) return null;
        boolean changed = false;
        ClipData.Item first = in.getItemAt(0);
        CharSequence t0 = scrub(first.getText());
        if (t0 == null) t0 = first.getText();
        else changed = true;
        ClipData out = new ClipData(in.getDescription(), new ClipData.Item(t0));
        for (int i = 1; i < in.getItemCount(); i++) {
            ClipData.Item item = in.getItemAt(i);
            CharSequence t = scrub(item.getText());
            if (t != null) {
                changed = true;
                out.addItem(new ClipData.Item(t));
            } else {
                out.addItem(item);
            }
        }
        return changed ? out : null;
    }

    /** 有改动才返回新文本，否则 null。 */
    static CharSequence scrub(CharSequence raw) {
        if (raw == null) return null;
        String s = raw.toString();
        String low = s.toLowerCase(Locale.US);
        boolean hit = false;
        for (String h : HOSTS) {
            if (low.contains(h)) { hit = true; break; }
        }
        if (!hit) return null;
        String next = strip(s);
        return next.equals(s) ? null : next;
    }

    private static String strip(String s) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            int http = indexOfUrl(s, i);
            if (http < 0) {
                out.append(s.substring(i));
                break;
            }
            out.append(s.substring(i, http));
            int end = http;
            while (end < s.length() && !isStop(s.charAt(end))) end++;
            out.append(cleanUrl(s.substring(http, end)));
            i = end;
        }
        return out.toString();
    }

    private static int indexOfUrl(String s, int from) {
        int a = s.indexOf("https://", from);
        int b = s.indexOf("http://", from);
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
    }

    private static boolean isStop(char c) {
        return c <= ' ' || c == '"' || c == '\'' || c == ')' || c == ']' || c == '>' || c == '，' || c == '。';
    }

    private static String cleanUrl(String url) {
        int q = url.indexOf('?');
        if (q < 0) return url;
        int hash = url.indexOf('#', q);
        String query = hash < 0 ? url.substring(q + 1) : url.substring(q + 1, hash);
        String tail = hash < 0 ? "" : url.substring(hash);
        String host = url.substring(0, q).toLowerCase(Locale.US);
        boolean x = host.contains("x.com") || host.contains("twitter.com");
        StringBuilder kept = new StringBuilder();
        String[] parts = query.split("&");
        for (String part : parts) {
            if (part.length() == 0) continue;
            int eq = part.indexOf('=');
            String key = eq < 0 ? part : part.substring(0, eq);
            if (drop(key, x)) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(part);
        }
        if (kept.length() == 0) return url.substring(0, q) + tail;
        return url.substring(0, q) + "?" + kept + tail;
    }

    private static boolean drop(String key, boolean x) {
        for (String d : DROP) {
            if (d.equalsIgnoreCase(key)) return true;
        }
        return x && ("s".equalsIgnoreCase(key) || "t".equalsIgnoreCase(key));
    }
}
