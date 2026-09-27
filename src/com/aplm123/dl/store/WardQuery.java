package com.aplm123.dl.store;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 插眼列表的**查询门面**（v1.60）。
 *
 * 为什么单独一层：UI（WardListSheet）要做搜索、类型筛选、排序、统计，
 * 这些是**展示逻辑**，不该散进 DAO（DAO 保持"一条 SQL 一件事"的纯净），
 * 也不该让 UI 直接拼 SQL。
 *
 * 全部方法都是同步的 —— 调用方（UI）负责丢到后台线程。
 * 数据量上限 500 条，内存里过滤完全够用。
 */
public final class WardQuery {

    /** 类型筛选项。value 为 null 表示不过滤。 */
    public static final class KindFilter {
        public static final String ALL = null;
        public static final String VIDEO = WardEntity.KIND_VIDEO;
        public static final String AUTHOR = WardEntity.KIND_AUTHOR;
        private KindFilter() {}
    }

    /** 排序方式。 */
    public static final int SORT_TIME_DESC = 0;   // 保存时间（新→旧）
    public static final int SORT_TIME_ASC  = 1;   // 保存时间（旧→新）
    public static final int SORT_TITLE     = 2;   // 标题/备注字母序

    private WardQuery() {}

    /**
     * 按条件取列表。
     *
     * @param kind   类型过滤；{@link KindFilter#ALL} 或 null = 全部
     * @param search 关键词；在 **备注 / 标题 / targetId** 里做不区分大小写的子串匹配。
     *               空或 null = 不过滤
     * @param sort   {@link #SORT_TIME_DESC} / {@link #SORT_TIME_ASC} / {@link #SORT_TITLE}
     */
    public static List<WardEntity> query(Context ctx, String kind, String search, int sort) {
        List<WardEntity> rows;
        try {
            rows = Ward.dao(ctx).query(kind);
        } catch (Throwable t) {
            return new ArrayList<>();
        }
        List<WardEntity> out = new ArrayList<>();
        String q = (search == null) ? null : search.trim().toLowerCase(java.util.Locale.US);
        for (WardEntity e : rows) {
            if (e == null) continue;
            if (q != null && !q.isEmpty() && !matches(e, q)) continue;
            out.add(e);
        }
        if (sort != SORT_TIME_DESC) {
            java.util.Collections.sort(out, new java.util.Comparator<WardEntity>() {
                @Override public int compare(WardEntity a, WardEntity b) {
                    if (sort == SORT_TIME_ASC) {
                        return Long.compare(a.createdAt, b.createdAt);
                    }
                    String x = a.display() == null ? "" : a.display();
                    String y = b.display() == null ? "" : b.display();
                    return x.compareToIgnoreCase(y);
                }
            });
        }
        // SORT_TIME_DESC 是 DAO 的默认顺序（created_at DESC），不用再排
        return out;
    }

    /** 备注 / 标题 / targetId 任一命中即算匹配（调用方已 lower case 关键词）。 */
    private static boolean matches(WardEntity e, String q) {
        return contains(e.note, q) || contains(e.title, q) || contains(e.targetId, q);
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(java.util.Locale.US).contains(q);
    }

    /** 各类型的条数统计：全部 / 视频 / 作者。 */
    public static Map<String, Integer> counts(Context ctx) {
        Map<String, Integer> out = new LinkedHashMap<>();
        try {
            WardDatabase.Dao db = Ward.dao(ctx);
            out.put("全部", db.count());
            out.put("视频", db.count(WardEntity.KIND_VIDEO));
            out.put("主页", db.count(WardEntity.KIND_AUTHOR));
        } catch (Throwable t) {
            out.put("全部", 0);
            out.put("视频", 0);
            out.put("主页", 0);
        }
        return out;
    }

    /**
     * 「动态分类」用的分组名清单。
     *
     * 参考实现有独立的分类表与分类管理页；我们暂时**不做分类表**，
     * 而是把备注里形如 `#标签` 的词提取出来当分类 —— 零额外存储，
     * 用户写备注时顺手就打上了。
     *
     * @return 出现过的 #标签，按出现次数降序
     */
    public static List<String> tags(Context ctx) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        try {
            for (WardEntity e : Ward.dao(ctx).query()) {
                if (e.note == null) continue;
                for (String t : extractTags(e.note)) {
                    Integer c = freq.get(t);
                    freq.put(t, c == null ? 1 : c + 1);
                }
            }
        } catch (Throwable ignored) { }
        List<String> out = new ArrayList<>(freq.keySet());
        java.util.Collections.sort(out, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                int ca = freq.get(a), cb = freq.get(b);
                return ca == cb ? a.compareTo(b) : cb - ca;
            }
        });
        return out;
    }

    /** 从一段文本里抽出 `#标签`（中日韩与字母数字都算，遇到空白/标点结束）。 */
    public static List<String> extractTags(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == '#') {
                int j = i + 1;
                StringBuilder b = new StringBuilder();
                while (j < s.length() && isTagChar(s.charAt(j))) {
                    b.append(s.charAt(j));
                    j++;
                }
                if (b.length() > 0) out.add(b.toString());
                i = j;
            } else {
                i++;
            }
        }
        return out;
    }

    /** 标签允许的字符：字母、数字、下划线，以及 CJK。 */
    private static boolean isTagChar(char c) {
        if (c == '_') return true;
        if (c >= '0' && c <= '9') return true;
        if (c >= 'a' && c <= 'z') return true;
        if (c >= 'A' && c <= 'Z') return true;
        // CJK 统一表意文字（含扩展 A 的一部分）
        if (c >= 0x4E00 && c <= 0x9FFF) return true;
        return false;
    }

    /** 删除一条。返回是否成功。 */
    public static boolean delete(Context ctx, WardEntity e) {
        if (e == null) return false;
        try {
            return Ward.dao(ctx).delete(e.kind, e.targetId);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 改备注。返回是否成功。 */
    public static boolean updateNote(Context ctx, WardEntity e, String note) {
        if (e == null) return false;
        try {
            return Ward.dao(ctx).updateNote(e.kind, e.targetId, note);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 清空全部。 */
    public static boolean clearAll(Context ctx) {
        try {
            Ward.db(ctx).clearAllTables();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 把列表导出成可复制的纯文本（与原 listText 同格式，便于粘贴分享）。 */
    public static String toText(List<WardEntity> rows) {
        if (rows == null || rows.isEmpty()) return "还没有插眼记录";
        StringBuilder b = new StringBuilder();
        for (WardEntity e : rows) {
            b.append(e.isVideo() ? "[视频] " : "[主页] ").append(e.display());
            if (e.note != null && !e.note.isEmpty()
                    && e.title != null && !e.title.isEmpty()
                    && !e.note.equals(e.title)) {
                // 备注与标题不同时都列出来，否则复制出去会丢信息
                b.append("  ·  ").append(e.title);
            }
            b.append('\n');
        }
        return b.toString().trim();
    }

    // ══════════════════ 统计（v1.60b）══════════════════

    /** 一条统计项：名称 + 条数 + 占比 + 可选头像。 */
    public static final class Stat {
        public final String name;
        public final int count;
        public final float ratio;       // 0..1
        public final String avatar;     // 可能为 null
        public final String sampleId;   // 代表项 id（点进去筛选用）

        Stat(String name, int count, float ratio, String avatar, String sampleId) {
            this.name = name;
            this.count = count;
            this.ratio = ratio;
            this.avatar = avatar;
            this.sampleId = sampleId;
        }
    }

    /**
     * 分类统计：按 `#标签` 聚合。
     *
     * 一条记录的备注可能有多个标签 → **每个标签都计一次**，
     * 所以各项之和会大于总条数。这是有意的：
     * 用户想知道"#教程 有多少条"，而不是"标签数加起来等于总数"。
     * 没有标签的记录归到「未分类」。
     */
    public static List<Stat> statsByTag(Context ctx) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        Map<String, String> sample = new LinkedHashMap<>();
        int total = 0;
        try {
            for (WardEntity e : Ward.dao(ctx).query()) {
                total++;
                List<String> ts = extractTags(e.note);
                if (ts.isEmpty()) {
                    bump(freq, "未分类");
                    if (!sample.containsKey("未分类")) sample.put("未分类", e.targetId);
                    continue;
                }
                java.util.LinkedHashSet<String> uniq = new java.util.LinkedHashSet<>(ts);
                for (String t : uniq) {
                    bump(freq, t);
                    if (!sample.containsKey(t)) sample.put(t, e.targetId);
                }
            }
        } catch (Throwable ignored) { }

        List<Stat> out = new ArrayList<>();
        int denom = Math.max(1, total);
        for (Map.Entry<String, Integer> en : freq.entrySet()) {
            out.add(new Stat(en.getKey(), en.getValue(),
                    en.getValue() / (float) denom, null, sample.get(en.getKey())));
        }
        sortStats(out);
        return out;
    }

    /**
     * 用户统计：按作者聚合（用 WardEntity.userKey()）。
     *
     * 同时带上该用户的一条头像 URL —— 统计页要显示头像。
     * 顺便统计「该用户下有几条视频 / 几条主页插眼」，但为保持 Stat 简单，
     * 这里只给总数；明细点进筛选后自然能看到。
     */
    public static List<Stat> statsByUser(Context ctx) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        Map<String, String> avatars = new LinkedHashMap<>();
        Map<String, String> sample = new LinkedHashMap<>();
        int total = 0;
        try {
            for (WardEntity e : Ward.dao(ctx).query()) {
                total++;
                String key = e.userKey();
                bump(freq, key);
                if (!avatars.containsKey(key) && e.avatar != null && !e.avatar.isEmpty()) {
                    avatars.put(key, e.avatar);
                }
                if (!sample.containsKey(key)) sample.put(key, e.targetId);
            }
        } catch (Throwable ignored) { }

        List<Stat> out = new ArrayList<>();
        int denom = Math.max(1, total);
        for (Map.Entry<String, Integer> en : freq.entrySet()) {
            out.add(new Stat(en.getKey(), en.getValue(),
                    en.getValue() / (float) denom, avatars.get(en.getKey()),
                    sample.get(en.getKey())));
        }
        sortStats(out);
        return out;
    }

    private static void bump(Map<String, Integer> m, String k) {
        Integer c = m.get(k);
        m.put(k, c == null ? 1 : c + 1);
    }

    /** 按条数降序，同数按名称排 —— 保证每次打开顺序稳定。 */
    private static void sortStats(List<Stat> out) {
        java.util.Collections.sort(out, new java.util.Comparator<Stat>() {
            @Override public int compare(Stat a, Stat b) {
                if (a.count != b.count) return b.count - a.count;
                return a.name.compareTo(b.name);
            }
        });
    }

    /** 全部记录的条数（统计页顶部显示）。 */
    public static int totalCount(Context ctx) {
        try {
            return Ward.dao(ctx).count();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 统计页导出：分类/用户统计转纯文本。 */
    public static String statsToText(String title, List<Stat> stats) {
        StringBuilder b = new StringBuilder(title).append('\n');
        if (stats == null || stats.isEmpty()) {
            return b.append("（暂无数据）").toString();
        }
        for (Stat s : stats) {
            b.append(s.name).append("  ")
             .append(s.count).append(" 条  ")
             .append(Math.round(s.ratio * 100)).append("%\n");
        }
        return b.toString().trim();
    }

    // ══════════════════ 标签管理（v1.60b）══════════════════

    /**
     * 把所有备注里的 `#oldTag` 改写成 `#newTag`，返回改动的条数。
     *
     * ⚠️ 实现要点：**不能做裸字符串替换**。
     * 若直接把备注里所有 "old" 换成 "new"，`#oldschool` 会被误改成 `#newschool`。
     * 所以走 `extractTags` 拿到**精确的标签列表**，只替换那些
     * "以 # 开头、且整段等于 old" 的位置。
     *
     * 做法：逐字符扫描，遇到 '#' 就往后吃标签字符，只有当吃到的整段
     * equals(old) 时才输出 new，否则原样输出 —— 一次遍历完成，不回头。
     */
    public static int renameTag(Context ctx, String oldTag, String newTag) {
        if (oldTag == null || oldTag.isEmpty() || newTag == null || newTag.isEmpty()) return 0;
        if (oldTag.equals(newTag)) return 0;
        String clean = newTag.startsWith("#") ? newTag.substring(1) : newTag;
        int changed = 0;
        try {
            WardDatabase.Dao db = Ward.dao(ctx);
            for (WardEntity e : db.query()) {
                if (e.note == null || e.note.isEmpty()) continue;
                String replaced = rewriteTag(e.note, oldTag, clean);
                if (!e.note.equals(replaced)) {
                    db.updateNoteById(e.id, replaced);
                    changed++;
                }
            }
        } catch (Throwable ignored) { }
        return changed;
    }

    /**
     * 从所有备注里摘掉 `#tag`，返回改动的条数。
     * 摘掉后如果是空串就留空串（不塞占位符，UI 会退回显示标题）。
     */
    public static int removeTag(Context ctx, String tag) {
        if (tag == null || tag.isEmpty()) return 0;
        int changed = 0;
        try {
            WardDatabase.Dao db = Ward.dao(ctx);
            for (WardEntity e : db.query()) {
                if (e.note == null || e.note.isEmpty()) continue;
                String replaced = rewriteTag(e.note, tag, null);
                if (!e.note.equals(replaced)) {
                    db.updateNoteById(e.id, replaced.trim());
                    changed++;
                }
            }
        } catch (Throwable ignored) { }
        return changed;
    }

    /**
     * 单遍扫描重写标签。
     *
     * @param to null = 删除该标签；否则替换成该名字（不含 #）
     *
     * 为什么手写扫描而不是正则：正则要把标签字符集重复写一遍，
     * 一旦两边不一致就会出现"能识别但替换不掉"的诡异行为。
     * 这里复用同一个 isTagChar 判据，**识别与替换必然一致**。
     */
    private static String rewriteTag(String s, String from, String to) {
        StringBuilder out = new StringBuilder(s.length() + 8);
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c != '#') {
                out.append(c);
                i++;
                continue;
            }
            // 读一整段标签
            int j = i + 1;
            int start = j;
            while (j < n && isTagChar(s.charAt(j))) j++;
            String tag = s.substring(start, j);
            if (tag.equals(from)) {
                if (to != null) out.append('#').append(to);
                // 删除时什么都不写
            } else {
                out.append('#').append(tag);
            }
            i = j;
        }
        // 清理因删除标签留下的多余空格（"a #x b" → "a b"，"a #x" → "a"）
        return out.toString().replaceAll("\\s{2,}", " ").trim();
    }
}
