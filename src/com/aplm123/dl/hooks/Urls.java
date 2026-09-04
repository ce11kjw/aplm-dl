package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

/**
 * 从抖音 UrlModel 取地址。
 *
 * 类名 com.ss.android.ugc.aweme.base.model.UrlModel 由 Dyyds dex 确认，
 * 字段名 url_list 亦在 dex 字符串表中出现，故 snake_case 为主、camelCase 兜底。
 */
public final class Urls {
    private Urls() {}

    public static String from(Object urlModel) {
        if (urlModel == null) return null;
        if (urlModel instanceof String) {
            String s = (String) urlModel;
            return s.startsWith("http") ? UrlUtil.dewatermark(s) : null;
        }
        String u = Refl.firstString(Refl.field(urlModel, "url_list", "urlList"));
        return u != null ? UrlUtil.dewatermark(u) : null;
    }
}
