package io.github.miyu_agent.litemiyu.ui.about

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.BuildConfig
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.settings.Chevron
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.MenuRow
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 源码的地址（AGPL 要求用户拿得到源码）。只写在这一处，以后换地址改这里。 */
const val SOURCE_URL = "https://github.com/miyu-agent/litemiyu-android"

/**
 * 「关于」：应用的版本、核心的版本（握手时核心报的）、开源许可、源码的地址（点了用系统浏览器打开）。
 * 不调设置扩展，核心不支持设置扩展、还没起来时也能看。
 */
@Composable
fun AboutPage(core: CoreStatus, nav: Navigator) {
    val c = LocalLm.current
    val uri = LocalUriHandler.current
    SettingsPage(stringResource(R.string.menu_about), onBack = { nav.pop() }) {
        SectionLabel("LiteMiyu")
        Hint(stringResource(R.string.about_text))
        val coreVersion = (core as? CoreStatus.Ready)?.version ?: stringResource(R.string.core_version_unknown)
        MenuRow(stringResource(R.string.app_version), null, "app_version", onClick = null,
            below = { Text(BuildConfig.VERSION_NAME, color = c.dim, style = MonoStyle) })
        MenuRow(stringResource(R.string.core_version), null, "core_version", onClick = null,
            below = { Text(coreVersion, color = c.dim, style = MonoStyle) })
        MenuRow(
            stringResource(R.string.source_code),
            null,
            "source",
            onClick = { uri.openUri(SOURCE_URL) },
            below = { Text(SOURCE_URL, color = c.link, style = MonoStyle) },
        )
        Hint(stringResource(R.string.source_code_note))
        MenuRow(
            stringResource(R.string.licenses),
            stringResource(R.string.licenses_note),
            "licenses",
            onClick = { nav.push(Page.Licenses) },
            trailing = { Chevron() },
        )
        Spacer(Modifier.height(16.dp))
    }
}
