package io.github.miyu_agent.litemiyu.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.PresetPage
import io.github.miyu_agent.litemiyu.engine.PresetPageHub
import io.github.miyu_agent.litemiyu.engine.PresetProblem
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.ui.Navigator

/**
 * 一个预设（docs/02 第三十节；照终端设置的预设页打开一个预设的窗 `settings/presets/form.rs`、`ui/settings/presets.rs`）：名字一行（自己定义的点了改名），
 * 「全开/全关」，下面五组（内置工具、MCP 服务、技能、注入环境信息、记忆；有已经没有的才画第六组），一项一行带开关（同技能页、MCP 页）；页底单独一段
 * 「删除这个预设」（危险的，靠左、错误色，不在右下角，docs/02 第四节「按钮的位置」第 5 条）。每次改完照核心的回答重画整页。自带的两个是同一页，只读：
 * 不画开关、改名、全开全关、删除，开着的一项画一个勾。
 */
@Composable
fun PresetPage(id: String, engine: Engine, settings: SettingsHub, nav: Navigator) {
    val hub = remember(engine) { PresetPageHub(engine.scope, { engine.client }, id, settings::presetsWritten) }
    val st by hub.state.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(hub) {
        hub.load()
        hub.said.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    // 删掉了：回到列表（终端删完回列表）
    LaunchedEffect(st.deleted) { if (st.deleted) nav.pop() }
    val tree = st.tree
    SettingsPage(tree?.preset?.name ?: id, onBack = { nav.pop() }, scroll = false) {
        val problem = problemText(st.problem)
        LazyColumn(Modifier.fillMaxSize().testTag("preset_page")) {
            if (problem != null) item(key = "error") { Banner(problem, modifier = Modifier.testTag("preset_page_error")) }
            if (tree == null) {
                // 没有这个预设了：只写核心那一句，不留能点的东西
                if (!st.gone) item(key = "state") {
                    if (problem == null || st.loading) Working(stringResource(R.string.loading)) else ActionRow {
                        BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "preset_page_retry") { hub.load() }
                    }
                }
                return@LazyColumn
            }
            val editable = !tree.preset.builtin
            val idle = st.busy == null
            item(key = "name") { PresetNameRow(tree.nameRow, tree.preset.name, onClick = if (editable && idle) hub::askRename else null) }
            if (editable) item(key = "all") {
                ActionRow {
                    BusyButton(stringResource(if (tree.allOn) R.string.preset_all_off else R.string.preset_all_on), busy = st.busy == PresetPage.ALL, enabled = idle, tag = "preset_all") { hub.toggleAll() }
                }
            }
            for (g in tree.groups) {
                item(key = "g_${g.group}") { if (g.title != null) PresetGroupLabel(g) else Spacer(Modifier.height(20.dp)) }
                if (g.empty != null) {
                    item(key = "e_${g.group}") { Hint(g.empty, modifier = Modifier.testTag("preset_empty_${g.group}")) }
                } else {
                    items(tree.of(g.group), key = { "f_" + it.id }) { f ->
                        PresetFeatureRow(f, editable, enabled = idle, busy = st.busy == f.id) { hub.toggle(f) }
                    }
                }
            }
            if (editable) item(key = "delete") {
                SectionLabel(stringResource(R.string.remove_header))
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    BusyButton(stringResource(R.string.preset_delete), busy = st.busy == PresetPage.DELETE, enabled = idle, tag = "preset_delete", danger = true) {
                        hub.askDelete()
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(16.dp)) }
        }
    }
    st.rename?.let { form -> PresetNameDialog(form, onSubmit = hub::rename, onDismiss = hub::closeRename) }
    st.delete?.let { a ->
        AskDialog(
            title = a.title,
            text = a.text,
            confirm = a.choices.getOrNull(0) ?: stringResource(R.string.remove_header),
            dismiss = a.choices.getOrNull(1),
            danger = true,
            onConfirm = { hub.answerDelete(true) },
            onDismiss = { hub.answerDelete(false) },
        )
    }
}

/** 出错时页面上面那一条：核心的话，或者应用认出来的失败（同别的设置页）。 */
@Composable
internal fun problemText(p: PresetProblem?): String? = when {
    p == null -> null
    p.message != null -> p.message
    p.failure == LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
    p.failure == LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
    else -> null
}
