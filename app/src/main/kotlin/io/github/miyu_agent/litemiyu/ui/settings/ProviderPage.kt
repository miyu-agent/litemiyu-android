package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.KeyState
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.engine.Times
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一家供应商的详情：能不能用、接口、地址、密钥的状态；改密钥、改地址（自定义的才有）、测试连接、刷新模型、删除；模型列表。
 * 每个操作的结果（核心给的 `detail`、出错的话）显示在操作的下面。离开这一页时取消在跑的联网操作、清掉密钥的输入框。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderPage(id: String, state: SettingsState, hub: SettingsHub, nav: Navigator, offered: List<String>? = null) {
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            hub.clearNote()
            hub.loadProviders()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            hub.cancel()
            hub.clearNote()
        }
    }
    val p = state.providers?.providers?.firstOrNull { it.id == id }
    // 删掉了：退回列表。
    LaunchedEffect(state.note) { if (state.note == Note.Removed(id)) nav.pop() }
    var asking by rememberSaveable { mutableStateOf(false) }
    // 上一次「保存」的是密钥还是地址：结果显示在那一段下面。
    var edited by rememberSaveable { mutableStateOf("") }
    SettingsPage(p?.name ?: id, onBack = { hub.cancel(); nav.pop() }) {
        SettingsGate(state) { readOnly ->
            if (p == null) {
                if (state.providers == null) Working(stringResource(R.string.loading)) else Hint(stringResource(R.string.provider_gone))
                return@SettingsGate
            }
            val busy = state.busy
            val idle = busy == null && !readOnly
            Overview(p)
            KeySection(p, state, hub, idle, showOutcome = edited == "key") { edited = "key" }
            if (p.catalog == null) UrlSection(p, state, hub, idle, showOutcome = edited == "url") { edited = "url" }

            SectionLabel(stringResource(R.string.connection_header))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                BusyButton(stringResource(R.string.test_connection), busy = busy?.op == Op.TEST, enabled = idle, tag = "test") {
                    hub.test(p.id)
                }
                BusyButton(stringResource(R.string.refresh_models), busy = busy?.op == Op.REFRESH, enabled = idle, tag = "refresh") {
                    hub.refreshModels(p.id)
                }
                // 在连的时候能停下，不用等核心的超时
                if ((busy?.op == Op.TEST || busy?.op == Op.REFRESH) && busy.target == p.id) CancelButton { hub.cancel() }
            }
            when (val n = state.note) {
                is Note.Tested -> if (n.id == p.id) Outcome(n.result.detail, ok = n.result.ok)
                is Note.Refreshed -> if (n.provider.id == p.id) Outcome(pluralText(R.plurals.models_fetched, n.provider.models.size), ok = true)
                is Note.Failed -> if (n.target == p.id && !n.cancelled && (n.op == Op.TEST || n.op == Op.REFRESH)) Outcome(n.message, ok = false)
                else -> Unit
            }

            Models(p, state.models, offered, state.customHidden, enabled = idle, onOpen = { nav.push(Page.Model(p.id, it)) }, onAdd = { nav.push(Page.AddModel(p.id)) })

            SectionLabel(stringResource(R.string.remove_header))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                BusyButton(stringResource(R.string.remove_provider), busy = busy?.op == Op.REMOVE, enabled = idle, tag = "remove") {
                    asking = true
                }
            }
            (state.note as? Note.Failed)?.takeIf { it.op == Op.REMOVE && it.target == p.id }?.let { Outcome(it.message, ok = false) }
            if (asking) {
                RemoveDialog(p.name, onConfirm = { forget ->
                    asking = false
                    hub.remove(p.id, forget)
                }, onDismiss = { asking = false })
            }
        }
    }
}

/**
 * 能不能用（不能用时核心给的原因）、编号、接口；地址只在下面没有「Base URL」一段时写（目录里的供应商），密钥的状态只在
 * 下面的密钥框不写时写（存好了的，框下面已经写「已保存，留空保持不变」）：一件事一处说。
 */
@Composable
private fun Overview(p: Provider) {
    val c = LocalLm.current
    SectionLabel(stringResource(R.string.provider_status_header))
    if (p.usable) Hint(stringResource(R.string.provider_usable), color = c.good)
    else Hint(p.reason ?: stringResource(R.string.provider_unusable), color = c.warn)
    Line(stringResource(R.string.field_id), p.id)
    // 接口写的是给人看的名字（「OpenAI 兼容」），不是代码，用正文的字；编号、地址照旧等宽
    Line(stringResource(R.string.field_driver), p.driver?.let { d -> Drivers.firstOrNull { it.first == d }?.let { stringResource(it.second) } ?: d } ?: "—", mono = false)
    if (p.catalog != null) Line(stringResource(R.string.field_url), p.baseUrl ?: "—")
    if (p.key != KeyState.SECRET) Hint(keyText(p.key), color = c.text)
}

@Composable
private fun Line(label: String, value: String, mono: Boolean = true) {
    val c = LocalLm.current
    Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Text(label, color = c.dim, style = SmallStyle, modifier = Modifier.width(64.dp))
        Text(value, color = c.text, style = if (mono) MonoStyle else BodyStyle)
    }
}

/** 改密钥：新的密钥填进去点「保存密钥」（核心存进密钥文件、换掉引用，再取一次模型列表）。存了以后只显示「已保存」。 */
@Composable
private fun KeySection(p: Provider, state: SettingsState, hub: SettingsHub, idle: Boolean, showOutcome: Boolean, onSave: () -> Unit) {
    val key = rememberKeyState()
    SectionLabel(stringResource(R.string.change_key_header))
    KeyField(key, enabled = idle, saved = p.key == KeyState.SECRET)
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        BusyButton(
            stringResource(R.string.save_key),
            busy = showOutcome && state.busy?.op == Op.UPDATE,
            enabled = idle && key.text.isNotBlank(),
            tag = "save_key",
        ) {
            val secret = key.secretOrNull() ?: return@BusyButton
            onSave()
            hub.update(ProviderChange(p.id, key = Patch.Set(secret)))
            key.clearText()
        }
    }
    if (showOutcome) UpdateOutcome(p, state)
}

/** 改地址（只有自定义的供应商有：目录里的地址由目录推）。 */
@Composable
private fun UrlSection(p: Provider, state: SettingsState, hub: SettingsHub, idle: Boolean, showOutcome: Boolean, onSave: () -> Unit) {
    var url by rememberSaveable(p.baseUrl) { mutableStateOf(p.baseUrl.orEmpty()) }
    SectionLabel(stringResource(R.string.change_url_header))
    Field(url, { url = it }, R.string.field_url, "url_input", idle, mono = true,
        keyboard = KeyboardType.Uri)
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        BusyButton(
            stringResource(R.string.save_url),
            busy = showOutcome && state.busy?.op == Op.UPDATE,
            enabled = idle && url.trim() != p.baseUrl.orEmpty(),
            tag = "save_url",
        ) {
            onSave()
            hub.update(ProviderChange(p.id, baseUrl = Patch.Set(url.trim())))
        }
    }
    if (showOutcome) UpdateOutcome(p, state)
}

/** 改过以后：「已保存」；模型列表没取到时说明原因（`modelsError`）；没改成显示核心的话。 */
@Composable
private fun UpdateOutcome(p: Provider, state: SettingsState) {
    when (val n = state.note) {
        is Note.Updated -> if (n.provider.id == p.id) {
            Outcome(stringResource(R.string.saved), ok = true)
            n.provider.modelsError?.let { Outcome(stringResource(R.string.saved_models_error, it), ok = false) }
        }
        is Note.Failed -> if (n.op == Op.UPDATE && n.target == p.id && !n.cancelled) Outcome(n.message, ok = false)
        else -> Unit
    }
}

/**
 * 这一家的模型：编号，后面标「图」「自定义」（终端的 `tags`）；还没取过时说明。核心带模型这一层（[editable]）时每一行能点、
 * 进它的资料页（[onOpen]），下面有「添加模型」（[onAdd]）；手动加的模型模型选择里没有时（[notOffered]）那一行下面写明一句。
 */
@Composable
private fun Models(p: Provider, editable: Boolean, offered: List<String>?, customHidden: Boolean, enabled: Boolean, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val c = LocalLm.current
    SectionLabel(pluralText(R.plurals.model_count, p.models.size))
    if (p.models.isEmpty()) Hint(stringResource(R.string.no_models_yet))
    for (m in p.models) {
        val tags = modelTags(m)
        val open = editable && m.facts != null
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (open) Modifier.heightIn(min = 48.dp).clickable { onOpen(m.id) } else Modifier)
                .testTag("model_${m.id}")
                .padding(horizontal = 16.dp, vertical = if (open) 10.dp else 3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 名字同换模型的面板（核心给的 name，没起名的是编号）；起了名的下面暗着写编号
                Column(Modifier.weight(1f)) {
                    Text(m.name, color = if (m.selectable) c.text else c.faint, style = if (m.name == m.id) MonoStyle else BodyStyle)
                    if (m.name != m.id) Text(m.id, color = c.dim, style = MonoStyle)
                }
                if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = c.dim, style = SmallStyle, modifier = Modifier.padding(start = 8.dp))
                if (open) Chevron()
            }
            if (notOffered(p, m, offered, customHidden)) Text(stringResource(R.string.model_not_offered), color = c.warn, style = SmallStyle)
        }
    }
    if (editable) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            BusyButton(stringResource(R.string.model_add), busy = false, enabled = enabled, tag = "add_model", onClick = onAdd)
        }
    }
    val context = LocalContext.current
    val at = p.modelsFetchedAt?.let(Times::parse)
    if (at != null) {
        val text = android.text.format.DateUtils.formatDateTime(
            context,
            at,
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME,
        )
        Hint(stringResource(R.string.models_fetched_at, text))
    }
}
