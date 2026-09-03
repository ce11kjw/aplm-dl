package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 从抖音的 Aweme 对象里读出媒体地址。
 *
 * 字段名以真机 dump 为准（抖音港澳版 39.x，见 docs/aweme-fields.md）：
 * 类名和字段名都没被混淆，但命名跟常见猜法不一样 ——
 * id 叫 aid 而非 awemeId，播放地址带下划线前缀（_playAddr），
 * h264 那路的词序是 _h264PlayAddr 而非 playAddrH264。
 *
 * 仍保留候选名列表：抖音各版本/各分支（国内/极速/港澳/火山）字段名不完全一致。
 *
 * 参考 dou-plus (MIT, github.com/ldykxmm/dou-plus) 的实况判定思路。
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
        // dump 实测：aid（不是 awemeId）
        String id = Refl.string(aweme, "aid", "awemeId", "aweme_id", "itemId", "item_id");
        return id != null ? id : String.valueOf(System.currentTimeMillis());
    }

    /**
     * 作品的 videoId —— 播放器用它标识正在播的视频，是关联缓存的键。
     * dump 实测两处都有同一个值：
     *   video._playAddr.uri          = v0200fg10000dabt187og65kq1oskqt0
     *   video._dashVideoInfo.videoId = v0200fg10000dabt187og65kq1oskqt0
     */
    public static String videoId(Object aweme) {
        Object video = Refl.field(aweme, "video");
        if (video == null) return null;

        for (String[] names : new String[][]{
                {"_playAddr", "playAddr", "play_addr"},
                {"_playAddrH265"},
                {"_h264PlayAddr"}}) {
            String uri = Refl.string(Refl.field(video, names), "uri");
            if (uri != null) return uri;
        }
        Object dash = Refl.field(video, "_dashVideoInfo", "dashVideoInfo");
        return Refl.string(dash, "videoId", "video_id");
    }

    /** 作品描述。用在 toast 里，让用户一眼确认存的是不是想要的那条。 */
    public static String desc(Object aweme) {
        return Refl.string(aweme, "desc", "description", "content");
    }

    /**
     * 视频作品的播放地址。三路编码里按偏好挑，逐个回落。
     * bytevc1 是 h265，同画质体积更小；h264 兼容性最好。
     */
    public static String videoUrl(Object aweme, boolean preferSmall) {
        Object video = Refl.field(aweme, "video");
        if (video == null) return null;

        // dump 实测的真实字段（前缀下划线，h264 那路词序也不同）：
        //   _playAddr      VideoUrlModel  urlKey=..._bytevc1_1080p_...  高画质
        //   _playAddrH265  同上
        //   _h264PlayAddr  UrlModel                                     兼容性最好
        //   playAddrLowbr  urlKey=..._h264_540p_...                     省流
        //   downloadAddr   UrlModel                                     兜底
        String[][] order = preferSmall
            ? new String[][]{
                {"playAddrLowbr", "playAddrLowBr"},
                {"_h264PlayAddr", "playAddrH264", "play_addr_h264"},
                {"_playAddr", "playAddr", "play_addr"}}
            : new String[][]{
                {"_playAddr", "playAddr", "play_addr"},
                {"_playAddrH265", "playAddrBytevc1", "play_addr_bytevc1"},
                {"_h264PlayAddr", "playAddrH264", "play_addr_h264"},
                {"playAddrLowbr", "playAddrLowBr"}};

        for (String[] names : order) {
            String u = urlFrom(Refl.field(video, names));
            if (u != null) return u;
        }
        // 播放地址都拿不到时用下载地址（可能带水印，但有总比没有好）
        return urlFrom(Refl.field(video, "downloadAddr", "download_addr"));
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
        // 图集项里的动态部分，结构同视频作品（字段名见 videoUrl 注释）
        Object v = Refl.field(img, "video", "livePhoto", "live_photo");
        if (v != null) {
            for (String[] names : new String[][]{
                    {"_playAddr", "playAddr", "play_addr"},
                    {"_h264PlayAddr", "playAddrH264", "play_addr_h264"},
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
