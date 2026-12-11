# 墨存（aplm-dl2）— `com.aplm123.dl2`

TikTok 无水印下载 + 图集 + SIM 地区伪装，以及 **X（Twitter）视频下载**的 LSPosed 模块。
**v2.7.3（versionCode 273）**。一个 APK 同时服务两类宿主，按「宿主族」分流（见下文）。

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
├── feature/                   18 个 TikTok 功能 + twitter/（X 族），见下表
└── ui/MainActivity.java       模块自己的界面（深色玻璃卡 + 品牌红）
```

## 功能清单

| Feature | 作用 |
|---|---|
| `VideoClean` | 视频无水印（实证定版） |
| `WatermarkKiller` | 水印合成器拦截——反编译 TikTok 47.9.3 定位的结果 |
| `DownloadAddrFix` | 下载地址修正，替换协议对象里的 URL List（47.9.3 反编译实证） |
| `SaveOverride` | 写盘后覆盖：宿主把带水印的写进相册后，用干净源替换同一行 |
| `ImageWmSwap` | 图集（照片）无水印 |
| `AllowDownload` | 强制显示保存按钮：作者关闭「允许保存」时仍然出现 |
| `ExtraAssets` | 附带保存视频封面 + 作者头像 |
| `CommentImages` | 评论图缓存（滑过评论时攒下图片地址） |
| `PhotoViewer` | 评论图保存入口：点开图片时右上角出现「保存评论图」 |
| `SharePanel` | 原生分享面板注入「存封面 / 存头像 / 下载 / 音乐 / 更多」；长按「下载」选画质 |
| `ShareExtras` | 分享面板动作实现：下载无水印视频（含进度通知）/ 音乐 / 信息 / 插眼 / 诊断 / 设置 |
| `Purify` | 页面净化：按资源 id 隐藏指定 UI |
| `SimRegion` | SIM / 地区伪装 |
| `RegionPresets` | 地区预设（与 SIM 伪装配套） |
| `AwemeTracker` | 当前作品跟踪 |
| `NetCapture` | 抓 TikTok 请求的 CDN 地址 |
| `UiKit` | 模块自己的二级弹窗（深色玻璃卡） |
| `Icons` | 分享面板矢量图标，Canvas 直绘不走资源 |
| `Compat`（core） | 宿主版本适配判定：实机验证过的版本数组，独立 App 的宿主卡据此标绿/红 |

## X（Twitter）：把「跳 Premium」改成「直接下载」

同一份 APK，作用域多一个 `com.twitter.android`。入口按族分流：
`Hosts.isX(pkg)` 为真时只注册 `feature/twitter/` 里的功能，
TikTok 的 18 个 Feature 不会在 X 进程里白跑一遍。

| Feature | 作用 |
|---|---|
| `twitter/TwDownload` | 接管下载入口：不弹付费墙、不走带水印链路，自己按最高码率下载 |
| `twitter/TwMedia` | 变体选择：优先借 X 自己的选择器 `u1.D`，退回按值形状取；另有公开 syndication 兜底 |
| `twitter/TwSave` | 自带 `HttpURLConnection` 下载 + MediaStore 落 `Movies/aplm-dl/`（保持零第三方依赖） |

适配版本：X `12.50.0-prod.01`（versionCode `312500001`）。
实证与判据见 [`docs/x-download.md`](../docs/x-download.md)，
主要 hook 点：

| 锚点 | 用途 |
|---|---|
| `com.x.video.tab.k0#g(u3, s1)` | ★ 下载总入口；方法体第一句就是付费判定，前面接管即可 |
| `com.x.video.tab.k0#p(long)` | 详情页/沉浸页把推文 id 解析成 `s1`，顺路把直链备好 |
| `com.x.premium.upsell.w#a(reason, source)` | 任意入口落到付费墙时的兜底下载 |
| `com.x.premiummanagement.paywall.deeplink.b#b(Uri)` | 深链兜底：返回空 List 即不跳转 |
| `com.x.media.download.e#<init>` | 记 `postId` / `mediaId`（诊断 + syndication 兜底） |

产物：`Movies/aplm-dl/x_<postId>_<码率>k.mp4`。

## 构建

依赖 Android SDK：`build-tools;36.0.0` + `platforms;android-34`，以及 JDK（`javac`）。

```bash
cd dl2
# 需要 signing.properties（不入库）
#   STORE_FILE=../keystore/aplm.jks
#   STORE_PASS=…
#   KEY_ALIAS=…
#   KEY_PASS=…
./build.sh          # 产物 out/aplm-dl2-v2.7.3.apk
```

`build.sh` 里 SDK 路径写死 `/opt/android-sdk`（与根目录的 v1 一致）。
CI 上需要先 `ln -sfn $ANDROID_SDK_ROOT /opt/android-sdk`。

⚠️ **签名材料绝不入库**：`keystore/`、`*.jks`、`signing.properties` 都在根 `.gitignore` 里。
丢了就无法给已装机的版本出兼容更新，只能让用户卸载重装——务必离线另存一份。

## 宿主版本适配判定

模块每处 hook 都吃宿主的**混淆名与资源 id**（`X/1Xez`、`qbw/wqm`），
宿主一升级整批换掉，hook 静默失效 —— 界面上只表现为"按钮还在、点了没反应"。
所以 `core/Compat.java` 维护一个明确的适配版本数组：

```java
private static final String[] SUPPORTED = {
        "47.9.3",   // 反编译依据（2024709030）
        "47.7.3",   // 真机验证
        "47.0.3",   // 早期真机
};
```

独立 App 的「宿主」卡里，每个宿主右侧显示 `v<版本>` + `已适配`/`未适配`，
绿色=命中数组、红色=不在其中；卡片底部列出适配范围。

**只有真机跑过主要功能才准进数组** —— 光"看起来能用"不算，
净化项挂掉两个是不报错的，等发现广告回来才知道。

## 日志

落盘位置（首个可写者）：
App 进程 `files/aplm-dl2.log` → 宿主 `getExternalFilesDir()` → `/data/local/tmp/aplm-dl2.log`。
超过 1.5MB 自删重来。

**App 里能直接看日志，不需要 root，也不需要「所有文件访问」。** 宿主进程通过
`LogProvider`（`content://com.aplm123.dl2.logsink`）把日志实时写进 App 自己的私有目录，
App 读自己的文件天然有权限。宿主侧另留一份在自己的 external files 下，
广播通道（`LogBridge`）读的就是那份 —— 比文件新，能拿到最后几百毫秒的行。

⚠️ 别再试图让 App 去读 `/Android/data/<宿主>/`：Android 11+ 把其他应用的
`Android/data` 从文件系统和 SAF 里一起封死，给 MANAGE_EXTERNAL_STORAGE 也没用。

```
12:34:56.789 [I] aplm-dl2/share: 已注入 3 次
12:34:57.012 [W] aplm-dl2/allowdl: ConvertHelper 挂载失败 | NoSuchMethodException: no such method
12:34:57.230 [E] aplm-dl2/store: 配置落盘失败 | IOException: EACCES
    java.io.IOException: EACCES
        at com.aplm123.dl2.core.Store.save(Store.java:132)
```

三条约定：

- **级别固定在行首**（`[I]/[W]/[E]/[V]`）。`grep '\[E\]' x.log` 一次筛全 ——
  旧格式把 `[W]/[E]` 夹在模块名后面，`i` 干脆没有标记，三个级别占三个位置。
- **模块名跟着级别**（`aplm-dl2/<ch>`）。老日志里 `grep aplm-dl2/share` 的习惯不用改。
- **异常一律在尾部** ` | 类型: 消息`，`e`/`w` 落盘时额外附一段堆栈（最多 8 行）。
  logcat 与 XposedBridge 只输出单行，不刷屏。

`[探]` 开头的探针日志不落盘 —— 它是开发期高频输出，写文件只会把日志冲掉。

级别语义：`i` 流程、`w` 可恢复/降级、`e` 功能失效、`v` 需显式开启、`r` 同一 key 每秒一条的限流 info。

## 已知

- 本目录的 CI 是 `.github/workflows/dl2.yml`（产物 `aplm-dl2-apk`）；
  根目录的 `build.yml` 只构建 v1，两者互不影响。
- TikTok 反编译依据来自 **47.9.3**（versionCode 2024709030），
  手机上的实机版本可能是别的号段，类名与资源 id 需按实际版本核对。
- X 反编译依据来自 **12.50.0-prod.01**（versionCode 312500001）；
  X 每版都会换混淆名，换成新版本时先跑一遍日志，看 `feature/twitter` 的
  `入口✓/拦截✓/直链✓/条目✓` 四段状态，缺哪段补哪段。
