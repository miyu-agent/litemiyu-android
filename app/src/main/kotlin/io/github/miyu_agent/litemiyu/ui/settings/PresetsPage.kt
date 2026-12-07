package io.github.miyu_agent.litemiyu.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.PresetList
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.MenuPlan
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.PresetCreateHub
import io.github.miyu_agent.litemiyu.engine.PresetsHub
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「预设」（docs/02 第三十节；照终端设置的预设页和 `/preset` 的框）。核心能编辑预设（`presets` ≥ 3，[MenuPlan.presetsEditable]）时照终端的预设页：
 * 上面「默认预设」那一项（同「通用」里那一项，`sessions.default`），下面一个预设一行（名字，后面暗色「自带 · 默认」，点了进 [PresetPage]），最后
 * 「新建预设」。旧的核心照帮手一百一十九做的样子（[PickPresets]）：一列单选的行，点一个设成默认，没有别的入口。
 */
@Composable
fun PresetsPage(engine: Engine, state: SettingsState, hub: SettingsHub, nav: Navigator) {
    val core by engine.core.collectAsState()
    val presets = remember(engine) { PresetsHub(engine.scope) { engine.client } }
    val ps by presets.state.collectAsState()
    LaunchedEffect(presets) {
        presets.load()
        hub.loadItems()
    }
    // 设完默认（成没成都算）：照核心再取一次列表，打勾、「默认」那个记号跟着换
    LaunchedEffect(state.opsDone) { if (ps.list != null) presets.load() }
    val editable = MenuPlan.presetsEditable((core as? CoreStatus.Ready)?.presets ?: 0)
    SettingsPage(stringResource(R.string.presets_title), onBack = { nav.pop() }, scroll = false) {
        val failure = when (ps.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        // 配置读不懂：上面写原因（同别的设置页的 [SettingsGate]），列表照核心给的画（只有自带的两个）、能改的都点不了
        state.broken?.let { Banner(stringResource(R.string.settings_broken, it), modifier = Modifier.testTag("presets_broken")) }
        val list = ps.list
        if (list == null) {
            ps.error?.let { Banner(it, modifier = Modifier.testTag("presets_error")) }
            failure?.let { Banner(it, modifier = Modifier.testTag("presets_error")) }
            if (ps.error == null && failure == null || ps.loading) Working(stringResource(R.string.loading)) else ActionRow {
                BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "presets_retry") { presets.load() }
            }
            return@SettingsPage
        }
        if (editable) EditPresets(engine, state, hub, nav, list, ps.error ?: failure) else PickPresets(state, hub, list, ps.error ?: failure)
    }
}

/** 旧的核心（`presets` < 3）：一列单选的行，选中的是默认预设，点一个设成默认（帮手一百一十九）。 */
@Composable
private fun PickPresets(state: SettingsState, hub: SettingsHub, list: PresetList, listProblem: String?) {
    val key = OnboardingPlan.PRESET_KEY
    val busy = state.busy?.let { it.op == Op.SETTING && it.target == key } == true
    val item = state.items?.firstOrNull { it.key == key }
    val problem = listProblem ?: state.rejected[key]
    val readOnly = state.broken != null
    LazyColumn(Modifier.fillMaxSize().testTag("presets_list")) {
        if (problem != null) item(key = "error") { Banner(problem, modifier = Modifier.testTag("presets_error")) }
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

/**
 * 核心能编辑预设：「默认预设」那一项（单选，贴着值弹菜单，docs/02 第四节「从几样里选」第 2 条；同「通用」里那一项、同一个 `settings/set`），一个预设一行
 * （点了进它那一页，终端 `Enter`），「新建预设」（终端 `a`：先问核心要填名字的窗的标题，弹窗；建成了照终端打开它）。
 */
@Composable
private fun EditPresets(engine: Engine, state: SettingsState, hub: SettingsHub, nav: Navigator, list: PresetList, listProblem: String?) {
    val c = LocalLm.current
    val context = LocalContext.current
    val create = remember(engine) { PresetCreateHub(engine.scope, { engine.client }, hub::presetsWritten) }
    val form by create.form.collectAsState()
    val createProblem by create.problem.collectAsState()
    LaunchedEffect(create) {
        create.created.collect { (id, said) ->
            said?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            nav.push(Page.Preset(id))
        }
    }
    val key = OnboardingPlan.PRESET_KEY
    val item = state.items?.firstOrNull { it.key == key }
    val readOnly = state.broken != null
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val problem = listProblem ?: problemText(createProblem)
    LazyColumn(Modifier.fillMaxSize().testTag("presets_list")) {
        if (problem != null) item(key = "error") { Banner(problem, modifier = Modifier.testTag("presets_error")) }
        if (item != null) item(key = "default") {
            SettingRow(
                item,
                rejected = state.rejected[key],
                busy = state.busy?.op == Op.SETTING && state.busy.target == key,
                enabled = !readOnly && state.busy == null,
                onEdit = { menuOpen = true },
                onSet = { hub.set(key, it) },
                menuOpen = menuOpen,
                onMenuDismiss = { menuOpen = false },
            )
        }
        item(key = "header") { SectionLabel(stringResource(R.string.presets_title)) }
        items(list.presets, key = { "p_" + it.id }) { p ->
            MenuRow(
                p.name,
                list.marksOf(p, null).joinToString(list.marks.join).ifEmpty { null },
                "preset_row_${p.id}",
                onClick = { nav.push(Page.Preset(p.id)) },
            ) { Chevron() }
        }
        item(key = "new") {
            MenuRow(
                stringResource(R.string.preset_new),
                null,
                "preset_new",
                onClick = if (readOnly) null else ({ create.open() }),
            ) { Icon(LmIcons.Plus, null, tint = if (readOnly) c.faint else c.accent) }
        }
    }
    val f = form ?: return
    PresetNameDialog(f, onSubmit = create::submit, onDismiss = create::close) {
        // 以哪个自带的为底（终端在 `/preset` 的框里对自带的两个按 `a`）：全开、全关；名字用核心给的自带两个的名字
        val full = list.presets.firstOrNull { it.id == FULL }?.name
        val bare = list.presets.firstOrNull { it.id == BARE }?.name
        if (full != null && bare != null) {
            Segments(listOf(Pick(FULL, full), Pick(BARE, bare)), selected = f.base ?: FULL, enabled = !f.busy, tag = "preset_base") { b ->
                create.open(b.takeIf { it == BARE })
            }
        }
    }
}

private const val FULL = "full"
private const val BARE = "bare"
