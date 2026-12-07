package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.PresetsHub
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator

/**
 * 「预设」（docs/02 第三十节；照终端设置的预设页和 `/preset` 的框）：一个预设一行（核心给的名字，自带的两个后面暗色「自带」），一列单选的行，
 * 选中的是默认预设（docs/02 第四节「从几样里选」第 5 条）；点一个设成默认。上面的小标题和说明是核心给的「默认预设」那一项的字（同「通用」里
 * 那一项：两处是同一个设置 `sessions.default`，都走 `settings/set`，进页时各自照核心取，所以一致）。这一趟核心没有新建、编辑、删除：不放按钮。
 */
@Composable
fun PresetsPage(engine: Engine, state: SettingsState, hub: SettingsHub, nav: Navigator) {
    val presets = remember(engine) { PresetsHub(engine.scope) { engine.client } }
    val ps by presets.state.collectAsState()
    LaunchedEffect(presets) {
        presets.load()
        hub.loadItems()
    }
    val key = OnboardingPlan.PRESET_KEY
    val busy = state.busy?.let { it.op == Op.SETTING && it.target == key } == true
    // 设完了（成没成都算）：照核心再取一次列表，打勾的那一行跟着换
    LaunchedEffect(state.opsDone) { if (ps.list != null) presets.load() }
    val item = state.items?.firstOrNull { it.key == key }
    SettingsPage(stringResource(R.string.presets_title), onBack = { nav.pop() }, scroll = false) {
        val failure = when (ps.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        val problem = ps.error ?: failure ?: state.rejected[key]
        val list = ps.list
        val readOnly = state.broken != null
        LazyColumn(Modifier.fillMaxSize().testTag("presets_list")) {
            if (problem != null) item(key = "error") { Banner(problem, modifier = Modifier.testTag("presets_error")) }
            if (list == null) {
                item(key = "state") {
                    if (ps.error == null && failure == null || ps.loading) Working(stringResource(R.string.loading)) else ActionRow {
                        BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "presets_retry") { presets.load() }
                    }
                }
                return@LazyColumn
            }
            if (item != null) item(key = "label") {
                SectionLabel(item.label, Modifier.padding(top = 0.dp))
                item.help?.takeIf { it.isNotBlank() }?.let { Hint(it) }
            }
            items(list.presets, key = { "p_" + it.id }) { p ->
                PickRow(
                    p.name,
                    list.marks.builtin.takeIf { p.builtin && it.isNotBlank() },
                    selected = p.default,
                    enabled = !busy && !readOnly,
                    tag = "preset_row_${p.id}",
                ) { hub.set(key, p.id) }
            }
        }
    }
}
