package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.linux.DistroState
import io.github.miyu_agent.litemiyu.linux.DistroStatus
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.linux.LinuxProcs
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.launch

/**
 * 设置「Linux 环境」（docs/03、docs/02 第十九节）：在装的、装好的（哪个是正在用的、各占多大、有没有 Python 和 git、删）、
 * 装别的（同引导的清单）、「在 Linux 环境里运行命令」的开关（核心没接上时照实写「需要新的核心」）。
 */
@Composable
fun LinuxPage(hub: LinuxHub, core: CoreStatus, nav: Navigator) {
    val c = LocalLm.current
    val states by hub.states.collectAsState()
    val tasks by hub.jobs.tasks.collectAsState()
    val free by hub.free.collectAsState()
    val deleting by hub.deleting.collectAsState()
    val tools by hub.tools.collectAsState()
    val runOn by hub.runCommands.collectAsState()
    LaunchedEffect(Unit) { hub.refresh() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var withTools by rememberSaveable { mutableStateOf(true) }
    var asking by remember { mutableStateOf<Ask?>(null) }
    val scope = rememberCoroutineScope()

    // 点「删除」：有在装的先说取消；里面有命令在跑的先说是哪几条、怎么停；都没有才问要不要删
    fun askDelete(s: DistroState) {
        scope.launch {
            val id = s.distro.id
            asking = when {
                hub.jobs.isActive(id) -> Ask.Installing(s)
                else -> hub.running(id).takeIf { it.isNotEmpty() }?.let { Ask.Busy(s, it) } ?: Ask.Delete(s)
            }
        }
    }

    SettingsPage(stringResource(R.string.linux_title), onBack = { nav.pop() }) {
        Hint(stringResource(R.string.linux_page_sub))
        for (t in tasks) {
            key(t.id) {
                val stalled by rememberStalled(t)
                InstallCard(hub, t, stalled, onboarding = false)
            }
        }
        val list = states
        if (list == null) {
            Working(stringResource(R.string.loading))
            return@SettingsPage
        }
        val installed = list.filter { it.status is DistroStatus.Ready }
        if (installed.isNotEmpty()) {
            SectionLabel(stringResource(R.string.linux_installed_section))
            for (s in installed) {
                InstalledRow(
                    s,
                    hasTools = s.distro.id in tools,
                    deleting = s.distro.id in deleting,
                    busy = hub.jobs.isActive(s.distro.id),
                    toolsSupported = hub.toolsSupported(s.distro.id),
                    onUse = { hub.setActive(s.distro.id) },
                    onTools = { hub.setupTools(s.distro.id) },
                    onDelete = { askDelete(s) },
                )
            }
        }

        val rest = list.filter { it.status !is DistroStatus.Ready && !hub.jobs.isActive(it.distro.id) }
        if (rest.isNotEmpty()) {
            SectionLabel(stringResource(if (installed.isEmpty()) R.string.linux_pick_section else R.string.linux_more_section))
            val pickable = rest.filter { it.distro.abiFor(hub.linux.abis) != null }
            val chosen = selected?.takeIf { id -> rest.any { it.distro.id == id } }
                ?: (pickable.firstOrNull { it.distro.recommended } ?: pickable.firstOrNull())?.distro?.id
            DistroPicker(hub, rest, chosen, { selected = it }, withTools, { withTools = it }, free)
            val chosenState = rest.firstOrNull { it.distro.id == chosen }
            if (chosenState != null) {
                val short = shortBy(hub, chosenState.distro, rest, withTools, free)
                val partial = chosenState.status as? DistroStatus.Partial
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (partial != null) {
                        TextButton(
                            onClick = { asking = Ask.Download(chosenState) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("delete_download"),
                        ) { Text(stringResource(R.string.linux_delete_download), color = c.error) }
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { hub.install(chosenState.distro.id, withTools && hub.toolsSupported(chosenState.distro.id)) },
                        enabled = short == null,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("install"),
                    ) { Text(stringResource(if (partial != null) R.string.linux_resume else R.string.linux_install)) }
                }
            }
        }

        val active = installed.firstOrNull { it.active }
        SectionLabel(stringResource(R.string.linux_run_section))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Switch) { hub.setRunCommands(!runOn) }
                .testTag("linux_run")
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val note = when {
                active == null -> stringResource(R.string.linux_run_none)
                runOn -> stringResource(R.string.linux_run_on, distroTitle(active.distro))
                else -> stringResource(R.string.linux_run_off)
            }
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.linux_run_title), color = c.text, style = BodyStyle)
                Text(note, color = c.dim, style = SmallStyle)
            }
            Switch(checked = runOn, onCheckedChange = null)
        }
        // 核心那一头还没接上（握手没有 `_meta.litemiyu.linux`）：照实写，不装作已经生效
        if (linuxNeedsCore(core)) Banner(stringResource(R.string.linux_run_needs_core), warn = true)
    }

    when (val a = asking) {
        null -> Unit
        is Ask.Delete -> {
            val d = a.state.distro
            val bytes = (a.state.status as? DistroStatus.Ready)?.bytes ?: 0L
            val next = if (a.state.active) hub.nextActive(d.id)?.let { id -> hub.linux.table[id]?.let { distroTitle(it) } } else null
            val after = when {
                !a.state.active -> null
                next != null -> stringResource(R.string.linux_delete_next, next)
                else -> stringResource(R.string.linux_delete_android)
            }
            AskDialog(
                title = stringResource(R.string.linux_delete_ask, distroTitle(d)),
                text = listOfNotNull(stringResource(R.string.linux_delete_text, bytesLabel(bytes)), after).joinToString("\n\n"),
                confirm = stringResource(R.string.remove),
                danger = true,
                onConfirm = {
                    asking = null
                    hub.delete(d.id)
                },
                onDismiss = { asking = null },
            )
        }
        is Ask.Download -> AskDialog(
            title = stringResource(R.string.linux_delete_download_ask, distroTitle(a.state.distro)),
            text = stringResource(R.string.linux_delete_download_text),
            confirm = stringResource(R.string.remove),
            danger = true,
            onConfirm = {
                asking = null
                hub.delete(a.state.distro.id)
            },
            onDismiss = { asking = null },
        )
        is Ask.Installing -> AskDialog(
            title = stringResource(R.string.linux_busy_title, distroTitle(a.state.distro)),
            text = stringResource(R.string.linux_busy_installing),
            confirm = stringResource(R.string.linux_cancel_install),
            danger = true,
            onConfirm = {
                asking = null
                hub.cancel(a.state.distro.id)
            },
            onDismiss = { asking = null },
        )
        is Ask.Busy -> BusyDialog(
            a,
            onStop = {
                scope.launch {
                    hub.stop(a.running)
                    // 停下以后再看一眼：都停了就接着问要不要删
                    val left = hub.running(a.state.distro.id)
                    asking = if (left.isEmpty()) Ask.Delete(a.state) else Ask.Busy(a.state, left)
                }
            },
            onDismiss = { asking = null },
        )
    }
}

/** 「需要新的核心」要不要写：握手里没有 `_meta.litemiyu.linux`（核心还没接上规格）、核心没起来时写。 */
fun linuxNeedsCore(core: CoreStatus): Boolean = (core as? CoreStatus.Ready)?.linux != true

/** 删之前要问的几种。 */
private sealed interface Ask {
    val state: DistroState

    class Delete(override val state: DistroState) : Ask
    class Download(override val state: DistroState) : Ask
    class Installing(override val state: DistroState) : Ask
    class Busy(override val state: DistroState, val running: List<LinuxProcs.Running>) : Ask
}

@Composable
private fun BusyDialog(a: Ask.Busy, onStop: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(stringResource(R.string.linux_busy_title, distroTitle(a.state.distro))) },
        text = {
            Column {
                Text(stringResource(R.string.linux_busy_text), color = c.text, style = BodyStyle)
                for (r in a.running.take(5)) Text(r.label, color = c.dim, style = MonoStyle, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                Text(stringResource(R.string.linux_busy_after), color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onStop, modifier = Modifier.testTag("confirm")) { Text(stringResource(R.string.linux_busy_stop), color = c.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss")) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * 装好的一个：单选（正在用的），名字和版本，下面「正在用 · 占 450 MB · 有 Python 和 git」；右边「删除」。没有 Python、git 的
 * 下面一个「装 Python 和 git」（这一刻在给它装的不画，进度在上面的卡片里）。
 */
@Composable
private fun InstalledRow(
    s: DistroState,
    hasTools: Boolean,
    deleting: Boolean,
    busy: Boolean,
    toolsSupported: Boolean,
    onUse: () -> Unit,
    onTools: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = LocalLm.current
    val d = s.distro
    val bytes = (s.status as? DistroStatus.Ready)?.bytes ?: 0L
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = !s.active && !deleting, role = Role.RadioButton, onClick = onUse)
            .testTag("installed_${d.id}")
            .padding(start = 4.dp, end = 8.dp),
    ) {
        RadioButton(selected = s.active, onClick = null, enabled = !deleting, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(distroTitle(d), color = c.text, style = BodyStyle, fontWeight = if (s.active) FontWeight.Medium else null)
            val parts = buildList {
                if (deleting) {
                    add(stringResource(R.string.linux_deleting))
                } else {
                    if (s.active) add(stringResource(R.string.linux_in_use))
                    add(stringResource(R.string.linux_used, bytesLabel(bytes)))
                    add(stringResource(if (hasTools) R.string.linux_has_tools else R.string.linux_no_tools))
                }
            }
            Text(parts.joinToString(" · "), color = c.dim, style = SmallStyle)
        }
        TextButton(onClick = onDelete, enabled = !deleting, modifier = Modifier.heightIn(min = 48.dp).testTag("delete_${d.id}")) {
            Text(stringResource(R.string.remove), color = if (deleting) c.dim else c.error)
        }
    }
    if (!hasTools && !busy && !deleting && toolsSupported) {
        OutlinedButton(
            onClick = onTools,
            modifier = Modifier.padding(start = 56.dp, bottom = 8.dp).heightIn(min = 48.dp).testTag("tools_${d.id}"),
        ) { Text(stringResource(R.string.linux_setup_tools)) }
    }
}
