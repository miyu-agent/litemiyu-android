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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.InnerLook
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepIcon
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.unfinished

/*
 * 外层 `shell` 那一步下面经命令调的工具（[Step.inner]）怎么摆：照终端 `lm2-ui/src/ui/timeline/inner.rs`（[InnerLook]）；每一行的样子
 * 照时间线一步那一行（[StepRow]：图标、名字、对象、结果那一句、加减），不另起样式。
 */

/** 内层的一行点了做什么：派出的子代理去后台面板、发话的切到那个会话（同原生的那一步）；别的是 null（交给外层那一步）。 */
@Composable
private fun linkOf(row: Step): (() -> Unit)? {
    val jobs = LocalJobs.current
    val peers = LocalPeers.current
    val peer = row.peer?.takeIf { peers != null && row.status == StepStatus.DONE }
    return when {
        peer != null -> ({ peers?.open(peer) })
        jobs != null && row.background && row.status == StepStatus.DONE -> ({ jobs.open(null, row.id) })
        else -> null
    }
}

/**
 * 只调工具的命令（[InnerLook.CALLS]）：不写命令那一行，一次调用一行、和原生的步同一列（竖线在每个图标处断开）。点任何一行展开、收起
 * 整块：每一行下面接它自己的细节（差异、输出），最后一行是命令原文的第一行（暗色，多的写「已省略 N 行」）。收着时多于
 * [InnerLook.PREVIEW_ROWS] 行的，最后一行写「⋮ 改了 N 个文件 · 调用了 M 次工具」（只数没列出来的）。
 */
@Composable
internal fun InnerCallsView(segment: String, outer: Step, cwd: String, place: StepPlace, open: SnapshotStateMap<String, Boolean>) {
    val tc = tlColors()
    val key = "$segment/${outer.id}"
    val opened = open[key] ?: place.lead
    val shown = remember(key) { MutableTransitionState(opened) }
    shown.targetState = opened
    val pin = rememberPinTarget()
    val toggle: () -> Unit = {
        pin.pin(shown)
        open[key] = !opened
    }
    val still = reducedMotion()
    val rows = remember(outer.inner) { InnerLook.rows(outer.inner) }
    val cap = InnerLook.PREVIEW_ROWS
    val listed = if (opened || rows.size <= cap) rows.size else cap - 1
    // 每一行图标的上沿、下沿（在这一块里的位置）：竖线在图标处断开
    val icons = remember(key) { mutableStateListOf<Pair<Float, Float>>() }
    val iconPx = with(LocalDensity.current) { Tl.Icon.toPx() }
    val spinAt = if (place.spinning) rows.indexOfLast { it.unfinished() } else -1
    Column(
        Modifier
            .fadeOnce(place.fresh)
            .fillMaxWidth()
            .testTag("step_${outer.id}")
            .drawBehind {
                val x = Tl.Col.toPx() / 2
                val w = 1.dp.toPx()
                val gap = 2.dp.toPx()
                var from = if (place.first) null else 0f
                for ((top, bottom) in icons.toList()) {
                    if (from != null && top - gap > from) drawLine(tc.rail, Offset(x, from), Offset(x, top - gap), w)
                    from = bottom + gap
                }
                if ((!place.last || opened) && from != null) drawLine(tc.rail, Offset(x, from), Offset(x, size.height), w)
            },
    ) {
        for (k in 0 until listed) {
            val row = rows[k]
            val line = remember(row, cwd) { StepLines.of(row, cwd) }
            val link = linkOf(row)
            StepRow(
                row, line, spinning = k == spinAt, held = place.held && k == spinAt, opened = opened, canOpen = true, toggle = link ?: toggle,
                modifier = Modifier.onPlaced { c ->
                    val y = c.positionInParent().y
                    val iconTop = y + (c.size.height - iconPx) / 2
                    val mark = iconTop to iconTop + iconPx
                    while (icons.size <= k) icons.add(0f to 0f)
                    if (icons[k] != mark) icons[k] = mark
                },
            )
            AnimatedVisibility(
                shown,
                enter = expandVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(if (still) 0 else Tl.STEP_MS)),
                exit = shrinkVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(if (still) 0 else Tl.STEP_MS)),
            ) {
                StepBody(row, cwd, Modifier.padding(start = Tl.Indent, top = 2.dp, bottom = 8.dp))
            }
        }
        // 行数变少了（重组成别的样子）：多记的那几个图标不要
        while (icons.size > listed) icons.removeAt(icons.size - 1)
        if (listed < rows.size) {
            FoldedInner(rows.drop(listed), mark = true, onClick = toggle)
        }
        AnimatedVisibility(
            shown,
            enter = expandVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(if (still) 0 else Tl.STEP_MS)),
            exit = shrinkVertically(tween(if (still) 0 else Tl.STEP_MS, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(if (still) 0 else Tl.STEP_MS)),
        ) {
            CommandFirstLine(outer, Modifier.padding(start = Tl.Indent, bottom = 8.dp))
        }
    }
}

/** 只调工具的命令点开以后最后一行：命令原文的第一行，暗色、等宽，前面是命令的图标；多的行写「· 已省略 N 行」（终端 `inner.rs` 的 `command`）。 */
@Composable
private fun CommandFirstLine(outer: Step, modifier: Modifier) {
    val tc = tlColors()
    val lines = outer.command.orEmpty().trimEnd().lines()
    val first = lines.firstOrNull().orEmpty().trimEnd()
    val more = lines.size - 1
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth().height(tlRowHeight())) {
        Icon(TlIcons.of(StepIcon.COMMAND), null, tint = tc.faint, modifier = Modifier.size(Tl.Icon))
        Spacer(Modifier.width(Tl.Gap))
        Text(first, color = tc.faint, style = Tl.Mono, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (more > 0) {
            Text(" · " + pluralStringResource(R.plurals.tl_omitted_lines, more, more), color = tc.faint, style = Tl.Soft, maxLines = 1)
        }
    }
}

/**
 * 混着别的命令的（[InnerLook.MIXED]）收着时命令那一行下面的几行：内层调用 [InnerLook.LISTED] 步以内逐步写（缩进一格，样子同一步那一行），
 * 多了收成一行「改了 N 个文件 · 调用了 M 次工具」。点了展开外层那一步（[onOpen]）；派出的子代理、发话的照原生的那一步去它那里。
 */
@Composable
internal fun InnerTitles(outer: Step, cwd: String, onOpen: () -> Unit) {
    val rows = remember(outer.inner) { InnerLook.rows(outer.inner) }
    if (rows.size > InnerLook.LISTED) {
        FoldedInner(rows, mark = false, onClick = onOpen)
        return
    }
    InnerRows(rows, cwd, onOpen, withDiffs = false)
}

/**
 * 混着别的命令的点开以后，细节里命令和输出后面的内层调用：一行一行（同收着时那几行），做成了的编辑下面接差异；别的工具的输出已经在外层
 * 命令的输出里，不再写一遍（终端 `inner.rs` 的 `rows`）。
 */
@Composable
internal fun InnerInBody(outer: Step, cwd: String) {
    val rows = remember(outer.inner) { InnerLook.rows(outer.inner) }
    InnerRows(rows, cwd, onOpen = null, withDiffs = true)
}

@Composable
private fun InnerRows(rows: List<Step>, cwd: String, onOpen: (() -> Unit)?, withDiffs: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        for (row in rows) {
            val line = remember(row, cwd) { StepLines.of(row, cwd) }
            val link = linkOf(row) ?: onOpen
            StepRow(row, line, spinning = false, held = false, opened = false, canOpen = link != null, toggle = link ?: {},
                modifier = Modifier.padding(start = if (withDiffs) 0.dp else Tl.Indent))
            if (withDiffs && row.kind == io.github.miyu_agent.litemiyu.engine.StepKind.EDIT && !StepLines.failed(row)) {
                for (d in row.diffs) {
                    DiffCard(d, row, cwd)
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/** 收成的那一行（终端 `inner.rs` 的 `folded`）：改了几个文件、调用了几次；[mark] 时打头写「⋮」（只调工具的命令收着时）。 */
@Composable
private fun FoldedInner(rows: List<Step>, mark: Boolean, onClick: () -> Unit) {
    val tc = tlColors()
    val (files, calls) = InnerLook.folded(rows)
    val parts = ArrayList<String>()
    if (files > 0) parts += pluralStringResource(R.plurals.tl_inner_files, files, files)
    parts += pluralStringResource(R.plurals.tl_inner_calls, calls, calls)
    val text = (if (mark) "⋮ " else "") + parts.joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(tlRowHeight())
            .padding(start = Tl.Indent)
            .clickable(onClick = onClick),
    ) {
        Text(text, color = tc.soft, style = Tl.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
