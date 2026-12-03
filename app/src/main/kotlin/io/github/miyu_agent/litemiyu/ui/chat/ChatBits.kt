package io.github.miyu_agent.litemiyu.ui.chat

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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.media.FileChip
import io.github.miyu_agent.litemiyu.ui.media.PictureGrid
import io.github.miyu_agent.litemiyu.ui.media.PicturePlaceholder
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 用户的话：右对齐的圆角气泡，最宽占 85%（docs/02 第七节第 1 条）；长按可以选中复制。带的图在气泡上面（一张大一点、多张排成格子，
 * 点了全屏看），带的文件是一个个小条（点了用别的应用打开、分享）。载入的历史里核心不重放图的，只画「N 张图片」的占位。
 */
@Composable
fun UserMessage(item: ChatItem.User, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when {
            item.pictures.isNotEmpty() -> PictureGrid(item.pictures, Modifier.bubbleWidth(0.85f))
            item.images > 0 -> PicturePlaceholder(item.images, Modifier.bubbleWidth(0.85f))
        }
        for (f in item.files) FileChip(f.name, f.size, path = f.path, modifier = Modifier.bubbleWidth(0.85f), container = scheme.secondaryContainer)
        if (item.text.isNotEmpty()) {
            SelectionContainer(Modifier.bubbleWidth(0.85f)) {
                Text(
                    item.text,
                    color = scheme.onSecondaryContainer,
                    style = BodyStyle,
                    modifier = Modifier
                        .background(scheme.secondaryContainer, BubbleShape)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** 量出来的宽不超过可用宽度的 [fraction]，靠右放。 */
private fun Modifier.bubbleWidth(fraction: Float) = layout { measurable, constraints ->
    val max = (constraints.maxWidth * fraction).toInt()
    val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = max))
    layout(constraints.maxWidth, p.height) { p.place(constraints.maxWidth - p.width, 0) }
}

private val BubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)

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
    // 核心的原话是终端上的说法（「run 'litemiyu config'」），不直接摆出来；想看的点「详情」。
    var showDetail by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.no_model), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.no_model_why),
            color = c.dim,
            style = BodyStyle,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp).testTag("go_settings")) {
            Text(stringResource(R.string.go_to_settings))
        }
        if (detail.isNotBlank()) {
            TextButton(onClick = { showDetail = !showDetail }, modifier = Modifier.padding(top = 8.dp).testTag("no_model_detail")) {
                Text(stringResource(if (showDetail) R.string.hide_details else R.string.details))
            }
            if (showDetail) {
                Text(detail, color = c.faint, style = SmallStyle, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
            }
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
