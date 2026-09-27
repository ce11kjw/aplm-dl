package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import de.robv.android.xposed.XposedBridge;

/**
 * AdFeature —— 去广告（v4.11 新功能）
 *
 * ===== 反编译依据（46.8.3 逐行核对）=====
 *
 *   Aweme.isAd()Z:
 *     iget-boolean isAd:Z
 *     if-eqz -> cond_a          // isAd 为 false 直接返回 false
 *     iget-object awemeRawAd
 *     if-eqz -> cond_a          // awemeRawAd 为 null 也返回 false
 *     const/4 1 ; return        // ★ 两个都满足才是广告
 *
 *   判据字段（46.8.3）：
 *     isAd:Z(行949) / isSoftAd:Z(行1049) / awemeRawAd(行205)
 *     adAwemeSource:I(行41) / preventDownload:Z(行1753)
 *
 * ===== 策略：不改宿主，只在下载/展示前把这些字段置假 =====
 *
 * 注意：
 *   - 本类只提供**判据**和**清理动作**，不主动 hook 展示层
 *     （展示层走 View 层过滤会闪白块，必须在数据层）
 *   - preventDownload 是"官方禁止下载"标记，去广告后应一并解除
 */
public final class AdFeature {

    private static final String TAG = "aplm-dl/ad";

    public static volatile boolean enabled = true;
    public static volatile int seen;      // 见过的广告数
    public static volatile int cleaned;   // 清理过的
    public static volatile String lastNote = "-";

    private AdFeature() {}

    public static void install(ClassLoader cl) {
        lastNote = "已安装";
        XposedBridge.log(TAG + ": " + lastNote);
    }

    /** 是否广告（复刻宿主 isAd() 逻辑）。 */
    public static boolean isAd(Object aweme) {
        if (aweme == null) return false;
        try {
            Object v = Refl.field(aweme, "isAd", "is_ad");
            boolean flag = (v instanceof Boolean) && (Boolean) v;
            if (!flag) {
                Object s = Refl.field(aweme, "isSoftAd", "is_soft_ad");
                if (s instanceof Boolean && (Boolean) s) flag = true;
            }
            Object raw = Refl.field(aweme, "awemeRawAd", "aweme_raw_ad");
            if (!flag) return false;
            return raw != null;             // 与宿主同构：两者都满足
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 把 Aweme 上的广告标记清掉（就地修改）。
     * 只有 enabled 且确实是广告时才动。
     */
    public static boolean clean(Object aweme) {
        if (!enabled || aweme == null) return false;
        if (!isAd(aweme)) return false;
        seen++;
        try {
            setBool(aweme, "isAd", false);
            setBool(aweme, "isSoftAd", false);
            setBool(aweme, "preventDownload", false);   // 解除禁下
            setObj(aweme, "awemeRawAd", null);
            setObj(aweme, "aweme_raw_ad", null);
            setInt(aweme, "adAwemeSource", 0);
            cleaned++;
            lastNote = "清理 aid=" + AwemeModel.awemeId(aweme);
            return true;
        } catch (Throwable t) {
            lastNote = "清理失败 " + t.getClass().getSimpleName();
            return false;
        }
    }

    /* ================= 反射写入 ================= */

    private static void setBool(Object o, String name, boolean v) {
        write(o, name, boolean.class, Boolean.valueOf(v));
    }

    private static void setInt(Object o, String name, int v) {
        write(o, name, int.class, Integer.valueOf(v));
    }

    private static void setObj(Object o, String name, Object v) {
        write(o, name, null, v);
    }

    private static void write(Object o, String name, Class<?> type, Object v) {
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, v);
                return;
            } catch (NoSuchFieldException ignored) {
                // 换父类
            } catch (Throwable ignored) {
                return;
            }
        }
    }

    public static String dump() {
        return "去广告 " + (enabled ? "开" : "关")
                + " | 遇见 " + seen + " / 清理 " + cleaned + " | " + lastNote;
    }
}
