package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 跳转消息面板（[JumpSheet]，终端 `sidebar/parts.rs` 的 Jumps）：一行一项、只写一行，放不下的截掉；行首一格记号。
// 能点的行至少 44dp 高（手指点得着）。

/** 行首那一格的宽（终端两格的记号：「› 」「❱ 」、转圈）。 */
private val MARK = 18.dp

/**
 * 跳转消息：你说过的话，最近的 [SideLists.ROWS] 句，旧的在上、新的在下（同正文）；更早的收成最上面一行「更早的 N 条」，点了全列。
 * 当前这一句（[current]：在最底下是最后一句，往上翻着的是视口最上面那一项往前最近的一句）打头写强调色的「›」（终端 `pointer`）。
 */
@Composable
internal fun JumpRows(said: List<SideFacts.Said>, current: String?, all: Boolean, onAll: () -> Unit, onJump: (String) -> Unit) {
    val c = LocalLm.current
    val (shown, more) = SideLists.tail(said, all)
    if (more > 0) MoreRow(stringResource(R.string.side_more_said, more), "side_jumps_more", onAll)
    for (s in shown) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onJump(s.key) }.testTag("jump_${s.key}"),
        ) {
            Text(if (s.key == current) "›" else "", color = c.accent, style = SmallStyle, modifier = Modifier.width(MARK))
            // 一行的字放进定死的格子（[onLine]）：话里有表情、全角字时字不上下挪（docs/02 第四节）
            Text(s.line, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.onLine(rememberLineSlot(SmallStyle)))
        }
    }
}

@Composable
private fun MoreRow(text: String, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick).testTag(tag),
    ) {
        Box(Modifier.width(MARK))
        Text(text, color = LocalLm.current.dim, style = SmallStyle, maxLines = 1, modifier = Modifier.onLine(rememberLineSlot(SmallStyle)))
    }
}
