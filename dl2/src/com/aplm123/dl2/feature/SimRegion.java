package com.aplm123.dl2.feature;

import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.TelephonyManager;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.TimeZone;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * ★★★ v2 SIM / 地区伪装。
 *
 * ===== 为什么这个功能必须最先做 =====
 * 没有它 TikTok 在国内根本刷不出内容，后面的无水印无法测试。
 *
 * ===== 调研结论 =====
 * `Toki` 的 README 明确区分了两类功能：
 *   「SIM、语言、时区、GPS、下载路径修改**不需要符号扫描**；
 *     无水印下载需要源选择适配」
 * ⇒ SIM 伪装属于**稳定层**，hook 的是 Android 系统 API（不会随 TikTok 更新失效）。
 *
 * ===== 与 v1 的区别 =====
 * v1 的 RegionSpoof 每次命中都去读 SharedPreferences（1060+ 次），
 * 挂在 getSimCountryIso 这种高频方法上非常伤。
 * v2 改为 **1 秒内存缓存**，用户改设置最多 1 秒后生效。
 */
public final class SimRegion implements Feature {

    private static final String TAG = "simregion";

    private volatile State state = State.IDLE;
    private volatile String note = "未安装";
    /** 实际挂上的 hook 数。 */
    private static volatile int hooked;

    public static volatile int hits;
    public static volatile String lastHit = "-";

    // ───────── 1 秒缓存 ─────────
    private static volatile RegionPresets.P cached;
    private static volatile boolean cachedOn;
    private static volatile long cachedAt;
    private static final long TTL = 1000L;
    private static final Object LOCK = new Object();

    @Override public String id() { return "sim_region"; }
    @Override public String title() { return "SIM / 地区伪装"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        try {
            int n = 0;
            StringBuilder detail = new StringBuilder();

            // ★★ v2：**分组安装 + 分组开关**。
            // 实测发现整体安装会让 TikTok 崩溃，但不知道是哪一组。
            // 现在每组独立开关（Store 里的 sim_g1~g4），默认全开，
            // 出问题时可单独关掉定位。

            // 组 1：TelephonyManager（最基础，少有人不开）
            if (Store.getBool("sim_g1", true)) {
                int g = 0;
                g += hook(TelephonyManager.class, "getSimCountryIso",       STR);
                g += hook(TelephonyManager.class, "getNetworkCountryIso",   STR2);
                g += hook(TelephonyManager.class, "getSimOperator",         OPR);
                g += hook(TelephonyManager.class, "getNetworkOperator",     OPR2);
                g += hook(TelephonyManager.class, "getSimOperatorName",     CAR);
                g += hook(TelephonyManager.class, "getNetworkOperatorName", CAR2);
                n += g;
                detail.append("G1=").append(g).append(' ');
            }

            // 组 2：SubscriptionInfo（双卡设备 TikTok 实际读这里）
            if (Store.getBool("sim_g2", true)) {
                int g = 0;
                g += hook(SubscriptionInfo.class, "getCountryIso",  STR);
                g += hook(SubscriptionInfo.class, "getMcc",         MCC);
                g += hook(SubscriptionInfo.class, "getMnc",         MNC);
                g += hook(SubscriptionInfo.class, "getMccString",   MCCS);
                g += hook(SubscriptionInfo.class, "getMncString",   MNCS);
                g += hook(SubscriptionInfo.class, "getCarrierName", CAR);
                n += g;
                detail.append("G2=").append(g).append(' ');
            }

            // 组 3：ServiceState
            if (Store.getBool("sim_g3", true)) {
                int g = 0;
                g += hook(ServiceState.class, "getOperatorNumeric",   OPR);
                g += hook(ServiceState.class, "getOperatorAlphaLong", CAR);
                g += hook(ServiceState.class, "getOperatorAlphaShort", CAR2);
                n += g;
                detail.append("G3=").append(g).append(' ');
            }

            // 组 4：时区（**风险最高**：ART 早期就调）—— 默认关
            if (Store.getBool("sim_g4", false)) {
                int g = 0;
                g += hookStatic(TimeZone.class, "getDefault", TZ);
                n += g;
                detail.append("G4=").append(g).append(' ');
            }

            hooked = n;
            if (n == 0) {
                state = State.NOT_FOUND;
                note = "一个方法都没挂上";
            } else {
                state = State.OK;
                note = "SIM 属性已挂 " + n + " 处 [" + detail.toString().trim() + "]";
            }
            L.i(TAG, note);
            return n > 0;

        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装失败: " + t.getClass().getSimpleName();
            L.e(TAG, note, t);
            return false;
        }
    }

    // ───────────── 各类替换逻辑 ─────────────

    private static final Replacer STR = new Replacer() {
        public Object v(RegionPresets.P p) { return p.code.toLowerCase(Locale.US); }
    };
    private static final Replacer STR2 = new Replacer() {
        public Object v(RegionPresets.P p) { return p.code.toLowerCase(Locale.US); }
    };
    private static final Replacer OPR = new Replacer() {
        public Object v(RegionPresets.P p) { return p.operator(); }
    };
    private static final Replacer OPR2 = new Replacer() {
        public Object v(RegionPresets.P p) { return p.operator(); }
    };
    private static final Replacer CAR = new Replacer() {
        public Object v(RegionPresets.P p) { return p.carrier; }
    };
    private static final Replacer CAR2 = new Replacer() {
        public Object v(RegionPresets.P p) { return p.carrier; }
    };
    private static final Replacer MCC = new Replacer() {
        public Object v(RegionPresets.P p) { return Integer.parseInt(p.mcc); }
    };
    private static final Replacer MNC = new Replacer() {
        public Object v(RegionPresets.P p) { return Integer.parseInt(p.mnc); }
    };
    private static final Replacer MCCS = new Replacer() {
        public Object v(RegionPresets.P p) { return p.mcc; }
    };
    private static final Replacer MNCS = new Replacer() {
        public Object v(RegionPresets.P p) { return p.mnc; }
    };
    private static final Replacer TZ = new Replacer() {
        public Object v(RegionPresets.P p) { return TimeZone.getTimeZone(p.timezone); }
    };
    private static final Replacer ZID = new Replacer() {
        public Object v(RegionPresets.P p) { return java.time.ZoneId.of(p.timezone); }
    };

    private interface Replacer {
        Object v(RegionPresets.P p);
    }

    /**
     * hook 一个实例方法。只挂返回类型与预期兼容的重载。
     */
    private static int hook(Class<?> target, String name, Replacer r) {
        int n = 0;
        for (Method m : target.getDeclaredMethods()) {
            if (!name.equals(m.getName())) continue;
            if (m.getParameterCount() != 0) continue;
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
            try {
                m.setAccessible(true);
                XposedBridge.hookMethod(m, mk(r, m.getReturnType()));
                n++;
            } catch (Throwable ignored) { }
        }
        return n;
    }

    private static int hookStatic(Class<?> target, String name, Replacer r) {
        int n = 0;
        for (Method m : target.getDeclaredMethods()) {
            if (!name.equals(m.getName())) continue;
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
            if (m.getParameterCount() != 0) continue;   // ★ 只挂无参重载
            try {
                m.setAccessible(true);
                XposedBridge.hookMethod(m, mk(r, m.getReturnType()));
                n++;
            } catch (Throwable ignored) { }
        }
        return n;
    }

    private static XC_MethodHook mk(final Replacer r, final Class<?> rt) {
        return new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                // ★★★ 关键：这里绝不能抛异常。
                // 旧版在此做了 setResult，但没保证类型一定匹配
                // —— 宿主会直接 ClassCastException 崩掉。
                try {
                    RegionPresets.P preset = preset();
                    if (preset == null) return;
                    Object v = r.v(preset);
                    if (v == null) return;
                    if (!compatible(rt, v)) return;   // 不匹配就放行，保持原值
                    p.setResult(v);
                    hits++;
                    if (hits % 200 == 1) lastHit = "第 " + hits + " 次命中";
                } catch (Throwable t) {
                    L.r(TAG, "hookerr", "替换异常: " + t.getClass().getSimpleName());
                }
            }
        };
    }

    /**
     * ★ 严格的类型兼容判定。
     * 包装类型（Integer/Long/String）与基本类型要分开看，
     * 否则 TimeZone/ZoneId 这类引用类型会被误判。
     */
    private static boolean compatible(Class<?> rt, Object v) {
        if (rt == null || v == null) return false;
        if (rt == int.class)     return v instanceof Integer;
        if (rt == long.class)    return v instanceof Long;
        if (rt == boolean.class) return v instanceof Boolean;
        if (rt.isPrimitive())    return false;
        return rt.isInstance(v);
    }

    // ───────────── 配置读取（1 秒缓存）─────────────

    private static RegionPresets.P preset() {
        long now = System.currentTimeMillis();
        if (now - cachedAt < TTL) return cachedOn ? cached : null;
        synchronized (LOCK) {
            now = System.currentTimeMillis();
            if (now - cachedAt < TTL) return cachedOn ? cached : null;
            cachedAt = now;
            if (!Store.getBool(Store.K_SIM_REGION, true)) {
                cachedOn = false; cached = null;
                return null;
            }
            String code = Store.getStr(Store.K_REGION_CODE, "US");
            RegionPresets.P p = RegionPresets.get(code);
            cached = p == null ? RegionPresets.def() : p;
            cachedOn = true;
            return cached;
        }
    }

    public static String stats() {
        RegionPresets.P p = preset();
        return "命中 " + hits + " 次 | 当前预设 "
                + (p == null ? "关闭" : p.label + "(" + p.operator() + ")")
                + " | " + lastHit;
    }
}
