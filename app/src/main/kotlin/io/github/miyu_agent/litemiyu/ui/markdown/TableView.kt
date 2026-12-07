package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.markdown.Align
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.markdown.plainText
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 表格：照这一栏的宽排（[TableFit]，同 miyu-web）：每一列想要的宽是这一列最宽的格子（不折行时的宽，不超过 [MAX_CELL_DP]），
 * 都放得下就照想要的，放不下时每列先给最窄的（约 4 个字），剩下的照想要的比例分，字在格子里折行；连最窄的都放不下才横着滚。
 * 一行的高是这一行最高的格子。线、表头的样子照 [MdType]。
 */
@Composable
fun TableView(table: MdBlock.Table, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val t = MdType.current
    val columns = table.header.size
    // 量出来的列宽、行高记在这里，画格线时用（画在排版之后，同一帧里读到的是这一次的）。
    val grid = remember { Grid() }
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        // 横着滚到哪儿记在回答那一项上（[ScrollKeep]）：正文出完时这一块被重新建，位置不回到开头
        val key = remember(table.header) { keepKey("table", table.header.joinToString("|") { it.plainText() }) }
        Box(Modifier.horizontalScroll(rememberKeptScroll(key))) {
            Layout(
                modifier = Modifier.drawBehind {
                    // 线的粗细、颜色、画不画竖线，表头垫不垫底，照 [MdType]（docs/02 第四节「正文的排版」）
                    val line = t.tableRule.dp.toPx()
                    val ink = c.faint.copy(alpha = c.faint.alpha * t.tableRuleAlpha)
                    if (t.tableHeadBg && grid.heights.isNotEmpty()) drawRect(c.panel, size = Size(size.width, grid.heights[0].toFloat()))
                    if (t.tableVLines) {
                        var x = 0f
                        drawLine(ink, Offset(0f, 0f), Offset(0f, size.height), line)
                        for (w in grid.widths) {
                            x += w
                            drawLine(ink, Offset(x - line / 2, 0f), Offset(x - line / 2, size.height), line)
                        }
                        drawLine(ink, Offset(0f, 0f), Offset(size.width, 0f), line)
                    }
                    var y = 0f
                    for ((k, h) in grid.heights.withIndex()) {
                        y += h
                        // 只画横线时最后一行下面不画（miyu-web `tbody tr:last-child td { border-bottom: 0 }`）
                        if (t.tableVLines || k < grid.heights.lastIndex) drawLine(ink, Offset(0f, y - line / 2), Offset(size.width, y - line / 2), line)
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
                                color = if (r == 0 && t.tableHeadAccent) c.tableHead else c.text,
                                fontWeight = if (r == 0) t.tableHeadWeight else null,
                                textAlign = align,
                                style = TableStyle,
                                modifier = Modifier.padding(horizontal = MdType.current.cellPadH.dp, vertical = MdType.current.cellPadV.dp),
                            )
                        }
                    }
                },
            ) { measurables, _ ->
                val cap = MAX_CELL_DP.dp.roundToPx()
                val rowCount = if (columns == 0) 0 else measurables.size / columns
                val natural = IntArray(columns)
                for (i in measurables.indices) {
                    val k = i % columns
                    natural[k] = maxOf(natural[k], minOf(cap, measurables[i].maxIntrinsicWidth(Constraints.Infinity)))
                }
                // 一格最窄：4 个字宽加左右的内边距（miyu-web `min-width: calc(4em + 28px)`）
                val least = (t.tableSp * 4).sp.roundToPx() + (t.cellPadH * 2).dp.roundToPx()
                val widths = if (room == Constraints.Infinity) natural else TableFit.widths(natural, IntArray(columns) { least }, room)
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
}

private const val MAX_CELL_DP = 240

private class Grid {
    var widths = IntArray(0)
    var heights = IntArray(0)
}
