package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Compacting
import io.github.miyu_agent.litemiyu.engine.NoticeKind
import io.github.miyu_agent.litemiyu.engine.Restorable
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 正文里的系统说明（docs/02 第十四节第 1 条）：和时间线收起那一行一个样子（miyu-web `.note`、`compactedNote`；终端 `transcript/compaction.rs`），
 * 左边和时间线的图标那一列对齐，点不开。清空、压缩完了前面一个绿点（终端 `compaction.done_mark`），没成的红字，没有执行的暗字；
 * 核心的别的提示照旧黄字。
 */
@Composable
fun NoticeView(item: ChatItem.Notice, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val tc = tlColors()
    when (item.kind) {
        NoticeKind.CLEARED -> NoteRow(Mark.DOT, c.good, stringResource(R.string.context_cleared), tc.soft, modifier.testTag("context_cleared"))
        NoticeKind.COMPACTED -> NoteRow(
            Mark.DOT,
            c.good,
            stringResource(R.string.context_compacted, Format.tokens(item.before ?: 0), Format.tokens(item.after ?: 0)),
            tc.soft,
            modifier.testTag("context_compacted"),
        )
        NoticeKind.FAILED -> NoteRow(Mark.SEP, c.error, item.text, c.error, modifier.testTag("notice_failed"))
        NoticeKind.COMPACT_FAILED -> NoteRow(Mark.SEP, c.error, stringResource(R.string.compaction_failed, item.text), c.error, modifier.testTag("notice_failed"))
        NoticeKind.INFO -> NoteRow(Mark.SEP, tc.faint, item.text, tc.soft, modifier.testTag("notice_info"))
        NoticeKind.PLAIN -> Text(item.text, color = c.warn, style = SmallStyle, modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    }
}

/**
 * 压缩进行中那一行（miyu-web `compacting.js`，正文末尾）：`/compact` 的是流光的「正在压缩上下文」，后面的点跟着流光轮（同运行状态行，走对话页共用的
 * 那一块表）；自动压缩停下来等的是绿点「正在压缩上下文…」，不动（2026-10-10 项目主人定，终端一样）。核心经 ACP 不报写了多少字，所以不画
 * 网页那根追着字数走的细条。高度和结果那一行一样，换成结果时不跳。
 */
@Composable
fun CompactingRow(state: Compacting, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val tc = tlColors()
    if (!state.manual) {
        NoteRow(Mark.DOT, c.good, stringResource(R.string.compacting_wait), tc.soft, modifier.testTag("compacting"))
        return
    }
    val label = stringResource(R.string.compacting)
    val spec = remember(tc, c.accent) { Shimmer.timeline(tc.soft, c.accent) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = Tl.Row).padding(horizontal = 16.dp, vertical = 2.dp).testTag("compacting"),
    ) {
        // 点 `.`、`..`、`...` 跟着流光轮，没画的格子占着地方
        ShimmerText(label + ".".repeat(DOTS), spec, Tl.Base, cut = { phase -> label.length + (phase * DOTS).toInt().coerceIn(0, DOTS - 1) + 1 })
    }
}

/** 说明行前面的记号：绿点（自己画的 [MarkDot]，不用字的「●」）、暗的「·」（拉丁字体里有，中英文一样宽）。 */
private enum class Mark { DOT, SEP }

/** 记号放在和时间线图标同一列（[Tl.Col] 宽、居中），字接在 [Tl.Gap] 后面，和时间线一步的名字同一条左边。 */
@Composable
private fun NoteRow(mark: Mark, markColor: Color, text: String, color: Color, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = Tl.Row).padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        Box(Modifier.width(Tl.Col), contentAlignment = Alignment.Center) {
            when (mark) {
                Mark.DOT -> MarkDot(markColor)
                Mark.SEP -> Text("·", color = markColor, style = Tl.Base)
            }
        }
        Spacer(Modifier.width(Tl.Gap))
        Text(text, color = color, style = Tl.Base)
    }
}

/**
 * 撤回以后正文底下那一行（终端 `ui/undo_rows.rs`「↶ 已撤回 · /restore 恢复」，miyu-web 撤回以后的「已撤回」「已撤回 · 已停止 N 个任务」）：
 * 「↶ 已撤回 · 已停止 N 个任务 · 恢复」，「恢复」能点（核心 `_litemiyu/session/restore`）；一起撤了压缩、清空的下面各一行。撤回的那句话已经
 * 放回输入框，这里不再写一遍。开了新的一轮就没了（核心的规矩：之后不能恢复）。刚撤回时淡入，切过来、载入时直接在。
 */
@Composable
fun UndoneRow(r: Restorable, enabled: Boolean, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val tc = tlColors()
    val fade = !LocalJustOpened.current.value
    Column(modifier.fillMaxWidth().sentEnter(fade).padding(horizontal = 16.dp, vertical = 2.dp).testTag("undone")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = Tl.Row)) {
            val head = listOfNotNull(stringResource(R.string.undone), r.jobs.takeIf { it > 0 }?.let { stringResource(R.string.undone_stopped, it) })
            Text("↶", color = tc.faint, style = Tl.Base, modifier = Modifier.padding(end = 8.dp))
            Text(head.joinToString(" · ") + " · ", color = tc.soft, style = Tl.Base, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(
                stringResource(R.string.undo_restore),
                color = if (enabled) c.accent else tc.faint,
                style = Tl.Base.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    // 触摸的范围不小于 48dp（小字链接，[LINK_TOUCH_MIN]）、这一行看着的高不变（原来约 32dp，帮手六十二量过）
                    .touchAtLeast(LINK_TOUCH_MIN)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onRestore)
                    .touchContent()
                    .padding(vertical = 6.dp)
                    .testTag("undo_restore"),
            )
        }
        // 一起撤了压缩、清空：下面一行说一句，和「已撤回」对齐（终端同一条）
        if (r.compactions > 0) Text(stringResource(R.string.undo_compactions), color = tc.soft, style = Tl.Base, modifier = Modifier.padding(start = 18.dp))
        if (r.clears > 0) Text(stringResource(R.string.undo_clears), color = tc.soft, style = Tl.Base, modifier = Modifier.padding(start = 18.dp))
    }
}

private const val DOTS = 3
