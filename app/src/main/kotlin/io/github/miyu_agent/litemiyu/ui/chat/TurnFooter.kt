package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.AttachProblem
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import io.github.miyu_agent.litemiyu.media.AttachRules
import io.github.miyu_agent.litemiyu.engine.NoModelFix
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 核心收图的上限（握手的 `picture`）：核心回 `attachment_too_big` 时那句话里写这两个数（ChatScreen 照这个核心的给）。 */
val LocalPictureLimits = compositionLocalOf { PictureLimits.OLD_CORE }

/**
 * 一轮下面的那一行（docs/02 第七节第 1、3 条）：开头一个小图标，`时间 · 供应商/模型 · 用时 · token · 缓存命中率 · 每秒 token`，
 * 普通字体、小一号、暗色；字是核心写好的（[TurnUsage.parts]），旧的核心只有时间、模型、用时。放不下时照 [footerRows] 排：只在「 · 」处
 * 折行，折下来的那一行以「· 」打头、和第一行的字左对齐；模型那一格接不进第一行时先缩短（不让第一行只有时刻），别的格子不缩写；
 * 用量那一格照核心写的原样「13.9k(C68%)」（项目主人 2026-12-05，同终端）。
 * 点这一行展开这一轮的明细；「复制」这一轮的回答、最新的一轮的「重做」只和最后一行并排（[FooterActions]）。被打断的一轮这一行就是「已中断」；出错的一轮只有一行原因，
 * 没有这一行（照终端）；别的没有正常结束的，上面另写一行原因。
 */
@Composable
fun TurnFooter(item: ChatItem.Footer, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    var open by rememberSaveable(item.key) { mutableStateOf(false) }
    // 明细点开、收起时这一行不动，收起留下的空白照规矩收（[Pinner]；没有过渡，一下换过去）
    val pin = rememberPinTarget()
    // 被打断的最新一轮、后台还有在跑的：「已中断 · 后台仍有 N 个任务在运行」，后一段点了开后台面板（miyu-web said.js `interrupted_jobs`）
    val jobs = LocalJobs.current
    val still = jobs?.takeIf { item.outcome == TurnOutcome.Cancelled && it.running > 0 && it.lastFooter == item.key }
    val stillText = still?.let { stringResource(R.string.interrupted_jobs, it.running) }
    val raw = (footerParts(item, stringResource(R.string.interrupted)) ?: emptyList()) + listOfNotNull(stillText)
    // 用量那一格照核心写的原样（「13.9k(C68%)」，同终端 `done_row`；项目主人 2026-12-05：拆成「缓存命中 68%」没必要）
    val parts = raw
    val redo = redoHere(item)
    // 复制、重做那一排（[ActionsBeside] 先量它实际多宽、多高，字照它留地方）
    val actions: @Composable () -> Unit = { FooterActions(item, redo) }
    // 字照这一排最多会有的按钮留宽：复制（有回答的）加重做（只有最新一轮有，别的轮也照它留，见 [ActionsBeside]）
    val widest = ACTION_W * ((if (item.answer.isNotEmpty()) 1 else 0) + 1)
    val density = LocalDensity.current
    Column(modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 6.dp)) {
        // 出错的一轮没有脚注那一行（照终端）：复制、重做接在原因那一行后面（miyu-web 出错的一轮收尾那一行同样带按钮）
        val small = with(density) { SmallStyle.lineHeight.toDp() }
        when (val o = item.outcome) {
            TurnOutcome.Done -> Unit
            TurnOutcome.Cancelled -> Unit
            TurnOutcome.StepLimit -> Outcome(stringResource(R.string.step_limit), c.warn)
            TurnOutcome.CoreExited -> Outcome(stringResource(R.string.core_exited_turn), c.error)
            is TurnOutcome.Failed -> {
                val why = when (AttachProblem.of(o.message, o.errorClass)) {
                    AttachProblem.TOO_BIG -> LocalPictureLimits.current.let {
                        stringResource(R.string.attach_core_too_big, AttachRules.megabytes(it.maxBytes), it.maxSide)
                    }
                    AttachProblem.NOT_IMAGE -> stringResource(R.string.attach_core_not_image)
                    AttachProblem.UNREADABLE -> stringResource(R.string.attach_core_unreadable)
                    null -> stringResource(R.string.failed, o.message)
                }
                if (parts.isEmpty()) {
                    ActionsBeside(actions, small, OUTCOME_PAD + small / 2, Modifier.fillMaxWidth(), widest) { reserve, _ ->
                        Outcome(why, c.error, with(density) { reserve.toDp() })
                    }
                } else {
                    Outcome(why, c.error)
                }
                // 没有可用的模型（没有默认模型时没换就发话）：最新一轮下面给一步去换模型、去添加供应商（照终端「请用 /model 换一个」）
                LocalModelFix.current?.takeIf { it.lastFooter == item.key && NoModelFix.applies(o) }?.let { ModelFixLink(it) }
            }
        }
        if (parts.isEmpty()) return@Column
        val lineHeight = with(density) { FooterStyle.lineHeight.toDp() }
        val details = stringResource(R.string.turn_details)
        val model = (item.usage?.model ?: item.model)?.let { parts.indexOf(it) } ?: -1
        ActionsBeside(actions, lineHeight, FOOTER_PAD + lineHeight / 2, Modifier.fillMaxWidth(), widest) { reserve, beside ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = item.usage != null, onClickLabel = details) {
                        pin.pin(null)
                        open = !open
                    }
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
                FooterLines(parts, model, reserve, beside, Modifier.weight(1f), link = stillText?.let { t -> t to { MotionTrace.tap("footer jobs"); still.open(null, null) } })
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

/** 照可用的宽度排（[footerRows]）；按钮盖住的最后 [beside] 行给按钮留出 [buttonPx]（[ActionsBeside] 量的）。 */
@Composable
private fun FooterLines(parts: List<String>, model: Int, buttonPx: Int, beside: Int, modifier: Modifier = Modifier, link: Pair<String, () -> Unit>? = null) {
    val measurer = rememberTextMeasurer()
    val dot = rememberDotStyle(FooterStyle)
    val slot = rememberLineSlot(FooterStyle)
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val lines = remember(parts, model, room, buttonPx, beside, measurer, dot) {
            footerRows(parts, model, room, buttonPx, measure = {
                measurer.measure(dotted(it, dot), FooterStyle, maxLines = 1, softWrap = false).size.width
            }, beside = beside).lines
        }
        Column {
            for (l in lines) {
                val text = dotted(l, dot)
                // 能点的那一段（「后台仍有 N 个任务在运行」）照它在画出来的字里的位置找（「 · 」换成了画的点，不照原来的字数）
                val at = link?.let { text.text.indexOf(it.first) } ?: -1
                // 每一行放进定死的格子（[onLine]）：模型名、标题里有要换字体的字时这一行不变高（docs/02 第四节）
                if (link != null && at >= 0) {
                    LinkedLine(text, at, link.first.length, LocalLm.current.accent, LocalLm.current.faint, FooterStyle, link.second, Modifier.onLine(slot))
                } else {
                    Text(
                        text,
                        color = LocalLm.current.faint,
                        style = FooterStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.onLine(slot),
                    )
                }
            }
        }
    }
}

@Composable
private fun Outcome(text: String, color: Color, end: Dp = 0.dp) {
    SelectionContainer {
        Text(text, color = color, style = SmallStyle, modifier = Modifier.padding(top = OUTCOME_PAD, bottom = OUTCOME_PAD, end = end))
    }
}

private val OUTCOME_PAD = 2.dp

/** 这一行的字：普通字体，比正文小一号以上。 */
val FooterStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/** 这一行上下各留多少（点得到的地方大一点）。 */
private val FOOTER_PAD = 4.dp
