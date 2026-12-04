package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.OtherNote
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Unseen
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.chat.dotted
import io.github.miyu_agent.litemiyu.ui.chat.rememberDotStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 不在看的会话有事了（做完、出错、在等你）：输入框上面、运行状态行的位置一条不打扰的小横幅，一行：那个会话的记号、
 * 「标题 · 回答完了」（写法照 miyu-web `packages/notify/model.js` 的通知正文：会话的标题接为什么）、「查看」；点了切过去，
 * 叉收起。不发系统通知（应用在前台）。
 */
@Composable
fun OtherBanner(note: OtherNote, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val why = stringResource(
        when (note.kind) {
            OtherNote.Kind.DONE -> R.string.other_done
            OtherNote.Kind.FAILED -> R.string.other_failed
            OtherNote.Kind.WAITING -> R.string.other_waiting
        },
    )
    val mark = when (note.kind) {
        OtherNote.Kind.DONE -> SessionActivity(unseen = Unseen.DONE)
        OtherNote.Kind.FAILED -> SessionActivity(unseen = Unseen.FAILED)
        OtherNote.Kind.WAITING -> SessionActivity(waiting = true)
    }
    val title = note.title ?: stringResource(R.string.untitled)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 44.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.other_open), onClick = onOpen)
            .padding(start = 10.dp)
            .testTag("other_banner"),
    ) {
        SessionMark(mark, moving = false)
        Spacer(Modifier.width(8.dp))
        // 放不下时只截标题（终端 summary.rs：先截短标题），「· 回答完了」这半句一直在：原来整句一起从末尾截，标题长一点、字大一点
        // 就只剩标题，看不出那个会话怎么了（帮手五十一）
        val dot = rememberDotStyle(SmallStyle)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.text, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(dotted(" · $why", dot), color = c.text, style = SmallStyle, maxLines = 1, softWrap = false)
        }
        Text(stringResource(R.string.other_open), color = c.accent, style = SmallStyle, modifier = Modifier.padding(horizontal = 8.dp))
        IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp).testTag("other_banner_close")) {
            Icon(LmIcons.Close, stringResource(R.string.dismiss), tint = c.dim, modifier = Modifier.size(16.dp))
        }
    }
}
