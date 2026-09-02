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

**不 hook 宿主混淆类。** 旧宿主每次更新都会换混淆类名，硬编码必挂。本模块只 hook 两个
系统类：

1. `JSONObject(String)` 构造器 —— 旧宿主解析接口返回时必经此处，在这里嗅探带
   `aweme_id` + `video`/`images` 的节点并缓存（LRU 32 条）。
2. `Activity.onResume` —— 往 DecorView 挂悬浮球，不依赖宿主任何 View id 或布局层级。

**去水印**：旧宿主带水印地址路径含 `/wm/`，替换为 `/play/` 即得无水印源。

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
javac -d /tmp/mt src/com/aplm123/dl/util/MotionPhoto.java test/MotionPhotoTest.java \
  && java -cp /tmp/mt MotionPhotoTest   # Motion Photo 字节拼接自检
```

xposed-api 只进 `javac -classpath` 和 `d8 --lib`（compileOnly），运行时由框架提供，
不会打进 dex。

## 声明
仅学习研究用途，尊重创作者版权，勿商用或未经授权传播。
