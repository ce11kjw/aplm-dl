package com.aplm123.dl.store;

import android.content.Context;

import com.aplm123.dl.hooks.Diag;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ★ v6.3（C4）：插眼/备注的导出与导入。
 *
 * 为什么是 JSON 而不是 CSV：备注里常见逗号、换行、引号，CSV 转义一不小心就把
 * 一整行拆错。JSON 用系统的 org.json（framework 自带，不引依赖）就够。
 *
 * 导入策略（merge）：按 kind + targetId 判定同一条。
 *   - 已存在 → 只在"本地备注为空且导入有备注"时补上备注，不覆盖用户已经写的
 *   - 不存在 → 新增
 * 这样重复导入同一份文件是幂等的，也不会把用户后来改的备注冲掉。
 */
public final class WardIO {

    private WardIO() {}

    /** 导出为 JSON 字符串。 */
    public static String export(Context ctx) {
        try {
            List<WardEntity> rows = WardQuery.query(ctx, WardQuery.KindFilter.ALL, null,
                    WardQuery.SORT_TIME_ASC);
            JSONObject root = new JSONObject();
            root.put("app", "aplm-dl");
            root.put("schema", 1);
            root.put("exportedAt", System.currentTimeMillis());
            root.put("count", rows.size());
            JSONArray arr = new JSONArray();
            for (WardEntity e : rows) {
                JSONObject o = new JSONObject();
                o.put("kind", e.kind);
                o.put("targetId", e.targetId == null ? "" : e.targetId);
                o.put("title", e.title == null ? "" : e.title);
                o.put("note", e.note == null ? "" : e.note);
                o.put("createdAt", e.createdAt);
                o.put("avatar", e.avatar == null ? "" : e.avatar);
                o.put("nick", e.nick == null ? "" : e.nick);
                arr.put(o);
            }
            root.put("items", arr);
            return root.toString(2);
        } catch (Throwable t) {
            Diag.error("wardExport", t);
            return null;
        }
    }

    /** 导入结果。 */
    public static final class Result {
        public int added;
        public int noteFilled;
        public int skipped;
        public String error;

        public String summary() {
            if (error != null) return "导入失败：" + error;
            return "新增 " + added + " 条，补备注 " + noteFilled
                    + " 条，跳过 " + skipped + " 条";
        }
    }

    /**
     * 从 JSON 字符串导入（合并语义，见类注释）。
     * 解析失败时 Result.error 有值，不抛异常 —— 调用方是 UI 线程。
     */
    public static Result importJson(Context ctx, String json) {
        Result r = new Result();
        try {
            if (json == null || json.trim().isEmpty()) {
                r.error = "内容为空";
                return r;
            }
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("items");
            if (arr == null) {
                r.error = "缺少 items 数组";
                return r;
            }

            // 现有数据建索引，避免每条都全表查一次
            List<WardEntity> existing = WardQuery.query(ctx, WardQuery.KindFilter.ALL, null,
                    WardQuery.SORT_TIME_ASC);
            java.util.HashMap<String, WardEntity> idx = new java.util.HashMap<>();
            for (WardEntity e : existing) idx.put(key(e.kind, e.targetId), e);

            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) { r.skipped++; continue; }
                String kind = o.optString("kind", WardEntity.KIND_VIDEO);
                String targetId = o.optString("targetId", "");
                String title = o.optString("title", "");
                String note = o.optString("note", "");
                String avatar = o.optString("avatar", "");
                String nick = o.optString("nick", "");
                long createdAt = o.optLong("createdAt", System.currentTimeMillis());

                if (targetId.isEmpty()) { r.skipped++; continue; }

                WardEntity hit = idx.get(key(kind, targetId));
                if (hit != null) {
                    // 已存在：只在本地没备注时补
                    boolean localEmpty = hit.note == null || hit.note.isEmpty();
                    if (localEmpty && !note.isEmpty()) {
                        if (WardQuery.updateNote(ctx, hit, note)) r.noteFilled++;
                        else r.skipped++;
                    } else {
                        r.skipped++;
                    }
                    continue;
                }

                // 新增（Ward.dao(ctx) 是 WardDatabase 的 DAO 进入点）
                boolean ok = Ward.dao(ctx).insert(kind, targetId, title, note, avatar, nick);
                if (ok) {
                    r.added++;
                    idx.put(key(kind, targetId), new WardEntity(0L, kind, targetId,
                            title, note, createdAt, avatar, nick));
                } else {
                    r.skipped++;
                }
            }
        } catch (Throwable t) {
            Diag.error("wardImport", t);
            r.error = String.valueOf(t.getMessage());
        }
        return r;
    }

    private static String key(String kind, String targetId) {
        return (kind == null ? "" : kind) + "\u0000" + (targetId == null ? "" : targetId);
    }
}
