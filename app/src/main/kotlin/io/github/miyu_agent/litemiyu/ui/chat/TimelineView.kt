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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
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
import io.github.miyu_agent.litemiyu.engine.SummaryLine
import io.github.miyu_agent.litemiyu.engine.SummaryLine.Kind
import io.github.miyu_agent.litemiyu.engine.activeStep
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 时间线的一段（docs/02 第八节第 1 条，照 miyu-web `ui/timeline.js`、`styles/timeline.css`）：一轮里连着的思考和工具。
 *
 * - 没有底色、没有框：几行小一号、暗一点的字，左边一列小图标，一根细竖线穿过图标那一列。
 * - 在进行时展开，没有收起那一行；AI 开口、或者这一轮结束（这一段 [ChatItem.Steps.live] 变成假），收成一行摘要（[SummaryLine]）。
 * - 点摘要展开、收起：高度从 0 长出来、收回去，带透明度，0.38 秒。人点过的照人点的（记在 [open] 里，键是这一段的 key）。
 * - 只有一步、人点开了这一段：思考不画那一行，直接铺开全文；工具照常画那一行、这一步默认开着。
 *
 * [fresh] 为真的是这次在跑的轮（新来的一步淡入一次）；载入的历史不淡入。
 */
@Composable
fun StepsView(item: ChatItem.Steps, cwd: String, open: SnapshotStateMap<String, Boolean>, modifier: Modifier = Modifier) {
    val finished = !item.live
    val userOpen = open[item.key]
    val expanded = userOpen ?: !finished
    val fold = { open[item.key] = !expanded }
    val still = reducedMotion()
    val ms = if (still) 0 else Tl.FOLD_MS
    // 进行中的一段第一次出现时就是展开的（不放展开的动画）；收着的、载入的历史第一次出现时就是收着的
    val shown = remember(item.key) { MutableTransitionState(expanded) }
    // 自己收起（开口、一轮结束；人没点过）：告诉跟随器，往上退的那一截跟着收起走（docs/02 第十一节）
    val follower = LocalPinner.current?.follower
    // 步骤那一块现在多高（收起时净变矮多少要它）
    val bodyPx = remember(item.key) { IntArray(1) }
    val summaryPx = with(LocalDensity.current) { Tl.Row.toPx() }
    val autoFold = shown.currentState && !expanded && shown.targetState && userOpen == null
    // 净变矮 = 收掉的步骤 - 同一刻长出来的摘要那一行（它和收起同一个过渡，[Summary] 的 grow）
    if (autoFold) follower?.folding(bodyPx[0] - summaryPx)
    shown.targetState = expanded
    TraceTransition("fold-${item.key}", "这一段的高度", shown)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag("steps_${item.key}")) {
        if (finished) Summary(item, expanded, fresh = item.turnRunning, grow = autoFold, onToggle = fold)
        AnimatedVisibility(
            shown,
            enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(ms)),
            exit = shrinkVertically(tween(ms, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(ms)),
        ) {
            val steps = item.steps
            // 等人回答、确认时停在那一步：不转圈（等多久转多久没有意义），共用的表也就停了
            val awaiting = LocalAwaiting.current
            val active = if (finished) -1 else activeStep(steps)
            val spinning = if (awaiting) -1 else active
            val bareAll = finished && steps.size == 1 && userOpen != null
            val now = System.currentTimeMillis()
            Column(Modifier.onSizeChanged { bodyPx[0] = it.height }) {
                for ((k, step) in steps.withIndex()) {
                    val place = StepPlace(
                        first = k == 0,
                        last = k == steps.size - 1,
                        spinning = k == spinning,
                        segmentLive = item.live,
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
 * 收起那一行（照终端 `summary.rs`）：「Ran 6 commands · 1 edit +273 −0 · 7 tools · 11 thoughts · 1 err · 7m 23s」；末尾一个很淡的
 * 小箭头只在展开时露着、朝下。字变了淡入一次（[fresh]：这次在跑的轮）。只一行：放不下先截短标题，再从末尾截整行（[SummaryFit]）。
 */
@Composable
private fun Summary(item: ChatItem.Steps, expanded: Boolean, fresh: Boolean, grow: Boolean, onToggle: () -> Unit) {
    val tc = tlColors()
    val c = LocalLm.current
    val line = remember(item.steps) { SummaryLine.of(item.steps, System.currentTimeMillis()) }
    val color = if (line.failed) c.error else tc.soft
    val desc = stringResource(if (expanded) R.string.collapse_steps else R.string.expand_steps)
    val words = summaryWords(line)
    val title = line.cells.first().takeIf { it.kind == Kind.TITLE }?.text
    val rest = remember(words, line, c, color, title) { restOf(words, line, c, title != null) }
    val shown = remember(item.key) { MutableTransitionState(!(fresh || grow)).apply { targetState = true } }
    // 和下面那一段的收起同时出来的（[grow]）：高度照收起的时长和曲线从 0 长出来，两样的净变化是同一条曲线（docs/02 第十一节第 3 条）；
    // 这一行自己不滑
    val grows = remember(item.key) { grow }
    val still = reducedMotion()
    val ms = if (still) 0 else Tl.FOLD_MS
    val pin = rememberPinTarget()
    // 这一段只有放到后台的那一步（命令、子代理）：点收起那一行直接打开后台面板、定位到它派出的任务（同点那一步，docs/02 第十六节）
    val jobs = LocalJobs.current
    val toJob = item.steps.singleOrNull()?.takeIf { jobs != null && it.background && it.status == StepStatus.DONE }
    // 只淡入的（这一轮里新收起的、字变了的）只动图层的透明度（[fadeOnce]），不放进 AnimatedVisibility：它在进场时会用弹簧跟里面的大小变化
    // （帮手五十六）。和收起同时长出来的（[grows]）高度照收起的时长和曲线长，是收起那个过渡的一半
    val row: @Composable (Modifier) -> Unit = { m ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = m
                .fillMaxWidth()
                .heightIn(min = Tl.Row)
                .clickable {
                    if (toJob != null && jobs != null) {
                        jobs.open(null, toJob.id)
                    } else {
                        pin.pin()
                        onToggle()
                    }
                }
                .semantics { contentDescription = desc }
                .testTag("steps_head_${item.key}")
                .padding(vertical = 2.dp),
        ) {
            // 只一行、不折（照终端 summary.rs、miyu-web `white-space: pre`）：放不下先截短标题，再从末尾截整行（[SummaryFit]）
            SummaryText(title, rest, color, Modifier.weight(1f, fill = false))
            // 收着不画箭头（miyu-web 悬停才露，手机没有悬停）；展开以后朝下露着（`.tl-segment.is-open > .tl-summary > .tl-chevron`）
            Chevron(expanded, tc.soft, Modifier.padding(start = 6.dp), shown = expanded)
        }
    }
    if (grows) {
        AnimatedVisibility(shown, enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(if (still) 0 else Tl.FADE_MS, easing = Tl.Ease))) { row(Modifier) }
    } else {
        row(Modifier.fadeOnce(!shown.currentState))
    }
}

/** 收起那一行的字：短标题和后面各格同一种字、同一条基线，一行；宽度照 [SummaryFit] 分。 */
@Composable
private fun SummaryText(title: String?, rest: AnnotatedString, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val twoChars = with(LocalDensity.current) { (Tl.Base.fontSize * 2.6f).toPx() }
    Layout(
        content = {
            if (title != null) Text(title, color = color, style = Tl.Base, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Text(rest, color = color, style = Tl.Base, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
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
        val h = maxOf(tp?.height ?: 0, rp?.height ?: 0)
        layout((tp?.width ?: 0) + (rp?.width ?: 0), h) {
            tp?.placeRelative(0, 0)
            rp?.placeRelative(tp?.width ?: 0, 0)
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

/** 一格一格用「 · 」接起来；编辑那一格后面接「 +3 -1」（加的绿、减的红），出错那一格用错误色。[skipFirst] 时第一格（短标题）另画。 */
private const val NBSP = '\u00A0'

/** 不让折行落在 [s] 里面：空格换成不断行的空格；汉字之间没有空格也能折，每两个字之间插一个 WORD JOINER（U+2060）。 */
internal fun unbroken(s: String): String {
    val out = StringBuilder(s.length * 2)
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        if (i > 0) out.append('\u2060')
        if (cp == ' '.code) out.append(NBSP) else out.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    return out.toString()
}

private fun restOf(words: List<String>, line: SummaryLine, c: LmColors, skipFirst: Boolean): AnnotatedString = buildAnnotatedString {
    for ((k, cell) in line.cells.withIndex()) {
        if (k == 0 && skipFirst) continue
        if (k > 0) append(" · ")
        // 一格里面不折行（「3 err」「5 次思考」不拆成两行）：折行只落在「·」两边
        val word = unbroken(words[k])
        if (cell.kind == Kind.ERRORS) withStyle(SpanStyle(color = c.error)) { append(word) } else append(word)
        if ((cell.kind == Kind.MADE || cell.kind == Kind.EDITS) && line.added + line.removed > 0) {
            append(NBSP)
            withStyle(SpanStyle(color = c.added)) { append("+${line.added}") }
            append(NBSP)
            withStyle(SpanStyle(color = c.removed)) { append("-${line.removed}") }
        }
    }
}
