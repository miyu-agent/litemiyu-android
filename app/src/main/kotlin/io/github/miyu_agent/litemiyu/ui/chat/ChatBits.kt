package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.LmIcons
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
        // 正在编辑这一句（[Editor]）：气泡描一圈强调色（miyu-web 编辑时那一句换成带焦点阴影的框；这里字在输入框里改，正文里只标出来，
        // 描边画在气泡里面，不改大小、不推别的行）
        val editing = LocalTurnActions.current?.editing == item.key
        if (item.text.isNotEmpty()) {
            SelectionContainer(Modifier.bubbleWidth(0.85f)) {
                Text(
                    item.text,
                    color = scheme.onSecondaryContainer,
                    style = BodyStyle,
                    modifier = Modifier
                        .background(scheme.secondaryContainer, BubbleShape)
                        .then(if (editing) Modifier.border(1.5.dp, LocalLm.current.accent, BubbleShape).testTag("editing_${item.key}") else Modifier)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
        // 复制、编辑（miyu-web 气泡右下角下面那一排）：往上收一点，贴着气泡。触摸范围 44dp 见方，排版只占原来 32dp 高的那么多
        // （图标的位置和原来一样），多出来的上下各一半伸进旁边的空白，不把下面推开
        UserActions(item, Modifier.layout { m, c ->
            val p = m.measure(c)
            val up = 4.dp.roundToPx()
            val extra = (p.height - USER_ACTIONS_ROW.roundToPx()).coerceAtLeast(0)
            layout(p.width, (p.height - extra - up).coerceAtLeast(0)) { p.place(0, -up - extra / 2) }
        })
    }
}

/**
 * 核心自己开的一轮打头的那一行（终端「● 后台命令完成 · 睡三秒 · 3s」，字是核心写好的）：暗色的小字，前面一个圆点对着时间线的图标那一列。
 */
@Composable
fun WokeLine(item: ChatItem.Woke, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    // 点一行打开后台面板、定位到说的那个任务（docs/02 第十六节；核心给了任务编号、核心能列后台任务时才能点）
    val jobs = LocalJobs.current
    val label = stringResource(R.string.jobs_open)
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).testTag("woke_${item.key}")) {
        // 旧的核心重放的回报没有字（[ChatItem.Woke.lines] 是空的）：写一句「后台任务的回报」，不能点
        val lines = item.lines.ifEmpty { listOf(stringResource(R.string.woke_report)) }
        val peers = LocalPeers.current
        val toSession = stringResource(R.string.peer_open)
        for ((k, line) in lines.withIndex()) {
            val job = item.jobs.getOrNull(k)
            // 别的会话发来的话、它空了（docs/02 第二十二节）：点了切到那个会话，后面一个小箭头（miyu-web `said.js` 的 arrow-up-right）
            val peer = item.sessions.getOrNull(k)
            // 循环、定时触发到点交进来的（docs/02 第二十三节）：只画一行，放不下的截掉，点开看全文、再点收回（终端 `user_rows.rs`）
            val full = item.fulls.getOrNull(k)
            if (full != null) {
                TimerLine(line, full, k)
                continue
            }
            // 长的一行（「后台命令已停止 · 名字 · 上次退出时已停止」、英文、大字体）折成两行时，圆点对着第一行（终端的记号在第一行）
            Row(
                verticalAlignment = Alignment.Top,
                // 一行字高：Compose 自己把能点的范围补到 48dp（最小触摸目标；实测中心上下 72 像素都点得中，帮手五十五 h55/logs/tp-before.out）
                modifier = when {
                    peers != null && peer != null -> Modifier.clickable(onClickLabel = toSession) { peers.open(peer) }.testTag("woke_peer_$k")
                    jobs != null && job != null -> Modifier.clickable(onClickLabel = label) { jobs.open(job, null) }
                    else -> Modifier
                },
            ) {
                val lineDp = with(LocalDensity.current) { SmallStyle.lineHeight.toDp() }
                Box(Modifier.width(18.dp).height(lineDp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(6.dp).background(c.dim, CircleShape))
                }
                Spacer(Modifier.width(8.dp))
                Text(line, color = c.dim, style = SmallStyle, modifier = Modifier.weight(1f, fill = false))
                if (peer != null) Icon(LmIcons.ArrowUpRight, null, tint = c.dim, modifier = Modifier.padding(start = 4.dp, top = 2.dp).size(14.dp))
            }
        }
    }
}

/** 到点交进来的那一行（[WokeLine]）：收着一行、截掉的加省略号；点开原地换成全文（原话里的换行照留），再点收回。 */
@Composable
private fun TimerLine(line: String, full: String, k: Int) {
    val c = LocalLm.current
    var open by rememberSaveable(full) { mutableStateOf(false) }
    // 点开、收起时这一行不动，收起留下的空白照规矩收（[Pinner]；没有过渡，一下换过去）
    val pin = rememberPinTarget()
    // 一行放得下、全文和这一行一样的（短的原话）点了没有变化：不给点
    var cut by remember(line) { mutableStateOf(false) }
    val label = stringResource(if (open) R.string.woke_collapse else R.string.woke_expand)
    val canOpen = open || cut || full != line
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().then(if (canOpen) Modifier.clickable(onClickLabel = label) {
            pin.pin(null)
            open = !open
        } else Modifier).testTag("woke_timer_$k"),
    ) {
        val lineDp = with(LocalDensity.current) { SmallStyle.lineHeight.toDp() }
        Box(Modifier.width(18.dp).height(lineDp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(6.dp).background(c.dim, CircleShape))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (open) full else line,
            color = c.dim,
            style = SmallStyle,
            maxLines = if (open) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open && it.hasVisualOverflow != cut) cut = it.hasVisualOverflow },
            modifier = Modifier.weight(1f, fill = false),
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

/**
 * 没有可用的模型：一句话和「去设置」。[detail] 是核心说的原因。[onPickDefault] 不是 null 时（有一家能用、有能选的模型，只是没有默认的
 * 对话模型：删了默认模型所在的那一家以后就是这样）说的是「还没有默认的对话模型」，按钮直接进选默认对话模型的那一页，一步选好。
 */
@Composable
fun NoModel(detail: String, onOpenSettings: () -> Unit, modifier: Modifier = Modifier, onPickDefault: (() -> Unit)? = null) {
    val c = LocalLm.current
    // 核心的原话是终端上的说法（「run 'litemiyu config'」），不直接摆出来；想看的点「详情」。
    var showDetail by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val pick = onPickDefault != null
        Text(stringResource(if (pick) R.string.no_default_chat else R.string.no_model), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(if (pick) R.string.no_default_chat_why else R.string.no_model_why),
            color = c.dim,
            style = BodyStyle,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        Button(onClick = onPickDefault ?: onOpenSettings, modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp).testTag("go_settings")) {
            Text(stringResource(if (pick) R.string.pick_default_chat else R.string.go_to_settings))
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

/** 你说的话下面那一排按钮在排版里占多高（触摸范围是 [ACTION_H]，多出来的伸进旁边的空白）。 */
private val USER_ACTIONS_ROW = 32.dp
