package com.aplm123.dl2.feature.twitter;

import com.aplm123.dl2.core.Store;

/**
 * X 下载历史（独立键 x_history，与 TikTok 的 dl_history 分开，互不混）。
 * 最近 30 条，一行一条：`MM-dd HH:mm | 文件名`。
 */
public final class TwHistory {

    public static final String KEY = "x_history";
    private static final int MAX = 30;

    private TwHistory() {}

    public static void add(String name) {
        try {
            String t = name == null ? "" : name.replaceAll("[\\r\\n|]+", " ").trim();
            if (t.length() > 28) t = t.substring(0, 28);
            String time = new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                    .format(new java.util.Date());
            String line = time + " | " + (t.length() == 0 ? "-" : t);

            String old = Store.getStr(KEY, "");
            StringBuilder b = new StringBuilder(line);
            int kept = 1;
            if (old.length() > 0) {
                for (String s : old.split("\n")) {
                    if (s.trim().length() == 0) continue;
                    if (kept >= MAX) break;
                    b.append('\n').append(s);
                    kept++;
                }
            }
            Store.setStr(KEY, b.toString());
        } catch (Throwable ignored) { }
    }
}
