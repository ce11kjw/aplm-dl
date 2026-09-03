package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 从抖音的 Aweme 对象里读出媒体地址。
 *
 * 数据模型类名不混淆（Gson 需要 keep），但字段名有 camelCase / snake_case
 * 两种写法，所以每个字段都给候选名。
 *
 * 参考 dou-plus (MIT, github.com/ldykxmm/dou-plus) 的字段命名与实况判定思路。
 */
public final class AwemeModel {
    private AwemeModel() {}

    /** 一个待保存的媒体项。video 非空表示这是实况。 */
    public static final class Item {
        public final String image;   // 实况/图集的图片地址
        public final String video;   // 视频地址；实况时是动态部分

        Item(String image, String video) {
            this.image = image;
            this.video = video;
        }

        public boolean isLive() { return image != null && video != null; }
    }

    public static String awemeId(Object aweme) {
        String id = Refl.string(aweme, "awemeId", "aweme_id", "itemId", "item_id");
        return id != null ? id : String.valueOf(System.currentTimeMillis());
    }

    /**
     * 视频作品的播放地址。三路编码里按偏好挑，逐个回落。
     * bytevc1 是 h265，同画质体积更小；h264 兼容性最好。
     */
    public static String videoUrl(Object aweme, boolean preferSmall) {
        Object video = Refl.field(aweme, "video");
        if (video == null) return null;

        String[][] order = preferSmall
            ? new String[][]{
                {"playAddrBytevc1", "play_addr_bytevc1"},
                {"playAddr", "play_addr"},
                {"playAddrH264", "play_addr_h264"}}
            : new String[][]{
                {"playAddrH264", "play_addr_h264"},
                {"playAddr", "play_addr"},
                {"playAddrBytevc1", "play_addr_bytevc1"}};

        for (String[] names : order) {
            String u = urlFrom(Refl.field(video, names));
            if (u != null) return u;
        }
        return null;
    }

    /**
     * 图集/实况列表。带 video 字段的项是实况。
     * dou-plus 的做法是按字段名关键字猜（含 "video"/"live" 即视频），
     * 这里改为先走已知字段名，猜测只作兜底，减少误判。
     */
    public static List<Item> images(Object aweme) {
        List<Item> out = new ArrayList<>();
        List<?> imgs = Refl.list(aweme, "images", "imageList", "image_list");
        if (imgs == null) return out;

        for (Object img : imgs) {
            if (img == null) continue;
            String pic = urlFrom(img);
            if (pic == null) continue;
            out.add(new Item(pic, liveVideoOf(img)));
        }
        return out;
    }

    /** 实况的动态部分。抖音把它挂在图片项的 video 字段下，结构同视频作品。 */
    private static String liveVideoOf(Object img) {
        // 已知结构：img.video.playAddr / img.video.download_addr
        Object v = Refl.field(img, "video", "livePhoto", "live_photo");
        if (v != null) {
            for (String[] names : new String[][]{
                    {"playAddr", "play_addr"},
                    {"playAddrH264", "play_addr_h264"},
                    {"downloadAddr", "download_addr"}}) {
                String u = urlFrom(Refl.field(v, names));
                if (u != null) return u;
            }
            String direct = urlFrom(v);
            if (direct != null) return direct;
        }
        // 兜底：部分版本直接把地址放在图片项上
        String flat = Refl.string(img, "livePhotoVideo", "live_photo_video", "liveUrl", "live_url");
        return flat != null ? UrlUtil.dewatermark(flat) : null;
    }

    /**
     * 从 UrlModel 取地址。抖音的 UrlModel 结构是 { urlList: [...], uri: "..." }，
     * 有时字段本身就是 String。
     */
    private static String urlFrom(Object urlModel) {
        if (urlModel == null) return null;
        if (urlModel instanceof String) {
            String s = (String) urlModel;
            return s.startsWith("http") ? UrlUtil.dewatermark(s) : null;
        }
        String u = Refl.firstString(Refl.field(urlModel, "urlList", "url_list"));
        return u != null ? UrlUtil.dewatermark(u) : null;
    }
}
