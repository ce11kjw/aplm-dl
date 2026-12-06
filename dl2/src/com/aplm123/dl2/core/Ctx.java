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
    }

    public static Context get() { return APP; }

    public static String pkg() {
        Context c = APP;
        return c == null ? "" : c.getPackageName();
    }
}
