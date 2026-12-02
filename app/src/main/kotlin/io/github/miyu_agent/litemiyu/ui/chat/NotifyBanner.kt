package io.github.miyu_agent.litemiyu.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一轮开始时（应用在前台、第一次要用到通知）在输入框上面问一句：说明为什么要发通知，「允许」弹系统的权限对话框，
 * 「不用了」就不再问。不弹盖住页面的对话框：不挡打字，也不挡量具。
 */
@Composable
fun NotifyBanner(notify: NotifyAccess) {
    val c = LocalLm.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify.markAsked() }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(c.panel, MaterialTheme.shapes.small)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp)
            .testTag("notify_banner"),
    ) {
        Text(stringResource(R.string.notify_why), color = c.text, style = SmallStyle)
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = notify::markAsked, modifier = Modifier.testTag("notify_later")) {
                Text(stringResource(R.string.notify_no))
            }
            TextButton(onClick = { launcher.launch(NotifyAccess.PERMISSION) }, modifier = Modifier.testTag("notify_allow")) {
                Text(stringResource(R.string.notify_allow))
            }
        }
    }
}
