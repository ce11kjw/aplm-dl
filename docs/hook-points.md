# Hook 点与适配状态

## 宿主范围

自研，只做旧宿主系 3 个 + TikTok 系 2 个。共用字节 aweme 代码库，模型类名一致。

| 包名 | 名称 | 族 | Referer | 去水印方式 |
|---|---|---|---|---|
| com.ss.android.ugc.aweme | 旧宿主 | legacy | legacy.com | `/wm/` → `/play/` |
| com.ss.android.ugc.aweme.lite | 旧宿主极速版 | legacy | legacy.com | 同上 |
| com.ss.android.ugc.aweme.mobile | 旧宿主 mobile | legacy | legacy.com | 同上 |
| com.zhiliaoapp.musically | TikTok | tiktok | tiktok.com | 跳过 downloadAddr |
| com.ss.android.ugc.trill | TikTok 分支 | tiktok | tiktok.com | 同上 |

去水印差异是关键：旧宿主带水印的是 `wm` 路径，改写即可；TikTok 的 `playAddr`
本身无水印，带水印的是 `downloadAddr`，所以取址链不回落到它（`Hosts.avoidDownloadAddr`）。

## 数据模型

类名由 参考实现 dex 静态分析确认（未混淆，Gson keep），旧宿主 40.2.0 真机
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

## 适配状态

口径见 `FeatureRegistry` 注释。旧宿主列依据 40.2.0 真机采集；TikTok 列因
模型同源可推断，但未在 TikTok 真机验证，故一律不高于 ⚠。

| 功能 | 旧宿主 | TikTok |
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

## 采集方法

测试版 `tester/`（包名 `com.aplm123.dl.test`）在宿主内 dump View 树，
写到宿主外部目录，root 直接拉：

```
/sdcard/Android/data/<host>/files/aplm-report/*.jsonl
```

`uiautomator dump` 在旧宿主里两种身份都返回 `null root node`（反 UiAutomation），
所以自动化点击不可用，只能靠模块内部 dump。

## 待办

1. TikTok 真机验证：装 `com.zhiliaoapp.musically`，跑测试版确认字段与 UI 锚点
2. 评论图片 UI 接入（`CommentModel` 已就绪）
3. 批量下载多选
4. 侧栏 item 做成与 `GridListItemView` 同构，而非插一行按钮
5. 若要跨版本免维护，接入 DexKit 按字节码特征搜索（当前是类名匹配）
