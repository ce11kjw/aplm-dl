package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;

import java.util.ArrayList;
import java.util.List;

/**
 * 从 Aweme 对象读媒体地址。抖音与 TikTok 共用（同属字节 aweme 代码库）。
 *
 * 字段名以真机 dump 为准，两条实测结论与常见猜法不同：
 *   - 作品 id 叫 aid，不是 awemeId
 *   - 播放地址带下划线前缀 _playAddr；h264 那路词序是 _h264PlayAddr
 * 真机 models.jsonl（抖音 40.2.0）已确认 aid / author / images / music 存在。
 *
 * 保留候选名列表：各版本/各分支字段名不完全一致。
 *
 * TikTok 差异：downloadAddr 带水印而 playAddr 不带，所以取址链尾部
 * 是否回落到 downloadAddr 由 Hosts.current().avoidDownloadAddr 控制。
 *
 * 实况判定思路参考 dou-plus (MIT, github.com/ldykxmm/dou-plus)。
 */
public final class AwemeModel {
    private AwemeModel() {}

    /** 一个待保存的媒体项。video 非空表示这是实况。 */
    public static final class Item {
        public final String image;   // 图集/实况的静态图
        public final String video;   // 实况的动态部分

        Item(String image, String video) {
            this.image = image;
            this.video = video;
        }

        public boolean isLive() { return image != null && video != null; }
    }

    public static String awemeId(Object aweme) {
        String id = Refl.string(aweme, "aid", "awemeId", "aweme_id", "itemId", "item_id");
        return id != null ? id : String.valueOf(System.currentTimeMillis());
    }

    /**
     * 作品的 videoId —— 播放器用它标识正在播的视频，是关联缓存的键。
     * dump 实测两处同值：
     *   video._playAddr.uri
     *   video._dashVideoInfo.videoId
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

    /** 作品描述。用在 toast 和信息面板里。 */
    public static String desc(Object aweme) {
        return Refl.string(aweme, "desc", "description", "content");
    }

    /**
     * 视频播放地址。三路编码按偏好挑，逐个回落。
     * bytevc1 是 h265，同画质体积更小；h264 兼容性最好。
     */
    public static String videoUrl(Object aweme, boolean preferSmall) {
        Object video = Refl.field(aweme, "video");
        if (video == null) return null;

        // dump 实测字段（前缀下划线，h264 那路词序也不同）：
        //   _playAddr      VideoUrlModel  urlKey=..._bytevc1_1080p_...  高画质
        //   _playAddrH265  同上
        //   _h264PlayAddr  UrlModel                                     兼容性最好
        //   playAddrLowbr  urlKey=..._h264_540p_...                     省流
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
            String u = Urls.from(Refl.field(video, names));
            if (u != null) return u;
        }

        // downloadAddr 在 TikTok 上是带水印的那一路，抖音上只是兜底。
        if (Hosts.current().avoidDownloadAddr) return null;
        return Urls.from(Refl.field(video, "downloadAddr", "download_addr"));
    }

    /** 图集/实况列表。带 video 字段的项是实况。 */
    public static List<Item> images(Object aweme) {
        List<Item> out = new ArrayList<>();
        List<?> imgs = Refl.list(aweme, "images", "imageList", "image_list");
        if (imgs == null) return out;

        for (Object img : imgs) {
            if (img == null) continue;
            String pic = Urls.from(img);
            if (pic == null) continue;
            out.add(new Item(pic, liveVideoOf(img)));
        }
        return out;
    }

    /** 实况的动态部分。挂在图片项的 video 字段下，结构同视频作品。 */
    private static String liveVideoOf(Object img) {
        Object v = Refl.field(img, "video", "livePhoto", "live_photo");
        if (v != null) {
            for (String[] names : new String[][]{
                    {"_playAddr", "playAddr", "play_addr"},
                    {"_h264PlayAddr", "playAddrH264", "play_addr_h264"},
                    {"downloadAddr", "download_addr"}}) {
                String u = Urls.from(Refl.field(v, names));
                if (u != null) return u;
            }
            String direct = Urls.from(v);
            if (direct != null) return direct;
        }
        // 兜底：部分版本直接把地址放在图片项上
        return Urls.from(Refl.string(img, "livePhotoVideo", "live_photo_video", "liveUrl", "live_url"));
    }
}
