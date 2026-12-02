package io.github.miyu_agent.litemiyu.ui.onboarding

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsGate
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 核心的界面语言那一项的键（约定里一般设置的第一项）。 */
private const val LANGUAGE_KEY = "ui.language"

/**
 * 首次引导的第一步：语言。应用自己的语言跟随系统（这里只显示现在的语言；Android 13 以上有一个按钮去系统的「应用语言」）；
 * 下面是核心的 `ui.language`（核心出错的话、设置项的说明用的语言），选项和说法用核心给的，选了就 `settings/set`。
 */
@Composable
fun LanguageStep(state: SettingsState, hub: SettingsHub) {
    val c = LocalLm.current
    val context = LocalContext.current
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadItems() }
    val locale = LocalConfiguration.current.locales[0]
    StepTitle(stringResource(R.string.onb_language_title), stringResource(R.string.onb_language_sub))
    Hint(stringResource(R.string.app_language_now, locale.getDisplayName(locale)), color = c.text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Hint(stringResource(R.string.app_language_system))
        OutlinedButton(
            onClick = {
                val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    // 有的系统没有这一页：按钮不起作用，上面的说明照样在。
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("app_language"),
        ) { Text(stringResource(R.string.open_app_language)) }
    } else {
        Hint(stringResource(R.string.app_language_old))
    }
    SettingsGate(state) { readOnly ->
        val items = state.items ?: return@SettingsGate Working(stringResource(R.string.loading))
        val item = items.firstOrNull { it.key == LANGUAGE_KEY } ?: return@SettingsGate
        SectionLabel(item.label)
        item.help?.let { Hint(it) }
        for (choice in item.choices) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = !readOnly && state.busy == null) { hub.set(item.key, choice.value) }
                    .testTag("language_${choice.value}")
                    .padding(horizontal = 8.dp),
            ) {
                RadioButton(selected = choice.value == item.value, onClick = null)
                Text(choice.label, color = c.text, style = BodyStyle, modifier = Modifier.padding(start = 8.dp))
            }
        }
        state.rejected[item.key]?.let { Hint(it, color = c.error) }
    }
}
