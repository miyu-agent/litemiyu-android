package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.BundledTool
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.ToolsHub
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「工具」（随应用带的工具的开关，核心 AD-107）：照终端设置的工具页（`settings/extras` 的 `tools_page`）和这里的技能页（[SkillsPage]）：
 * 一件一行，名字、开关，下面一行说明；上面一句说什么时候生效、和预设的关系。进页时取一次，取不成的有「重试」；开关一件发一次。
 */
@Composable
fun ToolsPage(engine: Engine, nav: Navigator) {
    val hub = remember(engine) { ToolsHub(engine.scope) { engine.client } }
    val state by hub.state.collectAsState()
    LaunchedEffect(hub) { hub.load() }
    SettingsPage(stringResource(R.string.tools_title), onBack = { nav.pop() }, scroll = false) {
        val failure = when (state.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        val problem = state.error ?: failure
        val list = state.list
        LazyColumn(Modifier.fillMaxSize().testTag("tools_list")) {
            item(key = "effect") { Hint(stringResource(R.string.tools_effect)) }
            if (problem != null) item(key = "error") { Banner(problem, warn = true, modifier = Modifier.testTag("tools_error")) }
            if (list == null) {
                item(key = "state") {
                    if (problem == null || state.loading) {
                        Working(stringResource(R.string.loading))
                    } else {
                        ActionRow {
                            BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "tools_retry") { hub.load() }
                        }
                    }
                }
                return@LazyColumn
            }
            items(list, key = { "t_" + it.name }) { t ->
                ToolRow(t, busy = state.busy == t.name, enabled = state.busy == null) { on -> hub.set(t.name, on) }
            }
        }
    }
}

/** 一行：名字、开关；下面一行说明（核心没给说明的只写命令名）。排法同技能页，整行点了也是开关。 */
@Composable
private fun ToolRow(t: BundledTool, busy: Boolean, enabled: Boolean, onSet: (Boolean) -> Unit) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    val below = if (t.summary.isNotBlank()) "${t.summary} · ${t.name}" else t.name
    SwitchRow(
        tag = "tool_${t.name}",
        title = t.shown,
        titleColor = c.text,
        below = AnnotatedString(below),
        busy = busy,
        onClick = if (enabled) ({ haptics.toggle(!t.on); onSet(!t.on) }) else null,
    ) {
        Switch(
            checked = t.on,
            onCheckedChange = { haptics.toggle(it); onSet(it) },
            enabled = enabled,
            modifier = Modifier.padding(start = 8.dp).testTag("switch_tool_${t.name}"),
        )
    }
}
