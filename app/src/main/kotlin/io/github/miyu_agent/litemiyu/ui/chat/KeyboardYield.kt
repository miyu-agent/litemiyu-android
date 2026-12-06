package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt

/**
 * 矮窗口里键盘开着时顶栏让出来（docs/02 第二十八节第 1 条），跟着键盘一起收、一起回来：顶栏的高照键盘走了几成从整高收到 0（往上滑出去、
 * 裁掉），键盘停在开着时整个不画；键盘往下收时从 0 长回来。原来键盘一动顶栏一帧就没了，正文跟着列表的上沿一下子往上跳 56dp（帮手一百零五
 * 量到 168 像素一帧到位），之后键盘升起的十几帧里才不动。
 *
 * 键盘的高只在排版里读（键盘在动时只重排、不重组），同 [UnderKeyboard]。键盘的整高取「从哪来、到哪去」里大的那一个；刚弹出的头几帧
 * 要去的高还没报上来时，用上一次停稳的高，第一次用窗口高的一半估（横屏的手机键盘约占一半），不会头一帧就收到 0。
 * 不是矮窗口时原样画 [content]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyboardYield(short: Boolean, content: @Composable () -> Unit) {
    if (!short) {
        content()
        return
    }
    val density = LocalDensity.current
    val now = WindowInsets.ime
    val source = WindowInsets.imeAnimationSource
    val target = WindowInsets.imeAnimationTarget
    // 键盘开着、停稳了：整个不画（不留一个 0 高的顶栏在读屏里）
    val settled by remember(density, now, target) {
        derivedStateOf { now.getBottom(density).let { it > 0 && it == target.getBottom(density) } }
    }
    val guess = with(density) { (LocalConfiguration.current.screenHeightDp / 2).toFloat() * this.density }
    val full = remember { FloatArray(1) }
    if (settled) {
        full[0] = now.getBottom(density).toFloat()
        return
    }
    Layout(content, Modifier.clipToBounds()) { measurables, constraints ->
        val p = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val bar = p.maxOfOrNull { it.height } ?: 0
        val shown = now.getBottom(this)
        val reported = maxOf(source.getBottom(this), target.getBottom(this)).toFloat()
        val whole = maxOf(if (reported > 0f) reported else if (full[0] > 0f) full[0] else guess, shown.toFloat())
        val h = YieldMath.height(bar, shown.toFloat(), whole)
        layout(constraints.maxWidth, h) { p.forEach { it.place(0, h - bar) } }
    }
}

/** 顶栏让到多高（纯函数，测试用）：键盘露着 [shown]、整高 [whole] 时，整高 [bar] 的顶栏剩下的高。 */
internal object YieldMath {
    fun height(bar: Int, shown: Float, whole: Float): Int {
        if (whole <= 0f || shown <= 0f) return bar
        val gone = (shown / whole).coerceIn(0f, 1f)
        return (bar * (1f - gone)).roundToInt()
    }
}
