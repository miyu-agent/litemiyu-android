package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.engine.CatalogLoad
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.settings.CancelButton
import io.github.miyu_agent.litemiyu.ui.settings.FormSubmit
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.KeyField
import io.github.miyu_agent.litemiyu.ui.settings.ModelChoiceList
import io.github.miyu_agent.litemiyu.ui.settings.NewChoice
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.ProviderForm
import io.github.miyu_agent.litemiyu.ui.settings.ProviderPicker
import io.github.miyu_agent.litemiyu.ui.settings.SettingsGate
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.settings.rememberKeyState
import io.github.miyu_agent.litemiyu.ui.settings.secretOrNull

/**
 * 首次引导的「模型」一步：接一家供应商，再选默认的对话模型（docs/02 第七节第 5 条）。
 * 接：复用设置里添加供应商的那一套（[ProviderPicker]、[ProviderForm]）；提交以后核心加上、测试连接（[SettingsHub.add] 的 connect）。
 * 测试没通过：显示核心的话，可以换一个密钥再试（[SettingsHub.connect]），也可以换一家（这一家已经加上了，留在设置里）。
 * 通过了：列出这一家能选的模型（[ModelChoiceList]），核心测试时用的那个排最前、预先选中；核心没说用的哪个就不预选。
 * 人选了点「下一步」才设成默认的对话模型。已经有能用的供应商、只差默认模型的（上次走到这里退出了），直接从选模型开始。
 */
@Composable
fun ColumnScope.ModelStep(state: SettingsState, hub: SettingsHub, modelReady: Boolean, onNext: () -> Unit) {
    var choice by remember { mutableStateOf<NewChoice?>(null) }
    // 人点了「换一家」：已经接好的模型先不管，回到选供应商。
    var another by rememberSaveable { mutableStateOf(false) }
    // 测试没通过的那一次：换密钥再试的时候结果还没回来，页面停在「再试」上。
    var failed by remember { mutableStateOf<Note.Tested?>(null) }
    // 测试通过的那一次：设默认模型时核心的回答会清掉 Note.Connected，这里留着，页面停在选模型上。
    var connected by remember { mutableStateOf<Note.Connected?>(null) }
    LaunchedEffect(state.note) {
        when (val n = state.note) {
            is Note.Tested -> if (!n.result.ok) failed = n
            is Note.Connected -> connected = n
            else -> Unit
        }
    }
    LaunchedEffect(state.supported) { if (state.supported == true && state.catalog == CatalogLoad.Idle) hub.loadCatalog() }
    val note = state.note
    // 要选模型的那一家：刚测试通过的；或者已经有能用的、还没设默认模型的（上次停在这里）。
    // 测试没通过、正在填表的时候不跳到选模型（没通过的那一家也可能算「能用」：能用只是说配置推得出地址和接口）。
    val pending = connected?.provider ?: if (!modelReady && !another && failed == null && choice == null) {
        state.providers?.providers?.firstOrNull { p -> p.usable && p.models.any { it.selectable } }
    } else null
    val toOther: () -> Unit = {
        hub.clearNote()
        connected = null
        failed = null
        choice = null
        another = true
    }
    // 在填某一家的表、或者测试没通过停在「再试」上：系统的返回键回到供应商的清单（和「换一家」一样），不退出这一步。
    BackHandler(enabled = pending == null && (choice != null || failed != null)) { toOther() }
    // 填密钥、再试、目录没取到这几页主要的按钮（测试连接、重试）在页底那一排的右端，「跳过」紧挨在它左边（docs/02 第四节；项目主人
    // 2026-12-05：原来「测试连接」在密钥框下面，右下角是「跳过」，习惯去点右下角就跳过了）
    val form = remember { FormSubmit() }
    val retry = remember { FormSubmit() }
    val canEdit = state.supported == true && state.broken == null
    val bar = when {
        failed != null -> StepButtons(onSkip = onNext, onNext = { retry.action?.invoke() }, nextLabel = R.string.retry, busy = state.busy != null)
        choice != null -> StepButtons(
            onSkip = onNext,
            onNext = { form.action?.invoke() },
            nextLabel = R.string.test_and_use,
            nextEnabled = canEdit,
            busy = state.busy != null,
        )
        state.catalog is CatalogLoad.Failed -> StepButtons(
            onSkip = onNext,
            onNext = { hub.loadCatalog(refresh = true) },
            nextLabel = R.string.retry,
            busy = state.busy?.op == Op.CATALOG,
        )
        else -> StepButtons(onSkip = onNext)
    }
    when {
        pending != null -> PickModel(pending, connected?.tested, state, hub, onNext, onOther = toOther)
        modelReady && !another -> StepScaffold(StepButtons(onSkip = null, onNext = onNext)) {
            StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_model_sub))
            Outcome(stringResource(R.string.onb_pick_saved, state.providers?.chat.orEmpty()), ok = true)
            TextButton(onClick = toOther, modifier = Modifier.padding(horizontal = 8.dp).testTag("choose_another")) {
                Text(stringResource(R.string.choose_another))
            }
        }
        else -> StepScaffold(bar, scroll = false) {
            Column(Modifier.fillMaxSize()) {
                SettingsGate(state) { readOnly ->
                    val c = choice
                    when {
                        failed != null -> Retry(failed!!, state, hub, onOther = toOther, bar = retry)
                        c == null -> ProviderPicker(
                            state,
                            configured = state.providers?.providers.orEmpty().mapNotNull { it.catalog }.toSet(),
                            onRetry = { hub.loadCatalog(refresh = true) },
                            onPick = {
                                hub.clearNote()
                                choice = it
                            },
                            modifier = Modifier.fillMaxSize(),
                            onSkip = onNext,
                            inlineActions = false,
                            header = { item { StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_model_sub)) } },
                        )
                        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            ProviderForm(
                                c,
                                busy = state.busy?.op == Op.ADD || state.busy?.op == Op.TEST,
                                enabled = !readOnly && state.busy == null,
                                submitLabel = stringResource(R.string.test_and_use),
                                error = (note as? Note.Failed)?.takeIf { !it.cancelled }?.message,
                                onSubmit = {
                                    another = false
                                    hub.add(it, connect = true)
                                },
                                onCancel = { hub.cancel() },
                                bar = form,
                            )
                            // 测试被人停下了：说一句，表照旧能再交
                            if ((note as? Note.Failed)?.cancelled == true) Hint(stringResource(R.string.test_cancelled))
                            TextButton(onClick = toOther, modifier = Modifier.padding(horizontal = 8.dp).testTag("choose_another")) {
                                Text(stringResource(R.string.choose_another))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 选默认的对话模型：这一家能选的模型，[tested]（核心测试时用的）排最前、预先选中。点「下一步」设成默认（`models/default`）、
 * 设好了再往下走。
 */
@Composable
private fun ColumnScope.PickModel(
    p: Provider,
    tested: String?,
    state: SettingsState,
    hub: SettingsHub,
    onNext: () -> Unit,
    onOther: () -> Unit,
) {
    val models = remember(p, tested) { OnboardingPlan.orderModels(p.models, tested) }
    var picked by rememberSaveable(p.id) { mutableStateOf(tested?.takeIf { t -> models.any { it.id == t } }) }
    // 点「下一步」时跑完了几个操作；变大了就是设完了（核心回了、列表重读过），设成了再往下走；没成的留在这一步，写出核心的话。
    var waitFrom by remember { mutableStateOf<Int?>(null) }
    val saving = waitFrom != null
    val busy = state.busy?.op == Op.DEFAULTS
    LaunchedEffect(state.opsDone) {
        val from = waitFrom ?: return@LaunchedEffect
        if (state.opsDone <= from) return@LaunchedEffect
        waitFrom = null
        if (state.providers?.chat == "${p.id}/$picked") onNext()
    }
    StepScaffold(
        StepButtons(
            onSkip = onNext,
            onNext = {
                val m = picked ?: return@StepButtons
                waitFrom = state.opsDone
                hub.setDefaults(chat = Patch.Set("${p.id}/$m"))
            },
            nextEnabled = picked != null,
            busy = busy || saving,
        ),
        scroll = false,
    ) {
        ModelChoiceList(
            p.id,
            models,
            selected = picked,
            tested = tested,
            // 测试时用的那个照旧排在最前、预先选中，不再注明（docs/02 第八节第 3 条）
            testedNote = null,
            enabled = !busy,
            onPick = { picked = it },
            modifier = Modifier.fillMaxSize(),
        ) {
            StepTitle(stringResource(R.string.onb_pick_title), stringResource(R.string.onb_pick_sub))
            Outcome(pluralStringResource(R.plurals.onb_connected, models.size, models.size, p.name), ok = true)
            (state.note as? Note.Failed)?.takeIf { it.op == Op.DEFAULTS }?.let { Outcome(it.message, ok = false) }
            TextButton(onClick = onOther, modifier = Modifier.padding(horizontal = 8.dp).testTag("choose_another")) {
                Text(stringResource(R.string.choose_another))
            }
        }
    }
}

/**
 * 测试没通过：核心的话；换一个密钥（不填就用原来的）再试；或者换一家。「重试」「跳过」在页底那一排（[bar] 交「重试」的动作）；
 * 在连的时候这里写「正在连接…」和「取消」（停下这一次，留在这一步）。
 */
@Composable
private fun Retry(note: Note.Tested, state: SettingsState, hub: SettingsHub, onOther: () -> Unit, bar: FormSubmit) {
    val key = rememberKeyState()
    val busy = state.busy
    Column(Modifier.verticalScroll(rememberScrollState())) {
        StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_retry_sub))
        if (busy == null) {
            Outcome(note.result.detail, ok = false)
        } else {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Working(stringResource(R.string.testing), Modifier.weight(1f))
                CancelButton { hub.cancel() }
            }
        }
        // 再试的那一次被人停下了：原来的原因照旧写着，另说一句停下了
        if (busy == null && (state.note as? Note.Failed)?.cancelled == true) Hint(stringResource(R.string.test_cancelled))
        KeyField(key, enabled = busy == null, saved = true)
        SideEffect {
            bar.action = {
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
