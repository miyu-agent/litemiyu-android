package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepIcon
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepName
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.engine.Tally
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * 一段时间线（docs/02 第七节第 1 条）：连着的步骤收在一个圆角的容器里，一步一行 `[图标] 说明　次要的信息　[状态]`。
 * 这一轮在跑时容器展开，做完的和正在做的都看得见；这一轮结束以后自动收成一行「已完成 N 个步骤 · 用时」。人自己点过的
 * （展开或者收起）照人的，不再自动变。点某一步看详情。展开的状态记在 [open] 里（键是这一段的 key、每一步的编号）。
 *
 * [cwd] 是会话的工作目录：路径写成相对于它的。
 */
@Composable
fun StepsView(item: ChatItem.Steps, cwd: String, open: SnapshotStateMap<String, Boolean>, modifier: Modifier = Modifier) {
    val expanded = open[item.key] ?: item.turnRunning
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(ContainerShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .testTag("steps_${item.key}"),
    ) {
        if (!item.turnRunning || !expanded) {
            Header(item, expanded) { open[item.key] = !expanded }
        }
        if (expanded) {
            for ((k, step) in item.steps.withIndex()) {
                if (k > 0 || !item.turnRunning) Divider()
                StepRow(item.key, step, cwd, open)
            }
        }
    }
}

/** 收起时那一行（展开以后它在最上面，点了收起）：「已完成 N 个步骤 · 用时」，只有思考的写「思考了 3s」；有出错的另写一格。 */
@Composable
private fun Header(item: ChatItem.Steps, expanded: Boolean, onToggle: () -> Unit) {
    val c = LocalLm.current
    val tally = remember(item.steps) { Tally.of(item.steps, System.currentTimeMillis()) }
    val text = if (tally.doers == 0) {
        stringResource(R.string.thought_for, Format.seconds(tally.thinkingMs))
    } else {
        pluralStringResource(R.plurals.steps_done, item.steps.size, item.steps.size) + " · " + Format.seconds(tally.spanMs)
    }
    val desc = stringResource(if (expanded) R.string.collapse_steps else R.string.expand_steps)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onToggle)
            .semantics { contentDescription = desc }
            .testTag("steps_head_${item.key}")
            .padding(horizontal = 12.dp),
    ) {
        Icon(
            if (tally.doers == 0) StepIcons.Think else StepIcons.Steps,
            null,
            tint = c.dim,
            modifier = Modifier.size(IconSize),
        )
        Spacer(Modifier.width(10.dp))
        val errors = if (tally.errors > 0) pluralStringResource(R.plurals.summary_errors, tally.errors, tally.errors) else null
        Text(
            remember(text, errors, c) {
                buildAnnotatedString {
                    append(text)
                    if (errors != null) withStyle(SpanStyle(color = c.error)) { append(" · $errors") }
                }
            },
            color = c.dim,
            style = LabelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            StepIcons.ChevronDown,
            null,
            tint = c.faint,
            modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
        )
    }
}

@Composable
private fun StepRow(segment: String, step: Step, cwd: String, open: SnapshotStateMap<String, Boolean>) {
    val c = LocalLm.current
    val key = "$segment/${step.id}"
    val expanded = open[key] == true
    val line = remember(step, cwd) { StepLines.of(step, cwd) }
    val hasDetail = hasDetail(step)
    val tint = when (step.status) {
        StepStatus.FAILED -> c.error
        StepStatus.REFUSED -> c.warn
        else -> c.dim
    }
    val label = line.name?.let { stringResource(nameRes(it)) } ?: line.label.orEmpty()
    val detailDesc = stringResource(R.string.step_show_detail)
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable(enabled = hasDetail, onClickLabel = detailDesc) { open[key] = !expanded }
                .testTag("step_${step.id}")
                .padding(horizontal = 12.dp),
        ) {
            Icon(StepIcons.of(line.icon), null, tint = tint, modifier = Modifier.size(IconSize))
            Spacer(Modifier.width(10.dp))
            val subject = when (val s = line.subject) {
                null -> null
                Subject.WorkDir -> stringResource(R.string.work_dir) to false
                is Subject.Text -> s.text to s.mono
            }
            // 命令放不下时从末尾省略（命令的开头最有用）；路径从中间省略（文件名在末尾）。
            val cut = if (subject?.second == true && line.icon != StepIcon.COMMAND) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis
            if (line.stacked && subject != null) {
                // 有短标题的命令：上面一行说明，下面一行命令（等宽、小一号、暗一点）。
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(label, color = c.text, style = LabelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subject.first, color = c.dim, style = SubjectMono, maxLines = 1, overflow = cut)
                }
            } else {
                Text(
                    label,
                    color = c.text,
                    style = LabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 168.dp),
                )
                if (subject != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        subject.first,
                        color = c.dim,
                        style = if (subject.second) SubjectMono else SubjectStyle,
                        maxLines = 1,
                        overflow = cut,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            if (line.added + line.removed > 0) {
                Text("  +${line.added}", color = c.added, style = SubjectMono, maxLines = 1)
                Text(" −${line.removed}", color = c.removed, style = SubjectMono, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            StatusMark(step)
            if (hasDetail) {
                Icon(
                    StepIcons.ChevronDown,
                    null,
                    tint = c.faint,
                    modifier = Modifier.padding(start = 4.dp).size(16.dp).rotate(if (expanded) 180f else 0f),
                )
            }
        }
        if (expanded) StepDetail(step, Modifier.padding(start = 40.dp, end = 12.dp, bottom = 10.dp))
    }
}

/** 状态：正在做的是转动的小圈和用了多久；做完的暗色的勾；失败的错误色的叉；被拦下的警告色的记号和「未执行」。 */
@Composable
private fun StatusMark(step: Step) {
    val c = LocalLm.current
    when (step.status) {
        StepStatus.PENDING, StepStatus.RUNNING -> Row(verticalAlignment = Alignment.CenterVertically) {
            Elapsed(step.startedAt)
            Spacer(Modifier.width(6.dp))
            Spinner(Modifier.size(14.dp))
        }
        StepStatus.DONE -> Icon(StepIcons.Done, stringResource(R.string.step_status_done), tint = c.faint, modifier = Modifier.size(16.dp))
        StepStatus.FAILED -> Icon(StepIcons.Failed, stringResource(R.string.step_status_failed), tint = c.error, modifier = Modifier.size(16.dp))
        StepStatus.REFUSED -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(StepIcons.Blocked, null, tint = c.warn, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.step_not_run), color = c.warn, style = SubjectStyle, maxLines = 1)
        }
    }
}

/** 正在做的那一步用了多久：每秒走一下，只重画它自己。 */
@Composable
private fun Elapsed(since: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Text(Format.seconds(now - since), color = LocalLm.current.dim, style = SubjectStyle, maxLines = 1)
}

private fun hasDetail(step: Step): Boolean = when (step.kind) {
    StepKind.THOUGHT -> step.text.isNotBlank()
    else -> step.command != null || step.path != null || step.text.isNotEmpty() || step.diffs.isNotEmpty() ||
        step.refusal != null
}

@Composable
private fun Divider() {
    HorizontalDivider(
        Modifier.padding(start = 40.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

private fun nameRes(n: StepName): Int = when (n) {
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

private val ContainerShape = RoundedCornerShape(16.dp)
private val IconSize = 18.dp

/** 说明：普通字体，比正文小一号。 */
val LabelStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)

/** 次要的信息：命令、路径用等宽，再小一号。 */
private val SubjectMono = TextStyle(fontFamily = Mono, fontSize = 12.5.sp, lineHeight = 18.sp)
private val SubjectStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp)

/** 正文里其余的小字（提示、出错的那一句）。 */
val SmallStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
