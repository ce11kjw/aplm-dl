package com.aplm123.dl.store;

import android.content.Context;

/**
 * 插眼库入口。
 *
 * 单独成类的原因：Dyyds 的 WardDatabase 只有 2 个 direct 方法（&lt;clinit&gt; 与 &lt;init&gt;），
 * 单例获取不在它身上。把 of() 放这里，WardDatabase 的结构才对得上。
 */
public final class Ward {
    private Ward() {}

    /** 单例。首次调用建库。 */
    public static WardDatabase db(Context c) {
        WardDatabase d = WardDatabase.instance;
        if (d == null) {
            synchronized (Ward.class) {
                d = WardDatabase.instance;
                if (d == null) {
                    d = new WardDatabase_Impl(c);
                    WardDatabase.instance = d;
                }
            }
        }
        return d;
    }

    /** 数据读写都走 DAO，与 Dyyds 一致。 */
    public static WardDatabase.Dao dao(Context c) {
        return db(c).dao();
    }
}
