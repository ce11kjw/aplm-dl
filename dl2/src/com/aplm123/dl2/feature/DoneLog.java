package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Store;

/**
 * 已保存作品记录（★ v2.7.0 新增）。
 *
 * 只解决一件事：同一条作品点了两次「下载」，第二次先问一句，别在相册里堆两份。
 *
 * ===== 为什么用 Store 而不是自己开 SharedPreferences =====
 * Store 已经把「App 进程 vs 宿主进程各有一份 prefs」这件事处理掉了
 * （固定落 /data/local/tmp/aplm-shared/，App 侧经 su 写、宿主侧直接读）。
 * 这里跟着用，将来在 App 里做「下载历史」页面时能直接读到同一份数据。
 *
 * ===== 为什么是固定条数而不是全量 =====
 * Store 每次 setStr 都会重写整个 properties 文件。存几千条 ID 会让每次下载
 * 都多写几十 KB。200 条足够覆盖"刚存过又手滑点一次"这个真实场景。
 */
final class DoneLog {

    private static final String KEY = "done_ids";
    private static final int MAX = 200;

    private DoneLog() {}

    static boolean has(String id) {
        if (id == null || id.length() == 0) return false;
        try {
            String all = Store.getStr(KEY, "");
            if (all.length() == 0) return false;
            // 逗号分隔 + 首尾补逗号，避免 "12" 命中 "123"
            return ("," + all + ",").contains("," + id + ",");
        } catch (Throwable t) {
            return false;
        }
    }

    static void add(String id) {
        if (id == null || id.length() == 0) return;
        try {
            String all = Store.getStr(KEY, "");
            StringBuilder b = new StringBuilder(id);
            int kept = 1;
            if (all.length() > 0) {
                for (String s : all.split(",")) {
                    if (s.length() == 0 || s.equals(id)) continue;
                    if (kept >= MAX) break;
                    b.append(',').append(s);
                    kept++;
                }
            }
            Store.setStr(KEY, b.toString());
        } catch (Throwable ignored) { }
    }

    static int count() {
        try {
            String all = Store.getStr(KEY, "");
            if (all.length() == 0) return 0;
            int n = 0;
            for (String s : all.split(",")) if (s.length() > 0) n++;
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    static void clear() {
        try { Store.setStr(KEY, ""); } catch (Throwable ignored) { }
    }
}
