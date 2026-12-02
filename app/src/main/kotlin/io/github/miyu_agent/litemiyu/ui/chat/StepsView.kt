package io.github.miyu_agent.litemiyu.ui.chat

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.DiffKind
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Tally
import io.github.miyu_agent.litemiyu.ui.markdown.MonoBox
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 一段时间线：收起时一行摘要（照终端），跑着的时候这一行写当前这一步，前面一个转动的标记；点开以后每一步一行，
 * 命令、读写改文件再点开看输出或者差异。展开的状态记在 [open] 里（键是这一段的 key、每一步的编号），滚出屏幕再回来还在。
 */
@Composable
fun StepsView(item: ChatItem.Steps, open: SnapshotStateMap<String, Boolean>, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val expanded = open[item.key] == true
    val desc = stringResource(if (expanded) R.string.collapse_steps else R.string.expand_steps)
    Column(modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable { open[item.key] = !expanded }
                .semantics { contentDescription = desc }
                .testTag("steps_${item.key}")
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            if (item.live) {
                Spinner()
                Text(" ", style = SmallStyle)
            }
            SummaryLine(item, Modifier.weight(1f, fill = false))
            Text(if (expanded) "  ▾" else "  ▸", color = c.faint, style = SmallStyle)
        }
        if (expanded) {
            for (step in item.steps) StepRow(item.key, step, open)
        }
    }
}

/** 收起的那一行。跑着的时候：当前这一步在做什么、到现在多久。 */
@Composable
private fun SummaryLine(item: ChatItem.Steps, modifier: Modifier) {
    val c = LocalLm.current
    val res = LocalContext.current.resources
    if (item.live) {
        val now = rememberTicker()
        val current = item.steps.lastOrNull { it.endedAt == null } ?: item.steps.lastOrNull()
        val since = item.steps.minOfOrNull { it.startedAt } ?: now
        Text(
            Format.activity(res, current) + " · " + Format.seconds(now - since),
            color = c.dim,
            style = SmallStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }
    val tally = Tally.of(item.steps, System.currentTimeMillis())
    val s = Format.summary(res, tally)
    val lone = tally.commandTitle != null && tally.lone && tally.errors > 0
    val text = buildAnnotatedString {
        for ((k, part) in s.parts.withIndex()) {
            if (k > 0) append(" · ")
            val color = if (k == s.errorsAt || lone) c.error else c.dim
            withStyle(SpanStyle(color = color)) { append(part) }
            if (k == s.editsAt && tally.added + tally.removed > 0) {
                withStyle(SpanStyle(color = c.added)) { append(" +${tally.added}") }
                withStyle(SpanStyle(color = c.removed)) { append(" −${tally.removed}") }
            }
        }
    }
    Text(text, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@Composable
private fun StepRow(segment: String, step: Step, open: SnapshotStateMap<String, Boolean>) {
    val c = LocalLm.current
    val key = "$segment/${step.id}"
    val expanded = open[key] == true
    val failed = step.status == StepStatus.FAILED
    val color = when (step.status) {
        StepStatus.FAILED -> c.error
        StepStatus.REFUSED -> c.warn
        else -> c.text
    }
    val hasBody = step.text.isNotEmpty() || step.diffs.isNotEmpty()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clickable(enabled = hasBody && step.kind != StepKind.THOUGHT) { open[key] = !expanded }
                .padding(vertical = 4.dp),
        ) {
            when (step.kind) {
                StepKind.THOUGHT -> Text(
                    stringResource(R.string.thought) + " · " + Format.seconds((step.endedAt ?: step.startedAt) - step.startedAt),
                    color = c.dim,
                    style = SmallStyle,
                )
                StepKind.COMMAND -> Text(
                    "$ " + (step.command ?: step.title),
                    color = color,
                    style = MonoStyle,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                StepKind.EDIT, StepKind.READ -> PathLine(step, color, c)
                StepKind.OTHER -> Text(step.title, color = color, style = SmallStyle)
            }
        }
        when {
            step.kind == StepKind.THOUGHT -> MonoFreeText(step.text, c)
            step.status == StepStatus.REFUSED -> Text(
                stringResource(R.string.not_run, step.refusal.orEmpty()),
                color = c.warn,
                style = SmallStyle,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            expanded && step.diffs.isNotEmpty() && !failed -> for (d in step.diffs) DiffView(d, c)
            expanded && step.text.isNotEmpty() -> Panel(c) { MonoBox(step.text, if (failed) c.error else c.dim) }
        }
    }
}

@Composable
private fun PathLine(step: Step, color: Color, c: LmColors) {
    val added = step.diffs.sumOf { it.added }
    val removed = step.diffs.sumOf { it.removed }
    val text = buildAnnotatedString {
        // 核心起的标题（「Write a.txt」「Read b.txt」）带着做什么和模型写的路径，比绝对路径短、看得出是哪一步。
        withStyle(SpanStyle(color = color)) { append(step.title.ifEmpty { step.path.orEmpty() }) }
        if (step.status != StepStatus.FAILED && added + removed > 0) {
            withStyle(SpanStyle(color = c.added)) { append("  +$added") }
            withStyle(SpanStyle(color = c.removed)) { append(" −$removed") }
        }
    }
    Text(text, style = MonoStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** 思考的字：暗色、限高、可滚。 */
@Composable
private fun MonoFreeText(text: String, c: LmColors) {
    if (text.isBlank()) return
    Column(
        Modifier
            .heightIn(max = 300.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 6.dp),
    ) {
        Text(text.trim(), color = c.dim, style = SmallStyle)
    }
}

/** 差异：增、删两种底色（照终端的配色），横向可滚，长的限高。 */
@Composable
private fun DiffView(d: FileDiff, c: LmColors) {
    Panel(c) {
        LazyColumn(
            Modifier
                .heightIn(max = 280.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            items(d.lines.size) { k ->
                val line = d.lines[k]
                val (mark, fg, bg) = when (line.kind) {
                    DiffKind.ADDED -> Triple("+ ", c.added, c.addedBg)
                    DiffKind.REMOVED -> Triple("- ", c.removed, c.removedBg)
                    DiffKind.SAME -> Triple("  ", c.dim, Color.Transparent)
                }
                Text(mark + line.text, color = fg, style = MonoStyle, softWrap = false, modifier = Modifier.background(bg))
            }
        }
    }
}

@Composable
private fun Panel(c: LmColors, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(c.panel, RoundedCornerShape(6.dp))
            .padding(10.dp),
    ) { content() }
}

/** 转动的标记（照终端的点字）。系统关了动画时不转。 */
@Composable
fun Spinner() {
    val c = LocalLm.current
    val context = LocalContext.current
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var frame by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(120)
                frame = (frame + 1) % FRAMES.length
            }
        }
    }
    Text(FRAMES[frame].toString(), color = c.accent, style = SmallStyle)
}

/** 每秒走一下的「现在」（跑着的那一行的读秒）。 */
@Composable
private fun rememberTicker(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private const val FRAMES = "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"

val SmallStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
