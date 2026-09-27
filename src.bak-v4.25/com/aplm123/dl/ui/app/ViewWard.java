package com.aplm123.dl.ui.app;

import android.view.View;
import android.widget.LinearLayout;

import com.aplm123.dl.store.WardEntity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 栏二：插眼。
 *
 * 旧版是一个独立页面，从一个写着「插眼管理 N 条」的卡片点进去。
 * 现在它自己就是一栏 —— 这类「我攒下来的东西」是高频回看的，
 * 藏在二级页里要多一次跳转，不值得。
 */
final class ViewWard {

    private ViewWard() { }

    static View build(final PanelActivity act, final AppSkin skin, final UiData data) {
        LinearLayout col = Ui.column(act, skin);

        Ui.addCard(col, skin, Ui.statCard(act, skin,
                "已插眼记录", String.valueOf(data.wardTotal), "条",
                data.wardTotal == 0
                        ? "在 TikTok 分享面板里点「插眼」，作品会出现在这里。"
                        : data.wardVideos + " 个作品 · " + data.wardAuthors + " 位作者"), 16);

        if (data.wardTotal == 0) {
            col.addView(Ui.emptyState(act, skin, "还没有插眼记录",
                    "分享面板里的「插眼」入口正在接入。\n"
                            + "当前可以在设置里查看记录条数。"));
            return col;
        }

        col.addView(Ui.sectionLabel(act, skin, "最近记录"));

        LinearLayout g = Ui.group(act, skin);
        int shown = 0;
        for (int i = 0; i < data.wards.size(); i++) {
            WardEntity w = data.wards.get(i);
            if (w == null) continue;
            if (shown > 0) g.addView(Ui.divider(act, skin, 16));
            g.addView(Ui.row(act, skin,
                    w.title == null || w.title.length() == 0 ? "(无标题)" : w.title,
                    kindLabel(w) + "  ·  " + timeText(w.createdAt),
                    null));
            shown++;
        }
        if (shown == 0) {
            g.addView(Ui.row(act, skin, "没有可显示的记录", null, null));
        }
        Ui.addCard(col, skin, g, 0);

        return col;
    }

    private static String kindLabel(WardEntity w) {
        if (w.isVideo()) return "作品";
        if (w.isAuthor()) return "作者";
        return w.kind == null ? "未知" : w.kind;
    }

    private static String timeText(long ms) {
        if (ms <= 0) return "—";
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(ms));
        } catch (Throwable t) {
            return "—";
        }
    }
}
