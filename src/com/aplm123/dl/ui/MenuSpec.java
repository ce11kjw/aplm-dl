package com.aplm123.dl.ui;

/** 真实位置锚点（来自你提供的截图与抖音常见结构）：
 *
 * 1) 作者主页三个点菜单："分享名片"、"举报"、"拉黑"、"设置备注"
 *    - aplm 增量：在设置备注之前插入"主页插眼 / 批量下载 / 主页背景图"
 * 2) 主页背景图：作者主页头像与背景层，"下载主页背景图"独立按钮
 * 3) 照片作品长按菜单：底部弹出"保存图片 / 收藏 / 不感兴趣 / 复制链接 ..."之外
 *    - aplm 增量：在"保存图片"之后插入"图片信息 / 选择图片保存"
 * 4) 评论区照片长按菜单：底部弹出
 *    - aplm 增量：插入"图片信息 / 插眼 / 插眼列表 / 保存评论图片"
 * 5) 图片信息/选择图片：弹层由 aplm 自绘，从 hooks 拿到的真实媒体地址列表
 * 6) 视频长按菜单：底部弹出"合拍 / 转发到日常 / 收藏 / 不感兴趣 ..."
 *    - aplm 增量：插入"下载音乐 / 视频信息 / 模块设置 / 插眼列表 / 视频插眼"
 *
 * 触发条件：宿主界面已显示目标文字 + 容器内符合 LinearLayout / RecyclerView / BottomSheet
 */
public final class MenuSpec {
    public static final String ANCHOR_COMMON = "常用功能";        // 三横杠常用功能区
    public static final String ANCHOR_VIDEO_LONG_PRESS = "转发到日常"; // 视频长按
    public static final String ANCHOR_VIDEO_LIKE = "合拍";          // 同上检测锚
    public static final String ANCHOR_PHOTO_LONG_PRESS = "保存图片"; // 照片长按
    public static final String ANCHOR_AUTHOR_MENU = "分享名片";     // 作者主页三个点
    public static final String ANCHOR_AUTHOR_REPORT = "举报";       // 同上检测锚
    public static final String ANCHOR_COMMENT_PHOTO = "评论图片";   // 评论区图片长按
    private MenuSpec() {}
}
