package io.github.miyu_agent.litemiyu.ui.chat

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
import io.github.miyu_agent.litemiyu.acp.CoreNotice
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 核心给人看的提示（`_litemiyu/session/notice`，docs/01 第二十三节，docs/02 第二十五节）：终端弹一个提示框，这里照已有的横幅那一家
 * （[FreezeBanner] 的样子：输入框上面一张圆角的底，字，右下「知道了」），不打扰、不盖住页面。字是核心给的（照核心起来时的语言）。
 * 和别的横幅在同一叠里（`ChatDock` 的提示条那一格），高度的变化由跟随器照「底下被占掉多少」算（出现、点掉时正文不跳）。
 * 同时有几条的一条一张、各自点掉；点掉的这次运行里不再出（[io.github.miyu_agent.litemiyu.engine.dismissNotice]）。
 */
@Composable
fun CoreNoticeBanner(notice: CoreNotice, onDismiss: () -> Unit) {
    val c = LocalLm.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp)
            .testTag("core_notice"),
    ) {
        Text(notice.text, color = c.text, style = SmallStyle, modifier = Modifier.padding(end = 10.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("core_notice_ok")) { Text(stringResource(R.string.freeze_ok)) }
        }
    }
}
