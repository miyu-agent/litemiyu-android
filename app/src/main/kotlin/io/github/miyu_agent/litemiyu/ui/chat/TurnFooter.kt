package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.AttachProblem
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 一轮下面的那一行（docs/02 第七节第 1、3 条）：开头一个小图标，`时间 · 供应商/模型 · 用时 · token（缓存命中率）· 每秒 token`，
 * 普通字体、小一号、暗色；字是核心写好的（[TurnUsage.parts]），旧的核心只有时间、模型、用时。放不下时照 [footerRows] 排：只在「 · 」处
 * 折行，折下来的那一行以「· 」打头、和第一行的字左对齐；模型那一格接不进第一行时先缩短（不让第一行只有时刻），别的格子不缩写。
 * 点这一行展开这一轮的明细；「复制」这一轮的回答的按钮只和最后一行并排。被打断的一轮这一行就是「已中断」；出错的一轮只有一行原因，
 * 没有这一行（照终端）；别的没有正常结束的，上面另写一行原因。
 */
@Composable
fun TurnFooter(item: ChatItem.Footer, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    var open by rememberSaveable(item.key) { mutableStateOf(false) }
    val copy = rememberCopier()
    val parts = footerParts(item, stringResource(R.string.interrupted)) ?: emptyList()
    Column(modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 6.dp)) {
        when (val o = item.outcome) {
            TurnOutcome.Done -> Unit
            TurnOutcome.Cancelled -> Unit
            TurnOutcome.StepLimit -> Outcome(stringResource(R.string.step_limit), c.warn)
            TurnOutcome.CoreExited -> Outcome(stringResource(R.string.core_exited_turn), c.error)
            is TurnOutcome.Failed -> Outcome(
                when (AttachProblem.of(o.message, o.errorClass)) {
                    AttachProblem.TOO_BIG -> stringResource(R.string.attach_core_too_big)
                    AttachProblem.NOT_IMAGE -> stringResource(R.string.attach_core_not_image)
                    AttachProblem.UNREADABLE -> stringResource(R.string.attach_core_unreadable)
                    null -> stringResource(R.string.failed, o.message)
                },
                c.error,
            )
        }
        if (parts.isEmpty()) return@Column
        val details = stringResource(R.string.turn_details)
        val model = (item.usage?.model ?: item.model)?.let { parts.indexOf(it) } ?: -1
        val canCopy = item.answer.isNotEmpty()
        val lineHeight = with(LocalDensity.current) { FooterStyle.lineHeight.toDp() }
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = item.usage != null, onClickLabel = details) { open = !open }
                    .padding(vertical = FOOTER_PAD)
                    .testTag("footer_${item.key}"),
            ) {
                // 图标和第一行的字在同一条中线上；折下来的行和第一行的字左对齐（不是和图标对齐）。
                Box(Modifier.height(lineHeight), contentAlignment = Alignment.Center) {
                    // ▣ 跟着字一起缩放：12sp 的字配 13dp（框约占一个字高的七成），字体放大时一起变大
                    val icon = with(LocalDensity.current) { (FooterStyle.fontSize * (13f / 12f)).toDp() }
                    Icon(StepIcons.TurnEnd, null, tint = c.faint, modifier = Modifier.size(icon))
                }
                Spacer(Modifier.width(6.dp))
                FooterLines(parts, model, if (canCopy) COPY_ROOM else 0.dp, Modifier.weight(1f))
            }
            if (canCopy) {
                val desc = stringResource(R.string.copy_answer)
                // 按钮的中线对着最后一行的中线：点得到的 44dp 伸出这一行的上下，不把这一行撑高（量出来的高是 0，Box 的高只看字）
                val center = with(LocalDensity.current) { (FOOTER_PAD + lineHeight / 2).roundToPx() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .layout { m, _ ->
                            val p = m.measure(Constraints.fixed(COPY_TOUCH.roundToPx(), COPY_TOUCH.roundToPx()))
                            layout(p.width, 0) { p.place(0, -center - p.height / 2) }
                        }
                        .clickable(role = Role.Button) { copy(item.answer) }
                        .semantics { contentDescription = desc }
                        .testTag("copy_${item.key}"),
                ) {
                    Icon(StepIcons.Copy, null, tint = c.faint, modifier = Modifier.size(16.dp))
                }
            }
        }
        val u = item.usage
        if (open && u != null) TurnDetails(u)
    }
}

/**
 * 收尾行写哪几段；不画收尾行的交回 null。
 * - 被打断的一轮：就是「已中断」[interrupted] 这一段（照终端 `transcript/turn.rs`：图标后面写「已中断」，同收尾行的样子，不另起一行）。
 * - 出错的一轮：没有收尾行，只有上面那一行出错的原因（终端的 `Kind::Error` 那一行）。
 * - 别的：核心写好的那几段（[TurnUsage.parts]）；旧的核心只有时间、模型、用时。
 */
internal fun footerParts(item: ChatItem.Footer, interrupted: String): List<String>? {
    if (item.outcome is TurnOutcome.Failed) return null
    if (item.outcome == TurnOutcome.Cancelled) return listOf(interrupted)
    item.usage?.parts?.takeIf { it.isNotEmpty() && (item.outcome == TurnOutcome.Done || it.size > 1) }?.let { return it }
    return listOfNotNull(
        // 和核心写的时间同一种样子（24 小时制「18:36」）：同一屏上不混着「6:38 PM」
        item.endedAt?.let { SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(it)) },
        item.model,
        item.elapsedMs?.let(Format::elapsed),
    )
}

/** 点开的明细：输入、输出、缓存、速度（核心给的原始的数）。 */
@Composable
private fun TurnDetails(u: TurnUsage) {
    val c = LocalLm.current
    val lines = listOfNotNull(
        if (u.input != null && u.output != null) stringResource(R.string.usage_split, Format.plain(u.input), Format.plain(u.output)) else null,
        if (u.cacheRead != null || u.cacheWrite != null) {
            stringResource(R.string.usage_cache, Format.plain(u.cacheRead ?: 0), Format.plain(u.cacheWrite ?: 0))
        } else {
            null
        },
        u.tokensPerSecond?.let { stringResource(R.string.usage_speed, Format.plain(it)) },
        u.model,
    )
    SelectionContainer {
        Column(Modifier.padding(start = 20.dp, bottom = 6.dp)) {
            for (l in lines) Text(l, color = c.dim, style = FooterStyle)
        }
    }
}

/** 照可用的宽度排（[footerRows]）；最后一行给复制按钮留出 [button]。 */
@Composable
private fun FooterLines(parts: List<String>, model: Int, button: Dp, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val dot = rememberDotStyle(FooterStyle)
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val buttonPx = with(LocalDensity.current) { button.roundToPx() }
        val lines = remember(parts, model, room, buttonPx, measurer, dot) {
            footerRows(parts, model, room, buttonPx) {
                measurer.measure(dotted(it, dot), FooterStyle, maxLines = 1, softWrap = false).size.width
            }.lines
        }
        Column {
            for (l in lines) {
                Text(
                    dotted(l, dot),
                    color = LocalLm.current.faint,
                    style = FooterStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Outcome(text: String, color: Color) {
    SelectionContainer {
        Text(text, color = color, style = SmallStyle, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
    }
}

/** 这一行的字：普通字体，比正文小一号以上。 */
val FooterStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/** 这一行上下各留多少（点得到的地方大一点）。 */
private val FOOTER_PAD = 4.dp

/** 复制按钮点得到的大小。 */
private val COPY_TOUCH = 44.dp

/** 最后一行给复制按钮留出的宽度（图标 16dp 在 44dp 里居中，右边多出来的 14dp 不用留）。 */
private val COPY_ROOM = 34.dp
