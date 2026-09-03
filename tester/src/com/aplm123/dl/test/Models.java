package com.aplm123.dl.test;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/** 只采集模型的类名、字段名和字段类型，不读取字段值。 */
final class Models {
    private static final Set<String> SEEN = new HashSet<>();
    private Models() {}
    static void report(Context c, Object value, String source) {
        if (c == null || value == null) return;
        Class<?> k = value.getClass();
        String key = c.getPackageName()+":"+k.getName();
        synchronized (SEEN) { if (!SEEN.add(key)) return; }
        StringBuilder b = new StringBuilder("{\"source\":").append(Json.q(source));
        b.append(",\"class\":").append(Json.q(k.getName())).append(",\"fields\":[");
        int count = 0;
        for (Class<?> x=k; x!=null && x!=Object.class && count<160; x=x.getSuperclass()) {
            for (Field f:x.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !Safe.interesting(f.getName())) continue;
                if (count++>0)b.append(',');
                b.append("{\"name\":").append(Json.q(f.getName()))
                 .append(",\"type\":").append(Json.q(f.getType().getName())).append('}');
                if (count>=160) break;
            }
        }
        b.append("]}"); Reporter.send(c,"models",b.toString(),0);
    }
}
