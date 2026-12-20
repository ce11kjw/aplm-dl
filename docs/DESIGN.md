# 墨存 · Design Spec（4.2）

> 纯代码 View（无 XML layout、无第三方库）。所有数值来自 `dl2/src/com/aplm123/dl2/ui/Tokens.java`，界面里不再出现散落的 hex / 字号字面量。
> 方向：暗色玻璃仪表盘（用户参考图）+ Stringers `craft-floor` 工艺底线 + Linear/Vercel 的克制规则。

## 1. 原则

1. **一处光**：背景只有右上角一团翠绿光晕（`Art.Aura`），像激光不像雾；其余位置不允许再加发光/大渐变。
2. **结构靠留白**：分组用留白 + 小分组头（`group()`），不用整条灰带。
3. **每屏只有一个大数字**：Hero 的「已开启 X / N」；日志、设置页把 Hero 收起。
4. **颜色只做三件事**：状态点、选中/主操作、图表进度（圆环）。装饰色收敛到宿主胶囊的状态点与开关行徽章。
5. **标题 500、数字 bold**：中文标题用 `Tokens.medium()`（sans-serif-medium），不堆粗黑；大数字用 bold + `tnum`。
6. **Mono 只排 ASCII**：日志正文含中文 → sans + tnum；只有纯 ASCII 文件名用 `MONOSPACE`。
7. **触控 ≥48dp**：所有可点元素热区 ≥ 48×48dp（开关靠整行 58dp 兜底）。
8. **动效读系统设置**：`ANIMATOR_DURATION_SCALE = 0` 时全部瞬时落位（`Widgets.reducedMotion`）。

## 2. 颜色（`Tokens.apply(dark, themeIdx)`）

### 深色（默认）
| 角色 | 值 | 用途 |
|---|---|---|
| BG | `#05070B` | 画布 |
| CARD_TOP → CARD_BOT | `#161B25 → #0C1017` | 玻璃卡片渐变 |
| CARD_STROKE | `#1CFFFFFF` | 卡片 1px 描边 |
| PILL_BG / PILL_STROKE | `#0DFFFFFF` / `#1AFFFFFF` | 次级胶囊 |
| SURFACE / SURFACE2 | `#12161D` / `#171C26` | 弹层、分段底槽 |
| TEXT / DIM / FAINT | `#F1F5FA` / `#98A3B5` / `#7C8798` | 三级文字（FAINT 在卡顶 4.74:1） |
| LINE / TRACK_OFF / THUMB | `#1E2532` / `#242C39` / `#8E98A9` | 分隔 / 关态开关 |
| OK / BAD / WARN | `#34E3A0` / `#FF5C6C` / `#FFB454` | 语义状态（只在点、字、日志着色） |
| 装饰色 | BLUE `#6F9BFF` · AMBER `#FFB454` · VIOLET `#B08CFF` · ROSE `#FF6F91` | 仅开关行徽章 + 终端圆点 |
| GLOW_A | `#2B34E3A0` | 唯一背景光晕 |

### 浅色
BG `#F1F4F9` · CARD `#FFFFFF→#F6F9FD` · TEXT `#0A0E14` · DIM `#48525F` · FAINT `#647082`（5.02:1）· OK `#097A54`（5.35）· BAD `#D92D3A` · WARN `#A35F00`（5.01）· BLUE `#3B66E0` · VIOLET `#7C55E6` · ROSE `#CF3A60`（4.74）。

### 五套强调色（`THEMES`）
| | 深色 accent | 浅色 accent | 浅色对比度（白底） |
|---|---|---|---|
| 翡翠（默认） | `#34E3A0` | `#0A8058` | 4.95 |
| 星蓝 | `#6F9BFF` | `#2D5BD0` | 5.97 |
| 琥珀 | `#FFB454` | `#A85A00` | 5.09 |
| 紫罗兰 | `#B08CFF` | `#6A45D0` | 6.22 |
| 玫红 | `#FF6F91` | `#C2405F` | 5.01 |

规则：主按钮/选中态用 `gradient(accent, accent→black 16%)`；`ON_ACCENT` 为其上的深色字（深色 9.75:1）。

## 3. 字号阶（sp，`Tokens.T_*`）

| Token | 值 | 用途 | 字重 |
|---|---|---|---|
| T_HERO | 36 | Hero 大数字（每屏唯一） | bold + tnum |
| T_H1 | 21 | 顶栏字标 | medium |
| T_H2 | 19 | 地区名 / 设备名 | medium |
| T_H3 | 17 | 弹层标题 | medium |
| T_LEAD | 16 | 徽章大字 | bold |
| T_ROW | 14.5 | 行标题 | medium |
| T_BODY | 13.5 | 卡片小标题 / 引导标题 | medium |
| T_SUB | 12.5 | 说明正文 / 分段项 / 历史内容 | regular |
| T_META | 11.5 | 副标题 / 元信息 / 胶囊文字 | regular |
| T_CAP | 11 | chip / 角标 / 日志正文 | bold / regular |
| T_MICRO | 10.5 | 终端文件名 | mono |

## 4. 间距与圆角

- 间距阶 `S1=4 · S2=8 · S3=12 · S4=16 · S5=20 · S6=24`（dp）。
- 圆角：卡片 22 · tile 16 · 控件 12 · 胶囊 999 · sheet 顶部 28。**不允所有容器同一圆角。**
- 卡片内边距 16；卡片间距 12；分组头 上 14 / 下 8。

## 5. 组件规范

| 组件 | 规则 |
|---|---|
| 玻璃卡片 `card()` | `Widgets.glass`：上亮下暗渐变 + 1px 描边 + 圆角 22；**禁止卡中卡**（终端/日志已是独立卡片） |
| 开关行 | 38dp 彩色徽章（按功能分色）+ medium 标题 + 副文 + 48×28 自绘开关（开=翠绿渐变轨白钮，关=深灰轨灰钮）；**关态降级**：徽章灰、描边淡、标题 DIM |
| 设置行 | 中性徽章（FAINT，不挂彩色）+ medium 标题 + 副文 + chevron；最小高 60 |
| Hero | 大数字 + `/ 总数` + 状态 chip + 进度环（`Art.Ring`，弧长=开启比例）+ 宿主胶囊（Flow 自动换行）+ 三枚快捷胶囊；日志/设置页收起（高度动画 220ms） |
| 底栏 | **悬浮玻璃胶囊**：左右 14dp 边距、底部 `navBar+8dp`、圆角 26、上亮下暗渐变 + 1px 描边 + 16dp 投影；内容从其下方滚过；指示胶囊整条共用一枚，`translationX` 230ms；选中图标 0.82→1 回弹 |
| 分段（日志） | 底槽 SURFACE2 + 滑动指示块（闭式弹簧 ω20/ζ0.74），可左右拖（边界 tanh 阻尼，松手 `x+v·0.075` 判边）；项高 48 |
| 日志终端 | 独立卡片；三色圆点 + mono 文件名；正文 sans 11sp + 按行着色（ERROR/BAD，WARN/AMBER，成功/OK）；**日志永久只保留最新 500 行**（`L.KEEP_LINES=500`，App 副本与宿主副本都按行裁切，绝不整文件删除） |
| 底部弹层 | 圆角 28 顶、玻璃渐变底；拖拽区 26dp；下滑关闭 = 速度投影 `pos+v·0.145` + 闭式弹簧 ω17/ζ0.78（快甩 0.66）+ 上拖橡皮筋；退场 `dismiss()` 150ms |
| 按钮 `Widgets.pill` | 主：翠绿渐变实底 + ON_ACCENT 粗体；次：玻璃胶囊 + 描边；最小高 46，外扩热区 ≥48 |
| 图标 | 统一 `Icons` 24 网格 / 1.75 描边 / 圆头；禁用 emoji |

## 6. 动效参数（`Tokens.DUR_*` + `Spring`）

| 场景 | 参数 |
|---|---|
| 按压反馈 | 按下 0.97（90ms），松手 Overshoot 1.8（190ms） |
| 切页入场 | 子项错峰 `min(i,6)·24ms`，自下 10dp 淡入 200ms |
| 底栏指示 | 230ms Decelerate(1.6)；选中图标回弹 240ms Overshoot(2) |
| Hero 大数字 | 闭式弹簧 ω22 / ζ0.84（重定目标保留速度） |
| 进度环 | 420ms Decelerate(1.4) 到新比例 |
| 分段指示块 | 闭式弹簧 ω20 / ζ0.74 |
| 弹层入场 | alpha+36dp 上浮 240ms Decelerate(1.5) |
| 弹层退场 | 150ms 下滑淡出；拖拽松手走弹簧 ω17 / ζ0.78（\|v\|>580dp/s → ζ0.66），投影阈值 35% |
| 触感 | 开关 / 切 tab / 分段 / 弹层弹出 / 长按复制：`VIRTUAL_KEY`，跟随系统开关 |

## 7. Don'ts

- 不要卡中卡、不要给每一行都挂彩色图标块（开关行例外，设置行用中性）。
- 不要多处发光/大渐变；不要给状态色（OK/BAD/WARN）做装饰。
- 不要 CJK 进 Mono；不要 CJK 标题用 bold 堆粗。
- 不要把正文/次文字压到 4.5:1 以下（改动色值前先算对比度）。
- 不要新增 <48dp 的点击目标；不要绕过 `Tokens` 写裸字面量。
