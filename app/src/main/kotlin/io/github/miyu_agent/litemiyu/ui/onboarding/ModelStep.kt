package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CatalogLoad
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.settings.BusyButton
import io.github.miyu_agent.litemiyu.ui.settings.KeyField
import io.github.miyu_agent.litemiyu.ui.settings.NewChoice
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.ProviderForm
import io.github.miyu_agent.litemiyu.ui.settings.ProviderPicker
import io.github.miyu_agent.litemiyu.ui.settings.SettingsGate
import io.github.miyu_agent.litemiyu.ui.settings.rememberKeyState
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.settings.secretOrNull

/**
 * 首次引导的第二步：接一个模型。复用设置里添加供应商的那一套（[ProviderPicker]、[ProviderForm]）；提交以后核心加上、测试连接，
 * 通过了把这一家的一个模型设成默认对话模型（[SettingsHub.add] 的 connect）。测试没通过：显示核心的话，可以换一个密钥再试
 * （[SettingsHub.connect]），也可以换一家（这一家已经加上了，留在设置里）。
 */
@Composable
fun ModelStep(state: SettingsState, hub: SettingsHub, modifier: Modifier) {
    var choice by remember { mutableStateOf<NewChoice?>(null) }
    // 测试没通过的那一次：换密钥再试的时候结果还没回来，页面停在「再试」上。
    var failed by remember { mutableStateOf<Note.Tested?>(null) }
    LaunchedEffect(state.note) { (state.note as? Note.Tested)?.takeIf { !it.result.ok }?.let { failed = it } }
    LaunchedEffect(state.supported) { if (state.supported == true && state.catalog == CatalogLoad.Idle) hub.loadCatalog() }
    Column(modifier) {
        SettingsGate(state) { readOnly ->
            val note = state.note
            val c = choice
            when {
                note is Note.Connected -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_model_sub))
                    Outcome(stringResource(R.string.connected, note.provider.name, note.model), ok = true)
                    if (note.detail.isNotEmpty()) Outcome(note.detail, ok = true)
                }
                failed != null -> Retry(failed!!, state, hub) {
                    hub.clearNote()
                    failed = null
                    choice = null
                }
                c == null -> ProviderPicker(
                    state,
                    configured = state.providers?.providers.orEmpty().mapNotNull { it.catalog }.toSet(),
                    onRetry = { hub.loadCatalog(refresh = true) },
                    onPick = {
                        hub.clearNote()
                        choice = it
                    },
                    modifier = Modifier.fillMaxSize(),
                    header = { item { StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_model_sub)) } },
                )
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    ProviderForm(
                        c,
                        busy = state.busy?.op == Op.ADD || state.busy?.op == Op.TEST,
                        enabled = !readOnly && state.busy == null,
                        submitLabel = stringResource(R.string.test_and_use),
                        error = (note as? Note.Failed)?.takeIf { !it.cancelled }?.message,
                        onSubmit = { hub.add(it, connect = true) },
                    )
                    if (state.busy?.op == Op.TEST) Working(stringResource(R.string.testing))
                    TextButton(onClick = { choice = null; hub.clearNote() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.choose_another))
                    }
                }
            }
        }
    }
}

/** 测试没通过：核心的话；换一个密钥（不填就用原来的）再试；或者换一家。 */
@Composable
private fun Retry(note: Note.Tested, state: SettingsState, hub: SettingsHub, onOther: () -> Unit) {
    val key = rememberKeyState()
    val busy = state.busy
    Column(Modifier.verticalScroll(rememberScrollState())) {
        StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_retry_sub))
        if (busy == null) Outcome(note.result.detail, ok = false) else Working(stringResource(R.string.testing))
        KeyField(key, enabled = busy == null, saved = true)
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            BusyButton(stringResource(R.string.retry), busy = busy != null, enabled = true, tag = "retry_connect") {
                val secret = key.secretOrNull()
                key.clearText()
                hub.connect(note.id, secret)
            }
        }
        TextButton(onClick = onOther, enabled = busy == null, modifier = Modifier.padding(horizontal = 8.dp).testTag("choose_another")) {
            Text(stringResource(R.string.choose_another))
        }
    }
}
