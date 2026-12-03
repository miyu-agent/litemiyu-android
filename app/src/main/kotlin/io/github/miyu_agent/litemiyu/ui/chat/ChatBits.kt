package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.remember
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
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.media.FileChip
import io.github.miyu_agent.litemiyu.ui.media.PictureGrid
import io.github.miyu_agent.litemiyu.ui.media.PicturePlaceholder
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 用户的话：右对齐的圆角气泡，最宽占 85%（docs/02 第七节第 1 条）；长按可以选中复制。带的图在气泡上面（一张大一点、多张排成格子，
 * 点了全屏看），带的文件是一个个小条（点了用别的应用打开、分享）。载入的历史里核心重放的图照文件画；文件已经不在了的画「图片已经不在了」
 * 的占位；旧的核心不重放图的，画「N 张图片（历史记录里不保留）」。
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
        val pics = remember(item.pictures, item.inline) {
            item.pictures.map { Pic.Path(it) } + item.inline.map { Pic.Inline(it.data, it.mimeType) }
        }
        if (pics.isNotEmpty()) PictureGrid(pics, Modifier.bubbleWidth(0.85f))
        if (item.missing > 0) PicturePlaceholder(item.missing, Modifier.bubbleWidth(0.85f), gone = true)
        if (item.unknown > 0) PicturePlaceholder(item.unknown, Modifier.bubbleWidth(0.85f))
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
        // 复制、编辑（miyu-web 气泡右下角下面那一排）：往上收一点，贴着气泡
        UserActions(item, Modifier.layout { m, c ->
            val p = m.measure(c)
            val up = 4.dp.roundToPx()
            layout(p.width, (p.height - up).coerceAtLeast(0)) { p.place(0, -up) }
        })
    }
}

/**
 * 核心自己开的一轮打头的那一行（终端「● 后台命令完成 · 睡三秒 · 3s」，字是核心写好的）：暗色的小字，前面一个圆点对着时间线的图标那一列。
 */
@Composable
fun WokeLine(item: ChatItem.Woke, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).testTag("woke_${item.key}")) {
        for (line in item.lines) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(6.dp).background(c.dim, CircleShape))
                }
                Spacer(Modifier.width(8.dp))
                Text(line, color = c.dim, style = SmallStyle)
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
    if (item.cleared) {
        ClearedNote(modifier)
        return
    }
    Text(item.text, color = LocalLm.current.warn, style = SmallStyle, modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/**
 * 「上下文已清空」那一行（miyu-web `.note` 和 `compactedNote`：和时间线收起那一行一个样子，前面一个绿点；字照终端 `cleared`）：
 * 左边和时间线的图标那一列对齐，点不开。
 */
@Composable
private fun ClearedNote(modifier: Modifier) {
    val tc = tlColors()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = Tl.Row).padding(horizontal = 16.dp, vertical = 2.dp).testTag("context_cleared"),
    ) {
        Text("●", color = LocalLm.current.good, style = Tl.Base, modifier = Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.context_cleared), color = tc.soft, style = Tl.Base)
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
