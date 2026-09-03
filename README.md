# aplm-dl

主流短视频 **无水印 / 实况(Live Photo)** 保存 —— LSPosed / Xposed 模块。

在目标 App 进程内 Hook 已解密的 API 响应，直接拿到无水印播放地址与实况配对，
本地合成 Motion Photo 存入相册。**免 Cookie、免签名逆向、支持实况。**

## 支持平台

| 平台 | 包名 | 状态 |
|------|------|------|
| 旧宿主 | `com.ss.android.ugc.aweme` | ✅ 视频 / 图集 / 实况 |
| 旧宿主极速版 | `com.ss.android.ugc.aweme.lite` | ✅ 同上 |
| 旧宿主港澳版 | `com.ss.android.ugc.aweme.mobile` | ✅ 同上 |
| 旧宿主火山版 | `com.ss.android.ugc.live` | ✅ 同上 |
| TikTok | `com.zhiliaoapp.musically` | ⏳ |
| TikTok (trill) | `com.ss.android.ugc.trill` | ⏳ |
| 快手 | `com.smile.gifmaker` | ⏳ |
| 快手极速版 | `com.kuaishou.nebula` | ⏳ |
| 快手概念版 | `com.kwai.thanos` | ⏳ |
| 小红书 | `com.xingin.xhs` | ⏳ |
| B站 | `tv.danmaku.bili` | ⏳ |
| 微博 | `com.sina.weibo` | ⏳ |

旧宿主系 4 个包共用同一份 hook 实现（账号体系与客户端代码基本一致）。

## 用法

装好并在 LSPosed 启用后，打开旧宿主，屏幕右侧会出现一个「存」悬浮球（可拖动）。
刷到想保存的作品时点它：

- 视频 → `Movies/aplm-dl/`
- 图集 → `Pictures/aplm-dl/`
- 实况 → 合成 Motion Photo 存 `Pictures/aplm-dl/`，相册直接识别为实况

## 实现要点

**取当前作品分两步。**

1. hook Aweme getter，把见到的作品按 `videoId` 存进 LRU 缓存（16 条）
2. hook 播放器（`TTVideoEngine`）拿正在播的 `videoId`，用它去缓存里精确取

**为什么不能只靠第 1 步**：旧宿主会预加载下一条，你看 A 的时候 B 的 getter 已经
被调用了（预取封面、预缓冲）。"最后调用 getter 的那条"≠"屏幕上那条" ——
实测会存成下一个视频。[refimpl](https://github.com/ldykxmm/refimpl)（MIT）
的 `setCurrentAweme` 就是这么做的。

播放器 hook 失败时退回"最后见到的那条"，同时 toast 会显示作品描述前 12 字，
方便核对存的是不是想要的那条。

**字段名以真机 dump 为准。** 类名和字段名都没被混淆，但命名跟常见猜法不同：
id 是 `aid` 不是 `awemeId`，播放地址带下划线前缀 `_playAddr`，h264 那路词序是
`_h264PlayAddr` 而非 `playAddrH264`。

**走过的弯路**：
- hook `JSONObject(String)` 嗅探接口返回 —— 旧宿主不走 `org.json`，一条都抓不到
- 按 `playAddr` / `awemeId` 等常见名读字段 —— 全部返回 null

**悬浮球**：`Activity.onResume` 往 DecorView 挂，不依赖宿主任何 View id 或布局层级。

**只在主进程注入**：旧宿主会起 `:minigame0` / `:sandboxed_process0` 等子进程，
那里没有作品数据。

**去水印**：路径里的 `wm` 换成 `play`（`wm` = watermark）。同时处理 URL
编码形态 `%2Fwm%2F`（地址嵌套在 query 参数里时出现），并把 `ratio` 提到
1080p —— 带水印链接常被压到 540p。

**实况合成**：JPEG 尾部追加 MP4，并在 JPEG 的 APP1 段写 XMP
`GCamera:MicroVideo=1` + `MicroVideoOffset=<mp4字节数>`，相册按「文件总长 − offset」
定位视频起点。合成失败时回退为图 + 视频两个文件。

## 环境
- Android 8.0+
- LSPosed（或 LSPatch 免 Root）
- 模块作用域勾选目标 App

## 构建

```bash
# 依赖：Android SDK build-tools 34、JDK 17、libs/xposed-api-82.jar
./build.sh                      # 产物 out/aplm-dl-vX.Y.Z.apk

# 三个自检（纯 JVM，不需要设备）
javac -d /tmp/t1 src/com/aplm123/dl/util/MotionPhoto.java test/MotionPhotoTest.java && java -cp /tmp/t1 MotionPhotoTest
javac -d /tmp/t2 src/com/aplm123/dl/util/UrlUtil.java    test/UrlUtilTest.java     && java -cp /tmp/t2 UrlUtilTest
javac -d /tmp/t3 src/com/aplm123/dl/util/Refl.java       test/AwemeModelTest.java  && java -cp /tmp/t3 AwemeModelTest
```

xposed-api 只进 `javac -classpath` 和 `d8 --lib`（compileOnly），运行时由框架提供，
不会打进 dex。

## 真机验证状态

测试机 Redmi K70 / Android 16 / APatch + LSPosed。

| 项 | 状态 |
|----|------|
| 模块被 LSPosed 加载 | ✅ 旧宿主国内版与港澳版均确认 |
| 取到当前作品数据 | ✅ v0.3.0 确认（Aweme 类与对象都拿到了）|
| 字段名定位 | ✅ v0.3.1 dump 确认视频作品的字段 |
| 定位到屏幕上那条（非预加载的下一条）| ⏳ v0.4.0 待测 |
| 保存视频 | ⏳ 待测 |
| 图集 / 实况字段名 | ⏳ 缺 dump 数据，仍是推测 |
| 相册识别 Motion Photo 为实况 | ⏳ 待测 |

## 声明
仅学习研究用途，尊重创作者版权，勿商用或未经授权传播。
