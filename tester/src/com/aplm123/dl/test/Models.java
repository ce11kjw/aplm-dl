package com.aplm123.dl.test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 模型深度 dump：字段名 + 类型 + 值形状，递归两层。
 *
 * 上一版只 dump 字段名和类型，不看值 —— 结果不知道 playUrl 到底有没有内容、
 * List 里装的是什么、哪一路 UrlModel 是空的。适配时只能猜，猜错了才发现
 * Music 里没有 downloadUrl。这版把值形状也带上。
 *
 * 值处理原则：URL 只留 host+path（去水印判据在 path 上），
 * 长 id 换成 <id>，基本类型原样保留。
 */
public final class Models {
    /** 每个类只 dump 一次，否则 feed 滑动会把同一个类写几百遍。 */
    private static final Set<String> DONE = new HashSet<>();

    private Models() {}

    static void dump(Object obj, String source) {
        if (obj == null) return;
        String cls = obj.getClass().getName();
        synchronized (DONE) {
            if (DONE.size() > 400) return;
            if (!DONE.add(cls)) return;
        }
        StringBuilder b = new StringBuilder(8192);
        b.append("{\"src\":").append(Json.q(source))
         .append(",\"cls\":").append(Json.q(cls))
         .append(",\"f\":[");
        int n = fields(obj, b, 0, 0);
        b.append("],\"count\":").append(n).append('}');
        Dump.write("models", b.toString());
    }

    /** 返回已写出的字段数。depth 0 是本体，1 是嵌套一层。 */
    private static int fields(Object obj, StringBuilder b, int depth, int written) {
        Class<?> k = obj.getClass();
        for (Class<?> c = k; c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fs;
            try { fs = c.getDeclaredFields(); } catch (Throwable t) { continue; }
            for (Field f : fs) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (written >= 300) return written;
                Object v;
                try { f.setAccessible(true); v = f.get(obj); } catch (Throwable t) { continue; }

                if (written > 0) b.append(',');
                written++;
                b.append('{')
                 .append("\"n\":").append(Json.q(f.getName()))
                 .append(",\"t\":").append(Json.q(short_(f.getType().getName())))
                 .append(",\"v\":").append(Json.q(shape(v)));
                if (Safe.interesting(f.getName())) b.append(",\"hot\":true");
                b.append('}');

                // 嵌套一层：UrlModel / Video / Music 这些子对象的字段才是关键
                if (depth == 0 && v != null && isHostObject(v.getClass())) {
                    b.append(",{\"n\":").append(Json.q(f.getName() + ".*"))
                     .append(",\"t\":").append(Json.q("nested"))
                     .append(",\"v\":").append(Json.q(nested(v)))
                     .append('}');
                    written++;
                }
            }
        }
        return written;
    }

    /** 嵌套对象只取字段名=值形状的扁平串，不再递归。 */
    private static String nested(Object o) {
        StringBuilder s = new StringBuilder(512);
        Class<?> k = o.getClass();
        int i = 0;
        for (Class<?> c = k; c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fs;
            try { fs = c.getDeclaredFields(); } catch (Throwable t) { continue; }
            for (Field f : fs) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (i++ > 24) return s.toString();
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == null) continue;
                    if (s.length() > 0) s.append(' ');
                    s.append(f.getName()).append('=').append(shape(v));
                } catch (Throwable ignored) {}
            }
        }
        return s.toString();
    }

    /**
     * 值的"形状"：够判断字段有没有用，但不带走完整内容。
     * List 报元素类型和长度 —— 这是判断 images / url_list 结构的依据。
     */
    private static String shape(Object v) {
        if (v == null) return "null";
        if (v instanceof CharSequence) {
            String s = v.toString();
            if (s.isEmpty()) return "\"\"";
            if (s.startsWith("http")) return Safe.url(s);
            return Safe.text(s);
        }
        if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
        if (v instanceof Collection) {
            Collection<?> c = (Collection<?>) v;
            if (c.isEmpty()) return "[] 0";
            Object first = c.iterator().next();
            String et = first == null ? "?" : short_(first.getClass().getName());
            String head = (first instanceof CharSequence) ? " head=" + shape(first) : "";
            return "[" + et + "] " + c.size() + head;
        }
        if (v.getClass().isArray()) return "array";
        return short_(v.getClass().getName());
    }

    /** 宿主自己的类才值得展开，java.* / android.* 跳过。 */
    private static boolean isHostObject(Class<?> c) {
        String n = c.getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.")
            || n.startsWith("com.zhiliaoapp.");
    }

    private static String short_(String n) {
        if (n.startsWith("java.lang.")) return n.substring(10);
        if (n.startsWith("java.util.")) return n.substring(10);
        return n;
    }
}
