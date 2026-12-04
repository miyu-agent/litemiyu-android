package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 几行字右边跟着一排图标按钮（一轮的收尾行、出错那一行后面的复制、重做）：按钮那一排先量（实际画出来多宽、多高，不写死一个数），
 * 字照它留地方排：[content] 拿到要留多宽（按钮的宽加上和字之间的 [ACTIONS_GAP]）、按钮竖着盖住最后几行（[besideRows]），那几行都
 * 不伸到按钮底下。按钮的中线对着最后一行的中线（离这一块的底边 [center]），按钮放在字上面（后放，点按先到它）。没有按钮时留 0。
 * （h62：原来留的宽度照「一个按钮 36dp」写死，加了「重做」以后跟着改成两个，但只给最后一行留，按钮的触摸范围竖着盖到上一行。）
 */
@Composable
fun ActionsBeside(
    actions: @Composable () -> Unit,
    line: Dp,
    center: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (reservePx: Int, beside: Int) -> Unit,
) {
    SubcomposeLayout(modifier) { c ->
        val a = subcompose(SLOT_ACTIONS, actions).map { it.measure(Constraints()) }
        val aw = a.maxOfOrNull { it.width } ?: 0
        val ah = a.maxOfOrNull { it.height } ?: 0
        val reserve = if (aw > 0) aw + ACTIONS_GAP.roundToPx() else 0
        val beside = besideRows(line.roundToPx(), ah)
        val t = subcompose(SLOT_TEXT) { content(reserve, beside) }.map { it.measure(c) }
        val w = if (c.hasBoundedWidth) c.maxWidth else maxOf(t.maxOfOrNull { it.width } ?: 0, aw)
        val h = t.maxOfOrNull { it.height } ?: 0
        layout(w, h) {
            t.forEach { it.place(0, 0) }
            val cy = h - center.roundToPx()
            a.forEach { it.place(w - it.width, cy - it.height / 2) }
        }
    }
}

/** 字和按钮的触摸范围之间至少空多少。 */
val ACTIONS_GAP = 8.dp

private const val SLOT_ACTIONS = "actions"
private const val SLOT_TEXT = "text"
