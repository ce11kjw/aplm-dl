package com.aplm123.dl.ui;

import android.content.Context;
import android.content.Intent;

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
        out.add(new Item("info", "😍", "作品信息", new Runnable() {
            @Override public void run() { VideoInfoSheet.show(ctx); }
        }));
        out.add(new Item("settings", "🐺", "模块设置", new Runnable() {
            @Override public void run() { SettingsSheet.show(ctx); }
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
            @Override public void run() { SettingsSheet.show(ctx); }
        }));
        return out;
    }

    /**
     * 打开模块设置。
     *
     * 从宿主进程启动模块的 Activity 需要 NEW_TASK —— 宿主的 task 栈里
     * 塞别的应用的 Activity 会被系统拒绝。
     */
    /**
     * 独立 APP 入口（设置面板里的「打开独立 APP」用）。
     *
     * v3.9：指向 PanelActivity（单 Activity 三栏），不再开旧的
     * SettingsActivity。后者是硬编码深蓝的单页，没有主题适配，
     * 在浅色系统下整页像一块突兀的深色块。
     *
     * 用面板类名而不是 Action.MAIN：宿主进程里启动别的应用，
     * 显式组件名最稳（MAIN 会被系统拿去做选择器）。
     */
    public static void openApp(Context ctx) {
        try {
            Intent i = new Intent();
            i.setClassName("com.aplm123.dl",
                    "com.aplm123.dl.ui.app.PanelActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            Diag.error("openApp", t);
            DiagUi.toast(ctx, "打不开模块设置：" + t);
        }
    }
}
