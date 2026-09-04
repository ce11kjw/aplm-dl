package com.aplm123.dl.ui.dyyds;

import android.app.Application;
import android.content.Context;
import java.util.concurrent.CopyOnWriteArraySet;

/** aplm-dl 独立 APP 入口。1:1 对应 Dyyds MainApp 字段集合（功能注册表）。 */
public class MainApp extends Application {
    /** 已注册的功能 ID 集合。1:1 对应 Dyyds 的 CopyOnWriteArraySet 字段。 */
    public static final CopyOnWriteArraySet<String> REGISTRY = new CopyOnWriteArraySet<>();

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        for (com.aplm123.dl.FeatureRegistry.Feature f : com.aplm123.dl.FeatureRegistry.ALL) {
            REGISTRY.add(f.id);
        }
    }
}
