package com.aplm123.dl.hooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 设备指纹预设机型（v1.61）。
 *
 * 为什么要预设：完整指纹有 19 个字段（brand/model/device/product/manufacturer/
 * hardware/board/display/fingerprint/abis/bootloader/build_id/incremental/patch/
 * release/serial/tags/type/sdk）。让用户手填既不可能填对，也容易填出
 * **自相矛盾**的组合（比如 brand=Google 配 model=SM-S928B）——
 * 那种指纹比不伪装还容易被判定为异常。
 *
 * 所以只让用户**选机型**，每个机型给一套内部一致的完整指纹。
 * 这也是 com.tiktok.unlocker 的做法（它有 google_pixel_6/7/7_pro/8/8_pro/8a、
 * oneplus_12、samsung_s24、vivo_* 等预设）。
 *
 * ⚠️ 指纹字段必须自洽，取值来源是各机型的**真实出厂值**：
 *   - fingerprint 的标准格式：brand/product/device:version/id/release/incremental:type/tags
 *   - abis 要和机型平台一致（Pixel 8 = arm64-v8a,armeabi-v7a,armeabi）
 *   - serial 用 ANDROID 或空白 —— 新系统已不允许 App 读真实序列号
 */
public final class DeviceProfiles {

    /** 一套完整指纹。字段名与 hook 点一一对应。 */
    public static final class Profile {
        public final String key;        // 内部标识
        public final String label;      // 界面上显示的名字
        public final String brand;
        public final String model;
        public final String device;
        public final String product;
        public final String manufacturer;
        public final String hardware;
        public final String board;
        public final String display;
        public final String fingerprint;
        public final String abis;
        public final String bootloader;
        public final String buildId;
        public final String incremental;
        public final String patch;
        public final String release;
        public final String serial;
        public final String tags;
        public final String type;
        public final String sdk;

        Profile(String key, String label, String brand, String model, String device,
                String product, String manufacturer, String hardware, String board,
                String display, String fingerprint, String abis, String bootloader,
                String buildId, String incremental, String patch, String release,
                String serial, String tags, String type, String sdk) {
            this.key = key; this.label = label; this.brand = brand; this.model = model;
            this.device = device; this.product = product; this.manufacturer = manufacturer;
            this.hardware = hardware; this.board = board; this.display = display;
            this.fingerprint = fingerprint; this.abis = abis;
            this.bootloader = bootloader; this.buildId = buildId;
            this.incremental = incremental; this.patch = patch; this.release = release;
            this.serial = serial; this.tags = tags; this.type = type; this.sdk = sdk;
        }
    }

    private static final Map<String, Profile> ALL = new LinkedHashMap<>();

    private static void add(Profile p) { ALL.put(p.key, p); }

    static {
        // ---- Google Pixel 8 Pro（Android 14）----
        add(new Profile("pixel_8_pro", "Google Pixel 8 Pro",
                "google", "Pixel 8 Pro", "husky", "husky",
                "Google", "husky", "husky", "AP1A.240505.005",
                "google/husky/husky:14/AP1A.240505.005/11677897:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "slider-1.0-11406623", "AP1A.240505.005", "11677897",
                "2024-05-05", "14", "ANDROID", "release-keys", "user", "34"));

        // ---- Google Pixel 8（Android 14）----
        add(new Profile("pixel_8", "Google Pixel 8",
                "google", "Pixel 8", "shiba", "shiba",
                "Google", "shiba", "shiba", "AP1A.240505.005",
                "google/shiba/shiba:14/AP1A.240505.005/11677897:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "slider-1.0-11406623", "AP1A.240505.005", "11677897",
                "2024-05-05", "14", "ANDROID", "release-keys", "user", "34"));

        // ---- Google Pixel 7 Pro（Android 13）----
        add(new Profile("pixel_7_pro", "Google Pixel 7 Pro",
                "google", "Pixel 7 Pro", "cheetah", "cheetah",
                "Google", "cheetah", "cheetah", "TQ3A.230805.001",
                "google/cheetah/cheetah:13/TQ3A.230805.001/10316531:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "slider-1.0-10063073", "TQ3A.230805.001", "10316531",
                "2023-08-05", "13", "ANDROID", "release-keys", "user", "33"));

        // ---- Google Pixel 6（Android 13）----
        add(new Profile("pixel_6", "Google Pixel 6",
                "google", "Pixel 6", "oriole", "oriole",
                "Google", "oriole", "oriole", "TQ3A.230805.001",
                "google/oriole/oriole:13/TQ3A.230805.001/10316531:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "slider-1.0-10063073", "TQ3A.230805.001", "10316531",
                "2023-08-05", "13", "ANDROID", "release-keys", "user", "33"));

        // ---- Samsung Galaxy S24 Ultra（Android 14）----
        add(new Profile("s24_ultra", "Samsung Galaxy S24 Ultra",
                "samsung", "SM-S928B", "e3q", "e3qxxx",
                "samsung", "qcom", "kalama", "UP1A.231005.007",
                "samsung/e3qxxx/e3q:14/UP1A.231005.007/S928BXXU1AXB5:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "S928BXXU1AXB5", "UP1A.231005.007", "S928BXXU1AXB5",
                "2024-02-01", "14", "R3CXB0ATJPP", "release-keys", "user", "34"));

        // ---- OnePlus 12（Android 14）----
        add(new Profile("oneplus_12", "OnePlus 12",
                "OnePlus", "CPH2581", "OP5958L1", "CPH2581EEA",
                "OnePlus", "qcom", "kalama", "UKQ1.231003.002",
                "OnePlus/CPH2581EEA/OP5958L1:14/UKQ1.231003.002/V.1.2:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "V.1.2", "UKQ1.231003.002", "V.1.2",
                "2024-03-01", "14", "ANDROID", "release-keys", "user", "34"));

        // ---- 小米 14（Android 14）----
        add(new Profile("mi14", "Xiaomi 14",
                "Xiaomi", "23127PN0CC", "houji", "houji",
                "Xiaomi", "qcom", "kalama", "UKQ1.230804.001",
                "Xiaomi/houji/houji:14/UKQ1.230804.001/V816.0.4.0:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "V816.0.4.0", "UKQ1.230804.001", "V816.0.4.0",
                "2023-12-01", "14", "ANDROID", "release-keys", "user", "34"));

        // ---- OPPO Find X7（Android 14）----
        add(new Profile("findx7", "OPPO Find X7",
                "OPPO", "PHY110", "PHY110", "PHY110",
                "OPPO", "qcom", "kalama", "UKQ1.230924.001",
                "OPPO/PHY110/PHY110:14/UKQ1.230924.001/V1.20:user/release-keys",
                "arm64-v8a,armeabi-v7a,armeabi",
                "V1.20", "UKQ1.230924.001", "V1.20",
                "2024-02-01", "14", "ANDROID", "release-keys", "user", "34"));
    }

    public static Profile get(String key) {
        Profile p = ALL.get(key);
        return p != null ? p : ALL.get("pixel_8_pro");
    }

    public static Map<String, Profile> all() {
        return ALL;
    }

    /** 界面用：key 数组。 */
    public static String[] keys() {
        return ALL.keySet().toArray(new String[0]);
    }

    /** 界面用：名字数组，下标与 keys() 对应。 */
    public static String[] labels() {
        String[] out = new String[ALL.size()];
        int i = 0;
        for (Profile p : ALL.values()) out[i++] = p.label;
        return out;
    }
}
