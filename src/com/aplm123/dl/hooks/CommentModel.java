package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import java.util.ArrayList;
import java.util.List;

/**
 * 评论区图片。
 *
 * 两个类名均由 Dyyds dex 静态分析确认：
 *   com.ss.android.ugc.aweme.comment.model.Comment
 *   com.ss.android.ugc.aweme.comment.model.CommentImageStruct
 * 图片地址走 UrlModel；CommentImageStruct 通常有原图和缩略图两档。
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

    /** 从 CommentImageStruct 取一张：先原图，再缩略图。 */
    private static String pick(Object struct) {
        if (struct == null) return null;
        for (String[] n : new String[][]{
                {"originUrl", "origin_url"},
                {"originUrlList", "origin_url_list"},
                {"downloadUrl", "download_url"},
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
