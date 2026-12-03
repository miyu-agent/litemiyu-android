package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator

/** 设置 › 外观（docs/02 第七节第 8 条）：配色来源、明暗，上面一小块预览。是应用自己的偏好，核心不支持设置扩展时也能进。 */
@Composable
fun AppearancePage(platform: Platform, nav: Navigator) {
    SettingsPage(stringResource(R.string.look_title), onBack = { nav.pop() }) {
        LookControls(platform.appearance)
        Spacer(Modifier.height(24.dp))
    }
}
