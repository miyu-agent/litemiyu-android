package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 行首的圆点（终端的「●」「○」）自己画，不用字：「●」「○」在拉丁字体里没有，中文的界面落到中文字体上是全角的，字体 1.3 时比放它的
 * 那一格还宽、贴到后面的字上，中英文下大小也不一样（帮手九十七在子代理的状态行上看到，帮手一百把「上下文已清空」那几行、提问的记录
 * 改齐）。和时间线的图标一样定死成 dp，不跟着字体变。[filled] 为假时画空心的圈（线宽 [RING]）。
 */
@Composable
internal fun MarkDot(color: Color, modifier: Modifier = Modifier, size: Dp = MARK_DOT, filled: Boolean = true) {
    Canvas(modifier.size(size)) {
        val r = size.toPx() / 2f
        if (filled) drawCircle(color, r) else drawCircle(color, r - RING.toPx() / 2f, style = Stroke(RING.toPx()))
    }
}

/** 圆点的直径（13sp 的「●」「○」在 1.0 的字体下差不多这么大）。 */
internal val MARK_DOT = 9.dp

/** 空心那一个的线宽。 */
private val RING = 1.2.dp
