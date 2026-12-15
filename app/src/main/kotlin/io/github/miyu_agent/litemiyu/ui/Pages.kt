package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.background.BackgroundPage
import io.github.miyu_agent.litemiyu.ui.files.FileAccessPage
import io.github.miyu_agent.litemiyu.ui.files.FolderPage
import io.github.miyu_agent.litemiyu.ui.about.AboutPage
import io.github.miyu_agent.litemiyu.ui.about.LicenseTextPage
import io.github.miyu_agent.litemiyu.ui.about.LicensesPage
import io.github.miyu_agent.litemiyu.ui.onboarding.OnboardingPage
import io.github.miyu_agent.litemiyu.ui.settings.AddModelPage
import io.github.miyu_agent.litemiyu.ui.settings.AddProviderPage
import io.github.miyu_agent.litemiyu.ui.settings.ModelPage
import io.github.miyu_agent.litemiyu.ui.settings.AppearancePage
import io.github.miyu_agent.litemiyu.ui.settings.DefaultModelPage
import io.github.miyu_agent.litemiyu.ui.settings.GeneralPage
import io.github.miyu_agent.litemiyu.ui.settings.LinuxPage
import io.github.miyu_agent.litemiyu.ui.settings.PromptPage
import io.github.miyu_agent.litemiyu.ui.settings.SkillsPage
import io.github.miyu_agent.litemiyu.ui.settings.ToolsPage
import io.github.miyu_agent.litemiyu.ui.settings.PresetPage
import io.github.miyu_agent.litemiyu.ui.settings.PresetsPage
import io.github.miyu_agent.litemiyu.ui.settings.McpPage
import io.github.miyu_agent.litemiyu.ui.settings.ProviderPage
import io.github.miyu_agent.litemiyu.ui.settings.ProvidersPage
import io.github.miyu_agent.litemiyu.ui.settings.SettingsMenu

/** 对话页以外的页：设置的各页、关于、首次引导。都只读 Engine 的状态、只调 Engine 的方法。 */
@Composable
fun OtherPage(page: Page, engine: Engine, nav: Navigator, platform: Platform) {
    val state by engine.settings.state.collectAsState()
    val hub = engine.settings
    when (page) {
        Page.Chat -> Unit
        Page.Settings -> {
            val core by engine.core.collectAsState()
            SettingsMenu(state, hub, nav, platform, engine, core as? CoreStatus.Ready)
        }
        Page.Providers -> ProvidersPage(state, hub, nav)
        Page.AddProvider -> AddProviderPage(state, hub, nav)
        is Page.Provider -> ProviderPage(page.id, state, hub, nav, offeredModels(engine))
        is Page.Model -> ModelPage(page.provider, page.model, state, hub, nav, offeredModels(engine))
        is Page.AddModel -> AddModelPage(page.provider, state, hub, nav)
        is Page.DefaultModel -> DefaultModelPage(page.vision, state, hub, nav)
        Page.General -> GeneralPage(state, hub, nav)
        Page.Prompt -> PromptPage(state, hub, nav)
        Page.Skills -> SkillsPage(engine, nav)
        Page.Tools -> ToolsPage(engine, nav)
        Page.Presets -> PresetsPage(engine, state, hub, nav)
        is Page.Preset -> PresetPage(page.id, engine, hub, nav)
        Page.Mcp -> McpPage(engine, nav)
        Page.Appearance -> AppearancePage(platform, nav)
        Page.About -> {
            val core by engine.core.collectAsState()
            AboutPage(core, platform.updates, nav)
        }
        Page.Licenses -> LicensesPage(nav)
        is Page.LicenseText -> LicenseTextPage(page.which, nav)
        Page.Onboarding -> OnboardingPage(state, hub, nav, platform)
        Page.Folders -> FolderPage(engine, platform, nav)
        Page.FileAccess -> FileAccessPage(platform, nav)
        Page.Background -> BackgroundPage(platform, nav)
        Page.Linux -> {
            val core by engine.core.collectAsState()
            LinuxPage(platform.linux, core, nav)
        }
    }
}

/** 正在看的会话的模型选项（`供应商/模型`；还没开会话的是 null）：只在这几个值变了时重组（流式时会话的状态一直在变）。 */
@Composable
private fun offeredModels(engine: Engine): List<String>? {
    val flow = remember(engine) { engine.open.map { s -> s.model?.options?.map { it.value } }.distinctUntilChanged() }
    val offered by flow.collectAsState(engine.open.value.model?.options?.map { it.value })
    return offered
}
