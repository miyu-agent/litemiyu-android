package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 「后台任务」卡里一行前面的连线（miyu-web 仪表盘 `view.js` 的 `lines`、`style.css` 的 `.dash-guide`、`.dash-elbow`）：上面几层还没完的
 * （[guides] 的第 2 个起，第 [i] 个在第 i - 1 层那一列）穿一道竖线；自己这一层一段竖线从这一行顶上接到中间、拐一个圆角（半径 5）横着接到图标；
 * 不是最后一个的（[last] 是 false）再从中间往下接到下一行。第 [depth] 层（最上面一层是 0，没有线）。一层那一列在图标的中线上：
 * 12 + 层 × 22 + 7（miyu-web `left: calc(19px + var(--level) * 22px)`），线宽 1、[color] 是 miyu-web `--line-strong` 的 55%。
 */
internal fun Modifier.treeLines(guides: List<Boolean>, depth: Int, last: Boolean, color: Color): Modifier {
    if (depth <= 0) return this
    return drawBehind {
        val w = 1.dp.toPx()
        val x = { level: Int -> (FIRST + INDENT_STEP * level).toPx() }
        val h = size.height
        for (i in 1 until depth) {
            if (guides.getOrNull(i) == true) drawLine(color, Offset(x(i - 1), 0f), Offset(x(i - 1), h), w)
        }
        val ex = x(depth - 1)
        val r = RADIUS.toPx()
        val mid = h / 2f
        val elbow = Path().apply {
            moveTo(ex, 0f)
            lineTo(ex, mid - r)
            quadraticTo(ex, mid, ex + r, mid)
            lineTo(ex + ELBOW.toPx(), mid)
        }
        drawPath(elbow, color, style = Stroke(w))
        if (!last) drawLine(color, Offset(ex, mid), Offset(ex, h), w)
    }
}

/** 一层缩进（miyu-web 22px），行的左边距同它（`TasksCard` 的 `INDENT`）。 */
internal val INDENT_STEP: Dp = 22.dp

/** 第 0 层那一列：行的左边距 12 加图标宽 14 的一半。 */
private val FIRST: Dp = 19.dp

/** 拐弯的横线长（miyu-web `.dash-elbow` 宽 10px）、圆角半径（5px）。 */
private val ELBOW: Dp = 10.dp
private val RADIUS: Dp = 5.dp
