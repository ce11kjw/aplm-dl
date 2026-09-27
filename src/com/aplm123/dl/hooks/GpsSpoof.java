package com.aplm123.dl.hooks;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;

import java.lang.reflect.Method;
import java.util.Random;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 位置模拟（v1.61）。
 *
 * ═══ 实现分层 ═══
 * 参考实现（unlocker）做的是**完整 GPX 路径模拟**：地图选起终点生成真实道路路线、
 * 支持导入 GPX/KML 轨迹、轨迹回放。那需要轨迹插值 + 解析 + 地图 UI，
 * 工程量很大。这里先做**核心可用部分**：
 *
 *   ① 固定坐标伪装（hook Location.getLatitude/getLongitude/getTime）
 *   ② **微漂移**（自然抖动）—— unlocker 的原话：
 *      「几米自然抖动，避免长时间完全静止被风控识别」
 *      这个很关键：真实 GPS 从不会给出**完全相同**的坐标，
 *      一直返回同一个值反而是最明显的假信号
 *   ③ 去掉 mock 标记（hook isFromMockProvider / setIsFromMockProvider）
 *
 * ⚠️ hook 的是 `android.location.Location` 的 getter，而不是 LocationManager ——
 * 因为宿主要坐标最终都要经过 Location 对象，hook getter 覆盖面最广，
 * 不必逐个 hook 各厂商的定位实现。
 *
 * ⚠️ 漂移用**线性同余**而不是 Random：需要**确定性**（同一秒内多次调用返回一致），
 * 否则宿主在一次定位里读到忽东忽西的坐标会更可疑。
 */
public final class GpsSpoof {

    private static final String TAG = "aplm-dl/gps";

    private static volatile boolean installed;
    private static volatile Context appCtx;

    public static volatile int hits;

    /** 漂移种子（按秒推进，保证同秒内一致）。 */
    private static volatile long driftSecond;
    private static volatile double driftLat;
    private static volatile double driftLon;

    private GpsSpoof() {}
    /** ★ v1.61：宿主 onResume 时把真实 Context 喂进来（安装期拿不到）。 */
    public static void setContext(Context c) { appCtx = c == null ? null : c.getApplicationContext(); }


    public static void install(Context ctx, ClassLoader cl) {
        appCtx = ctx == null ? null : ctx.getApplicationContext();
        if (installed) return;
        installed = true;

        hook("getLatitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Double d = lat();
                if (d != null) { p.setResult(d); hits++; }
            }
        });
        hook("getLongitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Double d = lon();
                if (d != null) { p.setResult(d); hits++; }
            }
        });
        hook("getAltitude", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled()) p.setResult(30.0d);
            }
        });
        hook("getTime", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled()) p.setResult(System.currentTimeMillis());
            }
        });
        // 去掉「这是模拟位置」的标记 —— 有它等于自报家门
        hook("isFromMockProvider", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled()) p.setResult(Boolean.FALSE);
            }
        });
        hook("setIsFromMockProvider", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (enabled()) p.args[0] = Boolean.FALSE;
            }
        });
        XposedBridge.log(TAG + ": installed (fixed + drift + mock-off)");
    }

    private static void hook(String method, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllMethods(Location.class, method, cb);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook " + method + " failed " + t);
        }
    }

    private static boolean enabled() {
        Context c = appCtx;
        return c != null && Settings.bool(c, Settings.K_GPS_SPOOF);
    }

    private static double baseLat() {
        Context c = appCtx;
        if (c == null) return 0d;
        String region = Settings.str(c, Settings.K_REGION, "US");
        float v = Settings.f(c, Settings.K_GPS_LAT, 0f);
        if (v != 0f) return v;
        return RegionPresets.get(region).lat;
    }

    private static double baseLon() {
        Context c = appCtx;
        if (c == null) return 0d;
        String region = Settings.str(c, Settings.K_REGION, "US");
        float v = Settings.f(c, Settings.K_GPS_LON, 0f);
        if (v != 0f) return v;
        return RegionPresets.get(region).lon;
    }

    private static Double lat() {
        if (!enabled()) return null;
        updateDrift();
        return baseLat() + driftLat;
    }

    private static Double lon() {
        if (!enabled()) return null;
        updateDrift();
        return baseLon() + driftLon;
    }

    /**
     * 计算本秒的漂移量。
     *
     * 半径由 `gps_drift` 控制（米）。0 = 完全不漂（不推荐）。
     * 用秒级种子 + 线性同余 → 同一秒内多次调用结果一致，
     * 每秒变一次，看起来像人在轻微移动/坐车。
     */
    private static void updateDrift() {
        Context c = appCtx;
        if (c == null) return;
        long sec = System.currentTimeMillis() / 1000L;
        if (sec == driftSecond) return;
        driftSecond = sec;

        float radiusM = Settings.f(c, Settings.K_GPS_DRIFT, 5f);   // 默认 5 米
        if (radiusM <= 0f) {
            driftLat = 0d;
            driftLon = 0d;
            return;
        }
        // 确定性伪随机：同一秒必然得到同一个值
        Random r = new Random(sec);
        double angle = r.nextDouble() * Math.PI * 2;
        double dist = r.nextDouble() * radiusM;
        // 纬度 1 度 ≈ 111320 米；经度按纬度收缩
        driftLat = (dist * Math.sin(angle)) / 111320d;
        double cosLat = Math.cos(Math.toRadians(baseLat()));
        driftLon = (dist * Math.cos(angle)) / (111320d * Math.max(0.01d, cosLat));
    }

    /** 诊断单行。 */
    public static String status() {
        Context c = appCtx;
        if (c == null) return "未初始化";
        boolean on = Settings.bool(c, Settings.K_GPS_SPOOF);
        return (on ? "开" : "关")
                + " lat=" + String.format(java.util.Locale.US, "%.5f", baseLat())
                + " lon=" + String.format(java.util.Locale.US, "%.5f", baseLon())
                + " 漂移=" + Settings.f(c, Settings.K_GPS_DRIFT, 5f) + "m"
                + " 命中=" + hits;
    }
}
