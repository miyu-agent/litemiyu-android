package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.graphicsLayer
import io.github.miyu_agent.litemiyu.media.shownPictures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.InnerLook
import io.github.miyu_agent.litemiyu.engine.Said
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepIcon
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepName
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.LineSlot
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一步在一段里的位置、这一段的样子：画竖线、转不转圈、铺不铺开要它。[held]：这一轮停在这一步等人回答、确认（抽屉开着），
 * 这一步不转圈、什么都不写（运行状态行这时是静止的「等待回答」）。
 */
class StepPlace(
    val first: Boolean,
    val last: Boolean,
    val spinning: Boolean,
    val bare: Boolean,
    val lead: Boolean,
    val fresh: Boolean,
    val held: Boolean = false,
)

/** 这一轮在等人回答、确认（抽屉开着）：时间线里没有在转的东西（对话页提供）。 */
val LocalAwaiting = compositionLocalOf { false }

/**
 * 时间线的一步（miyu-web `ui/steps.js`）：一行 `图标 名字 · 用时 · 对象 · 结果那一句 · +加 −减`，下面不带预览（docs/02 第八节第 1 条，
 * 项目主人 2026-12-05：没有在想时的窗口、命令的头几行、读图片的小图，做完的思考不带窥视）。点那一行展开、收起细节（思考的全文、
 * 命令和输出、差异、图片），0.32 秒；人点过的照人点的。竖线每一步自己画上下两截，在图标处断开。
 */
@Composable
fun StepView(segment: String, step: Step, cwd: String, place: StepPlace, open: SnapshotStateMap<String, Boolean>, foldSegment: () -> Unit) {
    val tc = tlColors()
    val key = "$segment/${step.id}"
    val line = remember(step, cwd) { StepLines.of(step, cwd) }
    // 只调工具的命令：画成那几次调用（终端 `inner.rs` 的 `Look::Calls`）
    val look = remember(step) { InnerLook.of(step) }
    if (look == InnerLook.CALLS && step.inner.isNotEmpty() && !place.bare) {
        InnerCallsView(segment, step, cwd, place, open)
        return
    }
    val thought = step.kind == StepKind.THOUGHT
    // 放到后台的命令、派子代理（做成了的）：点了打开后台面板、定位到它派出的任务，不在这里展开（展开只有一句给模型看的「Started j1 …」，
    // 命令和输出面板里都有；docs/02 第十六节）
    val jobs = LocalJobs.current
    val toJobs = jobs != null && step.background && step.status == StepStatus.DONE
    // 发话那一步核心说了发给了谁（docs/02 第二十二节）：点了切到那个会话（展开只有一句「Message sent to …」，给模型看的）
    val peers = LocalPeers.current
    val peer = step.peer?.takeIf { peers != null && step.status == StepStatus.DONE }
    val canOpen = toJobs || peer != null || if (thought) step.text.isNotBlank() else hasDetail(step)
    val spinning = place.spinning
    val opened = !toJobs && peer == null && (place.bare || (open[key] ?: place.lead))
    val shown = remember(key) { MutableTransitionState(opened) }
    shown.targetState = opened
    val pin = rememberPinTarget()
    val toggle: () -> Unit = {
        if (peer != null) {
            peers?.open(peer)
        } else if (toJobs) {
            jobs.open(null, step.id)
        } else if (place.bare) {
            foldSegment()
        } else if (canOpen) {
            pin.pin(shown)
            open[key] = !opened
        }
    }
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
                if (!place.last || opened) drawLine(tc.rail, Offset(x, iconTop + Tl.Icon.toPx() + gap), Offset(x, size.height), w)
            },
    ) {
        if (place.bare) {
            // 只有这一步的思考、人点开了那一段：不画那一行，只留图标，和全文的第一行对齐（miyu-web `.is-bare`）
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.size(Tl.Col, 21.dp), contentAlignment = Alignment.Center) {
                    Icon(TlIcons.of(line.icon), null, tint = tc.soft, modifier = Modifier.size(Tl.Icon))
                }
                LiveThoughtBody(step, tc.think, Modifier.padding(start = Tl.Indent, end = 8.dp, bottom = 6.dp).clickable(onClick = toggle))
            }
            return@Column
        }
        StepRow(step, line, spinning, place.held, opened, canOpen, toggle, Modifier.onSizeChanged { rowH.intValue = it.height })
        // 混着别的命令的：收着时下面接内层调用那几行，点开以后挪进细节里（终端 `inner.rs` 的 `rows`）
        if (look == InnerLook.MIXED && step.inner.isNotEmpty()) {
            AnimatedVisibility(
                !opened,
                enter = expandVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(if (still) 0 else Tl.STEP_MS)),
                exit = shrinkVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(if (still) 0 else Tl.STEP_MS)),
            ) {
                InnerTitles(step, cwd, onOpen = toggle)
            }
        }
        AnimatedVisibility(
            shown,
            enter = expandVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), expandFrom = Alignment.Top) +
                fadeIn(tween(if (still) 0 else Tl.STEP_MS)),
            exit = shrinkVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), shrinkTowards = Alignment.Top) +
                fadeOut(tween(if (still) 0 else Tl.STEP_MS)),
        ) {
            if (thought) {
                LiveThoughtBody(step, tc.think, Modifier.padding(start = Tl.Indent, end = 8.dp, bottom = 6.dp).clickable(onClick = toggle))
            } else {
                StepBody(step, cwd, Modifier.padding(start = Tl.Indent, top = 2.dp, bottom = 8.dp))
            }
        }
    }
}

/**
 * 一步那一行；进行中的一段收着时打头的那一行也是它（[StepsView]）。[spinning]：图标那一格转圈、名字流光、图标呼吸的就是这一步
 * （同一时刻只有一处）；[held]：停在这一步等人回答、确认，不转圈、不写状态。
 *
 * 一行里的字同一条基线（项目主人 2026-12-05 第 3 条：原来各段 Text 各自在 19sp 的行里竖着居中，13sp 的名字、12sp 等宽的对象、
 * 11.5sp 等宽的用时字号和字体的上下伸量不一样，基线差一两个像素）：每一段都 [alignByBaseline]，图标、转圈照旧竖着居中。
 * 基线的位置不跟着字变（项目主人 2026-12-05 晚「消息发出去，那一行在一开始的时候会上下抖动」，帮手九十一）：每一段都放进同一个
 * 定死的格子（[onLine]，照 [Tl.Soft] 量的 [LineSlot]），窥视里出现、离开要换字体的字（λ⁴、∝、表情）时这一段的伸量变了也不挪。
 */
@Composable
internal fun StepRow(step: Step, line: io.github.miyu_agent.litemiyu.engine.StepLine, spinning: Boolean, held: Boolean, opened: Boolean,
                     canOpen: Boolean, toggle: () -> Unit, modifier: Modifier = Modifier, clickLabel: String = stringResource(R.string.step_show_detail)) {
    val tc = tlColors()
    val c = LocalLm.current
    val bad = line.failed
    val soft = if (bad) c.error else tc.soft
    val thinking = step.kind == StepKind.THOUGHT && step.endedAt == null
    val slot = rememberLineSlot(Tl.Soft)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .traceThink(ThinkTrace.row, thinking)
            .fillMaxWidth()
            .height(tlRowHeight())
            .clickable(enabled = canOpen, onClickLabel = clickLabel, onClick = toggle),
    ) {
        Box(Modifier.width(Tl.Col), contentAlignment = Alignment.Center) {
            // 在准备的一步：图标那一格转圈（miyu-web `is-preparing` 的 loader-circle）；同一时刻只转一处，别处在转的时候静着
            if (line.preparing && spinning) TlSpinner(soft, Tl.Icon)
            else Icon(if (line.preparing) TlIcons.Loader else TlIcons.of(line.icon), null, tint = soft, modifier = Modifier.size(Tl.Icon).breathe(thinking && spinning))
        }
        Spacer(Modifier.width(Tl.Gap))
        // 字那几段放在一格里、占满中间：放不下时只在它们之间分（对象、预览照比例截），转圈留在最右边
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            val tool = line.name?.let { stringResource(stepNameRes(it)) }
            val name = if (line.preparing && tool != null) stringResource(R.string.step_prepare, tool) else tool ?: line.label.orEmpty()
            val nameModifier = (if (line.titled) Modifier.weight(1f, fill = false) else Modifier).alignByBaseline().onLine(slot)
            // 名字和后面几段一样暗一档（甲不加粗、乙中等粗细，[TlLook]），和正文拉开（项目主人 2026-12-05「没有区分度」）
            if (thinking && spinning) {
                ShimmerText(name, remember(tc, c) { Shimmer.timeline(tc.soft, c.accent) }, Tl.Name, nameModifier, trace = true)
            } else {
                Text(name, color = soft, style = Tl.Name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = nameModifier)
            }
            if (line.preparing) PrepareTime(step, soft, slot, Modifier.alignByBaseline().onLine(slot)) else StepTime(step, soft, slot)
            // 发话那一步的会话名照会话列表（同抽屉、同终端 `listed_title`、miyu-web `titleOf`）；列表里没有的照核心给的
            val listed = step.peer?.session?.let { LocalPeers.current?.titleOf(it) }
            val subject = when (val s = line.subject) {
                null -> null
                Subject.WorkDir -> stringResource(R.string.work_dir) to false
                is Subject.Text -> if (listed != null) listed to false else s.text to s.mono
            }
            if (subject != null) {
                Sep(soft, slot)
                // 读、写、编辑的那个文件还在：点路径出「用其他应用打开」「分享」，路径下面一条细虚线表示能点（同正文里的文件路径）
                val file = rememberOpenableFile(step)
                Text(
                    subject.first,
                    color = soft,
                    style = if (subject.second) Tl.Mono else Tl.Soft,
                    maxLines = 1,
                    overflow = if (subject.second && line.icon != StepIcon.COMMAND) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline().onLine(slot).then(if (file != null) Modifier.fileLink(file, soft) else Modifier),
                )
            }
            when (val s = line.said) {
                null -> {}
                Said.NotRun -> { Sep(soft, slot); Text(stringResource(R.string.step_not_run), color = soft, style = Tl.Soft, maxLines = 1, modifier = Modifier.alignByBaseline().onLine(slot)) }
                is Said.Text -> { Sep(soft, slot); Text(s.text, color = soft, style = Tl.Soft, maxLines = 1, modifier = Modifier.alignByBaseline().onLine(slot)) }
            }
            if (line.added + line.removed > 0) {
                Sep(soft, slot)
                Text("+${line.added}", color = c.added, style = Tl.Soft, maxLines = 1, modifier = Modifier.alignByBaseline().onLine(slot))
                Text(" −${line.removed}", color = c.removed, style = Tl.Soft, maxLines = 1, modifier = Modifier.alignByBaseline().onLine(slot))
            }
            // 窥视只在正在想的时候有（做完的思考那一行不带，项目主人 2026-12-05 第 1 条）；点开看全文时不要
            if (thinking && !opened) LivePeek(step, soft, slot)
            // 箭头只在点开以后露出来（miyu-web `.tl-step.is-open .tl-chevron`；收着时悬停才露，手机没有悬停就不画）；位置一直留着，字不跟着挪
            if (canOpen) Chevron(opened, tc.soft, Modifier.padding(start = 6.dp), shown = opened)
        }
        if (!held && !line.preparing) Status(step, spinning, soft)
    }
}

/**
 * 窥视（正在想的字的最后一小段）：读最新的字（[liveText]），新字来了只有这一小块重组，不带着那一行。
 * 只要末尾够填满那一格的那一截（[StepLines.peekTail]，个数照这一格的宽算，[PeekFit]），不是每一拍都把末尾 640 个字处理一遍、排 160 个字
 * （帮手一百一十一，docs/02 第八节第 1 条）；第一次还不知道多宽时照原来要 160 个。
 */
@Composable
private fun RowScope.LivePeek(step: Step, color: Color, slot: LineSlot) {
    val text = liveText(step)
    // 量多会话来回切换时窥视的字是不是当场最新的（帮手九十七）：每次组合时字有多长
    MotionTrace.frame { "PK n=${text.length}" }
    val em = with(LocalDensity.current) { Tl.Soft.fontSize.toPx() }
    val chars = remember { mutableIntStateOf(StepLines.PEEK_CHARS) }
    val room = remember { intArrayOf(-1) }
    val peek = remember(text, chars.intValue) { StepLines.peekTail(text, chars.intValue) }
    if (peek.text.isNotEmpty()) {
        Sep(color, slot)
        PeekTail(peek.text, color, Modifier.weight(1f, fill = false).alignByBaseline().onLine(slot)) { max, width ->
            val n = PeekFit.next(chars.intValue, max, room[0], width, peek.cut, em)
            room[0] = max
            if (n != chars.intValue) chars.intValue = n
        }
    }
}

/**
 * 点开着的思考全文：读最新的字（[liveText]），新字来了只有这一块重组。想完了的包 [SelectionContainer]，长按能选字、复制
 * （[thoughtSelectable]）；点一下照旧收起（[modifier] 里的 clickable 在选区外面，长按选字时抬手被选区吃掉，不算点）。
 */
@Composable
private fun LiveThoughtBody(step: Step, color: Color, modifier: Modifier) {
    if (thoughtSelectable(step.status)) {
        SelectionContainer(modifier) { ThoughtBody(liveText(step), color) }
    } else {
        ThoughtBody(liveText(step), color, modifier)
    }
}

/** 用时：思考、命令有；在走的自己走表。 */
@Composable
private fun RowScope.StepTime(step: Step, color: Color, slot: LineSlot) {
    val BASE = Modifier.alignByBaseline().onLine(slot)
    if (!step.timed) return
    val end = step.endedAt
    when (step.kind) {
        StepKind.THOUGHT -> {
            Sep(color, slot)
            if (end == null) Ticking(step.startedAt, TlTime::secs, Tl.Time, color, BASE) else Text(TlTime.thought(end - step.startedAt), color = color, style = Tl.Time, modifier = BASE)
        }
        StepKind.COMMAND -> if (step.status != StepStatus.REFUSED) {
            Sep(color, slot)
            if (end == null) Ticking(step.startedAt, TlTime::job, Tl.Time, color, BASE) else Text(TlTime.tool(end - step.startedAt), color = color, style = Tl.Time, modifier = BASE)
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

/** 几段之间的「·」（miyu-web `--tl-sep`，和对象一个颜色），和那一行的字同一条基线（放进那一行的格子 [slot]）。 */
@Composable
fun RowScope.Sep(color: Color, slot: LineSlot) {
    Text("·", color = color, style = Tl.Soft, modifier = Modifier.alignByBaseline().onLine(slot).padding(horizontal = 5.dp))
}

/**
 * 一步那一行、摘要那一行多高（两种行一样高，进行中的一段收着时那一行换一步、原地换成摘要，高度都不变）：定死成「一行字的行高加上下
 * 各 4dp 再留 2dp」和 [Tl.Row] 里大的那个，字竖着居中。不照里面的字量：几段字照基线对齐以后，字号、字体不同的组合高低差一两个像素，
 * 换一步就会跳一下。
 */
@Composable
internal fun tlRowHeight(): Dp = with(LocalDensity.current) { maxOf(Tl.Row, Tl.Soft.lineHeight.toDp() + 10.dp) }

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
    step.text.isNotEmpty() || step.diffs.isNotEmpty() || step.refusal != null || step.inner.isNotEmpty() ||
        !step.command.isNullOrBlank() || step.shownPictures().isNotEmpty()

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
    StepName.VIEW -> R.string.step_view
    StepName.PATCH -> R.string.step_patch
}
