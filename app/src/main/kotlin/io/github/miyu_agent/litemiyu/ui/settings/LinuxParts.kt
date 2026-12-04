package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.linux.Distro
import io.github.miyu_agent.litemiyu.linux.DistroState
import io.github.miyu_agent.litemiyu.linux.DistroStatus
import io.github.miyu_agent.litemiyu.linux.FailureKind
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.linux.LinuxSpace
import io.github.miyu_agent.litemiyu.linux.LinuxTask
import io.github.miyu_agent.litemiyu.linux.TaskPhase
import io.github.miyu_agent.litemiyu.linux.ToolsFailure
import io.github.miyu_agent.litemiyu.media.AttachRules
import io.github.miyu_agent.litemiyu.platform.LinuxNotice
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.sheets.ContextBar
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.compose.ui.platform.LocalConfiguration

/** 大小给人看（和附件区同一种写法：1024 进位）。 */
fun bytesLabel(bytes: Long): String = AttachRules.sizeLabel(bytes)

/** 界面现在是不是中文（发行版表里的名字、说明各有两份）。 */
@Composable
fun chineseUi(): Boolean = LocalConfiguration.current.locales[0].language == "zh"

/** 「Ubuntu 26.04.1」。 */
@Composable
fun distroTitle(d: Distro): String = "${d.name.pick(chineseUi())} ${d.version}"

/**
 * 选一个发行版装（首次引导那一步、设置里「安装别的发行版」共用）：单选的清单（名字、「推荐」、一句说明、下载多大、装好约多大；
 * 上次没装完的写下了多少），「同时装好 Python 和 git」，手机还剩多少；空间不够时写还差多少（[LinuxSpace]）。
 * 按钮不在这里：引导用一步下面那排，设置页在清单下面。
 */
@Composable
fun DistroPicker(
    hub: LinuxHub,
    states: List<DistroState>,
    selected: String?,
    onSelect: (String) -> Unit,
    withTools: Boolean,
    onWithTools: (Boolean) -> Unit,
    free: Long,
) {
    val c = LocalLm.current
    for (s in states) {
        val d = s.distro
        val sizes = LinuxSpace.sizes(d, hub.linux.abis)
        val pickable = sizes.download != null
        val partial = s.status as? DistroStatus.Partial
        val lines = buildList {
            add(d.summary.pick(chineseUi()))
            if (sizes.download == null) add(stringResource(R.string.linux_no_abi, hub.linux.abis.firstOrNull().orEmpty()))
            else add(stringResource(R.string.linux_sizes, bytesLabel(sizes.download), bytesLabel(sizes.installed)))
            if (partial != null && partial.total > 0) add(stringResource(R.string.linux_partial, bytesLabel(partial.bytes), bytesLabel(partial.total)))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = pickable && selected != d.id, role = Role.RadioButton) { onSelect(d.id) }
                .testTag("distro_${d.id}")
                .padding(start = 4.dp, end = 16.dp),
        ) {
            RadioButton(selected = selected == d.id, onClick = null, enabled = pickable, modifier = Modifier.padding(horizontal = 12.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        distroTitle(d),
                        color = if (pickable) c.text else c.dim,
                        style = BodyStyle,
                        fontWeight = if (selected == d.id) FontWeight.Medium else null,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (d.recommended) {
                        Text(
                            stringResource(R.string.linux_recommended),
                            color = c.accent,
                            style = SmallStyle,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                for (line in lines) Text(line, color = c.dim, style = SmallStyle)
            }
        }
    }
    val chosen = states.firstOrNull { it.distro.id == selected }?.distro
    val toolsSize = chosen?.let { LinuxSpace.sizes(it, hub.linux.abis).tools }
    if (chosen != null && hub.toolsSupported(chosen.id)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Checkbox) { onWithTools(!withTools) }
                .testTag("with_tools")
                .padding(start = 4.dp, end = 16.dp),
        ) {
            Checkbox(checked = withTools, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(stringResource(R.string.linux_with_tools), color = c.text, style = BodyStyle)
                if (toolsSize != null) Text(stringResource(R.string.linux_with_tools_note, bytesLabel(toolsSize)), color = c.dim, style = SmallStyle)
            }
        }
    }
    SpaceLine(hub, chosen, states, withTools, free)
}

/** 手机还剩多少；装 [chosen] 不够时写还差多少。 */
@Composable
private fun SpaceLine(hub: LinuxHub, chosen: Distro?, states: List<DistroState>, withTools: Boolean, free: Long) {
    if (chosen == null) return
    val short = shortBy(hub, chosen, states, withTools, free)
    if (short == null) {
        Hint(stringResource(R.string.linux_free, bytesLabel(free)), modifier = Modifier.testTag("linux_free"))
    } else {
        val need = short + free
        Hint(
            stringResource(R.string.linux_short, bytesLabel(short), bytesLabel(need), bytesLabel(free)),
            color = LocalLm.current.error,
            modifier = Modifier.testTag("linux_short"),
        )
    }
}

/** 装 [d] 还差多少空间（够了是 null）。 */
fun shortBy(hub: LinuxHub, d: Distro, states: List<DistroState>, withTools: Boolean, free: Long): Long? {
    val have = (states.firstOrNull { it.distro.id == d.id }?.status as? DistroStatus.Partial)?.bytes ?: 0L
    return LinuxSpace.shortBy(LinuxSpace.need(d, hub.linux.abis, have, withTools && hub.toolsSupported(d.id)), free)
}

/**
 * 一件装的事的卡片（引导那一步、设置页上面）：在做的写走到哪、一根进度条（数变了才重画，没有一直在走的动画；不知道百分比时
 * 只写已用多少秒，每秒换一次字）、下了多少，带「取消安装」；结束了的写结果（没成的写原因），带「重试」和「关闭」。
 * [onRetry] 是 null 时不画「重试」（引导里重试在下面那排按钮上）；[onDismiss] 同理。
 */
@Composable
fun InstallCard(hub: LinuxHub, task: LinuxTask, onRetry: (() -> Unit)?, onDismiss: (() -> Unit)?) {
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
        if (task.active) {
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
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                OutlinedButton(onClick = { hub.cancel(task.id) }, modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_install")) {
                    Text(stringResource(R.string.linux_cancel_install))
                }
            }
        } else {
            val ok = task.failure == null
            Text(
                resultText(task, name),
                color = if (ok) c.good else if (cancelled(task)) c.text else c.error,
                style = BodyStyle,
                modifier = Modifier.testTag(if (ok) "install_ok" else "install_failed"),
            )
            val fail = task.failure
            // 细节（英文的原话、包管理器的最后几行）只在原因说不清的两种给：解包出错、包管理器报错；没网、取消、空间不够上面那句已经说全了
            val detail = fail?.takeIf { it.install == FailureKind.UNPACK || it.tools == ToolsFailure.FAILED }?.detail?.takeIf { it.isNotBlank() }
            if (detail != null) {
                Text(detail, color = c.dim, style = MonoStyle, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
            if (onRetry != null || onDismiss != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    onDismiss?.let { TextButton(onClick = it, modifier = Modifier.heightIn(min = 48.dp).testTag("dismiss_install")) { Text(stringResource(R.string.dismiss)) } }
                    onRetry?.let {
                        OutlinedButton(onClick = it, modifier = Modifier.heightIn(min = 48.dp).testTag("retry_install")) {
                            Text(stringResource(retryLabel(task)))
                        }
                    }
                }
            }
        }
    }
}

/** 没成的那件「重试」按钮上写什么：取消了的是「继续安装」，Python、git 没装上的是「装 Python 和 git」，别的是「重试」。 */
fun retryLabel(task: LinuxTask): Int = when {
    task.failure?.install == FailureKind.CANCELLED -> R.string.linux_resume
    task.failure?.tools != null -> R.string.linux_setup_tools
    else -> R.string.retry
}

/** 结束了的那件要不要给「重试」：装好了、没有什么没装上的不给；这个发行版不会装 Python、git 的不给。 */
fun canRetry(task: LinuxTask): Boolean {
    val f = task.failure ?: return false
    if (f.tools == ToolsFailure.UNSUPPORTED) return false
    return f.install != FailureKind.UNAVAILABLE && f.install != FailureKind.UNSUPPORTED_FORMAT
}

/** 重试：发行版没装成的重新装（下了的接着下），Python、git 没装上的只装它们。 */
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
