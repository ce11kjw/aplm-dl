package com.aplm123.dl2.feature.twitter;

import android.content.Context;
import android.net.Uri;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.DexFind;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;
import com.aplm123.dl2.feature.DownloadProgress;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * X 的视频下载：把「跳 Premium 购买页」改成「直接下载」。
 *
 * ===== 反编译依据（X 12.50.0-prod.01 / versionCode 312500001）=====
 * 1) 付费墙入口（唯一，且很好认）
 *    com.x.premium.upsell.a#b(s) 里：instanceof com.x.premium.upsell.r → "video_download"
 *        —— 这就是「下载视频」这个动作的 referring_page 标识
 *    com.x.navigation.mo#t() → "https://x.com/i/premium_sign_up?referring_page=video_download&tier=premium"
 *    com.x.premiummanagement.paywall.deeplink.b#b(android.net.Uri) : List
 *        实现 com.x.deeplink.n，命中 /i/premium_sign_up 后返回导航参数列表
 *        ★ 这里就是「跳转」真正发生的地方 —— 返回空列表即不跳
 *
 * 2) 原生下载链路（不走它，因为它产出带水印的中间文件）
 *    com.x.media.download.d#a(String,String,e) → File，目录 getCacheDir()/watermarked_video_download
 *    com.x.media.download.d#c(String url,String mime,e,r)   OkHttp 真正下载
 *    com.x.media.download.d#f(String,String,e) → a          结果记录
 *
 * 3) ★ 主锚点：视频页的下载入口（已定位，classes8）
 *    com.x.video.tab.k0#g(com.x.models.media.u3, com.x.models.s1)
 *        if (!this.l.a.f()) { this.L0.a(b0(2)→upsell.r.a); return; }   ← 付费墙就这一句
 *        D = com.google.firebase.crashlytics.internal.model.u1.D(u3.d());
 *        if (c5==null || !switch("subscriptions_watermarked_video_download_enabled")
 *            || g0.b(e, s1, c5)==null)  network.x.a(d, D.a, D.c, ...);
 *        else                           e_downloader.c(D.a, D.c, e, null);
 *      u3.d() 就是 variants 列表，元素是 com.x.models.media.d3（a=url / c=content_type / b=码率）。
 *      —— 所以在 k0#g 之前接管，就同时拿到了「哪条推文(s1)」和「所有变体(u3.d())」。
 *
 * 4) 「当前是哪条推文」的另一把钥匙
 *    com.x.media.download.e 的 toString：WatermarkedVideoDownloadStatus(postId, mediaId, postAuthorId, authorScreenName)
 *    com.google.android.gms.internal.mlkit_vision_text_common.g0#b(download.f, s1, c5) → e
 *
 * ===== 本 Feature 做的事 =====
 *   ⓪ hook k0#g(u3, s1) 之前：选出最高码率 mp4 → 自己下 → 吞掉原方法（不跳付费墙、不走带水印链路）
 *   ① hook deeplink.b#b(Uri)：referring_page == "video_download" 时不跳转（兜底，防止遗漏入口）
 *   ② hook media.download.e#<init>：记下 (postId, mediaId)
 *   ③ hook media.download.d#c / #f：把 X 自己要下的直链记下来
 *   ④ 直链兜底：TwMedia 两条路径（X 自己的变体选择器 / 公开 syndication 接口）
 */
public final class TwDownload implements Feature {

    private static final String TAG = "twdl";

    private static final String CLS_DEEPLINK = "com.x.premiummanagement.paywall.deeplink.b";
    private static final String CLS_DL = "com.x.media.download.d";
    private static final String CLS_STATUS = "com.x.media.download.e";
    /** 视频页下载入口：12.52 在 r0#i(t3, r1)，≤12.51 在 k0#g(u3, s1) */
    private static final String[] CLS_VIDEO_TABS = { "com.x.video.tab.s0", "com.x.video.tab.r0", "com.x.video.tab.k0" };
    /** 付费墙触发器：12.50 在 upsell.w#a(s,String)，12.51/12.52 换到 upsell.y#a(s,String) */
    private static final String[] CLS_UPSELL_TRIGGERS = { "com.x.premium.upsell.x", "com.x.premium.upsell.y", "com.x.premium.upsell.w" };
    /** 订阅判定的实现类：f() 返回是否 Premium。12.52 改名 b0，≤12.51 叫 a0。 */
    private static final String[] CLS_SUBS_IMPLS = { "com.x.subscriptions.b0", "com.x.subscriptions.a0" };
    private static final String CLS_UPSELL_R = "com.x.premium.upsell.r";

    private static final String REF_VIDEO_DOWNLOAD = "video_download";

    static volatile ClassLoader CL;

    /**
     * 串行下载队列：连点多个视频时排队依次下（不抢带宽，也不会互相顶掉悬浮球）。
     * 之前每个任务一个 Thread，点快了会并发写同一个相册/进度。
     */
    private static final java.util.concurrent.ExecutorService SEQ =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final AtomicInteger QUEUED = new AtomicInteger();

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    // 诊断计数，给设置页看
    public static final AtomicInteger upsellHit = new AtomicInteger();
    public static final AtomicInteger captured = new AtomicInteger();
    public static final AtomicInteger entryHit = new AtomicInteger();
    public static final AtomicInteger paywallBlocked = new AtomicInteger();
    public static volatile String lastUrl = "-";
    public static volatile String lastMime = "-";
    public static volatile String lastPostId = "-";
    public static volatile String lastMediaId = "-";
    public static volatile boolean entryHooked;
    public static volatile boolean deeplinkHooked;
    public static volatile boolean dlHooked;
    public static volatile boolean statusHooked;
    public static volatile boolean unlockHooked;
    public static volatile boolean netHooked;
    public static final AtomicInteger unlocked = new AtomicInteger();
    public static final AtomicInteger noWatermarkSwitch = new AtomicInteger();
    public static final AtomicInteger clipHit = new AtomicInteger();
    public static final AtomicInteger forceDownloadable = new AtomicInteger();
    public static final AtomicInteger placementForced = new AtomicInteger();
    /** 最近一次抓到视频的时间：浮标靠它判断"当前是不是在看视频"。 */
    private static volatile long lastCaptureAt;

    @Override public String id() { return "tw_download"; }
    @Override public String title() { return "X 视频下载（绕过 Premium）"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (cl == null) { state = State.FAILED; note = "ClassLoader 空"; return false; }
        CL = cl;
        boolean ok = false;

        // ⓪ 主锚点：视频页的「下载」入口
        //    com.x.video.tab.k0#g(com.x.models.media.u3, com.x.models.s1)
        //      if (!this.l.a.f()) { 弹 video_download 付费墙; return; }     ← 就是这里跳转
        //      D = u1.D(u3.d())  →  d.c(D.a, D.c, e) 或 network.x.a(...)
        //    我们在这个方法「之前」接管：拿到 u3 就拿到了 variants 列表，直接下，然后吞掉原方法。
        //    12.54 起类名不再写死：dex 里出现 video_download 的 video.tab / upsell 类一并试。
        java.util.LinkedHashSet<String> videoTabs = new java.util.LinkedHashSet<String>();
        for (String vc0 : CLS_VIDEO_TABS) videoTabs.add(vc0);
        java.util.LinkedHashSet<String> upsells = new java.util.LinkedHashSet<String>();
        for (String uc0 : CLS_UPSELL_TRIGGERS) upsells.add(uc0);
        for (String apk : DexFind.hostApks(Ctx.get())) {
            for (DexFind.Hit h : DexFind.methods(apk, "video_download", null, 32)) {
                if (h.className == null) continue;
                if (h.className.startsWith("com.x.video.tab.")) videoTabs.add(h.className);
                if (h.className.startsWith("com.x.premium.upsell.")) upsells.add(h.className);
            }
        }
        for (String vc : videoTabs) {
            if (entryHooked) break;
            try {
                Class<?> vt = XposedHelpers.findClass(vc, cl);
                java.util.List<java.lang.reflect.Method> cands = new java.util.ArrayList<>();
                for (java.lang.reflect.Method m : vt.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (pt.length != 2) continue;
                    String p1 = pt[1].getName();
                    if (!"com.x.models.r1".equals(p1) && !"com.x.models.s1".equals(p1)) continue;
                    if (!pt[0].getName().startsWith("com.x.models.")) continue;
                    cands.add(m);
                }
                if (cands.isEmpty()) continue;
                XC_MethodHook entry = new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            Object u3 = p.args[0];
                            if (u3 == null) return;
                            // 不按 h() 一刀切：GIF/动图也走 mp4 变体，只要有可下的 mp4 就接管。
                            // 12.52 的 t3.e() 是 variants，旧版 u3.d() 才是；两个都试。
                            Object list = invokeNoArg(u3, "e");
                            TwMedia.Pick pick = TwMedia.pickBest(list, TwDownload.CL);
                            if (pick == null || pick.url == null) {
                                // 旧版（12.50）variants 在 d()；e() 可能是别的 List，选不出就换 d() 再试
                                Object alt = invokeNoArg(u3, "d");
                                if (alt instanceof java.util.List && alt != list) {
                                    pick = TwMedia.pickBest(alt, TwDownload.CL);
                                }
                            }
                            if (pick == null || pick.url == null) {
                                L.i(TAG, "入口命中，但没选出可下的变体，放行原生");
                                return;
                            }
                            p.setResult(null);                    // 吞掉原方法：不跳付费墙、不走 X 下载器
                            entryHit.incrementAndGet();
                            lastUrl = pick.url;
                            L.i(TAG, "入口接管，直接下载 " + pick);
                            downloadAsync(pick, lastPostId);
                        } catch (Throwable t) {
                            L.e(TAG, "入口 hook 异常，放行原生", t);
                        }
                    }
                };
                for (java.lang.reflect.Method m : cands) XposedBridge.hookMethod(m, entry);
                entryHooked = true;
                ok = true;
                L.i(TAG, "入口已接管 " + vc + "（" + cands.size() + " 个候选方法）");
            } catch (Throwable t) {
                L.w(TAG, "入口没装上 " + vc + ": " + t);
            }
        }

        // ⓪-b 下载悬浮球（圆圈边框 = 环形进度，点开看详情，长按取消）
        try { DownloadProgress.install(cl); } catch (Throwable t) { L.w(TAG, "下载圆环没装上: " + t); }
        // 有些推文服务端不给下载权限，菜单里根本没「下载」项；用浮标补一个看得见的入口
        try { TwFab.touch(cl); } catch (Throwable t) { L.w(TAG, "浮标没装上: " + t); }
        // 分享面板里补一行「保存视频」（列表里插一个 g 项，走 X 自己的保存分发）
        try { TwShare.install(cl); } catch (Throwable t) { L.w(TAG, "分享面板没装上: " + t); }

        // ⓪-c 复制链接即下载：X 里没有「下载」项的推文，用户长按选「复制视频链接」，
        //      我们在这里接住 —— 从 x.com/<user>/status/<id> 抠出 id，走 syndication 取直链。
        try {
            Class<?> cm = XposedHelpers.findClass("android.content.ClipboardManager", cl);
            XposedBridge.hookAllMethods(cm, "setPrimaryClip", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (!Store.getBool(Store.K_TW_CLIP, true)) return;
                        if (p.args.length < 1 || p.args[0] == null) return;
                        Object clip = p.args[0];
                        if (!(clip instanceof android.content.ClipData)) return;
                        android.content.ClipData cd = (android.content.ClipData) clip;
                        if (cd.getItemCount() == 0) return;

                        // 只认纯文本或 https 链接。
                        // 不用 coerceToText：它会把 content:// 的剪贴板项真的解析一遍，
                        // 等于替别的应用读了它复制的内容 —— 越权读取，不做。
                        android.content.ClipData.Item item = cd.getItemAt(0);
                        CharSequence cs = item.getText();
                        if (cs == null) {
                            android.net.Uri u = item.getUri();
                            if (u != null && "https".equals(u.getScheme())) cs = u.toString();
                        }
                        String text = cs == null ? null : cs.toString();
                        if (text == null) return;
                        String id = TwMedia.statusIdOf(text);
                        clipHit.incrementAndGet();
                        L.i(TAG, "剪贴板命中推文链接 id=" + id + "，开始下载");
                        downloadAsync(null, id);
                    } catch (Throwable ignored) { }
                }
            });
            L.i(TAG, "复制链接即下载已装");
        } catch (Throwable t) {
            L.w(TAG, "剪贴板钩子没装上: " + t);
        }

        // ① 拦截「跳 Premium」，改成本地下载
        try {
            Class<?> dep = XposedHelpers.findClass(CLS_DEEPLINK, cl);
            XposedBridge.hookAllMethods(dep, "b", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Object a0 = p.args.length > 0 ? p.args[0] : null;
                        if (!(a0 instanceof Uri)) return;
                        Uri uri = (Uri) a0;
                        String ref = uri.getQueryParameter("referring_page");
                        boolean isDl = REF_VIDEO_DOWNLOAD.equals(ref);
                        // 「去 Premium 推销」开关：把任何指向购买页的跳转都拦掉
                        boolean blockAll = Store.getBool(Store.K_TW_PAYWALL, false);
                        if (!isDl && !blockAll) return;

                        // 只处理真正指向购买页的 uri（别的 https 跳转不碰）
                        String path = uri.getPath() == null ? "" : uri.getPath();
                        if (!path.contains("premium_sign_up")
                                && !path.contains("twitter_blue_sign_up")
                                && !path.contains("subscriptions/join")) return;

                        // 不跳转：返回空列表
                        p.setResult(Collections.emptyList());
                        if (isDl) {
                            upsellHit.incrementAndGet();
                            L.i(TAG, "拦下 premium 跳转 referring_page=" + ref);
                            startOwnDownload();
                        } else {
                            paywallBlocked.incrementAndGet();
                            L.i(TAG, "拦下付费墙推销 " + path);
                        }
                    } catch (Throwable t) {
                        L.e(TAG, "deeplink hook 异常", t);
                    }
                }
            });
            deeplinkHooked = true;
            ok = true;
            L.i(TAG, "deeplink 拦截已装 " + CLS_DEEPLINK);
        } catch (Throwable t) {
            L.w(TAG, "deeplink 拦截没装上: " + t);
        }

        // ② 记录 X 自己要下的直链（有就复用，省得再解析模型）
        try {
            Class<?> dl = XposedHelpers.findClass(CLS_DL, cl);
            XC_MethodHook recorder = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args.length < 2) return;
                        Object u = p.args[0];
                        Object m = p.args[1];
                        if (!(u instanceof String)) return;
                        String url = (String) u;
                        if (!url.contains("video.twimg.com") || url.contains(".m3u8")) return;
                        lastUrl = url;
                        lastMime = m instanceof String ? (String) m : "-";
                        captured.incrementAndGet();
                        L.i(TAG, "捕获直链 " + lastMime + " " + url);
                    } catch (Throwable ignored) { }
                }
            };
            XposedBridge.hookAllMethods(dl, "c", networkSink());   // 真正下载处：接管
            XposedBridge.hookAllMethods(dl, "f", recorder);        // 结果记录：只读
            dlHooked = true;
            ok = true;
            L.i(TAG, "下载器记录已装 " + CLS_DL);
        } catch (Throwable t) {
            L.w(TAG, "下载器记录没装上: " + t);
        }

        // ②-b 网络层兜底：X 走通用下载 com.x.network.y#a(12.52) / com.x.network.x#a(≤12.51)
        for (String nc : new String[]{ "com.x.network.w", "com.x.network.y", "com.x.network.x" }) {
            try {
                Class<?> net = XposedHelpers.findClass(nc, cl);
                int nh = 0;
                for (java.lang.reflect.Method m : net.getDeclaredMethods()) {
                    if (!"a".equals(m.getName()) || m.getParameterTypes().length < 5) continue;
                    XposedBridge.hookMethod(m, networkSink());
                    nh++;
                }
                if (nh > 0) {
                    netHooked = true;
                    ok = true;
                    L.i(TAG, "网络层接管已装 " + nc + "#a（" + nh + " 个重载）");
                }
            } catch (Throwable t) {
                L.w(TAG, "网络层接管没装上 " + nc + ": " + t);
            }
        }

        // ③ 记下「当前是哪条推文」：WatermarkedVideoDownloadStatus(postId, mediaId, ...)
        try {
            Class<?> st = XposedHelpers.findClass(CLS_STATUS, cl);
            XposedBridge.hookAllConstructors(st, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args.length < 2) return;
                        if (p.args[0] instanceof String) lastPostId = (String) p.args[0];
                        if (p.args[1] instanceof String) lastMediaId = (String) p.args[1];
                        L.i(TAG, "当前条目 postId=" + lastPostId + " mediaId=" + lastMediaId);
                    } catch (Throwable ignored) { }
                }
            });
            statusHooked = true;
            ok = true;
            L.i(TAG, "条目状态已装 " + CLS_STATUS);
        } catch (Throwable t) {
            L.w(TAG, "条目状态没装上: " + t);
        }

        // ④ 详情页/沉浸播放器：k0#p(long) 会把推文(id)解析成 s1，
        //    反编译依据（com.x.sharedtransitions.q3 case 27）：
        //        k0Var2.p(longValue) -> com.x.models.s1，然后 p.a.g() 取媒体列表
        //    这里不拦任何东西，只把「当前这条推文的最高码率直链」记到 lastUrl，
        //    供支付墙兜底（⑤）与 syndication 兜底使用。
        for (String vc : videoTabs) {
            try {
                Class<?> vt = XposedHelpers.findClass(vc, cl);
                int hooked = 0;
                for (java.lang.reflect.Method m : vt.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (pt.length != 1 || pt[0] != long.class && pt[0] != Long.class) continue;
                    if (!m.getReturnType().getName().startsWith("com.x.models.")) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Object post = p.getResult();
                                if (post == null) return;
                                captureFromPost(post);
                            } catch (Throwable ignored) { }
                        }
                    });
                    hooked++;
                }
                if (hooked > 0) L.i(TAG, "详情页取条目已装 " + vc + "（" + hooked + " 个方法）");
            } catch (Throwable t) {
                L.w(TAG, "详情页取条目没装上 " + vc + ": " + t);
            }
        }

        // ⑤ 兜底：任何入口（含详情页）走到「视频下载付费墙」时，把文件下下来
        //    依据：付费墙触发时 upsell 日志器会被调用 a(reason, source)；
        //    reason 是 upsell.r（a.b(r) → "video_download"）就是下载动作。
        //    ★ 类名每版重排：12.50 = upsell.w，12.51/12.52 = upsell.y（签名均为 a(s, String) -> void）。
        //    按「方法名 a + 首参类型 com.x.premium.upsell.s」匹配，避免挂到同名的其他重载。
        for (String uc : upsells) {
            try {
                Class<?> uCls = XposedHelpers.findClass(uc, cl);
                int uh = 0;
                for (java.lang.reflect.Method m : uCls.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (!"a".equals(m.getName()) || pt.length != 2) continue;
                    if (!pt[0].getName().startsWith("com.x.premium.upsell.")) continue;
                    if (pt[1] != String.class) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (p.args.length == 0 || p.args[0] == null) return;
                                Object reason = p.args[0];
                                String rs = String.valueOf(reason);
                                // 12.53: upsell.u = VideoDownload（旧版是 upsell.r）；离线视频是 OfflineVideos，不能误拦
                                boolean hit = "VideoDownload".equals(rs) || "video_download".equals(rs);
                                if (!hit && "com.x.premium.upsell.r".equals(reason.getClass().getName())
                                        && !"OfflineVideos".equals(rs)) hit = true;
                                if (!hit) return;
                                upsellHit.incrementAndGet();
                                L.i(TAG, "命中下载付费墙（任意入口），改用本地下载");
                                downloadAsync(null, lastPostId);
                            } catch (Throwable ignored) { }
                        }
                    });
                    uh++;
                }
                if (uh > 0) L.i(TAG, "付费墙兜底已装 " + uc + "（" + uh + " 个重载）");
            } catch (Throwable t) {
                L.w(TAG, "付费墙兜底没装上 " + uc + ": " + t);
            }
        }

        // ⑥ 本地伪造「已订阅」：k0#g 的第一句就是 if (!premium) 弹购买墙。
        //    入口接管成功时走不到这里；接管失败（或别的入口）时，靠它把墙直接掐掉。
        //    只影响本机 UI 判定，服务端该拦的照样拦。
        for (String sc : CLS_SUBS_IMPLS) {
            if (unlockHooked) break;
            try {
                Class<?> subs = XposedHelpers.findClass(sc, cl);
                boolean has = false;
                for (java.lang.reflect.Method m : subs.getDeclaredMethods()) {
                    if ("f".equals(m.getName()) && m.getParameterTypes().length == 0) { has = true; break; }
                }
                if (!has) continue;
                XposedBridge.hookAllMethods(subs, "f", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            if (!Store.getBool(Store.K_TW_UNLOCK, true)) return;
                            if (p.getResult() instanceof Boolean && !((Boolean) p.getResult())) {
                                p.setResult(Boolean.TRUE);
                                unlocked.incrementAndGet();
                            }
                        } catch (Throwable ignored) { }
                    }
                });
                unlockHooked = true;
                ok = true;
                L.i(TAG, "订阅判定已接管 " + sc + "#f");
            } catch (Throwable t) {
                L.w(TAG, "订阅判定没装上 " + sc + ": " + t);
            }
        }

        // ⑥-b 真正的根：a0#f() 只是 this.a.a("feature/premium_basic", ...) 的包装，
        //      hook 这个 a(String[]) 才不受「哪份实现」影响。
        //      ★ 12.51.0 起这个实现类从 h0 改名叫 i0（仍带 a(String[]) -> boolean），
        //        所以两个都试，谁有这个方法就挂谁。
        boolean subsHooked = false;
        for (String cn : new String[]{ "com.x.subscriptions.j0", "com.x.subscriptions.i0", "com.x.subscriptions.h0" }) {
            try {
                Class<?> sc = XposedHelpers.findClass(cn, cl);
                boolean has = false;
                for (java.lang.reflect.Method m : sc.getDeclaredMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if ("a".equals(m.getName()) && pt.length == 1 && pt[0] == String[].class) {
                        has = true;
                        break;
                    }
                }
                if (!has) continue;
                XposedBridge.hookAllMethods(sc, "a", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            if (!Store.getBool(Store.K_TW_UNLOCK, true)) return;
                            if (p.args.length != 1 || !(p.args[0] instanceof String[])) return;
                            for (String k : (String[]) p.args[0]) {
                                if (k == null) continue;
                                if (k.contains("premium") || k.contains("twitter_blue")) {
                                    p.setResult(Boolean.TRUE);
                                    unlocked.incrementAndGet();
                                    return;
                                }
                            }
                        } catch (Throwable ignored) { }
                    }
                });
                subsHooked = true;
                L.i(TAG, "订阅特性检查已接管 " + cn + "#a");
            } catch (Throwable ignored) { }
        }
        if (!subsHooked) L.w(TAG, "订阅特性检查没装上（i0/h0 都不认识）");

        // ⑦ 关掉「带水印下载」这条分支：解锁付费后，X 会走
        //    if (switch("subscriptions_watermarked_video_download_enabled")) d.c(...)
        //    那条链路产出的是 cacheDir/watermarked_video_download 里的中间文件。
        //    把开关读成 false，X 就走通用的 network.x.a(url, mime) 直下。
        //    ★ 注意：FeatureSwitchesRepository 是接口（方法无 body），invoke-interface 会分发到
        //      实现类 FeatureSwitchesRepositoryImpl 的 ArtMethod，hook 接口挂不到。
        //      所以实现类 + 接口都挂（实现类为主）。
        for (String fsn : new String[]{ "com.x.featureswitches.FeatureSwitchesRepositoryImpl",
                "com.x.featureswitches.FeatureSwitchesRepository" }) {
            try {
                Class<?> fs = XposedHelpers.findClass(fsn, cl);
                int fh = 0;
                for (java.lang.reflect.Method m : fs.getDeclaredMethods()) {
                    if (!"getBoolean".equals(m.getName()) || m.getParameterTypes().length != 2) continue;
                    if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (p.args.length < 1 || !(p.args[0] instanceof String)) return;
                                if (!"subscriptions_watermarked_video_download_enabled".equals(p.args[0])) return;
                                if (!Store.getBool(Store.K_TW_DOWNLOAD, true)) return;
                                p.setResult(Boolean.FALSE);
                                noWatermarkSwitch.incrementAndGet();
                            } catch (Throwable ignored) { }
                        }
                    });
                    fh++;
                }
                if (fh > 0) L.i(TAG, "带水印下载开关已强制关闭（" + fsn + "）");
            } catch (Throwable t) {
                L.w(TAG, "特性开关没装上 " + fsn + ": " + t);
            }
        }

        // ⑧ 强制显示「下载视频」菜单项（K_TW_SHOW_DL）
        //    12.52 反编译：视频 tab 菜单由 n4.m(lb) 生成，DownloadVideo 要同时满足
        //      · lb.e（t3 媒体）非空且 t3.h() == true —— 对 x4 就是 isDownloadable 字段 j
        //      · lb.g == l0.List —— l0 来自特性开关 subscriptions_video_download_placement
        //    所以这里做三件事：
        //      a) 序列化后把视频模型字段 j 置 true（12.50 模型 y4 / 12.51+ 模型 x4）
        //      b) 兜底 hook 模型 h()（isDownloadable getter）强制 true
        //      c) 特性开关 getString("subscriptions_video_download_placement") 强制 "list"
        boolean visHooked = false;
        for (String sn : new String[]{ "com.x.models.x4", "com.x.models.v4", "com.x.models.w4" }) {
            try {
                Class<?> ser = XposedHelpers.findClass(sn, cl);
                boolean has = false;
                for (java.lang.reflect.Method m : ser.getDeclaredMethods()) {
                    if ("deserialize".equals(m.getName())) { has = true; break; }
                }
                if (!has) continue;
                XposedBridge.hookAllMethods(ser, "deserialize", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            if (!Store.getBool(Store.K_TW_DOWNLOAD, true) || !Store.getBool(Store.K_TW_SHOW_DL, true)) return;
                            Object o = p.getResult();
                            if (o == null) return;
                            java.lang.reflect.Field f = null;
                            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                                try { f = c.getDeclaredField("j"); break; }
                                catch (NoSuchFieldException ignored) { }
                            }
                            if (f == null) return;
                            Class<?> t = f.getType();
                            if (t != boolean.class && t != Boolean.class) return;
                            f.setAccessible(true);
                            if (!f.getBoolean(o)) {
                                f.setBoolean(o, true);
                                forceDownloadable.incrementAndGet();
                            }
                        } catch (Throwable ignored) { }
                    }
                });
                visHooked = true;
                L.i(TAG, "下载可见性已接管 " + sn + " -> 模型.j");
            } catch (Throwable ignored) { }
        }
        if (!visHooked) L.w(TAG, "下载可见性没装上（v4/w4 都不认识）");

        // ⑧-b 兜底：模型 isDownloadable getter 强制 true（不走反序列化的模型也能显示）
        String[][] dlGetters = {
                { "com.x.models.x4", "h" },   // 12.51/12.52 视频模型
                { "com.x.models.y4", "h" },   // 12.50 视频模型
                { "com.x.models.z4", "g" },   // 12.53 视频模型（MediaContentVideo）
                { "com.x.models.s4", "g" },   // 12.53 GIF 模型
        };
        for (String[] mc : dlGetters) {
            try {
                Class<?> model = XposedHelpers.findClass(mc[0], cl);
                int mh = 0;
                for (java.lang.reflect.Method m : model.getDeclaredMethods()) {
                    if (!mc[1].equals(m.getName()) || m.getParameterTypes().length != 0) continue;
                    if (m.getReturnType() != boolean.class) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                if (!Store.getBool(Store.K_TW_DOWNLOAD, true) || !Store.getBool(Store.K_TW_SHOW_DL, true)) return;
                                if (Boolean.FALSE.equals(p.getResult())) {
                                    p.setResult(Boolean.TRUE);
                                    forceDownloadable.incrementAndGet();
                                }
                            } catch (Throwable ignored) { }
                        }
                    });
                    mh++;
                }
                if (mh > 0) L.i(TAG, "isDownloadable 兜底已装 " + mc[0] + "#" + mc[1]);
            } catch (Throwable ignored) { }
        }

        // ⑧-c 下载项位置：12.50/12.51/12.52 三版都有这个开关，强制成 list（菜单列表里显示）
        for (String fsn : new String[]{ "com.x.featureswitches.FeatureSwitchesRepositoryImpl",
                "com.x.featureswitches.FeatureSwitchesRepository" }) {
            try {
                Class<?> fs2 = XposedHelpers.findClass(fsn, cl);
                int fh = 0;
                for (java.lang.reflect.Method m : fs2.getDeclaredMethods()) {
                    if (!"getString".equals(m.getName()) || m.getParameterTypes().length != 2) continue;
                    if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (p.args.length < 1 || !(p.args[0] instanceof String)) return;
                                if (!"subscriptions_video_download_placement".equals(p.args[0])) return;
                                if (!Store.getBool(Store.K_TW_DOWNLOAD, true) || !Store.getBool(Store.K_TW_SHOW_DL, true)) return;
                                p.setResult("list");
                                placementForced.incrementAndGet();
                            } catch (Throwable ignored) { }
                        }
                    });
                    fh++;
                }
                if (fh > 0) L.i(TAG, "下载项位置已强制为 list（" + fsn + "）");
            } catch (Throwable t) {
                L.w(TAG, "下载项位置开关没装上 " + fsn + ": " + t);
            }
        }

        if (ok) {
            state = entryHooked ? State.OK : State.PARTIAL;
            note = (entryHooked ? "入口✓" : "入口✗") + " " + (deeplinkHooked ? "拦截✓" : "拦截✗")
                    + " " + (dlHooked ? "直链✓" : "直链✗") + " " + (statusHooked ? "条目✓" : "条目✗")
                    + " " + (unlockHooked ? "解锁✓" : "解锁✗")
                    + " " + (netHooked ? "网络✓" : "网络✗");
        } else {
            state = State.NOT_FOUND;
            note = "两个锚点都没找到（宿主版本变了？）";
        }
        return ok;
    }
    // ───────── 网络层接管 ─────────

    /** 同一 url 800ms 内只接管一次：x#a 与 d#c 可能先后都被调到。 */
    private static volatile String sinkUrl;
    private static volatile long sinkAt;

    /**
     * 「X 真的要下这个 mp4」→ 换成我们自己的下载器。
     *
     * 只看参数里有没有 video.twimg.com 的 mp4：
     *   - 不看方法名、不看调用方 —— 混淆名每版都变，URL 的域名不会变；
     *   - m3u8 跳过（那是 HLS 清单，不是文件）；
     *   - 非 void 的方法只记录不吞，避免把返回值弄成 null 让调用方 NPE。
     */
    private static XC_MethodHook networkSink() {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (!Store.getBool(Store.K_TW_DOWNLOAD, true)) return;
                    String url = videoUrl(p.args);
                    if (url == null) return;
                    lastUrl = url;
                    captured.incrementAndGet();

                    // MethodHookParam.method 的静态类型是 java.lang.reflect.Member，
                    // 取返回类型要先确认它确实是 Method（构造器就没有返回类型）
                    java.lang.reflect.Member mb = p.method;
                    boolean isVoid = mb instanceof java.lang.reflect.Method
                            && ((java.lang.reflect.Method) mb).getReturnType() == void.class;
                    if (!isVoid) {
                        L.i(TAG, "网络层命中（有返回值，只记录）: " + url);
                        return;
                    }
                    long now = System.currentTimeMillis();
                    if (url.equals(sinkUrl) && now - sinkAt < 800L) {
                        p.setResult(null);       // 仍然吞掉，避免重复下同一份
                        return;
                    }
                    sinkUrl = url;
                    sinkAt = now;

                    p.setResult(null);           // 吞掉 X 自己的下载
                    entryHit.incrementAndGet();
                    L.i(TAG, "网络层接管，改用本地下载 " + url);
                    downloadAsync(new TwMedia.Pick(url, 0), lastPostId);
                } catch (Throwable t) {
                    L.e(TAG, "网络层接管异常", t);
                }
            }
        };
    }

    /** 参数里的第一个 video.twimg.com 的 mp4 直链。 */
    private static String videoUrl(Object[] args) {
        if (args == null) return null;
        for (Object a : args) {
            if (!(a instanceof String)) continue;
            String s = (String) a;
            if (!s.contains("video.twimg.com")) continue;
            if (s.contains(".m3u8")) continue;
            if (!s.contains(".mp4")) continue;
            if (!s.startsWith("http")) continue;
            return s;
        }
        return null;
    }

    /** deeplink 拦截后的兜底入口：有捕获到的直链就用，没有就用 postId 换。 */
    private static void startOwnDownload() {
        String direct = lastUrl;
        downloadAsync(direct != null && direct.startsWith("http") ? new TwMedia.Pick(direct, 0) : null, lastPostId);
    }

    /**
     * 分享面板里本模块插入的「保存」项点击 → 用该媒体的 variants 走本地下载。
     * 返回 false 表示这个媒体选不出 mp4（照片等）或失败，交回原生回调。
     * 只由 TwShare 对 INSERTED 项调用，不碰 X 原生项。
     */
    public static boolean downloadShareMedia(Object media) {
        if (media == null) return false;
        try {
            Object variants = invokeNoArg(media, "e");
            if (!(variants instanceof java.util.List)) variants = invokeNoArg(media, "d");
            TwMedia.Pick pick = TwMedia.pickBest(variants, CL);
            if (pick == null || pick.url == null) {
                L.i(TAG, "分享面板保存：选不出 mp4，交回原生");
                return false;
            }
            String pid = lastPostId;
            if (pid == null || pid.length() == 0 || "-".equals(pid)) pid = "share";
            lastUrl = pick.url;
            L.i(TAG, "分享面板保存 → 本地下载 " + pick);
            downloadAsync(pick, pid);
            return true;
        } catch (Throwable t) {
            L.w(TAG, "分享面板保存下载失败: " + t);
            return false;
        }
    }

    /** 统一出口：给了 pick 就直接下；没有就用 postId 走公开 syndication 接口换。 */
    private static void downloadAsync(final TwMedia.Pick pick, final String postId) {
        final Context ctx = Ctx.get();
        if (ctx == null) { L.w(TAG, "无 Context，跳过下载"); return; }
        if (!Store.getBool(Store.K_TW_DOWNLOAD, true)) { L.i(TAG, "开关关闭，不下载"); return; }
        final int ahead = QUEUED.getAndIncrement();
        if (ahead > 0) L.i(TAG, "已入队，前面还有 " + ahead + " 个");
        SEQ.execute(new Runnable() {
            @Override public void run() {
                try {
                    TwMedia.Pick p = pick;
                    if (p == null || p.url == null) {
                        if (postId == null || postId.length() == 0 || "-".equals(postId)) {
                            L.w(TAG, "既没有直链也没有 postId，放弃");
                            return;
                        }
                        L.i(TAG, "无直链，走 syndication 换 variants，postId=" + postId);
                        p = TwMedia.fetchByStatusId(postId);
                    }
                    if (p == null || p.url == null) {
                        L.w(TAG, "换不到直链（postId=" + postId + "）");
                        return;
                    }
                    final String name = TwSave.fileName(postId, p.bitrate);
                    DownloadProgress.setOnCancel(new Runnable() {
                        @Override public void run() { TwSave.cancel(); }
                    });
                    DownloadProgress.begin(name);
                    TwSave.resetCancel();
                    TwSave.download(ctx, p.url, name, "https://x.com/", new TwSave.Cb() {
                        @Override public void onStart(long total) { DownloadProgress.update(0, total); }
                        @Override public void onProgress(long done, long total) { DownloadProgress.update(done, total); }
                        @Override public void onDone(String where) {
                            TwHistory.add(name);
                            DownloadProgress.done("已保存到相册");
                        }
                        @Override public void onError(Throwable t) {
                            String m = String.valueOf(t.getMessage());
                            DownloadProgress.fail("已取消".equals(m) ? "已取消" : "下载失败");
                        }
                    });
                } finally {
                    QUEUED.decrementAndGet();
                }
            }
        });
    }

    private static Class<?> findClassOrNull(String name, ClassLoader cl) {
        try { return XposedHelpers.findClass(name, cl); } catch (Throwable t) { return null; }
    }

    /** 180 秒内抓到过视频，就认为"当前在看视频"，浮标才有意义。 */
    public static boolean hasFreshVideo() {
        if (lastCaptureAt <= 0) return false;
        if (System.currentTimeMillis() - lastCaptureAt > 180_000L) return false;
        return lastUrl != null || lastPostId != null;
    }

    /** 浮标点击：用手上已有的地址直接下，没有就按 postId 走 syndication。 */
    public static void downloadCurrent() {
        String url = lastUrl;
        // 手上的地址优先（就是当前这条），没有才按 postId 去 syndication 换
        downloadAsync(url != null ? new TwMedia.Pick(url, 0) : null, lastPostId);
    }

    private static void markCapture() {
        lastCaptureAt = System.currentTimeMillis();
        try { TwFab.show(); } catch (Throwable ignored) { }
    }

    /** 从 com.x.models.s1（推文模型）取媒体列表 → 选最高码率 mp4 → 记进 lastUrl。 */
    private static void captureFromPost(Object s1) {
        try {
            Object mediaList = null;
            // q3 里的写法：p.a.g() —— 字段 a 里挂着内容，g() 返回媒体列表
            for (java.lang.reflect.Field f : s1.getClass().getDeclaredFields()) {
                if (f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                Object v = f.get(s1);
                if (v == null) continue;
                Object g = invokeNoArg(v, "g");
                if (g instanceof java.util.List && !((java.util.List<?>) g).isEmpty()) {
                    mediaList = g;
                    break;
                }
            }
            // 12.52 的 r1：媒体列表直接是 List 字段（j）
            if (mediaList == null) {
                for (java.lang.reflect.Field f : s1.getClass().getDeclaredFields()) {
                    if (f.getType() != java.util.List.class) continue;
                    f.setAccessible(true);
                    Object v = f.get(s1);
                    if (v instanceof java.util.List && !((java.util.List<?>) v).isEmpty()) {
                        mediaList = v;
                        break;
                    }
                }
            }
            if (mediaList == null) return;
            for (Object item : (java.util.List<?>) mediaList) {
                if (item == null || !isVideo(item)) continue;
                Object variants = invokeNoArg(item, "e");
                if (!(variants instanceof java.util.List)) variants = invokeNoArg(item, "d");
                TwMedia.Pick pick = TwMedia.pickBest(variants, CL);
                if (pick != null && pick.url != null) {
                    lastUrl = pick.url;
                    String pid = guessPostId(s1);
                    if (pid != null) lastPostId = pid;
                    L.i(TAG, "详情页条目已取址 " + pick);
                    markCapture();
                    return;
                }
            }
        } catch (Throwable t) {
            L.w(TAG, "从推文取址失败: " + t);
        }
    }

    /** 推文模型里形如 15~25 位纯数字的 String 字段就是 postId。 */
    private static String guessPostId(Object s1) {
        try {
            for (java.lang.reflect.Field f : s1.getClass().getDeclaredFields()) {
                if (f.getType() != String.class) continue;
                f.setAccessible(true);
                String v = (String) f.get(s1);
                if (v == null || v.length() < 15 || v.length() > 25) continue;
                boolean digits = true;
                for (int i = 0; i < v.length(); i++) {
                    if (!Character.isDigit(v.charAt(i))) { digits = false; break; }
                }
                if (digits) return v;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** u3.h()：这条媒体是不是视频（图片/GIF 交给原生，不动）。 */
    private static boolean isVideo(Object u3) {
        try {
            for (java.lang.reflect.Method m : u3.getClass().getMethods()) {
                if ("h".equals(m.getName()) && m.getParameterTypes().length == 0
                        && m.getReturnType() == boolean.class) {
                    m.setAccessible(true);
                    return ((Boolean) m.invoke(u3)).booleanValue();
                }
            }
        } catch (Throwable ignored) { }
        return true;   // 判定不出来就不拦
    }

    /** u3.d()：variants 列表（kotlinx.collections.immutable.c，本质是 List）。 */
    private static Object invokeNoArg(Object o, String name) {
        try {
            for (java.lang.reflect.Method m : o.getClass().getMethods()) {
                if (name.equals(m.getName()) && m.getParameterTypes().length == 0) {
                    m.setAccessible(true);
                    return m.invoke(o);
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }
}
