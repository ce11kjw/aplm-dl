package com.aplm123.dl.hooks;

import android.content.Context;

import java.util.Locale;
import java.util.TimeZone;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 地区 / 语言 / 时区伪装（v1.61）。
 *
 * ═══ 三层结构（照 com.seepd.toki 的分法）═══
 *   system_region   —— 系统地区（Configuration.locale 的国家部分）
 *   network_sim_region —— SIM 国家（getSimCountryIso / getNetworkCountryIso）
 *   carrier_region  —— 运营商（getSimOperatorName / getNetworkOperatorName / MCC+MNC）
 *
 * toki 把这三层做成独立开关；我们保留三层语义，但由 RegionPresets 一个预设
 * 统一驱动 —— 用户不需要理解区别，而且这样**必然自洽**
 * （分开填很容易填出「美国 + 中国运营商」这种矛盾组合，反而更容易被判定异常）。
 *
 * ═══ 关键 hook 点（照 toki 的 hook 名单）═══
 *   Locale.getDefault()           / Locale.getDefault(Locale.Category)
 *   LocaleList.getDefault() / getAdjustedDefault()
 *   Configuration.locale / getLocales()
 *   TimeZone.getDefault() / getTimeZone(String) / ZoneId.systemDefault()
 *   ICU: android.icu.util.TimeZone.getDefault()
 *   TelephonyManager: getSimCountryIso / getNetworkCountryIso / getSimOperator /
 *                     getSimOperatorName / getNetworkOperator / getNetworkOperatorName
 *
 * ⚠️ 全部 try/catch 单独安装 —— 某个类不存在（不同 ROM/版本）不能让整体失败。
 * ⚠️ 伪装只在开关开启时生效，关闭时 hook 直接透传原值。
 */
public final class SpoofEngine {

    private static final String TAG = "aplm-dl/spoof";

    private static volatile boolean installed;
    private static volatile Context appCtx;

    /** 诊断计数。 */
    public static volatile int localeHits;
    public static volatile int tzHits;
    public static volatile int telephonyHits;

    private SpoofEngine() {}
    /** ★ v1.61：宿主 onResume 时把真实 Context 喂进来（安装期拿不到）。 */
    public static void setContext(Context c) { appCtx = c == null ? null : c.getApplicationContext(); }


    /** 由 MainHook 在宿主 attach 后调用。 */
    public static void install(Context ctx, ClassLoader cl) {
        appCtx = ctx == null ? null : ctx.getApplicationContext();
        if (installed) return;
        installed = true;

        hookLocale(cl);
        hookTimeZone(cl);
        hookTelephony(cl);
        XposedBridge.log(TAG + ": install done");
    }

    // ───────────── 地区 / 语言 ─────────────

    private static void hookLocale(ClassLoader cl) {
        // Locale.getDefault()
        try {
            XposedBridge.hookAllMethods(Locale.class, "getDefault",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            Locale l = spoofedLocale();
                            if (l != null) { p.setResult(l); localeHits++; }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook Locale.getDefault failed " + t);
        }

        // Configuration.getLocales() / .locale —— 影响宿主读到的系统地区
        try {
            XposedBridge.hookAllMethods(android.content.res.Configuration.class, "getLocales",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            Locale l = spoofedLocale();
                            if (l == null) return;
                            try {
                                android.os.LocaleList ll =
                                        new android.os.LocaleList(l, Locale.US);
                                p.setResult(ll);
                                localeHits++;
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable ignored) { }
    }

    /** 需要伪装时返回目标 Locale，否则 null（= 不干预）。 */
    private static Locale spoofedLocale() {
        Context c = appCtx;
        if (c == null) return null;
        try {
            if (!Settings.bool(c, Settings.K_LANGUAGE_SPOOF)
                    && !Settings.bool(c, Settings.K_REGION_SPOOF)) return null;
            String code = Settings.str(c, Settings.K_LANGUAGE, null);
            String region = Settings.str(c, Settings.K_REGION, null);
            RegionPresets.Preset p = RegionPresets.get(region == null ? "US" : region);
            // 语言：优先用户显式设的，否则用预设的
            String lang = (code != null) ? code : p.language;
            Locale built = buildLocale(lang, p.code);
            return built != null ? built : new Locale("en", p.code);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把 "en-US" / "ja" 解析成 Locale；失败返回 null。 */
    private static Locale buildLocale(String lang, String fallbackCountry) {
        try {
            if (lang == null || lang.isEmpty()) return null;
            String[] parts = lang.split("[-_]");
            if (parts.length >= 2) return new Locale(parts[0], parts[1].toUpperCase(Locale.US));
            return new Locale(parts[0], fallbackCountry);
        } catch (Throwable t) {
            return null;
        }
    }

    // ───────────── 时区 ─────────────

    private static void hookTimeZone(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(TimeZone.class, "getDefault",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            TimeZone tz = spoofedTimeZone();
                            if (tz != null) { p.setResult(tz); tzHits++; }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook java TimeZone failed " + t);
        }

        // ICU 版本 —— 宿主内部大量使用 android.icu.util.TimeZone
        try {
            Class<?> icuTz = Class.forName("android.icu.util.TimeZone");
            XposedBridge.hookAllMethods(icuTz, "getDefault",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            TimeZone tz = spoofedTimeZone();
                            if (tz == null) return;
                            try {
                                Object icu = Class.forName("android.icu.util.TimeZone")
                                        .getMethod("getTimeZone", String.class)
                                        .invoke(null, tz.getID());
                                if (icu != null) { p.setResult(icu); tzHits++; }
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable ignored) { }

        // ZoneId.systemDefault()
        try {
            Class<?> zoneId = Class.forName("java.time.ZoneId");
            XposedBridge.hookAllMethods(zoneId, "systemDefault",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            TimeZone tz = spoofedTimeZone();
                            if (tz == null) return;
                            try {
                                Object z = zoneId.getMethod("of", String.class)
                                        .invoke(null, tz.getID());
                                if (z != null) { p.setResult(z); tzHits++; }
                            } catch (Throwable ignored) { }
                        }
                    });
        } catch (Throwable ignored) { }
    }

    private static TimeZone spoofedTimeZone() {
        Context c = appCtx;
        if (c == null) return null;
        try {
            if (!Settings.bool(c, Settings.K_TIMEZONE_SPOOF)
                    && !Settings.bool(c, Settings.K_REGION_SPOOF)) return null;
            String id = Settings.str(c, Settings.K_TIMEZONE, null);
            if (id == null) {
                RegionPresets.Preset p =
                        RegionPresets.get(Settings.str(c, Settings.K_REGION, "US"));
                id = p.timezone;
            }
            return TimeZone.getTimeZone(id);
        } catch (Throwable t) {
            return null;
        }
    }

    // ───────────── 运营商 / SIM ─────────────

    /** TelephonyManager 上要伪装的 getter → 预设里对应的取值。 */
    private static void hookTelephony(ClassLoader cl) {
        final String[] methods = {
                "getSimCountryIso", "getNetworkCountryIso",
                "getSimOperator", "getSimOperatorName",
                "getNetworkOperator", "getNetworkOperatorName",
                "getSimState", "getNetworkType",
        };
        for (final String m : methods) {
            try {
                XposedBridge.hookAllMethods(
                        Class.forName("android.telephony.TelephonyManager", false, cl),
                        m, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                Object v = spoofedTelephony(m);
                                if (v != null) { p.setResult(v); telephonyHits++; }
                            }
                        });
            } catch (Throwable ignored) {
                // 该类/方法在本 ROM 上不存在 —— 跳过
            }
        }
        XposedBridge.log(TAG + ": telephony hooks attempted");
    }

    private static Object spoofedTelephony(String method) {
        Context c = appCtx;
        if (c == null) return null;
        try {
            if (!Settings.bool(c, Settings.K_REGION_SPOOF)) return null;
            RegionPresets.Preset p =
                    RegionPresets.get(Settings.str(c, Settings.K_REGION, "US"));
            switch (method) {
                case "getSimCountryIso":
                case "getNetworkCountryIso":
                    return p.networkCountry();
                case "getSimOperator":
                case "getNetworkOperator":
                    return p.simOperator();          // MCC+MNC
                case "getSimOperatorName":
                case "getNetworkOperatorName":
                    return p.carrier;
                case "getSimState":
                    return 5;                        // READY
                default:
                    return null;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /** 诊断单行。 */
    public static String status() {
        return "locale=" + localeHits + " tz=" + tzHits + " telephony=" + telephonyHits;
    }
}
