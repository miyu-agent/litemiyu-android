package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.graphicsLayer
import io.github.miyu_agent.litemiyu.media.shownPictures
import io.github.miyu_agent.litemiyu.ui.media.PictureThumb
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Said
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepIcon
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepName
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一步在一段里的位置、这一段的样子：画竖线、转不转圈、铺不铺开要它。[held]：这一轮停在这一步等人回答、确认（抽屉开着），
 * 这一步不转圈、什么都不写（运行状态行这时是静止的「等待回答」）。
 */
class StepPlace(
    val first: Boolean,
    val last: Boolean,
    val spinning: Boolean,
    val segmentLive: Boolean,
    val bare: Boolean,
    val lead: Boolean,
    val fresh: Boolean,
    val held: Boolean = false,
)

/** 这一轮在等人回答、确认（抽屉开着）：时间线里没有在转的东西（对话页提供）。 */
val LocalAwaiting = compositionLocalOf { false }

/**
 * 时间线的一步（miyu-web `ui/steps.js`）：一行 `图标 名字 · 用时 · 对象 · 结果那一句 · +加 −减`，下面接命令本身几行、在想时的窗口、
 * 读图片的小图、点开的细节。点那一行（和下面的命令、窗口）展开、收起细节，0.32 秒；人点过的照人点的。
 * 竖线每一步自己画上下两截，在图标处断开。
 */
@Composable
fun StepView(segment: String, step: Step, cwd: String, place: StepPlace, open: SnapshotStateMap<String, Boolean>, foldSegment: () -> Unit) {
    val tc = tlColors()
    val key = "$segment/${step.id}"
    val line = remember(step, cwd) { StepLines.of(step, cwd) }
    val thought = step.kind == StepKind.THOUGHT
    // 放到后台的命令、派子代理（做成了的）：点了打开后台面板、定位到它派出的任务，不在这里展开（展开只有一句给模型看的「Started j1 …」，
    // 命令和输出面板里都有；docs/02 第十六节）
    val jobs = LocalJobs.current
    val toJobs = jobs != null && step.background && step.status == StepStatus.DONE
    // 发话那一步核心说了发给了谁（docs/02 第二十二节）：点了切到那个会话（展开只有一句「Message sent to …」，给模型看的）
    val peers = LocalPeers.current
    val peer = step.peer?.takeIf { peers != null && step.status == StepStatus.DONE }
    val canOpen = toJobs || peer != null || if (thought) step.text.isNotBlank() else hasDetail(step)
    val opened = !toJobs && peer == null && (place.bare || (open[key] ?: place.lead))
    val pin = rememberPinTarget()
    val toggle: () -> Unit = {
        if (peer != null) {
            peers?.open(peer)
        } else if (toJobs) {
            jobs.open(null, step.id)
        } else if (place.bare) {
            foldSegment()
        } else if (canOpen) {
            pin.pin()
            open[key] = !opened
        }
    }
    val rolling = thought && place.segmentLive && !opened && step.text.isNotBlank()
    val command = if (place.bare) null else StepLines.commandLines(step)
    // 读图片的那一步、工具结果里带图的：收着时下面一排小图，点开全屏（照 miyu-web 的读图片：`Read · 路径 · image W×H` 下面一张小图）
    val pics = remember(step) { step.shownPictures() }
    val thumb = !opened && pics.isNotEmpty()
    val below = command != null || rolling || opened || thumb
    val rowH = remember { mutableIntStateOf(0) }
    val still = reducedMotion()
    val thinkingNow = thought && step.endedAt == null
    // 只淡入（[fadeOnce]，只动图层的透明度）：位置归列表的跟随器管（docs/02 第十一节第 1 条），这一行自己不滑；大小一直是里面的真实大小
    Column(
        Modifier
            .fadeOnce(place.fresh, tracing = thinkingNow)
            .fillMaxWidth()
            .testTag("step_${step.id}")
            .traceThink(ThinkTrace.step, thinkingNow)
            .drawBehind {
                val x = Tl.Col.toPx() / 2
                val w = 1.dp.toPx()
                val h = if (place.bare) 21.dp.toPx() else rowH.intValue.toFloat()
                val iconTop = (h - Tl.Icon.toPx()) / 2
                val gap = 2.dp.toPx()
                if (!place.first && !place.bare) drawLine(tc.rail, Offset(x, 0f), Offset(x, iconTop - gap), w)
                if (!place.last || below) drawLine(tc.rail, Offset(x, iconTop + Tl.Icon.toPx() + gap), Offset(x, size.height), w)
            },
    ) {
        if (place.bare) {
            // 只有这一步的思考、人点开了那一段：不画那一行，只留图标，和全文的第一行对齐（miyu-web `.is-bare`）
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.size(Tl.Col, 21.dp), contentAlignment = Alignment.Center) {
                    Icon(TlIcons.of(line.icon), null, tint = tc.soft, modifier = Modifier.size(Tl.Icon))
                }
                ThoughtBody(step.text, tc.think, Modifier.padding(start = Tl.Indent, end = 8.dp, bottom = 6.dp).clickable(onClick = toggle))
            }
            return@Column
        }
        StepRow(step, line, place, opened, canOpen, rolling, toggle, Modifier.onSizeChanged { rowH.intValue = it.height })
        if (command != null) {
            // 最多 8 行高（一行很长、折了几行的也算在里面），放不下的截掉；被截了行的写「⋮」（miyu-web `.tl-command`）
            val maxH = with(LocalDensity.current) { (Tl.Command.lineHeight * StepLines.COMMAND_ROWS).toDp() }
            Column(Modifier.padding(start = Tl.Indent, bottom = 4.dp).clickable(enabled = canOpen, onClick = toggle)) {
                Column(Modifier.heightIn(max = maxH).clipToBounds()) {
                    for (l in command.lines) Text(l, color = tc.soft, style = Tl.Command)
                }
                if (command.more) Text("⋮", color = tc.faint, style = Tl.Command)
            }
        }
        if (rolling) {
            ThinkWindow(step.text, tc.think, Modifier.padding(start = Tl.Indent, end = 8.dp, top = 2.dp, bottom = 2.dp).clickable(onClick = toggle))
        }
        if (thumb) {
            Row(Modifier.padding(start = Tl.Indent, top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in pics) PictureThumb(p, maxWidth = 120.dp, maxHeight = 80.dp, description = step.path?.substringAfterLast('/'))
            }
        }
        AnimatedVisibility(
            opened,
            enter = expandVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), expandFrom = Alignment.Top) +
                fadeIn(tween(if (still) 0 else Tl.STEP_MS)),
            exit = shrinkVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), shrinkTowards = Alignment.Top) +
                fadeOut(tween(if (still) 0 else Tl.STEP_MS)),
        ) {
            if (thought) {
                ThoughtBody(step.text, tc.think, Modifier.padding(start = Tl.Indent, end = 8.dp, bottom = 6.dp).clickable(onClick = toggle))
            } else {
                StepBody(step, cwd, Modifier.padding(start = Tl.Indent, top = 2.dp, bottom = 8.dp))
            }
        }
    }
}

/** 一步那一行。 */
@Composable
private fun StepRow(step: Step, line: io.github.miyu_agent.litemiyu.engine.StepLine, place: StepPlace, opened: Boolean, canOpen: Boolean,
                    rolling: Boolean, toggle: () -> Unit, modifier: Modifier) {
    val tc = tlColors()
    val c = LocalLm.current
    val bad = line.failed
    val soft = if (bad) c.error else tc.soft
    val thinking = step.kind == StepKind.THOUGHT && step.endedAt == null
    val desc = stringResource(R.string.step_show_detail)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .traceThink(ThinkTrace.row, thinking)
            .fillMaxWidth()
            .heightIn(min = Tl.Row)
            .clickable(enabled = canOpen, onClickLabel = desc, onClick = toggle)
            .padding(vertical = 4.dp),
    ) {
        Box(Modifier.width(Tl.Col), contentAlignment = Alignment.Center) {
            // 在准备的一步：图标那一格转圈（miyu-web `is-preparing` 的 loader-circle）；同一时刻只转一处，别处在转的时候静着
            if (line.preparing && place.spinning) TlSpinner(soft, Tl.Icon)
            else Icon(if (line.preparing) TlIcons.Loader else TlIcons.of(line.icon), null, tint = soft, modifier = Modifier.size(Tl.Icon).breathe(thinking && place.spinning))
        }
        Spacer(Modifier.width(Tl.Gap))
        // 字那几段放在一格里、占满中间：放不下时只在它们之间分（对象、预览照比例截），转圈留在最右边
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            val tool = line.name?.let { stringResource(stepNameRes(it)) }
            val name = if (line.preparing && tool != null) stringResource(R.string.step_prepare, tool) else tool ?: line.label.orEmpty()
            val nameModifier = if (line.titled) Modifier.weight(1f, fill = false) else Modifier
            if (thinking) {
                ShimmerText(name, remember(tc, c) { Shimmer.timeline(tc.text, c.accent) }, Tl.Base, nameModifier, trace = true)
            } else {
                Text(name, color = if (bad) c.error else tc.text, style = Tl.Base, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = nameModifier)
            }
            if (line.preparing) PrepareTime(step, tc.text) else StepTime(step, soft)
            // 发话那一步的会话名照会话列表（同抽屉、同终端 `listed_title`、miyu-web `titleOf`）；列表里没有的照核心给的
            val listed = step.peer?.session?.let { LocalPeers.current?.titleOf(it) }
            val subject = when (val s = line.subject) {
                null -> null
                Subject.WorkDir -> stringResource(R.string.work_dir) to false
                is Subject.Text -> if (listed != null) listed to false else s.text to s.mono
            }
            if (subject != null) {
                Sep(soft)
                // 读、写、编辑的那个文件还在：点路径出「用其他应用打开」「分享」，路径下面一条细虚线表示能点（同正文里的文件路径）
                val file = rememberOpenableFile(step)
                Text(
                    subject.first,
                    color = soft,
                    style = if (subject.second) Tl.Mono else Tl.Soft,
                    maxLines = 1,
                    overflow = if (subject.second && line.icon != StepIcon.COMMAND) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).then(if (file != null) Modifier.fileLink(file, soft) else Modifier),
                )
            }
            when (val s = line.said) {
                null -> {}
                Said.NotRun -> { Sep(soft); Text(stringResource(R.string.step_not_run), color = soft, style = Tl.Soft, maxLines = 1) }
                is Said.Text -> { Sep(soft); Text(s.text, color = soft, style = Tl.Soft, maxLines = 1) }
            }
            if (line.added + line.removed > 0) {
                Sep(soft)
                Text("+${line.added}", color = c.added, style = Tl.Base, maxLines = 1)
                Text(" −${line.removed}", color = c.removed, style = Tl.Base, maxLines = 1)
            }
            if (step.kind == StepKind.THOUGHT && !opened && !rolling) {
                val peek = remember(step.text) { StepLines.peek(step.text) }
                if (peek.isNotEmpty()) {
                    Sep(tc.soft)
                    PeekTail(peek, tc.think, Modifier.weight(1f, fill = false))
                }
            }
            // 箭头只在点开以后露出来（miyu-web `.tl-step.is-open .tl-chevron`；收着时悬停才露，手机没有悬停就不画）；位置一直留着，字不跟着挪
            if (canOpen) Chevron(opened, tc.soft, Modifier.padding(start = 6.dp), shown = opened)
        }
        if (!place.held && !line.preparing) Status(step, place.spinning, soft)
    }
}

/** 用时：思考、命令有；在走的自己走表。 */
@Composable
private fun StepTime(step: Step, color: Color) {
    if (!step.timed) return
    val end = step.endedAt
    when (step.kind) {
        StepKind.THOUGHT -> {
            Sep(color)
            if (end == null) Ticking(step.startedAt, TlTime::secs, Tl.Time, color) else Text(TlTime.thought(end - step.startedAt), color = color, style = Tl.Time)
        }
        StepKind.COMMAND -> if (step.status != StepStatus.REFUSED) {
            Sep(color)
            if (end == null) Ticking(step.startedAt, TlTime::job, Tl.Time, color) else Text(TlTime.tool(end - step.startedAt), color = color, style = Tl.Time)
        }
        else -> {}
    }
}

/** 在跑的转一个圈（同一时刻只转一处）；排着的一个暗的「·」；做完的、停着等人的（[StepPlace.held]）什么都不写。 */
@Composable
private fun Status(step: Step, spinning: Boolean, color: Color) {
    if (step.kind == StepKind.THOUGHT) return
    val running = step.status == StepStatus.RUNNING || step.status == StepStatus.PENDING
    if (!running) return
    Box(Modifier.padding(start = 4.dp), contentAlignment = Alignment.Center) {
        if (spinning) TlSpinner(color) else Text("·", color = color, style = Tl.Time)
    }
}

/** 几段之间的「·」（miyu-web `--tl-sep`，和对象一个颜色）。 */
@Composable
fun Sep(color: Color) {
    Text("·", color = color, style = Tl.Soft, modifier = Modifier.padding(horizontal = 5.dp))
}

/**
 * 小箭头：收着朝右，开着朝下（转 90°，160 毫秒）。[shown] 为假时透明（占着位置，出来、消失只换透明度，那一行的字不挪）。
 */
@Composable
fun Chevron(open: Boolean, color: Color, modifier: Modifier = Modifier, shown: Boolean = true) {
    val still = reducedMotion()
    val angle = animateFloatAsState(if (open) 90f else 0f, tween(if (still) 0 else 160), label = "chevron")
    val fade = animateFloatAsState(if (shown) 1f else 0f, tween(if (still) 0 else 160), label = "chevron-alpha")
    Icon(TlIcons.Chevron, null, tint = color, modifier = modifier.size(11.dp).graphicsLayer { alpha = fade.value; rotationZ = angle.value })
}

private fun hasDetail(step: Step): Boolean =
    step.text.isNotEmpty() || step.diffs.isNotEmpty() || step.refusal != null ||
        StepLines.commandLines(step)?.more == true || step.shownPictures().isNotEmpty()

internal fun stepNameRes(n: StepName): Int = when (n) {
    StepName.THINKING -> R.string.step_thinking
    StepName.THOUGHT -> R.string.step_thought
    StepName.RUN -> R.string.step_run
    StepName.READ -> R.string.step_read
    StepName.WRITE -> R.string.step_write
    StepName.EDIT -> R.string.step_edit
    StepName.HISTORY -> R.string.step_history
    StepName.SUBAGENT -> R.string.step_subagent
    StepName.JOBS -> R.string.step_jobs
    StepName.MESSAGE -> R.string.step_message
    StepName.LOAD_TOOLS -> R.string.step_load_tools
    StepName.SESSIONS -> R.string.step_sessions
    StepName.USAGE -> R.string.step_usage
    StepName.ASK -> R.string.step_ask
    StepName.PACKAGES -> R.string.step_packages
    StepName.PACKAGE -> R.string.step_package
    StepName.SEND_MESSAGE -> R.string.step_send_message
    StepName.SCHEDULE -> R.string.step_schedule
}
