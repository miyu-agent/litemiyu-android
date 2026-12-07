package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.McpServer
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.McpHub
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「MCP」（docs/02 第三十节）：照终端设置的 MCP 页（`settings/extras.rs`、`ui/settings/extras.rs`）和技能页（[SkillsPage]）的写法：一个服务一行，名字、开关，
 * 下面一行暗色的状态（核心拼好的「命令 … · 上次获取到 N 个工具」）；关着的名字暗着（同终端）；写错的接在后面，红字一行一句（核心给的字）。
 * 上面一句说什么时候生效、和预设的关系（终端文档「查看和开关」）。整行点了也是开关。
 */
@Composable
fun McpPage(engine: Engine, nav: Navigator) {
    val hub = remember(engine) { McpHub(engine.scope) { engine.client } }
    val state by hub.state.collectAsState()
    LaunchedEffect(hub) { hub.load() }
    val c = LocalLm.current
    SettingsPage(stringResource(R.string.mcp_title), onBack = { nav.pop() }, scroll = false) {
        val failure = when (state.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        val problem = state.error ?: failure
        val list = state.list
        LazyColumn(Modifier.fillMaxSize().testTag("mcp_list")) {
            item(key = "effect") { Hint(stringResource(R.string.mcp_effect)) }
            if (problem != null) item(key = "error") { Banner(problem, warn = true, modifier = Modifier.testTag("mcp_error")) }
            if (list == null) {
                item(key = "state") {
                    if (problem == null || state.loading) Working(stringResource(R.string.loading)) else ActionRow {
                        BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "mcp_retry") { hub.load() }
                    }
                }
                return@LazyColumn
            }
            if (list.empty) item(key = "empty") { Hint(stringResource(R.string.mcp_empty), modifier = Modifier.testTag("mcp_empty")) }
            items(list.servers, key = { "s_" + it.name }) { s ->
                McpRow(s, busy = state.busy == s.name, enabled = state.busy == null) { on -> hub.set(s.name, on) }
            }
            itemsIndexed(list.broken, key = { i, _ -> "b_$i" }) { i, b ->
                Text(b, color = c.error, style = SmallStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("mcp_broken_$i"))
            }
        }
    }
}

/** 一行：名字、开关；下面一行状态。整行点了也是开关（同技能页）。 */
@Composable
private fun McpRow(s: McpServer, busy: Boolean, enabled: Boolean, onSet: (Boolean) -> Unit) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled) { haptics.toggle(!s.on); onSet(!s.on) }
            .testTag("mcp_${s.name}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.name, color = if (s.on) c.text else c.dim, style = BodyStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Switch(
                checked = s.on,
                onCheckedChange = { haptics.toggle(it); onSet(it) },
                enabled = enabled,
                modifier = Modifier.testTag("switch_mcp_${s.name}"),
            )
        }
        if (s.state.isNotBlank()) Text(s.state, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 2.dp))
        if (busy) Text(stringResource(R.string.saving), color = c.dim, style = SmallStyle)
    }
}
