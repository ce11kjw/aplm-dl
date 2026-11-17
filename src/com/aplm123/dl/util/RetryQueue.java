package com.aplm123.dl.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.aplm123.dl.hooks.Diag;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ★ v6.3（C7）：失败重试队列。
 *
 * 存什么：只存"重下需要的最小信息"，不存整个 aweme 对象 ——
 * 序列化一个混淆过的宿主对象既脆弱（字段名每版可能变）又臃肿。
 *
 *   kind      video / image / music / live
 *   url       真正的下载地址（TikTok 的播放地址带 expire，过期后必然失败，
 *             所以重试时会重新解析一次 aweme，而不是死磕这条旧 URL）
 *   awemeId   作品 id，重试时用它找回作品
 *   name      落盘文件名
 *   dir       目标目录（Movies / Pictures / Music）
 *   reason    上次失败原因，给用户看
 *   at        失败时间
 *   attempts  已尝试次数；超过上限就不再自动排队，避免死循环
 *
 * 存储上限 50 条，超出丢最旧的 —— 这是"救急队列"不是归档。
 */
public final class RetryQueue {

    private static final String PREFS = "aplm_dl_retry";
    private static final String KEY_ITEMS = "items";
    private static final int MAX_ITEMS = 50;
    /** 同一任务最多自动重试 3 次。 */
    public static final int MAX_ATTEMPTS = 3;

    public static final String KIND_VIDEO = "video";
    public static final String KIND_IMAGE = "image";
    public static final String KIND_MUSIC = "music";
    public static final String KIND_LIVE  = "live";

    public static final class Entry {
        public final String kind;
        public final String url;
        public final String awemeId;
        public final String name;
        public final String dir;
        public final String reason;
        public final long at;
        public final int attempts;

        public Entry(String kind, String url, String awemeId, String name,
                     String dir, String reason, long at, int attempts) {
            this.kind = kind; this.url = url; this.awemeId = awemeId;
            this.name = name; this.dir = dir; this.reason = reason;
            this.at = at; this.attempts = attempts;
        }

        public String label() {
            String n = name == null ? "" : name;
            if (n.length() > 28) n = n.substring(0, 28) + "…";
            return n;
        }
    }

    private static volatile SharedPreferences prefs;

    private RetryQueue() {}

    private static SharedPreferences of(Context ctx) {
        SharedPreferences p = prefs;
        if (p == null && ctx != null) {
            synchronized (RetryQueue.class) {
                p = prefs;
                if (p == null) {
                    try {
                        p = ctx.getApplicationContext()
                                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        prefs = p;
                    } catch (Throwable t) {
                        Diag.error("retryPrefs", t);
                    }
                }
            }
        }
        return p;
    }

    /** 记一条失败任务。attempts >= MAX 时不再入队（已经没救了，别让用户白点）。 */
    public static synchronized void add(Context ctx, String kind, String url,
                                        String awemeId, String name, String dir,
                                        String reason) {
        try {
            SharedPreferences p = of(ctx);
            if (p == null) return;

            // 同 awemeId + 同名 视为同一条，累加 attempts 而不是堆重复项
            List<Entry> list = all(ctx);
            int attempts = 1;
            for (int i = list.size() - 1; i >= 0; i--) {
                Entry e = list.get(i);
                if (eq(e.awemeId, awemeId) && eq(e.name, name)) {
                    attempts = e.attempts + 1;
                    list.remove(i);
                    break;
                }
            }
            if (attempts > MAX_ATTEMPTS) {
                Diag.error("retryGiveUp", new Exception("超过重试上限: " + name));
                save(ctx, list);
                return;
            }
            list.add(new Entry(kind, url, awemeId, name, dir, reason,
                    System.currentTimeMillis(), attempts));
            while (list.size() > MAX_ITEMS) list.remove(0);
            save(ctx, list);
        } catch (Throwable t) {
            Diag.error("retryAdd", t);
        }
    }

    /** 全部待重试项，按失败时间升序（先失败的先重试）。 */
    public static synchronized List<Entry> all(Context ctx) {
        List<Entry> out = new ArrayList<>();
        try {
            SharedPreferences p = of(ctx);
            if (p == null) return out;
            String raw = p.getString(KEY_ITEMS, "");
            if (raw == null || raw.isEmpty()) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Entry(
                        o.optString("kind", KIND_VIDEO),
                        o.optString("url", ""),
                        o.optString("awemeId", ""),
                        o.optString("name", ""),
                        o.optString("dir", ""),
                        o.optString("reason", ""),
                        o.optLong("at", 0L),
                        o.optInt("attempts", 1)));
            }
        } catch (Throwable t) {
            Diag.error("retryAll", t);
        }
        return out;
    }

    public static synchronized int count(Context ctx) {
        return all(ctx).size();
    }

    /** 移除一条（已成功或不想要了）。 */
    public static synchronized void remove(Context ctx, String awemeId, String name) {
        try {
            List<Entry> list = all(ctx);
            for (int i = list.size() - 1; i >= 0; i--) {
                Entry e = list.get(i);
                if (eq(e.awemeId, awemeId) && eq(e.name, name)) list.remove(i);
            }
            save(ctx, list);
        } catch (Throwable t) {
            Diag.error("retryRemove", t);
        }
    }

    public static synchronized void clear(Context ctx) {
        try {
            SharedPreferences p = of(ctx);
            if (p != null) p.edit().remove(KEY_ITEMS).apply();
        } catch (Throwable t) {
            Diag.error("retryClear", t);
        }
    }

    private static void save(Context ctx, List<Entry> list) {
        try {
            SharedPreferences p = of(ctx);
            if (p == null) return;
            JSONArray arr = new JSONArray();
            for (Entry e : list) {
                JSONObject o = new JSONObject();
                o.put("kind", e.kind);
                o.put("url", e.url == null ? "" : e.url);
                o.put("awemeId", e.awemeId == null ? "" : e.awemeId);
                o.put("name", e.name == null ? "" : e.name);
                o.put("dir", e.dir == null ? "" : e.dir);
                o.put("reason", e.reason == null ? "" : e.reason);
                o.put("at", e.at);
                o.put("attempts", e.attempts);
                arr.put(o);
            }
            p.edit().putString(KEY_ITEMS, arr.toString()).apply();
        } catch (Throwable t) {
            Diag.error("retrySave", t);
        }
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
