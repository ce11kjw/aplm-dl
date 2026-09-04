package com.aplm123.dl.hooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行时诊断计数。
 *
 * 为什么需要：模块跑在宿主进程，独立 APP 在另一个进程，两边不共享内存也不共享
 * 私有目录。要在模块 APP 里显示"hook 上了几个 getter"，得走 sdcard 文件或
 * ContentProvider，代价不值得。所以诊断只在宿主内展示 —— 分享面板那行长按即可看到。
 *
 * 全部字段只在 hook 线程写、UI 线程读，用 volatile 保证可见性；
 * 计数用 synchronized 累加，量极小不构成瓶颈。
 */
public final class Diag {
    private Diag() {}

    /** 宿主包名与版本，注入成功即填。 */
    public static volatile String host = "-";
    public static volatile String hostVersion = "-";

    /** Aweme 类是被哪一级策略找到的：cache / known / dexkit / null。 */
    public static volatile String awemeClass = "未解析";
    public static volatile String awemeSource = "-";

    /** hook 上的 Aweme getter 数量。0 表示读不到当前作品。 */
    public static volatile int awemeGetters = -1;
    /** hook 上的播放器 setter 数量。0 表示可能保存到预加载的下一条。 */
    public static volatile int playerSetters = -1;
    /** 播放器候选类里实际命中的那个。 */
    public static volatile String playerClass = "-";

    /** 分享面板：检测过多少个容器、命中多少次、注入成功多少次。 */
    private static int panelsInspected;
    private static int panelsMatched;
    private static int rowsInjected;
    /** 最近一次命中的容器类名，用于判断检测条件是否对路。 */
    public static volatile String lastPanelClass = "-";

    /** 缓存里现有多少条作品。 */
    public static volatile int cacheSize;
    /** 当前正在播的 videoId，null 表示播放器没给出。 */
    public static volatile String playingId;

    /** 最近一次失败原因，成功后不清除 —— 排查时需要看历史。 */
    public static volatile String lastError = "-";
    /** 最近一次保存结果。 */
    public static volatile String lastSave = "-";

    public static synchronized void panelInspected() { panelsInspected++; }

    public static synchronized void panelMatched(String className) {
        panelsMatched++;
        lastPanelClass = className;
    }

    public static synchronized void rowInjected() { rowsInjected++; }

    public static void error(String stage, Throwable t) {
        lastError = stage + ": " + (t == null ? "?" : String.valueOf(t.getMessage()));
    }

    public static void error(String stage, String message) {
        lastError = stage + ": " + message;
    }

    /** 给长按菜单用的报告。分行便于在 AlertDialog 里直接显示。 */
    public static synchronized String report() {
        Map<String, String> rows = new LinkedHashMap<>();
        rows.put("宿主", host + (hostVersion.equals("-") ? "" : "  " + hostVersion));
        rows.put("Aweme 类", awemeClass);
        rows.put("解析来源", awemeSource);
        rows.put("作品 getter", count(awemeGetters));
        rows.put("播放器", playerClass);
        rows.put("播放器 setter", count(playerSetters));
        rows.put("作品缓存", cacheSize + " 条");
        rows.put("正在播", playingId == null ? "播放器未给出" : playingId);
        rows.put("面板检测", panelsInspected + " 次 / 命中 " + panelsMatched + " / 注入 " + rowsInjected);
        rows.put("命中容器", lastPanelClass);
        rows.put("最近保存", lastSave);
        rows.put("最近错误", lastError);

        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : rows.entrySet()) {
            b.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return b.toString().trim();
    }

    /** -1 表示还没跑到那一步，与"跑了但是 0"要区分开。 */
    private static String count(int n) {
        if (n < 0) return "尚未执行";
        return n == 0 ? "0（失效）" : String.valueOf(n);
    }
}
