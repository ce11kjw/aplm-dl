package com.aplm123.dl.ui.dyyds;

import android.app.Application;
import android.content.Context;

import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 独立 APP 的 Application。
 *
 * 结构对齐 Dyyds 的 com.ss.android.ugc.awemes.MainApp：
 *   静态字段 2  CopyOnWriteArraySet（功能注册表）+ 全局单例句柄
 *   direct   2  <clinit> / <init>
 *   virtual  3  attachBaseContext(Context) / e([B)[B / onCreate()
 *
 * e([B)[B 在 Dyyds 侧是 native，属 DCC 壳的字符串解密入口（配套 libnative.so）。
 * aplm-dl 无加固也无那个 so，这里保留同名同签名的纯 Java 恒等实现，只为结构对齐。
 */
public final class MainApp extends Application {

    /** 已注册的功能 ID。放 Application 里让任何 Activity 都能直接读。 */
    static final CopyOnWriteArraySet<String> REGISTRY = new CopyOnWriteArraySet<>();

    /** 全局单例，对应 Dyyds 的第二个静态字段。 */
    static Holder holder;

    static {
        for (com.aplm123.dl.FeatureRegistry.Feature f : com.aplm123.dl.FeatureRegistry.ALL) {
            REGISTRY.add(f.id);
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        holder = new Holder(base == null ? null : base.getPackageName(), REGISTRY.size());
    }

    /** 与 Dyyds 同签名。见类注释：恒等实现，不做解密。 */
    public byte[] e(byte[] input) { return input; }

    @Override
    public void onCreate() {
        super.onCreate();
        if (holder == null) holder = new Holder(getPackageName(), REGISTRY.size());
    }

    static CopyOnWriteArraySet<String> registry() { return REGISTRY; }
}
