package io.github.miyu_agent.litemiyu.ui.background

import android.os.Build
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 帮助页「保持后台运行」（从设置、核心退出的提示进来）：为什么会被结束；请求不受电池优化限制；国产系统另有的开关
 * （各家名字不一样，不按品牌写跳转，只给系统标准的「应用信息」页）；通知的开关。
 */
@Composable
fun BackgroundPage(platform: Platform, nav: Navigator) {
    val c = LocalLm.current
    val context = LocalContext.current
    val ignoring by platform.battery.ignoring.collectAsState()
    val notify by platform.notify.state.collectAsState()
    var problem by remember { mutableStateOf(false) }
    val button = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).heightIn(min = 48.dp)
    SettingsPage(stringResource(R.string.bg_title), onBack = { nav.pop() }) {
        Text(stringResource(R.string.bg_why), color = c.text, style = BodyStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

        SectionLabel(stringResource(R.string.bg_battery))
        if (ignoring) {
            Outcome(stringResource(R.string.bg_battery_ok), ok = true)
        } else {
            Hint(stringResource(R.string.bg_battery_note))
            OutlinedButton(
                onClick = { problem = !platform.battery.requestIgnore(context, platform.files) },
                modifier = button.testTag("ignore_battery"),
            ) { Text(stringResource(R.string.bg_battery_button)) }
        }

        SectionLabel(stringResource(R.string.bg_vendor))
        Hint(stringResource(R.string.bg_vendor_note))
        OutlinedButton(
            onClick = { problem = !platform.files.openAppDetails(context) },
            modifier = button.testTag("app_info"),
        ) { Text(stringResource(R.string.open_app_details)) }

        SectionLabel(stringResource(R.string.bg_notify))
        if (notify.granted) {
            Hint(stringResource(R.string.bg_notify_on))
        } else {
            Hint(stringResource(R.string.bg_notify_off))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            OutlinedButton(
                onClick = { problem = !platform.battery.openNotificationSettings(context, platform.files) },
                modifier = button.testTag("notify_settings"),
            ) { Text(stringResource(R.string.bg_notify_button)) }
        }
        if (problem) Outcome(stringResource(R.string.bg_no_page), ok = false)
    }
}
