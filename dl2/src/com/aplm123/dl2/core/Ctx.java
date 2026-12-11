package com.aplm123.dl2.core;

import android.content.Context;

/** 全局 Application Context（由 MainHook 在 onAppReady 时注入）。 */
public final class Ctx {

    private static volatile Context APP;

    private Ctx() {}

    public static void set(Context c) {
        if (c == null) return;
        Context app = c.getApplicationContext();
        APP = (app != null) ? app : c;
        // attach 之前 L 已经把日志攒在内存里（那时还没有 Context 可以投递），
        // 这里补推一次，App 才能看到「已注入」这类最早的几行。
        L.flushPending();
    }

    public static Context get() { return APP; }

    public static String pkg() {
        Context c = APP;
        return c == null ? "" : c.getPackageName();
    }
}
