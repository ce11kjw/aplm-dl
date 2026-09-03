package com.aplm123.dl.test;

import android.content.Context;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

final class Models {
    private static final Set<String> SEEN = new HashSet<>();
    private Models() {}
    static void report(Context c, Object value, String source) {
        if (value == null) return;
        Class<?> k = value.getClass();
        if (k.getName().startsWith("java.") || k.getName().startsWith("android.")) return;
        String key = k.getName();
        synchronized (SEEN) { if (SEEN.contains(key)) return; SEEN.add(key); }
        StringBuilder b = new StringBuilder("{\"source\":").append(Json.q(source));
        b.append(",\"class\":").append(Json.q(key)).append(",\"fields\":[");
        int count = 0;
        for (Class<?> x=k; x!=null && x!=Object.class && count<120; x=x.getSuperclass()) {
            for (Field f:x.getDeclaredFields()) {
                if (!Safe.interesting(f.getName())) continue;
                if (count++>0)b.append(',');
                b.append("{\"name\":").append(Json.q(f.getName())).append(",\"type\":").append(Json.q(f.getType().getName())).append('}');
            }
        }
        b.append("]}");
        Reporter.send(c,"models",b.toString(),0);
    }
}
