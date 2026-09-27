package com.aplm123.dl.hooks;

import android.text.TextUtils;



import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 无水印（v4.7 / 46.8.3）
 *
 * 目标：让原生下载拿到无水印地址，且不改变宿主任何业务逻辑、不影响界面。
 *
 * 宿主源码（AwemeVideoDownloadAbilityProtocol.<init>）:
 *   if (aweme != null
 *         && aweme.getDownloadWithoutWatermark()
 *         && X/08SC.LJIIIIZZ(aweme)      // 作者是不是我
 *         && i == 0) {
 *       url = urlList[size-1];
 *       if (url.contains("ratio")) url = Regex("(ratio=[^&]*)").replace(url,"ratio=default");
 *       else url = Uri.parse(url).buildUpon().appendQueryParameter("ratio","default").toString();
 *   } else {
 *       url = urlList[i % size];        // 带水印
 *   }
 *
 * 做法：只在这条下载链上把两个判据翻成 true，地址由宿主自己算。
 *   - 条件1：beforeHookedMethod 里 aweme.setDownloadWithoutWatermark(true)
 *   - 条件2：hook X/08SC.LJIIIIZZ，仅当调用栈含下载协议类时返回 true
 *
 * 栈帧判据保证只影响下载链，UI/点赞/评论等其他调用点原样放行。
 */
public final class WatermarkProbe {

    private static final String TAG = "wmprobe";

    /** 构造函数所在的下载协议（46.8.3 正确路径，注意是 trill 不是 aweme.trill） */
    private static final String CLS_CTOR =
            "com.ss.android.ugc.trill.download.protocol.download.AwemeVideoDownloadAbilityProtocol";

    /** 无水印条件2：作者是不是我 */
    private static final String CLS_GATE = "X.08SC";
    private static final String M_GATE = "LJIIIIZZ";

    /** 真正在用的下载入口（46.8.3）：直接读 getPlayAddrH264().getUrlList() */
    private static final String CLS_DL_IMPL =
            "com.ss.android.ugc.aweme.download.DownloadAwemeVideoServiceImpl";
    private static final String M_DL_IMPL = "LIZ";

    /** 栈帧判据：调用栈里出现这些片段才算"来自下载链" */
    private static final String[] STACK_MARK = {
            "DownloadAbilityProtocol",
            "download.protocol",
            "DownloadConfiguration",
            "AwemeVideoDownload",
    };

    /* ---------- 开关 ---------- */

    /** 总开关：去水印 */
    private static volatile boolean sEnabled = true;

    /** 条件1：改写 downloadWithoutWatermark */
    private static volatile boolean sCond1 = true;

    /** 条件2：gate 在下载链返回 true */
    private static volatile boolean sCond2 = true;

    /* ---------- 统计 ---------- */

    private static int sCtorCalls;
    private static int sCond1True;
    private static int sRewrite;
    private static int sGateCalls;
    private static int sGateFromDownload;
    private static String sLastCond = "";
    private static String sLastStackTop = "";
    private static String sLastErr = "";
    private static String sCandidates = "";
    private static String sFinalUrl = "";
    private static int sListCalls;
    private static String sListCaller = "";
    private static String sListRet = "";
    private static int sDlSvcCalls;
    private static String sDlSvcArg = "";
    private static String sDlSvcMeta = "";
    private static int sImplCalls;
    private static String sImplUrls = "";
    private static String sImplName = "";
    private static String sImplUrl = "";

    private static ClassLoader sCl;

    private WatermarkProbe() {
    }

    /* ================= 对外接口 ================= */

    public static void install(ClassLoader cl) {
        sCl = cl;
        try {
            hookCtor(cl);
        } catch (Throwable t) {
            sLastErr = "ctor: " + t;
            log("ctor hook 失败 " + t);
        }
        try {
            hookGate(cl);
        } catch (Throwable t) {
            sLastErr = "gate: " + t;
            log("gate hook 失败 " + t);
        }
        try {
            hookListGetter(cl);
        } catch (Throwable t) {
            sLastErr = "list: " + t;
            log("list hook 失败 " + t);
        }
        try {
            hookDownloadImpl(cl);
        } catch (Throwable t) {
            sLastErr = "impl: " + t;
            log("impl hook 失败 " + t);
        }
        try {
            hookDownloadService(cl);
        } catch (Throwable t) {
            sLastErr = "svc: " + t;
            log("svc hook 失败 " + t);
        }
    }

    public static void setEnabled(boolean b) {
        sEnabled = b;
    }

    public static boolean isEnabled() {
        return sEnabled;
    }

    public static String status() {
        return "构造 " + sCtorCalls + " 次 / 条件1真 " + sCond1True + " / 改写 " + sRewrite
                + " | 闸门 " + sGateCalls + " / 来自下载链 " + sGateFromDownload
                + " | 取列表 " + sListCalls + " 次(" + sListCaller + ")"
                + " | 下载服务 " + sDlSvcCalls + " 次"
                + " | 下载实现 " + sImplCalls + " 次";
    }

    public static String detail() {
        StringBuilder sb = new StringBuilder();
        sb.append("开关 enabled=").append(sEnabled)
                .append(" cond1=").append(sCond1)
                .append(" cond2=").append(sCond2)
                .append(" | ").append(sLastCond);
        if (!TextUtils.isEmpty(sCandidates)) {
            sb.append("\n候选 ").append(sCandidates);
        }
        if (!TextUtils.isEmpty(sFinalUrl)) {
            sb.append("\n最终URL ").append(tail(sFinalUrl));
        }
        if (!TextUtils.isEmpty(sListRet)) {
            sb.append("\n取列表返回 ").append(sListRet);
        }
        if (!TextUtils.isEmpty(sDlSvcArg)) {
            sb.append("\n下载服务参数 ").append(sDlSvcArg);
        }
        if (!TextUtils.isEmpty(sImplUrl)) {
            sb.append("\n实现类地址 ").append(tail(sImplUrl));
        }
        if (!TextUtils.isEmpty(sDlSvcMeta)) {
            sb.append("\n下载服务附加 ").append(sDlSvcMeta);
        }
        if (!TextUtils.isEmpty(sLastStackTop)) {
            sb.append(" | 栈顶 ").append(sLastStackTop);
        }
        if (!TextUtils.isEmpty(sLastErr)) {
            sb.append(" | err ").append(sLastErr);
        }
        return sb.toString();
    }

    /* ================= 条件1：构造函数改写 ================= */

    private static void hookCtor(ClassLoader cl) throws Throwable {
        Class<?> c = XposedHelpers.findClassIfExists(CLS_CTOR, cl);
        if (c == null) {
            sLastErr = "ctor class not found";
            log("ctor class not found " + CLS_CTOR);
            return;
        }
        XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                sCtorCalls++;
                try {
                    onCtorBefore(p);
                } catch (Throwable t) {
                    // 绝不让异常逃逸，否则打崩宿主
                    sLastErr = "onCtor: " + t;
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object self = p.thisObject;
                    if (self != null) {
                        Object u = getField(self, "LLJILJILJ");
                        sFinalUrl = collect(u);
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        log("ctor hooked " + CLS_CTOR);
    }

    private static void onCtorBefore(XC_MethodHook.MethodHookParam p) throws Throwable {
        Object ctx = firstArg(p);
        if (ctx == null) {
            sLastCond = "入参为空";
            return;
        }

        // LX/167M.LJFF = Aweme
        Object aweme = getField(ctx, "LJFF");
        if (aweme == null) {
            sLastCond = "aweme 为空";
            return;
        }

        String awemeId = String.valueOf(call(aweme, "getAid"));
        boolean cond1Raw = boolOf(call(aweme, "getDownloadWithoutWatermark"));

        boolean cond2 = false;
        try {
            Class<?> gate = XposedHelpers.findClassIfExists(CLS_GATE, sCl);
            if (gate != null) {
                Method m = gate.getDeclaredMethod(M_GATE,
                        XposedHelpers.findClass("com.ss.android.ugc.aweme.feed.model.Aweme", sCl));
                Object r = m.invoke(null, aweme);
                cond2 = boolOf(r);
            }
        } catch (Throwable ignored) {
        }

        sLastCond = "原始 cond1=" + cond1Raw + " cond2=" + cond2 + " awemeId=" + awemeId;

        // ---- 条件1 改写 ----
        if (sEnabled && sCond1 && !cond1Raw) {
            if (setDownloadWithoutWatermark(aweme)) {
                sRewrite++;
                boolean now = boolOf(call(aweme, "getDownloadWithoutWatermark"));
                sLastCond = "cond1 " + cond1Raw + "→" + now + " | " + sLastCond;
                if (now) {
                    sCond1True++;
                }
            }
        }

        // 记录候选列表（此时构造函数尚未执行，用于对照）
        try {
            Object v = call(aweme, "getVideo");
            if (v != null) {
                Object urlModel = call(v, "getPlayAddrH264");
                if (urlModel == null) {
                    urlModel = call(v, "getPlayAddr");
                }
                if (urlModel != null) {
                    Object list = call(urlModel, "getUrlList");
                    sCandidates = summarize(list);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 改写 downloadWithoutWatermark。
     * 优先用 setter；没有则直接写 public 字段。
     */
    private static boolean setDownloadWithoutWatermark(Object aweme) {
        // 1) setter
        try {
            Method m = aweme.getClass().getMethod("setDownloadWithoutWatermark", boolean.class);
            m.setAccessible(true);
            m.invoke(aweme, true);
            return true;
        } catch (Throwable ignored) {
        }
        // 2) 直接写字段（含父类）
        Class<?> k = aweme.getClass();
        while (k != null && k != Object.class) {
            try {
                Field f = k.getDeclaredField("downloadWithoutWatermark");
                f.setAccessible(true);
                f.setBoolean(aweme, true);
                return true;
            } catch (Throwable ignored) {
            }
            k = k.getSuperclass();
        }
        return false;
    }

    /* ================= 条件2：gate 栈帧判据 ================= */

    private static void hookGate(ClassLoader cl) throws Throwable {
        Class<?> c = XposedHelpers.findClassIfExists(CLS_GATE, cl);
        if (c == null) {
            sLastErr = "gate class not found";
            log("gate class not found " + CLS_GATE);
            return;
        }
        Class<?> awemeCls = XposedHelpers.findClassIfExists(
                "com.ss.android.ugc.aweme.feed.model.Aweme", cl);

        XposedBridge.hookAllMethods(c, M_GATE, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (!sEnabled || !sCond2) {
                        return;
                    }
                    if (awemeCls == null || p.args == null || p.args.length == 0) {
                        return;
                    }
                    if (!awemeCls.isInstance(p.args[0])) {
                        return;
                    }

                    sGateCalls++;
                    StackTraceElement[] st = new Throwable().getStackTrace();
                    if (fromDownload(st)) {
                        sGateFromDownload++;
                        sLastStackTop = topOf(st);
                        // 下载链上放行
                        p.setResult(Boolean.TRUE);
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        log("gate hooked " + CLS_GATE + "#" + M_GATE);
    }

    private static boolean fromDownload(StackTraceElement[] st) {
        if (st == null) {
            return false;
        }
        // 跳过本方法自身两帧
        for (int i = 1; i < st.length; i++) {
            String cn = st[i].getClassName();
            if (cn == null) {
                continue;
            }
            for (String mark : STACK_MARK) {
                if (cn.contains(mark)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String topOf(StackTraceElement[] st) {
        if (st == null) {
            return "";
        }
        for (int i = 1; i < st.length; i++) {
            String cn = st[i].getClassName();
            for (String mark : STACK_MARK) {
                if (cn != null && cn.contains(mark)) {
                    return cn + "#" + st[i].getMethodName();
                }
            }
        }
        return "";
    }

    /* ================= 工具 ================= */

    private static Object firstArg(XC_MethodHook.MethodHookParam p) {
        if (p.args == null || p.args.length == 0) {
            return null;
        }
        return p.args[0];
    }

    private static Object getField(Object o, String name) {
        if (o == null) {
            return null;
        }
        Class<?> k = o.getClass();
        while (k != null && k != Object.class) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (Throwable ignored) {
            }
            k = k.getSuperclass();
        }
        return null;
    }

    private static Object call(Object o, String name) {
        if (o == null) {
            return null;
        }
        try {
            Method m = o.getClass().getMethod(name);
            m.setAccessible(true);
            return m.invoke(o);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean boolOf(Object o) {
        return o instanceof Boolean && (Boolean) o;
    }

    private static String collect(Object o) {
        if (o instanceof List) {
            List<?> l = (List<?>) o;
            return l.isEmpty() ? "(空)" : summarize(l);
        }
        return String.valueOf(o);
    }

    private static String summarize(Object list) {
        if (!(list instanceof List)) {
            return String.valueOf(list);
        }
        List<?> l = (List<?>) list;
        StringBuilder sb = new StringBuilder();
        sb.append(l.size()).append(" 条:");
        int n = Math.min(l.size(), 4);
        for (int i = 0; i < n; i++) {
            Object o = l.get(i);
            String s = o == null ? "null" : o.toString();
            sb.append(" ").append(i).append(":").append(tailHost(s));
        }
        return sb.toString();
    }

    private static String tailHost(String s) {
        if (s == null) {
            return "null";
        }
        String ratio = s.contains("ratio=") ? ratioOf(s) : "无";
        // ★ v4.13：同时打出 watermark 值，才能看出哪条带水印
        String wm = com.aplm123.dl.hooks.DownloadGate.param(s, "watermark");
        String pt = (com.aplm123.dl.hooks.DownloadGate.param(s, "pt") != null) ? "pt" : "";
        String sg = (com.aplm123.dl.hooks.DownloadGate.param(s, "signaturev3") != null) ? "sg" : "";
        String auth = (pt + sg).isEmpty() ? "-" : (pt + sg);
        String host = "?";
        try {
            int i = s.indexOf("://");
            if (i > 0) {
                int j = s.indexOf('/', i + 3);
                host = j > 0 ? s.substring(i + 3, j) : s.substring(i + 3);
            }
        } catch (Throwable ignored) {
        }
        return ratio + ",wm=" + (wm == null ? "-" : wm) + ",auth=" + auth + "," + host;
    }

    private static String ratioOf(String s) {
        try {
            int i = s.indexOf("ratio=");
            if (i < 0) {
                return "无";
            }
            int j = s.indexOf('&', i);
            String v = j > 0 ? s.substring(i, j) : s.substring(i);
            return v.length() > 24 ? v.substring(0, 24) : v;
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String tail(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 160 ? s : s.substring(0, 160) + "…";
    }

    private static void log(String s) {
        try {
            XposedBridge.log("aplm-dl/" + TAG + ": " + s);
        } catch (Throwable ignored) {
        }
    }

    /* ================= 附加探针：谁取列表 / 下载服务用哪条 ================= */

    /** hook 协议自身的 LJFF()，看谁调用、拿到什么 */
    private static void hookListGetter(ClassLoader cl) throws Throwable {
        Class<?> c = XposedHelpers.findClassIfExists(CLS_CTOR, cl);
        if (c == null) {
            return;
        }
        XposedBridge.hookAllMethods(c, "LJFF", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    sListCalls++;
                    StackTraceElement[] st = new Throwable().getStackTrace();
                    sListCaller = callerOf(st);
                    Object r = p.getResult();
                    sListRet = summarize(r);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 下载服务入口 LX/1527.LIZ(String url, String savePath, String fileName) */
    private static void hookDownloadService(ClassLoader cl) throws Throwable {
        // 优先用业务类
        Class<?> c = XposedHelpers.findClassIfExists(
                "com.ss.android.ugc.aweme.download.DownloadAwemeVideoServiceImpl", cl);
        if (c == null) {
            sDlSvcMeta = "业务类未找到";
            return;
        }
        for (Method m : c.getDeclaredMethods()) {
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length >= 2 && ps[0] != null
                    && ps[0].getName().equals("com.ss.android.ugc.aweme.feed.model.Aweme")) {
                final String mn = m.getName();
                try {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                sDlSvcCalls++;
                                StringBuilder sb = new StringBuilder();
                                sb.append(mn).append("(");
                                for (int i = 0; i < p.args.length && i < 4; i++) {
                                    if (i > 0) {
                                        sb.append(", ");
                                    }
                                    Object a = p.args[i];
                                    sb.append(a == null ? "null" : tail(String.valueOf(a)));
                                }
                                sb.append(")");
                                sDlSvcArg = sb.toString();
                                // 顺带把 Aweme 的地址列表 dump 出来
                                Object aweme = p.args[0];
                                Object v = call(aweme, "getVideo");
                                if (v != null) {
                                    Object um = call(v, "getPlayAddrH264");
                                    if (um == null) {
                                        um = call(v, "getPlayAddr");
                                    }
                                    if (um != null) {
                                        sDlSvcMeta = summarize(call(um, "getUrlList"));
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        }
        sDlSvcMeta = "已挂 " + c.getSimpleName();
    }

    private static String callerOf(StackTraceElement[] st) {
        if (st == null) {
            return "";
        }
        for (int i = 1; i < st.length; i++) {
            String cn = st[i].getClassName();
            if (cn == null || cn.startsWith("com.aplm123.dl")) {
                continue;
            }
            return shortName(cn) + "#" + st[i].getMethodName();
        }
        return "";
    }

    private static String shortName(String cn) {
        if (cn == null) {
            return "";
        }
        int i = cn.lastIndexOf('.');
        String s = i > 0 ? cn.substring(i + 1) : cn;
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    /** 供外部列出安装对象用 */
    static List<String> targets() {
        List<String> l = new ArrayList<>();
        l.add(CLS_CTOR);
        l.add(CLS_GATE + "#" + M_GATE);
        return l;
    }

    /* ================= 真正的下载入口（46.8.3） =================
     * DownloadAwemeVideoServiceImpl.LIZ(Aweme, String savePath, LX/1HEz cb)
     *   urlName = getPlayAddrH264().getBitRatedRatioUri() + ".mp4"
     *   for (u : getPlayAddrH264().getUrlList()) list.add(LX/1IvP.LIZ(aweme, u))
     *   最后 LIZIZ(...) 提交下载
     * 这里才是真实地址来源，且没有任何水印分支。
     */
    private static void hookDownloadImpl(ClassLoader cl) throws Throwable {
        Class<?> c = XposedHelpers.findClassIfExists(CLS_DL_IMPL, cl);
        if (c == null) {
            log("impl class not found");
            return;
        }
        Method m = null;
        for (Method mm : c.getDeclaredMethods()) {
            if (M_DL_IMPL.equals(mm.getName()) && mm.getParameterTypes().length == 3
                    && mm.getParameterTypes()[0].getName().endsWith("Aweme")) {
                m = mm;
                mm.setAccessible(true);
                break;
            }
        }
        if (m == null) {
            log("impl method not found");
            return;
        }
        XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    sImplCalls++;
                    Object aweme = p.args[0];
                    if (aweme == null) return;
                    // 作者 uid
                    Object author = call(aweme, "getAuthor");
                    Object uid = author == null ? null : call(author, "getUid");
                    sImplName = "作者uid=" + uid;
                    // H264 地址列表
                    Object video = call(aweme, "getVideo");
                    if (video == null) return;
                    Object h264 = call(video, "getPlayAddrH264");
                    if (h264 == null) {
                        sImplUrls = "getPlayAddrH264()=null";
                        return;
                    }
                    Object urls = call(h264, "getUrlList");
                    if (!(urls instanceof List)) {
                        sImplUrls = "urlList 非 List";
                        return;
                    }
                    List<?> ul = (List<?>) urls;
                    StringBuilder sb = new StringBuilder();
                    sb.append(ul.size()).append(" 条:");
                    for (int i = 0; i < ul.size() && i < 6; i++) {
                        String u = String.valueOf(ul.get(i));
                        String r = ratioOf(u);
                        sb.append(" ").append(i).append(":").append(r).append(",").append(host(u));
                    }
                    sImplUrls = sb.toString();
                    sImplUrl = ul.isEmpty() ? "" : String.valueOf(ul.get(0));
                } catch (Throwable t) {
                    sLastErr = "impl: " + t;
                }
            }
        });
        log("impl hooked " + m);
    }

    /** 从 URL 取 host */
    private static String host(String u) {
        if (u == null) return "?";
        try {
            int a = u.indexOf("//");
            if (a < 0) return "?";
            a += 2;
            int b = u.indexOf('/', a);
            return b < 0 ? u.substring(a) : u.substring(a, b);
        } catch (Throwable t) {
            return "?";
        }
    }

}
