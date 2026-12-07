package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import io.github.miyu_agent.litemiyu.ui.Motion
import kotlin.math.roundToInt

/**
 * 矮窗口里提问的抽屉开着时，输入框下面那一行用量让出来（docs/02 第二十八节第 6 条）：抽屉只有一百多 dp 高，这一行 32dp 让给选项。
 * [away] 为真时这一行的高在 [Motion.SHORT] 里收到 0（往上滑出去、裁掉），为假时长回来，同抽屉出来、收起那一段的时长，
 * 两样一起动不各走各的；系统「移除动画」时直接到位。收尽了不再画（读屏里也没有一个 0 高的用量行）。
 */
@Composable
fun UsageYield(away: Boolean, content: @Composable () -> Unit) {
    val on = Motion.on()
    val gone = remember { Animatable(if (away) 1f else 0f) }
    LaunchedEffect(away, on) { gone.animateTo(if (away) 1f else 0f, Motion.spec(on)) }
    if (gone.value >= 1f && away) return
    Layout(content, Modifier.clipToBounds()) { measurables, constraints ->
        val p = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val line = p.maxOfOrNull { it.height } ?: 0
        val h = YieldHeight.of(line, gone.value)
        layout(constraints.maxWidth, h) { p.forEach { it.place(0, h - line) } }
    }
}

/** 让出的过程中这一行剩下的高（纯函数，测试用）：整高 [line]，已让出 [gone]（0～1）。 */
internal object YieldHeight {
    fun of(line: Int, gone: Float): Int = (line * (1f - gone.coerceIn(0f, 1f))).roundToInt()
}
