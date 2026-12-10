package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.LOAD_WAIT_MS
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 会话载入不成（照终端 `lm2-ui/src/app/unread.rs` 的说法）：一时读不了的写「会话暂时无法读取，5 秒后自动重试」，试够了写「请稍后重试」，
 * 核心说没有这个会话的写「无法打开会话：原因」；下面一行暗色写核心的原话，再一个「重试」。
 */
@Composable
fun LoadFailedNote(status: SessionStatus.LoadFailed, onRetry: () -> Unit, modifier: Modifier = Modifier, onPickDefault: (() -> Unit)? = null) {
    val c = LocalLm.current
    val title = when {
        status.missing -> stringResource(R.string.open_failed, status.detail)
        status.retryAt != null -> stringResource(R.string.load_retrying, (LOAD_WAIT_MS / 1000).toInt())
        else -> stringResource(R.string.load_gave_up)
    }
    Column(
        modifier.fillMaxSize().padding(24.dp).testTag("load_failed"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = c.text, style = BodyStyle, textAlign = TextAlign.Center)
        if (!status.missing) {
            Text(status.detail, color = c.faint, style = SmallStyle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
        // 没有默认的对话模型、会话自己用的模型又被删了，核心读不出这个会话（帮手一百四十实测）：有能用的就给一步去选默认的对话模型
        // （主要的，实心），选好回来就读得出；「重试」照旧在它左边
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("load_retry")) {
                Text(stringResource(R.string.retry))
            }
            if (onPickDefault != null) {
                Button(onClick = onPickDefault, modifier = Modifier.heightIn(min = 48.dp).testTag("pick_default")) {
                    Text(stringResource(R.string.pick_default_chat))
                }
            }
        }
    }
}
