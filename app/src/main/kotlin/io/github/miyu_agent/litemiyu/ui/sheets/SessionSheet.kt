package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.engine.UsageCell
import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「这个会话」（顶栏 ⋯、状态行的用量那一格打开）：关于这个会话的信息——工作目录、上下文、用量（终端界面右边那一栏）。
 * 跳转消息、文件修改在输入框「＋」的菜单里（docs/02 第十二节第 5 条）。
 * 用量：核心带用量明细时照它写上下文、token 的明细、花费；旧的核心只有上下文的 token 数和窗口、花费。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionSheet(
    s: OpenSession,
    onDismiss: () -> Unit,
    noFileAccess: Boolean = false,
    canChangeDir: Boolean = false,
    onPickDir: () -> Unit = {},
    onGrantFiles: () -> Unit = {},
) {
    val c = LocalLm.current
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text(s.title ?: stringResource(R.string.untitled), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
            s.sessionId?.let { Text("#" + it.takeLast(8), color = c.dim, style = SmallStyle) }

            Section(stringResource(R.string.work_dir))
            Text(s.cwd, color = c.text, style = SmallStyle)
            // 更换工作目录、授权文件访问（docs/02 第八节第 2 条：从空会话挪到这里）；和输入框「＋」菜单里的是同一套：
            // 换目录是在新的目录里开一个新会话，只有空会话能换（说过话的灰着、写原因）
            Row {
                TextButton(onClick = onPickDir, enabled = canChangeDir, modifier = Modifier.testTag("change_work_dir")) {
                    Text(stringResource(R.string.attach_change_dir))
                }
                if (noFileAccess) {
                    TextButton(onClick = onGrantFiles, modifier = Modifier.testTag("grant_files_entry")) { Text(stringResource(R.string.files_grant_all)) }
                }
            }
            if (!canChangeDir) Text(stringResource(R.string.attach_change_dir_locked), color = c.dim, style = SmallStyle)
            if (noFileAccess) Text(stringResource(R.string.private_only), color = c.warn, style = SmallStyle)

            UsageSections(s)

        }
    }
}

/** 上下文、用量两段（[UsageSections]）。 */
@Composable
private fun UsageSections(s: OpenSession) {
    val c = LocalLm.current
    val ext = s.sessionUsage
    val cell = remember(s.sessionUsage, s.usage, s.compacting) { UsageCell.of(s) }
    val ctx = ext?.context
    val used = ctx?.used ?: s.usage?.used
    val window = ctx?.window ?: s.usage?.size
    // 标题一行，右边写用了多少 / 窗口（几成）；下面一条进度条（miyu-web `.ctx-pop-head` 和 `.ctx-bar`）
    val stuck = cell.state == ContextState.OVER || cell.state == ContextState.FAILED || cell.state == ContextState.OTHER
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
        Section(stringResource(R.string.context))
        Spacer(Modifier.weight(1f))
        if (used != null) {
            Text(
                if (window != null && window > 0) {
                    stringResource(R.string.context_value, Format.plain(used), Format.plain(window), Format.percent(used, window))
                } else {
                    Format.plain(used)
                },
                color = if (stuck) c.error else c.dim,
                style = SmallStyle,
                modifier = Modifier.padding(bottom = 2.dp).testTag("context_value"),
            )
        }
    }
    if (used == null) {
        Text(stringResource(R.string.usage_unreported), color = c.dim, style = SmallStyle)
    } else {
        if (window != null && window > 0) {
            ContextBar(used, window, ctx?.compactionLine, fill = if (stuck) c.error else c.accent, track = c.faint.copy(alpha = 0.25f), mark = c.dim)
        }
        val state = when (cell.state) {
            null -> null
            ContextState.COMPACTING -> stringResource(R.string.compacting)
            ContextState.OVER -> stringResource(R.string.usage_over)
            ContextState.FAILED, ContextState.OTHER -> stringResource(R.string.usage_failed)
        }
        state?.let { Text(it, color = c.error, style = SmallStyle) }
        ctx?.compactionLine?.let { Text(stringResource(R.string.usage_line, it.toString()), color = c.dim, style = SmallStyle) }
    }

    Section(stringResource(R.string.usage))
    if (ext == null) {
        val cost = s.usage?.cost?.takeIf { it.amount > 0 }
        Text(
            if (cost != null) stringResource(R.string.spent, Format.money(cost.amount, cost.currency))
            else stringResource(R.string.usage_unreported),
            color = c.text,
            style = SmallStyle,
        )
        return
    }
    val lines = listOfNotNull(
        ext.total?.let { stringResource(R.string.usage_total, Format.plain(it)) },
        if (ext.input != null && ext.output != null) stringResource(R.string.usage_split, Format.plain(ext.input), Format.plain(ext.output)) else null,
        if (ext.cacheRead != null || ext.cacheWrite != null) {
            stringResource(R.string.usage_cache, Format.plain(ext.cacheRead ?: 0), Format.plain(ext.cacheWrite ?: 0))
        } else {
            null
        },
        ext.cost?.let { stringResource(R.string.spent, it) },
    ).ifEmpty { ext.parts }
    for (l in lines) Text(l, color = c.text, style = SmallStyle, modifier = Modifier.padding(vertical = 1.dp))
}

@Composable
internal fun Section(title: String) {
    Text(title, color = LocalLm.current.accent, style = SmallStyle, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
}
