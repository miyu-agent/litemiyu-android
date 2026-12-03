package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.background.BackgroundPage
import io.github.miyu_agent.litemiyu.ui.files.FileAccessPage
import io.github.miyu_agent.litemiyu.ui.files.FolderPage
import io.github.miyu_agent.litemiyu.ui.about.AboutPage
import io.github.miyu_agent.litemiyu.ui.about.LicenseTextPage
import io.github.miyu_agent.litemiyu.ui.about.LicensesPage
import io.github.miyu_agent.litemiyu.ui.onboarding.OnboardingPage
import io.github.miyu_agent.litemiyu.ui.settings.AddProviderPage
import io.github.miyu_agent.litemiyu.ui.settings.AppearancePage
import io.github.miyu_agent.litemiyu.ui.settings.DefaultModelPage
import io.github.miyu_agent.litemiyu.ui.settings.GeneralPage
import io.github.miyu_agent.litemiyu.ui.settings.PromptPage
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
        Page.Settings -> SettingsMenu(state, hub, nav, platform)
        Page.Providers -> ProvidersPage(state, hub, nav)
        Page.AddProvider -> AddProviderPage(state, hub, nav)
        is Page.Provider -> ProviderPage(page.id, state, hub, nav)
        is Page.DefaultModel -> DefaultModelPage(page.vision, state, hub, nav)
        Page.General -> GeneralPage(state, hub, nav)
        Page.Prompt -> PromptPage(state, hub, nav)
        Page.Appearance -> AppearancePage(platform, nav)
        Page.About -> {
            val core by engine.core.collectAsState()
            AboutPage(core, nav)
        }
        Page.Licenses -> LicensesPage(nav)
        is Page.LicenseText -> LicenseTextPage(page.which, nav)
        Page.Onboarding -> OnboardingPage(state, hub, nav, platform)
        Page.Folders -> FolderPage(engine, platform, nav)
        Page.FileAccess -> FileAccessPage(platform, nav)
        Page.Background -> BackgroundPage(platform, nav)
    }
}
