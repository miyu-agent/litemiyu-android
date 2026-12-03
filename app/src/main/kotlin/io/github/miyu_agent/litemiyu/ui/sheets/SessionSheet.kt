package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.miyu_agent.litemiyu.ui.chat.UsageRing
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「这个会话」（顶栏 ⋯ 打开）：对应终端界面右边那一栏——工作目录、上下文、用量、改过的文件、跳到某一句用户的话。
 * 用量：核心带用量明细时照它写上下文、token 的明细、花费；旧的核心只有上下文的 token 数和窗口、花费。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionSheet(
    s: OpenSession,
    onJump: (key: String) -> Unit,
    onDismiss: () -> Unit,
    noFileAccess: Boolean = false,
    canChangeDir: Boolean = false,
    onPickDir: () -> Unit = {},
    onGrantFiles: () -> Unit = {},
) {
    val c = LocalLm.current
    val files = remember(s.items) { changedFiles(s.items) }
    val said = remember(s.items) { s.items.filterIsInstance<ChatItem.User>() }
    var diffOf by remember { mutableStateOf<String?>(null) }
    diffOf?.let { p -> FileDiffPage(p, s.cwd, s.items, onDismiss = { diffOf = null }) }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text(s.title ?: stringResource(R.string.untitled), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
            // 完整的会话编号（点了复制）、模型、重命名、导出…（SessionHead.kt）
            SessionHeadActions(s, onDismiss)

            Section(stringResource(R.string.work_dir))
            Text(s.cwd, color = c.text, style = SmallStyle)
            // 更换工作目录、授权文件访问（docs/02 第八节第 2 条：从空会话挪到这里）；和输入框「＋」菜单里的是同一套：
            // 换目录是在新的目录里开一个新会话，只有空会话能换（说过话的灰着、写原因）
            // 英文、大字体时两个按钮放不下一行：折到下一行（第一版一个按钮被挤成一个字母一行）
            FlowRow {
                TextButton(onClick = onPickDir, enabled = canChangeDir, modifier = Modifier.testTag("change_work_dir")) {
                    Text(stringResource(R.string.attach_change_dir))
                }
                if (noFileAccess) {
                    TextButton(onClick = onGrantFiles, modifier = Modifier.testTag("grant_files_entry")) { Text(stringResource(R.string.files_grant_all)) }
                }
            }
            // 说过话以后按钮灰着就够了，不另写一句「开始对话以后不能更换」（功能对照 3.4 第 4 条）
            if (noFileAccess) Text(stringResource(R.string.private_only), color = c.warn, style = SmallStyle)

            UsageSections(s)

            Section(stringResource(R.string.changed_files))
            if (files.isEmpty()) Text(stringResource(R.string.no_changed_files), color = c.dim, style = SmallStyle)
            for ((path, counts) in files) {
                // 点一行打开这个文件的差异页（同一文件的几次改动接在一起，终端 /files）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable { diffOf = path }
                        .testTag("changed_$path")
                        .padding(vertical = 2.dp),
                ) {
                    // 工作目录下面的写相对路径（同时间线上的那一行）。
                    val shown = when (val r = StepLines.relative(path, s.cwd)) {
                        is Subject.Text -> r.text
                        Subject.WorkDir -> path
                    }
                    Text(
                        shown,
                        color = c.text,
                        style = SmallStyle,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(" +${counts.first}", color = c.added, style = SmallStyle)
                    Text(" −${counts.second}", color = c.removed, style = SmallStyle)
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

/** 上下文、用量两段（[UsageSections]）。 */
@Composable
private fun UsageSections(s: OpenSession) {
    val c = LocalLm.current
    val ext = s.sessionUsage
    val cell = remember(s.sessionUsage, s.usage, s.compacting) { UsageCell.of(s) }
    Section(stringResource(R.string.context))
    val ctx = ext?.context
    val used = ctx?.used ?: s.usage?.used
    val window = ctx?.window ?: s.usage?.size
    if (used == null) {
        Text(stringResource(R.string.usage_unreported), color = c.dim, style = SmallStyle)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            cell.ring?.let { UsageRing(it, Modifier.padding(end = 8.dp).size(16.dp)) }
            Text(
                if (window != null && window > 0) {
                    stringResource(R.string.context_value, Format.plain(used), Format.plain(window), Format.percent(used, window))
                } else {
                    Format.plain(used)
                },
                color = c.text,
                style = SmallStyle,
            )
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
        // 压缩、缓存断裂几次（照终端 /status 的「压缩」「缓存断裂 N 次」）
        ext.compactions?.let { stringResource(R.string.usage_compactions, it) },
        ext.cacheBreaks?.let { stringResource(R.string.usage_breaks, it) },
    ).ifEmpty { ext.parts }
    for (l in lines) Text(l, color = c.text, style = SmallStyle, modifier = Modifier.padding(vertical = 1.dp))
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
