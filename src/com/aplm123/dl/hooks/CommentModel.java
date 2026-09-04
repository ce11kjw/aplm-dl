package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import java.util.ArrayList;
import java.util.List;

/**
 * 评论区图片。
 *
 * 两个类：
 *   com.ss.android.ugc.aweme.comment.model.Comment
 *   com.ss.android.ugc.aweme.comment.model.CommentImageStruct
 * 后者定义所在 dex 由特征串 crop_url + CommentImageStruct 定位
 * （抖音 40.2.0：classes33.dex）。
 *
 * CommentImageStruct 通常有原图和裁剪图两档，取原图优先。
 * 字段命名规律同其他模型：camelCase 在前。
 */
public final class CommentModel {
    private CommentModel() {}

    /** 一条评论里的全部图片直链（原图优先）。 */
    public static List<String> images(Object comment) {
        List<String> out = new ArrayList<>();
        if (comment == null) return out;

        Object list = Refl.field(comment, "imageList", "image_list", "commentImageList");
        if (list instanceof List) {
            for (Object item : (List<?>) list) {
                String u = pick(item);
                if (u != null) out.add(u);
            }
            return out;
        }
        String single = pick(Refl.field(comment, "image", "commentImage"));
        if (single != null) out.add(single);
        return out;
    }

    /** 从 CommentImageStruct 取一张：原图 → 裁剪图 → 缩略图。 */
    private static String pick(Object struct) {
        if (struct == null) return null;
        for (String[] n : new String[][]{
                {"originUrl", "origin_url"},
                {"cropUrl", "crop_url"},
                {"thumbUrl", "thumb_url"},
                {"urlList", "url_list"}}) {
            String u = Urls.from(Refl.field(struct, n));
            if (u != null) return u;
        }
        return Urls.from(struct);
    }

    public static String text(Object comment) {
        return Refl.string(comment, "text", "content");
    }
}
