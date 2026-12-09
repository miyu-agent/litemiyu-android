package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/**
 * 状态面板、跳转消息面板满开时里面这一列最高多少（不算把手）：同换模型的面板最高的时候（标题 19dp、搜索框 60dp、列表最多 420dp、
 * 思考程度那一行 48dp、上下的空，约 576dp；帮手一百一十一在模拟器上照它的各段量的），满开时几个面板顶到同一个高度，上面露着同样一截
 * 遮罩（点了就关）。屏幕矮（横屏、分屏）到放不下时，顶上至少留 [MIN_SCRIM] 的遮罩。
 */
private val MAX_LIST = 576.dp
private val MIN_SCRIM = 56.dp

/** 量的时候最高 [MAX_LIST]，并且比面板能给的高至少矮 [MIN_SCRIM]；内容少的照内容。 */
internal fun Modifier.leaveTop(): Modifier = layout { m, c ->
    val cap = if (c.hasBoundedHeight) minOf(MAX_LIST.roundToPx(), c.maxHeight - MIN_SCRIM.roundToPx()).coerceAtLeast(0) else MAX_LIST.roundToPx()
    val p = m.measure(c.copy(minHeight = c.minHeight.coerceAtMost(cap), maxHeight = cap))
    layout(p.width, p.height) { p.place(0, 0) }
}
