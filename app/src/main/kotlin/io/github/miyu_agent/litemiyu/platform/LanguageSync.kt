package io.github.miyu_agent.litemiyu.platform

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 应用启动、回到前台时（[foreground] 变真）、核心重新连上时，把应用现在的语言写给核心的 `ui.language`（[LanguageRule]）。
 * 一样的不写；核心不带设置扩展、没有这一项的不管。写走 [SettingsHub.set]，同设置「通用」里改：开着的会话下一句话以前重接，
 * 核心以后说的话换成这种语言。
 */
class LanguageSync(
    private val context: Context,
    private val hub: SettingsHub,
    private val foreground: StateFlow<Boolean>,
    private val log: (String) -> Unit,
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(foreground, hub.state) { fg, s -> fg && s.supported == true }
                .distinctUntilChanged()
                .collect { ready -> if (ready) check() }
        }
    }

    private suspend fun check() {
        if (hub.state.value.items == null) hub.loadItems()
        val items = withTimeoutOrNull(WAIT_MS) { hub.state.first { it.items != null }.items } ?: return
        val item = items.firstOrNull { it.key == LanguageRule.KEY } ?: return
        val want = LanguageRule.coreValue(appTags())
        if (!LanguageRule.needsWrite(item.value, item.default, want)) return
        if (item.choices.isNotEmpty() && item.choices.none { it.value == want }) return
        log("ui.language ${item.value ?: item.default} -> $want (app language)")
        hub.set(LanguageRule.KEY, want)
    }

    /** 应用自己选的语言：Android 13 起是系统的「应用语言」（设置里、系统设置里改的都在这），以下是 [AppLanguage] 记的。 */
    private fun appTags(): String? = if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags()
    } else {
        AppLanguage.savedTag(context)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
