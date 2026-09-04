package com.aplm123.dl.hooks;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * 定位宿主 View。
 *
 * 优先按类名后缀匹配，其次才用 resource id：
 *   - 类名（LongPressLayout / MoleCommonView 等）未被混淆，跨版本稳定
 *   - resource id 是 aapt 生成的短名（qbw / wqm），换版本就变
 *
 * 上一版反过来（id 优先）是错的：40.2.0 上采到的 id 只对那一版有效。
 *
 * 真机确认来源：com.ss.android.ugc.aweme 40.2.0 / 400201。
 * TikTok 侧类名尚未真机验证，见 docs/hook-points.md 的状态表。
 */
public final class HostIds {
    private HostIds() {}

    // ---- 类名后缀（首选，跨版本稳定）----
    /** feed 视频长按层。抖音 40.2.0 上 id 为 qbw。 */
    public static final String CLS_VIDEO_LONG_PRESS = "feed.ui.LongPressLayout";
    /** 评论区入口容器。抖音 40.2.0 上 id 为 comment_container。 */
    public static final String CLS_COMMENT_ENTRY = "feed.quick.presenter.FeedDoctorFrameLayout";
    /** feed 作者头像。抖音 40.2.0 上 id 为 user_avatar。 */
    public static final String CLS_FEED_AVATAR = "base.ui.SmartAvatarBorderView";
    /** 作者主页标题栏胶囊（含"更多"三点）。 */
    public static final String CLS_PROFILE_TITLEBAR = "profile.panda.titlebar.MoleCommonView";
    /** 作者主页背景图容器。抖音 40.2.0 上 id 为 wqm，desc 为"背景图片"。 */
    public static final String CLS_PROFILE_BANNER = "discover.widget.BannerViewPager";
    /** 侧栏功能卡片（"常用功能"块）。 */
    public static final String CLS_SIDEBAR_CARD = "sidebar.panel.ui.template.cell.CardModuleView";
    /** 侧栏九宫格单项。 */
    public static final String CLS_SIDEBAR_GRID_ITEM = "sidebar.panel.ui.template.cell.GridListItemView";
    /** 评论列表。 */
    public static final String CLS_COMMENT_LIST = "comment.widget.CommentRecyclerView";
    /** 作者主页作品格子。 */
    public static final String CLS_PROFILE_AWEME_CELL =
            "profile.tab.adapter.awemelist.widget.FixRatioRoundFrameLayout";

    // ---- resource id（兜底，仅当类名匹配不到时用）----
    public static final String ID_VIDEO_LONG_PRESS = "qbw";
    public static final String ID_COMMENT_CONTAINER = "comment_container";
    public static final String ID_FEED_AVATAR = "user_avatar";
    public static final String ID_PROFILE_BANNER = "wqm";

    // ---- content-desc（无障碍描述，比按钮文案稳定）----
    public static final String DESC_MORE = "更多";
    public static final String DESC_PROFILE_BANNER = "背景图片";

    /**
     * 类名优先、id 兜底地找一个可见 View。
     * 两条路都走不通返回 null，调用方静默跳过该功能，不崩宿主。
     */
    public static View anchor(View root, String classSuffix, String idName) {
        View v = byClass(root, classSuffix);
        if (onScreen(v)) return v;
        v = byId(root, idName);
        return onScreen(v) ? v : null;
    }

    /** 解析宿主自己的 id，失败返回 0。 */
    public static int id(Context c, String name) {
        if (c == null || name == null) return 0;
        try {
            return c.getResources().getIdentifier(name, "id", c.getPackageName());
        } catch (Throwable t) {
            return 0;
        }
    }

    public static View byId(View root, String idName) {
        if (root == null) return null;
        int i = id(root.getContext(), idName);
        if (i == 0) return null;
        try {
            return root.findViewById(i);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 按类名后缀找第一个。 */
    public static View byClass(View v, String suffix) {
        if (v == null || suffix == null) return null;
        if (v.getClass().getName().endsWith(suffix)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = byClass(g.getChildAt(i), suffix);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /** 按 content-description 精确匹配。 */
    public static View byDesc(View v, String desc) {
        if (v == null || desc == null) return null;
        CharSequence cd = v.getContentDescription();
        if (cd != null && desc.contentEquals(cd)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = byDesc(g.getChildAt(i), desc);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /** 按类名后缀找全部。侧栏九宫格 item 要遍历。 */
    public static List<View> allByClass(View root, String suffix) {
        List<View> out = new ArrayList<>();
        collect(root, suffix, out);
        return out;
    }

    private static void collect(View v, String suffix, List<View> out) {
        if (v == null) return;
        if (v.getClass().getName().endsWith(suffix)) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), suffix, out);
        }
    }

    /**
     * 真的显示在屏幕上。
     * 宿主预加载大量已 inflate 但不可见的层，只判 VISIBLE 会往看不见的容器插按钮。
     */
    public static boolean onScreen(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        return v.getWidth() > 0 && v.getHeight() > 0 && v.isShown();
    }
}
