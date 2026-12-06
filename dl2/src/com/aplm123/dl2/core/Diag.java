package com.aplm123.dl2.core;

/** 诊断桩：承接 v1 SharePanel 的 Diag 调用，落到 L 日志。 */
public final class Diag {

    public static volatile String lastInjectMode = "-";
    public static volatile String nativeDownload = "-";

    private Diag() {}

    public static void error(String stage, Throwable t) { L.e("diag", stage, t); }
    public static void panelInspected() { }
    public static void panelMatched(String cls) { L.i("diag", "分享面板命中 " + cls); }
    public static void rowInjected() { L.i("diag", "注入完成: " + lastInjectMode); }
}
