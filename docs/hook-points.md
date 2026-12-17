# Hook 点与适配状态

> Hook 装上了却不生效的排查流程（接口抽象方法坑 / 条件链 / 调用链）见 [hook-debug.md](hook-debug.md)。

## 宿主范围

自研，只做TikTok 两个包。共用字节 aweme 代码库，模型类名一致。

| 包名 | 名称 | 族 | Referer | 去水印方式 |
|---|---|---|---|---|
| com.zhiliaoapp.musically | TikTok | tiktok | tiktok.com | 跳过 downloadAddr |
| com.ss.android.ugc.trill | TikTok 分支 | tiktok | tiktok.com | 同上 |
| com.twitter.android | X | x | x.com | 自己按 variants 取最高码率 mp4（X 原生链路产出带水印中间文件） |

本身无水印，带水印的是 `downloadAddr`，所以取址链不回落到它（`Hosts.avoidDownloadAddr`）。

## 数据模型

类名由 参考实现 dex 静态分析确认（未混淆，Gson keep），真机 40.2.0 真机
`models.jsonl` 复核 `Aweme` 字段存在。

```
com.ss.android.ugc.aweme.feed.model.Aweme
com.ss.android.ugc.aweme.feed.model.Video
com.ss.android.ugc.aweme.music.model.Music
com.ss.android.ugc.aweme.profile.model.User
com.ss.android.ugc.aweme.comment.model.Comment
com.ss.android.ugc.aweme.comment.model.CommentImageStruct
com.ss.android.ugc.aweme.base.model.UrlModel
com.ss.ugc.aweme.ImageUrlStruct
com.ss.android.ugc.aweme.utils.ActivityStack
```

字段名实测（与常见猜法不同，务必注意）：

```
aid              作品 id，不是 awemeId
_playAddr        播放地址带下划线前缀
_h264PlayAddr    h264 那路词序特殊，不是 playAddrH264
url_list         UrlModel 里是 snake_case
author           → User
images           → ImageUrlStruct 列表
music            → Music
```

## UI 挂载点

定位优先级：**类名后缀 > resource id > content-desc**。

类名未混淆，跨版本稳定；resource id 是 aapt 短名（`qbw`/`wqm`），换版本就变。
v0.6.3 曾用 id 优先，是错的，v0.7.0 已改。

| 用途 | 类名后缀（首选） | id（兜底，40.2.0） |
|---|---|---|
| 视频长按层 | `feed.ui.LongPressLayout` | `qbw` |
| 评论区入口 | `feed.quick.presenter.FeedDoctorFrameLayout` | `comment_container` |
| feed 作者头像 | `base.ui.SmartAvatarBorderView` | `user_avatar` |
| 主页标题栏 | `profile.panda.titlebar.MoleCommonView` | 无 |
| 主页背景图 | `discover.widget.BannerViewPager` | `wqm`，desc=背景图片 |
| 侧栏功能卡 | `sidebar.panel.ui.template.cell.CardModuleView` | 无 |
| 侧栏九宫格项 | `sidebar.panel.ui.template.cell.GridListItemView` | 无 |
| 评论列表 | `comment.widget.CommentRecyclerView` | 无 |
| 主页作品格子 | `profile.tab.adapter.awemelist.widget.FixRatioRoundFrameLayout` | 无 |

宿主原生已有的按钮（不必自己造）：

```
设为备注   id=5fx
关注/取关  id=yjr / yjq
私信       id=zvt
评论插图   id=iv_image
```

## X（Twitter）12.50.0-prod.01 / versionCode 312500001

X 的包路径**没有被混淆**（`com.x.media.download`、`com.x.premium.upsell` 都是实名），
被混淆的只有最后一级类名和字段名 —— 所以按「实名包 + 参数形状」定位，比 TikTok 好找。

| 用途 | 类 / 方法 | 备注 |
|---|---|---|
| 下载总入口 | `com.x.video.tab.k0#g(com.x.models.media.u3, com.x.models.s1)` | 方法体第一句 `if (!this.l.a.f())` 就是付费墙；在此之前接管，`setResult(null)` 即整段跳过 |
| 详情页取条目 | `com.x.video.tab.k0#p(long) → com.x.models.s1` | 由 `com.x.sharedtransitions.q3` case 27 调用，随后 `p.a.g()` 取媒体列表 |
| 付费墙兜底 | `com.x.premium.upsell.w#a(com.x.premium.upsell.s, String)`（12.50）/ `upsell.y#a(...)`（12.51+） | `reason instanceof com.x.premium.upsell.r` 即 video_download；候选按签名匹配 |
| 深链兜底 | `com.x.premiummanagement.paywall.deeplink.b#b(android.net.Uri) : List` | `referring_page=video_download` 时返回空 List |
| 下载状态（带 postId） | `com.x.media.download.e#<init>(postId, mediaId, postAuthorId, authorScreenName)` | 由 `com.google.android.gms.internal.mlkit_vision_text_common.g0#b(download.f, s1, c5)` 产出 |
| 变体选择 | `com.x.models.media.d3`（a=url / c=content_type / b=码率）；选择器 `u1.D` 按码率降序取第一个非 `x-mpegURL` | 模块优先反射调用 X 自己的选择器 |
| 特性开关 | `subscriptions_watermarked_video_download_enabled` | 为真时 X 走自己的下载器（带水印状态），为假时走通用下载 |

**已排除的错误线索**：`passes_premium_check`（DM 会话权限）、`allow_video_downloads`
（账号设置项）都不是视频下载门。别再往这两处查。

采集方式：`base.apk` 从 APKPure 取同版本 XAPK，包内 `com.twitter.android.apk` 与你手机上
装的那份 MD5 一致（`e2fe9f2d793c4e33a40c1500bc5de7fe`），17 个 dex 用 jadx 反编译后核对。

## 适配状态

口径见 `FeatureRegistry` 注释。宿主列依据 40.2.0 真机采集；TikTok 列因
模型同源可推断，但未在 TikTok 真机验证，故一律不高于 ⚠。

| 功能 | 宿主 | TikTok |
|---|---|---|
| 视频下载 | ✓ | ⚠ 未真机验证 |
| 作品信息 | ✓ | ⚠ 未真机验证 |
| 图集下载 | ✓ | ⚠ 未真机验证 |
| 实况合成 | ✓ | ⚠ 未真机验证 |
| 视频/作者插眼 | ✓ | ✓ 与宿主无关 |
| 下载音乐 | ⚠ 类名确认，未跑通 | ? |
| 主页背景图 | ⚠ 锚点已采，取址未验证 | ? |
| 评论图片 | ⚠ 类名确认，UI 未接 | × |
| 批量下载 | × | × |

X 族（`com.twitter.android`）：视频下载 **代码已合并（`feat/x-download`）**，
反编译实证齐全，真机复核中 —— 见 [`x-download.md`](x-download.md)。

## 采集方法

测试版 `tester/`（包名 `com.aplm123.dl.test`）在宿主内 dump View 树，
写到宿主外部目录，root 直接拉：

```
/sdcard/Android/data/<host>/files/aplm-report/*.jsonl
```

`uiautomator dump` 在宿主里两种身份都返回 `null root node`（反 UiAutomation），
所以自动化点击不可用，只能靠模块内部 dump。

## 待办

1. TikTok 真机验证：装 `com.zhiliaoapp.musically`，跑测试版确认字段与 UI 锚点
2. 评论图片 UI 接入（`CommentModel` 已就绪）
3. 批量下载多选
4. 侧栏 item 做成与 `GridListItemView` 同构，而非插一行按钮
5. 若要跨版本免维护，接入 DexKit 按字节码特征搜索（当前是类名匹配）
