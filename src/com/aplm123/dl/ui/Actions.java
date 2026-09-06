package com.aplm123.dl.ui;

import android.content.Context;
import android.content.Intent;

import com.aplm123.dl.SettingsActivity;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * 功能项清单。四个入口（分享面板、长按菜单、评论区、侧边栏）共用同一份定义。
 *
 * 抽出来的原因：同一个「下载视频」要出现在四处，各写一遍 emoji + 文案 + 动作
 * 必然漂移 —— 改一处忘三处。这里一份定义，各入口只挑自己要哪几项。
 *
 * emoji 沿用 Dyyds 截图里的那套，用户已经认得。
 */
public final class Actions {

    /** 一个功能项。tint 是这项的专属色相（圆格底色用半透明同色）。 */
    public static final class Item {
        public final String id;
        public final String emoji;
        public final String label;
        public final int tint;
        public final Runnable action;

        Item(String id, String emoji, String label, int tint, Runnable action) {
            this.id = id;
            this.emoji = emoji;
            this.label = label;
            this.tint = tint;
            this.action = action;
        }
    }

    private Actions() {}

    // ---------- 作品相关（分享面板 / 长按菜单用）----------

    public static List<Item> aweme(final Context ctx) {
        List<Item> out = new ArrayList<>();
        out.add(new Item("music", "🎵", "下载音乐", 0xff7c5cff, new Runnable() {
            @Override public void run() { AwemeHook.saveMusic(ctx); }
        }));
        out.add(new Item("video", "🎬", "下载视频", 0xfffe2c55, new Runnable() {
            @Override public void run() { AwemeHook.saveCurrent(ctx); }
        }));
        out.add(new Item("info", "📊", "视频信息", 0xff2f80ff, new Runnable() {
            @Override public void run() { VideoInfoSheet.show(ctx); }
        }));
        out.add(new Item("settings", "⚙️", "模块设置", 0xff6b7280, new Runnable() {
            @Override public void run() { openSettings(ctx); }
        }));
        out.add(new Item("pick", "📌", "视频插眼", 0xffff8a00, new Runnable() {
            @Override public void run() { AwemeHook.pickVideo(ctx); }
        }));
        out.add(new Item("picklist", "📋", "插眼列表", 0xff00c2ae, new Runnable() {
            @Override public void run() { WardListSheet.show(ctx); }
        }));
        out.add(new Item("diag", "🔍", "画质诊断", 0xff22c55e, new Runnable() {
            // v1.15 起有专门的画质面板了（此前一直挂账指向运行诊断）。
            // 长按圆圈仍能进完整运行诊断。
            @Override public void run() { QualitySheet.show(ctx); }
        }));
        return out;
    }

    // ---------- 评论区相关 ----------

    /**
     * 评论区功能项。
     *
     * ⚠️ 暂返回空 —— saveCommentImage / commentImageInfo 需要知道
     * **用户长按的是哪张图**，而那个信息只存在于长按事件的上下文里，
     * 不在 Aweme 对象上。做成无参静态方法拿不到目标，
     * 必须由 CommentMenuHook 在长按时把 Comment 实例传进来。
     * TikTok 46.6.3 的评论模型结构还没探测，等日志出来再实现。
     */
    public static List<Item> comment(final Context ctx) {
        return new ArrayList<>();
    }

    // ---------- 侧边栏 ----------

    public static List<Item> sidebar(final Context ctx) {
        List<Item> out = new ArrayList<>();
        out.add(new Item("settings", "⚙️", "模块设置", 0xff6b7280, new Runnable() {
            @Override public void run() { openSettings(ctx); }
        }));
        out.add(new Item("picklist", "📋", "插眼列表", 0xff00c2ae, new Runnable() {
            @Override public void run() { WardListSheet.show(ctx); }
        }));
        return out;
    }

    /**
     * 打开模块设置。
     *
     * 从宿主进程启动模块的 Activity 需要 NEW_TASK —— 宿主的 task 栈里
     * 塞别的应用的 Activity 会被系统拒绝。
     */
    private static void openSettings(Context ctx) {
        try {
            // v1.19：跳模块 APP 主页（MainActivity，功能管理卡片）而非裸的
            // SettingsActivity —— 那个只读状态页没什么可操作的，用户反馈
            // "点进去不像跳到 APP"。MainActivity 是桌面图标打开的那个。
            Intent i = new Intent();
            i.setClassName("com.aplm123.dl", "com.aplm123.dl.ui.dyyds.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            Diag.error("openSettings", t);
            // 模块 APP 可能被用户隐藏了图标，那时 Activity 仍在但可能被禁用
            DiagUi.toast(ctx, "打不开模块设置：" + t);
        }
    }
}
