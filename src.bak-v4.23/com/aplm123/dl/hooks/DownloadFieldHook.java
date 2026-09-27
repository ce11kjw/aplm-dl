package com.aplm123.dl.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * DownloadFieldHook —— 原生下载无水印的**真实落点**（v4.20）
 *
 * ===== 为什么前几版全错 =====
 *
 * 实测证据（diag 22:44:22）：
 *   ★ 原生下载出口（v4.19）
 *   装入  接口=IDownloadNetworkHandler 实现类挂上=1
 *   统计  原生下载口 0 次 / 改写 0        ← 挂上了，但一次都没被调
 *
 * 反编译（46.8.3，/opt/tt46/dl11）查明原因 —— 注册被 AB 开关罩着：
 *
 *   DownloadComponentManagerService:41609
 *     sput-object p1, LX/0M7W;->LJJIIZI     ← 只有开关为真才执行
 *
 *   DownloadServiceImpl:7676 处
 *     SettingsManager.LIZ("sandbox_3rd_net_add_downloader_dfid", false)
 *     if-eqz v3, :cond_11d                  ← 开关默认 false → 整段跳过
 *         sget-object v0, LX/0M7d;->LIZ
 *         invoke-virtual {v1, v0}, setDownloadNetworkHandler(...)
 *
 * **开关没开 → LJJIIZI 永远是 null → X/0M7d.handle() 永远不被调用。**
 * 这和真机「挂上 1 个实现类、命中 0 次」完全对上。
 *
 * ===== 真正的 URL 出口 =====
 *
 *   X/0M7W.LIZIZ(Z, int, String url, String, List, int, Z, DownloadInfo)
 *       h = X/0M7W.LJJIIZI
 *       if (h != null) {
 *           String v = h.handle(url, headers);
 *           if (!TextUtils.isEmpty(v)) url = v;   ← ★ 返回值直接顶替 url
 *       }
 *       → 返回 LX/0MAp（网络请求）
 *
 * 且 X/0M7W 只有一个调用方 X/0MAA:42865 —— 干净、唯一。
 *
 * ===== 本类的做法：不动方法签名，只填那个静态字段 =====
 *
 * 不用 hook：LIZIZ 有 8 个混淆类型参数，签名跨版本必变；
 *           handle 因为没注册，压根不会被调。
 *
 * 只用反射把 X/0M7W.LJJIIZI 设成**我们自己的 handler**：
 *   - 字段名 LJJIIZI + 类型 IDownloadNetworkHandler（业务接口，未混淆）
 *   - handle(String, List) : String 签名极简，跨版本最稳
 *   - 宿主自己会采纳返回值（见上面 if (!empty(v)) url = v）
 *   - 完全绕开 AB 开关
 *
 * 实现接口用 **Proxy 动态代理**：不在编译期依赖宿主类，避免类加载问题。
 *
 * 改 URL 沿用 v4.13 验证过的「原地改参数」—— 只动 watermark=1→0
 * 或 ratio→default，其余字节一字不动，保住 pt / signaturev3 签名，
 * 避免再次花屏。
 * ============================================================
 */
public final class DownloadFieldHook {

    private static final String TAG = "aplm-dl/ndl";

    /** 字节下载器的网络工具类（业务类名，未混淆）。 */
    private static final String CLS_REQ = "X.0M7W";

    /** 字段名：注册进去的 IDownloadNetworkHandler。 */
    private static final String F_HANDLER = "LJJIIZI";

    /** 接口全名（未混淆，跨版本稳定）。 */
    private static final String IFACE =
            "com.ss.android.socialbase.downloader.depend.IDownloadNetworkHandler";

    /* ---------- 开关 ---------- */
    public static volatile boolean enabled = true;

    /* ---------- 统计 ---------- */
    public static volatile int installed;      // 成功塞进去几次
    public static volatile int calls;          // handle 被调用次数
    public static volatile int swapped;        // 成功改写次数
    public static volatile int already;        // 本就干净
    public static volatile int untouched;      // 改不动、原样返回
    public static volatile String lastIn = "-";
    public static volatile String lastOut = "-";
    public static volatile String note = "-";
    public static volatile String installState = "未安装";

    private DownloadFieldHook() { }

    /* ================= 安装 ================= */

    public static void install(final ClassLoader cl) {
        try {
            Class<?> iface = Class.forName(IFACE, false, cl);
            final Class<?> reqCls = Class.forName(CLS_REQ, false, cl);

            // 用动态代理实现接口 —— 不依赖宿主的具体实现类
            Object handler = Proxy.newProxyInstance(cl, new Class<?>[] { iface },
                    new InvocationHandler() {
                        @Override public Object invoke(Object proxy, Method m, Object[] a)
                                throws Throwable {
                            String name = m.getName();
                            if ("handle".equals(name) && a != null && a.length >= 1) {
                                return onHandle(a);
                            }
                            // 其它方法（toString / hashCode 等）给个安全默认值
                            if ("toString".equals(name)) return "aplm-dl-ndl";
                            if ("hashCode".equals(name)) return Integer.valueOf(System.identityHashCode(proxy));
                            if ("equals".equals(name)) return Boolean.valueOf(proxy == (a != null && a.length > 0 ? a[0] : null));
                            return null;
                        }
                    });

            Field f = findField(reqCls, F_HANDLER);
            if (f == null) {
                installState = "字段 " + F_HANDLER + " 未找到";
                XposedBridge.log(TAG + ": " + installState);
                return;
            }
            f.setAccessible(true);
            f.set(null, handler);
            installed++;
            installState = "字段已注入 | 字段=" + F_HANDLER
                    + " 原值=" + (f.get(null) == handler ? "已替换" : "?");
            XposedBridge.log(TAG + ": " + installState);
        } catch (Throwable t) {
            installState = "安装失败 " + t.getClass().getSimpleName() + ": " + t.getMessage();
            XposedBridge.log(TAG + ": " + installState);
        }
    }

    /* ================= 核心：改 URL ================= */

    private static Object onHandle(Object[] a) {
        String url = (a[0] instanceof String) ? (String) a[0] : null;
        calls++;
        lastIn = clip(url, 900);
        if (!enabled || url == null || url.length() == 0) {
            untouched++;
            return url;
        }
        try {
            if (isClean(url)) {
                already++;
                lastOut = lastIn;
                note = "本就干净(wm=" + DownloadGate.param(url, "watermark")
                        + ",ratio=" + DownloadGate.param(url, "ratio")
                        + ",gate=" + safeGateClean(url) + ")";
                return url;
            }
            // ★ 原地改参数：只动 watermark / ratio，其余字节一字不动
            String fixed = UrlGuard.resolve(url, null);
            if (fixed != null && !fixed.equals(url)) {
                swapped++;
                lastOut = clip(fixed, 900);
                note = "已改写";
                return fixed;
            }
            untouched++;
            lastOut = lastIn;
            note = "改不动，原样返回";
            return url;
        } catch (Throwable t) {
            untouched++;
            lastOut = lastIn;
            note = "异常 " + t.getClass().getSimpleName();
            return url;
        }
    }

    /** 诊断：DownloadGate.isClean 的结果（异常也记录）。 */
    private static String safeGateClean(String u) {
        try {
            return String.valueOf(DownloadGate.isClean(u));
        } catch (Throwable t) {
            return "EX:" + t.getClass().getSimpleName();
        }
    }

    /** 是否已是无水印地址（两套 URL 体系都认）。 */
    private static boolean isClean(String u) {
        try {
            if (DownloadGate.isClean(u)) return true;
        } catch (Throwable ignored) { }
        // API 系：watermark=0
        if (u.contains("watermark=0")) return true;
        // CDN 系：ratio=default
        if (u.contains("ratio=default")) return true;
        return false;
    }

    /* ================= 输出 ================= */

    public static String dump() {
        return "装入 " + installState
                + " | 口 " + calls + " 次 / 改写 " + swapped
                + " / 本就干净 " + already + " / 未动 " + untouched
                + "\n  入 : " + lastIn
                + "\n  出 : " + lastOut
                + "\n  注 : " + note;
    }

    /* ================= 反射工具 ================= */

    private static Field findField(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                return k.getDeclaredField(name);
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static String clip(String s, int n) {
        if (s == null) return "-";
        return s.length() <= n ? s : s.substring(0, n) + "\u2026";
    }
}
