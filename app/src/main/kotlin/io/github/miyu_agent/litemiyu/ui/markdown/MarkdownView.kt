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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 正文的字：跟随系统的字体缩放（sp）。 */
val BodyStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)

/**
 * 一块 Markdown。块是不可变的值：同一块再交进来（同一个实例）时 Compose 跳过它，不重排。
 * [muted] 为真（引用里）字用暗色。
 */
@Composable
fun MarkdownBlock(block: MdBlock, modifier: Modifier = Modifier, muted: Boolean = false) {
    val c = LocalLm.current
    val color = if (muted) c.dim else c.text
    when (block) {
        is MdBlock.Paragraph -> Text(rememberInlines(block.inlines), modifier, color = color, style = BodyStyle)
        is MdBlock.Heading -> Text(
            rememberInlines(block.inlines),
            modifier.padding(top = 4.dp),
            color = if (muted) c.dim else c.heading,
            fontWeight = FontWeight.Bold,
            style = BodyStyle.copy(
                fontSize = when (block.level) {
                    1 -> 1.3.em
                    2 -> 1.15.em
                    else -> 1.em
                },
                lineHeight = 1.4.em,
            ),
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
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((k, item) in list.items.withIndex()) {
            Row {
                val mark = when {
                    item.task == true -> "☑"
                    item.task == false -> "☐"
                    list.start != null -> "${list.start + k}."
                    else -> "•"
                }
                Text(
                    mark,
                    color = if (list.start != null) color else c.accent,
                    style = BodyStyle,
                    modifier = Modifier.widthIn(min = 22.dp).padding(end = 6.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (b in item.blocks) MarkdownBlock(b, muted = muted)
                }
            }
        }
    }
}
