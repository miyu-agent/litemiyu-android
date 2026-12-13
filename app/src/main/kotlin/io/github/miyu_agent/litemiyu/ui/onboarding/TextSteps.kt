package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingKind
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.PromptField
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsGate
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 首次引导里填字、选一项的三步：AI 提示词、用户身份、选择预设（docs/02 第七节第 5 条）。说明照终端这几步的原话；
// 每一项的名字和说明用核心给的（`prompt/get`、`settings/list`）；存的路子和设置页一样（[SettingsHub]）。

/** AI 提示词：一个多行的编辑框（设置里「提示词」的 [PromptField]），改了才存；空着就是不加。还没有自己的提示词的先写上那一句（SY-2）。 */
@Composable
fun ColumnScope.PromptStep(
    state: SettingsState,
    hub: SettingsHub,
    seeded: Boolean,
    onSeeded: () -> Unit,
    onNext: () -> Unit,
) {
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadPrompt() }
    val prompt = state.prompt
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    // 还没有自己的提示词的，先写上那一句（[OnboardingPlan.STARTER_PROMPT]），框里看到的就是它；写成了 prompt 换成新的那一份。
    // 写过没有记在整个引导上（[seeded]、[onSeeded]，OnboardingPage）：这一趟清空过的，返回再进这一步不再写回去。
    LaunchedEffect(prompt) {
        if (OnboardingPlan.shouldSeedPrompt(prompt, seeded)) {
            onSeeded()
            hub.savePrompt(OnboardingPlan.STARTER_PROMPT)
            return@LaunchedEffect
        }
        if (text == null && prompt != null) text = prompt.text
    }
    // 点「下一步」时跑完了几个操作；变大了就是存完了，存成了再往下走。
    var waitFrom by remember { mutableStateOf<Int?>(null) }
    val saving = waitFrom != null
    LaunchedEffect(state.opsDone) {
        val from = waitFrom ?: return@LaunchedEffect
        if (state.opsDone <= from) return@LaunchedEffect
        waitFrom = null
        if (state.note is Note.PromptSaved) onNext()
    }
    val dirty = prompt != null && text != null && text != prompt.text
    StepScaffold(
        StepButtons(
            onSkip = onNext,
            onNext = {
                if (dirty) {
                    waitFrom = state.opsDone
                    hub.savePrompt(text.orEmpty())
                } else {
                    onNext()
                }
            },
            busy = saving,
        ),
    ) {
        StepTitle(stringResource(R.string.onb_prompt_title), stringResource(R.string.onb_prompt_sub))
        SettingsGate(state) { readOnly ->
            if (prompt == null) return@SettingsGate Working(stringResource(R.string.loading))
            PromptField(text.orEmpty(), { text = it }, enabled = !readOnly && !saving)
            (state.note as? Note.Failed)?.takeIf { it.op == Op.PROMPT }?.let { Outcome(it.message, ok = false) }
        }
    }
}

/**
 * 用户身份：称呼、期望的回复语言、关于你的描述（核心的 `profile.*` 三项），名字和说明用核心给的，框里的示例照终端。
 * 「下一步」把改过的几项一起交给核心（[SettingsHub.setMany]）；核心拒绝的写在那一项下面，留在这一步。
 */
@Composable
fun ColumnScope.ProfileStep(state: SettingsState, hub: SettingsHub, onNext: () -> Unit) {
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadItems() }
    val items = state.items?.let { all -> OnboardingPlan.PROFILE_KEYS.mapNotNull { k -> all.firstOrNull { it.key == k } } }
    var typed by rememberSaveable { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(items) {
        if (typed == null && items != null) typed = items.associate { it.key to it.value?.toString().orEmpty() }
    }
    // 交出去的几项和那时跑完了几个操作；变大了就是交完了，没有被拒的再往下走。
    var sent by remember { mutableStateOf<Pair<Set<String>, Int>?>(null) }
    LaunchedEffect(state.opsDone) {
        val (keys, from) = sent ?: return@LaunchedEffect
        if (state.opsDone <= from) return@LaunchedEffect
        sent = null
        if (keys.none { it in state.rejected }) onNext()
    }
    StepScaffold(
        StepButtons(
            onSkip = onNext,
            onNext = {
                val changes = OnboardingPlan.profileChanges(items.orEmpty(), typed.orEmpty())
                if (changes.isEmpty()) {
                    onNext()
                } else {
                    sent = changes.keys to state.opsDone
                    hub.setMany(changes)
                }
            },
            busy = sent != null,
        ),
    ) {
        StepTitle(stringResource(R.string.onb_profile_title), stringResource(R.string.onb_profile_sub))
        SettingsGate(state) { readOnly ->
            if (items == null) return@SettingsGate Working(stringResource(R.string.loading))
            for (item in items) {
                ProfileField(
                    item,
                    text = typed?.get(item.key).orEmpty(),
                    onChange = { v -> typed = typed.orEmpty() + (item.key to v) },
                    rejected = state.rejected[item.key],
                    enabled = !readOnly && sent == null,
                )
            }
        }
    }
}

@Composable
private fun ProfileField(item: SettingItem, text: String, onChange: (String) -> Unit, rejected: String?, enabled: Boolean) {
    val c = LocalLm.current
    val multiline = item.kind == SettingKind.MULTILINE
    val example = when (item.key) {
        "profile.name" -> stringResource(R.string.onb_profile_hint_name)
        "profile.preferred_reply_language" -> stringResource(R.string.onb_profile_hint_language)
        "profile.about" -> stringResource(R.string.onb_profile_hint_about)
        else -> null
    }
    OutlinedTextField(
        text,
        onChange,
        enabled = enabled,
        label = { Text(item.label) },
        placeholder = example?.let { { Text(it) } },
        supportingText = (rejected ?: item.help)?.let { { Text(it, color = if (rejected != null) c.error else c.dim) } },
        isError = rejected != null,
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        textStyle = BodyStyle,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("field_${item.key}"),
    )
}

/**
 * 选择预设：只在内置的两个之间选（全部功能、最精简，[OnboardingPlan.presetChoices]），名字和说明用核心给的（`sessions.default`）。
 * 点了就存。
 */
@Composable
fun ColumnScope.PresetStep(state: SettingsState, hub: SettingsHub, onNext: () -> Unit) {
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadItems() }
    val item = state.items?.firstOrNull { it.key == OnboardingPlan.PRESET_KEY }
    val c = LocalLm.current
    StepScaffold(StepButtons(onSkip = onNext, onNext = onNext)) {
        StepTitle(stringResource(R.string.onb_preset_title), stringResource(R.string.onb_preset_sub))
        SettingsGate(state) { readOnly ->
            if (state.items == null) return@SettingsGate Working(stringResource(R.string.loading))
            if (item == null) return@SettingsGate
            SectionLabel(item.label)
            val enabled = !readOnly && state.busy == null
            for (choice in OnboardingPlan.presetChoices(item)) {
                val selected = choice.value == item.value
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(enabled = enabled && !selected, role = Role.RadioButton) { hub.set(item.key, choice.value) }
                        .testTag("preset_${choice.value}")
                        .padding(horizontal = 4.dp),
                ) {
                    RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
                    Text(choice.label, color = c.text, style = BodyStyle)
                }
            }
            // 核心给的说明（「新会话默认使用的预设」）和上面的标题「默认预设」、这一步的说明说的是同一件事，不再写一遍
            state.rejected[item.key]?.let { Hint(it, color = c.error) }
        }
    }
}
