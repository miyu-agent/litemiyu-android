package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 选默认的对话模型（[vision] 为假）或者看图模型：列每一家能选的模型（核心的 `selectable`），看图模型只列能看图的（`images`）。
 * 看图模型可以「不设」。现在的那个前面有 ●；它指向一家不存在的供应商时上面写出来，提示重新选。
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
            var any = false
            for (p in list.providers) {
                val models = p.models.filter { it.selectable && (!vision || it.images) }
                if (models.isEmpty()) continue
                any = true
                SectionLabel(p.name)
                if (!p.usable) Hint(p.reason ?: stringResource(R.string.provider_unusable), color = LocalLm.current.warn)
                for (m in models) {
                    val value = "${p.id}/${m.id}"
                    PickRow(m.name, m.id.takeIf { it != m.name }, value == current, enabled, "pick_$value") {
                        if (vision) hub.setDefaults(vision = Patch.Set(value)) else hub.setDefaults(chat = Patch.Set(value))
                    }
                }
            }
            if (!any) Hint(stringResource(if (vision) R.string.no_vision_models else R.string.no_models_to_pick))
        }
    }
}

@Composable
private fun PickRow(name: String, detail: String?, current: Boolean, enabled: Boolean, tag: String, onPick: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled && !current, onClick = onPick)
            .testTag(tag)
            .padding(horizontal = 16.dp),
    ) {
        Text(if (current) "●" else "", color = c.accent, style = BodyStyle, modifier = Modifier.width(22.dp))
        Text(
            name,
            color = c.text,
            style = BodyStyle,
            fontWeight = if (current) FontWeight.Bold else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (detail != null) Text(detail, color = c.dim, style = SmallStyle, maxLines = 1)
    }
}
