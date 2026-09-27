package com.aplm123.dl.hooks;

import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * DownloadGate —— 无水印的**唯一正确注入点**（v5.2）
 *
 * ===== 反编译结论（46.8.3，/opt/tt46）=====
 *
 *   DownloadAbilityProtocol.LIZJ(String url, String savePath, String fileName) Z
 *     ← ★ 所有下载场景的唯一收口（视频/图集/IM私信/群拍）
 *     ← ★ 重试时也会再走一次（LX/1OdX 失败后 LJIIJ++，取列表新的那条重调）
 *
 *   AwemeVideoDownloadAbilityProtocol.<init>
 *     └─ 算出候选列表 LLJILJILJ，第 0 条 = 无水印版
 *
 *   LX/1OdX（下载结果监听器）
 *     └─ 失败 → LJIIJ++ → 取 LIZ[LJIIJ] → 重调 LIZJ
 *          ★★ 「水印时有时无」= 首次下载失败后的自动降级
 *
 * ===== v5.1 真机暴露的问题（v5.2 修）=====
 *
 * 日志实证：
 *   收口调用 3 次 / 其中需换 0 次 / 已改写 0 次
 *   传入地址 …/aweme/v1/play/?…&watermark=1&…
 *   收口说明 已是无水印          ← 判错了！
 *
 * 根因：v5.1 的 isClean() 只看 "ratio=default"，但收口收到的是
 * **另一套 URL 体系**（api16…tiktokv.us/aweme/v1/play/ + watermark 参数），
 * 根本不含 ratio=。于是带水印地址被判成"已是无水印"直接放行。
 *
 * 实测两套 URL 体系并存：
 *   ① CDN 系  v16m/v19.tiktokcdn-us.com/…/video/tos/…?…&bt=12177&…&ratio=default
 *             ↑ 候选列表里的是这套，ratio 参数区分水印
 *   ② API 系  api16-normal-useast8.tiktokv.us/aweme/v1/play/?…&watermark=0/1&…
 *             ↑ 收口收到的是这套，watermark 参数区分水印
 *
 * 还发现：候选列表里同时存在 watermark=0 和 watermark=1 两条 ——
 * **宿主给的关键判据是 watermark 参数，不是 ratio**。这才是主判据。
 *
 * ===== v5.2 判断逻辑 =====
 *   无水印 = watermark=0  ∨  ratio=default
 *   带水印 = watermark=1  ∨  (ratio 存在且 ≠ default)
 * 两个体系的判据都覆盖，避免再出现"判成干净结果放过带水印"。
 */
public final class DownloadGate {

    private static final String TAG = "aplm-dl/gate";

    /** 下载收口：所有场景都走它。 */
    private static final String CLS_CHOOSE =
            "com.ss.android.ugc.aweme.share.download.protocol.DefaultDownloadAbilityProtocol";
    private static final String M_CHOOSE = "LIZJ";

    /** 视频候选列表生成器。 */
    private static final String CLS_VIDEO_PROTO =
            "com.ss.android.ugc.trill.download.protocol.download.AwemeVideoDownloadAbilityProtocol";

    /** 图集候选列表生成器（照片帖走这条）。 */
    private static final String CLS_PHOTO_PROTO =
            "com.ss.android.ugc.trill.download.protocol.download.StoryPhotoDownloadAbilityProtocol";

    /** 候选列表字段名（46.8.3 实测，业务类字段未混淆）。 */
    private static final String F_CANDIDATES = "LLJILJILJ";

    /* ---------- 开关 ---------- */

    public static volatile boolean enabled = true;
    public static volatile boolean p0Enabled = true;
    public static volatile boolean p1Enabled = true;

    /* ---------- 统计 ---------- */

    public static volatile int chooseCalls;
    public static volatile int chooseHit;
    public static volatile int chooseSwapped;
    /** v5.2：被判成"已是无水印"而放行的次数（用于验证判断逻辑） */
    public static volatile int chooseAlready;
    public static volatile int listCalls;
    public static volatile int listItems;
    public static volatile int listSwapped;
    public static volatile String lastChooseIn = "-";
    public static volatile String lastChooseOut = "-";
    public static volatile String lastChooseNote = "-";
    public static volatile String lastListNote = "-";
    public static volatile String installState = "未安装";

    private DownloadGate() {}

    /* ================= 安装 ================= */

    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();
        sb.append(hookChoose(cl));
        sb.append(" | ");
        sb.append(hookList(cl, CLS_VIDEO_PROTO, "视频"));
        sb.append(" | ");
        sb.append(hookList(cl, CLS_PHOTO_PROTO, "图集"));
        installState = sb.toString();
        XposedBridge.log(TAG + ": " + installState);
    }

    private static String hookChoose(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(CLS_CHOOSE, cl, M_CHOOSE,
                    String.class, String.class, String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                onChoose(p);
                            } catch (Throwable t) {
                                lastChooseNote = "异常 " + t.getClass().getSimpleName();
                            }
                        }
                    });
            return "收口=已挂";
        } catch (Throwable t) {
            return "收口=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    private static void onChoose(XC_MethodHook.MethodHookParam p) {
        chooseCalls++;
        if (p.args == null || p.args.length < 3) return;
        Object a0 = p.args[0];
        if (!(a0 instanceof String)) return;
        String url = (String) a0;
        lastChooseIn = clip(url, 220);

        if (!enabled || !p0Enabled) {
            lastChooseNote = "开关关";
            return;
        }
        if (url == null || url.isEmpty()) {
            lastChooseNote = "空地址";
            return;
        }

        // 已经是无水印版就放行（幂等）
        // v5.2：这里两个体系的判据都要认，否则会像 v5.1 那样
        // 把 watermark=1 的带水印地址误判成干净而放行。
        if (isClean(url)) {
            chooseAlready++;
            lastChooseNote = "已是无水印";
            return;
        }

        chooseHit++;

        String clean = CleanSource.pick(url);
        if (clean == null) {
            lastChooseNote = "无对应无水印地址";
            lastChooseOut = "-";
            return;
        }

        p.args[0] = clean;
        chooseSwapped++;
        lastChooseOut = clip(clean, 220);
        lastChooseNote = "已换";

        try {
            UrlSwap.register(clean);
        } catch (Throwable ignored) { }
    }

    private static String hookList(ClassLoader cl, final String cls, final String label) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        onBuilt(p.thisObject, label);
                    } catch (Throwable t) {
                        lastListNote = label + " 异常 " + t.getClass().getSimpleName();
                    }
                }
            });
            return label + "列表=已挂";
        } catch (Throwable t) {
            return label + "列表=失败(" + t.getClass().getSimpleName() + ")";
        }
    }

    @SuppressWarnings("unchecked")
    private static void onBuilt(Object proto, String label) {
        listCalls++;
        if (proto == null) return;
        if (!enabled || !p1Enabled) {
            lastListNote = label + " 开关关";
            return;
        }
        java.lang.reflect.Field field = null;
        try {
            Class<?> k = proto.getClass();
            while (k != null && field == null) {
                try {
                    field = k.getDeclaredField(F_CANDIDATES);
                } catch (Throwable ignored) {
                    k = k.getSuperclass();
                }
            }
            if (field == null) {
                lastListNote = label + " 无候选字段";
                return;
            }
            field.setAccessible(true);
            Object v = field.get(proto);
            if (!(v instanceof List)) {
                lastListNote = label + " 候选字段非 List";
                return;
            }
            List<Object> list = (List<Object>) v;

            int n = list.size();
            listItems += n;
            int done = 0;
            for (int i = 0; i < n; i++) {
                Object o = list.get(i);
                if (!(o instanceof String)) continue;
                String u = (String) o;
                if (isClean(u)) { done++; continue; }
                String clean = CleanSource.pick(u);
                if (clean != null) {
                    list.set(i, clean);
                    done++;
                    listSwapped++;
                }
            }
            lastListNote = label + " 候选 " + n + " 条，改写 " + done + " 条";

            // P1 产出的无水印地址登记给 CleanSource，P0 换的时候有据可依
            for (int i = 0; i < n; i++) {
                Object o = list.get(i);
                if (o instanceof String && isClean((String) o)) {
                    CleanSource.register((String) o);
                }
            }
        } catch (Throwable t) {
            lastListNote = label + " 异常 " + t.getClass().getSimpleName();
        }
    }

    /* ================= 工具 ================= */

    /**
     * 判断是否已是无水印地址。
     *
     * v5.2：两套 URL 体系的判据都认。
     *
     *   ① CDN 系（候选列表）：ratio=default 是无水印
     *      —— 宿主无水印分支：Regex("(ratio=[^&]*)").replace(url,"ratio=default")
     *   ② API 系（下载收口）：watermark=0 是无水印，watermark=1 是带水印
     *      —— 真机实测候选里同时有 watermark=0 与 watermark=1 两条
     *
     * v5.1 只认 ①，导致收口收到 watermark=1 时判成"已是无水印"放行 —— 这是
     * 「之前下过的重新下载还带水印」的直接原因。
     */
    public static boolean isClean(String u) {
        if (u == null) return false;

        // ① watermark 参数是主判据（实测宿主自己就用它区分）
        //
        // ★ v4.12 修：v5.2 只取 watermark= 后面**一位**字符，
        //   真机出现 `watermark=01`（值不止一位），第一位是 '0' 于是
        //   被误判成"无水印"直接放行 —— 带水印地址原样下载，水印保留。
        //   修法：取到下一个 & 为止的**完整值**，再精确比较。
        String wm = param(u, "watermark");
        if (wm != null) {
            // "0" / "00" / "0.0" 视为无水印；"1" / "01" 视为带水印
            return !wm.isEmpty() && wm.charAt(0) == '0' && wm.indexOf('1') < 0;
        }

        // ② CDN 系的 ratio 判据
        if (u.contains("ratio=default")) return true;

        // 有 ratio 但不是 default → 带水印
        if (u.contains("ratio=")) return false;

        return false;
    }

    /** 是否是"明确带水印"的地址（用于诊断）。 */
    public static boolean isWatermarked(String u) {
        if (u == null) return false;
        String wm = param(u, "watermark");
        if (wm != null) {
            return wm.indexOf('1') >= 0;
        }
        return u.contains("ratio=") && !u.contains("ratio=default");
    }

    /**
     * 取 URL 查询参数 name 的**完整值**（到下一个 & 或 # 或串尾为止）。
     * 取不到返回 null。
     *
     * v4.12 新增：原先各处只取参数后一位字符，遇到 `watermark=01`
     * 这类多字符值会误判。统一走这里。
     */
    public static String param(String url, String name) {
        if (url == null || name == null) return null;
        String key = name + "=";
        int i = url.indexOf(key);
        while (i >= 0) {
            // 确保是完整参数名（前一位是 ? 或 &）
            if (i == 0 || url.charAt(i - 1) == '?' || url.charAt(i - 1) == '&') {
                int start = i + key.length();
                int end = start;
                while (end < url.length()) {
                    char c = url.charAt(end);
                    if (c == '&' || c == '#') break;
                    end++;
                }
                return url.substring(start, end);
            }
            i = url.indexOf(key, i + 1);
        }
        return null;
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    public static String dump() {
        return "收口 " + chooseCalls + " 次/需换 " + chooseHit + "/已换 " + chooseSwapped
                + "/本就干净 " + chooseAlready
                + " | 列表 " + listCalls + " 次/" + listItems + " 条/改写 " + listSwapped
                + "\n  装入: " + installState
                + "\n  入 : " + lastChooseIn
                + "\n  出 : " + lastChooseOut
                + "\n  注 : " + lastChooseNote
                + "\n  表 : " + lastListNote
                + "\n  " + CleanSource.dump();
    }
}
