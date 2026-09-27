package com.aplm123.dl.hooks;

import android.content.Context;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 设备指纹伪装（v1.61）。
 *
 * ═══ 做法 ═══
 * 指纹分两半：
 *   A. **Build 静态字段** —— `android.os.Build.BRAND/MODEL/DEVICE/...`
 *      这些是 static final，hook 字段读不可靠（很多被内联成常量）。
 *      unlocker 的做法是 hook `System.getProperty("ro.product.model")` 等，
 *      因为**宿主读 Build 字段前通常先走系统属性**（跨进程拿的）。
 *      → 我们照抄：hook `System.getProperty(String)` 与 `(String,String)`。
 *
 *   B. **逐字段兜底** —— 少数字段是可变的（非 final），
 *      直接反射改写 `Build.BRAND` 等。失败就跳过（final 改不动是正常的）。
 *
 * 参考实现（unlocker）的完整属性映射表（我们原样照抄）：
 *   ro.product.manufacturer / ro.product.brand / ro.product.model
 *   ro.product.device / ro.product.name / ro.product.board / ro.hardware
 *   ro.boot.hardware / ro.build.fingerprint / ro.build.id / ro.build.display.id
 *   ro.build.tags / ro.build.type / ro.bootloader / ro.serialno / ro.boot.serialno
 *   ro.product.cpu.abilist / ro.build.version.release / ro.build.version.sdk
 *   ro.build.version.security_patch / ro.build.version.incremental
 *
 * ⚠️ 只 hook `ro.*` 且只在白名单里 —— unlocker 的 `z(String)` 就是这个判据，
 * 不碰其他系统属性，避免影响宿主正常功能。
 */
public final class DeviceSpoof {

    private static final String TAG = "aplm-dl/device";

    private static volatile boolean installed;
    private static volatile Context appCtx;

    public static volatile int hits;

    private DeviceSpoof() {}
    /** ★ v1.61：宿主 onResume 时把真实 Context 喂进来（安装期拿不到）。 */
    public static void setContext(Context c) { appCtx = c == null ? null : c.getApplicationContext(); }


    public static void install(Context ctx, ClassLoader cl) {
        appCtx = ctx == null ? null : ctx.getApplicationContext();
        if (installed) return;
        installed = true;

        // ---- A. System.getProperty 两个重载 ----
        try {
            XposedBridge.hookAllMethods(System.class, "getProperty",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                if (!(p.args != null && p.args.length >= 1
                                        && p.args[0] instanceof String)) return;
                                String key = (String) p.args[0];
                                String v = valueFor(key);
                                if (v != null) { p.setResult(v); hits++; }
                            } catch (Throwable ignored) { }
                        }
                    });
            XposedBridge.log(TAG + ": System.getProperty hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook getProperty failed " + t);
        }

        // ---- B. 逐字段兜底（能改就改，改不动说明是 final，跳过）----
        try {
            applyBuildFields();
        } catch (Throwable ignored) { }
    }

    /** 取伪装值；不在白名单或没开开关返回 null。 */
    private static String valueFor(String key) {
        Context c = appCtx;
        if (c == null || key == null) return null;
        try {
            if (!Settings.bool(c, Settings.K_DEVICE_SPOOF)) return null;
            if (!isFingerprintProp(key)) return null;
            DeviceProfiles.Profile p =
                    DeviceProfiles.get(Settings.str(c, Settings.K_DEVICE_PROFILE, "pixel_8_pro"));
            switch (key) {
                case "ro.product.manufacturer": return p.manufacturer;
                case "ro.product.brand":        return p.brand;
                case "ro.product.model":        return p.model;
                case "ro.product.device":       return p.device;
                case "ro.product.name":         return p.product;
                case "ro.product.board":        return p.board;
                case "ro.hardware":
                case "ro.boot.hardware":        return p.hardware;
                case "ro.build.fingerprint":    return p.fingerprint;
                case "ro.build.id":             return p.buildId;
                case "ro.build.display.id":     return p.display;
                case "ro.build.tags":           return p.tags;
                case "ro.build.type":           return p.type;
                case "ro.bootloader":           return p.bootloader;
                case "ro.serialno":
                case "ro.boot.serialno":        return p.serial;
                case "ro.product.cpu.abilist":  return p.abis;
                case "ro.build.version.release":    return p.release;
                case "ro.build.version.sdk":        return p.sdk;
                case "ro.build.version.security_patch": return p.patch;
                case "ro.build.version.incremental":    return p.incremental;
                default: return null;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 白名单判据 —— 照 unlocker 的 `z(String)`。
     * 只拦这几类前缀，绝不碰其他系统属性。
     */
    private static boolean isFingerprintProp(String k) {
        return k.startsWith("ro.product.")
                || k.startsWith("ro.build.")
                || k.startsWith("ro.hardware")
                || k.startsWith("ro.boot.hardware")
                || k.startsWith("ro.boot.serialno")
                || k.startsWith("ro.bootloader")
                || k.equals("ro.serialno");
    }

    /**
     * 反射改写 Build 的静态字段。
     *
     * 为什么要单独做这一层：宿主有时**直接读 Build.MODEL 字段**而不走
     * System.getProperty。但 Build 的多数字段是 `static final String` ——
     * ART 下改 final 字段有两种结果：能改（未内联）或抛异常（已内联）。
     * 所以每个字段独立 try/catch，改不动的静默跳过，不影响其他字段。
     */
    private static void applyBuildFields() {
        Context c = appCtx;
        if (c == null || !Settings.bool(c, Settings.K_DEVICE_SPOOF)) return;
        DeviceProfiles.Profile p =
                DeviceProfiles.get(Settings.str(c, Settings.K_DEVICE_PROFILE, "pixel_8_pro"));

        String[][] map = {
                {"BRAND", p.brand},
                {"MODEL", p.model},
                {"DEVICE", p.device},
                {"PRODUCT", p.product},
                {"MANUFACTURER", p.manufacturer},
                {"HARDWARE", p.hardware},
                {"BOARD", p.board},
                {"DISPLAY", p.display},
                {"FINGERPRINT", p.fingerprint},
                {"BOOTLOADER", p.bootloader},
                {"ID", p.buildId},
                {"TAGS", p.tags},
                {"TYPE", p.type},
        };
        int ok = 0;
        for (String[] kv : map) {
            try {
                java.lang.reflect.Field f = android.os.Build.class.getDeclaredField(kv[0]);
                f.setAccessible(true);
                f.set(null, kv[1]);
                ok++;
            } catch (Throwable ignored) {
                // final 已内联 —— 正常，靠 System.getProperty 那层兜
            }
        }
        XposedBridge.log(TAG + ": Build fields applied " + ok + "/" + map.length);
    }

    public static String status() {
        Context c = appCtx;
        String prof = c == null ? "-" : Settings.str(c, Settings.K_DEVICE_PROFILE, "pixel_8_pro");
        return "profile=" + prof + " hits=" + hits;
    }
}
