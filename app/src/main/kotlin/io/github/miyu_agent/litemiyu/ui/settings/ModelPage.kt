package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Facet
import io.github.miyu_agent.litemiyu.acp.ModelChange
import io.github.miyu_agent.litemiyu.acp.ModelFacts
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderModel
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.sheets.effortName
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一个模型的资料（终端设置「供应商和模型」里在模型上按回车打开的编辑窗，docs/01 第四节）：输入类型、上下文窗口、最大输出、
 * 思考程度、温度，每项写现在的值和它从哪来；点一项改，改了就存（`models/update`）；自己写了的能恢复（交 null，先问一句）；
 * 手动加的模型最下面能删（先问一句），别的不显示删除（核心也删不了，`not_custom`）。
 *
 * 字段名、说明、来源的字照终端（来源用核心给的 `sourceLabel`）；核心说哪一项不对，话写在那一项下面。
 * [offered] 是正在看的会话的模型选项（`供应商/模型`，还不知道的是 null）：手动加的模型在里面没有时写明一句（docs/01
 * 「手动加的模型什么时候看得见」）。
 */
@Composable
fun ModelPage(providerId: String, modelId: String, state: SettingsState, hub: SettingsHub, nav: Navigator, offered: List<String>?) {
    // 删掉了的话退回那一家，那一页写连带清掉了什么：这一条留给它
    DisposableEffect(Unit) { onDispose { hub.clearNote(keep = { it is Note.ModelRemoved }) } }
    val p = state.providers?.providers?.firstOrNull { it.id == providerId }
    val m = p?.models?.firstOrNull { it.id == modelId }
    val target = SettingsHub.modelTarget(providerId, modelId)
    // 删掉了：退回这一家
    LaunchedEffect(state.note) {
        val n = state.note
        if (n is Note.ModelRemoved && n.provider.id == providerId && n.model == modelId) nav.pop()
    }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var resetting by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    SettingsPage(modelId, onBack = { nav.pop() }) {
        SettingsGate(state) { readOnly ->
            val facts = m?.facts
            if (p == null || m == null || facts == null) {
                Hint(stringResource(if (state.providers == null) R.string.loading else R.string.model_gone))
                return@SettingsGate
            }
            val busy = state.busy?.op == Op.MODEL && state.busy.target == target
            val enabled = !readOnly && state.busy == null
            val failed = (state.note as? Note.Failed)?.takeIf { it.op == Op.MODEL && it.target == target && !it.cancelled }
            fun errorOf(field: String) = failed?.takeIf { it.field == field }?.message
            fun save(change: ModelChange) = hub.updateModel(change)
            val base = ModelChange(p.id, m.id)

            Hint(stringResource(R.string.model_provider) + "  " + p.name, color = LocalLm.current.text)
            if (notOffered(p, m, offered, state.customHidden)) Hint(stringResource(R.string.model_not_offered), color = LocalLm.current.warn)
            // 2 起：配置里分不出「手动加的」和「改过资料、后来被供应商下架了的」，两种都标手动添加、能删（docs/01 第六节）。照实说一句
            if (!state.customHidden && m.custom && p.reported) Hint(stringResource(R.string.model_not_reported))

            SectionLabel(stringResource(R.string.field_inputs))
            val inputs = facts.inputs
            InputChips(on = inputs.value ?: inputs.inherited.orEmpty(), own = inputs.isOwn, enabled = enabled) { next ->
                // 全不勾是回到继承的（同终端；核心收空数组同 null）
                save(base.copy(inputs = if (next.isEmpty()) Patch.Clear else Patch.Set(next)))
            }
            FacetFoot(inputs.isOwn, inputs.sourceLabel, "inputs", enabled, errorOf("inputs")) { resetting = "inputs" }

            TokensRow(R.string.field_window, "window", facts.window, enabled, errorOf("window"), onEdit = { editing = "window" }) { resetting = "window" }
            TokensRow(R.string.field_max_output, "maxOutput", facts.maxOutput, enabled, errorOf("maxOutput"), onEdit = { editing = "maxOutput" }) {
                resetting = "maxOutput"
            }

            val effort = facts.effort
            FacetRow(
                label = stringResource(R.string.field_effort),
                value = effort.own?.let { effortName(it, it) } ?: stringResource(if (m.efforts.isEmpty()) R.string.effort_none else R.string.effort_inherit),
                own = effort.isOwn,
                source = effort.sourceLabel,
                tag = "effort",
                enabled = enabled,
                error = errorOf("effort"),
                // 目录里没有这个模型的思考档位：改不了（同终端）
                onEdit = if (m.efforts.isEmpty()) null else ({ editing = "effort" }),
                onReset = { resetting = "effort" },
                // 几档里选一档：贴着值弹出的菜单（docs/02 第四节「从几样里选」），不再是一个对话框
                menu = if (m.efforts.isEmpty()) null else ({
                    ChoiceMenu(
                        expanded = editing == "effort",
                        options = effortPicks(m.efforts),
                        selected = effort.own,
                        tag = "effort",
                        onDismiss = { editing = null },
                    ) { level ->
                        editing = null
                        save(base.copy(effort = level?.let { Patch.Set(it) } ?: Patch.Clear))
                    }
                }),
            )
            val t = facts.temperature
            FacetRow(
                label = stringResource(R.string.field_temperature),
                value = when {
                    !t.supported -> stringResource(R.string.temperature_unsupported)
                    t.value != null -> temperatureText(t.value)
                    else -> stringResource(R.string.temperature_unset)
                },
                own = t.isOwn,
                source = t.sourceLabel.takeIf { t.supported },
                tag = "temperature",
                enabled = enabled,
                error = errorOf("temperature"),
                onEdit = if (t.supported) ({ editing = "temperature" }) else null,
                onReset = { resetting = "temperature" },
                mono = t.supported && t.value != null,
            )
            if (busy) Hint(stringResource(R.string.saving))
            // 没对上哪一格的错（写不进配置之类）：写在最下面
            failed?.takeIf { it.field == null || it.field !in FIELDS }?.let { Outcome(it.message, ok = false) }

            if (m.custom) {
                SectionLabel(stringResource(R.string.remove_header))
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    BusyButton(stringResource(R.string.model_remove), busy = busy && removing, enabled = enabled, tag = "remove_model", danger = true) { removing = true }
                }
            }

            ModelDialogs(p, m, facts, editing, resetting, removing && state.busy == null,
                close = { editing = null; resetting = null; removing = false },
                save = { change -> editing = null; resetting = null; save(change) },
                remove = { removing = false; hub.removeModel(p.id, m.id) },
                usedBy = usedBy(state, p.id, m.id))
        }
    }
}

/** 这几格的错写在格子下面，别的写在页面最下面。 */
private val FIELDS = setOf("inputs", "window", "maxOutput", "effort", "temperature")

/**
 * 旧的核心（模型这一层是 1，[customHidden]）上：手动加的模型、这一家报出过自己的列表、正在看的会话的模型选项里没有它（docs/01
 * 「手动加的模型什么时候看得见」）。2 起手动加的和报上来的一起列、能选，不写这一句。
 */
fun notOffered(p: Provider, m: ProviderModel, offered: List<String>?, customHidden: Boolean): Boolean =
    customHidden && m.custom && p.reported && offered != null && "${p.id}/${m.id}" !in offered

/** 默认的对话模型、多模态模型里哪几个指着它（删之前说一句，同终端 `confirm[2]`）。 */
@Composable
private fun usedBy(state: SettingsState, provider: String, model: String): List<String> {
    val ref = "$provider/$model"
    val list = state.providers ?: return emptyList()
    return listOfNotNull(
        stringResource(R.string.default_chat).takeIf { list.chat == ref },
        stringResource(R.string.default_vision).takeIf { list.vision == ref },
    )
}

/** 一项 token 数（上下文窗口、最大输出）：写成 128k 这样（同状态行）。 */
@Composable
private fun TokensRow(label: Int, tag: String, f: Facet<Long>, enabled: Boolean, error: String?, onEdit: () -> Unit, onReset: () -> Unit) {
    FacetRow(
        label = stringResource(label),
        value = f.value?.let(Format::tokens) ?: stringResource(R.string.value_unknown),
        own = f.isOwn,
        source = f.sourceLabel,
        tag = tag,
        enabled = enabled,
        error = error,
        onEdit = onEdit,
        onReset = onReset,
        mono = f.value != null,
    )
}

/** 改一项的框、恢复前问的一句、删除前问的一句。 */
@Composable
private fun ModelDialogs(
    p: Provider,
    m: ProviderModel,
    facts: ModelFacts,
    editing: String?,
    resetting: String?,
    removing: Boolean,
    close: () -> Unit,
    save: (ModelChange) -> Unit,
    remove: () -> Unit,
    usedBy: List<String>,
) {
    val base = ModelChange(p.id, m.id)
    fun text(t: String): Patch<String> = if (t.isEmpty()) Patch.Clear else Patch.Set(t)
    when (editing) {
        "window" -> NumberDialog(stringResource(R.string.field_window), facts.window.own?.toString().orEmpty(),
            facts.window.inherited?.let(Format::tokens), decimal = false, onDone = { save(base.copy(window = text(it))) }, onDismiss = close)
        "maxOutput" -> NumberDialog(stringResource(R.string.field_max_output), facts.maxOutput.own?.toString().orEmpty(),
            facts.maxOutput.inherited?.let(Format::tokens), decimal = false, onDone = { save(base.copy(maxOutput = text(it))) }, onDismiss = close)
        "temperature" -> NumberDialog(stringResource(R.string.field_temperature), facts.temperature.own?.let(::temperatureText).orEmpty(),
            stringResource(R.string.temperature_unset), decimal = true, onDone = { save(base.copy(temperature = text(it))) }, onDismiss = close)
    }
    if (resetting != null) {
        val (name, source) = when (resetting) {
            "inputs" -> stringResource(R.string.field_inputs) to facts.inputs.sourceLabel
            "window" -> stringResource(R.string.field_window) to facts.window.sourceLabel
            "maxOutput" -> stringResource(R.string.field_max_output) to facts.maxOutput.sourceLabel
            "effort" -> stringResource(R.string.field_effort) to facts.effort.sourceLabel
            else -> stringResource(R.string.field_temperature) to facts.temperature.sourceLabel
        }
        AskDialog(
            title = stringResource(R.string.model_reset_ask, name),
            text = source?.let { stringResource(R.string.model_reset_text, it) },
            confirm = stringResource(R.string.model_reset),
            onConfirm = {
                save(
                    when (resetting) {
                        "inputs" -> base.copy(inputs = Patch.Clear)
                        "window" -> base.copy(window = Patch.Clear)
                        "maxOutput" -> base.copy(maxOutput = Patch.Clear)
                        "effort" -> base.copy(effort = Patch.Clear)
                        else -> base.copy(temperature = Patch.Clear)
                    },
                )
            },
            onDismiss = close,
        )
    }
    if (removing) {
        AskDialog(
            title = stringResource(R.string.model_remove_ask, m.id),
            text = usedBy.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.model_remove_used, it.joinToString(stringResource(R.string.list_sep))) },
            confirm = stringResource(R.string.remove),
            danger = true,
            onConfirm = remove,
            onDismiss = close,
        )
    }
}
