# aplm-dl

**TikTok 无水印 / 实况(Live Photo) 保存** —— LSPosed / Xposed 模块。

在 TikTok 进程内 Hook 已解密的 API 响应，直接拿到无水印播放地址与实况配对，
本地合成 Motion Photo 存入相册。**免 Cookie、免签名逆向、支持实况。**

## 仓库里有两个产品

同一个目标的两代实现，包名不同，**可以同时装在手机上互不覆盖**。

| | 根目录（本页） | [`dl2/`](dl2/) 「墨存」 |
|---|---|---|
| 包名 | `com.aplm123.dl` | `com.aplm123.dl2` |
| 版本 | v6.8 | v2.6.8 |
| 代码量 | 84 文件 / 21,344 行 | 28 文件 / 5,118 行 |
| 架构 | 单类大杂烩（`AwemeHook` 一处坏全盘崩） | `core/ + feature/ + ui/`，18 个 Feature 逐个兜异常 |
| 依赖 | dexkit + kotlin-stdlib + 6 个 androidx AAR | **只有 xposed-api-82.jar** |

`dl2` 是重构线，也是手机上实际在用的那条 —— 它把每个功能做成自治的 `Feature`，
坏了只影响自己；还多出 `SimRegion`（SIM 地区伪装）与 `WatermarkKiller`（水印合成器拦截）。
根目录这条线功能更全（30 个净化/伪装开关、30 国预设、完整诊断），但故障隔离差。
两条线的详细差异见 [`dl2/README.md`](dl2/README.md)。

## 支持宿主

| 宿主 | 包名 | 状态 |
|------|------|------|
| TikTok | `com.zhiliaoapp.musically` | ✅ 视频 / 图集 |
| TikTok 分支 | `com.ss.android.ugc.trill` | ✅ 同上 |

X（Twitter）**只由 `dl2/` 线支持**（同一个包 `com.aplm123.dl2`，按宿主族分流），
见 [`dl2/README.md`](dl2/README.md) 与 [`docs/x-download.md`](docs/x-download.md)。

本目录（v1）作用域只声明这两个包（`res/values/arrays.xml`）。注入进别的进程只会让诊断日志
混在一起，分不清是哪个宿主的问题。

## 用法

LSPosed 里启用模块并勾选 TikTok → **强停 TikTok 再打开**（模块代码只在宿主进程
启动时注入）。刷到想存的作品：

- **长按分享** → 面板底部出现一排圆形按钮：下载音乐 / 下载视频 / 视频信息 /
  模块设置 / 视频插眼 / 插眼列表 / 画质诊断
  （这排按钮可在「模块设置 → 分享面板」里关掉，关掉后就是原生面板）
- **原生「下载 / Save video / 保存至相册」按钮已被接管** —— 外观文字位置不变，
  点它即下载无水印版本
- 视频下载：右侧悬浮球显示红弧进度与百分比（不弹卡片）
- 多图作品：先弹「选择照片」，选哪张下哪张
- **独立 App**（桌面图标 / 模块列表进入）是设置与状态面板：主开关、画质、
  运行状态网格、诊断摘要，以及「更多设置」里按分组折叠的 30 个开关
  （信息流净化 17 / 页面净化 5 / 地区伪装 5 / 界面 3）。改完即通过广播同步到
  宿主进程，净化项在下一帧布局生效、全屏类下次进页面生效，不需要重启宿主。
  「地区伪装」组顶部另有两个取值入口：**伪装地区**（30 国预设，语言 / 时区 /
  代表城市坐标一起对齐）与**伪装机型**（8 个机型指纹）。选地区会把地区 / 语言 /
  时区三个开关一并打开，位置模拟只写好坐标、开关留给用户自己决定。

产物位置：视频 `Movies/aplm-dl/`、图片 `Pictures/aplm-dl/`、音乐 `Music/aplm-dl/`、
诊断日志 `Download/aplm-dl/`。

## 实现要点

**取当前作品。** hook Aweme 的 getter，把见过的作品按 `videoId` 存进 LRU 缓存
（16 条），同时记住"最后被触碰的那条"。打开分享面板时当前作品的 getter 必然刚
跑过（面板要渲染它的数据），所以一律优先取它。

**为什么不优先用播放器的 `videoId`**：播放器方法名被 R8 混淆，只能按"参数值的
形状"识别（`videoId` 恒为 `v` + 31 位字母数字），而这条路会 hook 到所有带 String
参的方法 —— 预加载下一条时宿主也会调 `setVideoID`，于是拿到的常是下一条。
真机印证：图片对、视频错。

**取址不靠字段名。** `Video` 的字段被混淆（`video.a` / `video.O` …），
`playAddr` 这类名字根本不存在。改由 `UrlFinder` 按类型（`*UrlModel`）+
URL 内容特征 + `urlKey` 画质打分选取。TikTok 的 `downloadAddr` 带水印而
`playAddr` 不带，故取址时不回落 `downloadAddr`。

**图集字段是嵌套的。** 顶层没有 `images`，实际在
`aweme.photoModeImageInfo.imageList`（`PhotoModeImageUrlModel`）。
`awemeType == 150` 是 photo mode，但不写死这个值做判断 —— 版本相关常量
正是别的项目锁死某版本、其他版本静默失效的原因。

**注入按钮的质感与原生一致。** 运行时把原生图标 View `draw(Canvas)` 成 Bitmap
量出尺寸/字号/描边色（原生图标是自定义 View，取不到 Drawable），我们的按钮
一律自绘固定图标 + 实测色 —— 复用原生图标会导致"有原生下载按钮时一致、
没有时变深"。

**跨 ClassLoader 的坑。** 宿主的 `ConstraintLayout` 由宿主 ClassLoader 加载，
模块代码里的同名引用解析到模块自带的那个，`instanceof` 恒 false。判类型一律
遍历 superclass 链比对 `getName()` 字符串。

**Dialog 里的 View 拿不到 Activity。** 分享面板是 Dialog，其 View 的 context 是
`ContextThemeWrapper`，`ctx instanceof Activity` 为 false —— 凡需要 Activity 的
地方（挂悬浮球、弹选择框）必须沿 ContextWrapper 链解析。

**注入代码全程 try/catch。** 它跑在宿主进程，一个未捕获异常会让宿主崩，
用户会认为是宿主的问题，而且不留线索。

**包可见性会静默吃掉宿主检测。** `targetSdk` ≥ 30 之后，清单里没有
`<queries>` 时 `getPackageInfo()` 查别的包直接抛 `NameNotFoundException` ——
`PlatformRegistry.installedHosts()` 于是恒返回空，首页永远红着「未检测到宿主」，
`getLaunchIntentForPackage()` 也恒为 null。清单里那段 `<queries>` 必须与
`Hosts.ALL` 保持同步，加宿主时漏改这里，新宿主在 App 侧就是"不存在"。

**开关跨不了进程。** hook 跑在宿主进程，独立 App 在另一个进程，两边各自持有
同名 `aplm_dl_cfg` —— **同名但是两个物理文件**。所以哪怕键名改成一致，App 里拨的
开关宿主照样读不到（v6.5 之前「面板按钮」拨了等于没拨，就是因为它读的一直是
App 那份副本）。通道见 `ConfigBus`：App 那份是**真相**，宿主那份是**副本**；
改完用显式广播推全量（`CFG_APPLY`），宿主每次启动反向拉一次（`CFG_SYNC`），
于是"退掉 TikTok 改设置再打开"这种最常见的路径也不会用上旧值。
收到的一方只落盘、**不回推** —— 这是避免两条广播互相当球踢的唯一约束。

## 环境

- Android 8.0+
- LSPosed（或 LSPatch 免 Root）
- 模块作用域勾选 TikTok

## 构建

```bash
# 依赖：Android SDK build-tools 34、JDK 17、libs/xposed-api-82.jar
./build.sh            # 产物 out/aplm-dl-v<版本>.apk，含空 jar 拦截 + dex 依赖闭包校验
```

xposed-api 只进 `javac -classpath` 与 `d8 --lib`（compileOnly），运行时由框架提供，
不打进 dex。

## 诊断

长按圆形按钮 → 运行诊断（居中悬浮卡），同时落盘
`Download/aplm-dl/diag-<宿主>-<时间>.txt`。报告含：宿主与版本、Hook 状态、
当前作品判据、分享面板/接管原生下载计数、面板观测记录、命中面板子树、
作品字段转储。排查以它为准，不靠猜。

**独立 App 首页也有一份诊断摘要**（v6.4 起）：运行状态网格 + 可展开的诊断报告，
能一键复制成纯文本发给维护者。但要注意口径 —— 独立 App 与宿主是两个进程，
`hook 命中 / 接管状态 / 地址来源` 这些只存在于宿主进程内，首页读不到，
摘要里会明确标注"回宿主长按查看"。首页能给的恰好是最常缺失的那几项：
模块版本、宿主版本、当前配置、插眼条数、日志目录。

## 声明

仅学习研究用途，尊重创作者版权，勿商用或未经授权传播。
