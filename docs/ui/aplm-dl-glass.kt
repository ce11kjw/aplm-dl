// ⚠️ 本文件在当前工程里**不可直接使用** —— 仅供参考。
//
// aplm-dl 是纯 Java + 手写 build.sh（aapt2/javac/d8）的工程：没有 Gradle、
// 没有 Compose 运行时，界面全部在 Java 里内联构建（见 src/.../ui/app/MainActivity.java）。
// Haze 是 Compose 库，引进来要先引入整套 Compose 工具链，与现有构建方式冲突。
//
// 落地路径：视觉规格（毛玻璃 tint / 棱线 / 圆角档位）照用，实现走 View 侧 ——
// 项目里的 src/com/aplm123/dl/ui/app/GlassKit.java 就是这条路的成品
// （渐变 + 棱线 + 顶边高光图层叠加，API 31+ 才有真 RenderEffect 模糊）。
//
// aplm-dl 柔光玻璃接入层（Haze 2.2.0）
// 依赖：haze（核心）+ haze-blur（模糊）。不需要 haze-blur-materials，样式自己写，省一个依赖且能和设计稿 token 对齐。
//
// build.gradle.kts
//   implementation("dev.chrisbanes.haze:haze:2.2.0")
//   implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
// 三个 artifact 版本必须完全一致；仓库要有 mavenCentral()。

package com.aplm123.dl2.ui.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

/**
 * 设计稿 token → Compose。数值和 aplm-dl_UI设计稿.html 一一对应：
 * 玻璃底 rgba(30,34,41,.62)、模糊 26px、顶部 20% 白描边、圆角 30/24/18。
 */
object GlassTokens {
    val Base = Color(0xFF1E2229)
    val Mint = Color(0xFF7DE3CD)
    val Blue = Color(0xFF7FB2FF)
    val Violet = Color(0xFFB493FF)

    const val TINT_ALPHA = 0.62f   // 玻璃底色不透明度
    const val BLUR_DP = 24f        // 设计稿 26px，压实到 24dp（Android 模糊按 dp 采样）
    val XL = RoundedCornerShape(30.dp)
    val LG = RoundedCornerShape(24.dp)
    val MD = RoundedCornerShape(18.dp)
    val Pill = RoundedCornerShape(percent = 50)

    /** API < 31 没有真模糊，补 8% 底不透明度，让「看不清」的观感接近 */
    fun tintAlpha(): Float = if (Build.VERSION.SDK_INT >= 31) TINT_ALPHA else TINT_ALPHA + 0.08f
}

/**
 * 全局唯一一份 HazeState。放在 Activity/NavHost 那层，千万别在每张卡片里 remember，
 * 否则每张卡都建一套 capture，帧率直接崩。
 */
@Composable
fun rememberGlassState(): HazeState = remember { HazeState() }

/** 玻璃样式：只写 blurRadius + 极轻噪点，去噪点就 noiseFactor(0f)
 *  生产里建议在调用点 `remember { glassStyle() }` 一次 —— 样式不可变、可跨 Composable 共享，
 *  每次重组新建一个会让 Haze 重新解析 style。 */
private fun glassStyle(radius: Float = GlassTokens.BLUR_DP) = HazeBlurStyle {
    blurRadius(radius.dp)
    noiseFactor(0.06f)   // 一点点噪点能压住色带，0.15 会有脏感
}

/**
 * 通用玻璃面。
 *
 * 顺序很重要：clip → hazeBlur → 叠 tint → 描边。
 * 先 clip 才能让模糊被圆角裁掉；tint 必须在 hazeBlur 之后，
 * 否则 62% 的底色会把模糊结果盖死（这就是很多「Haze 没效果」的真实原因）。
 */
fun Modifier.glassSurface(
    state: HazeState,
    shape: RoundedCornerShape = GlassTokens.LG,
    tintAlpha: Float = GlassTokens.tintAlpha(),
    blurRadius: Float = GlassTokens.BLUR_DP,
): Modifier = this
    .clip(shape)
    .hazeBlur(
        input = HazeInput.Sources(state),
        style = glassStyle(blurRadius),
    )
    .background(GlassTokens.Base.copy(alpha = tintAlpha), shape)
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.20f),   // 顶部高光
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.04f),
            ),
        ),
        shape = shape,
    )

/**
 * 悬浮胶囊导航。压在列表上、不占独立色带 —— 所以它是 Box 里排在内容之后的兄弟节点。
 *
 * 用法：
 *   Box(Modifier.fillMaxSize()) {
 *       Wallpaper()
 *       LazyColumn(Modifier.hazeSource(hazeState)) { ... }   // 源必须在滚动容器上
 *       GlassNavBar(hazeState, Modifier.align(Alignment.BottomCenter)) {
 *           NavItems(selected = selected, onSelect = onSelect)   // 里面的胶囊按钮自己画
 *       }
 *   }
 */
@Composable
fun GlassNavBar(
    state: HazeState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 22.dp)
            .fillMaxWidth()
            .height(56.dp)
            .glassSurface(state, GlassTokens.Pill)
            .padding(horizontal = 9.dp),
    ) {
        content()
    }
}

/**
 * 浮层专用假玻璃 —— 重要：TikTok 进程里的 WindowManager 叠加层取不到「下面的画面」，
 * 跨窗口/跨进程的 backdrop 在 Android 上不存在。硬上 Haze 只会得到一块空模糊。
 *
 * 所以浮层用：暗色渐变 + 高光描边 + 极细噪点，视觉上和真玻璃一致，
 * 但零采样成本，也不会因为 TikTok 播放视频而掉帧。
 */
fun Modifier.fakeGlass(
    shape: RoundedCornerShape = GlassTokens.LG,
    alpha: Float = 0.72f,
): Modifier = this
    .clip(shape)
    .background(
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF16303A).copy(alpha = alpha),
                Color(0xFF16433F).copy(alpha = alpha),
                Color(0xFF2A2440).copy(alpha = alpha),
            ),
        ),
        shape,
    )
    .border(
        1.dp,
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f)),
        ),
        shape,
    )

/**
 * 视频信息卡：设计稿里那条 140° 三色渐变（深蓝 → 墨绿 → 夜紫）+ 内高光。
 * 这里是纯渐变，不走玻璃 —— 缩略图再花也不会糊字。
 */
@Composable
fun VideoInfoBackdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(GlassTokens.XL)
            .background(
                Brush.linearGradient(
                    0f to Color(0xFF1D3550),
                    0.46f to Color(0xFF16433F),
                    1f to Color(0xFF2A2440),
                ),
            )
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.04f)),
                ),
                GlassTokens.XL,
            ),
    ) { content() }
}

// ─────────────────────────────────────────────────────────────
// 性能开关（真机上出问题先来这里，不要去调 blurRadius 硬碰）
// ─────────────────────────────────────────────────────────────
// 1) 列表快速滑动时把模糊关掉、retained 上一帧，松手再开：
//    hazeState 的 style 可以用 animateFloatAsState 驱动 blurRadius 0→24，
//    但更省的是 isScrolling 时传 blurRadius = 0f（Haze 会走 fallback，不重新采样）。
// 2) 一屏里玻璃面别超过 3 块。卡片列表逐项加玻璃 = 每帧 N 次 capture，必掉帧。
// 3) 低端机上把 BLUR_DP 降到 16，观感差别很小，采样像素面积少 55%。
