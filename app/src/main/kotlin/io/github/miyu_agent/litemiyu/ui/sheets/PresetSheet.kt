package io.github.miyu_agent.litemiyu.ui.sheets

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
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
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.PresetNote
import io.github.miyu_agent.litemiyu.engine.PresetsHub
import io.github.miyu_agent.litemiyu.engine.answerPresetAsk
import io.github.miyu_agent.litemiyu.engine.switchPreset
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.settings.ActionRow
import io.github.miyu_agent.litemiyu.ui.settings.BusyButton
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.settings.PickRow
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 换预设的面板（`/preset`、「这个会话」里的「切换预设」；docs/02 第三十节，照终端 `/preset` 的框 `ui/preset_list.rs`）：一个预设一行，名字后面暗色写
 * 「自带 · 默认 · 当前会话」（核心给的字，照终端拼）；选中的那一行打圆点，打开时选中的是这个会话现在用的。下面靠右两个按钮，同终端回车和 `s`：
 * 「切换并设为默认」（主要的，最右）、「只切换」；选的就是这个会话现在用的、还不是默认的只有「设为默认」（终端在它上面回车只设默认）。
 * 按了以后按钮原地转圈；这个会话有一轮在跑时核心等这一轮结束才换，下面写一句「这一轮结束以后切换」。换成了（或者要先问）面板收起。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetSheet(engine: Engine, current: String?, sessionId: String?, onDismiss: () -> Unit, currentState: String? = null) {
    val c = LocalLm.current
    val hub = remember(engine) { PresetsHub(engine.scope) { engine.client } }
    val state by hub.state.collectAsState()
    LaunchedEffect(hub) { hub.load() }
    val work by engine.presets.work.collectAsState()
    val mine = work?.takeIf { it.sessionId == sessionId }
    var picked by rememberSaveable(current) { mutableStateOf(current) }
    // 按的时候核心回过几次：变大了就是这一次回了（换成了、要先问、出错），收起（问的那一句、弹的话由 [PresetDialogs] 画）
    var sentAt by remember { mutableStateOf<Int?>(null) }
    val answered by engine.presets.answered.collectAsState()
    LaunchedEffect(sentAt, answered) { sentAt?.let { if (answered > it) onDismiss() } }
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags.testTag("preset_sheet"), sheetState = sheetState) {
        Text(stringResource(R.string.presets_title), color = c.dim, style = SmallStyle, modifier = Modifier.padding(horizontal = 20.dp))
        val list = state.list
        val problem = state.error ?: when (state.failure) {
            LocalFailure.CORE_GONE -> stringResource(R.string.settings_core_gone)
            LocalFailure.BAD_REPLY -> stringResource(R.string.settings_bad_reply)
            null -> null
        }
        if (problem != null) Text(problem, color = c.error, style = SmallStyle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp).testTag("preset_error"))
        if (list == null) {
            if (problem == null || state.loading) Working(stringResource(R.string.loading)) else ActionRow {
                BusyButton(stringResource(R.string.retry), busy = false, enabled = true, tag = "preset_retry") { hub.load() }
            }
        } else {
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).padding(top = 4.dp)) {
                items(list.presets, key = { it.id }) { p ->
                    PickRow(
                        p.name,
                        list.marksOf(p, current).joinToString(list.marks.join).ifEmpty { null },
                        selected = p.id == picked,
                        enabled = mine == null,
                        tag = "preset_${p.id}",
                    ) { picked = p.id }
                }
            }
            // 这个会话钉着的那一份在设置里被改过、删过（`state` 不是 same）：再选一次同名的就是换成现在的内容（同终端），照别的预设给按钮
            PresetButtons(list, picked, current.takeIf { currentState == null || currentState == SAME }, mine?.default, onSwitch = { default ->
                val id = picked ?: return@PresetButtons
                sentAt = answered
                engine.switchPreset(id, default)
            })
            if (mine?.waiting == true) {
                Text(stringResource(R.string.preset_wait_turn), color = c.dim, style = SmallStyle, modifier = Modifier.padding(horizontal = 20.dp).testTag("preset_waiting"))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 下面那一排（docs/02 第四节「按钮的位置」：靠右，主要的在最右）。[pressed] 是在办的那一次按的是哪一个（设默认的为真），按的那个原地转圈、别的灰着。 */
@Composable
private fun PresetButtons(list: PresetList, picked: String?, current: String?, pressed: Boolean?, onSwitch: (default: Boolean) -> Unit) {
    val busy = pressed != null
    val p = list.presets.firstOrNull { it.id == picked } ?: return
    val same = p.id == current
    if (same && p.default) return
    ActionRow(Modifier.padding(top = 4.dp)) {
        if (same) {
            BusyButton(stringResource(R.string.preset_set_default), busy = busy, enabled = true, tag = "preset_default") { onSwitch(true) }
        } else {
            BusyButton(stringResource(R.string.preset_switch_only), busy = pressed == false, enabled = !busy, tag = "preset_switch", light = true) { onSwitch(false) }
            BusyButton(stringResource(R.string.preset_switch_default), busy = pressed == true, enabled = !busy, tag = "preset_switch_default") { onSwitch(true) }
        }
    }
}

/**
 * 换预设要问的那一句和弹的话（不论面板开没开都在）：核心说会话里有可压缩的内容时照终端问（核心给的那一句和三个选项：确认、压缩并切换、取消）；
 * 设成了默认的照终端弹「已切换并设为默认：名字」「默认预设：名字」，出错的弹核心的话。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetDialogs(engine: Engine) {
    val context = LocalContext.current
    LaunchedEffect(engine) {
        engine.presets.notes.collect { n ->
            val text = when (n) {
                is PresetNote.DefaultSet -> context.getString(if (n.switched) R.string.preset_default_switched else R.string.preset_default_set, n.name)
                is PresetNote.Said -> n.text
                is PresetNote.Local -> context.getString(if (n.failure == LocalFailure.CORE_GONE) R.string.settings_core_gone else R.string.settings_bad_reply)
            }
            if (text.isNotBlank()) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
    val ask by engine.presets.ask.collectAsState()
    val a = ask ?: return
    // 三个选项照核心给的次序：确认、压缩并切换、取消；画的时候照 M3 的对话框「取消」在左、确认在最右
    val labels = a.choices.takeIf { it.size >= 3 }
        ?: listOf(stringResource(R.string.preset_ask_confirm), stringResource(R.string.preset_ask_compact), stringResource(R.string.cancel))
    AlertDialog(
        onDismissRequest = { engine.answerPresetAsk(2) },
        modifier = DialogTags,
        text = { Text(a.text, modifier = Modifier.testTag("preset_ask_text")) },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { engine.answerPresetAsk(1) }, modifier = Modifier.testTag("preset_ask_compact")) { Text(labels[1]) }
                TextButton(onClick = { engine.answerPresetAsk(0) }, modifier = Modifier.testTag("preset_ask_confirm")) { Text(labels[0]) }
            }
        },
        dismissButton = {
            TextButton(onClick = { engine.answerPresetAsk(2) }, modifier = Modifier.testTag("preset_ask_cancel")) { Text(labels[2]) }
        },
    )
}

/** 会话钉着的预设和配置里的一样（`_meta.litemiyu.preset.state`）。 */
private const val SAME = "same"
