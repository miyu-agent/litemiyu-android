package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobState
import io.github.miyu_agent.litemiyu.acp.LoopState
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.LoopView
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.chat.TlSpinner
import io.github.miyu_agent.litemiyu.ui.chat.TlTime
import io.github.miyu_agent.litemiyu.ui.chat.tlColors
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono
import kotlinx.coroutines.delay

// 「后台任务」那张卡的内容（miyu-web 仪表盘 `view.js` 的 `drawTasks`、`taskRow`）：一行一个任务，种类图标、「名字 · 编号」、状态只用图标、
// 用时；在跑的那一行最右边一个停止的小方块（手机没有悬停，一直露着，同原来的后台面板）。树、收起照 [SideTasks]；子任务只照层数缩进
// （核心现在不给孙辈，树只有一层，miyu-web 的连接线先不画）。

/** 卡里能做的事（[TasksCardBody]）。 */
internal class TaskActions(
    /** 点一行：子代理切进去看它的对话，后台命令看输出。 */
    val open: (Job) -> Unit,
    /** 停一个（先问一句，同原来的后台面板）。 */
    val stop: (Job) -> Unit,
    /** 点循环那一行：开循环的详情。 */
    val loop: () -> Unit,
)

/**
 * 卡的正文。[rows] 是 [SideTasks.rows] 摊好的；[viewing] 是正在看的子代理的编号（那一行浅强调底、名字加粗，miyu-web `is-current`）；
 * [stopping] 是点过停止、还没停下的（停止键灰着）；[loop] 不是 null 时最上面一行是循环（docs/02 第二十三节；miyu-web 仪表盘没有，自己定的）。
 */
@Composable
internal fun TasksCardBody(
    rows: List<SideTasks.Row>,
    loop: LoopState?,
    viewing: String?,
    stopping: Set<String>,
    moving: Boolean,
    state: SideState,
    on: TaskActions,
) {
    loop?.let { LoopRow(it, on.loop) }
    for (r in rows) {
        when (r) {
            is SideTasks.Row.Task -> key(r.node.key) { TaskRow(r, viewing, r.node.key in stopping, moving, on) }
            is SideTasks.Row.Done -> FoldRow(
                stringResource(R.string.side_done_tasks, r.count),
                icon = { Icon(SideIcons.Check, null, tint = LocalLm.current.good, modifier = Modifier.size(12.dp)) },
                tag = "side_tasks_done",
            ) { state.doneOpen = !state.doneOpen }
            is SideTasks.Row.More -> FoldRow(
                "(${r.count})",
                icon = { if (r.running) TlSpinner(LocalLm.current.accent, 12.dp) else Icon(SideIcons.Check, null, tint = LocalLm.current.good, modifier = Modifier.size(12.dp)) },
                tag = "side_tasks_more",
                indent = INDENT * r.depth,
                lines = Modifier.treeLines(r.guides, r.depth, last = true, LocalLm.current.faint.copy(alpha = LINE_ALPHA)),
            ) { state.expanded = state.expanded + r.parent }
            is SideTasks.Row.Less -> FoldRow(
                stringResource(R.string.side_collapse),
                icon = { Icon(SideIcons.ChevronUp, null, tint = LocalLm.current.faint, modifier = Modifier.size(12.dp)) },
                tag = "side_tasks_less",
                indent = INDENT * r.depth,
                lines = Modifier.treeLines(r.guides, r.depth, last = true, LocalLm.current.faint.copy(alpha = LINE_ALPHA)),
            ) { state.expanded = state.expanded - r.parent }
        }
    }
}

/** 一层缩进（miyu-web 22px）。 */
private val INDENT = INDENT_STEP

/** 连线的颜色：暗字色的 55%（miyu-web `.dash-guide` 是 `--line-strong` 的 55%）。 */
private const val LINE_ALPHA = 0.55f

/** 一行任务。 */
@Composable
private fun TaskRow(r: SideTasks.Row.Task, viewing: String?, stopping: Boolean, moving: Boolean, on: TaskActions) {
    val c = LocalLm.current
    val tc = tlColors()
    val job = r.node.job
    val agent = job.kind == JobKind.AGENT
    val current = agent && job.job == viewing
    val label = stateLabel(job)
    val stopLabel = stringResource(R.string.jobs_stop)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CardRow)
            .background(if (current) c.accent.copy(alpha = 0.10f) else Color.Transparent)
            .treeLines(r.guides, r.depth, r.last, c.faint.copy(alpha = LINE_ALPHA))
            .clickable(role = Role.Button, onClickLabel = stringResource(if (agent) R.string.side_enter_agent else R.string.side_open_output)) { on.open(job) }
            .padding(start = 12.dp + INDENT * r.depth, end = if (job.running) 0.dp else 10.dp)
            .testTag("side_task_${job.job}"),
    ) {
        Icon(kindIcon(job), null, tint = tc.soft, modifier = Modifier.size(14.dp))
        // 「名字 · 编号」：名字放不下截掉，编号一直露着（miyu-web `.dash-name`、`.dash-id`）
        val nameColor = if (job.running) c.text else tc.soft
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = if (current) FontWeight.SemiBold else null)) { append(name(job)) }
                    withStyle(SpanStyle(color = c.faint)) { append(" · ") }
                    withStyle(SpanStyle(color = c.faint, fontFamily = Mono, fontSize = 11.sp)) { append(job.job) }
                },
                color = nameColor,
                style = CardText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 一行的字放进定死的格子（docs/02 第四节）：名字里有表情、全角字时这一行不变高、字不上下挪
                modifier = Modifier.onLine(rememberLineSlot(CardText)).testTag("side_task_name_${job.job}"),
            )
            // 在跑的子代理在等模型回答（等了 [ASKING_SHOWN_MS] 以上）、AI 给它的消息有没读到的：名字下面一行小的淡字
            AgentPulse(job)
        }
        // 状态只用图标（读屏读字：在跑的写核心给的「正在做什么」，结束的写核心写好的那一句）
        Box(Modifier.size(13.dp).semantics { contentDescription = label }.testTag("side_task_state_${job.job}"), contentAlignment = Alignment.Center) {
            StateMark(job, moving)
        }
        Elapsed(job, Modifier.widthIn(min = 34.dp).testTag("side_task_time_${job.job}"))
        if (job.running) {
            Box(
                Modifier
                    .size(40.dp)
                    .clickable(enabled = !stopping, role = Role.Button) { on.stop(job) }
                    .alpha(if (stopping) 0.4f else 1f)
                    .semantics { contentDescription = stopLabel }
                    .testTag("side_task_stop_${job.job}"),
                contentAlignment = Alignment.Center,
            ) {
                // miyu-web `.dash-stop-mark`：一个实心小方块
                Box(Modifier.size(9.dp).background(c.dim, RoundedCornerShape(2.dp)))
            }
        }
    }
}

/** 有标题的写标题，没有的写命令（miyu-web：`agent || x.title ? title : command`）；拿不到的写编号。 */
private fun name(job: Job): String =
    job.title.ifBlank { job.command?.lineSequence()?.firstOrNull()?.trim().orEmpty() }.ifBlank { job.job }

/** 种类图标：子代理 bot，分叉出来的 git-fork，后台命令 square-terminal（miyu-web `kindIcon`）。 */
private fun kindIcon(job: Job): ImageVector = when {
    job.kind == JobKind.AGENT && job.fork -> SideIcons.GitFork
    job.kind == JobKind.AGENT -> TlIcons.Bot
    else -> TlIcons.Terminal
}

/** 状态的图标（miyu-web `stateIcon`）：在跑转圈（强调色），完成绿勾，失败红叉，停了的灰方块。 */
@Composable
private fun StateMark(job: Job, moving: Boolean) {
    val c = LocalLm.current
    when (job.state) {
        JobState.RUNNING -> if (moving) TlSpinner(c.accent, 12.dp) else Icon(TlIcons.Loader, null, tint = c.accent, modifier = Modifier.size(12.dp))
        JobState.DONE -> Icon(SideIcons.Check, null, tint = c.good, modifier = Modifier.size(12.dp))
        JobState.FAILED -> Icon(SideIcons.CircleX, null, tint = c.error, modifier = Modifier.size(12.dp))
        JobState.STOPPED -> Box(Modifier.size(9.dp).background(c.faint, RoundedCornerShape(2.dp)))
    }
}

/**
 * 读屏读的状态：和子代理的状态行、原来的后台面板是同一个来源——子代理在跑写核心照终端写好的「正在做什么」（没在做的写「运行中」），
 * 结束的写核心写好的那一句（「完成 3s」「失败 · 退出码 1」，[JobsView.endedLabel]）。
 */
@Composable
private fun stateLabel(job: Job): String = when {
    job.running -> job.status?.takeIf { it.isNotBlank() } ?: stringResource(R.string.side_running)
    else -> JobsView.endedLabel(job)
}

/**
 * 用时（等宽暗字，miyu-web `.dash-time`）：在跑的每秒走一次、只改这一格（[JobsView.elapsedMs]，写法 [TlTime.job]，同子代理的状态行），
 * 结束的照核心算好的。
 */
@Composable
private fun Elapsed(job: Job, modifier: Modifier) {
    val now by produceState(System.currentTimeMillis(), job.running, job.startedAt) {
        while (job.running) {
            value = System.currentTimeMillis()
            delay(1000 - value % 1000)
        }
        value = System.currentTimeMillis()
    }
    val style = CardText.copy(fontFamily = Mono, fontSize = 11.5.sp)
    Text(
        TlTime.job(JobsView.elapsedMs(job, now)),
        color = LocalLm.current.faint,
        style = style,
        maxLines = 1,
        textAlign = TextAlign.End,
        modifier = modifier.onLine(rememberLineSlot(style)),
    )
}

/**
 * 循环、定时触发那一行（docs/02 第二十三节；miyu-web 仪表盘里没有对应的东西，派工单定：作为这张卡里的一行，不另造一张卡）：
 * 「◷ 循环 · 每 1 分钟 · 下次 14:57」，点了开已有的循环详情。时刻只在零点换写法，不走表。
 */
@Composable
private fun LoopRow(loop: LoopState, onClick: () -> Unit) {
    val c = LocalLm.current
    val now by produceState(System.currentTimeMillis(), loop.next) {
        while (true) {
            value = System.currentTimeMillis()
            delay(LoopView.untilMidnight(value))
        }
    }
    val pace = when (val p = LoopView.pace(loop)) {
        LoopView.Pace.Once -> null
        LoopView.Pace.ByAi -> stringResource(R.string.loop_by_ai)
        is LoopView.Pace.Every -> stringResource(
            when (p.unit) {
                LoopView.Unit.SECONDS -> R.string.loop_every_seconds
                LoopView.Unit.MINUTES -> R.string.loop_every_minutes
                LoopView.Unit.HOURS -> R.string.loop_every_hours
                LoopView.Unit.DAYS -> R.string.loop_every_days
            },
            p.amount.toInt(),
        )
    }
    val next = when (val t = LoopView.tag(loop, now)) {
        is LoopView.Tag.At -> stringResource(R.string.side_loop_next, t.text)
        LoopView.Tag.Held -> stringResource(R.string.loop_held)
        LoopView.Tag.Mark -> stringResource(R.string.loop_next_none)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CardRow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 10.dp)
            .testTag("side_loop"),
    ) {
        Icon(TlIcons.Clock, null, tint = c.accent, modifier = Modifier.size(14.dp))
        Text(
            listOfNotNull(stringResource(if (loop.once) R.string.once_tag else R.string.loop_tag), pace, next).joinToString(" · "),
            color = c.text,
            style = CardText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).onLine(rememberLineSlot(CardText)),
        )
    }
}

/** 在等模型回答等了这么久才写出来（每次请求开头那一两秒不闪一下）。 */
private const val ASKING_SHOWN_MS = 5_000L

/** 子代理那一行下面那一行小字的样子。 */
private val PulseStyle = CardText.copy(fontSize = 11.5.sp, lineHeight = 16.sp)

/**
 * 在跑的子代理那一行下面：「在等模型回答 · 42s」（用时每秒走一次，写法同右边的用时）、「2 条消息没读到」，两样都有的中间一个「 · 」。
 * 话照终端 `jobs` 工具给模型的那两句（`agent-asking.txt`、`agent-unread.txt`），核心只给在跑的子代理这两格。
 *
 * **这一行的位置在跑的时候一直留着**（帮手一百四十一；真机第十九轮：「在等模型回答」等过 5 秒才出、两次请求之间又没了，原来没有的时候
 * 不占地方，这一行一会儿一行、一会儿两行，卡片一伸一缩）：在跑的子代理名字下面总是一行定死的高（[onLine]），没有要说的就空着；
 * 只有一行、不折行（原来放不下折到第二行，行数也跟着变）。放不下时「在等模型回答」那几个字从末尾截掉，用时和几条没读到一直写全
 * （它们是要看的数）；整句放不下时先两样一起换短的说法（「在等模型 · 42s · 2 条未读」，英文「Waiting · 42s · 2 unread」，帮手一百四十四：
 * 英文、字体 1.3 原来截成「Wai… · 7s · 1 unread message」，看不出在等什么），还放不下才截。结束了的那一行没有这两格，不留（结束的时候这一行收进「已完成」，或者照结束的样子暗下去）。
 */
@Composable
private fun AgentPulse(job: Job) {
    if (!job.running || job.kind != JobKind.AGENT) return
    val since = job.askingSince
    val unread = job.unread ?: 0
    val now by produceState(System.currentTimeMillis(), since) {
        while (since != null) {
            value = System.currentTimeMillis()
            delay(1000 - value % 1000)
        }
    }
    val waited = since?.let { now - it }?.takeIf { it >= ASKING_SHOWN_MS }
    val faint = LocalLm.current.faint
    val slot = rememberLineSlot(PulseStyle)
    val time = waited?.let { TlTime.job(it) }
    val count = unread.takeIf { it > 0 }
    val full = AgentPulseParts.of(
        waited = time?.let { stringResource(R.string.side_agent_asking_label) to it },
        unread = count?.let { pluralStringResource(R.plurals.side_agent_unread, it, it) },
    )
    // 放不下整句时两样一起换短的说法（[AgentPulseParts.pick]）
    val short = AgentPulseParts.of(
        waited = time?.let { stringResource(R.string.side_agent_asking_short) to it },
        unread = count?.let { pluralStringResource(R.plurals.side_agent_unread_short, it, it) },
    )
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        val parts = remember(full, short, room, measurer) {
            AgentPulseParts.pick(full, short, room) { measurer.measure(it, PulseStyle, maxLines = 1, softWrap = false).size.width }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(with(LocalDensity.current) { slot.height.toDp() }).testTag("side_task_pulse_${job.job}"),
        ) {
            // 截得掉的只有「在等模型回答」那几个字；后面的「 · 42s」「 · 2 条消息没读到」不截
            parts.label?.let { Text(it, color = faint, style = PulseStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false, modifier = Modifier.weight(1f, fill = false).onLine(slot)) }
            if (parts.rest.isNotEmpty()) Text(parts.rest, color = faint, style = PulseStyle, maxLines = 1, softWrap = false, modifier = Modifier.onLine(slot))
        }
    }
}
