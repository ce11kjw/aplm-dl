package com.aplm123.dl;

import android.content.Context;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 功能卡片注册表：每一张卡片对应一个功能模块，点击后查看该功能在所有宿主上的状态。 */
public final class FeatureRegistry {
    public static final class Feature {
        public final String id;        // 唯一 id，作为 JSON / 报告 key
        public final String name;      // 中文显示名
        public final String group;     // 分组
        public final String summary;   // 卡片副标题
        public final String[] probe;   // 探测点：用于报告里把对应日志归类
        Feature(String id,String name,String group,String summary,String[] probe){
            this.id=id;this.name=name;this.group=group;this.summary=summary;this.probe=probe;
        }
    }

    public static final List<Feature> ALL = Arrays.asList(
        new Feature("video_download",  "视频下载",  "视频", "解析当前作品的无水印地址", new String[]{"videoUrl","Aweme","playAddr"}),
        new Feature("video_info",      "视频信息",  "视频", "展示当前作品基本信息和下载入口", new String[]{"desc","duration","createTime"}),
        new Feature("music_download",  "下载音乐",  "视频", "提取并保存当前作品背景音乐", new String[]{"musicUrl","music","Music"}),
        new Feature("photo_download",  "图片下载",  "图片", "保存当前图片作品或图集所有图片", new String[]{"images","imageList","Image"}),
        new Feature("photo_info",      "图片信息",  "图片", "展示当前图片作品信息和批量选择页", new String[]{"imageInfo","sizeList"}),
        new Feature("live_photo",      "Live Photo","图片", "图集中实况项合成并保存为 Motion Photo", new String[]{"livePhoto","MotionPhoto"}),
        new Feature("video_pick",      "视频插眼",  "插眼", "记录当前视频 aid 到插眼列表", new String[]{"awemeId","aid"}),
        new Feature("pick_list",       "插眼列表",  "插眼", "查看已收集的视频和作者插眼记录", new String[]{"picks","PickDatabase"}),
        new Feature("profile_extra",   "作者主页",  "作者", "在作者主页三点菜单增加主页插眼/批量下载/备注", new String[]{"user","profile","batchDownload"}),
        new Feature("comment_image",   "评论图片",  "评论", "评论区图片长按增加保存/图片信息/插眼", new String[]{"commentImage"}),
        new Feature("cover_download",  "主页背景图","作者", "下载当前作者主页背景图", new String[]{"cover","bgImage"}),
        new Feature("host_ingest",     "宿主接入",  "系统", "抖音/TikTok/快手宿主接入状态", new String[]{"hostAttach","moduleLoaded"}),
        new Feature("module_status",   "模块状态",  "系统", "本模块自身在目标宿主中的运行状态", new String[]{"module"})
    );

    private FeatureRegistry() {}
    public static Feature byId(String id){ for(Feature f:ALL) if(f.id.equals(id)) return f; return null; }
    public static List<String> installedHosts(Context c){
        List<String> out=new ArrayList<>();
        for(String[] group: GROUPS) for(String pkg:group){
            try { c.getPackageManager().getPackageInfo(pkg,0); if(!out.contains(pkg)) out.add(pkg); } catch(PackageManager.NameNotFoundException ignored){}
        }
        return out;
    }
    private static final String[][] GROUPS={
        {"com.ss.android.ugc.aweme","com.ss.android.ugc.aweme.lite","com.ss.android.ugc.aweme.mobile"},
        {"com.zhiliaoapp.musically","com.ss.android.ugc.trill"},
        {"com.smile.gifmaker","com.kuaishou.nebula","com.kwai.thanos"}
    };
}
