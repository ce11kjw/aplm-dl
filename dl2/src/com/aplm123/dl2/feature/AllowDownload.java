package com.aplm123.dl2.feature;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.DexFind;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 强制允许下载：作者关闭「允许保存」时，原生分享面板里的下载按钮会消失。
 *
 * ===== 反编译依据（47.9.3 smali3）=====
 * com.ss.android.ugc.aweme.feed.model.AwemeStatus：
 *   .field public downloadStatus:I
 *   .method public final getDownloadStatus()I
 *   .method public final setDownloadStatus(I)V
 * 没有 isAllowDownload —— 权限判断只看这个 int。
 *
 * ===== 取值 =====
 * 实测「没有下载按钮」的视频 downloadStatus != 0；允许的为 0。
 * 所以 hook getter 一律返回 0。
 *
 * ⚠️ 只改 getter，不改字段本身 —— 避免影响其他逻辑（如埋点/风控上报）。
 */
public final class AllowDownload implements Feature {

    private static final String TAG = "allowdl";
    private static final String STATUS = "com.ss.android.ugc.aweme.feed.model.AwemeStatus";
    private static final String CONVERT = "com.ss.android.ugc.tiktok.ConvertHelper";
    private static final String AWEME_CLASS = "com.ss.android.ugc.aweme.feed.model.Aweme";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    public static volatile int forced;
    public static volatile int prevented;
    public static volatile int aclShown;
    public static volatile int dlAclOpen;
    public static volatile int saveEnabled;
    public static volatile String lastRaw = "-";

    /** 名单里的旧名，或 dex 里 key() 返回 "save" 的类。对不上就跳过。 */
    private static Class<?> hookSave(ClassLoader cl, String cn) {
        try {
            Class<?> c = XposedHelpers.findClass(cn, cl);
            if (!isSaveAction(c)) return null;
            XposedBridge.hookAllMethods(c, "enable", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!Boolean.TRUE.equals(p.getResult())) { p.setResult(Boolean.TRUE); saveEnabled++; }
                }
            });
            L.i(TAG, cn + ".enable 已强制 true");
            return c;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** enable() 无参，且自身或父类有 Aweme 字段。同名小类（消息接收器等）会被甩掉。 */
    private static boolean isSaveAction(Class<?> c) {
        boolean hasEnable = false;
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if ("enable".equals(m.getName()) && m.getParameterTypes().length == 0
                    && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                hasEnable = true;
                break;
            }
        }
        if (!hasEnable) return false;
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                if ("com.ss.android.ugc.aweme.feed.model.Aweme".equals(f.getType().getName())) return true;
            }
        }
        return false;
    }

    @Override public String id() { return "allow_download"; }
    @Override public String title() { return "强制显示保存按钮"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (cl == null) { state = State.FAILED; note = "ClassLoader 空"; return false; }
        try {
            Class<?> status = XposedHelpers.findClass(STATUS, cl);
            XposedBridge.hookAllMethods(status, "getDownloadStatus", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Object r = p.getResult();
                    if (r instanceof Integer) {
                        int raw = (Integer) r;
                        if (raw != 0) {
                            lastRaw = String.valueOf(raw);
                            forced++;
                        }
                    }
                    p.setResult(0);
                }
            });
            // ==== VideoControl.allowDownload：真正的「允许下载」开关 ====
            // ConvertHelper 里有个 Kotlin 扩展函数：
            //   com$ss$ugc$tiktok$proto$VideoControlV2$$com$ss$ugc$aweme$feed$model$VideoControl
            //   (LX/04s8; VideoControl) -> VideoControl
            // 它把 API 的 allow_download 写进 model，之后 UI 才读。
            // 名字带 $ 不好精确匹配，按「返回 VideoControl + 2 参数」筛。
            try {
                Class<?> conv = XposedHelpers.findClass(CONVERT, cl);
                int hooked = 0;
                for (java.lang.reflect.Method m : conv.getDeclaredMethods()) {
                    if (!"com.ss.android.ugc.aweme.feed.model.VideoControl".equals(m.getReturnType().getName())) continue;
                    if (m.getParameterCount() != 2) continue;
                    m.setAccessible(true);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            Object vc = p.getResult();
                            if (vc == null) return;
                            try {
                                Object cur = XposedHelpers.getObjectField(vc, "allowDownload");
                                if (cur instanceof Boolean && (Boolean) cur) return;
                                XposedHelpers.setObjectField(vc, "allowDownload", Boolean.TRUE);
                                forced++;
                            } catch (Throwable ignored) { }
                        }
                    });
                    hooked++;
                }
                L.i(TAG, "VideoControl 转换方法已挂 " + hooked + " 个");
            } catch (Throwable t) {
                L.w(TAG, "ConvertHelper 挂载失败", t);
            }

            // ==== Aweme.isPreventDownload()：真正的「禁止下载」标志 ====
            // smali: iget-boolean v0, p0, Aweme->preventDownload:Z / return v0
            try {
                Class<?> aweme = XposedHelpers.findClass(AWEME_CLASS, cl);
                XposedBridge.hookAllMethods(aweme, "isPreventDownload", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(p.getResult())) { prevented++; p.setResult(Boolean.FALSE); }
                    }
                });
                XposedBridge.hookAllMethods(aweme, "getPreventDownload$common_model_release", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(p.getResult())) { prevented++; p.setResult(Boolean.FALSE); }
                    }
                });
                L.i(TAG, "isPreventDownload 已挂");
            } catch (Throwable t) {
                L.w(TAG, "isPreventDownload 挂载失败", t);
            }

            // ==== ★ 真正的关键点：作者关了下载时，「保存」项根本不会被创建 ====
            // 0HiL.LJIIZILJ() 里建 0HnX（key()=="save"）之前：
            //   acl = aweme.getAwemeACLShareInfo().getDownloadGeneral()
            //   if (acl != null && acl.getShowType() == 0) return-void;
            // ⇒ 让 getDownloadGeneral() 返回 null，创建流程就会继续走下去。
            //   （注意：不能把 showType 改成 1，0KCU.enable() 里 showType==1 会把项禁用变灰）
            try {
                Class<?> aclShare = XposedHelpers.findClass(
                        "com.ss.android.ugc.aweme.feed.model.AwemeACLShare", cl);
                for (String getter : new String[]{"getDownloadGeneral", "getDownloadMaskPanel"}) {
                    XposedBridge.hookAllMethods(aclShare, getter, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            Object r = p.getResult();
                            if (r == null) return;
                            // 不返回 null（那会让面板拿到裸动作，渲染变异常），
                            // 而是把 showType 改成 2：看起来就像服务端允许下载。
                            try {
                                Object st = XposedHelpers.getObjectField(r, "showType");
                                if (st instanceof Integer && (Integer) st != 2) {
                                    XposedHelpers.setIntField(r, "showType", 2);
                                    dlAclOpen++;
                                }
                            } catch (Throwable ignored) { }
                        }
                    });
                }
                L.i(TAG, "下载 ACL showType 已强制为 2");
            } catch (Throwable t) {
                L.w(TAG, "AwemeACLShare 挂载失败", t);
            }

            // ==== ★ 最后一道：saveAction.enable() ====
            // 分享面板「保存」项（key()=="save"）的 enable()：
            //   acl.getDownloadGeneral() 非空 && showType==2 && isSharedStoryVisible && !评论视频 才 true
            //   其它一律 false
            // ⇒ 把 getDownloadGeneral 置空后，创建这关过了，但 enable() 变成 false
            //   （日志已见 "0Hi4.LIZJ 加入 key=save"，但 UI 不画）。所以这里强制 true。
            // ★ 类名每版重排：47.9.3 = X.0HnX，48.1.4 = X.0M0i，48.2.4 = X.0Qub，48.3.2 = X.0wlE，
            //   48.3.3 = X.1DbO（key() 返回 "save"、enable() 里同样是 getDownloadGeneral().getShowType() 判断）。
            //   48.2.4/48.3.2 里也有一个同名小类 X.0M0i（无 enable()），靠双条件自动跳过。
            // 本地包实测 key()=="save" 且自身或父类持有 Aweme 的类（每版两个：视频保存 + 同面板另一项）。
            // 旧名放前面：新版本里这些名字往往是别的类，靠下面的双条件跳过。
            String[] saveNames = {
                    "X.0HnX", "X.14b8",
                    "X.0M0i", "X.17PZ",
                    "X.0Qub", "X.1Msy",
                    "X.0wlE", "X.0wlF",
                    "X.1DbO", "X.1DbY"
            };
            Class<?> saveAction = null;
            String saveClsName = null;
            int saveHooked = 0;
            for (String cn : saveNames) {
                Class<?> hooked = hookSave(cl, cn);
                if (hooked == null) continue;
                saveHooked++;
                if (saveAction == null) { saveAction = hooked; saveClsName = cn; }
            }
            if (saveHooked == 0) {
                for (String apk : DexFind.hostApks(Ctx.get())) {
                    for (DexFind.Hit h : DexFind.methods(apk, "save", "key", 16)) {
                        Class<?> hooked = hookSave(cl, h.className);
                        if (hooked == null) continue;
                        saveHooked++;
                        if (saveAction == null) { saveAction = hooked; saveClsName = h.className; }
                    }
                    if (saveHooked > 0) break;
                }
            }
            if (saveHooked == 0) {
                L.w(TAG, "saveAction 没找到（名单和 key()=\"save\" 都没有）");
            }

            // ==== 点击链路探针（轻量、常驻）====
            // 用来区分：面板没派发 → 没 LJI；派发了但不下载 → 有 LJI 没下载链。
            // 48.2.4 的下载链类名也换了（原 X.1QZ7 现在是 WebChromeClient），
            // 找不到就只少一条日志，不影响功能。
            final String scn = saveClsName == null ? "saveAction" : saveClsName;
            if (saveAction != null) {
                try {
                    XposedBridge.hookAllMethods(saveAction, "LJI", new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.i(TAG, "点击到达 " + scn + ".LJI");
                        }
                    });
                    XposedBridge.hookAllMethods(saveAction, "LJIJJLI", new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.i(TAG, "进入 " + scn + ".LJIJJLI（开始下载流程）");
                        }
                    });
                } catch (Throwable t) {
                    L.w(TAG, "点击探针挂载失败", t);
                }
            }

            state = State.OK;
            note = "downloadStatus=0 + ACL showType=2 + save×" + saveHooked;
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装异常: " + t;
            L.e(TAG, "安装失败", t);
            return false;
        }
    }
}
