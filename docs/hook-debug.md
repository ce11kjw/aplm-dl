# Hook 静默失效排查流程

适用：模块装上了、日志里也没报错，但某个功能「看起来没生效」（按钮不出现、开关拨了没反应、点击无日志）。

以 X 12.52「显示下载项」失效（2026-12-18）为样本整理。**先按顺序走完 1→5，再改代码**，不要一上来就加 hook。

---

## 0. 先分清两类失效

| 类型 | 表现 | 排查方向 |
|---|---|---|
| **hook 没装上** | 日志有「xxx 没装上 / 不认识」 | 类名/方法名被 R8 重排，按签名找新类 |
| **hook 装上了但不生效** | 日志有「已装 / 已接管」，功能仍不对 | 挂错对象（接口/抽象方法）、条件链缺一环、走了别的入口 |

本文主要解决第二类。

---

## 1. 确认 hook 是否真的被调用

先看日志里有没有 **命中计数**（如 `forceDownloadable` / `placementForced` / `unlocked` / `captured`）。
- 计数一直是 0 → hook 装上了但方法没被调到，或调的不是这个方法（见 2、3）。
- 计数在涨但界面没变化 → 条件链或数据流向还有别的门槛（见 4）。

## 2. 检查目标是不是「有方法体的实现」（最容易踩）

> **ART 的 `invoke-interface` 会分发到实现类（或接口 default 方法）的 ArtMethod。**
> 如果 hook 的是**接口上的抽象方法**（`access_flags` 含 `ACC_INTERFACE`，且该方法 `code_off == 0`），
> 这个 hook 永远不会触发，且 `hookAllMethods` 不会报错。

对每个 hook 目标（类名 + 方法名）查 dex：

```python
# dex class_def_item: access_flags 在 class_idx 后 4 字节
#   0x200 = ACC_INTERFACE, 0x400 = ACC_ABSTRACT
# class_data_item 里每个 method 的 code_off：0 表示没有方法体
flags & 0x200  → 是接口，看实现类（如 FeatureSwitchesRepositoryImpl）
method.code_off == 0 → 抽象方法，hook 无效
```

可直接用仓库里的 `tools/hookaudit.py`：

```bash
python tools/hookaudit.py <dex目录> \
  com/x/featureswitches/FeatureSwitchesRepository:getBoolean,getString \
  com/x/featureswitches/FeatureSwitchesRepositoryImpl:getBoolean,getString
```

输出 `NO-BODY` 的就是挂了也没用的点。处理方式：
- 找实现类（`implements` 该接口的类，通常 `XxxImpl`），hook 实现类的方法；
- 候选里同时保留接口，但跳过 `Modifier.isAbstract(m.getModifiers())` 的方法。

**注意**：接口里的 **default 方法**（Kotlin 带方法体的接口方法）有 code，hook 它是有效的（例：12.52 的 `com.x.network.y#a`）。所以要看的是「有没有方法体」，不是「是不是接口」。

## 3. 确认调用链没被绕过

- 用完整 invoke opcode 扫调用方：`0x6e-0x72` **和** `0x74-0x78`（`/range` 变体，容易漏）。
- 看调用方是 `invoke-virtual` 还是 `invoke-interface`；`invoke-interface` 指向接口方法时，实际执行的是实现类的方法。
- 检查方法是否被 R8 内联：目标方法在调用点直接出现 `invoke` 才算没被内联；若调用点只有字段读写（`iget`/`iput`），说明调用方直接读了字段，要改 hook 字段所在的类/序列化器。
- 检查是否有第二个入口（例如 X 的视频页入口 12.51 在 `r0#h`、12.52 在 `r0#i`，同一角色不同版本字母不同 → 按**参数签名**匹配而不是按方法名）。

## 4. 确认显示/生效的完整条件链

UI 上「一项出不出来」往往是多个条件的与（AND），只改一个不够。以 12.52「下载视频」菜单项为例：

```
n4.m(lb) 里 eb.DownloadVideo 的条件：
  lb.f == true                       ← r0#H 构造 lb 时写死 true
  lb.e != null                       ← 当前播放条目有媒体
  lb.e.h() == true                   ← x4.h() 返回字段 j（isDownloadable）
  lb.g == l0.List                    ← r0.K，读特性开关 subscriptions_video_download_placement
```

逐条反编译核对，把每条对应的 hook 点列出来，一个都不能漏。
特性开关在 `FeatureSwitchesRepository.getString(key, default)`：默认值也要看（是 `l0.List.getKey()` 即 `"list"`），
如果服务端下发 `appbar_icon`，列表里就不会出现——这就是为什么还要强制 `getString` 返回 `"list"`。

## 5. 改完的验证点

1. `javac` 编译通过（JDK21 + android.jar + xposed-api）。
2. 日志里能看到新加的「已装」日志和计数在涨（例：`下载项位置已强制为 list（...FeatureSwitchesRepositoryImpl）`）。
3. 真机点一遍主路径，看界面与日志同时符合预期。

---

## 本次案例复盘（FeatureSwitchesRepository）

**现象**：3.1.4 加了「强制 `subscriptions_video_download_placement` 返回 list」+「强制 `isDownloadable=true`」，装上后视频 tab 菜单仍无「下载视频」。

**定位**：
```
com.x.featureswitches.FeatureSwitchesRepository     access_flags=0x601  → INTERFACE
  getBoolean(String,Z)  code_off=0  → 无方法体
  getString(String,String) code_off=0 → 无方法体
com.x.featureswitches.FeatureSwitchesRepositoryImpl access_flags=0x11   → final class
  getBoolean / getString 均有方法体
```
`invoke-interface FeatureSwitchesRepository.getString` 实际执行 `Impl.getString` 的 ArtMethod，hook 接口无效。
同一个坑还影响更早的 ⑦「带水印下载开关强制关闭」（`getBoolean("subscriptions_watermarked_video_download_enabled")`）——它此前也一直是空挂，只是 X 的下载刚好被 `media.download.d#c` 的接管兜住了，没暴露。

**修复（3.1.5）**：两处 hook 都改为挂 `FeatureSwitchesRepositoryImpl`（接口保留为候选，跳过 abstract 方法）。

---

## 全量审计结果（2026-12-18，X 12.50/12.51/12.52，TikTok 47.9.3/48.1.4/48.2.4/48.3.2）

| 目标 | 形态 | 结论 |
|---|---|---|
| `FeatureSwitchesRepository` | 接口，getBoolean/getString 无方法体 | ❌ 曾空挂 → 已改挂 `Impl` |
| `FeatureSwitchesRepositoryImpl` | final class，方法有体 | ✅ 三版一致 |
| `com.x.network.x`(12.50/12.51) / `com.x.network.y`(12.52) | 接口，`a(...)` 是 default 方法（有体） | ✅ 有效；实现类 `com.x.network.g` 不覆写 `a` |
| `com.x.models.v4/w4`、`x4/y4`、`i0/h0`、`b0/a0`、`r0/k0`、`media.download.d/e`、`deeplink.b`、`media.u`、`speedhold.p`、`largescreen.r`、`promoted.o0`、`u1` | 均为 class（含 abstract class 的 static 方法，有体） | ✅ 有效 |
| `com.x.premium.upsell.w#a` / `upsell.y#a` | 12.50 在 w；12.51/12.52 换到 y（同为 `a(s,String)`） | ✅ 3.1.6 起双候选按签名匹配 |
| TikTok `AwemeStatus` / `Aweme` / `AwemeACLShare` / `Comment` / `PhotoModeImageInfo` / `Video` / `ConvertHelper` / `Watermark*` 等 | 均为 class，目标方法有体（48.1.4 同） | ✅ 有效 |
| `Aweme#getAwemeId`（AwemeTracker 探针） | 两版均不存在 | ✅ 3.1.6 改为 `getAid` |
| `WaterMarkComposer` / `WaterMarkComposerV2` | 48.x 均不存在（47.7.3 才有） | ✅ 3.1.6 补 `WaterMarkBuilder`（旧候选保留） |
| `X.0wlE/0Qub/0M0i/0HnX/1DbO`（saveAction `enable()`） | 47.9.3→`0HnX`，48.1.4→`0M0i`，48.2.4→`0Qub`，48.3.2→`0wlE`，48.3.3→`1DbO`（各版本唯一有 `enable()`） | ✅ 双条件匹配安全：其余同名类在各版本里分别是枚举 / lambda(`invoke`) / 其他业务类，均无 `enable()`；`1DbO` 追加在末尾，旧版先命中旧候选 |

**审计命令**（把五套 dex 目录都跑一遍）：

```bash
python tools/hookaudit.py C:/Users/RedmiG/WorkBuddy/2026-12-11-02-05-58/.tmp/latest/x1252 \
  com/x/featureswitches/FeatureSwitchesRepository:getBoolean,getString ...
```

---

## 新增 hook 前的检查清单

- [ ] 目标类是 class 还是 interface？接口方法有没有 body？无 body 就找实现类
- [ ] 目标方法有 `code_off`（非 abstract）
- [ ] 调用方是 invoke-interface / invoke-virtual？实现类有没有覆写该方法？
- [ ] 方法名/类名是否每版重排？用「参数签名 + 结构特征」做候选匹配，别写死单个名字
- [ ] 版本候选按顺序试，找不到就跳过（不要抛异常中断整个 install）
- [ ] 是否还有第二个入口（不同版本方法字母不同，例如 `r0#h` / `r0#i`）
- [ ] 显示类功能：把 AND 条件逐条列出来，每条都有对应 hook
- [ ] 加日志：装上时打「已装」，命中时计数；真机看计数是否在涨
