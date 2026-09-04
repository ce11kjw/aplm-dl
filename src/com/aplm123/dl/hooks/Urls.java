package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

/**
 * 从 UrlModel 取地址。
 *
 * 类名 com.ss.android.ugc.aweme.base.model.UrlModel 由 Dyyds dex 静态分析确认；
 * 字段 url_list 也在其字符串表中出现，故 snake_case 为主、camelCase 兜底。
 * TikTok 复用同一模型（同属 aweme 代码库）。
 *
 * 去水印是否生效由 Hosts.current().rewritePlaywm 决定：
 * 抖音需要改写路径，TikTok 的 playAddr 本身干净，改写是空操作。
 */
public final class Urls {
    private Urls() {}

    public static String from(Object urlModel) {
        String raw = raw(urlModel);
        if (raw == null) return null;
        return Hosts.current().rewritePlaywm ? UrlUtil.dewatermark(raw) : raw;
    }

    /** 不做任何改写的原始地址。给需要原样比较的场合用。 */
    public static String raw(Object urlModel) {
        if (urlModel == null) return null;
        if (urlModel instanceof String) {
            String s = (String) urlModel;
            return s.startsWith("http") ? s : null;
        }
        return Refl.firstString(Refl.field(urlModel, "url_list", "urlList"));
    }
}
