package com.aplm123.dl2.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ★ v2：功能注册与统一安装。
 *
 * 关键约束：**任何一个 Feature 抛异常都不能影响其他 Feature**。
 * v1 就是因为都塞在一个 AwemeHook 里，一处出错全盘皆输。
 */
public final class FeatureManager {

    private static final String TAG = "manager";
    private static final List<Feature> ALL = new ArrayList<>();
    private static volatile boolean installed;

    private FeatureManager() {}

    public static synchronized void register(Feature f) {
        if (f != null) ALL.add(f);
    }

    public static List<Feature> all() {
        return Collections.unmodifiableList(ALL);
    }

    /** 逐个安装，每个独立 try/catch。 */
    public static synchronized void installAll(ClassLoader cl) {
        if (installed) return;
        installed = true;
        for (Feature f : ALL) {
            try {
                boolean ok = f.install(cl);
                L.i(TAG, f.id() + " → " + (ok ? "已安装" : "未生效")
                        + " (" + f.state() + ") " + f.statusText());
            } catch (Throwable t) {
                L.e(TAG, f.id() + " 安装异常，已隔离", t);
            }
        }
    }

    public static Feature byId(String id) {
        for (Feature f : ALL) if (f.id().equals(id)) return f;
        return null;
    }
}
