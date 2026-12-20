# 墨存 UI 复盘：Stringers 动效参数 & 风格底线对照（2026-12-20）

> 对照对象：墨存 4.1.0 的 `dl2/src/com/aplm123/dl2/ui/{Tokens,Art,Widgets,Icons,MainActivity}.java`
> 参考来源：`komako-workshop/stringers`（MIT）—— `references/craft-floor.md`、`design-md/linear/DESIGN.md`、`design-md/vercel/DESIGN.md`、stringers.io 动效源码 5 份。
> 说明：4.0/4.1 的暗色仪表盘方向是用户给的参考图明确要求的，craft-floor 的「Lazy defaults」允许被用户 brief 覆盖；**Hard bans（嵌套卡片等）不可覆盖**。

---

## Part B · 动效源码实测参数与移植评估

拉取的源码（`https://stringers.io/motion/code/swiftui/<slug>.swift`，均 SwiftUI 单文件；Expo 版同 slug `.tsx`）：

| slug | 类别 | 体积 | 对应我们的哪处 |
|---|---|---|---|
| `motion-blur-rolling-counter` | kinetic_typography | 20.2 KB | Hero 大数字 / 历史计数 |
| `elastic-quantity-stepper` | controls_nav | 28.6 KB | 开关 / 步进按压弹簧（无独立 toggle 动效，取其键帽弹簧） |
| `multi-detent-spring-sheet` | menus_sheets | 41.2 KB | 底部弹层下滑关闭 |
| `morphing-search-filter-pill` | gesture_drawer_nav | 20.9 KB | 日志页分段控件 |
| `swipe-to-action-spring-row` | menus_sheets | 40.2 KB | （备选）列表侧滑操作 |

### B1 · 数字滚轮 / 弹性计数

核心是一个**闭式阻尼弹簧**（不是逐帧积分，重定目标时保留位置和速度）：

```
x'' + 2ζω x' + ω²(x − target) = 0
a = ζω, b = ω√(1−ζ²)
u = x0 − target, w = (v0 + a·u)/b
x(t) = target + e^(−a t)(u·cos bt + w·sin bt)
v(t) = e^(−a t)·b(w·cos bt − u·sin bt) − a·dx
```

`motion-blur-rolling-counter` 的真实参数（源码行号）：

| 参数 | 值 | 位置 |
|---|---|---|
| 位数滚动 ω / ζ | `22 / 0.84`，初速冲量 `−sign·3.7` | L133 |
| 长距离行程自适应 | `ω = 18.6 − min(dist,8)·0.48`，`ζ = 0.73 + min(dist,8)·0.015` | L81-82 |
| 各位错峰（千→个） | `delay = 0.035 + [0.112, 0.074, 0.036, 0.0]` | L130 |
| 拖动跟踪（防多位环） | `ω = 40, ζ = 0.91`，位置限幅 ±4 圈 | L123-124 |
| 整体抬升反馈 | `ω = 21, ζ = 0.58`，冲量 `∓1.65` | L136 |
| 按键按下 / 松开 | `ω = 42, ζ = 0.76` 冲击；回弹 `ω = 29, ζ = 0.57` | L140-141, 147 |
| 静止判据 | `|dx| < 0.00015 && |v| < 0.003`；`a·t > 1.25` 直接归位 | L46, 50 |

`elastic-quantity-stepper` 的键帽弹簧：按下 `ω 24 / ζ 0.79`，松开 `ω 23 / ζ 0.50`（欠阻尼回弹）；`a·age > 6.5` 归位（L46-69）。

**移植到墨存**：
- 纯 Java 闭式弹簧约 35 行（`Spring {x,v,ω,ζ; sample(t); aim(goal,t,ω,ζ,impulse)}`），不需要 androidx；用 `ValueAnimator` 的 0→1 线性时钟或 `Choreographer` 采样，`reducedMotion` 时直接落终值。
- 落到 Hero 大数字：把现在「整数字 ValueAnimator 计数」换成 `OdometerView`（每位一列，Canvas 垂直位移 + 按速度调 alpha 模拟运动模糊；API 31 以下不做真模糊）。
- 或先只换弹簧曲线（`ω 22, ζ 0.84`）替换 `DecelerateInterpolator`，成本最低、观感立刻「有物理感」。**推荐先做这一步。**

### B2 · 多档位弹簧抽屉（当前弹层下滑关闭的直接升级）

| 机制 | 参数 | 源码位置 |
|---|---|---|
| 档位 | peek 109 / middle 235 / full 312（相对高度） | L55-62 |
| 橡皮筋越界 | `k = 1/(1 + |excess|/12)`，`h = limit + excess·k`，速度同步 `v·k²` | L85-88 |
| 飞行弹簧 ω | peek 15 / 其他 17 | L95 |
| 阻尼 ζ | `|Δ|<24 → 0.86`，否则 `0.625~0.65`；甩速修正 `+0.14·ramp(580,1300,|v|)`；跨档修正 `+0.09·ramp(125,190,|Δ|)` | L97-100 |
| 收尾静默 | `u = unit((t−0.62)/0.18)`，`0.62s` 后 0.18s 内淡出残余 | L106-108 |
| 松手选档 | `stop = nearest(h + v·0.145)`（速度投影 145ms）；速度上限 `160 + |Δ|·12` | L284-290 |
| 拖拽速度钳位 | ±1850 pt/s；位移阈值 3pt 才算拖动 | L275-277 |
| 手势预设 Pull | open 0.27s/57pt、expand 0.245s/34pt、close 0.285s/82pt；预紧力 ±4~4.5pt | L158-160 |

**移植到墨存**（`Widgets.dragDismiss`）：
- 现在：`dy > 高度·18%` 硬阈值 + 固定 150ms `Decelerate`。
- 换成：(1) `VelocityTracker` 取松手速度；(2) 目标位 `h + v·0.145` 决定收/回；(3) 回弹用闭式弹簧 `ω 17, ζ 0.8`（跨档时 0.65）；(4) 上拖越界加橡皮筋 `k = 1/(1+excess/12)`；(5) 可选双档（区域弹层：半屏/全屏）。
- 估值：改 `dragDismiss` + 新增 `Spring` 工具类，约 120 行，API 零依赖，**P0 推荐**。

### B3 · 胶囊分段控件（日志页 TikTok / X）

| 参数 | 值 | 位置 |
|---|---|---|
| SpringAxis 默认 | `w = 21, z = 0.775` | L44 |
| 选项卡滑动 | `speed 20, damping 0.74`，重定目标保留速度 | L200 |
| 拖拽判定 | `x + velocity·0.075 > 0.5` 换目标 | L181 |
| 速度归一 | `v = clamp(g.velocity.width / distance, ±8)`，distance 134/222 | L167-168 |
| 拖拽边界阻力 | `pos = unit(raw) + 0.035·tanh(edge·4)` | L170-172 |
| 按压压力弹簧 | 按下 `speed 36`→1，松手 `speed 29, ζ 0.66`→0 | L102-104, 198 |
| 分段切换初速 | `Start(x:0, v:±0.45)` | L108-111 |

**移植到墨存**：把 `paintSeg` 的 0.9→1 缩放换成真正的「滑动胶囊」——容器里放一枚指示块，`translationX` 用 SpringAxis(`w 20, z 0.74`)，支持左右滑。中等成本，P2。

### B4 · 没有独立「弹簧开关」动效

索引里 `controls_nav` 只有 `elastic-quantity-stepper` 和 `spring-star-rating-micro-pop`，无 toggle。可复用的按压物理：
- 按下：`ω 24, ζ 0.79`（快速压入不弹过头）
- 松开：`ω 23, ζ 0.50`（欠阻尼回弹，正是「弹簧开关」的手感）
- 弹层 UI 装饰的 SwiftUI 写法可换算：`animation(.spring(response: r, dampingFraction: ζ))` → `ω ≈ 2π / r`。实测值：`r0.38/ζ0.86 → ω16.5`、`r0.32/ζ0.77 → ω19.6`、`r0.28/ζ0.72 → ω22.4`、`r0.25/ζ0.80 → ω25.1`。

---

## Part C · 风格复盘

### C1 · craft-floor.md 的关键约束

- **Verify**：Token 集中；触控 ≥48dp(Android)；正文与次文字对比度 ≥4.5:1，大字号/图标 ≥3:1；一套图标、禁 emoji；真实空/载态；文案克制。
- **Hard ban（不可被 brief 覆盖）**：嵌套卡片（卡中卡）；亮色饱和底上白字 <17pt；皇冠/钻石/星光「Pro」套路；假倒计时/假评分/隐藏价格。
- **Lazy defaults（除非 brief / DESIGN.md 明确要求）**：通用蓝紫渐变；**每行都放彩色圆角图标块**；整屏都是同款图标+标题+副标题卡片；**装饰性进度环/迷你趋势图/Hero 指标盒代替真实内容**；渐变文字或磨砂玻璃当装饰；**所有容器/胶囊/按钮同一个圆角**；每个标题上方叠一个 kicker 小标签。

### C2 · Linear / Vercel 的核心规则（摘）

| 维度 | Linear (`linear/DESIGN.md`) | Vercel (`vercel/DESIGN.md`) |
|---|---|---|
| 底色 | warm near-black `#0E0E10`，禁纯黑纯白 | 纯黑 `#000` + `#EDEDED` 文字 |
| 强调色 | 每屏最多 2 处；语义色只做 ≤14pt 状态点 | 颜色=状态；每屏只允许 **1 处光** |
| 光晕 | 明确反对大面积渐变/发光 | 「大范围模糊光在纯黑上会变成脏紫雾」，要 1px 激光不要雾 |
| 字重 | CJK 标题 **≤26pt 且 500**，不要 600+；大数字 40–44 medium、等宽数字；每屏只有 1 个大数字 | 标题 28–34/600 tracking −0.8~−1.2；数字 tabular；**中文绝不进 Mono** |
| 结构 | 「结构靠留白被感知，不靠画出来」：22pt 留白 + 小分组头，**不要整条灰带** | 1px 网格线 + 四角十字；KV 网格；状态徽章同色 12% 底 |
| 圆角 | chip 6 / 行图标 7 / 面板 14 / tabbar 胶囊 | 控件 6 / 面板 12 / 全屏 sheet 16；**不要堆叠圆角 >16 的胶囊卡** |
| 色彩克制 | 分级符号不滥用；无每行 sparkline | 亮色 ≤1 处/屏；禁止用状态色做装饰 |

### C3 · 逐项对照：墨存 4.1 现状

| 维度 | 4.1 现状 | 对照规则 | 判定 | 建议 |
|---|---|---|---|---|
| Token 完整性 | `Tokens` 有 颜色/圆角/动效时长；**字号(14.5/13.5/11.5…)与间距全是 View 里的魔法数**；letterSpacing 0.08/0.14 散落 | Token discipline（craft-floor #2）、DESIGN.md 含 type scale + spacing | ⚠️ 部分 | 新增 `T_*` 字号阶（11/12/13/15/21/36）与 `S_*` 间距(4/8/12/16/20/24)，`Tokens.type()` 或 `Type` 工具 |
| 圆角分级 | 卡片 22 / tile 16 / 控件 12 / 胶囊 999 / sheet 28 | 不要全同圆角 | ✅ 达标 | 保持 |
| 嵌套卡片 | 日志页：终端面板 `LOG_BG` 圆角 16 + 描边，嵌在 `card()`（圆角 22）里 | **Hard ban：卡中卡** | ❌ 违规 | 二选一：把终端面板做成独立 `card()`；或删内层圆角/描边，改通栏 + 顶部细线 |
| 每行彩色徽章 | 每个开关行、每个设置行、相册设备卡都是 38dp 彩色圆角徽章（5 色轮转） | Lazy default：每行都放彩色图标块 | ⚠️ 越界（参考图只给了 4 张指标卡上色徽章） | 开关行保留（有价值）；设置行改单色 `FAINT` 或去掉徽章；或全部只用 accent 一个色 |
| 装饰色数量 | BLUE/AMBER/VIOLET/ROSE 四处装饰 + 5 套可选主题色 | 强调色每屏 ≤2 处；不用状态色做装饰 | ⚠️ 偏多 | 装饰色收敛到「宿主胶囊状态点」+「当前选中」，列表行统一用 accent 或灰 |
| Hero 指标 + 圆环 | 大数字「已开启 8/12」+ 圆环=真实进度（4.1 已改）；但**每个 tab 顶部都常驻**，日志/设置页也顶着一个大数字 | 每屏一个「签名时刻」，不是每屏都堆 | ⚠️ 可接受但过重 | 日志/设置页收起为一行紧凑状态条；或滚动时 Hero 收拢（top app bar 化） |
| 光晕 Aura | 3 团（翠绿/星蓝/琥珀）径向光，alpha 0.08–0.20 | Linear 禁大光晕；Vercel「1 处光、激光不是雾」 | ⚠️ 偏多 | 收敛到 1 团（右上翠绿，alpha ≤0.14），删星蓝/琥珀；或改成 Vercel 式 1px 渐变「光束」在 Hero 顶边 |
| 中英文等宽 | 日志 `logView` 用 `Typeface.MONOSPACE`，正文含大量中文（「日志已清空」「失败」等）；`aplm-dl2.log` 文件名同 | **Mono 只排 ASCII**（Linear、Vercel 均列为 lesson learned） | ❌ 违规 | 日志正文改 `sans-serif`（数字用 tnum），或逐行：纯 ASCII 行 mono、含 CJK 行 sans；文件名保留 mono |
| 字重 | 标题几乎全 `DEFAULT_BOLD`（CJK 粗体在 21sp/14.5sp/13.5sp 普用） | CJK 标题 500、不 600+ | ⚠️ 偏重 | 标题用 `Typeface.create("sans-serif-medium", NORMAL)`；仅大数字、主按钮、选中态用 bold |
| 对比度-深色 | TEXT 15.7–18.4 ✅；DIM 6.8–7.5 ✅；**FAINT `#6c7789` on 卡顶 3.81 / 卡底 4.21 / 底 4.45** ❌；OK/BAD/各彩 6.35–11.5 ✅ | 正文/次文字 ≥4.5:1 | ❌ FAINT | FAINT → `#7c8798`（卡顶 4.74 / 卡底 5.24 / 底 5.54） |
| 对比度-浅色 | TEXT 17.5 ✅ DIM 7.9 ✅ FAINT 4.76–5.02 ✅；**翡翠 `#0b8f62` 4.1 ❌（白字 on 它也 4.1）；OK `#0d9b6c` 3.55 ❌；AMBER `#c97a00` 3.35 ❌；ROSE `#d9436a` 4.23 ❌**；星蓝/紫罗兰/蓝/紫/红 ✅ | 同上 | ❌ 4 处 | 翡翠浅 → `#0a8058`(4.95)；OK 浅 → `#097a54`(5.35)；AMBER 浅 → `#a35f00`(5.01)；ROSE 浅 → `#cf3a60`(4.74) |
| 触控 ≥48dp | 开关 48×28（行 58 兜底 ✅）；**分段项 34 / 自动刷新 chip ~24 / 主题色点 34 / 图标圆钮 40 / 清空 38 / 快捷胶囊 42** | ≥48dp | ❌ 6 处 | minHeight 一律 48，或给 `TouchDelegate` 扩热区；chip 用外层 FrameLayout 包 48dp 热区 |
| 文案 | 说明文案 1–2 行，紧凑；空态三步引导 ✅ | 文案克制、真实空态 | ✅ | 保持 |
| 图标 | 单套 Canvas 线性 1.75 描边、无 emoji | 同一套图标族 | ✅ | 保持 |
| 无障碍 | 开关/tab/按钮有 contentDescription；日志长按复制有描述 | — | ✅ 基本 | 补：分段控件、主题色点已有；快捷胶囊加 `contentDescription` |

### C4 · 修复优先级

| 级别 | 项 | 改动点 | 预估 |
|---|---|---|---|
| **P0** | 嵌套卡片（日志终端面板） | `MainActivity.fillLog` | 20 行 |
| **P0** | 触控 <48dp 六处 | `segItem` / `autoLogChip` / `themeRow` 色点 / `iconBtn` / `clear` / `quickPill` | 30 行 |
| **P0** | 深色 FAINT + 浅色 4 个对比度不达标 | `Tokens.apply` 5 个色值 | 5 行 |
| **P0** | 日志页 Mono 排中文 | `MainActivity.fillLog` 的 `logView` | 10 行 |
| **P0** | 弹层关闭换弹簧 + 速度投影（B2） | `Widgets.dragDismiss` + 新增 `Spring.java` | ~120 行 |
| **P1** | 数字滚动换闭式弹簧（B1） | `MainActivity.animateHeroNumber` | ~40 行 |
| **P1** | 光晕收敛成 1 处 | `Art.Aura.onDraw` | 5 行 |
| **P1** | 字号/间距收进 `Tokens` | 新增常量 + 替换 | 中等 |
| **P1** | 标题改 medium 字重 | `MainActivity` 各处 `DEFAULT_BOLD` | 中等 |
| **P2** | 日志分段控件滑动胶囊（B3） | `fillLog` + `paintSeg` | ~60 行 |
| **P2** | Hero 在日志/设置页收起 | `showPage` | ~50 行 |
| **P2** | 设置行徽章改单色 | `actionRow` 调用处 | 10 行 |
| **P2** | 写一份 `docs/DESIGN.md` 固化墨存设计规范 | 新文档 | — |

---

## 附：闭式弹簧 Java 参考（可直接落进 `ui/Spring.java`）

```java
/** x'' + 2ζωx' + ω²(x−target) = 0 的解析解；重定目标保留位置和速度。 */
public final class Spring {
    private double x0, v0;             // 本段起点（aim 时快照）
    private double target, start, w = 22, z = 0.84;
    public double curX, curV;          // 当前采样结果

    public Spring(double x) { x0 = curX = x; v0 = curV = 0; target = x; }

    /** 在时刻 t 改目标：先把当前段结算到 t，再带着速度换段。 */
    public void aim(double goal, double t, double omega, double damping, double impulse) {
        sample(t);
        x0 = curX; v0 = curV + impulse;
        target = goal; start = t; w = omega; z = damping;
    }

    public double sample(double t) {
        double dt = Math.max(0, t - start);
        double a = w * z;
        if (a * dt > 6.5) { curX = target; curV = 0; return curX; }
        double b = w * Math.sqrt(Math.max(1e-9, 1 - z * z));
        double u = x0 - target;
        double k = (v0 + a * u) / b;
        double c = Math.cos(b * dt), s = Math.sin(b * dt);
        double decay = Math.exp(-a * dt);
        double dx = decay * (u * c + k * s);
        curX = target + dx;
        curV = decay * b * (k * c - u * s) - a * dx;
        return curX;
    }
}
```

`reducedMotion` 时直接 `curX = target`；时钟用 `System.nanoTime()` 或 `ValueAnimator` 的 `getAnimatedFraction` 映射到秒。


（落地时把采样起点 `initX/initV` 存在 `aim()` 里，`sample()` 保持纯函数，避免重入误差；`reducedMotion` 时直接 `x = target`。）
