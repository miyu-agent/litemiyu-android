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
import io.github.miyu_agent.litemiyu.platform.LanguageTable
import io.github.miyu_agent.litemiyu.ui.LocalUiLanguage

/** 大小给人看（和附件区同一种写法：1024 进位）。 */
fun bytesLabel(bytes: Long): String = AttachRules.sizeLabel(bytes)

/** 发行版表里的名字、说明用哪种语言的那一份：照定下来的界面语言（[LocalUiLanguage]，docs/04-多语言.md）。 */
@Composable
fun wordsKey(): String = LanguageTable.words(LocalUiLanguage.current)

/** 「Ubuntu 26.04.1」。 */
@Composable
fun distroTitle(d: Distro): String = "${d.name.pick(wordsKey())} ${d.version}"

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
            add(d.summary.pick(wordsKey()))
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
            stringResource(R.string.linux_short, bytesLabel(short), bytesLabel(need), bytesLabel(free), bytesLabel(LinuxSpace.RESERVE)),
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
