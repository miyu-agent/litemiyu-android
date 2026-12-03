package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp

/**
 * 能点的本机文件路径下面那条细的虚线（docs/02 第八节第 2 条的链接统一：网址是链接的样子；文件路径保留行内代码、等宽字的样子，
 * 只在下面加一条细虚线表示能点）。[ranges] 是字里的几段（下标），一段折了行的每一行各画一截；画在基线下面一点。
 */
fun DrawScope.dashesUnder(layout: TextLayoutResult, ranges: List<IntRange>, color: Color) {
    val w = 1.dp.toPx()
    val effect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
    val below = 2.5.dp.toPx()
    val n = layout.layoutInput.text.length
    for (r in ranges) {
        if (r.isEmpty() || r.first >= n) continue
        val last = minOf(r.last, n - 1)
        val first = layout.getLineForOffset(r.first)
        val end = layout.getLineForOffset(last)
        for (line in first..end) {
            // 被截掉的行（maxLines 以外）不画
            if (line >= layout.lineCount) break
            val x0 = if (line == first) layout.getHorizontalPosition(r.first, true) else layout.getLineLeft(line)
            val x1 = if (line == end) layout.getBoundingBox(last).right else layout.getLineRight(line)
            val y = layout.getLineBaseline(line) + below
            if (x1 > x0) drawLine(color, Offset(x0, y), Offset(x1, y), w, pathEffect = effect)
        }
    }
}
