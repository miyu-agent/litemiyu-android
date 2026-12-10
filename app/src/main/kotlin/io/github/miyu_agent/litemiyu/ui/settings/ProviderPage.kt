package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember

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
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.ProviderEdit
import io.github.miyu_agent.litemiyu.engine.Search
import io.github.miyu_agent.litemiyu.engine.StaleDefaults
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.engine.Times
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.marked
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一家供应商的详情：能不能用；编辑这一家（显示名称、Base URL、接口、密钥，照终端编辑一家的窗）、测试连接、刷新模型、删除；模型列表。
 * 每个操作的结果（核心给的 `detail`、出错的话）显示在操作的下面。离开这一页时取消在跑的联网操作、清掉密钥的输入框。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderPage(id: String, state: SettingsState, hub: SettingsHub, nav: Navigator, offered: List<String>? = null) {
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            // 删了这一家的一个模型、从模型那一页退回来的：这一页写连带清掉了什么，留着
            hub.clearNote(keep = { it is Note.ModelRemoved && it.provider.id == id })
            hub.loadProviders()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            hub.cancel()
            // 删掉了这一家、退回列表的：列表写连带清掉了什么，留着
            hub.clearNote(keep = { it is Note.Removed && it.id == id })
        }
    }
    val p = state.providers?.providers?.firstOrNull { it.id == id }
    var asking by rememberSaveable { mutableStateOf(false) }
    // 删的这一家是默认的对话模型所在的那一家（删了连带清掉）
    var hadDefault by rememberSaveable { mutableStateOf(false) }
    // 删掉了：退回列表，列表上写连带清掉了什么（照终端删完的状态行，[ClearedOutcome]）。旧核心（没有能力号 cleared）没有默认的对话模型时
    // 开不了新会话、读不出用着被删的模型的旧会话（帮手一百四十实测）：默认的对话模型跟着清掉了、还有别的能用的，直接到选默认对话模型的那一页，
    // 选好了返回就是列表；不想选按返回。新核心没有默认也开得了、读得出（docs/01 第三十四节），照终端留在列表上
    LaunchedEffect(state.note) {
        val n = state.note
        if (n is Note.Removed && n.id == id) {
            if (hadDefault && state.oldCoreNeedsDefault) nav.replace(Page.DefaultModel(vision = false)) else nav.pop()
        }
    }
    SettingsPage(p?.name ?: id, onBack = { hub.cancel(); nav.pop() }) {
        SettingsGate(state) { readOnly ->
            if (p == null) {
                if (state.providers == null) Working(stringResource(R.string.loading)) else Hint(stringResource(R.string.provider_gone))
                return@SettingsGate
            }
            val busy = state.busy
            val idle = busy == null && !readOnly
            Overview(p)
            EditSection(p, state, hub, idle)

            SectionLabel(stringResource(R.string.connection_header))
            // 靠右（docs/02 第四节「按钮的位置」）；在连的时候能停下，不用等核心的超时：「取消」在它们左边
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                if ((busy?.op == Op.TEST || busy?.op == Op.REFRESH) && busy.target == p.id) CancelButton { hub.cancel() }
                BusyButton(stringResource(R.string.refresh_models), busy = busy?.op == Op.REFRESH, enabled = idle, tag = "refresh") {
                    hub.refreshModels(p.id)
                }
                BusyButton(stringResource(R.string.test_connection), busy = busy?.op == Op.TEST, enabled = idle, tag = "test") {
                    hub.test(p.id)
                }
            }
            when (val n = state.note) {
                is Note.Tested -> if (n.id == p.id) Outcome(n.result.detail, ok = n.result.ok)
                is Note.Refreshed -> if (n.provider.id == p.id) Outcome(pluralText(R.plurals.models_fetched, n.provider.models.size), ok = true)
                is Note.Failed -> if (n.target == p.id && !n.cancelled && (n.op == Op.TEST || n.op == Op.REFRESH)) Outcome(n.message, ok = false)
                else -> Unit
            }

            Models(p, state.models, offered, state.customHidden, enabled = idle, onOpen = { nav.push(Page.Model(p.id, it)) }, onAdd = { nav.push(Page.AddModel(p.id)) })
            // 删了这一家的一个模型、从那一页退回来：连带清掉了什么（同删一家退回列表）
            (state.note as? Note.ModelRemoved)?.takeIf { it.provider.id == p.id }?.let { ClearedOutcome(it.cleared) }

            SectionLabel(stringResource(R.string.remove_header))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                BusyButton(stringResource(R.string.remove_provider), busy = busy?.op == Op.REMOVE, enabled = idle, tag = "remove", danger = true) {
                    asking = true
                }
            }
            (state.note as? Note.Failed)?.takeIf { it.op == Op.REMOVE && it.target == p.id }?.let { Outcome(it.message, ok = false) }
            if (asking) {
                val list = state.providers
                RemoveDialog(p.name, onConfirm = { forget ->
                    asking = false
                    hadDefault = list.chat?.let { StaleDefaults.ofProvider(it, p.id) } == true
                    hub.remove(p.id, forget)
                }, onDismiss = { asking = false }, usedBy = listOfNotNull(
                    stringResource(R.string.default_chat).takeIf { list.chat?.let { StaleDefaults.ofProvider(it, p.id) } == true },
                    stringResource(R.string.default_vision).takeIf { list.vision?.let { StaleDefaults.ofProvider(it, p.id) } == true },
                ))
            }
        }
    }
}

/**
 * 能不能用（不能用时核心给的原因）；密钥的状态只在下面的密钥框不写时写（存好了的，框下面已经写「已保存，留空保持不变」）：
 * 一件事一处说。编号、接口、地址都在下面编辑的那一段里，这里不再写一遍。
 */
@Composable
private fun Overview(p: Provider) {
    val c = LocalLm.current
    SectionLabel(stringResource(R.string.provider_status_header))
    if (p.usable) Hint(stringResource(R.string.provider_usable), color = c.good)
    else Hint(p.reason ?: stringResource(R.string.provider_unusable), color = c.warn)
    if (p.key != KeyState.SECRET) Hint(keyText(p.key), color = c.text)
}

/**
 * 编辑这一家（终端设置里编辑一家的窗，`forms.rs` 的 `provider`：ID、显示名称、Base URL、接口、认证、密钥；目录里的和自定义的同一个
 * 窗）：ID 只能看（约定的 `providers/update` 不收编号），别的四格能改，一个「保存」只交改了的几格（[ProviderEdit.change]，同终端按
 * `s`）。核心说哪一格不对，话写在那一格下面；别的（写不进、联网）写在「保存」下面。存成了写「已保存」，模型列表没取到的另说原因。
 */
@Composable
private fun EditSection(p: Provider, state: SettingsState, hub: SettingsHub, idle: Boolean) {
    val start = ProviderEdit.initial(p)
    // 核心回了改完的样子（重读了列表）时换成新的；没改成的留着人填的
    var name by rememberSaveable(start.name) { mutableStateOf(start.name) }
    var url by rememberSaveable(start.baseUrl) { mutableStateOf(start.baseUrl) }
    var driver by rememberSaveable(start.driver) { mutableStateOf(start.driver) }
    val key = rememberKeyState()
    val failed = (state.note as? Note.Failed)?.takeIf { it.op == Op.UPDATE && it.target == p.id && !it.cancelled }
    val at = ProviderEdit.fieldOf(failed?.field)
    fun errorAt(field: String) = failed?.message?.takeIf { at == field }
    SectionLabel(stringResource(R.string.edit_provider_header))
    Line(stringResource(R.string.field_id), p.id)
    Field(name, { name = it }, R.string.field_name, "name_input", idle, hint = stringResource(R.string.field_name_hint), error = errorAt("name"))
    Field(url, { url = it }, R.string.field_url, "url_input", idle, hint = stringResource(R.string.field_url_hint),
        keyboard = KeyboardType.Uri, mono = true, error = errorAt("baseUrl"))
    // 接口：同添加自定义供应商的下拉框；最上面一项「继承默认设置」（终端选项里空的那一项：不写，照目录、档案推）
    val known = Drivers.map { (wire, label) -> Pick(wire, stringResource(label)) }
    val options = listOf(Pick("", stringResource(R.string.driver_inherit))) + known +
        listOfNotNull(start.driver.takeIf { d -> d.isNotEmpty() && known.none { it.value == d } }?.let { Pick(it, it) })
    DropdownField(stringResource(R.string.field_driver), options, driver, enabled = idle, tag = "driver") { driver = it }
    errorAt("driver")?.let { Outcome(it, ok = false) }
    KeyField(key, enabled = idle, saved = p.key == KeyState.SECRET, error = errorAt("key"))
    val change = ProviderEdit.change(p, ProviderEdit.Form(name, url, driver), key.secretOrNull())
    ActionRow {
        BusyButton(
            stringResource(R.string.save),
            busy = state.busy?.op == Op.UPDATE && state.busy.target == p.id,
            enabled = idle && change != null,
            tag = "save_provider",
        ) {
            val c = ProviderEdit.change(p, ProviderEdit.Form(name, url, driver), key.secretOrNull()) ?: return@BusyButton
            hub.update(c)
            key.clearText()
        }
    }
    when (val n = state.note) {
        is Note.Updated -> if (n.provider.id == p.id) {
            Outcome(stringResource(R.string.saved), ok = true)
            n.provider.modelsError?.let { Outcome(stringResource(R.string.saved_models_error, it), ok = false) }
        }
        is Note.Failed -> if (failed != null && at == null) Outcome(n.message, ok = false)
        else -> Unit
    }
}

@Composable
private fun Line(label: String, value: String, mono: Boolean = true) {
    val c = LocalLm.current
    Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Text(label, color = c.dim, style = SmallStyle, modifier = Modifier.width(64.dp))
        Text(value, color = c.text, style = if (mono) MonoStyle else BodyStyle)
    }
}

/**
 * 这一家的模型：编号，后面标「图」「自定义」（终端的 `tags`）；还没取过时说明。核心带模型这一层（[editable]）时每一行能点、
 * 进它的资料页（[onOpen]），下面有「添加模型」（[onAdd]）；手动加的模型模型选择里没有时（[notOffered]）那一行下面写明一句。
 */
@Composable
private fun Models(p: Provider, editable: Boolean, offered: List<String>?, customHidden: Boolean, enabled: Boolean, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val c = LocalLm.current
    // 一家多于 8 个模型时上面有搜索框（同别的列表）；筛法照终端设置页的模型那一栏（`settings/models/nav.rs` 的 `hit`：模糊搜索，
    // 只筛、照原来的先后）。头上的数在筛的时候写对上的几个（[Search.count]）
    val search = rememberTextFieldState()
    val searching = Search.shown(p.models.size)
    val query = if (searching) search.text.toString() else ""
    val listed = if (searching) Search.keep(p.models, query) { listOf(it.name, it.id) } else p.models
    // 搜索框拿到焦点时连这个小标题一起滚到最上面（[SearchField] 的 pinAbove）：筛的时候它写对上的个数
    var labelHeight by remember { mutableIntStateOf(0) }
    SectionLabel(pluralText(R.plurals.model_count, Search.count(p.models.size, listed.size, query)), Modifier.onSizeChanged { labelHeight = it.height })
    if (p.models.isEmpty()) Hint(stringResource(R.string.no_models_yet))
    if (searching) {
        SearchField(search, stringResource(R.string.search_models), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), tag = "model_search", pinTop = true, pinAbove = labelHeight)
    }
    if (searching && listed.isEmpty()) NoMatch()
    for (m in listed) {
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
                    Text(marked(m.name, query), color = if (m.selectable) c.text else c.faint, style = if (m.name == m.id) MonoStyle else BodyStyle)
                    if (m.name != m.id) Text(marked(m.id, query), color = c.dim, style = MonoStyle)
                }
                if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = c.dim, style = SmallStyle, modifier = Modifier.padding(start = 8.dp))
                if (open) Chevron()
            }
            if (notOffered(p, m, offered, customHidden)) Text(stringResource(R.string.model_not_offered), color = c.warn, style = SmallStyle)
        }
    }
    if (editable) {
        ActionRow {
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
