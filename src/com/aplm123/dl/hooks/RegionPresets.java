package com.aplm123.dl.hooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 地区预设（v1.61）。
 *
 * 为什么打包成「预设」而不是让用户分别填国家/运营商/MCC/MNC/时区/语言：
 * 这些字段**必须互相自洽**。例如国家=US 却配 MCC=460（中国）＋时区 Asia/Shanghai，
 * 会被直接判定为异常 —— 比不伪装更糟。
 *
 * 所以每个预设给一整组一致的取值。这也是 com.tiktok.unlocker 的做法
 * （它有「国家联动」「出口自动对齐伪装国家与运营商」「匹配的国家预设」）。
 *
 * 参考实现里 toki 把地区拆成三层：system_region / network_sim_region / carrier_region。
 * 我们保留三层语义，但由一个预设统一驱动 —— 用户不需要理解这三层的区别。
 */
public final class RegionPresets {

    /** 一组自洽的地区信息。 */
    public static final class Preset {
        public final String code;        // ISO 3166-1 alpha-2，如 US
        public final String label;       // 界面显示名
        public final String carrier;     // 运营商显示名（getSimOperatorName 的返回值）
        public final String mcc;         // 移动国家码
        public final String mnc;         // 移动网络码
        public final String timezone;    // IANA 时区
        public final String language;    // BCP-47，如 en-US
        public final double lat;         // 代表性城市纬度（位置模拟默认值）
        public final double lon;

        Preset(String code, String label, String carrier, String mcc, String mnc,
               String timezone, String language, double lat, double lon) {
            this.code = code; this.label = label; this.carrier = carrier;
            this.mcc = mcc; this.mnc = mnc; this.timezone = timezone;
            this.language = language; this.lat = lat; this.lon = lon;
        }

        /** getSimOperator() 的返回值：MCC+MNC 拼接。 */
        public String simOperator() { return mcc + mnc; }

        /** 网络国家码（ISO）。 */
        public String networkCountry() { return code.toLowerCase(java.util.Locale.US); }
    }

    private static final Map<String, Preset> ALL = new LinkedHashMap<>();

    private static void add(Preset p) { ALL.put(p.code, p); }

    static {
        add(new Preset("US", "美国", "T-Mobile", "310", "260",
                "America/New_York", "en-US", 40.7128, -74.0060));
        add(new Preset("GB", "英国", "EE", "234", "30",
                "Europe/London", "en-GB", 51.5074, -0.1278));
        add(new Preset("JP", "日本", "NTT docomo", "440", "10",
                "Asia/Tokyo", "ja-JP", 35.6762, 139.6503));
        add(new Preset("KR", "韩国", "SK Telecom", "450", "05",
                "Asia/Seoul", "ko-KR", 37.5665, 126.9780));
        add(new Preset("DE", "德国", "Telekom", "262", "01",
                "Europe/Berlin", "de-DE", 52.5200, 13.4050));
        add(new Preset("FR", "法国", "Orange", "208", "01",
                "Europe/Paris", "fr-FR", 48.8566, 2.3522));
        add(new Preset("IT", "意大利", "TIM", "222", "01",
                "Europe/Rome", "it-IT", 41.9028, 12.4964));
        add(new Preset("ES", "西班牙", "Movistar", "214", "07",
                "Europe/Madrid", "es-ES", 40.4168, -3.7038));
        add(new Preset("NL", "荷兰", "KPN", "204", "08",
                "Europe/Amsterdam", "nl-NL", 52.3676, 4.9041));
        add(new Preset("CH", "瑞士", "Swisscom", "228", "01",
                "Europe/Zurich", "de-CH", 47.3769, 8.5417));
        add(new Preset("SE", "瑞典", "Telia", "240", "01",
                "Europe/Stockholm", "sv-SE", 59.3293, 18.0686));
        add(new Preset("PL", "波兰", "Orange", "260", "03",
                "Europe/Warsaw", "pl-PL", 52.2297, 21.0122));
        add(new Preset("RU", "俄罗斯", "MTS", "250", "01",
                "Europe/Moscow", "ru-RU", 55.7558, 37.6173));
        add(new Preset("TR", "土耳其", "Turkcell", "286", "01",
                "Europe/Istanbul", "tr-TR", 41.0082, 28.9784));
        add(new Preset("AE", "阿联酋", "Etisalat", "424", "02",
                "Asia/Dubai", "ar-AE", 25.2048, 55.2708));
        add(new Preset("IN", "印度", "Airtel", "404", "10",
                "Asia/Kolkata", "en-IN", 19.0760, 72.8777));
        add(new Preset("TH", "泰国", "AIS", "520", "01",
                "Asia/Bangkok", "th-TH", 13.7563, 100.5018));
        add(new Preset("VN", "越南", "Viettel", "452", "04",
                "Asia/Ho_Chi_Minh", "vi-VN", 10.8231, 106.6297));
        add(new Preset("MY", "马来西亚", "Maxis", "502", "12",
                "Asia/Kuala_Lumpur", "ms-MY", 3.1390, 101.6869));
        add(new Preset("SG", "新加坡", "Singtel", "525", "01",
                "Asia/Singapore", "en-SG", 1.3521, 103.8198));
        add(new Preset("PH", "菲律宾", "Globe", "515", "02",
                "Asia/Manila", "en-PH", 14.5995, 120.9842));
        add(new Preset("ID", "印尼", "Telkomsel", "510", "10",
                "Asia/Jakarta", "id-ID", -6.2088, 106.8456));
        add(new Preset("TW", "台湾", "中华电信", "466", "92",
                "Asia/Taipei", "zh-TW", 25.0330, 121.5654));
        add(new Preset("HK", "香港", "CSL", "454", "00",
                "Asia/Hong_Kong", "zh-HK", 22.3193, 114.1694));
        add(new Preset("AU", "澳大利亚", "Telstra", "505", "01",
                "Australia/Sydney", "en-AU", -33.8688, 151.2093));
        add(new Preset("CA", "加拿大", "Rogers", "302", "720",
                "America/Toronto", "en-CA", 43.6532, -79.3832));
        add(new Preset("MX", "墨西哥", "Telcel", "334", "020",
                "America/Mexico_City", "es-MX", 19.4326, -99.1332));
        add(new Preset("BR", "巴西", "Vivo", "724", "06",
                "America/Sao_Paulo", "pt-BR", -23.5505, -46.6333));
        add(new Preset("AR", "阿根廷", "Claro", "722", "310",
                "America/Argentina/Buenos_Aires", "es-AR", -34.6037, -58.3816));
        add(new Preset("ZA", "南非", "Vodacom", "655", "01",
                "Africa/Johannesburg", "en-ZA", -26.2041, 28.0473));
    }

    public static Preset get(String code) {
        Preset p = ALL.get(code);
        return p != null ? p : ALL.get("US");
    }

    public static Map<String, Preset> all() { return ALL; }

    public static String[] codes() { return ALL.keySet().toArray(new String[0]); }

    public static String[] labels() {
        String[] out = new String[ALL.size()];
        int i = 0;
        for (Preset p : ALL.values()) out[i++] = p.label + " (" + p.code + ")";
        return out;
    }

    /** 按显示名反查 code（下拉框选中后回查用）。 */
    public static String codeOfLabel(String label) {
        if (label == null) return "US";
        for (Preset p : ALL.values()) {
            if (label.startsWith(p.label)) return p.code;
        }
        return "US";
    }
}
