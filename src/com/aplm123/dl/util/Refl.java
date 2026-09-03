package com.aplm123.dl.util;

import java.lang.reflect.Field;
import java.util.List;

/**
 * 反射取值。抖音的数据模型类名不混淆（Gson/序列化需要 keep），
 * 但字段名在不同版本/变体间有 camelCase 与 snake_case 两种写法，
 * 所以按候选名依次试。
 */
public final class Refl {
    private Refl() {}

    /**
     * 按候选字段名取值，沿类继承链向上找。
     * dou-plus 只查 getDeclaredField(当前类)，继承来的字段会漏，这里补上。
     */
    public static Object field(Object obj, String... names) {
        if (obj == null) return null;
        for (String name : names) {
            for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v != null) return v;
                } catch (NoSuchFieldException ignored) {
                    // 换下一个类/名字
                } catch (Throwable t) {
                    return null; // setAccessible 被拦或安全异常，放弃
                }
            }
        }
        return null;
    }

    /** 取 List 里第一个非空字符串。抖音的 urlList 是多 CDN 候选，首条通常最快。 */
    public static String firstString(Object listObj) {
        if (!(listObj instanceof List)) return null;
        for (Object o : (List<?>) listObj) {
            if (o instanceof String && !((String) o).isEmpty()) return (String) o;
        }
        return null;
    }

    /** 字段是 List 时返回，否则 null。 */
    public static List<?> list(Object obj, String... names) {
        Object v = field(obj, names);
        return (v instanceof List) ? (List<?>) v : null;
    }

    public static String string(Object obj, String... names) {
        Object v = field(obj, names);
        return (v instanceof String && !((String) v).isEmpty()) ? (String) v : null;
    }
}
