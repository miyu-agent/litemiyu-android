package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「提示词」：一个多行的编辑框，「保存」和「恢复内置」。`builtin` 为真时上面说明现在用的是内置的（内置的提示词是空的：这时
 * 编辑框是空的，说明「现在没有额外的提示词」）。有没保存的改动时离开要问一句。
 */
@Composable
fun PromptPage(state: SettingsState, hub: SettingsHub, nav: Navigator) {
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            hub.clearNote()
            hub.loadPrompt()
        }
    }
    DisposableEffect(Unit) { onDispose { hub.clearNote() } }
    val prompt = state.prompt
    // 编辑框里的字：读到核心的提示词以后放进去一次；之后人改的不被核心的覆盖（存了以后两边一样）。
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(prompt) { if (text == null && prompt != null) text = prompt.text }
    val dirty = prompt != null && text != null && text != prompt.text
    var leaving by rememberSaveable { mutableStateOf(false) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    // 恢复内置以后编辑框跟着核心回来的那一份。
    LaunchedEffect(state.note) { if (state.note == Note.PromptSaved(reset = true)) text = state.prompt?.text }
    SettingsPage(stringResource(R.string.menu_prompt), onBack = { if (dirty) leaving = true else nav.pop() }) {
        SettingsGate(state) { readOnly ->
            if (prompt == null) return@SettingsGate Working(stringResource(R.string.loading))
            Hint(stringResource(R.string.prompt_description))
            if (prompt.builtin) {
                Banner(
                    stringResource(if (prompt.text.isEmpty()) R.string.prompt_builtin_empty else R.string.prompt_builtin),
                    color = LocalLm.current.dim,
                )
            }
            val busy = state.busy
            PromptField(text.orEmpty(), { text = it }, enabled = !readOnly && busy == null)
            when (val n = state.note) {
                is Note.PromptSaved -> promptSavedLine(prompt.builtin)?.let { Outcome(stringResource(it), ok = true) }
                is Note.Failed -> if (n.op == Op.PROMPT) Outcome(n.message, ok = false)
                else -> Unit
            }
            // 「保存」是这一页主要的事，在右；「恢复内置」会扔掉改过的提示词（点了先问一句），只有字、贴在左边（docs/02 第四节「按钮的位置」）
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                BusyButton(
                    stringResource(R.string.reset_builtin),
                    busy = busy?.op == Op.PROMPT && !dirty,
                    enabled = !readOnly && !prompt.builtin,
                    tag = "reset_prompt",
                    light = true,
                ) { resetting = true }
                Spacer(Modifier.weight(1f))
                BusyButton(stringResource(R.string.save), busy = busy?.op == Op.PROMPT && dirty, enabled = !readOnly && dirty, tag = "save_prompt") {
                    hub.savePrompt(text.orEmpty())
                }
            }
        }
    }
    if (leaving) {
        AskDialog(
            stringResource(R.string.unsaved_title),
            stringResource(R.string.unsaved_text),
            confirm = stringResource(R.string.discard),
            danger = true,
            onConfirm = {
                leaving = false
                nav.pop()
            },
            onDismiss = { leaving = false },
            dismiss = stringResource(R.string.keep_editing),
        )
    }
    if (resetting) {
        AskDialog(
            stringResource(R.string.prompt_reset_ask),
            stringResource(R.string.prompt_reset_ask_note),
            confirm = stringResource(R.string.reset_builtin),
            danger = true,
            onConfirm = {
                resetting = false
                hub.resetPrompt()
            },
            onDismiss = { resetting = false },
        )
    }
}

/**
 * 存了、恢复了以后编辑框下面那一行绿字。现在用的是内置的（恢复了内置、或者存成了和内置一样的）时上面的说明框已经写着「没有改过，用的是
 * 内置的」，不再说第二遍（帮手五十一记的：恢复以后说明框和绿字同时在）；说明框不在时写「已保存，新会话开始使用」。
 */
internal fun promptSavedLine(builtin: Boolean): Int? = if (builtin) null else R.string.prompt_saved

/**
 * 提示词的编辑框（「提示词」那一页和首次引导的「AI 提示词」一步共用）：固定高度，内容多了在框里面滚动，不把页面撑长（docs/02
 * 第八节第 3 条）；框自己会把光标所在的那一行滚进看得见的地方。空着时写一句示例。
 */
@Composable
fun PromptField(text: String, onChange: (String) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    OutlinedTextField(
        text,
        onChange,
        enabled = enabled,
        textStyle = BodyStyle,
        placeholder = { Text(stringResource(R.string.prompt_placeholder)) },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            // 矮窗口（横屏、分屏）里矮一截：框、下面「保存」那一排和上面的说明一屏放得下（docs/02 第二十八节第 4 条）
            .height(if (WindowFit.short()) PROMPT_HEIGHT_SHORT else PROMPT_HEIGHT)
            .testTag("prompt_input"),
    )
}

/** 提示词的框多高：约 8 行。 */
private val PROMPT_HEIGHT = 220.dp
private val PROMPT_HEIGHT_SHORT = 140.dp
