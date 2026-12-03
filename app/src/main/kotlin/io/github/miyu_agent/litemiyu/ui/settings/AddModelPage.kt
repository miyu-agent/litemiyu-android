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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ModelChange
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 给一家手动加一个模型（终端设置里选中一家按 `n` 的「添加模型 · 名字」窗，docs/01 第四节 `models/add`）：模型名（与供应商一致的
 * 模型名）必填；输入类型默认只勾文字（同终端新加时）；上下文窗口、最大输出、温度可以不填。思考程度新加的模型没有档位，不列。
 *
 * 这一家报出过自己的模型列表（`reported`）时先说一句：加了也不会出现在列表和模型选择里（现在的核心照终端的规矩）。加成了：模型在
 * 核心回的那一家里的，换到它的资料页；不在的留在这一页说明。核心说哪一格不对，话写在那一格下面。
 */
@Composable
fun AddModelPage(providerId: String, state: SettingsState, hub: SettingsHub, nav: Navigator) {
    DisposableEffect(Unit) { onDispose { hub.clearNote() } }
    val p = state.providers?.providers?.firstOrNull { it.id == providerId }
    var model by rememberSaveable { mutableStateOf("") }
    var inputs by rememberSaveable { mutableStateOf(listOf("text")) }
    var window by rememberSaveable { mutableStateOf("") }
    var maxOutput by rememberSaveable { mutableStateOf("") }
    var temperature by rememberSaveable { mutableStateOf("") }
    // 这一页点「保存」时的模型名：结果只认它的
    var sent by rememberSaveable { mutableStateOf<String?>(null) }
    val note = state.note
    LaunchedEffect(note) {
        if (note is Note.ModelSaved && note.added && note.provider.id == providerId && note.model == sent && note.visible) {
            nav.replace(Page.Model(providerId, note.model))
        }
    }
    SettingsPage(stringResource(R.string.model_add_title, p?.name ?: providerId), onBack = { nav.pop() }) {
        SettingsGate(state) { readOnly ->
            if (p == null) {
                Hint(stringResource(if (state.providers == null) R.string.loading else R.string.provider_gone))
                return@SettingsGate
            }
            val target = sent?.let { SettingsHub.modelTarget(providerId, it) }
            val failed = (note as? Note.Failed)?.takeIf { it.op == Op.MODEL && it.target == target && !it.cancelled }
            fun errorOf(field: String) = failed?.takeIf { it.field == field }?.message
            val enabled = !readOnly && state.busy == null
            // 旧的核心（模型这一层是 1）上报出过列表的那一家手动加的看不见：先说一句；2 起加了就能选，不说
            if (state.customHidden && p.reported) Hint(stringResource(R.string.model_hidden_ahead), color = LocalLm.current.warn)

            Field(model, { model = it }, R.string.field_model, "model_name", enabled, hint = stringResource(R.string.hint_model))
            errorOf("model")?.let { Outcome(it, ok = false) }

            SectionLabel(stringResource(R.string.field_inputs))
            InputChips(on = inputs, own = true, enabled = enabled) { inputs = it }
            errorOf("inputs")?.let { Outcome(it, ok = false) }

            Field(window, { window = it }, R.string.field_window, "model_window", enabled, hint = stringResource(R.string.value_unknown), keyboard = KeyboardType.Ascii, mono = true)
            errorOf("window")?.let { Outcome(it, ok = false) }
            Field(maxOutput, { maxOutput = it }, R.string.field_max_output, "model_max_output", enabled, hint = stringResource(R.string.value_unknown), keyboard = KeyboardType.Ascii, mono = true)
            errorOf("maxOutput")?.let { Outcome(it, ok = false) }
            Field(temperature, { temperature = it }, R.string.field_temperature, "model_temperature", enabled, hint = stringResource(R.string.temperature_unset), keyboard = KeyboardType.Decimal, mono = true)
            errorOf("temperature")?.let { Outcome(it, ok = false) }

            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                BusyButton(
                    stringResource(R.string.save),
                    busy = state.busy?.op == Op.MODEL && state.busy.target == target,
                    enabled = enabled && model.isNotBlank(),
                    tag = "save_model",
                ) {
                    val name = model.trim()
                    sent = name
                    fun opt(t: String): Patch<String> = t.trim().takeIf { it.isNotEmpty() }?.let { Patch.Set(it) } ?: Patch.Keep
                    hub.addModel(
                        ModelChange(
                            provider = providerId,
                            model = name,
                            inputs = if (inputs.isEmpty()) Patch.Keep else Patch.Set(inputs),
                            window = opt(window),
                            maxOutput = opt(maxOutput),
                            temperature = opt(temperature),
                        ),
                    )
                }
            }
            // 加成了、但核心不列它（这一家报出过自己的列表）：照回答说明，留在这一页
            if (note is Note.ModelSaved && note.added && note.model == sent && !note.visible) Outcome(stringResource(R.string.model_added_hidden), ok = true)
            failed?.takeIf { it.field == null || it.field !in setOf("model", "inputs", "window", "maxOutput", "temperature") }?.let { Outcome(it.message, ok = false) }
        }
    }
}
