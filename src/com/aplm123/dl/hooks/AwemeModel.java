package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;
import com.aplm123.dl.util.UrlUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从 Aweme 对象读媒体地址（字节 aweme 代码库，TikTok 用）。
 *
 * 取址不靠字段名。真机 dump 证实 Video 的字段被 R8 混淆：
 *   video.a / video.b / video.d : VideoUrlModel  uri='v0d00fg...'
 *   video.O                     : UrlModel  urlKey='..._h264_540p_...'
 *   video.A / video.n / video.v : UrlModel  urlList.size=3
 * _playAddr / playAddr / _h264PlayAddr / playAddrLowbr 这些名字根本不存在，
 * 旧版按名字取址 100% 落空 —— 这就是「没找到视频地址」的根因。
 * 改由 UrlFinder 按类型（*UrlModel）+ URL 内容特征 + urlKey 画质打分选取。
 *
 * 仍按名字读的只有未混淆的标量：aid / desc —— dump 已确认它们存在，
 * 因为 Gson 反序列化需要 keep 这些名字。
 *
 * downloadAddr 带水印而 playAddr 不带，由
 * Hosts.current().avoidDownloadAddr 控制是否回落，见 UrlFinder 的打分。
 *

 */
public final class AwemeModel {
    private AwemeModel() {}

    /** 一个待保存的媒体项。video 非空表示这是实况。 */
    public static final class Item {
        public final String image;   // 图集/实况的静态图
        public final String video;   // 实况的动态部分
        /**
         * ★ v6.3（C1）：该项在原始图集里的序号（1 基）。
         * 多选下载时用它命名，保证只勾第 3、7 张时仍是
         * _3 / _7，而不是被重编成 _1 / _2。
         * 0 表示未知（旧调用方按遍历序号兜底）。
         */
        public final int index;

        Item(String image, String video) {
            this(image, video, 0);
        }

        Item(String image, String video, int index) {
            this.image = image;
            this.video = video;
            this.index = index;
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
    /** 视频地址实际取自哪个字段，写进诊断。 */
    public static volatile String videoFrom = "-";

    public static String videoUrl(Object aweme, boolean preferSmall) {
        Object video = Refl.field(aweme, "video");
        if (video == null) return null;

        // v1.54：真机字段转储（diag-…095846）显示 Video 上有一个专门字段
        //   ★video.downloadNoWatermarkAddr   UrlModel   ← 字面意思"无水印下载地址"
        // 而我们一直用的 playAddr 系**其实带水印** —— 覆写成功后用户仍看到水印，
        // 把"playAddr 无水印"这条从参考实现继承来的假设证伪了。
        // 先取这个字段；取不到再退回原来的全字段打分路径。
        Object nw = Refl.field(video, "downloadNoWatermarkAddr", "download_no_watermark_addr");
        if (nw != null) {
            String u = UrlFinder.video(nw, preferSmall);
            if (u != null) {
                videoFrom = "downloadNoWatermarkAddr";
                return u;
            }
        }

        String url = UrlFinder.video(video, preferSmall);
        if (url == null) {
            // Video 上找不到时整个 Aweme 扫一遍：部分分支把地址挂在别处
            url = UrlFinder.video(aweme, preferSmall);
        }
        if (url == null) { videoFrom = "-"; return null; }
        videoFrom = nw == null ? "打分路径（无该字段）" : "打分路径（该字段解不出地址）";
        return url;
    }

    /**
     * 视频候选地址，按"最可能无水印"排序。
     *
     * v1.56：`downloadNoWatermarkAddr` 这个字段名是愿望不是事实 —— 真机换成它之后
     * 用户仍看到水印。所以把 Video 上所有能解出地址的字段都列出来，
     * 由调用方逐个试并用大小判别是不是同一条流。
     */
    public static List<String> videoCandidates(Object aweme) {
        List<String> out = new java.util.ArrayList<>();
        Object video = Refl.field(aweme, "video");
        if (video == null) return out;
        addUrl(out, video, "downloadNoWatermarkAddr", "download_no_watermark_addr");
        // 多码率列表：每条自己的 play_addr 常常才是干净流
        try {
            List<?> brs = Refl.list(video, "bitRate", "bit_rate");
            if (brs != null) {
                for (Object b : brs) {
                    if (b == null) continue;
                    String u = UrlFinder.video(b, false);
                    if (u != null && !out.contains(u)) out.add(u);
                }
            }
        } catch (Throwable ignored) { }
        addUrl(out, video, "playAddrBytevc1", "bytevc1PlayAddr");
        addUrl(out, video, "h264PlayAddr");
        addUrl(out, video, "playAddr", "_playAddr", "play_addr");
        addUrl(out, video, "downloadAddr", "download_addr");   // 已知带水印，留作大小基准
        if (out.isEmpty()) {
            String u = UrlFinder.video(video, false);
            if (u != null) out.add(u);
        }
        return out;
    }

    private static void addUrl(List<String> out, Object owner, String... names) {
        try {
            Object f = Refl.field(owner, names);
            if (f == null) return;
            String u = UrlFinder.video(f, false);
            if (u != null && !out.contains(u)) out.add(u);
        } catch (Throwable ignored) { }
    }

    /**
     * images() 实际取自哪条路径，写进诊断。
     *
     * ★ v1.59e 修：原来是**单一静态**，每调一次 images() 就被覆盖一次。
     * 而 images() 在视频上也会被调（预加载、绑定视图都会问"有没有图集"），
     * 于是诊断里常常看到「全部候选路径落空」—— 那是**最后一次调用的结果**
     * （往往是一条视频），而不是"当前作品"的结果。
     * 真机上就出现过这种自相矛盾的一对：
     *     图集取自  全部候选路径落空
     *     图集项数  14
     *
     * 现在改成 key = awemeId 的映射，并记录成功路径的次数，
     * 诊断里按"当前作品"的 awemeId 去取，不再串台。
     */
    /**
     * 最近一次**成功**解出图集的路径。仅用于兼容老诊断字段。
     *
     * ★ v1.59e：它曾经是唯一的来源标记，但因为是全局静态、每调一次 images()
     * 就被覆盖（视频作品也调，会把结果写成"落空"），造成过
     * `图集取自 全部候选路径落空` 与 `图集项数 14` 并存的自相矛盾。
     * 现在按 awemeId 记在 IMAGES_FROM 里，本字段只作兜底显示。
     */
    public static volatile String imagesFrom = "-";

    private static final Map<String, String> IMAGES_FROM =
            Collections.synchronizedMap(new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) {
                    return size() > 64;
                }
            });

    /** 每种候选路径的成功/尝试计数，用来看哪条路真有数据。诊断用。 */
    private static final Map<String, int[]> PATH_HITS =
            Collections.synchronizedMap(new LinkedHashMap<String, int[]>());

    private static void notePath(String label, boolean ok, int raw, int resolved) {
        synchronized (PATH_HITS) {
            int[] c = PATH_HITS.get(label);
            if (c == null) { c = new int[3]; PATH_HITS.put(label, c); }
            c[0]++;                       // 尝试次数
            if (ok) { c[1]++; c[2] = resolved; }  // 命中次数 + 最近解出数
        }
    }

    /** 某个作品的图集取自哪条路径。找不到记录返回"-"。 */
    public static String imagesFromFor(Object aweme) {
        String id = null;
        try { id = awemeId(aweme); } catch (Throwable ignored) { }
        if (id == null) return "-";
        String v = IMAGES_FROM.get(id);
        return v == null ? "-" : v;
    }

    /** 各候选路径的命中统计，诊断用。 */
    public static String pathStats() {
        StringBuilder b = new StringBuilder();
        synchronized (PATH_HITS) {
            if (PATH_HITS.isEmpty()) return "（无调用）";
            for (Map.Entry<String, int[]> e : PATH_HITS.entrySet()) {
                int[] c = e.getValue();
                b.append(e.getKey()).append(": 尝试 ").append(c[0])
                 .append(" / 命中 ").append(c[1]);
                if (c[1] > 0) b.append("（最近解出 ").append(c[2]).append(" 项）");
                b.append('\n');
            }
        }
        return b.toString().trim();
    }

    /** ★ v1.59 探针：aweme 上所有"疑似图集"字段的转储，给诊断用。只算一次。 */
    private static volatile String imageProbe = null;

    /**
     * ★ v1.59 诊断探针：把 aweme 上**所有**与图集有关的字段名 dump 出来。
     *
     * 为什么需要：images() 的 4 条候选路径（顶层 images / photoModeImageInfo.imageList /
     * photoModeImageInfo.photoModeImageList / imagePostStruct.images）在真机上
     * **全部落空**（诊断："图集取自 全部候选路径落空"）。这说明真实字段名不在候选里 ——
     * 继续加候选就是猜。先把真实结构 dump 出来，照名字改，不猜。
     *
     * 判据：字段名含 image/pic/photo/album/cover 任一，或类型是 List/数组。
     * 命中就记录 名字 + 类型 + 取值摘要。
     */
    public static String probeImageFields(Object aweme) {
        // ★ v1.59d：只缓存**有内容**的结果。若上次什么都没找到（说明当时那条不是图集），
        // 这次换了作品要重新探 —— 否则永远停在"没有任何名字像图集的字段"上。
        if (imageProbe != null && !imageProbe.startsWith("（")) return imageProbe;
        if (aweme == null) return "（无作品对象）";

        StringBuilder b = new StringBuilder();
        try {
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            for (Class<?> c = aweme.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                java.lang.reflect.Field[] fs;
                try {
                    fs = c.getDeclaredFields();
                } catch (Throwable t) {
                    continue;
                }
                for (java.lang.reflect.Field f : fs) {
                    if (f.isSynthetic()) continue;
                    String nm = f.getName();
                    String low = nm.toLowerCase(java.util.Locale.US);
                    if (!(low.contains("image") || low.contains("pic") || low.contains("photo")
                          || low.contains("album") || low.contains("awemetype")
                          || low.contains("cover"))) continue;
                    if (!seen.add(nm)) continue;
                    Object v;
                    try {
                        f.setAccessible(true);
                        v = f.get(aweme);
                    } catch (Throwable t) {
                        v = "<取值失败>";
                    }
                    b.append(nm).append(" : ")
                     .append(f.getType().getSimpleName()).append(" = ")
                     .append(briefOf(v)).append('\n');

                    // List 字段再往里钻一层，显示元素类型
                    if (v instanceof java.util.List) {
                        java.util.List<?> l = (java.util.List<?>) v;
                        b.append("    └ 元素 ").append(l.size()).append(" 个");
                        if (!l.isEmpty() && l.get(0) != null) {
                            Object e = l.get(0);
                            b.append("，类型 ").append(e.getClass().getSimpleName());
                            b.append("，字段: ").append(fieldNames(e));
                        }
                        b.append('\n');
                    } else if (isHost(v)) {
                        b.append("    └ 字段: ").append(fieldNames(v)).append('\n');
                    }
                }
            }
            if (b.length() == 0) b.append("（没有任何名字像图集的字段）");
            b.append("\nawemeType = ").append(String.valueOf(Refl.field(aweme, "awemeType")));
        } catch (Throwable t) {
            imageProbe = "探针异常: " + t;
            return imageProbe;
        }
        imageProbe = b.toString();
        return imageProbe;
    }

    /** 宿主对象的字段名清单（截断）。 */
    private static String fieldNames(Object o) {
        if (o == null) return "-";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (f.isSynthetic()) continue;
                    if (b.length() > 0) b.append(", ");
                    b.append(f.getName());
                    if (++n > 30) return b.append(" …").toString();
                }
            } catch (Throwable ignored) { }
        }
        return b.length() == 0 ? "-" : b.toString();
    }

    private static boolean isHost(Object v) {
        if (v == null) return false;
        String n = v.getClass().getName();
        return n.startsWith("com.ss.") || n.startsWith("com.bytedance.");
    }

    /** 取值摘要：List 显示大小，String 截断，其余给类名。 */
    private static String briefOf(Object v) {
        if (v == null) return "null";
        if (v instanceof String) {
            String s = (String) v;
            return s.length() > 60 ? '"' + s.substring(0, 60) + "…\"" : '"' + s + '"';
        }
        if (v instanceof java.util.List) return "List[" + ((java.util.List<?>) v).size() + "]";
        if (v instanceof java.util.Map) return "Map[" + ((java.util.Map<?, ?>) v).size() + "]";
        if (v.getClass().isArray()) {
            try { return "Array[" + java.lang.reflect.Array.getLength(v) + "]"; }
            catch (Throwable ignored) { return "Array"; }
        }
        return v.getClass().getSimpleName();
    }


    /**
     * 图集/实况列表。带动态部分的项是实况。
     *
     * ❌ 旧版只在 aweme **顶层**找 images / imageList / image_list。
     * TikTok 46.6.3 真机日志证实顶层这三个名字**一个都不存在**（grep 全文为空），
     * 列表实际嵌在一层里：
     *   ★awemeType                              150   ← photo mode
     *   ★photoModeImageInfo.imageList           List[12] first=PhotoModeImageUrlModel
     *   ★photoModeImageInfo.photoModeImageList  List[12] first=PhotoModeImage
     * 于是 Refl.list 返回 null，images() 返回空表，"图集项数 0" —— 照片全下不了。
     *
     * 旧注释写"images 这个字段名实测未混淆（Gson keep）"：那是**旧宿主版本**的实测结论，
     * 被当成通用事实用到 TikTok 上了。与之前纠正过的 ClassFinder 注释同一类错误 ——
     * 把同源推断当成实测。
     *
     * 现在按候选路径依次试，顶层路径仍排在最前。
     * 每项的地址照旧交给 UrlFinder：项内 UrlModel 字段名会混淆，按名字取不可靠。
     */
    public static List<Item> images(Object aweme) {
        final String id = idOf(aweme);
        // ★ v1.59e：真实字段名来自探针 dump —— 顶层是 `imageInfos`（不是 images/imageList）。
        // 探针输出（真机）：
        //     imageInfos          : List = ...   ← ★ 图集真正的挂载点
        //     photoModeImageInfo  : PhotoModeImageInfo = ...
        // 旧候选名 `images` / `imageList` / `image_list` 在 TikTok 46.8.3 上都不存在，
        // 这正是"全部候选路径落空"的来源。把 imageInfos 放在最前。
        List<Item> out = tryList(Refl.list(aweme, "imageInfos", "image_infos",
                                           "images", "imageList", "image_list"),
                                 "顶层 imageInfos", id);
        if (!out.isEmpty()) return out;

        Object info = Refl.field(aweme, "photoModeImageInfo", "photo_mode_image_info");
        if (info != null) {
            // ★ v1.59e：imageInfos 同样要在 info 这层试
            out = tryList(Refl.list(info, "imageInfos", "image_infos",
                                    "imageList", "image_list"),
                          "photoModeImageInfo.imageInfos", id);
            if (!out.isEmpty()) return out;

            out = tryList(Refl.list(info, "photoModeImageList", "photo_mode_image_list"),
                          "photoModeImageInfo.photoModeImageList", id);
            if (!out.isEmpty()) return out;
        }

        // 兜底：imagePostStruct / imagePost（部分分支用这两个名字挂图集）
        Object post = Refl.field(aweme, "imagePostStruct", "image_post_struct", "imagePost");
        if (post != null) {
            out = tryList(Refl.list(post, "imageInfos", "image_infos",
                                    "images", "imageList", "image_list"),
                          "imagePostStruct.imageInfos", id);
            if (!out.isEmpty()) return out;
        }

        if (id != null) IMAGES_FROM.put(id, "全部候选路径落空");
        return new ArrayList<>();
    }

    /** awemeId，失败返回 null。 */
    private static String idOf(Object aweme) {
        try { return awemeId(aweme); } catch (Throwable ignored) { return null; }
    }

    /** 把一个候选列表解成 Item；解不出地址就返回空表，交由调用方试下一条路径。 */
    private static List<Item> tryList(List<?> imgs, String label, String awemeId) {
        List<Item> out = new ArrayList<>();
        if (imgs == null || imgs.isEmpty()) {
            notePath(label, false, imgs == null ? -1 : imgs.size(), 0);
            return out;
        }

        int seq = 0;
        for (Object img : imgs) {
            if (img == null) continue;
            seq++;
            String pic = UrlFinder.image(img);
            if (pic == null) continue;
            String live = UrlFinder.video(img, false);
            out.add(new Item(pic, live, seq));
        }
        notePath(label, !out.isEmpty(), imgs.size(), out.size());
        if (!out.isEmpty()) {
            String desc = label + "（" + imgs.size() + " 项，解出 " + out.size() + "）";
            imagesFrom = desc;                       // 兼容老字段：最近一次成功
            if (awemeId != null) IMAGES_FROM.put(awemeId, desc);   // ★ 按作品记，不串台
        }
        return out;
    }

}
