package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import java.util.List;

/**
 * 作者。类 com.ss.android.ugc.aweme.profile.model.User，挂在 Aweme.author 上。
 *
 * 定义所在 dex 由特征串 avatar_larger + sec_uid 定位（抖音 40.2.0：
 * classes14/18/28/34/40/42/46 均含，多 dex 分包所致）。
 *
 * 命名规律同 Music：字段 camelCase，@SerializedName snake_case，
 * 反射按字段名，故 camelCase 在前。
 */
public final class UserModel {
    private UserModel() {}

    public static Object of(Object aweme) { return Refl.field(aweme, "author"); }

    public static String nickname(Object user) {
        return Refl.string(user, "nickname", "uniqueId", "unique_id");
    }

    public static String uid(Object user) {
        return Refl.string(user, "uid", "secUid", "sec_uid");
    }

    /**
     * 主页背景图。coverUrl 是 List<UrlModel>（可设多张轮播），取第一张可用的。
     * 真机 UI 锚点为 discover.widget.BannerViewPager（desc=背景图片）。
     */
    public static String coverUrl(Object user) {
        Object v = Refl.field(user, "coverUrl", "cover_url", "coverUrls");
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                String u = Urls.from(o);
                if (u != null) return u;
            }
            return null;
        }
        return Urls.from(v);
    }

    /** 头像，插眼列表做缩略图用。 */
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
