package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.KeyState
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderList
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「供应商和模型」：已有的供应商（名字、能不能用、密钥的状态；不能用的写核心给的原因）、「添加供应商」、默认对话模型和
 * 默认看图模型。能不能用全照核心的 `usable`、`reason`。
 */
@Composable
fun ProvidersPage(state: SettingsState, hub: SettingsHub, nav: Navigator) {
    LaunchedEffect(state.supported) {
        if (state.supported == true) {
            hub.loadProviders()
            // 在后台刷新每一家的模型资料（docs/01「模型的资料从哪来」）；回来以后列表跟着换，失败不提示。
            hub.refreshQuietly()
        }
    }
    // 删了一家退回来时写的「已删除，并已清空……」只写这一回：离开这一页就清掉
    DisposableEffect(Unit) { onDispose { hub.clearNote() } }
    SettingsPage(stringResource(R.string.menu_providers), onBack = { nav.pop() }) {
        SettingsGate(state) { readOnly ->
            val list = state.providers
            if (list == null) {
                Working(stringResource(R.string.loading))
                return@SettingsGate
            }
            SectionLabel(stringResource(R.string.providers_header))
            if (list.providers.isEmpty() && list.broken == null) Hint(stringResource(R.string.no_providers))
            for (p in list.providers) {
                ProviderRow(p) { nav.push(Page.Provider(p.id)) }
            }
            // 刚删掉一家（从那一家的页退回来）：连带清掉了什么，照终端删完的状态行
            (state.note as? Note.Removed)?.let { ClearedOutcome(it.cleared) }
            MenuRow(
                stringResource(R.string.add_provider),
                null,
                "add_provider",
                onClick = if (readOnly) null else ({ nav.push(Page.AddProvider) }),
            ) { Icon(LmIcons.Plus, null, tint = if (readOnly) LocalLm.current.faint else LocalLm.current.accent) }

            SectionLabel(stringResource(R.string.default_models_header))
            DefaultRow(list, vision = false) { nav.push(Page.DefaultModel(vision = false)) }
            DefaultRow(list, vision = true) { nav.push(Page.DefaultModel(vision = true)) }
        }
    }
}

/** 一家：名字；下面一行是能不能用（不能用时是核心给的原因）、几个模型、密钥的状态。 */
@Composable
private fun ProviderRow(p: Provider, onClick: () -> Unit) {
    val c = LocalLm.current
    val models = p.models.count { it.selectable }
    MenuRow(p.name, null, "provider_${p.id}", onClick = onClick, trailing = { Chevron() }, below = {
        if (p.usable) {
            Hint(
                listOf(stringResource(R.string.provider_usable), pluralText(R.plurals.model_count, models), keyText(p.key))
                    .joinToString(" · "),
                color = c.dim,
                inset = false,
            )
        } else {
            Hint(p.reason ?: stringResource(R.string.provider_unusable), color = c.warn, inset = false)
            Hint(keyText(p.key), color = c.dim, inset = false)
        }
    })
}

/** 默认模型的一行：现在设的是哪个；没设、指向一家不存在的供应商（核心不替你改）时写出来，提示重新选。 */
@Composable
private fun DefaultRow(list: ProviderList, vision: Boolean, onClick: () -> Unit) {
    val c = LocalLm.current
    val value = if (vision) list.vision else list.chat
    val title = stringResource(if (vision) R.string.default_vision else R.string.default_chat)
    MenuRow(title, null, if (vision) "default_vision" else "default_chat", onClick = onClick, trailing = { Chevron() }, below = {
        Column {
            when {
                value == null -> Hint(
                    stringResource(if (vision) R.string.default_vision_unset else R.string.default_unset),
                    color = c.dim,
                    inset = false,
                )
                isDangling(list, value) -> {
                    Hint(value, color = c.text, inset = false)
                    Hint(stringResource(R.string.default_dangling), color = c.warn, inset = false)
                }
                else -> Hint(value, color = c.text, inset = false)
            }
        }
    })
}

/**
 * 默认模型（`供应商/模型`）指向的供应商不在列表里，或者那一家取回来的模型里已经没有它了（约定的补充规定：删了供应商以后
 * 核心不替你改默认模型）。
 */
fun isDangling(list: ProviderList, value: String): Boolean {
    val provider = list.providers.firstOrNull { it.id == value.substringBefore('/') } ?: return true
    val model = value.substringAfter('/', "")
    return provider.models.isNotEmpty() && provider.models.none { it.id == model }
}

/** 密钥的状态（核心给的 `key`）。 */
@Composable
fun keyText(key: KeyState): String = stringResource(
    when (key) {
        KeyState.SECRET -> R.string.key_state_secret
        KeyState.ENV -> R.string.key_state_env
        KeyState.MISSING -> R.string.key_state_missing
        else -> R.string.key_state_none
    },
)
