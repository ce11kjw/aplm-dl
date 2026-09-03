package com.aplm123.dl.test;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/** 只采集类名、字段名、字段类型；不读取任何字段值。 */
final class Models {
    private static final Set<String> SEEN = new HashSet<>();
    private Models() {}
    static void report(Context c, Object value, String source) {
        if (value == null) return;
        Class<?> k = value.getClass();
        synchronized (SEEN) { if (!SEEN.add(k.getName())) return; }
        StringBuilder b = new StringBuilder(4096);
        b.append("{\"source\":").append(Json.q(source))
         .append(",\"class\":").append(Json.q(k.getName()))
         .append(",\"super\":").append(Json.q(k.getSuperclass()==null?"":k.getSuperclass().getName()))
         .append(",\"fields\":[");
        int n = 0;
        for (Class<?> x = k; x != null && x != Object.class && n < 400; x = x.getSuperclass()) {
            for (Field f : x.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (n++ > 0) b.append(',');
                b.append("{\"n\":").append(Json.q(f.getName()))
                 .append(",\"t\":").append(Json.q(f.getType().getName())).append('}');
                if (n >= 400) break;
            }
        }
        b.append("]}");
        Reporter.send(c, "models", b.toString(), 0);
    }
}
