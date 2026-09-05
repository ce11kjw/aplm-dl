package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 从 Aweme 对象读媒体地址。抖音与 TikTok 共用（同属字节 aweme 代码库）。
 *
 * 取址不靠字段名。抖音 40.2.0 真机 dump 证实 Video 的字段被 R8 混淆：
 *   video.a / video.b / video.d : VideoUrlModel  uri='v0d00fg...'
 *   video.O                     : UrlModel  urlKey='..._h264_540p_...'
 *   video.A / video.n / video.v : UrlModel  urlList.size=3
 * _playAddr / playAddr / _h264PlayAddr / playAddrLowbr 这些名字根本不存在，
 * 旧版按名字取址 100% 落空 —— 这就是「没找到视频地址」的根因。
 * 改由 UrlFinder 按类型（*UrlModel）+ URL 内容特征 + urlKey 画质打分选取。
 *
 * 仍按名字读的只有未混淆的标量：aid / desc / images —— dump 已确认它们存在，
 * 因为 Gson 反序列化需要 keep 这些名字。
 *
 * TikTok 差异：downloadAddr 带水印而 playAddr 不带，由
 * Hosts.current().avoidDownloadAddr 控制是否回落，见 UrlFinder 的打分。
 *
 * 实况判定思路参考 dou-plus (github.com/ldykxmm/dou-plus)。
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

        // dash 那路字段名实测未混淆（video._dashVideoInfo.videoId），先试它
        Object dash = Refl.field(video, "_dashVideoInfo", "dashVideoInfo");
        String id = Refl.string(dash, "videoId", "video_id");
        if (id != null) return id;

        // 其余走 UrlFinder：认 v0xxx 形态而非字段名
        return UrlFinder.videoId(video);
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

        String url = UrlFinder.video(video, preferSmall);
        if (url == null) {
            // Video 上找不到时整个 Aweme 扫一遍：部分分支把地址挂在别处
            url = UrlFinder.video(aweme, preferSmall);
        }
        if (url == null) return null;
        return Hosts.current().rewritePlaywm ? UrlUtil.dewatermark(url) : url;
    }

    /**
     * 图集/实况列表。带动态部分的项是实况。
     * images 这个字段名实测未混淆（Gson keep），但项内部的 UrlModel 字段名会混淆，
     * 所以列表本身按名字取，每项的地址交给 UrlFinder。
     */
    public static List<Item> images(Object aweme) {
        List<Item> out = new ArrayList<>();
        List<?> imgs = Refl.list(aweme, "images", "imageList", "image_list");
        if (imgs == null) return out;

        for (Object img : imgs) {
            if (img == null) continue;
            String pic = UrlFinder.image(img);
            if (pic == null) continue;
            String live = UrlFinder.video(img, false);
            if (Hosts.current().rewritePlaywm) {
                pic = UrlUtil.dewatermark(pic);
                if (live != null) live = UrlUtil.dewatermark(live);
            }
            out.add(new Item(pic, live));
        }
        return out;
    }

}
