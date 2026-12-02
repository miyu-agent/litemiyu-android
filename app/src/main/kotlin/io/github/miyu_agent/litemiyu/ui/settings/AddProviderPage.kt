package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
            hub.clearNote()
        } else {
            nav.pop()
        }
    }
    val added = (state.note as? Note.Added)?.provider
    SettingsPage(stringResource(R.string.add_provider), onBack = back, scroll = added != null || choice != null) {
        SettingsGate(state) { readOnly ->
            val c = choice
            when {
                added != null -> AddedResult(
                    added,
                    onOpen = { nav.replace(Page.Provider(added.id)) },
                    onDone = { nav.pop() },
                )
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
                )
            }
        }
    }
}

/** 加上了：名字、几个模型；模型列表没取到（`modelsError`）时说明「加上了，但是模型列表没取到」和原因。 */
@Composable
fun AddedResult(p: Provider, onOpen: () -> Unit, onDone: () -> Unit) {
    SectionLabel(p.name)
    Outcome(stringResource(R.string.added_ok, p.name), ok = true)
    val err = p.modelsError
    if (err != null) {
        Outcome(stringResource(R.string.added_models_error, err), ok = false)
    } else {
        Hint(pluralText(R.plurals.models_fetched, p.models.count { it.selectable }))
    }
    if (!p.usable) Hint(p.reason ?: stringResource(R.string.provider_unusable), color = LocalLm.current.warn)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedButton(onClick = onOpen, modifier = Modifier.testTag("open_added")) { Text(stringResource(R.string.open_provider)) }
        OutlinedButton(onClick = onDone, modifier = Modifier.testTag("done")) { Text(stringResource(R.string.done)) }
    }
}
