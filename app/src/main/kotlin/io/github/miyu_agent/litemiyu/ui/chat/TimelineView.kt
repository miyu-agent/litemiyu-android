package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.headStep
import io.github.miyu_agent.litemiyu.engine.unfinished
import io.github.miyu_agent.litemiyu.engine.SummaryLine
import io.github.miyu_agent.litemiyu.engine.SummaryLine.Kind
import io.github.miyu_agent.litemiyu.engine.activeStep
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 时间线的一段（docs/02 第八节第 1 条）：一轮里连着的思考和工具。样子照 miyu-web（`ui/timeline.js`、`styles/timeline.css`），
 * 收着、展开的规矩是项目主人 2026-12-05 定的、和 miyu-web 不一样的地方：
 *
 * - 没有底色、没有框：几行小一号、暗一点的字，左边一列小图标，一根细竖线穿过图标那一列。
 * - 没点过的，进行中、做完了都是收着的一行（[Head]），高度固定：进行中写现在在做的那一步（[headStep]，就是那一步的那一行，不带预览），
 *   换了一步原地换字、淡入一次；这一段结束（AI 开口、这一轮结束）原地换成摘要（[SummaryLine]），字淡一次，没有整段收起的动画。
 * - 点这一行展开成一步一行的列表（[StepView]，每一步下面不带预览），高度从 0 长出来、收回去，带透明度，0.38 秒；人点过的照人点的
 *   （记在 [open] 里，键是这一段的 key）。展开着时打头那一行是摘要（进行中的不写用时，[SummaryLine.of] 的 live）。
 * - 只有一步、做完了、人点开了这一段：思考不画那一行，直接铺开全文；工具照常画那一行、这一步默认开着。
 */
@Composable
fun StepsView(item: ChatItem.Steps, cwd: String, open: SnapshotStateMap<String, Boolean>, modifier: Modifier = Modifier) {
    val finished = !item.live
    val userOpen = open[item.key]
    val expanded = userOpen ?: false
    val fold = { open[item.key] = !expanded }
    val still = reducedMotion()
    val ms = if (still) 0 else Tl.FOLD_MS
    val shown = remember(item.key) { MutableTransitionState(expanded) }
    shown.targetState = expanded
    TraceTransition("fold-${item.key}", "这一段的高度", shown)
    // 等人回答、确认时停在那一步：不转圈（等多久转多久没有意义），共用的表也就停了
    val awaiting = LocalAwaiting.current
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = TlLook.pad).testTag("steps_${item.key}")) {
        Head(item, expanded, awaiting, cwd, fold)
        AnimatedVisibility(
            shown,
            enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(ms)),
            exit = shrinkVertically(tween(ms, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(ms)),
        ) {
            val steps = item.steps
            val active = if (finished) -1 else activeStep(steps)
            val spinning = if (awaiting) -1 else active
            val bareAll = finished && steps.size == 1 && userOpen != null
            val now = System.currentTimeMillis()
            Column {
                for ((k, step) in steps.withIndex()) {
                    val place = StepPlace(
                        first = k == 0,
                        last = k == steps.size - 1,
                        spinning = k == spinning,
                        bare = bareAll && step.kind == StepKind.THOUGHT,
                        lead = bareAll && step.kind != StepKind.THOUGHT,
                        fresh = item.live && now - step.startedAt < 600,
                        held = awaiting && k == active,
                    )
                    androidx.compose.runtime.key(step.id) { StepView(item.key, step, cwd, place, open, fold) }
                }
            }
        }
    }
}

/**
 * 打头的那一行：进行中、收着的写现在在做的那一步（[headStep]）；别的时候写摘要。换了写什么（换了一步、进行中变成做完、展开收起）
 * 原地淡入一次（[fadeOnce]，只动透明度），高度不变：两种行一样高（[tlRowHeight]）。载入的历史第一次画出来不淡入；
 * 这一轮新来的第一步照「新来的一步淡入」。
 */
@Composable
private fun Head(item: ChatItem.Steps, expanded: Boolean, awaiting: Boolean, cwd: String, fold: () -> Unit) {
    val live = item.live
    val at = if (live && !expanded) headStep(item.steps) else -1
    val step = item.steps.getOrNull(at)
    val shownKey: Any = step?.id ?: if (live) "summary-live" else "summary"
    val first = remember(item.key) { BooleanArray(1) { true } }
    key(shownKey) {
        val fade = remember { !first[0] || (step != null && live && System.currentTimeMillis() - step.startedAt < 600) }
        SideEffect { first[0] = false }
        val m = Modifier.fadeOnce(fade).testTag("steps_head_${item.key}")
        if (step != null) {
            val line = remember(step, cwd) { StepLines.of(step, cwd) }
            val desc = stringResource(R.string.expand_steps)
            StepRow(step, line, spinning = !awaiting && step.unfinished(), held = awaiting && step.unfinished(), opened = false, canOpen = true,
                toggle = rememberHeadToggle(fold), modifier = m, clickLabel = desc)
        } else {
            Summary(item, expanded, m, onToggle = fold)
        }
    }
}

/** 点打头那一行：钉住它（展开、收起时它不动），再展开、收起这一段。 */
@Composable
private fun rememberHeadToggle(fold: () -> Unit): () -> Unit {
    val pin = rememberPinTarget()
    return {
        pin.pin()
        fold()
    }
}

/**
 * 摘要那一行（照终端 `summary.rs`）：「Ran 6 commands · 1 edit +273 −0 · 7 tools · 11 thoughts · 1 err · 7m 23s」；末尾一个很淡的
 * 小箭头只在展开时露着、朝下。只一行：放不下先截短标题，再从末尾截整行（[SummaryFit]）。整行和一步那一行一样暗一档（[Tl.Name]）。
 */
@Composable
private fun Summary(item: ChatItem.Steps, expanded: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tc = tlColors()
    val c = LocalLm.current
    val line = remember(item.steps, item.live) { SummaryLine.of(item.steps, System.currentTimeMillis(), live = item.live) }
    val color = if (line.failed) c.error else tc.soft
    val desc = stringResource(if (expanded) R.string.collapse_steps else R.string.expand_steps)
    val words = summaryWords(line)
    val title = line.cells.first().takeIf { it.kind == Kind.TITLE }?.text
    val rest = remember(words, line, c, title) { restOf(words, line, c, title != null) }
    val pin = rememberPinTarget()
    // 这一段只有放到后台的那一步（命令、子代理）：点收起那一行直接打开后台面板、定位到它派出的任务（同点那一步，docs/02 第十六节）
    val jobs = LocalJobs.current
    val toJob = item.steps.singleOrNull()?.takeIf { jobs != null && it.background && it.status == StepStatus.DONE }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(tlRowHeight())
            .clickable {
                if (toJob != null && jobs != null) {
                    jobs.open(null, toJob.id)
                } else {
                    pin.pin()
                    onToggle()
                }
            }
            .semantics { contentDescription = desc },
    ) {
        // 只一行、不折（照终端 summary.rs、miyu-web `white-space: pre`）：放不下先截短标题，再从末尾截整行（[SummaryFit]）
        SummaryText(title, rest, color, Modifier.weight(1f, fill = false))
        // 收着不画箭头（miyu-web 悬停才露，手机没有悬停）；展开以后朝下露着（`.tl-segment.is-open > .tl-summary > .tl-chevron`）
        Chevron(expanded, tc.soft, Modifier.padding(start = 6.dp), shown = expanded)
    }
}

/** 摘要那一行的字：短标题和后面各格同一条基线（排的时候照两段各自的基线对齐），一行；宽度照 [SummaryFit] 分。 */
@Composable
private fun SummaryText(title: String?, rest: AnnotatedString, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    // 短标题照名字的字（乙是中等粗细），后面几段照对象的字（甲两样一样）
    val twoChars = with(LocalDensity.current) { (Tl.Soft.fontSize * 2.6f).toPx() }
    // 两段都放进同一个定死的格子（[onLine]）：短标题、文件名里有要换字体的字（表情、全角）时基线和高度不跟着变（帮手九十一）
    val slot = rememberLineSlot(Tl.Soft)
    Layout(
        content = {
            if (title != null) Text(title, color = color, style = Tl.Name, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.onLine(slot))
            Text(rest, color = color, style = Tl.Soft, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.onLine(slot))
        },
        modifier = modifier,
    ) { ms, c ->
        val room = if (c.hasBoundedWidth) c.maxWidth else Int.MAX_VALUE
        val t = if (title != null) ms[0] else null
        val r = ms.last()
        val tw = t?.maxIntrinsicWidth(Int.MAX_VALUE)
        val rw = r.maxIntrinsicWidth(Int.MAX_VALUE)
        val (titleW, restW) = when (val fit = SummaryFit.of(tw?.toFloat(), rw.toFloat(), room.toFloat(), twoChars)) {
            SummaryFit.Whole -> (tw ?: 0) to rw
            is SummaryFit.ClipTitle -> fit.titleMax.toInt() to rw
            SummaryFit.ClipLine -> {
                val first = minOf(tw ?: 0, room)
                first to (room - first)
            }
        }
        val tp = t?.measure(Constraints(0, titleW.coerceAtLeast(0), 0, c.maxHeight))
        val rp = if (restW > 0) r.measure(Constraints(0, restW.coerceAtMost(room), 0, c.maxHeight)) else null
        // 两段照各自的基线对齐（同一种字时基线本来一样；一段里有回退到别的字体的字时行高会变，照基线放不错位）
        val tb = tp?.get(FirstBaseline)?.takeIf { it != AlignmentLine.Unspecified } ?: 0
        val rb = rp?.get(FirstBaseline)?.takeIf { it != AlignmentLine.Unspecified } ?: 0
        val base = maxOf(tb, rb)
        val ty = base - tb
        val ry = base - rb
        val h = maxOf((tp?.height ?: 0) + ty, (rp?.height ?: 0) + ry)
        layout((tp?.width ?: 0) + (rp?.width ?: 0), h, mapOf(FirstBaseline to base)) {
            tp?.placeRelative(0, ty)
            rp?.placeRelative(tp?.width ?: 0, ry)
        }
    }
}

/** 每一格的字（打头的短标题原样）。 */
@Composable
private fun summaryWords(line: SummaryLine): List<String> = line.cells.map { cell ->
    val n = cell.count
    when (cell.kind) {
        Kind.THOUGHT_FOR -> stringResource(R.string.thought_for, Format.seconds(cell.ms))
        Kind.THOUGHT -> stringResource(R.string.step_thought)
        Kind.TITLE -> cell.text
        Kind.RAN -> pluralStringResource(R.plurals.tl_ran, n, n)
        Kind.SPAWNED -> pluralStringResource(R.plurals.tl_spawned, n, n)
        Kind.MESSAGED -> pluralStringResource(R.plurals.tl_messaged, n, n)
        Kind.MESSAGED_SESSIONS -> pluralStringResource(R.plurals.tl_messaged_sessions, n, n)
        Kind.USED -> pluralStringResource(R.plurals.tl_used, n, n)
        Kind.MADE -> pluralStringResource(R.plurals.tl_made, n, n)
        Kind.EDITS -> pluralStringResource(R.plurals.tl_edits, n, n)
        Kind.AGENTS -> pluralStringResource(R.plurals.tl_agents, n, n)
        Kind.MESSAGES -> pluralStringResource(R.plurals.tl_messages, n, n)
        Kind.TOOLS -> pluralStringResource(R.plurals.tl_tools, n, n)
        Kind.THOUGHTS -> pluralStringResource(R.plurals.tl_thoughts, n, n)
        Kind.ERRORS -> pluralStringResource(R.plurals.summary_errors, n, n)
        Kind.TOOK -> Format.seconds(cell.ms)
    }
}

/** 一格一格用「 · 」接起来；编辑那一格后面接「 +3 -1」（加的绿、减的红），出错那一格用错误色。[skipFirst] 时第一格（短标题）另画。只一行、不折（softWrap 关着），不用另防折行。 */
private fun restOf(words: List<String>, line: SummaryLine, c: LmColors, skipFirst: Boolean): AnnotatedString = buildAnnotatedString {
    for ((k, cell) in line.cells.withIndex()) {
        if (k == 0 && skipFirst) continue
        if (k > 0) append(" · ")
        val word = words[k]
        when {
            cell.kind == Kind.ERRORS -> withStyle(SpanStyle(color = c.error)) { append(word) }
            // 打头那一格照名字的字（乙中等粗细，[TlLook]）
            k == 0 -> withStyle(SpanStyle(fontWeight = Tl.Name.fontWeight)) { append(word) }
            else -> append(word)
        }
        if ((cell.kind == Kind.MADE || cell.kind == Kind.EDITS) && line.added + line.removed > 0) {
            append(' ')
            withStyle(SpanStyle(color = c.added)) { append("+${line.added}") }
            append(' ')
            withStyle(SpanStyle(color = c.removed)) { append("-${line.removed}") }
        }
    }
}
