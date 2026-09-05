package com.aplm123.dl.ui.dyyds;

/**
 * 配色常量。
 *
 * 单独成类的原因：Dyyds 的 MainActivity 只有 1 个静态字段（一个 List），
 * 配色不在那里。若把这些 int 写进 MainActivity 就多出 6 个静态字段，
 * 结构对不上；写成字面量散在各处又难维护，所以集中到这里。
 */
public final class Palette {
    public static final int BG = 0xff0d1622;
    public static final int CARD = 0xff1a2a3a;
    public static final int CARD_HI = 0xff17493d;
    public static final int ACCENT = 0xff45d6a8;
    public static final int WARN = 0xffffb454;
    public static final int DANGER = 0xff8a3b3b;
    public static final int TEXT_MAIN = 0xffffffff;
    public static final int TEXT_SUB = 0xff9fb0c4;
    public static final int TEXT_DIM = 0xff6f8298;
    public static final int DIVIDER = 0x1affffff;
    public static final int TRACK = 0xff203044;

    /** MainActivity 的 SharedPreferences 名与键，同理不放在 Activity 里。 */
    public static final String PREFS = "com.aplm123.dl.ui.dyyds.MainActivity";
    public static final String KEY_LIST_MODE = "app_list_mode";
    public static final String MODE_CAROUSEL = "carousel";
    public static final String MODE_LIST = "list";

    private Palette() {}
}
