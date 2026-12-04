package io.github.miyu_agent.litemiyu.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.linux.FailureKind
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.linux.LinuxTask
import io.github.miyu_agent.litemiyu.linux.TaskAction
import io.github.miyu_agent.litemiyu.linux.TaskActions
import io.github.miyu_agent.litemiyu.linux.TaskPhase
import io.github.miyu_agent.litemiyu.linux.ToolsFailure
import io.github.miyu_agent.litemiyu.platform.LinuxNotice
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.sheets.ContextBar
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 在做的 [task] 卡住了没有（[LinuxTask.stalledFor]）。只在下载、装 Python 和 git 时每秒看一眼，值只在「卡住、没卡住」之间变时才让
 * 页面重画（不是每秒重画）。
 */
@Composable
fun rememberStalled(task: LinuxTask?): State<Boolean> {
    val watch = task != null && task.active && (task.phase == TaskPhase.DOWNLOAD || task.phase == TaskPhase.TOOLS)
    return produceState(false, task, watch) {
        value = false
        val t = task?.takeIf { watch } ?: return@produceState
        while (true) {
            value = t.stalledFor(SystemClock.elapsedRealtime()) != null
            delay(1000)
        }
    }
}

/**
 * 一件装的事的卡片（引导那一步、设置页上面）：在做的写走到哪、一根进度条（数变了才重画，没有一直在走的动画；不知道百分比时
 * 只写已用多少秒，每秒换一次字）、下了多少；卡住了写明（[stalled]）。结束了的写结果（没成的写原因、下了多少留着）。
 * 按钮照 [TaskActions]：[onboarding] 时有「跳过」（[onSkip]：先取消在做的，再进下一步）和「换一个发行版」（[onOther]），设置里有「关闭」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InstallCard(
    hub: LinuxHub,
    task: LinuxTask,
    stalled: Boolean,
    onboarding: Boolean,
    onSkip: () -> Unit = {},
    onOther: () -> Unit = {},
) {
    val c = LocalLm.current
    val d = hub.linux.table[task.id] ?: return
    val name = distroTitle(d)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("install_card"),
    ) {
        if (task.active) Running(task, name, stalled) else Ended(task, name, onboarding)
        val actions = TaskActions.of(task, onboarding, stalled)
        if (actions.isNotEmpty()) {
            // 「换一个发行版」「关闭」在前面单独一块；「跳过」「取消」和「重试」一组、永远并排（放不下时整组换到下一行，不拆开）
            val (lead, main) = actions.partition { it == TaskAction.OTHER || it == TaskAction.DISMISS }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                for (a in lead) ActionButton(hub, task, a, primary = false, onSkip, onOther)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in main) ActionButton(hub, task, a, primary = a == main.last() && a in AGAIN, onSkip, onOther)
                }
            }
        }
    }
}

@Composable
private fun ActionButton(hub: LinuxHub, task: LinuxTask, a: TaskAction, primary: Boolean, onSkip: () -> Unit, onOther: () -> Unit) {
    val text = stringResource(label(a))
    val click: () -> Unit = {
        when (a) {
            TaskAction.OTHER -> {
                hub.jobs.dismiss(task.id)
                onOther()
            }
            TaskAction.DISMISS -> hub.jobs.dismiss(task.id)
            TaskAction.CANCEL -> hub.cancel(task.id)
            TaskAction.SKIP -> {
                if (task.active) hub.cancel(task.id)
                onSkip()
            }
            TaskAction.RETRY -> if (task.active) hub.jobs.restart(task.id) else retry(hub, task)
            TaskAction.RESUME, TaskAction.SETUP_TOOLS -> retry(hub, task)
        }
    }
    val mod = Modifier.heightIn(min = 48.dp).testTag("linux_" + a.name.lowercase())
    when {
        primary && !task.active -> Button(onClick = click, modifier = mod) { Text(text) }
        primary || a == TaskAction.CANCEL -> OutlinedButton(onClick = click, modifier = mod) { Text(text) }
        else -> TextButton(onClick = click, modifier = mod) { Text(text) }
    }
}

private val AGAIN = setOf(TaskAction.RETRY, TaskAction.RESUME, TaskAction.SETUP_TOOLS)

private fun label(a: TaskAction): Int = when (a) {
    TaskAction.OTHER -> R.string.linux_choose_other
    TaskAction.DISMISS -> R.string.dismiss
    TaskAction.CANCEL -> R.string.linux_cancel_install
    TaskAction.SKIP -> R.string.skip
    TaskAction.RETRY -> R.string.retry
    TaskAction.RESUME -> R.string.linux_resume
    TaskAction.SETUP_TOOLS -> R.string.linux_setup_tools
}

/** 在做的：名字、走到哪和百分比、进度条、下了多少（或者包管理器的最后一行）、已用多久；卡住了一句警告色的说明。 */
@Composable
private fun Running(task: LinuxTask, name: String, stalled: Boolean) {
    val c = LocalLm.current
    Text(name, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium)
    val stage = stringResource(LinuxNotice.stageText(task.phase, task.tools?.stage))
    val f = task.fraction
    val percent = f?.takeIf { task.phase != TaskPhase.FINISH }?.let { " ${(it * 100).toInt()}%" }.orEmpty()
    Text(stage + percent, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).testTag("install_stage"))
    // 不知道百分比的一段（更新软件列表）不画条：空着的条像是卡在 0
    if (f != null) {
        ContextBar(
            used = (f * 1000).toLong(),
            window = 1000,
            linePercent = null,
            fill = c.accent,
            track = c.faint.copy(alpha = 0.25f),
            mark = c.dim,
        )
    }
    val detail = when (task.phase) {
        TaskPhase.DOWNLOAD -> if (task.total > 0) stringResource(R.string.linux_of, bytesLabel(task.done), bytesLabel(task.total)) else null
        TaskPhase.UNPACK -> stringResource(R.string.linux_unpacked, bytesLabel(task.done), bytesLabel(task.total))
        TaskPhase.TOOLS -> task.tools?.line
        else -> null
    }
    if (detail != null) {
        Text(
            detail,
            color = c.dim,
            style = if (task.phase == TaskPhase.TOOLS) MonoStyle else SmallStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("install_detail"),
        )
    }
    if (f == null && task.phase != TaskPhase.WAITING) Elapsed(task.since)
    if (stalled) {
        val text = if (task.phase == TaskPhase.TOOLS) {
            stringResource(R.string.linux_stalled_tools, (LinuxTask.STALL_TOOLS_MS / 1000).toInt())
        } else {
            stringResource(R.string.linux_stalled_download, (LinuxTask.STALL_DOWNLOAD_MS / 1000).toInt())
        }
        Text(text, color = c.warn, style = SmallStyle, modifier = Modifier.padding(top = 6.dp).testTag("install_stalled"))
    }
}

/** 结束了的：结果（没成的写原因）；下载停在半路的写下了多少留着；引导里写跳过以后在哪里接着装；说不清的原因能展开看细节。 */
@Composable
private fun Ended(task: LinuxTask, name: String, onboarding: Boolean) {
    val c = LocalLm.current
    val ok = task.failure == null || task.failure.tools == ToolsFailure.UNSUPPORTED
    // 发行版没装成的那句话里没有名字（装好了、Python 和 git 没装上的句子里有）：上面照在做时一样写名字
    if (task.phase == TaskPhase.FAILED) Text(name, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium)
    Text(
        resultText(task, name),
        color = if (ok) c.good else if (cancelled(task)) c.text else c.error,
        style = BodyStyle,
        modifier = Modifier.testTag(if (ok) "install_ok" else "install_failed"),
    )
    val kept = TaskActions.kept(task)
    val notes = buildList {
        if (kept != null) add(stringResource(R.string.linux_kept, bytesLabel(kept.first), bytesLabel(kept.second)))
        if (onboarding && !ok) add(stringResource(if (task.phase == TaskPhase.FAILED) R.string.linux_skip_note else R.string.linux_skip_note_tools))
    }
    for (n in notes) Text(n, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 4.dp).testTag("install_note"))
    // 细节（英文的原话、包管理器的最后几行）只在原因说不清的两种有：解包出错、包管理器报错；收着，点了才展开
    val f = task.failure
    val detail = f?.takeIf { it.install == FailureKind.UNPACK || it.tools == ToolsFailure.FAILED }?.detail?.takeIf { it.isNotBlank() }
    if (detail != null) {
        var open by rememberSaveable(task.id, task.since) { mutableStateOf(false) }
        TextButton(onClick = { open = !open }, modifier = Modifier.heightIn(min = 48.dp).testTag("install_details")) {
            Text(stringResource(if (open) R.string.linux_hide_details else R.string.linux_show_details))
        }
        if (open) Text(detail, color = c.dim, style = MonoStyle, maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
}

/** 重来：发行版没装成的重新装（下了的接着下），Python、git 没装上的只装它们。 */
fun retry(hub: LinuxHub, task: LinuxTask) {
    if (task.failure?.tools != null) hub.setupTools(task.id) else hub.install(task.id, task.withTools)
}

@Composable
fun resultText(task: LinuxTask, name: String): String {
    val f = task.failure
    if (f == null) {
        return when {
            task.toolsOnly -> stringResource(R.string.linux_tools_done, name)
            task.withTools -> stringResource(R.string.linux_done_tools, name)
            else -> stringResource(R.string.linux_done, name)
        }
    }
    f.tools?.let {
        return stringResource(
            when (it) {
                ToolsFailure.NETWORK -> R.string.linux_tools_fail_network
                ToolsFailure.NO_SPACE -> R.string.linux_tools_fail_no_space
                ToolsFailure.FAILED -> R.string.linux_tools_fail_failed
                ToolsFailure.CANCELLED -> R.string.linux_tools_fail_cancelled
                ToolsFailure.UNSUPPORTED -> R.string.linux_tools_fail_unsupported
            },
            name,
        )
    }
    return stringResource(
        when (f.install) {
            FailureKind.NETWORK -> R.string.linux_fail_network
            FailureKind.CHECKSUM -> R.string.linux_fail_checksum
            FailureKind.NO_SPACE -> R.string.linux_fail_no_space
            FailureKind.UNSUPPORTED_FORMAT -> R.string.linux_fail_format
            FailureKind.CANCELLED -> R.string.linux_fail_cancelled
            FailureKind.UNAVAILABLE -> R.string.linux_fail_unavailable
            FailureKind.UNPACK, null -> R.string.linux_fail_unpack
        },
    )
}

/** 「已用 12s」：每秒换一次字（只这一行重画）。 */
@Composable
private fun Elapsed(since: Long) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(since) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    // 和收起那一行的用时同一种写法（12s、1m 3s）
    Text(stringResource(R.string.linux_elapsed, Format.seconds((now - since).coerceAtLeast(0))), color = LocalLm.current.dim, style = SmallStyle)
}

/** 是人取消的（结果用正文色，不用出错的红）。 */
fun cancelled(task: LinuxTask): Boolean = task.failure?.install == FailureKind.CANCELLED || task.failure?.tools == ToolsFailure.CANCELLED
