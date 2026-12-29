package com.aplm123.dl2.feature;

import android.os.Build;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Google 相册 · Pixel XL 伪装。只作用于相册进程，个人自用。
 * 不碰 Play Integrity，不解锁新 Pixel 的付费/商用 AI 功能（那些要开 PIXEL_20xx_EXPERIENCE，
 * 一开就会丢掉 2016 Pixel 的原画备份判定）。
 *
 * 对照开源 PixelGuise / Pixelify 的挂点，不搬他们的代码：
 *   ① Build 字段写成 Pixel XL（marlin）
 *   ② hasSystemFeature：NEXUS_PRELOAD → true；凡是 PIXEL_*EXPERIENCE / PIXEL_*PRELOAD → false
 *   ③ getSystemAvailableFeatures 同样滤掉这些特性，并补上 NEXUS_PRELOAD
 *   ④ SystemProperties.get 兜底 ro.product.*（含 system/vendor 分区键）
 *
 * 真正的实现类是 android.app.ApplicationPackageManager。
 * 以前挂的 android.content.pm.ApplicationPackageManager 不存在，特征钩子一直没装上。
 *
 * 注入时机：MainHook 在 handleLoadPackage 里就调用本 Feature（不等 Application.attach），
 * 因为相册可能在 Application 创建之前就读 Build / hasSystemFeature；且相册包的所有进程
 * （含 :backup 等子进程）都会注入。
 */
public final class PhotosSpoof implements Feature {

    private static final String TAG = "gpspoof";

    /** 成对：字段名, 值（与 NexAlloy 相同；另补 HARDWARE/BOARD，老 Pixel 一致）。 */
    private static final String[] BUILD_FIELDS = {
            "BRAND", "google",
            "MANUFACTURER", "Google",
            "DEVICE", "marlin",
            "PRODUCT", "marlin",
            "MODEL", "Pixel XL",
            "FINGERPRINT", "google/marlin/marlin:10/QP1A.191005.007.A3/5972272:user/release-keys",
            "HARDWARE", "marlin",
            "BOARD", "marlin",
    };

    /** 系统属性兜底（键, 值）。 */
    private static final String[][] PROPS = {
            { "ro.product.model", "Pixel XL" },
            { "ro.product.brand", "google" },
            { "ro.product.manufacturer", "Google" },
            { "ro.product.device", "marlin" },
            { "ro.product.name", "marlin" },
            { "ro.product.board", "marlin" },
            { "ro.hardware", "marlin" },
            { "ro.build.fingerprint", "google/marlin/marlin:10/QP1A.191005.007.A3/5972272:user/release-keys" },
            { "ro.product.system.model", "Pixel XL" },
            { "ro.product.vendor.model", "Pixel XL" },
            { "ro.product.odm.model", "Pixel XL" },
            { "ro.product.product.model", "Pixel XL" },
            { "ro.product.system_ext.model", "Pixel XL" },
            { "ro.product.system.device", "marlin" },
            { "ro.product.vendor.device", "marlin" },
            { "ro.product.system.brand", "google" },
            { "ro.product.vendor.brand", "google" },
            { "ro.product.system.manufacturer", "Google" },
            { "ro.product.system.name", "marlin" },
    };

    private static final Map<String, String> PROP_MAP = new HashMap<String, String>() {{
        for (String[] p : PROPS) put(p[0], p[1]);
    }};

    private static final String[] ENABLE = {
            "com.google.android.apps.photos.NEXUS_PRELOAD",
            "com.google.android.apps.photos.nexus_preload",
    };

    private static final String[] DISABLE = {
            "com.google.android.apps.photos.PIXEL_2017_PRELOAD",
            "com.google.android.apps.photos.PIXEL_2018_PRELOAD",
            "com.google.android.apps.photos.PIXEL_2019_MIDYEAR_PRELOAD",
            "com.google.android.apps.photos.PIXEL_2019_PRELOAD",
            "com.google.android.feature.PIXEL_EXPERIENCE",
            "com.google.android.feature.PIXEL_2017_EXPERIENCE",
            "com.google.android.feature.PIXEL_2018_EXPERIENCE",
            "com.google.android.feature.PIXEL_2019_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2019_EXPERIENCE",
            "com.google.android.feature.PIXEL_2020_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2020_EXPERIENCE",
            "com.google.android.feature.PIXEL_2021_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2021_EXPERIENCE",
            "com.google.android.feature.PIXEL_2022_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2022_EXPERIENCE",
            "com.google.android.feature.PIXEL_2023_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2023_EXPERIENCE",
            "com.google.android.feature.PIXEL_2024_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2024_EXPERIENCE",
            "com.google.android.feature.PIXEL_2025_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2025_EXPERIENCE",
            "com.google.android.feature.PIXEL_2026_MIDYEAR_EXPERIENCE",
            "com.google.android.feature.PIXEL_2026_EXPERIENCE",
    };

    private static final Set<String> ENABLE_SET = new HashSet<String>();
    private static final Set<String> DISABLE_SET = new HashSet<String>();
    static {
        for (String s : ENABLE) ENABLE_SET.add(s);
        for (String s : DISABLE) DISABLE_SET.add(s);
    }

    /** hasSystemFeature 命中次数（真机看日志用）。 */
    public static volatile int hits;
    public static volatile String lastFeature = "-";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";

    @Override public String id() { return "gp_spoof"; }
    @Override public String title() { return "Pixel XL 伪装"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            // ① Build 静态字段（本进程内生效）。Android 14 的 static final 字段
            //    setStaticObjectField 可能抛 IllegalAccessException，失败时去 final 兜底。
            int fields = 0;
            StringBuilder fail = new StringBuilder();
            for (int i = 0; i + 1 < BUILD_FIELDS.length; i += 2) {
                if (setBuildField(BUILD_FIELDS[i], BUILD_FIELDS[i + 1])) fields++;
                else fail.append(BUILD_FIELDS[i]).append(' ');
            }
            L.i(TAG, "Build 字段已改 " + fields + "/" + (BUILD_FIELDS.length / 2)
                    + (fail.length() > 0 ? " 失败: " + fail : ""));

            // ② 真正的实现类在 android.app，不在 android.content.pm。
            int feats = hookFeatures(cl);

            // ③ SystemProperties.get 兜底：相册若直接读 ro.* 属性而不是 Build 字段
            int props = hookSystemProperties(cl);

            if (fields == 0 && feats == 0 && props == 0) {
                state = State.FAILED;
                note = "Build / 特性 / 属性都没挂上";
                L.w(TAG, note);
                return false;
            }
            state = (fields >= 4 && feats > 0) ? State.OK : State.PARTIAL;
            note = "Build " + fields + "/" + (BUILD_FIELDS.length / 2)
                    + " + hasSystemFeature×" + feats + " + SystemProperties×" + props;
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    private static final String[] PM_CLASSES = {
            "android.app.ApplicationPackageManager",
            "android.content.pm.ApplicationPackageManager",
    };

    /** null = 不干预。PIXEL_* 用前缀，避免年份表每年漏一档。 */
    private static Boolean overrideFeature(String f) {
        if (f == null || f.length() == 0) return null;
        if (ENABLE_SET.contains(f)) return Boolean.TRUE;
        if (DISABLE_SET.contains(f)) return Boolean.FALSE;
        String u = f.toUpperCase(java.util.Locale.US);
        if (u.contains("PIXEL") && (u.contains("EXPERIENCE") || u.contains("PRELOAD"))) return Boolean.FALSE;
        return null;
    }

    private static int hookFeatures(ClassLoader cl) {
        Class<?> apm = null;
        for (String cn : PM_CLASSES) {
            try {
                apm = Class.forName(cn, false, cl);
                break;
            } catch (Throwable ignored) { }
        }
        if (apm == null) {
            L.w(TAG, "找不到 ApplicationPackageManager");
            return 0;
        }
        int n = 0;
        try {
            XposedBridge.hookAllMethods(apm, "hasSystemFeature", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args == null || p.args.length == 0 || !(p.args[0] instanceof String)) return;
                        Boolean v = overrideFeature((String) p.args[0]);
                        if (v == null) return;
                        p.setResult(v);
                        hits++;
                        lastFeature = (v ? "ON " : "OFF ") + p.args[0];
                        L.r(TAG, "hf:" + p.args[0], "hasSystemFeature " + p.args[0] + " -> " + v);
                    } catch (Throwable ignored) { }
                }
            });
            n += 2;
        } catch (Throwable t) {
            L.w(TAG, "hook hasSystemFeature 失败: " + t);
        }
        try {
            XposedBridge.hookAllMethods(apm, "getSystemAvailableFeatures", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object r = p.getResult();
                        if (!(r instanceof android.content.pm.FeatureInfo[])) return;
                        android.content.pm.FeatureInfo[] arr = (android.content.pm.FeatureInfo[]) r;
                        java.util.ArrayList<android.content.pm.FeatureInfo> keep =
                                new java.util.ArrayList<android.content.pm.FeatureInfo>();
                        boolean hasNexus = false;
                        for (android.content.pm.FeatureInfo fi : arr) {
                            if (fi == null || fi.name == null) { keep.add(fi); continue; }
                            Boolean v = overrideFeature(fi.name);
                            if (Boolean.TRUE.equals(v)) hasNexus = true;
                            if (Boolean.FALSE.equals(v)) continue;
                            keep.add(fi);
                        }
                        if (!hasNexus) {
                            android.content.pm.FeatureInfo add = new android.content.pm.FeatureInfo();
                            add.name = "com.google.android.apps.photos.NEXUS_PRELOAD";
                            keep.add(add);
                        }
                        p.setResult(keep.toArray(new android.content.pm.FeatureInfo[keep.size()]));
                        if (!listLogged) {
                            listLogged = true;
                            L.i(TAG, "特性列表已改写：NEXUS_PRELOAD 开，PIXEL 年份特性关，剩下 "
                                    + keep.size() + " 项");
                        }
                    } catch (Throwable ignored) { }
                }
            });
            n++;
        } catch (Throwable t) {
            L.w(TAG, "hook getSystemAvailableFeatures 失败: " + t);
        }
        L.i(TAG, "特性钩子挂在 " + apm.getName() + " ×" + n);
        return n;
    }

    /** 改一个 Build 静态字段：先常规反射；失败则尝试去掉 final 修饰符再写。 */
    private static boolean setBuildField(String name, String value) {
        try {
            XposedHelpers.setStaticObjectField(Build.class, name, value);
            return true;
        } catch (Throwable first) {
            try {
                java.lang.reflect.Field f = Build.class.getDeclaredField(name);
                f.setAccessible(true);
                stripFinal(f);
                f.set(null, value);
                return true;
            } catch (Throwable second) {
                L.w(TAG, "改 Build." + name + " 失败 | " + first + " / 兜底: " + second);
                return false;
            }
        }
    }

    /** 反射把 Field 的 final 修饰符去掉（Android 字段名 accessFlags，桌面 JVM 为 modifiers）。 */
    private static void stripFinal(java.lang.reflect.Field f) {
        try {
            java.lang.reflect.Field mf;
            try {
                mf = java.lang.reflect.Field.class.getDeclaredField("accessFlags");
            } catch (NoSuchFieldException e) {
                mf = java.lang.reflect.Field.class.getDeclaredField("modifiers");
            }
            mf.setAccessible(true);
            int mods = mf.getInt(f);
            mf.setInt(f, mods & ~java.lang.reflect.Modifier.FINAL);
        } catch (Throwable ignored) { }
    }

    /** hook android.os.SystemProperties.get(String) 与 get(String,String)。返回挂上的重载数。 */
    private static int hookSystemProperties(ClassLoader cl) {
        try {
            Class<?> sp = XposedHelpers.findClass("android.os.SystemProperties", cl);
            int before = SystemPropHook.installed ? 1 : 0;
            if (before == 0) {
                XposedBridge.hookAllMethods(sp, "get", new SystemPropHook());
                SystemPropHook.installed = true;
            }
            return 2;
        } catch (Throwable t) {
            L.w(TAG, "hook SystemProperties 失败: " + t);
            return 0;
        }
    }

    private static volatile boolean listLogged;
    private static volatile boolean propLogged;

    private static final class SystemPropHook extends XC_MethodHook {
        static boolean installed;

        @Override protected void beforeHookedMethod(MethodHookParam p) {
            try {
                if (p.args == null || p.args.length == 0) return;
                Object a = p.args[0];
                if (!(a instanceof String)) return;
                String v = PROP_MAP.get((String) a);
                if (v == null) return;
                p.setResult(v);
                if (!propLogged) {
                    propLogged = true;
                    L.i(TAG, "系统属性已改写，例如 " + a + " -> " + v);
                }
            } catch (Throwable ignored) { }
        }
    }

    public static String stats() {
        return "命中 " + hits + " 次 | 最近 " + lastFeature;
    }
}
