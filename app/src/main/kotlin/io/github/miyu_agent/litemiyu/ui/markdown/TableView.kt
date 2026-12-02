package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.markdown.Align
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 表格：横向可滚。每一列的宽是这一列最宽的格子（不折行时的宽），但不超过 [MAX_CELL_DP]，超过的格子在格子里折行；
 * 一行的高是这一行最高的格子。表头用强调色、粗体。
 */
@Composable
fun TableView(table: MdBlock.Table, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val columns = table.header.size
    // 量出来的列宽、行高记在这里，画格线时用（画在排版之后，同一帧里读到的是这一次的）。
    val grid = remember { Grid() }
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Layout(
            modifier = Modifier.drawBehind {
                val line = 1.dp.toPx()
                var x = 0f
                drawLine(c.faint, Offset(0f, 0f), Offset(0f, size.height), line)
                for (w in grid.widths) {
                    x += w
                    drawLine(c.faint, Offset(x - line / 2, 0f), Offset(x - line / 2, size.height), line)
                }
                var y = 0f
                drawLine(c.faint, Offset(0f, 0f), Offset(size.width, 0f), line)
                for (h in grid.heights) {
                    y += h
                    drawLine(c.faint, Offset(0f, y - line / 2), Offset(size.width, y - line / 2), line)
                }
            },
            content = {
                val rows = listOf(table.header) + table.rows
                for ((r, row) in rows.withIndex()) {
                    for (k in 0 until columns) {
                        val align = when (table.align.getOrNull(k)) {
                            Align.CENTER -> TextAlign.Center
                            Align.RIGHT -> TextAlign.End
                            else -> TextAlign.Start
                        }
                        Text(
                            rememberInlines(row.getOrElse(k) { emptyList() }),
                            color = if (r == 0) c.tableHead else c.text,
                            fontWeight = if (r == 0) FontWeight.Bold else null,
                            textAlign = align,
                            style = BodyStyle,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            },
        ) { measurables, _ ->
            val cap = MAX_CELL_DP.dp.roundToPx()
            val rowCount = if (columns == 0) 0 else measurables.size / columns
            val widths = IntArray(columns)
            for (i in measurables.indices) {
                val k = i % columns
                widths[k] = maxOf(widths[k], minOf(cap, measurables[i].maxIntrinsicWidth(Constraints.Infinity)))
            }
            val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(widths[i % columns])) }
            val heights = IntArray(rowCount) { r -> (0 until columns).maxOf { placeables[r * columns + it].height } }
            grid.widths = widths
            grid.heights = heights
            val width = widths.sum()
            val height = heights.sum()
            layout(width, height) {
                var y = 0
                for (r in 0 until rowCount) {
                    var x = 0
                    for (k in 0 until columns) {
                        placeables[r * columns + k].place(x, y)
                        x += widths[k]
                    }
                    y += heights[r]
                }
            }
        }
    }
}

private const val MAX_CELL_DP = 240

private class Grid {
    var widths = IntArray(0)
    var heights = IntArray(0)
}
