# X（Twitter）视频下载：实证与实现

适配 **X 12.50.0-prod.01**（versionCode `312500001`）。
反编译对象就是手机上装的那份 `base.apk`（174,387,210 字节，MD5 `e2fe9f2d793c4e33a40c1500bc5de7fe`）。

## 1. 问题是什么

非 Premium 用户点「下载视频」，X 弹的是
`https://x.com/i/premium_sign_up?referring_page=video_download&tier=premium`，
不是下载。而 Premium 用户的下载链路本身还有第二层坑：

```java
com.x.media.download.d#a(String,String,e) → File    // 落盘目录 getCacheDir()/watermarked_video_download
com.x.media.download.d#c(url, mime, e, r)           // OkHttp 下载
// 日志串：Failed to delete temp watermarked download file
```

也就是说**解锁按钮 ≠ 拿到干净视频** —— 原生链路里带着「加水印」的中间产物。
所以模块的做法是：**绕开它，自己按 variants 取最高码率 mp4**。

## 2. 付费墙就一句判断

`com.x.video.tab.k0#g(com.x.models.media.u3, com.x.models.s1)`（classes8，`k0.java:257-272`）：

```java
if (!this.l.a.f()) {                                   // ① 付费判定
    this.L0.a(new b0((byte) 2), new a0((byte) 0));      //    b0(2) → com.x.premium.upsell.r.a
    return;                                            //    → referring_page=video_download
}
u3Var2 = u3Var.h() ? u3Var : null;                      // ② 是不是视频
d  = u3Var2.d();                                        // ③ variants 列表
D  = u1.D(d);                                           //    选一档
c5 = (com.x.models.c5) u3Var;
if (c5 == null
    || !featureSwitch("subscriptions_watermarked_video_download_enabled", false)
    || g0.b(e, s1, c5) == null)
    com.x.network.x.a(this.d, D.a, D.c, ...);           // ④-a 通用下载
else
    e_downloader.c(D.a, D.c, b, null);                  // ④-b X 自己的下载器
```

在这段**之前**接管，一次性拿到「当前推文 `s1`」和「全部变体 `u3.d()`」，
`setResult(null)` 吞掉原方法 —— 既不弹墙，也不进带水印的链路。

## 3. 变体怎么选（照抄 X，不自己发明）

```java
// com.google.firebase.crashlytics.internal.model.u1#D
sortedWith(variants, 按码率降序) → 取第一个 content_type 不含 "x-mpegURL" 的
// com.x.models.media.d3：a = url，c = content_type，b = 码率
```

`TwMedia.pickBest()` 先反射调用这个选择器（保证和原生同一档），失败才退回
「按值的形状取」（只认 `video.twimg.com` + `.mp4`，HLS 跳过）。

## 4. 详情页 / 沉浸播放器

`com.x.sharedtransitions.q3` case 27 显示：详情 sheet 用的是同一个 presenter `k0`，

```java
com.x.models.s1 p = k0Var2.p(longValue);        // 推文 id → s1
kotlinx.collections.immutable.c g = p.a.g();     // 媒体列表
```

所以 `k0#g` 本身大概率覆盖详情页；为防漏，另加两处：

- `k0#p(long)` 之后：从 `s1` 依次取媒体 → 变体 → 最高码率，存进 `lastUrl`；
- `upsell.w#a(reason, source)`（12.51+ 换到 `upsell.y#a(reason, source)`）：`reason` 是 `upsell.r`（video_download）时直接用 `lastUrl` 下载。

## 5. 兜底链

| 顺序 | 来源 | 说明 |
|---|---|---|
| 1 | `k0#g` 接管 | 最干净，根本不进付费墙 |
| 2 | `k0#p` 预取 + `upsell.w`/`upsell.y`（12.50 / 12.51+） | 任何入口落到付费墙时仍能落盘 |
| 3 | `media.download.d#c/#f` | X 自己要下的直链，被调用就记下 |
| 4 | `postId → syndication` | `cdn.syndication.twimg.com/tweet-result?id=<postId>&token=a`，公开、无登录、无 Premium |

## 6. 诊断

装好后在 LSPosed 里勾选 `com.twitter.android`，强停 X 再打开，看 `twdl` 通道日志：

| 日志 | 含义 |
|---|---|
| `入口已接管 com.x.video.tab.k0（N 个候选方法）` | 主锚点已装，N 最好是 1 |
| `入口接管，直接下载 4500b https://video.twimg.com/...` | 视频页点下载 → 完全接管 |
| `详情页取条目已装 …` / `详情页条目已取址 …` | 详情页预取生效 |
| `命中下载付费墙（任意入口），改用本地下载` | 走兜底，文件会下，但墙可能仍闪现 |
| `拦下 premium 跳转 referring_page=video_download` | 走深链拦截层 |

产物：`Movies/aplm-dl/x_<postId>_<码率>k.mp4`。

## 7. 分享面板「保存视频」项（4.3.5）

- `TwShare` 在 `media.u#c`（旧版 `speedhold.p#c`）往列表里插一个原生的 `com.x.urt.items.post.media.g`（保存）项，图标/文案仍交给 X：
  `b5` 是 `x4`（视频）→ `save_video`，`u4`（图片）→ `save_photo`。
- 点击回调 `#c` 第 4 参（kotlin `Function1`）在 `glass.r0` case 20 里会把 `sheets.a` 解回 `p` 再调用。
  4.3.5 在 before hook 里把这个回调包一层代理：只有本模块插入的 `g` 实例走
  `TwDownload.downloadShareMedia()` → `t3.e()` variants → `TwMedia.pickBest()` → 本地下载；
  其它项与选不出 mp4（照片等）原样回调，不碰 X 原生 `g`。
- 诊断：日志 `twshare 分享面板已插入「保存视频」项` 后点该项应出现 `twdl 分享面板保存 → 本地下载`，
  不再出现 Premium 离线视频付费墙。

## 8. 换 X 版本时要改什么

X 每版都换最后一级类名/字段名，包路径不变。升级后先看 `twdl` 的四段状态
（`入口✓ 拦截✓ 直链✓ 条目✓`），缺哪段就按同一套方法重新定位：

1. 找「持有 `com.x.media.download.f` 字段、且有 `(media, s1)` 双参方法」的 presenter（视频页入口）；
2. 找「引用 `com.x.premium.upsell.r`」的地方（付费墙原因）；
3. 找「多参方法里含 `com.x.models.s1`」的（详情页取条目）。

## 9. 真实 X 12.53.0-prod.01 对齐（4.3.6）

> 注：4.3.4 当时下载的「12.53」经 manifest 核对其实是 312520001 / 12.52.0-prod.01；
> 真正的 12.53 是 `versionCode=312530001`。

- 入口：`com.x.video.tab.s0#i(com.x.models.media.u3, com.x.models.s1)`。
- 分享面板：`com.x.urt.items.post.media.v#c(immutableList.a, float, float, Function1, Function1, Modifier, Composer, int)`；
  项接口 `media.q`，复制项 `media.e`（`a()` 返回 `models.d5`），保存项 `media.h`（构造 `(models.d5)`）；
  媒体基类 `models.d5`，视频模型 `models.z4`（字段 `j` = isDownloadable，`g()` getter，`d()` = variants `immutableList<media.d3>`）。
- 付费墙：`com.x.premium.upsell.x#a(upsell.v, String)`；reason `upsell.u.toString()` 为 `VideoDownload`，
  `upsell.r` 已变成 `OfflineVideos`（不能误拦）。
- 订阅特性检查：`com.x.subscriptions.j0#a(String[]) -> boolean`。
- 下载可见性：`com.x.models.x4`（z4 的 serializer）`deserialize` 返回 z4，回填字段 `j=true`；
  兜底 hook `z4#g()`、`s4#g()` 返回 true。
- 网络层：`com.x.network.w#a(network.w, String url, String mime, ...)` 静态扩展；旧版为 x/y。
- 变体选择：`com.android.billingclient.ktx.a#J(immutableList) -> models.media.d3`；
  `d3.a` = url、`d3.b` = bitRate、`d3.c` = contentType（TwMedia `pick()` 已加字段 `a` 兜底）。
- Store：共享目录 `/data/local/tmp/aplm-shared` 被清掉时，`save()` 先 `mkdirs()`，失败再 `su mkdir -p + chmod 777`，避免每次下载写历史报 ENOENT。
