package com.aplm123.dl.ui.dyyds;

import android.app.Activity;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.ui.dyyds.db.WardDatabase;
import com.aplm123.dl.ui.dyyds.db.WardEntity;
import com.aplm123.dl.util.FloatBall;

/**
 * 宿主内的功能入口：悬浮球 → ActionSheet。
 *
 * 这条路不依赖宿主任何 View id、类名或文案，只往 DecorView 挂一个球，
 * 点开是自绘面板。宿主换版本、开 AB 实验都不影响。
 *
 * 与 AwemePanel 的分工：
 *   Entry（本类）  —— 保底通路，一定能用
 *   AwemePanel     —— 匹配到宿主容器时的额外便利，匹配失败不影响 Entry
 */
public final class Entry {
    private Entry() {}

    /** Activity.onResume 里调；FloatBall 内部已做重复挂载去重。 */
    public static void attach(final Activity act) {
        FloatBall.attach(act, new Runnable() {
            @Override public void run() { open(act); }
        });
    }

    /** 打开功能面板。 */
    public static void open(final Activity act) {
        boolean hasImages = AwemeHook.currentHasImages();
        String aid = AwemeHook.currentAwemeId();
        WardDatabase db = WardDatabase.of(act);
        boolean picked = aid != null && db.exists(WardEntity.KIND_VIDEO, aid);

        String header = Hosts.current().name + "  ·  " + AwemeHook.currentDescription();

        ActionSheet.show(act, header,
            new ActionSheet.Item(
                hasImages ? "保存图集" : "保存视频",
                hasImages ? "逐张存相册，实况合成 Motion Photo" : "取无水印地址存相册",
                new Runnable() { public void run() { AwemeHook.saveCurrent(act); } },
                true),

            new ActionSheet.Item("下载音乐", "存作品的背景音乐",
                new Runnable() { public void run() { AwemeHook.saveMusic(act); } }),

            new ActionSheet.Item("作品信息", "aid / 作者 / 音乐 / 类型 / 描述",
                new Runnable() { public void run() { info(act); } }),

            new ActionSheet.Item(picked ? "取消视频插眼" : "视频插眼",
                picked ? "从插眼库移除这条" : "记入插眼库",
                new Runnable() { public void run() { AwemeHook.pickVideo(act); } }),

            new ActionSheet.Item("作者插眼", "记住这个作者",
                new Runnable() { public void run() { AwemeHook.pickAuthor(act); } }),

            new ActionSheet.Item("主页背景图", "存作者主页的背景大图",
                new Runnable() { public void run() { AwemeHook.saveAuthorCover(act); } }),

            new ActionSheet.Item("插眼列表  " + count(db), "看已经收集的视频与作者",
                new Runnable() { public void run() { list(act); } })
        );
    }

    private static String count(WardDatabase db) {
        int n = db.count();
        return n > 0 ? ("(" + n + ")") : "";
    }

    private static void info(Activity act) {
        ActionSheet.show(act, AwemeHook.currentInfo(),
            new ActionSheet.Item("关闭", null, null));
    }

    private static void list(Activity act) {
        ActionSheet.show(act, WardDatabase.of(act).listText(),
            new ActionSheet.Item("关闭", null, null));
    }
}
