package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.engine.CatalogLoad
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 添加供应商：先选一家（[ProviderPicker]），再填（[ProviderForm]），提交以后显示核心回来的结果（[AddedResult]）。
 * 返回键：在跑的联网操作先取消；在填的时候回到选，在选的时候退出这一页。离开这一页时取消在跑的、忘掉目录（下次进来再取，
 * 有缓存时核心不联网）。
 */
@Composable
fun AddProviderPage(state: SettingsState, hub: SettingsHub, nav: Navigator) {
    var choice by remember { mutableStateOf<NewChoice?>(null) }
    // 加上了的那一家：问默认模型、设默认模型时核心的回答会清掉 Note.Added，这里留着，页面停在结果上。
    var kept by remember { mutableStateOf<Provider?>(null) }
    // 加上的时候还没有默认的对话模型：问一句（设好以后这一块写结果，不再问）。
    var ask by remember { mutableStateOf(false) }
    LaunchedEffect(state.note) {
        (state.note as? Note.Added)?.let {
            kept = it.provider
            ask = state.providers?.chat == null
        }
        // 「模型列表没取到」点了重试：换成重取以后的样子
        (state.note as? Note.Refreshed)?.let { r -> if (r.provider.id == kept?.id) kept = r.provider }
    }
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            hub.clearNote()
            if (state.catalog == CatalogLoad.Idle) hub.loadCatalog()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            hub.cancel()
            hub.forgetCatalog()
            hub.clearNote()
        }
    }
    val busy = state.busy
    val back: () -> Unit = {
        if (busy != null) hub.cancel()
        if (choice != null) {
            choice = null
            kept = null
            hub.clearNote()
        } else {
            nav.pop()
        }
    }
    val added = (state.note as? Note.Added)?.provider ?: kept
    SettingsPage(stringResource(R.string.add_provider), onBack = back, scroll = added != null || choice != null) {
        SettingsGate(state) { readOnly ->
            val c = choice
            when {
                added != null -> {
                    // 还没有默认的对话模型：问一句要不要把这一家的哪个模型设成默认（列表照重读以后的）。问的时候「设为默认」是这一页
                    // 右下角主要的那个，「完成」是它左边只有字的（不设、走了）；不问的时候「完成」在右下角（docs/02 第四节「按钮的位置」）
                    val now = state.providers?.providers?.firstOrNull { it.id == added.id } ?: added
                    val asking = !readOnly && ask && now.models.any { it.selectable }
                    AddedResult(
                        added,
                        onOpen = { nav.replace(Page.Provider(added.id)) },
                        onDone = if (asking) null else ({ nav.pop() }),
                        retrying = busy?.op == Op.REFRESH,
                        failed = (state.note as? Note.Failed)?.takeIf { it.op == Op.REFRESH && it.target == added.id && !it.cancelled }?.message,
                        onRetry = { hub.refreshModels(added.id) },
                        onCancel = { hub.cancel() },
                    )
                    if (asking) AskDefaultModel(now, state, hub, onDone = { nav.pop() })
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
                )
                else -> ProviderForm(
                    c,
                    busy = busy?.op == Op.ADD,
                    enabled = !readOnly && busy == null,
                    submitLabel = stringResource(R.string.add),
                    error = (state.note as? Note.Failed)?.takeIf { it.op == Op.ADD && !it.cancelled }?.message,
                    onSubmit = { hub.add(it) },
                    onCancel = { hub.cancel() },
                )
            }
        }
    }
}

/**
 * 加上了：名字、几个模型；模型列表没取到（`modelsError`）时说明「加上了，但是模型列表没取到」和原因。「查看这家供应商」只有字、
 * 跟在这一段下面靠左（去另一页看，不是这一页要做完的事）；[onDone] 不是 null 时最后一排右边是「完成」（后面还问默认模型的，
 * 「完成」放在那一段的最后一排，[AskDefaultModel]）。
 */
@Composable
fun AddedResult(
    p: Provider,
    onOpen: () -> Unit,
    onDone: (() -> Unit)?,
    retrying: Boolean = false,
    failed: String? = null,
    onRetry: () -> Unit = {},
    onCancel: () -> Unit = {},
) {
    SectionLabel(p.name)
    Outcome(stringResource(R.string.added_ok, p.name), ok = true)
    val err = failed ?: p.modelsError
    if (err != null) {
        Outcome(stringResource(R.string.added_models_error, err), ok = false)
        // 模型列表没取到：在这里重取（原来只有「打开供应商」「完成」）
        ActionRow {
            if (retrying) CancelButton(onCancel)
            BusyButton(stringResource(R.string.retry), busy = retrying, enabled = true, tag = "models_retry", onClick = onRetry)
        }
    } else {
        Hint(pluralText(R.plurals.models_fetched, p.models.count { it.selectable }))
    }
    if (!p.usable) Hint(p.reason ?: stringResource(R.string.provider_unusable), color = LocalLm.current.warn)
    TextButton(onClick = onOpen, modifier = Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp).testTag("open_added")) {
        Text(stringResource(R.string.open_provider))
    }
    if (onDone != null) {
        ActionRow(Modifier.padding(vertical = 8.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp).testTag("done")) { Text(stringResource(R.string.done)) }
        }
    }
}
