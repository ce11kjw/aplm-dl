package com.aplm123.dl2.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 首页大数字。每一位单独滚，符号和「/ 总数」不跟着滚。
 * value < 0 显示「--」。
 */
object HeroDigits {
    fun interface Sink {
        fun set(value: Int, animate: Boolean)
    }

    @JvmStatic
    fun attach(view: ComposeView, color: Int, textSp: Float): Sink {
        val value = mutableIntStateOf(-1)
        val motion = mutableStateOf(true)
        view.setContent {
            DigitRoll(value.intValue, Color(color), textSp.sp, motion.value)
        }
        return Sink { n, a ->
            motion.value = a
            value.intValue = n
        }
    }
}

@Composable
private fun DigitRoll(value: Int, color: Color, size: TextUnit, animate: Boolean) {
    if (value < 0) {
        BasicText("--", style = style(size).copy(color = color))
        return
    }
    val text = value.toString()
    val prev = remember { mutableIntStateOf(value) }
    val forward = value >= prev.intValue
    Row {
        text.forEachIndexed { i, ch ->
            ReelDigit(
                digit = ch.digitToInt(),
                forward = forward,
                animate = animate,
                color = color,
                size = size,
                slot = text.length - 1 - i,
            )
        }
    }
    LaunchedEffect(value) { prev.intValue = value }
}

@Composable
private fun ReelDigit(
    digit: Int,
    forward: Boolean,
    animate: Boolean,
    color: Color,
    size: TextUnit,
    slot: Int,
) {
    val pos = remember(slot) { Animatable(digit.toFloat()) }
    LaunchedEffect(digit, animate) {
        if (!animate) {
            pos.snapTo(digit.toFloat())
            return@LaunchedEffect
        }
        val start = pos.value
        var end = digit.toFloat()
        if (forward && end < start - 0.01f) end += 10f
        if (!forward && end > start + 0.01f) end -= 10f
        pos.animateTo(end, spring(dampingRatio = 0.86f, stiffness = 280f))
        pos.snapTo(norm10(pos.value))
    }
    val p = norm10(pos.value)
    val base = floor(p).toInt()
    val frac = p - base
    val density = LocalDensity.current
    val h = with(density) { size.toDp() * 1.05f }
    val w = with(density) { size.toDp() * 0.68f }
    val hPx = with(density) { h.toPx() }
    Box(
        Modifier
            .width(w)
            .height(h)
            .clipToBounds(),
    ) {
        ReelGlyph((base + 10) % 10, color, size, ( -frac * hPx).roundToInt())
        ReelGlyph((base + 1) % 10, color, size, ((1f - frac) * hPx).roundToInt())
    }
}

@Composable
private fun ReelGlyph(d: Int, color: Color, size: TextUnit, y: Int) {
    BasicText(
        d.toString(),
        style = style(size).copy(color = color, textAlign = TextAlign.Center),
        modifier = Modifier.offset { IntOffset(0, y) },
    )
}

private fun style(size: TextUnit) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Bold,
    fontSize = size,
    letterSpacing = (-0.4).sp,
    fontFeatureSettings = "tnum",
)

private fun norm10(v: Float): Float {
    val m = v % 10f
    return if (m < 0f) m + 10f else m
}
