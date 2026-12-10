package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt

/**
 * 收尾行里能点的那一段字（「后台仍有 N 个任务在运行」，[TurnFooter]）：字照链接的颜色画，点的范围是那一段字的宽、不小于 [LINK_TOUCH_MIN] 高
 * （[touchAtLeast]：往上下伸，排版只占那一行字的高；docs/02 第四节「挤在一行里的可点的小东西」）。原来是字里的链接，点得到的只有那一行字的高
 * （12sp 的字约 16dp）。伸出去的那截只往上下，不往左右，不碰并排的复制、重做。字放不下被截短时只点得到露着的那一截。
 */
@Composable
internal fun LinkedLine(
    text: AnnotatedString,
    at: Int,
    length: Int,
    linkColor: Color,
    color: Color,
    style: TextStyle,
    onClick: () -> Unit,
    /** 给那一行字的（定死行高的格子 [io.github.miyu_agent.litemiyu.ui.onLine]）。 */
    line: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val label = text.text.substring(at, at + length)
    Box {
        Text(
            buildAnnotatedString {
                append(text)
                addStyle(SpanStyle(color = linkColor), at, at + length)
            },
            color = color,
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            modifier = line,
        )
        layout?.let { l ->
            // 那一段字在这一行里露着的左右（被截短的只到露着的那一截）
            val end = (at + length).coerceAtMost(l.getLineEnd(0, visibleEnd = true))
            if (end <= at) return@let
            val left = l.getHorizontalPosition(at, usePrimaryDirection = true)
            val right = l.getHorizontalPosition(end, usePrimaryDirection = true)
            val w = (right - left).roundToInt().coerceAtLeast(1)
            val h = l.size.height
            Box(
                Modifier
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = w, maxWidth = w, minHeight = h, maxHeight = h))
                        layout(p.width, p.height) { p.place(left.roundToInt(), 0) }
                    }
                    .touchAtLeast(LINK_TOUCH_MIN)
                    .clickable(role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = label }
                    .touchContent()
                    .testTag("footer_jobs_link"),
            )
        }
    }
}
