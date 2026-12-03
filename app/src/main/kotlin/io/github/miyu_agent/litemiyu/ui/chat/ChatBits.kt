package io.github.miyu_agent.litemiyu.ui.chat

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono
import java.util.Date

/** 用户的话：右对齐的圆角气泡，最宽占 85%（docs/02 第七节第 1 条）；长按可以选中复制。 */
@Composable
fun UserMessage(item: ChatItem.User, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    SelectionContainer(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
            .bubbleWidth(0.85f),
    ) {
        Text(
            item.text + if (item.images > 0) "  🖼×${item.images}" else "",
            color = scheme.onSecondaryContainer,
            style = BodyStyle,
            modifier = Modifier
                .background(scheme.secondaryContainer, BubbleShape)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

/** 量出来的宽不超过可用宽度的 [fraction]，靠右放。 */
private fun Modifier.bubbleWidth(fraction: Float) = layout { measurable, constraints ->
    val max = (constraints.maxWidth * fraction).toInt()
    val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = max))
    layout(constraints.maxWidth, p.height) { p.place(constraints.maxWidth - p.width, 0) }
}

private val BubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)

/** 一轮的脚注：小字、暗色；时间、模型、用时；没有正常结束的写原因。 */
@Composable
fun FooterView(item: ChatItem.Footer, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val context = LocalContext.current
    val time = DateFormat.getTimeFormat(context).format(Date(item.endedAt))
    val parts = listOfNotNull(time, item.model, item.elapsedMs?.let(Format::elapsed))
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        when (val o = item.outcome) {
            TurnOutcome.Done -> Unit
            TurnOutcome.Cancelled -> Outcome(stringResource(R.string.interrupted), c.warn)
            TurnOutcome.StepLimit -> Outcome(stringResource(R.string.step_limit), c.warn)
            TurnOutcome.CoreExited -> Outcome(stringResource(R.string.core_exited_turn), c.error)
            is TurnOutcome.Failed -> Outcome(stringResource(R.string.failed, o.message), c.error)
        }
        Text(parts.joinToString(" · "), color = c.faint, fontFamily = Mono, fontSize = 12.sp)
    }
}

@Composable
private fun Outcome(text: String, color: androidx.compose.ui.graphics.Color) {
    SelectionContainer {
        Text(text, color = color, style = SmallStyle, modifier = Modifier.padding(bottom = 4.dp))
    }
}

/** 核心发来的提示。 */
@Composable
fun NoticeView(item: ChatItem.Notice, modifier: Modifier = Modifier) {
    Text(item.text, color = LocalLm.current.warn, style = SmallStyle, modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/**
 * 空会话：中间是名字和一句提示，下面是工作目录（点了去选文件夹）。[noFileAccess] 为真时（没有文件权限，只能在应用自己的
 * 文件夹里工作）下面再说明一句，给一个去授权的入口。
 */
@Composable
fun EmptySession(
    cwd: String,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalLm.current
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("LiteMiyu", color = c.accent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.empty_hint), color = c.dim, style = BodyStyle, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        Text(stringResource(R.string.work_dir), color = c.faint, style = SmallStyle)
        Text(
            cwd,
            color = c.dim,
            style = SmallStyle,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = stringResource(R.string.change_work_dir), onClick = onPickDir)
                .testTag("work_dir")
                .padding(12.dp),
        )
        if (noFileAccess) {
            Text(stringResource(R.string.private_only), color = c.warn, style = SmallStyle, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).testTag("private_only"))
            TextButton(onClick = onGrantFiles, modifier = Modifier.testTag("grant_files_entry")) {
                Text(stringResource(R.string.files_grant_all))
            }
        }
    }
}

/** 没有可用的模型：一句话和「去设置」。[detail] 是核心说的原因。 */
@Composable
fun NoModel(detail: String, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.no_model), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (detail.isNotBlank()) {
            Text(detail, color = c.dim, style = SmallStyle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.padding(top = 20.dp).testTag("go_settings")) {
            Text(stringResource(R.string.go_to_settings))
        }
    }
}

/** 一行居中的暗字（正在启动、正在打开会话）；[working] 为真时上面加一个转圈（正在载入会话）。 */
@Composable
fun CenterNote(text: String, modifier: Modifier = Modifier, working: Boolean = false) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (working) {
            CircularProgressIndicator(strokeWidth = 2.dp, color = LocalLm.current.accent, modifier = Modifier.size(28.dp).testTag("loading"))
        }
        Text(text, color = LocalLm.current.dim, style = BodyStyle, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
    }
}

/** 核心退出了、起不来：一条提示（退出码、标准错误的最后几行）和「重新启动」；退出的另说一句多半是后台限制，给帮助页的入口。 */
@Composable
fun CoreBanner(core: CoreStatus, onRestart: () -> Unit, onHelp: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val (title, tail) = when (core) {
        is CoreStatus.Exited -> (core.code?.let { stringResource(R.string.core_exited_code, it) }
            ?: stringResource(R.string.core_exited)) to core.stderrTail
        is CoreStatus.Failed -> stringResource(R.string.core_failed, core.reason) to emptyList()
        else -> return
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(c.removedBg)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.error, style = BodyStyle, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onRestart, modifier = Modifier.testTag("restart")) { Text(stringResource(R.string.restart)) }
        }
        if (tail.isNotEmpty()) {
            SelectionContainer {
                Text(tail.takeLast(4).joinToString("\n"), color = c.dim, style = MonoStyle, maxLines = 4)
            }
        }
        // 退出（不是起不来）：多半是系统在后台把它结束了。
        if (core is CoreStatus.Exited) {
            Text(stringResource(R.string.core_exited_why), color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onHelp, modifier = Modifier.testTag("background_help")) { Text(stringResource(R.string.bg_title)) }
        }
    }
}
