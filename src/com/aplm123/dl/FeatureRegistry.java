package com.aplm123.dl;

import com.aplm123.dl.hooks.Hosts;
import java.util.Arrays;
import java.util.List;

/**
 * 功能卡片注册表 + 适配状态口径。
 *
 * 状态不是实时探测，而是代码里已验证到哪一步的记录：
 *   OK      —— 真机验证过，数据源与 UI 挂载点都通了
 *   PARTIAL —— 数据源已确认，UI 挂载点未验证（或反之）
 *   UNKNOWN —— 代码路径存在但没在该宿主上跑过
 *   NONE    —— 该宿主上没做
 * 这样比假装"实时检测"更诚实，也避免误报可用。
 */
public final class FeatureRegistry {
    public static final String OK = "✓";
    public static final String PARTIAL = "⚠";
    public static final String UNKNOWN = "?";
    public static final String NONE = "×";

    public static final class Feature {
        public final String id;
        public final String name;
        public final String group;
        public final String summary;
        /** 抖音系状态。 */
        final String douyin;
        /** TikTok 系状态。 */
        final String tiktok;

        Feature(String id, String name, String group, String summary,
                String douyin, String tiktok) {
            this.id = id; this.name = name; this.group = group;
            this.summary = summary; this.douyin = douyin; this.tiktok = tiktok;
        }
    }

    // 抖音状态依据：40.2.0 真机 models.jsonl / events.jsonl / ui.jsonl
    // TikTok 状态依据：模型类名与抖音同源（Dyyds dex 证实 aweme 代码库共用），
    //                 但未在 TikTok 真机上验证过，故一律不高于 PARTIAL。
    public static final List<Feature> ALL = Arrays.asList(
        new Feature("video_download", "视频下载", "视频",
                "解析 playAddr 取无水印地址",
                OK + " 已验证", PARTIAL + " 模型同源，未真机验证"),
        new Feature("video_info", "作品信息", "视频",
                "aid / 作者 / 音乐 / 类型 / 描述",
                OK + " 已验证", PARTIAL + " 模型同源，未真机验证"),
        new Feature("music_download", "下载音乐", "视频",
                "Aweme.music → Music → UrlModel",
                PARTIAL + " 类名已确认，未真机跑通", UNKNOWN + " 未验证"),
        new Feature("photo_download", "图集下载", "图片",
                "Aweme.images → ImageUrlStruct",
                OK + " 已验证", PARTIAL + " 模型同源，未真机验证"),
        new Feature("live_photo", "实况合成", "图片",
                "图片 + 动态部分合成 Motion Photo",
                OK + " 已验证", PARTIAL + " 模型同源，未真机验证"),
        new Feature("video_pick", "视频插眼", "插眼",
                "aid 存入本地 SQLite",
                OK + " 已验证", OK + " 与宿主无关"),
        new Feature("pick_list", "插眼列表", "插眼",
                "查看已收集的视频与作者",
                OK + " 已验证", OK + " 与宿主无关"),
        new Feature("author_pick", "作者插眼", "作者",
                "Aweme.author → User.uid",
                PARTIAL + " 类名已确认，未真机跑通", UNKNOWN + " 未验证"),
        new Feature("cover_download", "主页背景图", "作者",
                "User.coverUrl，UI 锚点 BannerViewPager",
                PARTIAL + " 锚点已采到，取址未验证", UNKNOWN + " 未验证"),
        new Feature("comment_image", "评论图片", "评论",
                "Comment → CommentImageStruct",
                PARTIAL + " 类名已确认，UI 未接", NONE + " 未做"),
        new Feature("batch_download", "批量下载", "作者",
                "主页作品格子多选",
                NONE + " 未做", NONE + " 未做"),
        new Feature("author_note", "设置备注", "作者",
                "备注写入 WardDatabase，列表优先显示",
                OK + " 已验证", OK + " 与宿主无关"),
        new Feature("host_ingest", "宿主接入", "系统",
                "模块是否注入该宿主进程",
                OK + " 已验证", UNKNOWN + " 待验证")
    );

    private FeatureRegistry() {}

    public static Feature byId(String id) {
        if (id == null) return null;
        for (Feature f : ALL) if (f.id.equals(id)) return f;
        return null;
    }

    /** 某功能在某宿主上的状态。未安装时直接说未安装，避免误导。 */
    public static String stateOf(Feature f, Hosts.Profile p, boolean installed) {
        if (f == null || p == null) return UNKNOWN;
        if (!installed) return NONE + " 宿主未安装";
        return p.isTikTok() ? f.tiktok : f.douyin;
    }
}
