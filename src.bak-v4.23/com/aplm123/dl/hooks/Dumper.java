package com.aplm123.dl.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 把宿主对象的真实结构打到 LSPosed 日志，用来定位被混淆的字段/方法名。
 *
 * 猜字段名是徒劳的 —— 宿主混淆后 video 可能叫 a / LIZ / 什么都可能。
 * 先看清结构再精准适配。定位完成后这个类就没用了，但留着方便下次宿主改版。
 */
public final class Dumper {
    private Dumper() {}

    private static final String TAG = "aplm-dl/dump";
    private static final int MAX_DEPTH = 3;
    /** 值太长就截断，日志里看不动 */
    private static final int MAX_VAL = 160;

    public static void dump(Object obj, String label) {
        XposedBridge.log(TAG + " ===== " + label + " =====");
        if (obj == null) {
            XposedBridge.log(TAG + " (null)");
            return;
        }
        XposedBridge.log(TAG + " class = " + obj.getClass().getName());
        dumpFields(obj, "", 0);
        dumpZeroArgMethods(obj);
        XposedBridge.log(TAG + " ===== end " + label + " =====");
    }

    /** 打字段。只打非空的，空字段没有信息量还刷屏。 */
    private static void dumpFields(Object obj, String prefix, int depth) {
        if (obj == null || depth > MAX_DEPTH) return;

        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                if (f.isSynthetic()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(obj);
                } catch (Throwable t) {
                    continue;
                }
                if (v == null) continue;

                String path = prefix + f.getName();
                XposedBridge.log(TAG + " " + indent(depth) + path
                        + " : " + f.getType().getSimpleName()
                        + " = " + brief(v));

                if (shouldRecurse(v, depth)) {
                    dumpFields(v, path + ".", depth + 1);
                }
            }
        }
    }

    /**
     * 只往下钻可能藏地址的容器：宿主自己的对象、以及 List 的首个元素。
     * 不钻基础类型和系统类，否则日志会爆。
     */
    private static boolean shouldRecurse(Object v, int depth) {
        if (depth >= MAX_DEPTH) return false;
        if (v instanceof List) {
            List<?> l = (List<?>) v;
            return !l.isEmpty() && isHostObject(l.get(0));
        }
        return isHostObject(v);
    }

    private static boolean isHostObject(Object v) {
        if (v == null) return false;
        String n = v.getClass().getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.");
    }

    /** 打无参方法名。getter 被混淆时靠这个找出真名。 */
    private static void dumpZeroArgMethods(Object obj) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        try {
            for (Method m : obj.getClass().getMethods()) {
                if (m.getParameterCount() != 0) continue;
                if (m.getDeclaringClass() == Object.class) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(m.getName()).append("->").append(m.getReturnType().getSimpleName());
                n++;
                // 分批打，单条日志过长会被截
                if (sb.length() > 600) {
                    XposedBridge.log(TAG + " methods: " + sb);
                    sb.setLength(0);
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " 列方法失败 " + t);
        }
        if (sb.length() > 0) XposedBridge.log(TAG + " methods: " + sb);
        XposedBridge.log(TAG + " 无参方法共 " + n + " 个");
    }

    /**
     * 值的简短表示。
     * List 里的字符串元素要打出内容 —— urlList 就是 List&lt;String&gt;，
     * 只打 "first=String" 等于什么都没说，而地址正是我们要找的东西。
     */
    private static String brief(Object v) {
        if (v instanceof List) {
            List<?> l = (List<?>) v;
            if (l.isEmpty()) return "List[0]";
            Object f = l.get(0);
            String first = (f instanceof String)
                    ? " first=" + brief(f)                       // 打内容
                    : " first=" + f.getClass().getSimpleName();  // 对象只打类型
            return "List[" + l.size() + "]" + first;
        }
        String s;
        try {
            s = String.valueOf(v);
        } catch (Throwable t) {
            return "<toString 失败>";
        }
        // 地址是重点，完整打出来才有用；其他长值截断
        boolean isUrl = s.startsWith("http");
        int limit = isUrl ? 400 : MAX_VAL;
        return s.length() > limit ? s.substring(0, limit) + "…" : s;
    }

    private static String indent(int d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d; i++) sb.append("  ");
        return sb.toString();
    }
}
