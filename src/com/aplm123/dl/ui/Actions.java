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
 * emoji 沿用 参考实现 截图里的那套，用户已经认得。
 */
public final class Actions {

    /** 一个功能项。 */
    public static final class Item {
        public final String id;
        public final String emoji;
        public final String label;
        public final Runnable action;

        Item(String id, String emoji, String label, Runnable action) {
            this.id = id;
            this.emoji = emoji;
            this.label = label;
            this.action = action;
        }
    }

    private Actions() {}

    // ---------- 作品相关（分享面板 / 长按菜单用）----------

    public static List<Item> aweme(final Context ctx) {
        List<Item> out = new ArrayList<>();
        out.add(new Item("music", "🎧", "下载音乐", new Runnable() {
            @Override public void run() { AwemeHook.saveMusic(ctx); }
        }));
        out.add(new Item("info", "😍", "视频信息", new Runnable() {
            @Override public void run() { VideoInfoSheet.show(ctx); }
        }));
        out.add(new Item("settings", "🐺", "模块设置", new Runnable() {
            @Override public void run() { openSettings(ctx); }
        }));
        out.add(new Item("pick", "💐", "视频插眼", new Runnable() {
            @Override public void run() { AwemeHook.pickVideo(ctx); }
        }));
        out.add(new Item("picklist", "💐", "插眼列表", new Runnable() {
            @Override public void run() { WardListSheet.show(ctx); }
        }));
        out.add(new Item("diag", "🔍", "画质诊断", new Runnable() {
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
        out.add(new Item("settings", "🐺", "模块设置", new Runnable() {
            @Override public void run() { openSettings(ctx); }
        }));
        out.add(new Item("picklist", "💐", "插眼列表", new Runnable() {
            @Override public void run() { WardListSheet.show(ctx); }
        }));
        return out;
    }

    /**
     * 打开模块设置（v1.57-UI：改回**宿主内浮层**，不再跳转独立 App）。
     *
     * ===== 为什么改回来 =====
     * 历史上这条路来回折腾过三次：
     *   1.19  模块设置跳 APP 主页            ← 最早就是跳转
     *   1.65  重做为宿主内整页弹层            ← 修好了
     *   v4.0  「模块设置」也指向 PanelActivity，删掉 SettingsSheet  ← 又改坏
     *   v4.2  恢复设置浮层、改居中卡片        ← 最后的好版本
     * 本版以 v4.2 的 SettingsSheet 为准：**在宿主里弹，就地改、就地生效**。
     *
     * 跳转独立 App 的体验问题：
     *   · 宿主 task 栈塞别的应用 Activity 需 NEW_TASK，观感是"跳出去了"
     *   · 用户要回到 TikTok 得手动切回来
     *   · 模块 App 图标被隐藏时还会打不开（旧代码的 catch 就是兜这个）
     */
    private static void openSettings(Context ctx) {
        try {
            SettingsSheet.show(ctx);
        } catch (Throwable t) {
            Diag.error("openSettings", t);
            DiagUi.toast(ctx, "打不开模块设置：" + t);
        }
    }
}
