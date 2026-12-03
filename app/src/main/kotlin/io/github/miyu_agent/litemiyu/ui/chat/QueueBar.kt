package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Hold
import io.github.miyu_agent.litemiyu.engine.MessageQueue
import io.github.miyu_agent.litemiyu.engine.Queued
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框上面排着队的话（docs/02 第七节第 4 条）：上面一行说排了几条、这一轮结束后依次发出（停着的写明为什么停着），右边
 * 「立即发送」（停着的时候是「发送」）；下面一条一行，点了撤回到输入框里。多于三条时这一块自己滚动。
 */
@Composable
fun QueueBar(queue: MessageQueue, running: Boolean, onWithdraw: (Queued) -> Unit, onSendNow: () -> Unit) {
    if (queue.isEmpty) return
    val c = LocalLm.current
    val held = queue.held
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, Shape)
            .testTag("queue"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, end = 4.dp)) {
            Icon(LmIcons.Clock, null, tint = if (held != null) c.warn else c.dim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                when (held) {
                    null -> pluralStringResource(R.plurals.queue_header, queue.items.size, queue.items.size)
                    Hold.FAILED -> stringResource(R.string.queue_held_failed)
                    Hold.STOPPED -> stringResource(R.string.queue_held_stopped)
                    Hold.CORE_EXITED -> stringResource(R.string.queue_held_exited)
                },
                color = if (held != null) c.warn else c.dim,
                style = SmallStyle,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            )
            // 在跑：打断这一轮、发排着的；停着：接着发。不在跑也没停着是一瞬间的事（马上就发了），不放按钮。
            if (running || held != null) {
                TextButton(onClick = onSendNow, modifier = Modifier.testTag("send_now")) {
                    Text(stringResource(if (running) R.string.send_now else R.string.send), fontWeight = FontWeight.Medium)
                }
            }
        }
        Column(Modifier.heightIn(max = 156.dp).verticalScroll(rememberScrollState())) {
            queue.items.forEachIndexed { k, q ->
                HorizontalDivider(color = c.faint.copy(alpha = 0.35f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = stringResource(R.string.withdraw), role = Role.Button) { onWithdraw(q) }
                        .padding(start = 14.dp, end = 6.dp)
                        .testTag("queued_$k"),
                ) {
                    Text(
                        q.text,
                        color = c.text,
                        style = LabelStyle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    )
                    // 带着附件的：写几个（撤回时附件回到附件区）。
                    if (q.attachments.isNotEmpty()) {
                        Text(
                            pluralStringResource(R.plurals.attach_count, q.attachments.size, q.attachments.size),
                            color = c.dim,
                            style = SmallStyle,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Icon(
                        LmIcons.Undo,
                        stringResource(R.string.withdraw),
                        tint = c.dim,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp).size(18.dp),
                    )
                }
            }
        }
    }
}

private val Shape = RoundedCornerShape(18.dp)
