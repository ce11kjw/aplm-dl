package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Store;

/**
 * 下载历史（★ v2.7.0 新增）。
 *
 * 只存"最近 30 条成功记录"，一行一条：`MM-dd HH:mm | 作者 | 文案前 8 字`。
 * 用途很具体 —— 相册里翻了半天找不到刚存的那条时，能在面板里回看"刚才存了什么"。
 *
 * 为什么不写成 JSON/数据库：Store 是全量重写一个 properties 文件（App 侧还要过 su），
 * 30 行纯文本约 1KB，重写成本可以忽略；上数据库反而要新增一个 Feature 和一套迁移。
 */
final class HistoryLog {

    private static final String KEY = "dl_history";
    private static final int MAX = 30;
    /** 行分隔用真换行：Properties.store 会转义成 \n，load 能还原，不需要自己编码。 */
    private static final String NL = "\n";

    private HistoryLog() {}

    static void add(String author, String desc) {
        try {
            String a = cut(author, 10);
            String d = cut(desc, 12);
            String time = new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                    .format(new java.util.Date());
            String line = time + " | " + (a.length() == 0 ? "-" : a)
                    + (d.length() == 0 ? "" : " | " + d);

            String old = Store.getStr(KEY, "");
            StringBuilder b = new StringBuilder(line);
            int kept = 1;
            if (old.length() > 0) {
                for (String s : old.split(NL)) {
                    if (s.trim().length() == 0) continue;
                    if (kept >= MAX) break;
                    b.append(NL).append(s);
                    kept++;
                }
            }
            Store.setStr(KEY, b.toString());
        } catch (Throwable ignored) { }
    }

    static String text() {
        try {
            String all = Store.getStr(KEY, "");
            if (all.trim().length() == 0) {
                return "还没有下载记录。\n存过视频之后，这里会列出最近 30 条。";
            }
            StringBuilder b = new StringBuilder();
            int n = 0;
            for (String s : all.split(NL)) {
                if (s.trim().length() == 0) continue;
                n++;
                b.append(n).append(". ").append(s).append('\n');
            }
            return b.toString().trim();
        } catch (Throwable t) {
            return "读取失败";
        }
    }

    static int count() {
        try {
            String all = Store.getStr(KEY, "");
            if (all.trim().length() == 0) return 0;
            int n = 0;
            for (String s : all.split(NL)) if (s.trim().length() > 0) n++;
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    static void clear() {
        try { Store.setStr(KEY, ""); } catch (Throwable ignored) { }
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\r\\n|]+", " ").trim();
        if (t.length() > max) t = t.substring(0, max);
        return t;
    }
}
