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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.FreezeNote
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 这一轮在后台被系统暂停过（[io.github.miyu_agent.litemiyu.engine.FreezeWatch]）：回到应用时在这一轮下面、输入框上面说一句停了
 * 多久、要在系统设置里允许后台运行；「怎么设置」去帮助页，「知道了」收起。不弹盖住页面的对话框。
 */
@Composable
fun FreezeBanner(note: FreezeNote, onHelp: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val seconds = (note.lengthMs / 1000).toInt()
    val length = if (seconds < 60) {
        pluralStringResource(R.plurals.freeze_seconds, seconds, seconds)
    } else {
        val minutes = (seconds + 30) / 60
        pluralStringResource(R.plurals.freeze_minutes, minutes, minutes)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp)
            .testTag("freeze_banner"),
    ) {
        Text(stringResource(R.string.freeze_paused, length), color = c.warn, style = LabelStyle)
        Text(stringResource(R.string.freeze_why), color = c.text, style = SmallStyle, modifier = Modifier.padding(top = 2.dp, end = 10.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("freeze_ok")) { Text(stringResource(R.string.freeze_ok)) }
            TextButton(onClick = onHelp, modifier = Modifier.testTag("freeze_help")) { Text(stringResource(R.string.freeze_help)) }
        }
    }
}
