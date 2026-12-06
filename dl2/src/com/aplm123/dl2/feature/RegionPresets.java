package com.aplm123.dl2.feature;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ★ v2 地区预设。
 *
 * MCC/MNC 取自公开的运营商编码表（mcc-mnc.com）。
 * 每个预设需要的字段完全一样：country ISO / MCC / MNC / 运营商名 / 时区 / 语言。
 */
public final class RegionPresets {

    public static final class P {
        public final String code;      // ISO 3166-1 alpha-2，大写
        public final String mcc;
        public final String mnc;
        public final String carrier;
        public final String timezone;  // IANA
        public final String language;  // BCP-47 主标签
        public final String label;     // 中文显示名

        P(String code, String mcc, String mnc, String carrier,
          String timezone, String language, String label) {
            this.code = code; this.mcc = mcc; this.mnc = mnc;
            this.carrier = carrier; this.timezone = timezone;
            this.language = language; this.label = label;
        }

        /** getSimOperator() 的返回格式：MCC+MNC 连写。 */
        public String operator() { return mcc + mnc; }
    }

    private static final Map<String, P> ALL = new LinkedHashMap<>();

    static {
        add(new P("US", "310", "260", "T-Mobile",   "America/New_York", "en", "美国"));
        add(new P("US-ATT",  "310", "410", "AT&T",       "America/New_York", "en", "美国 AT&T"));
        add(new P("US-VZW",  "311", "480", "Verizon",    "America/New_York", "en", "美国 Verizon"));
        add(new P("GB", "234", "15",  "Vodafone",   "Europe/London",    "en", "英国"));
        add(new P("JP", "440", "10",  "NTT DOCOMO", "Asia/Tokyo",       "ja", "日本"));
        add(new P("KR", "450", "05",  "SK Telecom", "Asia/Seoul",       "ko", "韩国"));
        add(new P("SG", "525", "01",  "Singtel",    "Asia/Singapore",   "en", "新加坡"));
        add(new P("DE", "262", "01",  "Telekom",    "Europe/Berlin",    "de", "德国"));
        add(new P("FR", "208", "01",  "Orange",     "Europe/Paris",     "fr", "法国"));
        add(new P("CA", "302", "720", "Rogers",     "America/Toronto",  "en", "加拿大"));
        add(new P("AU", "505", "01",  "Telstra",    "Australia/Sydney", "en", "澳大利亚"));
        add(new P("HK", "454", "00",  "CSL",        "Asia/Hong_Kong",   "zh", "中国香港"));
        add(new P("TW", "466", "92",  "Chunghwa",   "Asia/Taipei",      "zh", "中国台湾"));
        add(new P("MY", "502", "12",  "Maxis",      "Asia/Kuala_Lumpur","ms", "马来西亚"));
        add(new P("TH", "520", "01",  "AIS",        "Asia/Bangkok",     "th", "泰国"));
        add(new P("ID", "510", "10",  "Telkomsel",  "Asia/Jakarta",     "id", "印尼"));
        add(new P("VN", "452", "04",  "Viettel",    "Asia/Ho_Chi_Minh", "vi", "越南"));
        add(new P("PH", "515", "02",  "Globe",      "Asia/Manila",      "en", "菲律宾"));
        add(new P("IN", "404", "10",  "Airtel",     "Asia/Kolkata",     "en", "印度"));
        add(new P("BR", "724", "06",  "Vivo",       "America/Sao_Paulo","pt", "巴西"));
        add(new P("MX", "334", "020", "Telcel",     "America/Mexico_City","es","墨西哥"));
        add(new P("RU", "250", "01",  "MTS",        "Europe/Moscow",    "ru", "俄罗斯"));
        add(new P("TR", "286", "01",  "Turkcell",   "Europe/Istanbul",  "tr", "土耳其"));
        add(new P("AE", "424", "02",  "Etisalat",   "Asia/Dubai",       "ar", "阿联酋"));
    }

    private static void add(P p) { ALL.put(p.code, p); }

    public static P get(String code) {
        if (code == null) return null;
        P p = ALL.get(code);
        if (p != null) return p;
        // 允许只给国家码（US）命中第一个
        for (P x : ALL.values()) if (x.code.equals(code)) return x;
        return null;
    }

    public static P def() { return ALL.get("US"); }

    public static Map<String, P> all() { return ALL; }

    /** 下拉框用的标签数组。 */
    public static String[] labels() {
        String[] out = new String[ALL.size()];
        int i = 0;
        for (P p : ALL.values()) out[i++] = p.label;
        return out;
    }

    public static String[] codes() {
        return ALL.keySet().toArray(new String[0]);
    }
}
