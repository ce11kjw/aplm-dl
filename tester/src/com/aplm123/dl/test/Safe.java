package com.aplm123.dl.test;

import java.util.Locale;

final class Safe {
    private Safe() {}
    static String text(String s) {
        if (s == null) return "";
        s = s.replaceAll("https?://\\S+", "<url>").replaceAll("[A-Za-z0-9_-]{24,}", "<id>");
        s = s.replaceAll("\\d{6,}", "<num>");
        return s.length() > 80 ? s.substring(0, 80) : s;
    }
    static String type(Object o) { return o == null ? "null" : o.getClass().getName(); }
    static boolean interesting(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("video") || n.contains("image") || n.contains("music") || n.contains("cover") ||
               n.contains("author") || n.contains("user") || n.contains("comment") || n.contains("photo") ||
               n.contains("url") || n.contains("duration") || n.contains("aid") || n.contains("desc");
    }
}
