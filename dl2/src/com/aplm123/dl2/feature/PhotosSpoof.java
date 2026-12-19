package com.aplm123.dl2.feature;

import android.os.Build;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Google 相册 · Pixel XL 伪装。
 *
 * 思路与 NexAlloy 的 SpoofFeaturesPatch 一致，改成运行时 hook：
 *   ① 把 android.os.Build 的机型字段改成 Pixel XL（marlin）
 *   ② hook ApplicationPackageManager.hasSystemFeature(String / String,int)：
 *        · com.google.android.apps.photos.NEXUS_PRELOAD / nexus_preload  → true
 *        · PIXEL_2017..2026_PRELOAD / PIXEL_EXPERIENCE / PIXEL_20xx_EXPERIENCE → false
 *      相册据此把设备识别为 Pixel XL → 解锁 Pixel 专属功能 + 原画质无限备份。
 *
 * 为什么要把 PIXEL_20xx_EXPERIENCE 全关掉：只开 NEXUS_PRELOAD 不够 —— 新 Pixel
 * 的 EXPERIENCE 特性会覆盖掉旧机型的「无限容量」判定，所以两者必须一开一关。
 *
 * 注意：只改本进程的 Build 静态字段与 hasSystemFeature 返回值，不改系统属性，
 * 不影响其它 App。
 */
public final class PhotosSpoof implements Feature {

    private static final String TAG = "gpspoof";

    /** 成对：字段名, 值（与 NexAlloy 相同）。 */
    private static final String[] BUILD_FIELDS = {
            "BRAND", "google",
            "MANUFACTURER", "Google",
            "DEVICE", "marlin",
            "PRODUCT", "marlin",
            "MODEL", "Pixel XL",
            "FINGERPRINT", "google/marlin/marlin:10/QP1A.191005.007.A3/5972272:user/release-keys",
    };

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
            // ① Build 静态字段（本进程内生效）
            int fields = 0;
            for (int i = 0; i + 1 < BUILD_FIELDS.length; i += 2) {
                try {
                    XposedHelpers.setStaticObjectField(Build.class, BUILD_FIELDS[i], BUILD_FIELDS[i + 1]);
                    fields++;
                } catch (Throwable t) {
                    L.w(TAG, "改 Build." + BUILD_FIELDS[i] + " 失败: " + t);
                }
            }

            // ② ApplicationPackageManager.hasSystemFeature（String 与 String,int 两个重载）
            Class<?> apm = Class.forName("android.content.pm.ApplicationPackageManager", false, cl);
            XposedBridge.hookAllMethods(apm, "hasSystemFeature", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args == null || p.args.length == 0) return;
                        Object a = p.args[0];
                        if (!(a instanceof String)) return;
                        String f = (String) a;
                        if (ENABLE_SET.contains(f)) {
                            p.setResult(Boolean.TRUE);
                            hits++;
                            lastFeature = "ON " + f;
                        } else if (DISABLE_SET.contains(f)) {
                            p.setResult(Boolean.FALSE);
                            hits++;
                            lastFeature = "OFF " + f;
                        }
                    } catch (Throwable ignored) { }
                }
            });

            if (fields == 0) {
                state = State.FAILED;
                note = "Build 字段一个都没改成";
                L.w(TAG, note);
                return false;
            }
            state = fields >= 4 ? State.OK : State.PARTIAL;
            note = "已伪装 " + fields + " 个 Build 字段 + hasSystemFeature";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    public static String stats() {
        return "命中 " + hits + " 次 | 最近 " + lastFeature;
    }
}
