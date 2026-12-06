# 墨存（aplm-dl2）— `com.aplm123.dl2`

TikTok 无水印下载 + 图集 + SIM 地区伪装的 LSPosed 模块。**v2.6.9（versionCode 269）**。

这是本仓库里与根目录 v1 并列的**第二代实现**，两者目标相同、架构完全不同，包名也不同
（`com.aplm123.dl2` vs `com.aplm123.dl`），**可以同时装在手机上互不覆盖**。

## 为什么有 v2

v1 的致命问题写在前身代码里：所有功能塞进一个 `AwemeHook`，那一处一坏，
水印 / 信息卡 / 下载全崩。v2 的答案是把每个功能拆成自治的 `Feature`：

```java
public interface Feature {
    String id();          // 唯一标识，也是配置键
    void install(LoadPackageParam lpp) throws Throwable;
}
```

`FeatureManager` 逐个 `install`，**任何一个抛异常都不影响其他**。
这也让「哪个功能在真机上坏了」变成可定位的事——坏的那个 id 会单独出现在日志里。

| | v1（根目录） | v2（本目录） |
|---|---|---|
| 包名 | `com.aplm123.dl` | `com.aplm123.dl2` |
| 代码量 | 84 文件 / 21,344 行 | 28 文件 / 5,118 行 |
| 组织 | 单类大杂烩 + 大量静态工具 | `core/` + `feature/` + `ui/` |
| 故障隔离 | 无（一处坏全盘崩） | `Feature` 逐个 try |
| 外部依赖 | dexkit + kotlin-stdlib + 6 个 androidx AAR | **只有 `xposed-api-82.jar`** |
| 构建 | `build.sh`（aapt2→javac→d8→zipalign→apksigner） | 同左，但无 androidx 步骤，快得多 |

## 结构

```
src/com/aplm123/dl2/
├── MainHook.java              入口（IXposedHookLoadPackage），按序注册 Feature
├── core/
│   ├── Feature.java           功能接口
│   ├── FeatureManager.java    注册与统一安装，逐个兜异常
│   ├── Ctx.java               宿主 Context 的延迟获取
│   ├── Config.java            配置读写
│   ├── Store.java             持久化
│   ├── Diag.java              诊断（供 App 内读）
│   ├── L.java                 日志
│   └── WmProbe.java           水印探针
├── feature/                   18 个功能，见下表
└── ui/MainActivity.java       模块自己的界面（深色玻璃卡 + 品牌红）
```

## 功能清单

| Feature | 作用 |
|---|---|
| `VideoClean` | 视频无水印（实证定版） |
| `WatermarkKiller` | 水印合成器拦截——反编译 TikTok 47.9.3 定位的结果 |
| `DownloadAddrFix` | 下载地址修正，替换协议对象里的 URL List（47.9.3 反编译实证） |
| `SaveOverride` | 兜底：带水印的写进相册后，用干净源覆盖同一行 |
| `ImageWmSwap` | 图集（照片）无水印 |
| `AllowDownload` | 作者关闭「允许保存」时强制放出下载按钮 |
| `ExtraAssets` | 附带保存视频封面 + 作者头像 |
| `CommentImages` | 评论区图片缓存 |
| `PhotoViewer` | 点开评论图时右上角出现「保存评论图」 |
| `SharePanel` | 原生分享面板注入「存封面 / 存头像 / 下载 / 音乐 / 更多」 |
| `ShareExtras` | 分享面板动作实现：下载无水印视频 / 音乐 / 信息 / 插眼 / 诊断 / 设置 |
| `Purify` | 页面净化：按资源 id 隐藏指定 UI |
| `SimRegion` | SIM / 地区伪装 |
| `RegionPresets` | 地区预设（与 SIM 伪装配套） |
| `AwemeTracker` | 当前作品跟踪 |
| `NetCapture` | 抓 TikTok 请求的 CDN 地址 |
| `UiKit` | 模块自己的二级弹窗（深色玻璃卡） |
| `Icons` | 分享面板矢量图标，Canvas 直绘不走资源 |

## 构建

依赖 Android SDK：`build-tools;36.0.0` + `platforms;android-34`，以及 JDK（`javac`）。

```bash
cd dl2
# 需要 signing.properties（不入库）
#   STORE_FILE=../keystore/aplm.jks
#   STORE_PASS=…
#   KEY_ALIAS=…
#   KEY_PASS=…
./build.sh          # 产物 out/aplm-dl2-v2.6.9.apk
```

`build.sh` 里 SDK 路径写死 `/opt/android-sdk`（与根目录的 v1 一致）。
CI 上需要先 `ln -sfn $ANDROID_SDK_ROOT /opt/android-sdk`。

⚠️ **签名材料绝不入库**：`keystore/`、`*.jks`、`signing.properties` 都在根 `.gitignore` 里。
丢了就无法给已装机的版本出兼容更新，只能让用户卸载重装——务必离线另存一份。

## 已知

- 本目录**没有 GitHub Actions 工作流**（仓库里的 `build.yml` 只构建根目录的 v1）。
  想让它也进 CI，需要另加一个 `dl2/build.yml` 并把 keystore 放进 secrets。
- 反编译依据来自 TikTok **47.9.3**（versionCode 2024709030），
  手机上的实机版本可能是别的号段，类名与资源 id 需按实际版本核对。
