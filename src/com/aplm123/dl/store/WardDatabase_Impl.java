package com.aplm123.dl.store;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * WardDatabase 的具体实现。结构对齐 Dyyds 的
 * com.ss.android.ugc.awemes.WardDatabase_Impl：
 *   超类 WardDatabase · PUBLIC FINAL · 静态 1（int）· 实例 1 · direct 1 · virtual 6
 *
 * Dyyds 那边是 Room 注解处理器生成的类；这里手写，覆写同样 6 个方法。
 * virtual 6 与它一一对应：
 *   (LinkedHashMap)List   migrations
 *   ()Set                 requiredTypeConverters
 *   ()Dao                 dao
 *   ()LinkedHashMap       autoMigrations
 *   ()Config              config
 *   ()OpenHelper          openHelper
 */
public final class WardDatabase_Impl extends WardDatabase {

    /** 模式版本，对应 Dyyds 的静态 int。 */
    static final int IDENTITY_VERSION = 1;

    /** 生成期附带的状态，对应 Lyyds/ᲈᛸᛲᲇ;。 */
    final Tracker localTracker = new Tracker();

    WardDatabase_Impl(Context ctx) {
        super(ctx);
    }

    @Override
    public List<Object> migrations(LinkedHashMap<String, Object> autos) {
        return super.migrations(autos);
    }

    @Override
    public Set<Class<?>> requiredTypeConverters() {
        Set<Class<?>> out = new LinkedHashSet<>();
        out.add(WardEntity.class);
        out.add(Converters.class);
        return out;
    }

    @Override
    public Dao dao() {
        return super.dao();
    }

    @Override
    public LinkedHashMap<String, Object> autoMigrations() {
        return super.autoMigrations();
    }

    @Override
    public Config config() {
        return super.config();
    }

    @Override
    public OpenHelper openHelper() {
        return super.openHelper();
    }
}
