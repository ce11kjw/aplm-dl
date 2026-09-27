package com.aplm123.dl.hooks;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;
import com.aplm123.dl.util.DiagLog;

/**
 * 运行时诊断。
 *
 * 为什么诊断必须在宿主进程内展示：模块跑在宿主进程，独立 APP 在另一个进程，
 * 两边不共享内存也不共享私有目录。要在模块 APP 里显示"hook 上了几个 getter"，
 * 得走 sdcard 文件或 ContentProvider，代价不值得。
 *
 * 全部字段只在 hook 线程写、UI 线程读，用 volatile 保证可见性；
 * 计数用 synchronized 累加，量极小不构成瓶颈。
 */
public final class Diag {
    private Diag() {}

    /**
     * 模块版本。与 AndroidManifest 手动同步 —— 宿主进程拿不到模块自己的
     * PackageInfo（Android 11+ 包可见性限制），只能编译期写死。
     * build.sh 会核对这里与 Manifest 是否一致，不一致直接拒绝出包。
     */
    public static final String MODULE_VERSION = "4.22";
    public static final String MODULE_PACKAGE = "com.aplm123.dl";

    /** 模块被加载进宿主的时刻，用来判断"这份诊断是本次启动的吗"。 */
    public static final long LOADED_AT = System.currentTimeMillis();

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

    /** 播放器 hook 走的哪条通路：方法名匹配 / 值形状过滤。 */
    public static volatile String playerMode = "-";

    /**
     * pickCurrent 这次按什么依据选出当前作品。
     * 照片帖子选错成视频那个回归，就是因为无从判断它走了哪条分支。
     */
    public static volatile String pickReason = "-";

    /**
     * 分享面板这次注入了几个圆形功能格。
     *
     * 为什么要记：Actions.aweme() 里七项功能 v1.9 就写好了，但
     * **Actions 从未被任何代码调用过**（grep 全仓 "Actions." 为空），
     * 面板上只有一个"保存到相册"长条。这种"写好了但没接线"的情况
     * 从外部看和"功能坏了"一模一样，必须有个数字能对。
     */
    public static volatile int panelItems;

    /** v1.36：接管了几个原生下载按钮。 */
    /** v1.57：原生下载那一行在不在（作者可关）。 */
    public static volatile String nativeDownload = "-";

    /** v1.34：原生图标捕获结果 —— 质感不对时先看这里判断抓没抓到。 */
    public static volatile int nativeIconCount;
    public static volatile String nativeIconKeys = "-";
    public static volatile String nativeStyle = "-";

    /**
     * 候选类里带 String 参的方法清单。
     * 真机日志证实 TikTok 46.6.3 上 TTVideoEngine 类存在但没有 setVideoID
     * 这类名字（R8 混淆了），所以必须把真实方法名落进报告 ——
     * 那是下一轮精确适配的唯一依据。只 dump 到 LSPosed 日志不够：
     * 要另开 app 从几万行里翻。
     */
    public static volatile java.util.Map<String, String> playerMethods =
            new java.util.LinkedHashMap<>();

    /** 分享面板：检测过多少个容器、命中多少次、注入成功多少次。 */
    private static int panelsInspected;
    private static int panelsMatched;
    private static int rowsInjected;
    /** 最近一次命中的容器类名，用于判断检测条件是否对路。 */
    public static volatile String lastPanelClass = "-";
    /** 注入时实际选中的落点策略，用于判断分型逻辑走了哪条分支。 */
    public static volatile String lastInjectMode = "-";

    /** 注入时容器的继承链。跨 ClassLoader 的 instanceof 坑必须可观测。 */
    public static volatile String lastPanelChain = "-";

    /** 去水印改写前后对比，判断改写是不是空操作。 */
    public static volatile String lastRewriteBefore = "-";
    public static volatile String lastRewriteAfter = "-";

    /** 缓存里现有多少条作品。 */
    public static volatile int cacheSize;
    /** 当前正在播的 videoId，null 表示播放器没给出。 */
    public static volatile String playingId;

    /** 最近一次取到的视频地址 —— 判断去水印是否生效要看这个。 */
    public static volatile String lastVideoUrl = "-";

    /** 保存成功/失败累计次数。 */
    private static int saveOk;
    private static int saveFail;

    /** 最近一次失败原因，成功后不清除 —— 排查时需要看历史。 */
    public static volatile String lastError = "-";
    /** 最近一次保存结果。 */
    public static volatile String lastSave = "-";

    /** v1.40：最近一张图按魔数判出的格式，排查"文件损坏"用。 */
    public static volatile String lastFormat = "-";

    /** v1.41 性能观测：getter 调用次数 / 其中真正反射读 id 的次数 / 播放器 setter 次数。 */
    public static volatile long getterCalls;
    public static volatile long idReflects;
    public static volatile long playerCalls;


    /**
     * 错误环形缓冲。
     * 原先只留最后一条 —— 而失败往往是连锁的（找类失败 → 取址失败 → 保存失败），
     * 只看最后一条会误判成"保存有问题"，真正的根因在前面几条里。
     */
    private static final int ERROR_HISTORY = 12;
    private static final Deque<String> ERRORS = new ArrayDeque<>();

    public static synchronized void panelInspected() { panelsInspected++; }

    public static synchronized void panelMatched(String className) {
        panelsMatched++;
        lastPanelClass = className;
    }

    public static synchronized void rowInjected() { rowsInjected++; }

    public static synchronized void saved(boolean ok) {
        if (ok) saveOk++; else saveFail++;
    }

    public static void error(String stage, Throwable t) {
        error(stage, t == null ? "?" : (t.getClass().getSimpleName() + ": " + t.getMessage()));
    }

    public static synchronized void error(String stage, String message) {
        lastError = stage + ": " + message;
        ERRORS.addLast(stamp() + "  " + lastError);
        while (ERRORS.size() > ERROR_HISTORY) ERRORS.removeFirst();
    }

    /** 无 Context 的精简报告。留给拿不到 Context 的调用点。 */
    public static synchronized String report() {
        Map<String, String> rows = new LinkedHashMap<>();
        rows.put("模块", MODULE_VERSION);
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
        return render(rows);
    }

    /**
     * 完整报告。分节输出，直接就是要落盘的内容。
     *
     * 每一节都独立 try —— 任何一节取值抛异常（宿主环境千奇百怪）都不该让
     * 整份报告拿不出来，那恰好是最需要报告的时候。
     */
    public static synchronized String report(Context ctx) {
        StringBuilder b = new StringBuilder(4096);

        b.append("aplm-dl 运行诊断\n");
        b.append("生成时间: ").append(stamp()).append('\n');
        b.append("================================================\n");

        section(b, "模块", moduleRows());
        section(b, "宿主", hostRows(ctx));
        section(b, "设备", deviceRows(ctx));
        section(b, "Hook 状态", hookRows());
        section(b, "已解析类名", classRows());
        section(b, "当前作品", awemeRows(ctx));
        section(b, "分享面板注入", panelRows());
        Map<String, String> ni = new LinkedHashMap<>();
        ni.put("捕获图标数", nativeIconCount + " 个");
        ni.put("原生行文案", nativeIconKeys);
        ni.put("量到的样式", nativeStyle);
        section(b, "原生图标捕获（v1.34 质感复刻）", ni);
        section(b, "保存流程观测（v1.42 只探测未接线）", SaveFlowProbe.rows());
        section(b, "方案A 地址替换（okhttp 换无水印）", WatermarkSwap.rows());

        // v1.78：原生下载的真实请求链路（NetProbe 只观测，不改写）
        java.util.Map<String, String> np = new java.util.LinkedHashMap<String, String>();
        np.put("钩子安装", NetProbe.probeInstall);
        np.put("命中请求", count(NetProbe.probeRequests) + " 次");
        np.put("最近地址", NetProbe.probeLastUrl);
        np.put("最近调用链", NetProbe.probeLastStack);
        synchronized (NetProbe.probeLog) {
            int n = NetProbe.probeLog.size();
            np.put("记录条数", n + " 条（上限 200）");
            for (int i = 0; i < n; i++) {
                np.put("请求 " + (i + 1), NetProbe.probeLog.get(i));
            }
        }
        section(b, "下载链路探测（v1.78 只观测）", np);

        // v4.9：拷贝循环注入点探测（CopyProbe 只观测）
        java.util.Map<String, String> cp = new java.util.LinkedHashMap<String, String>();
        cp.put("钩子安装", com.aplm123.dl.hooks.CopyProbe.install);
        cp.put("命中次数", com.aplm123.dl.hooks.CopyProbe.calls + " 次");
        cp.put("输入流类型", com.aplm123.dl.hooks.CopyProbe.lastType);
        cp.put("流源地址", com.aplm123.dl.hooks.CopyProbe.lastUrl);
        cp.put("流头 16 字节", com.aplm123.dl.hooks.CopyProbe.lastHead);
        section(b, "下载拷贝循环探测（v4.9 只观测）", cp);

        // v5.0：在「真正发请求」处换地址（URL#openConnection）
        java.util.Map<String, String> us = new java.util.LinkedHashMap<String, String>();
        us.put("钩子安装", com.aplm123.dl.hooks.UrlSwap.installState);
        us.put("替换开关", com.aplm123.dl.hooks.UrlSwap.enabled ? "开" : "关");
        us.put("开启的请求", com.aplm123.dl.hooks.UrlSwap.seenOpen + " 次");
        us.put("视频流请求", com.aplm123.dl.hooks.UrlSwap.seenVideo + " 次");
        us.put("已替换", com.aplm123.dl.hooks.UrlSwap.swapped + " 次");
        us.put("最近请求", com.aplm123.dl.hooks.UrlSwap.lastOpen);
        us.put("替换明细", com.aplm123.dl.hooks.UrlSwap.lastSwapLine);
        us.put("候选", com.aplm123.dl.hooks.UrlSwap.dumpClean());
        synchronized (com.aplm123.dl.hooks.UrlSwap.log) {
            int n = com.aplm123.dl.hooks.UrlSwap.log.size();
            us.put("记录条数", n + " 条");
            for (int i = 0; i < n; i++) us.put("事件 " + (i + 1), com.aplm123.dl.hooks.UrlSwap.log.get(i));
        }
        section(b, "★ 下载瞬间换地址（v5.0 生效中）", us);

        // v5.1 下载收口换地址
        java.util.Map<String, String> dg = new java.util.LinkedHashMap<String, String>();
        dg.put("钩子安装", com.aplm123.dl.hooks.DownloadGate.installState);
        dg.put("总开关", com.aplm123.dl.hooks.DownloadGate.enabled ? "开" : "关");
        dg.put("收口开关", com.aplm123.dl.hooks.DownloadGate.p0Enabled ? "开" : "关");
        dg.put("列表开关", com.aplm123.dl.hooks.DownloadGate.p1Enabled ? "开" : "关");
        dg.put("收口调用", com.aplm123.dl.hooks.DownloadGate.chooseCalls + " 次");
        dg.put("其中需换", com.aplm123.dl.hooks.DownloadGate.chooseHit + " 次");
        dg.put("已改写", com.aplm123.dl.hooks.DownloadGate.chooseSwapped + " 次");
        dg.put("传入地址", com.aplm123.dl.hooks.DownloadGate.lastChooseIn);
        dg.put("改写结果", com.aplm123.dl.hooks.DownloadGate.lastChooseOut);
        dg.put("收口说明", com.aplm123.dl.hooks.DownloadGate.lastChooseNote);
        dg.put("候选列表", com.aplm123.dl.hooks.DownloadGate.listCalls + " 次");
        dg.put("列表条数", com.aplm123.dl.hooks.DownloadGate.listItems + " 条");
        dg.put("列表改写", com.aplm123.dl.hooks.DownloadGate.listSwapped + " 条");
        dg.put("列表说明", com.aplm123.dl.hooks.DownloadGate.lastListNote);
        dg.put("无水印源", com.aplm123.dl.hooks.CleanSource.dump());
        section(b, "★★ 下载收口换地址（v5.1 生效中）", dg);
        section(b, "★★★ 下载协议 LJFF() 权威通道（v4.11 生效中）", protoRows());
        section(b, "当前账号（v4.11）", acctRows());
        section(b, "发布地址取值链路（v4.16）", regionRows());
        section(b, "★ 原生下载出口（v4.19）", nativeRows());
        section(b, "★★ 原生下载字段注入（v4.20）", fieldHookRows());
        section(b, "画质 / H.264（v4.11）", qualRows());
        section(b, "去广告（v4.11）", adRows());
        section(b, "配置", configRows(ctx));
        section(b, "存储", storageRows(ctx));
        section(b, "结果统计", resultRows(ctx));

        // 放在最末尾：这一节可能上百行，前面的常规内容不该被它顶下去。
        // 用途是定位图5「视频信息」面板需要的字段名（发布地址/时长/点赞数…），
        // 那些字段名我没有实证，先看真机数据再写取值代码。
section(b, "作品缓存清单（分辨照片是否入缓存）", cacheRows());
        section(b, "播放器候选类方法清单（定位混淆名用）", playerMethodRows());
                section(b, "作品字段转储（定位字段名用）", dumpRows());

        b.append("\n--- 错误历史（最近 ").append(ERRORS.size()).append(" 条）---\n");
        if (ERRORS.isEmpty()) {
            b.append("（无）\n");
        } else {
            for (String e : ERRORS) b.append(e).append('\n');
        }
        return b.toString();
    }

    // ===== 各节取值。每个方法内部自己兜异常，返回能拿到的部分 =====

    private static Map<String, String> moduleRows() {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("版本", MODULE_VERSION);
        r.put("包名", MODULE_PACKAGE);
        r.put("加载于", new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(LOADED_AT)));
        r.put("已运行", human(System.currentTimeMillis() - LOADED_AT));
        return r;
    }

    private static Map<String, String> hostRows(Context ctx) {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("包名", host);
        r.put("版本", hostVersion);
        try {
            Hosts.Profile p = Hosts.current();
            if (p == null) {
                r.put("配置", "未匹配到 Hosts.Profile");
            } else {
                r.put("显示名", p.name);
                r.put("系列", p.family);
                r.put("Referer", p.referer);
                r.put("文件前缀", p.filePrefix);
                r.put("避开 downloadAddr", yn(p.avoidDownloadAddr));
            }
        } catch (Throwable t) {
            r.put("配置", "读取失败 " + t);
        }
        try {
            long code = hostVersionCode(ctx);
            r.put("versionCode", code < 0 ? "取不到" : String.valueOf(code));
            ensureHostVersions(ctx);
            r.put("已登记宿主", HostVersions.size() + " 个"
                    + (HostVersions.isLoaded() ? "" : "（未加载）"));
            r.put("模块 APK 路径", nz(HostVersions.modulePath()));
            r.put("json 读取", HostVersions.loadError());
            HostVersions.Entry e = HostVersions.of(host);
            if (e == null) {
                r.put("适配状态", HostVersions.size() == 0
                        ? "versions.json 读不到（模块包不可见？）"
                        : "versions.json 无此宿主");
            } else {
                r.put("适配区间", e.versionCode + " ~ " + e.updateVersionCode);
                r.put("适配状态", HostVersions.stateText(HostVersions.stateOf(host, code)));
            }
        } catch (Throwable t) {
            r.put("适配状态", "判定失败 " + t);
        }
        return r;
    }

    /**
     * versions.json 在模块自己的 assets 里，而此时手里只有宿主 Context。
     *
     * 原先 HostVersions.load() 全项目无人调用 —— of() 恒返回 null，整个类是死代码。
     * 用 createPackageContext 拿模块自身的 Context 就能读到 assets。
     * 拿不到也无妨：load 内部自己局部异常，of() 仍返回 null，仅少一行信息。
     */
    private static void ensureHostVersions(Context ctx) {
        // 只走 modulePath 直读 zip。createPackageContext(模块包名) 在
        // Android 11+ 包可见性下抛异常，v1.6 真机日志证实拿不到。
        try {
            HostVersions.load(null);
        } catch (Throwable ignored) {
        }
    }

    private static Map<String, String> deviceRows(Context ctx) {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
            r.put("机型", Build.MANUFACTURER + " " + Build.MODEL);
            r.put("设备", Build.DEVICE + " / " + Build.PRODUCT);
            r.put("构建", Build.DISPLAY);
            r.put("ABI", join(Build.SUPPORTED_ABIS));
        } catch (Throwable t) {
            r.put("系统", "读取失败 " + t);
        }
        try {
            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            r.put("屏幕", dm.widthPixels + "x" + dm.heightPixels
                    + "  density " + dm.density + "  dpi " + dm.densityDpi);
            r.put("语言", Locale.getDefault().toString());
        } catch (Throwable t) {
            r.put("屏幕", "读取失败 " + t);
        }
        return r;
    }

    private static Map<String, String> hookRows() {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("Aweme 类", awemeClass);
        r.put("解析来源", awemeSource);
        r.put("作品 getter", count(awemeGetters));
        r.put("播放器类", playerClass);
        r.put("播放器 setter", count(playerSetters));
        r.put("hook 通路", playerMode);
        r.put("当前作品判据", pickReason);
        r.put("图集取自", AwemeModel.imagesFrom);
        r.put("作品缓存", cacheSize + " 条");
        r.put("正在播 id", playingId == null ? "播放器未给出" : playingId);
        // playingId 写入轨迹：判断预加载是否在污染"当前作品"的关键证据。
        // 若轨迹里出现「短时间内连续写入多条」，说明宿主在批量准备后续作品，
        // 那么以最后写入为准必然指向下一条。
        try {
            String tr = PlayerTracker.traceText();
            r.put("playingId 写入轨迹", tr);
        // v1.91：触碰次数明细。用于判定「正在播」与「预加载扫过」——
        // 正在播的会被反复 set（缓冲/seek/埋点），预加载写完就安静。
        try {
            r.put("触碰次数", PlayerTracker.touchStats());
        } catch (Throwable t) {
            r.put("触碰次数", "读取失败 " + t);
        }
        } catch (Throwable t) {
            r.put("playingId 写入轨迹", "读取失败 " + t);
        }
        try {
            String u = PlayerTracker.playingUrl();
            r.put("播放器地址", u == null ? "未给出" : clip(u, 200));
        } catch (Throwable t) {
            r.put("播放器地址", "读取失败");
        }
        // mdl 代理：字节 MDL 层把真实 CDN 地址 urlencode 包在 u0..u3 里。
        // 反射取址全落空时这是现成的兜底源 —— 它们就是宿主正在用的地址。
        try {
            String mdl = PlayerTracker.playingMdl();
            r.put("mdl 代理", mdl == null ? "无" : clip(mdl, 160));
            java.util.List<String> cdn = PlayerTracker.playingCdnUrls();
            r.put("mdl 解出 CDN", cdn.size() + " 条");
            for (int i = 0; i < cdn.size() && i < 4; i++) {
                r.put("  u" + i, clip(cdn.get(i), 220));
            }
        } catch (Throwable t) {
            r.put("mdl 代理", "读取失败 " + t);
        }
        return r;
    }

    private static Map<String, String> classRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            Map<String, String> names = ClassFinder.resolvedNames();
            if (names.isEmpty()) {
                r.put("（空）", "尚未解析任何模型类");
            } else {
                r.putAll(names);
            }
        } catch (Throwable t) {
            r.put("读取失败", String.valueOf(t));
        }
        return r;
    }

    private static Map<String, String> awemeRows(Context ctx) {
        // 全部字段由 AwemeHook.currentDetail() 一次性产出 ——
        // 取址需要拿到 Aweme 对象本体，那个对象只在 AwemeHook 里。
        try {
            return AwemeHook.currentDetail(ctx);
        } catch (Throwable t) {
            Map<String, String> r = new LinkedHashMap<>();
            r.put("读取失败", String.valueOf(t));
            r.put("最近取到地址", clip(lastVideoUrl, 300));
            r.put("去水印前", clip(lastRewriteBefore, 220));
            r.put("去水印后", clip(lastRewriteAfter, 220));
            return r;
        }
    }

    private static Map<String, String> cacheRows() {
        try {
            return AwemeHook.cacheDump();
        } catch (Throwable t) {
            Map<String, String> r = new LinkedHashMap<>();
            r.put("(读取失败)", String.valueOf(t));
            return r;
        }
    }

    private static Map<String, String> playerMethodRows() {
        try {
            Map<String, String> m = playerMethods;
            if (m == null || m.isEmpty()) {
                Map<String, String> r = new LinkedHashMap<>();
                r.put("(空)", "PlayerTracker 尚未执行或候选类都不存在");
                return r;
            }
            return m;
        } catch (Throwable t) {
            Map<String, String> r = new LinkedHashMap<>();
            r.put("(读取失败)", String.valueOf(t));
            return r;
        }
    }

    private static Map<String, String> dumpRows() {
        try {
            return AwemeHook.currentFieldDump();
        } catch (Throwable t) {
            Map<String, String> r = new LinkedHashMap<>();
            r.put("(转储失败)", String.valueOf(t));
            return r;
        }
    }

    private static Map<String, String> panelRows() {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("检测容器", panelsInspected + " 次");
        r.put("判定命中", panelsMatched + " 次");
        r.put("注入成功", rowsInjected + " 次");
        r.put("最近命中容器", lastPanelClass);
        r.put("容器继承链", lastPanelChain);
        r.put("落点策略", lastInjectMode);
        r.put("功能格数", panelItems + " 个");
        r.put("原生下载按钮", nativeDownload);
        return r;
    }

    private static Map<String, String> configRows(Context ctx) {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("画质", Settings.preferSmall(ctx) ? "省流 (playAddrLowbr)" : "高清 (_playAddr)");
            r.put("下载期悬浮球", onoff(Settings.diagBall(ctx)));
        } catch (Throwable t) {
            r.put("宿主侧配置", "读取失败 " + t);
        }
        try {
            r.put("视频保存", onoff(Config.videoEnabled(ctx)));
            r.put("图集保存", onoff(Config.imageEnabled(ctx)));
            r.put("音乐保存", onoff(Config.musicEnabled(ctx)));
            r.put("去水印", onoff(Config.dewatermark(ctx)));
            r.put("实况合成", onoff(Config.livePhoto(ctx)));
            r.put("面板按钮", onoff(Config.panelRow(ctx)));
            r.put("按钮位置", Config.rowPositionText(Config.rowPosition(ctx)));
            String sub = Config.subdir(ctx);
            r.put("子目录", sub.isEmpty() ? "（根目录）" : sub);
        } catch (Throwable t) {
            r.put("模块侧配置", "读取失败 " + t);
        }
        return r;
    }

    private static Map<String, String> storageRows(Context ctx) {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("视频", "Movies/aplm-dl/");
        r.put("图片", "Pictures/aplm-dl/");
        r.put("音乐", "Music/aplm-dl/");
        r.put("诊断日志", "Download/aplm-dl/");
        try {
            java.io.File d = DiagLog.logDir(ctx);
            r.put("日志备份目录", d == null ? "取不到" : d.getAbsolutePath());
            r.put("已存日志", DiagLog.savedCount(ctx) + " 份");
        } catch (Throwable t) {
            r.put("日志目录", "读取失败 " + t);
        }
        try {
            StatFs fs = new StatFs(Environment.getExternalStorageDirectory().getPath());
            long free = fs.getAvailableBlocksLong() * fs.getBlockSizeLong();
            long total = fs.getBlockCountLong() * fs.getBlockSizeLong();
            r.put("剩余空间", mb(free) + " / " + mb(total));
        } catch (Throwable t) {
            r.put("剩余空间", "读取失败");
        }
        return r;
    }

    private static Map<String, String> resultRows(Context ctx) {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("保存成功", saveOk + " 次");
        r.put("保存失败", saveFail + " 次");
        r.put("最近保存", lastSave);
        r.put("图片实际格式", lastFormat);
        // v1.41 就埋了这三个计数器字段，但报告行一直没加上——
        // 补丁里的 if 'getter 调用' not in s 被字段注释里的同名词命中，
        // 直接跳过了插入。计数在跑、日志看不到，等于没测。
        r.put("getter 调用", getterCalls + " 次");
        r.put("其中反射读 id", idReflects + " 次（应远小于上一行）");
        r.put("播放器 setter 调用", playerCalls + " 次");
        r.put("无水印探针", PlayerTracker.playSignalStatus().length() > 0 ? WatermarkProbe.status() : WatermarkProbe.status());
        r.put("无水印条件", WatermarkProbe.detail());
        r.put("权威播放通道", PlayerTracker.verifiedStatus());
        r.put("播放信号统计", PlayerTracker.playSignalStatus());
        r.put("最近错误", lastError);
        try {
            r.put("插眼记录", Ward.dao(ctx).count() + " 条");
        } catch (Throwable t) {
            r.put("插眼记录", "读取失败 " + t);
        }
        return r;
    }

    // ===== 渲染与格式化 =====

    /** v4.11 协议口 LJFF() 权威通道。 */
    private static Map<String, String> protoRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            String d = com.aplm123.dl.hooks.DownloadProtocolHook.dump();
            String[] lines = d.split("\n");
            r.put("装入", com.aplm123.dl.hooks.DownloadProtocolHook.installState);
            int i = 0;
            for (String ln : lines) {
                if (ln.startsWith("协议口")) r.put("统计", ln);
                else if (ln.startsWith("  入")) r.put("传入", ln.trim());
                else if (ln.startsWith("  出")) r.put("改写", ln.trim());
                else if (ln.startsWith("  注")) r.put("说明", ln.trim());
            }
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.20 原生下载字段注入（绕开 AB 开关）。 */
    private static Map<String, String> fieldHookRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("状态", com.aplm123.dl.hooks.DownloadFieldHook.enabled ? "开" : "关");
            String d = com.aplm123.dl.hooks.DownloadFieldHook.dump();
            String[] lines = d.split("\\n");
            r.put("装入", lines.length > 0 ? lines[0] : d);
            for (int i = 1; i < lines.length; i++) {
                String ln = lines[i].trim();
                int c = ln.indexOf(':');
                if (c > 0) r.put(ln.substring(0, c).trim(), ln.substring(c + 1).trim());
            }
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.19 原生下载出口（字节自研下载器）。
     *
     * 前几版改的都是候选列表 / openConnection / 事后覆写文件，
     * **都不是 TikTok 原生下载走的路**。它走 socialbase.downloader，
     * URL 出口是 IDownloadNetworkHandler.handle() 的返回值。
     */
    private static Map<String, String> nativeRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            String d = com.aplm123.dl.hooks.NativeDownloadHook.dump();
            for (String ln : d.split("\n")) {
                String t = ln.trim();
                if (t.startsWith("原生下载口")) r.put("统计", t);
                else if (t.startsWith("装入:")) r.put("装入", t.substring(3).trim());
                else if (t.startsWith("入 :")) r.put("传入", t.substring(3).trim());
                else if (t.startsWith("出 :")) r.put("改写", t.substring(3).trim());
                else if (t.startsWith("注 :")) r.put("说明", t.substring(3).trim());
            }
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.16 发布地址取值链路自证。 */
    private static Map<String, String> regionRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            String note = com.aplm123.dl.hooks.StatsModel.probeNote;
            r.put("逐字段探测", note == null ? "-" : note);
            Object a = com.aplm123.dl.hooks.AwemeHook.current();
            if (a != null) {
                r.put("当前作品", com.aplm123.dl.hooks.AwemeModel.awemeId(a));
                r.put("取出结果", com.aplm123.dl.hooks.StatsModel.ipLocationText(a));
                r.put("时长", com.aplm123.dl.hooks.StatsModel.durationText(a));
                r.put("发布时间", com.aplm123.dl.hooks.StatsModel.createTimeText(a));
            } else {
                r.put("当前作品", "未读到");
            }
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.11 当前账号。 */
    private static Map<String, String> acctRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("状态", com.aplm123.dl.hooks.AccountFeature.state);
            r.put("uid", com.aplm123.dl.hooks.AccountFeature.uid);
            r.put("secUid", com.aplm123.dl.hooks.AccountFeature.secUid);
            r.put("昵称", com.aplm123.dl.hooks.AccountFeature.nickname);
            r.put("登录", String.valueOf(com.aplm123.dl.hooks.AccountFeature.login));
            r.put("头像源", com.aplm123.dl.hooks.AccountFeature.avatarFrom);
            String a = com.aplm123.dl.hooks.AccountFeature.avatar;
            r.put("头像", a == null ? "-" : (a.length() > 120 ? a.substring(0, 120) + "…" : a));
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.11 画质。 */
    private static Map<String, String> qualRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("状态", com.aplm123.dl.hooks.QualityFeature.dump());
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    /** v4.11 去广告。 */
    private static Map<String, String> adRows() {
        Map<String, String> r = new LinkedHashMap<>();
        try {
            r.put("状态", com.aplm123.dl.hooks.AdFeature.dump());
        } catch (Throwable t) {
            r.put("异常", String.valueOf(t));
        }
        return r;
    }

    private static void section(StringBuilder b, String title, Map<String, String> rows) {
        b.append("\n--- ").append(title).append(" ---\n");
        if (rows.isEmpty()) { b.append("（无）\n"); return; }
        int pad = 0;
        for (String k : rows.keySet()) pad = Math.max(pad, width(k));
        for (Map.Entry<String, String> e : rows.entrySet()) {
            b.append(e.getKey());
            for (int i = width(e.getKey()); i < pad; i++) b.append(' ');
            b.append("  ").append(e.getValue()).append('\n');
        }
    }

    private static String render(Map<String, String> rows) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : rows.entrySet()) {
            b.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return b.toString().trim();
    }

    /** 中文按两格宽算，不然对齐会歪。 */
    private static int width(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) w += (s.charAt(i) > 0x2000) ? 2 : 1;
        return w;
    }

    /** -1 表示还没跑到那一步，与"跑了但是 0"要区分开。 */
    private static String count(int n) {
        if (n < 0) return "尚未执行";
        return n == 0 ? "0（失效）" : String.valueOf(n);
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    private static String yn(boolean b) { return b ? "是" : "否"; }
    private static String onoff(boolean b) { return b ? "开" : "关"; }
    private static String nz(String s) { return (s == null || s.isEmpty()) ? "-" : s; }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() > max ? s.substring(0, max) + "…(" + s.length() + " 字符)" : s;
    }

    private static String join(String[] a) {
        if (a == null || a.length == 0) return "-";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length; i++) {
            if (i > 0) b.append(", ");
            b.append(a[i]);
        }
        return b.toString();
    }

    private static String mb(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(Locale.US, "%.1fG", bytes / 1024d / 1024 / 1024);
        }
        return String.format(Locale.US, "%.0fM", bytes / 1024d / 1024);
    }

    private static String human(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + " 秒";
        if (s < 3600) return (s / 60) + " 分 " + (s % 60) + " 秒";
        return (s / 3600) + " 小时 " + (s % 3600 / 60) + " 分";
    }

    private static long hostVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return -1L;
        }
    }
}
