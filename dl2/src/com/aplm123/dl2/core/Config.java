package com.aplm123.dl2.core;

import android.content.Context;

/** 配置桩：v1 SharePanel 用它决定注入位置，这里固定“跟随最后一行”。 */
public final class Config {

    public static final int POS_AUTO = 0;
    public static final int POS_TOP = 1;
    public static final int POS_BOTTOM = 2;

    private Config() {}

    public static int rowPosition(Context c) { return POS_AUTO; }
}
