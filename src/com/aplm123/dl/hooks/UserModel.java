package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;

/**
 * 抖音作者。类名 com.ss.android.ugc.aweme.profile.model.User（Dyyds dex 确认）。
 * 挂在 Aweme.author 上；主页背景图也在 User 里。
 */
public final class UserModel {
    private UserModel() {}

    public static Object of(Object aweme) { return Refl.field(aweme, "author"); }

    public static String nickname(Object user) {
        return Refl.string(user, "nickname", "nickName", "uniqueId");
    }

    public static String uid(Object user) {
        return Refl.string(user, "uid", "secUid", "sec_uid");
    }

    /** 作者主页背景图。抖音把它放在 coverUrl 列表里，取第一张。 */
    public static String coverUrl(Object user) {
        Object list = Refl.field(user, "coverUrl", "cover_url", "coverUrls");
        if (list instanceof java.util.List) {
            for (Object o : (java.util.List<?>) list) {
                String u = Urls.from(o);
                if (u != null) return u;
            }
        }
        return Urls.from(list);
    }

    /** 作者头像，批量下载/插眼列表里做缩略图用。 */
    public static String avatarUrl(Object user) {
        for (String[] n : new String[][]{
                {"avatarLarger", "avatar_larger"},
                {"avatarMedium", "avatar_medium"},
                {"avatarThumb", "avatar_thumb"}}) {
            String u = Urls.from(Refl.field(user, n));
            if (u != null) return u;
        }
        return null;
    }
}
