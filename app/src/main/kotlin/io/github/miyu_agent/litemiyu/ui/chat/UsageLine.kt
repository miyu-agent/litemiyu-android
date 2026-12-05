package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.UsageCell
import io.github.miyu_agent.litemiyu.ui.side.SideNumbers
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框下面那一行（docs/02 第二十节，项目主人 2026-12-04 定）：只写用量、带文字。圆环（上下文占用；不写「上下文 12%」这几个字，
 * 项目主人：「有环足够了」）、「累计 8.9k」「缓存命中 61%」「$0.0008」；卡住的（超出窗口、压缩失败）红字跟在圆环后面并带一个能点的
 * 「压缩」，正在压缩、正在载入是暗字。圆环和字一组照整行的宽居中（项目主人 2026-12-05，[usageGroupX]）。有后台任务时右端是入口（「1 个后台命令」，强调色，点了开右侧边栏、滚到「后台任务」那张卡，docs/02 第十六、十八节）。
 * 点这一行别处开这个会话的状态面板（docs/02 第二十节，项目主人 2026-12-05：「status 点 footer 打开的面板里有就行」）。放不下时照 [usageRow]：先省花费，再把「缓存命中」缩成「缓存」，再省缓存，再省累计，
 * 最后入口缩成图标加个数；圆环一直留着。
 *
 * 高度固定（[USAGE_LINE]）：什么都没有时也占着，出现、数字变化正文一个像素都不动。键盘弹出时它被键盘盖住（[UnderKeyboard]），
 * 不另外收起：输入区一直贴着键盘的上沿，正文跟着键盘一起走，不多出一段高度变化。
 */
@Composable
fun UsageLine(
    u: UsageFacts,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onCompact: (() -> Unit)? = null,
    jobs: JobsView.Badge? = null,
    onJobs: () -> Unit = {},
) {
    val c = LocalLm.current
    val cell = u.cell
    val dot = rememberDotStyle(FooterStyle)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val texts = UsageTexts(
        total = cell.total?.let { stringResource(R.string.usage_total, it) },
        hitFull = cell.hit?.let { stringResource(R.string.usage_hit_full, it) },
        hitShort = cell.hit?.let { stringResource(R.string.usage_hit_short, it) },
        spent = (cell.spent + listOfNotNull(cell.legacyCost?.let { Format.money(it.amount, it.currency) })).joinToString(SEP).ifEmpty { null },
    )
    val state = stateText(cell, u.replaying, c, onCompact)
    val jobsFull = jobsBadgeText(jobs)
    // 圆环没有字：读屏时读「上下文 12%」（别的格子读它们自己的字）
    val ringSays = cell.ring?.let { stringResource(R.string.usage_context_a11y, SideNumbers.percentTenths(it.used, it.window)) }
    BoxWithConstraints(modifier.fillMaxWidth().height(USAGE_LINE).testTag("usage_line")) {
        val room = constraints.maxWidth
        val row = remember(texts, state, jobsFull, jobs?.count, room, measurer, dot, cell.ring != null) {
            with(density) {
                val side = (LINE_START + LINE_END).roundToPx()
                val ring = if (cell.ring != null) (RING + RING_GAP).roundToPx() else 0
                fun w(t: AnnotatedString) = if (t.isEmpty()) 0 else measurer.measure(t, FooterStyle, maxLines = 1, softWrap = false).size.width
                val entryFull = jobsFull?.let { w(AnnotatedString(it)) + (JOBS_PAD * 2).roundToPx() } ?: 0
                val entryShort = jobs?.let { (RING + 4.dp + JOBS_PAD * 2).roundToPx() + w(AnnotatedString(it.count.toString())) } ?: 0
                usageRow(texts, jobs != null, room) { cells, form ->
                    side + ring + w(leftText(state, cells, c, dot)) + when (form) {
                        JobsForm.FULL -> entryFull
                        JobsForm.SHORT -> entryShort
                        JobsForm.NONE -> 0
                    }
                }
            }
        }
        // 圆环和字一组，照整行居中（[usageGroupX]）；后台任务的入口在右端。点这一行别处（入口以外）开状态面板
        Layout(
            content = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    cell.ring?.let {
                        UsageRing(it, Modifier.size(RING).semantics { contentDescription = ringSays.orEmpty() })
                        Spacer(Modifier.width(RING_GAP))
                    }
                    val text = leftText(state, row.cells, c, dot)
                    if (text.isNotEmpty()) {
                        Text(text, color = c.dim, style = FooterStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.onLine(rememberLineSlot(FooterStyle)))
                    }
                }
                if (jobs != null && row.jobs != JobsForm.NONE) JobsEntry(jobs, jobsFull.orEmpty(), row.jobs == JobsForm.SHORT, onJobs)
            },
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clickable(enabled = u.hasSession, onClickLabel = stringResource(R.string.session_usage_open), onClick = onOpen)
                .testTag("usage"),
        ) { parts, box ->
            val start = LINE_START.roundToPx()
            // 和入口之间不另留：入口自己左右各有 12dp 的内边距（JOBS_PAD），字和字之间已经隔开了
            val end = if (parts.size > 1) 0 else LINE_END.roundToPx()
            val entry = parts.getOrNull(1)?.measure(Constraints(maxHeight = box.maxHeight))
            val ew = entry?.width ?: 0
            val group = parts[0].measure(Constraints(maxWidth = (box.maxWidth - start - end - ew).coerceAtLeast(0), maxHeight = box.maxHeight))
            layout(box.maxWidth, box.maxHeight) {
                group.place(usageGroupX(box.maxWidth, group.width, ew, start, end), (box.maxHeight - group.height) / 2)
                entry?.place(box.maxWidth - ew, (box.maxHeight - entry.height) / 2)
            }
        }
    }
}

/** 后台任务的入口：强调色的字（终端底栏的后台按钮、miyu-web 的「N 个后台任务」），缩短时是图标加个数。没有呼吸的圆点：一帧都不多画。 */
@Composable
private fun JobsEntry(badge: JobsView.Badge, full: String, short: Boolean, onClick: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxHeight()
            // 触摸的范围不小于 44dp（这一行定死 32dp，多出来的上下各伸一半，看着不变）
            .touchAtLeast()
            .clickable(onClickLabel = stringResource(R.string.jobs_open), onClick = onClick)
            .touchContent()
            .then(if (short) Modifier.semantics { contentDescription = full } else Modifier)
            .testTag("jobs")
            .padding(horizontal = JOBS_PAD),
    ) {
        if (short) {
            Icon(if (badge.tasks) TlIcons.Bot else TlIcons.Terminal, null, tint = c.accent, modifier = Modifier.size(RING))
            Spacer(Modifier.width(4.dp))
            Text(badge.count.toString(), color = c.accent, style = FooterStyle, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics {})
        } else {
            Text(full, color = c.accent, style = FooterStyle, maxLines = 1, softWrap = false)
        }
    }
}

/** 圆环后面的字：卡住的字（[state]）接留下的几格，「 · 」连起来（「·」照 [dot] 收窄）。量字宽和显示用同一份。 */
private fun leftText(state: AnnotatedString?, cells: List<String>, c: LmColors, dot: SpanStyle?): AnnotatedString = buildAnnotatedString {
    state?.let { append(it) }
    for ((k, x) in cells.withIndex()) {
        if (k > 0 || state != null) appendDotted(SEP, dot)
        append(x)
    }
}

/**
 * 卡住的字：正在载入、正在压缩（暗字，终端 usage_cell.rs：compacting 用 dim）；超出窗口、压缩失败（红字）后面一个能点的「压缩」
 * （终端底栏、miyu-web 用量格旁边的 `footer-compact`），点了同 /compact。没有的是 null。
 */
@Composable
private fun stateText(cell: UsageCell, replaying: Boolean, c: LmColors, onCompact: (() -> Unit)?): AnnotatedString? {
    val word = when {
        replaying -> stringResource(R.string.replaying)
        cell.state == null -> null
        cell.state == ContextState.COMPACTING -> stringResource(R.string.compacting)
        cell.state == ContextState.OVER -> stringResource(R.string.usage_over)
        else -> stringResource(R.string.usage_failed)
    } ?: return null
    val stuck = !replaying && (cell.state == ContextState.OVER || cell.state == ContextState.FAILED)
    val compact = if (stuck && onCompact != null) stringResource(R.string.usage_compact) else null
    return remember(word, stuck, compact, c) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = if (stuck || cell.state == ContextState.OTHER) c.error else c.dim)) { append(word) }
            if (compact != null && onCompact != null) {
                append(" ")
                withLink(LinkAnnotation.Clickable("compact", TextLinkStyles(SpanStyle(color = c.accent, fontWeight = FontWeight.Medium))) { onCompact() }) { append(compact) }
            }
        }
    }
}

/**
 * 那一行要的几样（从 [OpenSession] 取出来）。流式时会话的状态每 50 毫秒换一次（消息列表变了），这几样不变：拿到相等的一份就跳过，
 * 不重组、不重新量字。
 */
@Immutable
data class UsageFacts(val cell: UsageCell, val replaying: Boolean, val hasSession: Boolean) {
    companion object {
        fun of(s: OpenSession) = UsageFacts(UsageCell.of(s), s.replaying, s.sessionId != null)
    }
}

/** 小圆环：底下一圈淡的，上面照占了多少画一段弧；颜色照 [UsageCell.Level]。 */
@Composable
fun UsageRing(ring: UsageCell.Ring, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val color = when (ring.level) {
        UsageCell.Level.NORMAL -> c.dim
        UsageCell.Level.WARN -> c.warn
        UsageCell.Level.ERROR -> c.error
    }
    Canvas(modifier) {
        val w = size.minDimension * 0.18f
        val inset = Offset(w / 2, w / 2)
        val box = Size(size.width - w, size.height - w)
        drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, inset, box, style = Stroke(w))
        val sweep = if (ring.level == UsageCell.Level.ERROR) 360f else (ring.ratio * 360f).coerceAtLeast(12f)
        drawArc(color, -90f, sweep, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** 这一行的高（不随内容变）。 */
internal val USAGE_LINE = 32.dp

/** 左边和输入框里的字对齐（框外 12dp + 框里 18dp，同输入框上面那一叠）。 */
private val LINE_START = 30.dp
private val LINE_END = 8.dp
private val RING = 14.dp
private val RING_GAP = 6.dp
private val JOBS_PAD = 12.dp
