package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import io.github.miyu_agent.litemiyu.acp.Skill
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.SkillsHub
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「技能」（docs/02 第二十四节）：照终端设置的技能页（`settings/extras.rs`，文字 `resources/tui/settings` 的 `extras`）：一个技能一行，
 * 名字、开关，下面一行说明，自带的（程序自带、随应用带的）前面写「自带 · 」；读不成的一行一句（核心给的字）；空的写「还没有技能」。
 * 上面一句说什么时候生效、和预设的关系（终端文档「开关」），下面一句说自己的技能怎么来（手机上没有编辑器：让 AI 写，终端文档
 * 「让 AI 自己写技能」）。进页时取一次，取不成的有「重试」；开关一个发一次。
 */
@Composable
fun SkillsPage(engine: Engine, nav: Navigator) {
    val hub = remember(engine) { SkillsHub(engine.scope) { engine.client } }
    val state by hub.state.collectAsState()
    LaunchedEffect(hub) { hub.load() }
    val c = LocalLm.current
    // 一个技能一行，人放的可以有上百个：只排看得见的那几行（LazyColumn），进页、滑动都不随个数变慢
    SettingsPage(stringResource(R.string.skills_title), onBack = { nav.pop() }, scroll = false) {
        val failure = when (state.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        val problem = state.error ?: failure
        val list = state.list
        LazyColumn(Modifier.fillMaxSize().testTag("skills_list")) {
            item(key = "effect") { Hint(stringResource(R.string.skills_effect)) }
            if (problem != null) item(key = "error") { Banner(problem, warn = true, modifier = Modifier.testTag("skills_error")) }
            if (list == null) {
                item(key = "state") {
                    if (problem == null || state.loading) {
                        Working(stringResource(R.string.loading))
                    } else {
                        // 取不成（配置读不懂、和核心之间断了）：同供应商目录取不成时的「重试」
                        BusyButton(
                            stringResource(R.string.retry),
                            busy = false,
                            enabled = true,
                            tag = "skills_retry",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { hub.load() }
                    }
                }
                return@LazyColumn
            }
            if (list.skills.isEmpty()) item(key = "empty") { Hint(stringResource(R.string.skills_empty), modifier = Modifier.testTag("skills_empty")) }
            items(list.skills, key = { "s_" + it.name }) { s ->
                SkillRow(s, busy = state.busy == s.name, enabled = state.busy == null) { on -> hub.set(s.name, on) }
            }
            itemsIndexed(list.broken, key = { i, _ -> "b_$i" }) { _, b ->
                Text(b, color = c.warn, style = SmallStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("skill_broken"))
            }
            item(key = "own") { Hint(stringResource(R.string.skills_own), modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)) }
        }
    }
}

/** 一行：名字、开关；下面一行说明（自带的前面「自带 · 」，终端 `extras.shipped`）。整行点了也是开关（同一般设置的布尔项）。 */
@Composable
private fun SkillRow(s: Skill, busy: Boolean, enabled: Boolean, onSet: (Boolean) -> Unit) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled) { haptics.toggle(!s.on); onSet(!s.on) }
            .testTag("skill_${s.name}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.shown, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Switch(
                checked = s.on,
                onCheckedChange = { haptics.toggle(it); onSet(it) },
                enabled = enabled,
                modifier = Modifier.testTag("switch_skill_${s.name}"),
            )
        }
        val summary = if (s.builtIn) stringResource(R.string.skills_shipped, s.summary) else s.summary
        if (summary.isNotBlank()) Text(summary, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 2.dp))
        if (busy) Text(stringResource(R.string.saving), color = c.dim, style = SmallStyle)
    }
}
