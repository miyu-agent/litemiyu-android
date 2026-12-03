package io.github.miyu_agent.litemiyu.ui.chat

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.AttachProblem
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.util.Date

/**
 * 一轮下面的那一行（docs/02 第七节第 1、3 条）：开头一个小图标，`时间 · 供应商/模型 · 用时 · token（缓存命中率）· 每秒 token`，
 * 普通字体、小一号、暗色；放不下时照 [footerLines] 先缩短模型名、再折成两行，模型名不会被挤没；字是核心写好的（[TurnUsage.parts]），旧的核心只有时间、模型、用时。
 * 点这一行展开这一轮的明细；右边「复制」这一轮的回答。没有正常结束的，上面另写一行原因。
 */
@Composable
fun TurnFooter(item: ChatItem.Footer, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val context = LocalContext.current
    var open by rememberSaveable(item.key) { mutableStateOf(false) }
    val copy = rememberCopier()
    // 核心给的字：出错的一轮是空的，被打断的只有「已中断」一段（上面已经另写了一行原因）：这两种照第一版写时间、模型、用时。
    val given = item.usage?.parts?.takeIf { it.isNotEmpty() && (item.outcome == TurnOutcome.Done || it.size > 1) }
    val parts = given ?: listOfNotNull(
        item.endedAt?.let { DateFormat.getTimeFormat(context).format(Date(it)) },
        item.model,
        item.elapsedMs?.let(Format::elapsed),
    )
    val modelAt = modelIndex(parts, item.usage?.model ?: item.model)
    Column(modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 6.dp)) {
        when (val o = item.outcome) {
            TurnOutcome.Done -> Unit
            TurnOutcome.Cancelled -> Outcome(stringResource(R.string.interrupted), c.warn)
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
        val details = stringResource(R.string.turn_details)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clickable(enabled = item.usage != null, onClickLabel = details) { open = !open }
                    .testTag("footer_${item.key}"),
            ) {
                // 图标和第一行的字对齐在同一行的中线上；折成几行时图标对着第一行，后面的行和第一行的字左对齐。
                // 图标和字先放进一行（不带最小高度），这一行再在点得到的 40dp 里居中：原来图标贴着 40dp 的顶、字在中间，
                // 图标比字高出一截（第二版项目主人的截图）。
                val lineHeight = with(LocalDensity.current) { FooterStyle.lineHeight.toDp() }
                Row(Modifier.weight(1f)) {
                    Box(Modifier.height(lineHeight), contentAlignment = Alignment.Center) {
                        // ▣ 跟着字一起缩放：12sp 的字配 13dp（框约占一个字高的七成），字体放大时一起变大
                        val icon = with(LocalDensity.current) { (FooterStyle.fontSize * (13f / 12f)).toDp() }
                        Icon(StepIcons.TurnEnd, null, tint = c.faint, modifier = Modifier.size(icon))
                    }
                    Spacer(Modifier.width(6.dp))
                    FooterLines(parts, modelAt, Modifier.weight(1f))
                }
            }
            if (item.answer.isNotEmpty()) {
                val desc = stringResource(R.string.copy_answer)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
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

/** 照可用的宽度排（[footerLines]）：一行放不下时模型先缩短，再折行，最后才省略，哪一段都不会被挤没。 */
@Composable
private fun FooterLines(parts: List<String>, modelAt: Int, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val lines = remember(parts, modelAt, room, measurer) {
            footerLines(parts, modelAt, room) { measurer.measure(it, FooterStyle, maxLines = 1, softWrap = false).size.width }
        }
        Column {
            for (l in lines) {
                Text(
                    l,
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

/** 哪一段是模型（放不下时只省略它）：和核心给的模型名一样的那一段，找不到就是带「/」的那一段。 */
internal fun modelIndex(parts: List<String>, model: String?): Int {
    if (model != null) {
        val exact = parts.indexOfFirst { it == model || it.endsWith("/$model") }
        if (exact >= 0) return exact
    }
    return parts.indexOfFirst { '/' in it }
}

/** 这一行的字：普通字体，比正文小一号以上。 */
val FooterStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
