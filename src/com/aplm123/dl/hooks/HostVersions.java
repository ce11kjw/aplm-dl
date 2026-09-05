package com.aplm123.dl.hooks;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 1:1 复刻 Dyyds assets/versions.json 的宿主版本锁。
 *
 * Dyyds 的 versions.json 每项：
 *   { id, name, versionCode, updateVersionCode }
 *   id                —— 宿主包名
 *   name              —— 中文名（抖音 / 抖音极速版 / AI抖音 / 多闪 …）
 *   versionCode       —— 已适配到的最低宿主版本
 *   updateVersionCode —— 该适配有效的最高宿主版本（超出说明宿主更新了、字段可能变）
 *
 * 用途与 Dyyds 一致：注入时读宿主 versionCode，落在区间内=已适配，
 * 高于 updateVersionCode=宿主已更新（提示需重新适配），低于 versionCode=宿主太旧。
 *
 * 不用 Gson：assets 里是固定结构，手写极简解析，避免多引一个依赖。
 */
public final class HostVersions {
    public static final class Entry {
        public final String id;
        public final String name;
        public final long versionCode;
        public final long updateVersionCode;
        Entry(String id, String name, long versionCode, long updateVersionCode) {
            this.id = id; this.name = name;
            this.versionCode = versionCode; this.updateVersionCode = updateVersionCode;
        }
    }

    /** 适配状态，口径与 Dyyds 的 versions.json 判定一致。 */
    public static final int STATE_UNKNOWN   = 0;  // versions.json 里没有这个宿主
    public static final int STATE_ADAPTED   = 1;  // versionCode <= host <= updateVersionCode
    public static final int STATE_TOO_OLD   = 2;  // host < versionCode
    public static final int STATE_TOO_NEW   = 3;  // host > updateVersionCode

    private static final Map<String, Entry> BY_ID = new HashMap<>();
    private static volatile boolean loaded;
    /** 模块 APK 绝对路径，由 MainHook.initZygote 交过来。 */
    private static volatile String modulePath;
    /** load 失败原因。诊断里要能看到，不然只知道"0 个"不知道为什么。 */
    private static volatile String loadError = "-";

    private HostVersions() {}

    public static void setModulePath(String p) { modulePath = p; }
    public static String modulePath() { return modulePath; }
    public static String loadError() { return loadError; }

    /**
     * 读 versions.json。两条路径依次试：
     *   1. modulePath 当 zip 直接读 —— 宿主进程唯一可靠的路子
     *   2. Context.getAssets() —— 只在模块自己进程里成立
     *
     * v1.6 只走 createPackageContext(模块包名)，Android 11+ 包可见性下抛异常，
     * 真机日志显示「已登记宿主 0 个（未加载）」。
     * 上一版修 parse() 的花括号配对没用 —— 压根没读到文件，解析器再对也没数据。
     */
    public static synchronized void load(Context ctxOrNull) {
        if (loaded) return;
        loaded = true;

        String p = modulePath;
        if (p == null) {
            loadError = "modulePath 为空（initZygote 未执行？）";
        } else {
            try {
                java.util.zip.ZipFile zip = new java.util.zip.ZipFile(p);
                try {
                    java.util.zip.ZipEntry e = zip.getEntry("assets/versions.json");
                    if (e == null) {
                        loadError = "zip 内无 assets/versions.json";
                    } else {
                        parse(readAll(zip.getInputStream(e)));
                        if (!BY_ID.isEmpty()) { loadError = "-"; return; }
                        loadError = "zip 内 versions.json 解析出 0 条";
                    }
                } finally {
                    zip.close();
                }
            } catch (Throwable t) {
                loadError = "zip 读取失败: " + t;
            }
        }

        if (ctxOrNull != null) {
            try {
                parse(readAll(ctxOrNull.getAssets().open("versions.json")));
                if (!BY_ID.isEmpty()) { loadError = "-"; }
            } catch (Throwable t) {
                loadError = loadError + " / assets 也失败: " + t;
            }
        }
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    /** 已登记条数，诊断用于区分“没读到 json”与“读到了但无此宿主”。 */
    public static synchronized int size() { return BY_ID.size(); }

    /** 是否已尝试加载过。 */
    public static boolean isLoaded() { return loaded; }

    /** 极简对象数组解析：只认 id / name / versionCode / updateVersionCode 四个键。 */
    /**
     * 极简对象数组解析：只认 id / name / versionCode / updateVersionCode 四个键。
     *
     * ❌ 旧版用 indexOf('}') 找对象结尾 —— 对 versions.json 这种平坦结构碰巧能跑，
     * 但字段值里一旦出现 '}' 就断。改成按花括号配对计数，并跳过字符串内的括号。
     */
    private static void parse(String json) {
        int i = 0;
        while (true) {
            int objStart = json.indexOf('{', i);
            if (objStart < 0) break;
            int objEnd = matchBrace(json, objStart);
            if (objEnd < 0) break;
            String obj = json.substring(objStart + 1, objEnd);
            String id = str(obj, "id");
            String name = str(obj, "name");
            long vc = num(obj, "versionCode");
            long uvc = num(obj, "updateVersionCode");
            if (id != null) BY_ID.put(id, new Entry(id, name == null ? id : name, vc, uvc));
            i = objEnd + 1;
        }
    }

    /** 从 open 位置的 '{' 找配对的 '}'，忽略字符串内的括号与转义。 */
    private static int matchBrace(String s, int open) {
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (esc) { esc = false; continue; }
            if (c == '\\') { esc = true; continue; }
            if (c == '"') { inStr = !inStr; continue; }
            if (inStr) continue;
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }

    private static String str(String obj, String key) {
        String k = "\"" + key + "\"";
        int p = obj.indexOf(k);
        if (p < 0) return null;
        int c = obj.indexOf(':', p + k.length());
        if (c < 0) return null;
        int q1 = obj.indexOf('"', c);
        if (q1 < 0) return null;
        int q2 = obj.indexOf('"', q1 + 1);
        if (q2 < 0) return null;
        return obj.substring(q1 + 1, q2);
    }

    /** 数字键：Dyyds 的 updateVersionCode 是字符串形式的数字，两种都吃。 */
    private static long num(String obj, String key) {
        String k = "\"" + key + "\"";
        int p = obj.indexOf(k);
        if (p < 0) return -1;
        int c = obj.indexOf(':', p + k.length());
        if (c < 0) return -1;
        int end = c + 1;
        StringBuilder digits = new StringBuilder();
        while (end < obj.length()) {
            char ch = obj.charAt(end);
            if (ch >= '0' && ch <= '9') digits.append(ch);
            else if (digits.length() > 0) break;
            else if (ch == ',' || ch == '}') break;
            end++;
        }
        if (digits.length() == 0) return -1;
        try { return Long.parseLong(digits.toString()); } catch (Throwable t) { return -1; }
    }

    public static Entry of(String pkg) { return pkg == null ? null : BY_ID.get(pkg); }

    /** 宿主适配状态。hostVersionCode 传宿主 PackageInfo.versionCode（或 longVersionCode）。 */
    public static int stateOf(String pkg, long hostVersionCode) {
        Entry e = of(pkg);
        if (e == null) return STATE_UNKNOWN;
        if (e.versionCode > 0 && hostVersionCode < e.versionCode) return STATE_TOO_OLD;
        if (e.updateVersionCode > 0 && hostVersionCode > e.updateVersionCode) return STATE_TOO_NEW;
        return STATE_ADAPTED;
    }

    public static String stateText(int state) {
        switch (state) {
            case STATE_ADAPTED: return "已适配";
            case STATE_TOO_OLD: return "宿主版本过低";
            case STATE_TOO_NEW: return "宿主已更新，待重新适配";
            default: return "未登记";
        }
    }

    /** 供独立 APP 列出全部登记宿主。 */
    public static Entry[] all() { return BY_ID.values().toArray(new Entry[0]); }
}
