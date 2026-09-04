package com.aplm123.dl.ui.dyyds;

import android.app.Application;
import android.content.Context;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 1:1 仿 Dyyds 的 MainApp 字段结构。
 *  字段：CopyOnWriteArraySet<功能 ID>，与 Dyyds 字段位置一致。
 *  类名/方法名使用 aplm-dl 自己命名。
 */
public class MainApp extends Application {
    /** 已注册的功能 ID 集合（1:1 对应 Dyyds CopyOnWriteArraySet 字段）。 */
    public static final CopyOnWriteArraySet<String> REGISTRY = new CopyOnWriteArraySet<>();

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        for (com.aplm123.dl.FeatureRegistry.Feature f : com.aplm123.dl.FeatureRegistry.ALL) {
            REGISTRY.add(f.id);
        }
    }
}
