package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.util.Locale

/**
 * 「这个会话」（顶栏 ⋯ 打开）：对应终端界面右边那一栏——工作目录、上下文、用量、改过的文件、跳到某一句用户的话。
 * 用量只有核心经 ACP 报的（上下文的 token 数和窗口、花费）；终端那边的总 token、缓存命中经 ACP 拿不到，不显示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionSheet(s: OpenSession, onJump: (key: String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val files = remember(s.items) { changedFiles(s.items) }
    val said = remember(s.items) { s.items.filterIsInstance<ChatItem.User>() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text(s.title ?: stringResource(R.string.untitled), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
            s.sessionId?.let { Text("#" + it.takeLast(8), color = c.dim, style = MonoStyle) }

            Section(stringResource(R.string.work_dir))
            Text(s.cwd, color = c.text, style = MonoStyle)

            Section(stringResource(R.string.context))
            val u = s.usage
            Text(
                if (u != null) stringResource(R.string.context_value, Format.tokens(u.used), Format.tokens(u.size), Format.percent(u.used, u.size))
                else stringResource(R.string.usage_unreported),
                color = c.text,
                style = SmallStyle,
            )

            Section(stringResource(R.string.usage))
            val cost = u?.cost
            Text(
                if (cost != null) stringResource(R.string.spent, money(cost.amount, cost.currency))
                else stringResource(R.string.usage_unreported),
                color = c.text,
                style = SmallStyle,
            )

            Section(stringResource(R.string.changed_files))
            if (files.isEmpty()) Text(stringResource(R.string.no_changed_files), color = c.dim, style = SmallStyle)
            for ((path, counts) in files) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Text(path.substringAfterLast('/'), color = c.text, style = MonoStyle)
                    Text(
                        " " + path.substringBeforeLast('/', ""),
                        color = c.dim,
                        style = MonoStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(" +${counts.first}", color = c.added, style = MonoStyle)
                    Text(" −${counts.second}", color = c.removed, style = MonoStyle)
                }
            }

            Section(stringResource(R.string.jump_to))
            if (said.isEmpty()) Text(stringResource(R.string.no_messages), color = c.dim, style = SmallStyle)
            for (u2 in said) {
                Text(
                    u2.text.lineSequence().firstOrNull().orEmpty(),
                    color = c.text,
                    style = BodyStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onJump(u2.key) }
                        .testTag("jump_${u2.key}")
                        .padding(vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, color = LocalLm.current.accent, style = SmallStyle, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
}

/** 这个会话改过的文件：路径 → 加、删的行数（成功的写、改才算）。 */
private fun changedFiles(items: List<ChatItem>): List<Pair<String, Pair<Int, Int>>> {
    val out = LinkedHashMap<String, Pair<Int, Int>>()
    for (item in items) {
        if (item !is ChatItem.Steps) continue
        for (step in item.steps) {
            if (step.status != StepStatus.DONE) continue
            for (d in step.diffs) {
                val (a, r) = out[d.path] ?: (0 to 0)
                out[d.path] = (a + d.added) to (r + d.removed)
            }
        }
    }
    return out.toList()
}

private fun money(amount: Double, currency: String): String =
    if (currency == "USD") String.format(Locale.ROOT, "$%.5f", amount) else String.format(Locale.ROOT, "%.5f %s", amount, currency)
