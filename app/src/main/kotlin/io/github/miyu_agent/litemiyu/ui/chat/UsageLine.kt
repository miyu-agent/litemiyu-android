package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.UsageCell
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框下面的状态行（docs/02 第七节第 3 条、第八节第 8 条，照终端 `lm2-ui/src/ui/footer.rs`）：左边模型（点了换模型、思考程度），
 * 模型编号后面暗一点跟着「· 供应商 · 思考程度」；右边一个小圆环（上下文）· 累计 token（缓存命中率）· 花费（点了打开「这个会话」）。
 * 放不下时照 [statusFit]：先把模型编号缩成最后一段，再从右往左整段丢花费、累计，这些都丢了还放不下才收供应商名，圆环留到最后；
 * 左边实在放不下时从末尾截掉加 `…`，开头不出现省略号。LiteMiyu 没有权限级别，不显示。
 */
@Composable
fun StatusLine(
    s: StatusFacts,
    onModel: () -> Unit,
    onUsage: () -> Unit,
    modifier: Modifier = Modifier,
    onCompact: (() -> Unit)? = null,
    jobs: String? = null,
    onJobs: () -> Unit = {},
) {
    val c = LocalLm.current
    val option = s.model
    val cell = s.cell
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cells = rightCells(cell, s.replaying, c, onCompact)
    val dot = rememberDotStyle(FooterStyle)
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val room = constraints.maxWidth
        val model = option?.name.orEmpty()
        val provider = option?.description
        val effort = s.effort?.takeIf { it != "default" }
        // 左边、右边各自的内边距（各 12dp 两侧）和圆环占的宽度不在字里，量的时候加上；两段之间的空当就是这两份内边距。
        // 后台任务的入口（[jobs]，docs/02 第十六节）放在左右两段之间的空当正中（终端 footer.rs）；放不下时照 [Keep.JOBS] 和右边的格子一起排：
        // 花费、累计、供应商名先省，再省它，圆环不省
        val jobsWidth = jobs?.let { with(density) { measurer.measure(it, FooterStyle, maxLines = 1, softWrap = false).size.width + 16.dp.roundToPx() } } ?: 0
        val laid = remember(model, provider, effort, cells, room, measurer, c, dot, jobsWidth) {
            val pad = with(density) { 24.dp.roundToPx() }
            val space = room
            val ring = with(density) { 14.dp.roundToPx() }
            val ringGap = with(density) { 6.dp.roundToPx() }
            fun width(t: AnnotatedString) = measurer.measure(t, FooterStyle, maxLines = 1, softWrap = false).size.width
            fun left(form: ModelForm) = modelText(form.name(model), provider?.takeIf { form.provider }, effort, c, dot)
            val n = cells.size
            fun rightWidth(kept: List<Boolean>): Int {
                val shown = cells.filterIndexed { i, _ -> kept[i] }
                val entry = if (jobs != null && kept[n]) jobsWidth else 0
                if (shown.isEmpty()) return entry
                val text = joinCells(shown, dot)
                val hasRing = shown.any { it.ring }
                return entry + pad + (if (hasRing) ring else 0) + (if (hasRing && text.isNotEmpty()) ringGap else 0) + (if (text.isEmpty()) 0 else width(text))
            }
            val keeps = cells.map { it.keep } + listOfNotNull(Keep.JOBS.takeIf { jobs != null })
            val fit = statusFit(keeps, space, 0, { pad + width(left(it)) }) { kept -> rightWidth(if (jobs != null) kept else kept + false) }
            val kept = if (jobs != null) fit.kept else fit.kept + false
            // 左边选定的写法实在放不下：从末尾截掉加 `…`（给圆环、入口让位）
            val full = left(fit.form)
            val avail = space - pad - rightWidth(kept)
            val shownLeft = if (width(full) <= avail) {
                full
            } else {
                val count = full.text.codePointCount(0, full.length)
                fun head(k: Int) = full.subSequence(0, full.text.offsetByCodePoints(0, k)) + AnnotatedString(ELLIPSIS)
                head(longestHead(count) { width(head(it)) <= avail })
            }
            Laid(shownLeft, cells.filterIndexed { i, _ -> kept[i] }, kept[n])
        }
        val (leftText, shown, entry) = laid
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .then(if (!entry) Modifier.weight(1f) else Modifier)
                    .heightIn(min = 44.dp)
                    .clickable(enabled = option != null, onClickLabel = stringResource(R.string.choose_model), onClick = onModel)
                    .testTag("model")
                    .padding(horizontal = 12.dp),
            ) {
                Text(leftText, style = FooterStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            }
            if (jobs != null && entry) {
                // 强调色的字，能点（终端底栏的后台按钮；miyu-web 的「N 个后台任务」）。没有呼吸的圆点：面板关着时一帧都不多画
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        jobs,
                        color = c.accent,
                        style = FooterStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clickable(onClickLabel = stringResource(R.string.jobs_open), onClick = onJobs)
                            .testTag("jobs")
                            .padding(horizontal = 8.dp)
                            .wrapContentHeight(),
                    )
                }
            }
            if (shown.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clickable(enabled = s.hasSession, onClickLabel = stringResource(R.string.session_usage_open), onClick = onUsage)
                        .testTag("usage")
                        .padding(horizontal = 12.dp),
                ) {
                    val ring = cell.ring
                    if (ring != null && shown.any { it.ring }) UsageRing(ring, Modifier.size(14.dp))
                    val text = joinCells(shown, dot)
                    if (text.isNotEmpty()) {
                        if (ring != null && shown.any { it.ring }) Spacer(Modifier.width(6.dp))
                        Text(text, color = c.dim, style = FooterStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                    }
                }
            }
        }
    }
}

/** 左边的字：模型编号（正文色、中等粗细），后面暗一点跟着「· 供应商 · 思考程度」（「·」照 [dot] 收窄）。量字宽和显示用同一份。 */
private fun modelText(name: String, provider: String?, effort: String?, c: LmColors, dot: SpanStyle?): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.Medium)) { append(name) }
    val extra = listOfNotNull(provider, effort)
    if (extra.isNotEmpty()) withStyle(SpanStyle(color = c.dim)) { appendDotted(SEP + extra.joinToString(SEP), dot) }
}

/** 状态行排好的样子：左边的字、右边留下的格子、后台任务的入口放不放。 */
@Immutable
private data class Laid(val left: AnnotatedString, val shown: List<RightCell>, val entry: Boolean)

/** 右边的一格：圆环（[ring]，没有字）或者一段字；[keep] 是放不下时谁先丢（[Keep]）。 */
@Immutable
private data class RightCell(val keep: Int, val text: AnnotatedString, val ring: Boolean = false)

/** 留下的几格里的字照先后用「 · 」连起来（圆环不在字里；「·」照 [dot] 收窄）。 */
private fun joinCells(cells: List<RightCell>, dot: SpanStyle?): AnnotatedString = buildAnnotatedString {
    var first = true
    for (x in cells) {
        if (x.ring) continue
        if (!first) appendDotted(SEP, dot)
        append(x.text)
        first = false
    }
}

/**
 * 状态行要的那几样（从 [OpenSession] 取出来）。流式时会话的状态每 50 毫秒换一次（消息列表变了），这几样不变：
 * 状态行拿到相等的一份就跳过，不重组、不重新量字。
 */
data class StatusFacts(
    val model: SelectOption?,
    val effort: String?,
    val cell: UsageCell,
    val replaying: Boolean,
    val hasSession: Boolean,
) {
    companion object {
        fun of(s: OpenSession) = StatusFacts(s.modelOption, s.effort?.currentValue, UsageCell.of(s), s.replaying, s.sessionId != null)
    }
}

/**
 * 右边的几格（终端 `usage_cell.rs` 的 pieces）：圆环是上下文（留到最后）；在回放、卡住的字（错误色）其次；核心写好的几段里头一段是
 * 累计 token（缓存命中率），后面的是花费，比供应商名先丢；旧的核心只有花费。
 */
@Composable
private fun rightCells(cell: UsageCell, replaying: Boolean, c: LmColors, onCompact: (() -> Unit)?): List<RightCell> {
    val state = when (cell.state) {
        null -> null
        ContextState.COMPACTING -> stringResource(R.string.compacting)
        ContextState.OVER -> stringResource(R.string.usage_over)
        ContextState.FAILED, ContextState.OTHER -> stringResource(R.string.usage_failed)
    }
    val replay = if (replaying) stringResource(R.string.replaying) else null
    // 超出窗口、压缩失败：红字后面一个能点的「压缩」（终端底栏、miyu-web 用量格旁边的 `footer-compact`），点了同 /compact
    val compact = if (onCompact != null && (cell.state == ContextState.OVER || cell.state == ContextState.FAILED)) stringResource(R.string.usage_compact) else null
    return remember(cell, state, replay, c, compact) {
        buildList {
            if (cell.ring != null) add(RightCell(Keep.CONTEXT, AnnotatedString(""), ring = true))
            replay?.let { add(RightCell(Keep.STATE, AnnotatedString(it))) }
            state?.let {
                add(RightCell(Keep.STATE, buildAnnotatedString {
                    // 卡住的（超出窗口、压缩失败）红字；正在压缩是暗字（终端 usage_cell.rs：compacting 用 dim，stuck 才用 error）
                    withStyle(SpanStyle(color = if (cell.state == ContextState.COMPACTING) c.dim else c.error)) { append(it) }
                    if (compact != null && onCompact != null) {
                        append(" ")
                        withLink(LinkAnnotation.Clickable("compact", TextLinkStyles(SpanStyle(color = c.accent, fontWeight = FontWeight.Medium))) { onCompact() }) { append(compact) }
                    }
                }))
            }
            cell.parts.forEachIndexed { k, p -> add(RightCell(if (k == 0) Keep.TOTAL else Keep.SPENT, AnnotatedString(p))) }
            cell.legacyCost?.let { add(RightCell(Keep.SPENT, AnnotatedString(Format.money(it.amount, it.currency)))) }
        }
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
