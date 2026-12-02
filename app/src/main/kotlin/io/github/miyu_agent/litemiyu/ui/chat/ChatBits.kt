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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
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

/** 用户的话：左边一条强调色的竖线，没有气泡；长按可以选中复制。 */
@Composable
fun UserMessage(item: ChatItem.User, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    SelectionContainer(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .drawBehind {
                val w = 3.dp.toPx()
                drawLine(c.accent, Offset(w / 2, 0f), Offset(w / 2, size.height), w)
            }
            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Text(item.text + if (item.images > 0) "  🖼×${item.images}" else "", color = c.text, style = BodyStyle)
    }
}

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

/** 空会话：中间是名字和一句提示，下面是工作目录（点了改）。 */
@Composable
fun EmptySession(cwd: String, onChangeDir: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    var editing by rememberSaveable { mutableStateOf(false) }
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
            style = MonoStyle,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = stringResource(R.string.change_work_dir)) { editing = true }
                .testTag("work_dir")
                .padding(12.dp),
        )
    }
    if (editing) {
        var path by rememberSaveable { mutableStateOf(cwd) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.change_work_dir)) },
            text = {
                OutlinedTextField(
                    path,
                    { path = it },
                    label = { Text(stringResource(R.string.work_dir_path)) },
                    textStyle = MonoStyle,
                    modifier = Modifier.testTag("work_dir_input"),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editing = false
                    if (path.isNotBlank() && path != cwd) onChangeDir(path.trim())
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } },
        )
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

/** 核心退出了、起不来：一条提示（退出码、标准错误的最后几行）和「重新启动」。 */
@Composable
fun CoreBanner(core: CoreStatus, onRestart: () -> Unit, modifier: Modifier = Modifier) {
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
    }
}
