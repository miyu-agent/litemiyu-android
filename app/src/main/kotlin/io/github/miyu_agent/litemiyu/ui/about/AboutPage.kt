package io.github.miyu_agent.litemiyu.ui.about

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.AnnotatedString
import io.github.miyu_agent.litemiyu.platform.ManualCheck
import io.github.miyu_agent.litemiyu.platform.UpdateCheck
import io.github.miyu_agent.litemiyu.ui.chat.UpdateBanner
import io.github.miyu_agent.litemiyu.ui.settings.SwitchRow
import kotlinx.coroutines.launch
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
 * 「关于」：应用的版本、核心的版本（握手时核心报的）、检查更新（docs/02 第三十六节）、开源许可、源码的地址（点了用系统浏览器打开）。
 * 不调设置扩展，核心不支持设置扩展、还没起来时也能看。
 */
@Composable
fun AboutPage(core: CoreStatus, updates: UpdateCheck, nav: Navigator) {
    val c = LocalLm.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val manual by updates.manual.collectAsState()
    val offer by updates.offer.collectAsState()
    val auto by updates.auto.collectAsState()
    // 手动查的结果不留到下次进来
    DisposableEffect(updates) { onDispose { updates.resetManual() } }
    SettingsPage(stringResource(R.string.menu_about), onBack = { nav.pop() }) {
        SectionLabel("LiteMiyu")
        Hint(stringResource(R.string.about_text))
        val coreVersion = (core as? CoreStatus.Ready)?.version ?: stringResource(R.string.core_version_unknown)
        MenuRow(stringResource(R.string.app_version), null, "app_version", onClick = null,
            below = { Text(BuildConfig.VERSION_NAME, color = c.dim, style = MonoStyle) })
        MenuRow(stringResource(R.string.core_version), null, "core_version", onClick = null,
            below = { Text(coreVersion, color = c.dim, style = MonoStyle) })
        // 检查更新：下面一行写现在的结果；查到新版时下面出同对话页上的那一条提示（跳过了的也出，写「已跳过」、能取消跳过）
        val checking = manual == ManualCheck.CHECKING
        val result = when (manual) {
            ManualCheck.IDLE, ManualCheck.FOUND -> stringResource(R.string.update_check_note)
            ManualCheck.CHECKING -> stringResource(R.string.update_checking)
            ManualCheck.LATEST -> stringResource(R.string.update_latest)
            ManualCheck.FAILED -> stringResource(R.string.update_failed)
        }
        MenuRow(stringResource(R.string.update_check), result, "update_check",
            onClick = if (checking) null else ({ scope.launch { updates.checkNow() } }))
        val shown = offer
        if (shown != null && !checking) UpdateBanner(shown, onSkip = updates::skip, onUnskip = updates::unskip, onClose = updates::close)
        SwitchRow(
            tag = "update_auto",
            title = stringResource(R.string.update_auto),
            titleColor = c.text,
            below = AnnotatedString(stringResource(R.string.update_auto_note)),
            busy = false,
            onClick = { updates.setAuto(!auto) },
        ) { Switch(checked = auto, onCheckedChange = null) }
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
