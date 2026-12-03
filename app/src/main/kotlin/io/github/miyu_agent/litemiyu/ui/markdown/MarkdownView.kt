package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一块 Markdown。块是不可变的值：同一块再交进来（同一个实例）时 Compose 跳过它，不重排。
 * [muted] 为真（引用里）字用暗色。[onTextLayout]：段落、标题排好以后交出排版的结果（出字的淡入用，ui/chat/TextFade.kt）。
 */
@Composable
fun MarkdownBlock(
    block: MdBlock,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val c = LocalLm.current
    val color = if (muted) c.dim else c.text
    when (block) {
        is MdBlock.Paragraph -> Text(rememberInlines(block.inlines), modifier, color = color, style = BodyStyle, onTextLayout = onTextLayout ?: {})
        // 字号见 headingStyle（一律 sp）；颜色和正文一样，靠字号、粗细分层次。
        is MdBlock.Heading -> Text(
            rememberInlines(block.inlines),
            modifier,
            color = color,
            style = headingStyle(block.level),
            onTextLayout = onTextLayout ?: {},
        )
        is MdBlock.Code -> CodeView(block, modifier)
        is MdBlock.ListBlock -> ListView(block, modifier, color, muted)
        is MdBlock.Quote -> Row(modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(c.faint),
            )
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in block.blocks) MarkdownBlock(b, muted = true)
            }
        }
        is MdBlock.Table -> TableView(block, modifier)
        MdBlock.Rule -> HorizontalDivider(modifier.padding(vertical = 6.dp), color = c.faint)
    }
}

@Composable
private fun ListView(list: MdBlock.ListBlock, modifier: Modifier, color: Color, muted: Boolean) {
    val c = LocalLm.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((k, item) in list.items.withIndex()) {
            // 圆点、编号和这一项第一行的字对齐基线（不是顶对齐：第一块是标题、代码时也对得上）；圆点画大一号，不然看着像个句点。
            Row {
                val bullet = list.start == null && item.task == null
                val mark = when {
                    item.task == true -> "☑"
                    item.task == false -> "☐"
                    list.start != null -> "${list.start + k}."
                    else -> "•"
                }
                Text(
                    mark,
                    color = if (bullet) c.accent else color,
                    style = if (bullet) BulletStyle else BodyStyle,
                    modifier = Modifier.alignByBaseline().widthIn(min = 22.dp).padding(end = 6.dp),
                )
                Column(Modifier.alignByBaseline(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (b in item.blocks) MarkdownBlock(b, muted = muted)
                }
            }
        }
    }
}

/** 无序列表的圆点：比正文大一号、加粗（行高和正文一样，不把这一行撑高）。 */
private val BulletStyle = BodyStyle.copy(fontSize = (BODY_SP * 1.35f).sp, fontWeight = FontWeight.Bold)
