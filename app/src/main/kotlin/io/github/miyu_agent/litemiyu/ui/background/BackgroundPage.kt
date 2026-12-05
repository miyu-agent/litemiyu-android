package io.github.miyu_agent.litemiyu.ui.background

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.platform.Vendor
import io.github.miyu_agent.litemiyu.platform.Vendors
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.Chevron
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.MenuRow
import io.github.miyu_agent.litemiyu.ui.settings.Outcome
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 帮助页「保持后台运行」（从设置、核心退出的提示、「在后台被暂停过」的提示进来）。
 * 先说为什么；然后是这台手机的品牌（`Build.MANUFACTURER`，[Vendors]）那一段：在哪里放行、放行的是什么、代价；别的品牌折叠在
 * 下面；最后是通用的：不受电池优化限制、「应用信息」页、通知，和「不再提示」。各家的路径照实测或者官方的说明写，注明来源；
 * 查不到确切说法的只写一句通用的话，不编路径（[VendorSection]）。
 */
@Composable
fun BackgroundPage(platform: Platform, nav: Navigator) {
    val c = LocalLm.current
    val context = LocalContext.current
    val ignoring by platform.battery.ignoring.collectAsState()
    val notify by platform.notify.state.collectAsState()
    val hintOff by platform.hints.freezeHintOff.collectAsState()
    val mine = remember { platform.hints.vendor() }
    var others by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf(false) }
    val button = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).heightIn(min = 48.dp)
    SettingsPage(stringResource(R.string.bg_title), onBack = { nav.pop() }) {
        Text(stringResource(R.string.bg_why), color = c.text, style = BodyStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        // 循环、定时触发在后台时会怎样（原来写在循环的详情里，项目主人 2026-12-06 定详情只写事实，挪到这里）
        Text(stringResource(R.string.bg_loops), color = c.text, style = BodyStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("bg_loops"))

        val order = Vendors.order(mine)
        if (mine != Vendor.OTHER) {
            SectionLabel(stringResource(R.string.bg_this_phone))
            VendorSection(mine)
        }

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
        if (problem) Outcome(stringResource(R.string.bg_no_page), ok = false)

        // 别的品牌：折起来，点开才列。
        MenuRow(
            stringResource(if (mine == Vendor.OTHER) R.string.bg_brands else R.string.bg_other_brands),
            stringResource(R.string.bg_brands_note),
            "other_brands",
            onClick = { others = !others },
        ) { Chevron() }
        if (others) for (v in order) if (v != mine) VendorSection(v)

        SectionLabel(stringResource(R.string.bg_notify))
        if (notify.granted) Hint(stringResource(R.string.bg_notify_on)) else Hint(stringResource(R.string.bg_notify_off))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            OutlinedButton(
                onClick = { problem = !platform.battery.openNotificationSettings(context, platform.files) },
                modifier = button.testTag("notify_settings"),
            ) { Text(stringResource(R.string.bg_notify_button)) }
        }

        SectionLabel(stringResource(R.string.bg_hint_section))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Switch) { platform.hints.setFreezeHintOff(!hintOff) }
                .testTag("freeze_hint_off")
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(stringResource(R.string.bg_hint_off), color = c.text, style = BodyStyle, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = hintOff, onCheckedChange = null)
        }
    }
}
