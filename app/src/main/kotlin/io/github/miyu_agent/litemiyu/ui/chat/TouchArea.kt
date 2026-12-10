package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 能点的小东西触摸的范围至少 [min] 高，看得见的样子、排版占的高不变（帮手七十七：原来给这一格加最小高，整行跟着变高，输入框上面那一行
 * 看着高了一截）。用法：`Modifier.touchAtLeast(min, up).clickable(…).touchContent(up)…`：这一截和点击照 [min] 量，排版只交出原来的高，
 * 多出来的那截伸到上下（[up] 是往上伸的份，0～1，剩下的往下），里面的东西（[touchContent]）放回原来的位置，不移动、不画东西。
 * 伸出去的那截落在别的能点的东西上时谁先接到照画的先后（后画的先接）：同一叠里要它赢的，给它所在的那一行 `zIndex`。祖先里有裁边的，
 * 伸到裁边外面的那截点不到（[Unfold] 只在收、出来的那一段裁）。
 */
fun Modifier.touchAtLeast(min: Dp = TOUCH_MIN, up: Float = 0.5f): Modifier = layout { m, c ->
    // 外面给的最大高也放开（输入框下面那一行定死 32dp）：多出来的不占排版
    val want = maxOf(min.roundToPx(), c.minHeight)
    val p = m.measure(c.copy(minHeight = want, maxHeight = maxOf(want, c.maxHeight)))
    // 原来的高：照它实际的宽问一遍不加最小高时有多高
    val natural = m.minIntrinsicHeight(p.width).coerceIn(c.minHeight, minOf(p.height, c.maxHeight))
    val above = ((p.height - natural) * up).roundToInt()
    layout(p.width, natural) { p.placeRelative(0, -above) }
}

/** [touchAtLeast] 里面的东西：放在那 [TOUCH_MIN] 高里的原来的位置（往上伸了 [up] 份，它就在离上沿那么远的地方）。 */
fun Modifier.touchContent(up: Float = 0.5f): Modifier =
    // 量的时候（[MotionTrace]）记下触摸的那一截在屏幕上的上下沿
    then(if (MotionTrace.on) Modifier.onGloballyPositioned { MotionTrace.frame { "SZ touch y=${it.positionInRoot().y.roundToInt()} h=${it.size.height}" } } else Modifier)
        .wrapContentHeight(BiasAlignment.Vertical(2 * up - 1))

/** 触摸的范围最少多高。 */
val TOUCH_MIN = 44.dp

/**
 * 小字链接、行内可点的一段字（出错那一行下面的「选择模型」「添加供应商」、收尾行里「后台仍有 N 个任务在运行」、「已撤回 · 恢复」的「恢复」、
 * 右侧边栏的会话编号）触摸的范围最少多高（帮手一百四十四；真机第二十一轮量到「选择模型」看着约 18dp）：同单独的按钮 48dp，样子、排版的高不变
 * （[touchAtLeast]）。输入框上面那一叠第一行里的几格（循环那一格、「立即发送」、编辑那一条的「取消」）照旧 [TOUCH_MIN]（docs/02 第四节）。
 */
val LINK_TOUCH_MIN = 48.dp
