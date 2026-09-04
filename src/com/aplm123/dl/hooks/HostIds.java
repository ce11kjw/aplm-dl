package com.aplm123.dl.hooks;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * 按宿主真实 resource id / content-desc / 类名定位 View。
 *
 * 取代之前的中文文字匹配：抖音 40.2.0 真机采集确认这些 id 稳定存在，
 * 而按钮文案会随 AB 实验和地区变化。
 *
 * 真机确认（com.ss.android.ugc.aweme 40.2.0 / 400201）：
 *   qbw               feed.ui.LongPressLayout          视频长按层
 *   comment_container FeedDoctorFrameLayout            评论区入口
 *   user_avatar       base.ui.SmartAvatarBorderView    feed 作者头像
 *   wqm               discover.widget.BannerViewPager  作者主页背景图（desc=背景图片）
 *   iv_image          detail.ui.FadeImageView          评论区插入图片
 *   5fx               dux.text.DuxTextView             宿主原生"设为备注"
 */
public final class HostIds {
    private HostIds() {}

    public static final String VIDEO_LONG_PRESS = "qbw";
    public static final String COMMENT_CONTAINER = "comment_container";
    public static final String FEED_AVATAR = "user_avatar";
    public static final String PROFILE_BANNER = "wqm";

    /** 类名后缀常量：这些类名未混淆，跨版本比 id 更稳。 */
    public static final String CLS_PROFILE_TITLEBAR = "profile.panda.titlebar.MoleCommonView";
    public static final String CLS_SIDEBAR_CARD = "sidebar.panel.ui.template.cell.CardModuleView";
    public static final String CLS_SIDEBAR_GRID_ITEM = "sidebar.panel.ui.template.cell.GridListItemView";
    public static final String CLS_COMMENT_LIST = "comment.widget.CommentRecyclerView";
    public static final String CLS_PROFILE_AWEME_CELL = "profile.tab.adapter.awemelist.widget.FixRatioRoundFrameLayout";

    /** 解析宿主自己的 id，失败返回 0。 */
    public static int id(Context c, String name) {
        if (c == null || name == null) return 0;
        try {
            return c.getResources().getIdentifier(name, "id", c.getPackageName());
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 按 id 名找，宿主没这个 id 时返回 null 而不是抛异常。 */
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

    /** 按 content-description 精确匹配。抖音无障碍描述比按钮文案稳定。 */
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

    /** 按类名后缀找第一个。传 "MoleCommonView" 或完整后缀都可以。 */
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

    /** 按类名后缀找全部。侧栏九宫格 item 需要遍历。 */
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

    /** 该 View 是否真的显示在屏幕上（宿主大量预加载不可见层）。 */
    public static boolean onScreen(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        return v.getWidth() > 0 && v.getHeight() > 0 && v.isShown();
    }
}
