package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Older
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 列表最上面那一行的 key（[OlderRow]）。 */
internal const val OLDER_KEY = "older"

/** 往上翻到离最早那一行还有这么多行以内就取更早的一段（一段约 20 轮、两百来行，取的时候人多半还没翻到头）。 */
internal const val OLDER_ROWS = 40

/**
 * 分段载入（docs/02 第三十一节）：往上翻到离最早那一行不远（[OLDER_ROWS] 行以内）、还有更早的、没在取、上一次没出错，取一段（[onOlder]）。
 * 取回来的接在列表的那一头（倒着排的末尾），列表照最底下看得见的那一行留位置，看着的不动；人在甩、惯性在走也一样（不碰列表的位置）。
 * 上一次取不成的不自己再取，点最上面那一行再取。
 */
@Composable
internal fun OlderOnTop(follower: Follower, older: Older?, onOlder: () -> Unit) {
    if (older == null) return
    val near by remember(follower) {
        derivedStateOf {
            val info = follower.state.layoutInfo
            val top = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            top >= info.totalItemsCount - 1 - OLDER_ROWS
        }
    }
    // 量的时候（[MotionTrace]）记一行：什么时候开始取、什么时候接上了（scripts 照它看接上的那一帧前后看着的动没动）
    LaunchedEffect(older.loading) { MotionTrace.frame { "O loading=${older.loading} more=${older.more}" } }
    LaunchedEffect(near, older) {
        if (near && older.more && !older.loading && older.failed == null) onOlder()
    }
}

/**
 * 最上面那一行（miyu-web `.chat-older`：居中一行小的淡字）：在取「正在载入更早的消息…」；取不成写核心的话，点一下再取。
 * 取到了就没有这一行（接上的行在它的位置）。
 */
@Composable
internal fun OlderRow(older: Older, onRetry: () -> Unit) {
    val c = LocalLm.current
    val failed = older.failed
    val text = if (failed != null) stringResource(R.string.older_failed, failed) else stringResource(R.string.older_loading)
    val m = Modifier.fillMaxWidth().testTag("older")
    Text(
        text,
        color = c.faint,
        style = SmallStyle,
        textAlign = TextAlign.Center,
        modifier = (if (failed != null) m.clickable(onClickLabel = stringResource(R.string.retry), onClick = onRetry) else m)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
    )
}
