package com.aplm123.dl.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * DownloadProtocolHook —— 无水印的**权威注入点**（v5.3）
 *
 * ===== 为什么换掉 v5.2 的候选列表构造器方案 =====
 *
 * v5.2 在 AwemeVideoDownloadAbilityProtocol.<init> 之后扫字段 LLJILJILJ。
 * 问题：构造器时机早，且要猜"这个实例对应哪个作品"。
 * 真机日志实证 —— rebuild 那一刻命中的是**图集**的 pickByPanelWindow()，
 * 结果按图集建了干净表（6 张图 / 视频候选空），用户下视频时找不到地址，
 * 跳过覆写，水印保留。**"拿错对象"是这套方案的死穴。**
 *
 * ===== 新方案：对象身份绑定，零竞态 =====
 *
 * 反编译（46.8.3 ⇄ 47.0.15 双版本逐行核对）：
 *
 *   DownloadAbilityProtocol<T extends LX/1OdK>        // 抽象基类
 *     ├─ field  public final LL : T                   // ★上下文对象（构造器 iput p1）
 *     ├─ abstract LIZ(Context)
 *     ├─ abstract LIZJ(String,String,String)Z         // 下载收口
 *     ├─ abstract LJFF() : List<String>               // ★候选 URL 列表 ← 本类挂这里
 *     ├─ abstract LJI()
 *     └─ abstract LJII(AbsDownloadListener)
 *
 *   上下文对象（X/1644 视频 / X/1642 图集）extends LX/167M
 *     └─ field  LJFF : com.ss.android.ugc.aweme.feed.model.Aweme   // ★作品
 *
 *   调用链：
 *     AwemeVideoDownloadAbilityProtocol.<init>(X/1644)
 *       → DefaultDownloadAbilityProtocol.<init>(LX/1OdK)
 *         → DownloadAbilityProtocol.<init>(LX/1OdK)  [iput-object p1 → LL]
 *     下载时 → protocol.LJFF() 返回候选列表，宿主自己消费
 *
 * **LJFF() 是实例方法，thisObject.LL.LJFF 就是"这条下载协议属于哪个作品"。**
 * 不再需要任何时间戳猜测。一次覆盖 5 种下载场景（视频/图集/IM私信/群拍）。
 *
 * ===== 双版本适配 =====
 *
 *   46.8.3 : LL:LX/1OdK;  / 47.0.15 : LL:LX/1JNT;
 *   方法名 LIZJ/LJFF 等**两版本完全一致**（业务类未混淆），
 *   混淆的只有类型 LX/xxxx —— 所以按"方法名+签名"找，不按类名找。
 */
public final class DownloadProtocolHook {

    private static final String TAG = "aplm-dl/proto";

    /** 下载协议抽象基类（两版本路径一致）。 */
    private static final String CLS_BASE =
            "com.ss.android.ugc.aweme.share.base.download.configuration.protocol.DownloadAbilityProtocol";

    /**
     * 实现 LJFF() 的**全部 5 个具体子类**（46.8.3 反编译核实，/opt/tt46/s15）。
     *
     * 实证：基类与 DefaultDownloadAbilityProtocol 都不实现 LJFF（保持 abstract），
     * 只有这 5 个类有 `public final LJFF()Ljava/util/List;` —— 纯 getter 返回
     * 各自的字段（如 AwemeVideo 返回 LLJILJILJ）。
     *
     * ★ 包路径是 com.ss.android.ugc.trill.download.protocol.download
     *   （不是 aweme.im.share.api.download —— 那是想当然写错的）
     */
    private static final String[] CLS_SUBS = {
            "com.ss.android.ugc.trill.download.protocol.download.AwemeVideoDownloadAbilityProtocol",
            "com.ss.android.ugc.trill.download.protocol.download.StoryPhotoDownloadAbilityProtocol",
            "com.ss.android.ugc.trill.download.protocol.download.IMPrivateVideoDownloadAbilityProtocol",
            "com.ss.android.ugc.trill.download.protocol.download.IMPrivateImageDownloadAbilityProtocol",
            "com.ss.android.ugc.trill.download.protocol.download.CampaignLottieDownloadAbilityProtocol",
    };

    /** 上下文对象里存 Aweme 的字段名（继承自 X/167M，两版本一致）。 */
    private static final String F_AWEME = "LJFF";

    /** 基类里存上下文对象的字段名（两版本一致）。 */
    private static final String F_CTX = "LL";

    /* ---------- 开关 ---------- */
    public static volatile boolean enabled = true;

    /* ---------- 统计 ---------- */
    public static volatile int calls;          // LJFF 被调用次数
    public static volatile int swapped;        // 成功改写次数
    public static volatile int already;        // 本就干净
    public static volatile int noAweme;        // 拿不到 Aweme
    public static volatile int noClean;        // 找不到无水印对应
    public static volatile int vidSkip;        // v4.12：video_id 不一致，拒绝改写
    public static volatile String lastVid = "-";
    public static volatile String lastIn = "-";
    public static volatile String lastOut = "-";
    public static volatile String lastNote = "-";
    public static volatile String installState = "未安装";

    private DownloadProtocolHook() {}

    /* ================= 安装 ================= */

    public static void install(ClassLoader cl) {
        StringBuilder sb = new StringBuilder();

        boolean ok = hookBase(cl);
        sb.append(ok ? "基类=已挂" : "基类=失败");

        if (!ok) {
            // 兜底：基类找不到时逐个挂子类（形状可能被裁剪）
            int n = 0;
            for (String cls : CLS_SUBS) {
                if (hookOne(cl, cls)) n++;
            }
            sb.append(" | 兜底子类=").append(n).append("/").append(CLS_SUBS.length);
        }

        installState = sb.toString();
        XposedBridge.log(TAG + ": " + installState);
    }

    /**
     * 挂基类的 LJFF()。
     *
     * 关键：**必须用 findAndHookMethod(类名, cl, 方法名)**，
     * 不能写死参数类型 —— 抽象方法无参，但不同版本可能有签名变化，
     * 这里按"无参 + 返回 List"的形状匹配。
     */
    /**
     * 挂所有**具体实现类**的 LJFF()。
     *
     * ★ Xposed 不允许 hook 抽象方法：
     *   IllegalArgumentException: Cannot hook abstract methods: ...LJFF()
     * 所以先在基类上枚举出全部子类名，再逐个挂其**实现方法**。
     * 抽象方法本身不挂，挂的是子类里那个 override 出来的实体方法。
     */
    private static boolean hookBase(ClassLoader cl) {
        try {
            Class<?> base = Class.forName(CLS_BASE, false, cl);

            // ① 先确认基类形状（诊断用）
            int abstractCount = 0;
            for (Method m : base.getDeclaredMethods()) {
                if (!"LJFF".equals(m.getName())) continue;
                if (m.getParameterTypes().length != 0) continue;
                if (!List.class.isAssignableFrom(m.getReturnType())) continue;
                if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) abstractCount++;
            }

            // ② 扫全部已知子类，挂它们的实现方法
            int hooked = 0;
            java.util.List<String> tried = new java.util.ArrayList<>();

            for (String cls : CLS_SUBS) {
                if (hookOne(cl, cls)) hooked++;
                tried.add(cls.substring(cls.lastIndexOf('.') + 1));
            }

            // ③ 再从基类所在 dex 里扫同包/同层子类（补全 CLS_SUBS 之外的）
            for (String cls : scanSubclasses(cl, base)) {
                if (hookOne(cl, cls)) hooked++;
            }

            XposedBridge.log(TAG + ": 基类 abstract=" + abstractCount
                    + " 子类挂上=" + hooked + " / 试过=" + tried);
            return hooked > 0;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hookBase failed " + t);
            return false;
        }
    }

    /**
     * 从继承关系里找更多子类：借宿主自己的 ClassLoader 事后扫描代价高，
     * 这里只做**已知锚点**的补充 —— 用 ClassFinder 的缓存/宿主类名规则。
     * 目前返回空；保留扩展位。CLS_SUBS 已覆盖 5 大场景。
     */
    private static java.util.List<String> scanSubclasses(ClassLoader cl, Class<?> base) {
        return new java.util.ArrayList<>();
    }

    /** 兜底：按具体类名挂 LJFF()（子类实现方法，名字可能也叫 LJFF）。 */
    private static boolean hookOne(ClassLoader cl, String cls) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            for (Method m : c.getDeclaredMethods()) {
                if (!"LJFF".equals(m.getName())) continue;
                if (m.getParameterTypes().length != 0) continue;
                if (!List.class.isAssignableFrom(m.getReturnType())) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            onCandidates(p);
                        } catch (Throwable t) {
                            lastNote = "异常 " + t.getClass().getSimpleName();
                        }
                    }
                });
                return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /* ================= 核心逻辑 ================= */

    /**
     * LJFF() 返回候选 URL 列表时被调用。
     *
     * 流程：
     *   ① thisObject.LL        → 上下文对象（X/1644 视频 / X/1642 图集）
     *   ② 上下文.LJFF          → Aweme（★身份绑定，不猜）
     *   ③ 拿 Aweme 算无水印地址
     *   ④ 替换返回的整个列表（全部改成无水印，防重试降级）
     */
    @SuppressWarnings("unchecked")
    private static void onCandidates(XC_MethodHook.MethodHookParam p) {
        calls++;
        if (!enabled) {
            lastNote = "开关关";
            return;
        }

        Object proto = p.thisObject;
        if (proto == null) {
            lastNote = "thisObject 空";
            return;
        }

        // ① 取上下文对象
        Object ctx = readField(proto, F_CTX);
        if (ctx == null) {
            lastNote = "无上下文字段 " + F_CTX + " @ " + proto.getClass().getSimpleName();
            return;
        }

        // ② 取 Aweme
        Object aweme = readField(ctx, F_AWEME);
        if (aweme == null) {
            noAweme++;
            lastNote = "上下文无 Aweme 字段 @ " + ctx.getClass().getSimpleName();
            return;
        }

        Object result = p.getResult();
        if (!(result instanceof List)) {
            lastNote = "返回值非 List";
            return;
        }
        List<Object> list = (List<Object>) result;
        if (list.isEmpty()) {
            lastNote = "候选列表空";
            return;
        }

        // ③ 用这个 Aweme 生成无水印地址
        //    AwemeModel.videoCandidates() 已按"最可能无水印"排序：
        //      downloadNoWatermarkAddr -> bitRate[].playAddr -> h264PlayAddr -> playAddr
        //    取第一条通过 CleanSource 判据的；否则退回原有干净表。
        String clean = null;
        List<String> cands = AwemeModel.videoCandidates(aweme);
        for (String c : cands) {
            if (DownloadGate.isClean(c)) { clean = c; break; }
        }
        if (clean == null) {
            String seed = (list.get(0) instanceof String) ? (String) list.get(0) : null;
            if (seed != null) clean = CleanSource.pick(seed);
        }
        if (clean == null && !cands.isEmpty()) {
            clean = cands.get(0);   // 最后兜底
        }
        if (clean == null) {
            noClean++;
            lastNote = "Aweme 无干净地址 aid=" + AwemeModel.awemeId(aweme)
                    + " 候选=" + cands.size();
            return;
        }

        // ④ 全部替换（防重试降级到带水印）
        String first = (list.get(0) instanceof String) ? (String) list.get(0) : "-";
        lastIn = clip(first, 200);

        // v4.12 安全阀：clean 与列表首条的 video_id 必须一致，
        // 否则拒绝改写（宁可带水印，也不能把这条协议指向别的视频）
        String cleanVid = videoKey(clean);
        String listVid = (list.get(0) instanceof String) ? videoKey((String) list.get(0)) : null;
        lastVid = (cleanVid == null ? "-" : cleanVid);
        if (cleanVid != null && listVid != null && !cleanVid.equals(listVid)) {
            vidSkip++;
            lastNote = "video_id 不一致，拒绝改写 clean=" + cleanVid + " list=" + listVid;
            return;
        }

        int n = list.size();
        int done = 0;
        for (int i = 0; i < n; i++) {
            Object o = list.get(i);
            if (!(o instanceof String)) continue;
            String u = (String) o;
            if (DownloadGate.isClean(u)) { done++; continue; }
            String uv = videoKey(u);
            if (uv != null && cleanVid != null && !uv.equals(cleanVid)) continue;
            list.set(i, clean);
            done++;
            swapped++;
        }
        if (done == 0) already++;

        CleanSource.register(clean);
        lastOut = clip(clean, 200);
        lastNote = "候选 " + n + " 条，改写 " + done + " 条";
    }

    /* ================= 反射工具 ================= */

    /** 沿继承链找字段（混淆类名会变，字段名两版本一致）。 */
    private static Object readField(Object obj, String name) {
        if (obj == null || name == null) return null;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                Object v = f.get(obj);
                if (v != null) return v;
            } catch (NoSuchFieldException ignored) {
                // 换父类
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /**
     * 从 URL 提取稳定的视频标识，用于判断"是不是同一条片"。
     * API 系取 video_id= 参数；其余取路径末段的长 id 串。
     * 取不到返回 null（调用方对 null 宽容处理）。
     */
    private static String videoKey(String url) {
        if (url == null) return null;
        String v = DownloadGate.param(url, "video_id");
        if (v != null && !v.isEmpty()) return v;
        int q = url.indexOf('?');
        String path = (q < 0) ? url : url.substring(0, q);
        int slash = path.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= path.length()) return null;
        String seg = path.substring(slash + 1);
        if (seg.length() >= 16 && seg.indexOf('.') < 0) return seg;
        return null;
    }

    private static String clip(String s, int max) {
        if (s == null) return "-";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /* ================= 诊断 ================= */

    public static String dump() {
        return "协议口 " + calls + " 次 / 改写 " + swapped + " / 本就干净 " + already
                + " / 无作品 " + noAweme + " / 无干净源 " + noClean
                + " / 拒绝错片 " + vidSkip + " (vid=" + lastVid + ")"
                + "\n  装入: " + installState
                + "\n  入 : " + lastIn
                + "\n  出 : " + lastOut
                + "\n  注 : " + lastNote;
    }
}
