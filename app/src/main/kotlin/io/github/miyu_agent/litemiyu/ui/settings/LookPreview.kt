package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.markdown.BlockParser
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.chat.UserMessage
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 外观页上面的一小块预览：一句用户的话（对话页真的气泡）、两步时间线、一句回答（真的 Markdown）、一个按钮。配色一改马上跟着变。
 * 时间线照第八节的样子（没有底色和框：小一号的暗字、左边一根细线），只用配色的几个角色（正文、暗字、细线、增删），
 * 不调对话页的时间线组件——那一块正在重做，这里只看颜色。
 */
@Composable
fun LookPreview(modifier: Modifier = Modifier) {
    val user = stringResource(R.string.look_preview_user)
    val answer = stringResource(R.string.look_preview_answer)
    val blocks = remember(answer) { BlockParser.parse(answer) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .border(1.dp, scheme.outlineVariant, PreviewShape)
            .background(scheme.background, PreviewShape)
            .padding(top = 2.dp, bottom = 12.dp)
            .testTag("look_preview"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        UserMessage(ChatItem.User("preview_user", user, 0))
        Spacer(Modifier.height(6.dp))
        TimelineLine(stringResource(R.string.look_preview_run), " · 0.4s · " + stringResource(R.string.look_preview_step), null, top = false)
        TimelineLine(stringResource(R.string.look_preview_edit), " · notes.md · ", 2 to 1, bottom = false)
        Spacer(Modifier.height(4.dp))
        for (b in blocks) MarkdownBlock(b, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Button(onClick = {}, modifier = Modifier.heightIn(min = 40.dp)) { Text(stringResource(R.string.look_preview_button)) }
        }
    }
}

/** 时间线的一行（[top]、[bottom] 是圆点上下画不画细线）：左边一列是细线和一个小圆点，名字用正文色加粗，别的段暗一档；[diff] 给了就接着写增删的行数。 */
@Composable
private fun TimelineLine(name: String, rest: String, diff: Pair<Int, Int>?, top: Boolean = true, bottom: Boolean = true) {
    val c = LocalLm.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp).height(28.dp)) {
        Canvas(Modifier.size(width = 14.dp, height = 28.dp)) {
            val x = size.width / 2
            // 细线在圆点处断开；第一行上面、最后一行下面不画。
            if (top) drawLine(c.faint, Offset(x, 0f), Offset(x, size.height * 0.5f - 6.dp.toPx()), 1.dp.toPx())
            if (bottom) drawLine(c.faint, Offset(x, size.height * 0.5f + 6.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
            drawCircle(c.dim, 3.dp.toPx(), Offset(x, size.height / 2))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.SemiBold)) { append(name) }
                withStyle(SpanStyle(color = c.dim)) { append(rest) }
                if (diff != null) {
                    withStyle(SpanStyle(color = c.added)) { append("+${diff.first}") }
                    withStyle(SpanStyle(color = c.removed)) { append(" −${diff.second}") }
                }
            },
            style = SmallStyle,
            maxLines = 1,
        )
    }
}

private val PreviewShape = RoundedCornerShape(20.dp)
