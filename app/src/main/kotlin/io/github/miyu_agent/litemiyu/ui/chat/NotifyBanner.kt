package io.github.miyu_agent.litemiyu.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 做完第一轮以后（[io.github.miyu_agent.litemiyu.platform.NoticeRules.shouldAsk]）贴着输入框问一句：一行说明加「不用了」「允许」，
 * 「允许」弹系统的权限对话框，「不用了」就不再问。不弹盖住页面的对话框、不在一轮跑着时插进对话里：不挡打字，也不挡看 AI 干活。
 */
@Composable
fun NotifyBanner(notify: NotifyAccess) {
    val c = LocalLm.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify.markAsked() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(c.panel, MaterialTheme.shapes.small)
            .padding(start = 12.dp, end = 2.dp)
            .testTag("notify_banner"),
    ) {
        // 上下各留 10dp：一行时这一条照旧是按钮的高（48dp），字体放大折成两行时字不贴着底色的边
        Text(stringResource(R.string.notify_why), color = c.text, style = SmallStyle, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        TextButton(onClick = notify::markAsked, modifier = Modifier.testTag("notify_later")) {
            Text(stringResource(R.string.notify_no))
        }
        TextButton(onClick = { launcher.launch(NotifyAccess.PERMISSION) }, modifier = Modifier.testTag("notify_allow")) {
            Text(stringResource(R.string.notify_allow))
        }
    }
}
