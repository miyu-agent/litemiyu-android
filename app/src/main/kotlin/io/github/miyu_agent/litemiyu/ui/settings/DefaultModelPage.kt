package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.engine.Search
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 选默认的对话模型（[vision] 为假）或者看图模型：列每一家能选的模型（核心的 `selectable`），看图模型只列能看图的（`images`）。
 * 看图模型可以「不设」。现在的那个是选中的（[PickRow]）；它指向一家不存在的供应商时上面写出来，提示重新选。
 */
@Composable
fun DefaultModelPage(vision: Boolean, state: SettingsState, hub: SettingsHub, nav: Navigator) {
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            hub.clearNote()
            hub.loadProviders()
        }
    }
    DisposableEffect(Unit) { onDispose { hub.clearNote() } }
    val title = stringResource(if (vision) R.string.default_vision else R.string.default_chat)
    val search = rememberTextFieldState()
    val query = search.text.toString()
    SettingsPage(title, onBack = { nav.pop() }) {
        SettingsGate(state) { readOnly ->
            val list = state.providers ?: return@SettingsGate Working(stringResource(R.string.loading))
            val current = if (vision) list.vision else list.chat
            val enabled = !readOnly && state.busy == null
            Hint(stringResource(if (vision) R.string.default_vision_note else R.string.default_chat_note))
            if (current != null && isDangling(list, current)) Banner(stringResource(R.string.default_dangling_long, current), warn = true)
            (state.note as? Note.Failed)?.takeIf { it.op == Op.DEFAULTS }?.let { Outcome(it.message, ok = false) }
            if (vision) {
                PickRow(stringResource(R.string.default_vision_unset), null, current == null, enabled, "pick_none") {
                    hub.setDefaults(vision = Patch.Clear)
                }
            }
            // 模型一共多于 8 个时上面有搜索框；筛出来是空的写明。筛法照终端选默认模型（`settings/models/pick.rs`：模糊搜索
            // 「供应商/模型」，只筛、照原来的先后），另加显示名
            val all = list.providers.map { p -> p to p.models.filter { it.selectable && (!vision || it.images) } }
            val searching = Search.shown(all.sumOf { it.second.size })
            if (searching) {
                SearchField(
                    search,
                    stringResource(R.string.search_models),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    tag = "model_search",
                    pinTop = true,
                )
            }
            var any = false
            var matched = false
            for ((p, listed) in all) {
                if (listed.isEmpty()) continue
                any = true
                val models = if (searching) Search.keep(listed, query) { listOf("${p.id}/${it.id}", it.name) } else listed
                if (models.isEmpty()) continue
                matched = true
                SectionLabel(p.name)
                if (!p.usable) Hint(p.reason ?: stringResource(R.string.provider_unusable), color = LocalLm.current.warn)
                for (m in models) {
                    val value = "${p.id}/${m.id}"
                    PickRow(m.name, m.id.takeIf { it != m.name }, value == current, enabled, "pick_$value", tags = modelTags(m), query = if (searching) query else "") {
                        if (vision) hub.setDefaults(vision = Patch.Set(value)) else hub.setDefaults(chat = Patch.Set(value))
                    }
                }
            }
            if (!any) Hint(stringResource(if (vision) R.string.no_vision_models else R.string.no_models_to_pick))
            else if (!matched) NoMatch()
        }
    }
}
