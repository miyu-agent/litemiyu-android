package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.UsageCell
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框下面的状态行（docs/02 第七节第 3 条，照 miyu-web 输入框下面那一行的布局）：左边模型名（点了换模型、思考程度）；
 * 右边一个小圆环 · 累计 token（缓存命中率）· 花费（点了打开「这个会话」）。右边总留着圆环和累计，放不下时先收花费、
 * 再收缓存命中率；模型名放不下时截断。LiteMiyu 没有权限级别，不显示。
 */
@Composable
fun StatusLine(s: StatusFacts, onModel: () -> Unit, onUsage: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val option = s.model
    val cell = s.cell
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val rightMax = maxWidth * 0.62f
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clickable(enabled = option != null, onClickLabel = stringResource(R.string.choose_model), onClick = onModel)
                    .testTag("model")
                    .padding(horizontal = 12.dp),
            ) {
                // 模型名在前、供应商和思考程度暗一点跟在后面；放不下时从末尾截，先截掉的是后面的。
                val extra = listOfNotNull(option?.description, s.effort?.takeIf { it != "default" })
                Text(
                    remember(option?.name, extra, c) {
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.Medium)) { append(option?.name.orEmpty()) }
                            if (extra.isNotEmpty()) withStyle(SpanStyle(color = c.dim)) { append(" · " + extra.joinToString(" · ")) }
                        }
                    },
                    style = FooterStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!cell.isEmpty || s.replaying) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .widthIn(max = rightMax)
                        .heightIn(min = 44.dp)
                        .clickable(enabled = s.hasSession, onClickLabel = stringResource(R.string.session_usage_open), onClick = onUsage)
                        .testTag("usage")
                        .padding(horizontal = 12.dp),
                ) {
                    cell.ring?.let { UsageRing(it, Modifier.size(14.dp)) }
                    val text = usageText(cell, s.replaying, c)
                    if (text.isNotEmpty()) {
                        if (cell.ring != null) Spacer(Modifier.width(6.dp))
                        FittedText(text, rightMax - 50.dp, c)
                    }
                }
            }
        }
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

/** 右边的字：卡住的先写是哪一种（错误色），再接核心写好的几段；旧的核心只有花费。 */
@Composable
private fun usageText(cell: UsageCell, replaying: Boolean, c: LmColors): List<AnnotatedString> {
    val state = when (cell.state) {
        null -> null
        ContextState.COMPACTING -> stringResource(R.string.compacting)
        ContextState.OVER -> stringResource(R.string.usage_over)
        ContextState.FAILED, ContextState.OTHER -> stringResource(R.string.usage_failed)
    }
    val replay = if (replaying) stringResource(R.string.replaying) else null
    return remember(cell, state, replay, c) {
        cell.fits().map { parts ->
            buildAnnotatedString {
                val all = listOfNotNull(replay) + listOfNotNull(state) + parts +
                    listOfNotNull(cell.legacyCost?.let { Format.money(it.amount, it.currency) })
                for ((k, p) in all.withIndex()) {
                    if (k > 0) append(" · ")
                    if (p == state) withStyle(SpanStyle(color = c.error)) { append(p) } else append(p)
                }
            }
        }.filter { it.isNotEmpty() }
    }
}

/** 照可用的宽度挑第一种放得下的（[UsageCell.fits] 的先后）。 */
@Composable
private fun FittedText(choices: List<AnnotatedString>, room: Dp, c: LmColors) {
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { room.roundToPx() }
    val pick = remember(choices, px) {
        choices.firstOrNull { measurer.measure(it, FooterStyle, maxLines = 1).size.width <= px } ?: choices.last()
    }
    Text(
        pick,
        color = c.dim,
        style = FooterStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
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
