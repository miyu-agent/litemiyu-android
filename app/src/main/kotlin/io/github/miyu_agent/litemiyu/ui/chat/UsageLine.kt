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
 * 再收缓存命中率；模型名放不下时从前面省略、留住尾巴，再去掉供应商（[statusFit]）。LiteMiyu 没有权限级别，不显示。
 */
@Composable
fun StatusLine(s: StatusFacts, onModel: () -> Unit, onUsage: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val option = s.model
    val cell = s.cell
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val choices = usageText(cell, s.replaying, c)
    val hasRight = !cell.isEmpty || s.replaying
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val room = constraints.maxWidth
        // 左右两边各自的内边距（各 12dp 两侧）和圆环占的宽度不在字里，先从可用的宽度里扣掉。
        val fit = remember(option?.name, option?.description, s.effort, choices, cell.ring != null, hasRight, room, measurer, c) {
            val pad = with(density) { 24.dp.roundToPx() }
            val ring = with(density) { (if (cell.ring != null) 14.dp + 6.dp else 0.dp).roundToPx() }
            val rightWidths = if (!hasRight) listOf(0) else choices.ifEmpty { listOf(AnnotatedString("")) }.map {
                pad + ring + if (it.isEmpty()) 0 else measurer.measure(it, FooterStyle, maxLines = 1, softWrap = false).size.width
            }
            statusFit(option?.name.orEmpty(), option?.description, s.effort?.takeIf { it != "default" }, rightWidths, room - pad) { n, p, e ->
                measurer.measure(modelText(n, p, e, c), FooterStyle, maxLines = 1, softWrap = false).size.width
            }
        }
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
                // 模型名在前、供应商和思考程度暗一点跟在后面；放不下时照 [statusFit] 从前面省略模型名、留住尾巴，再去掉供应商。
                Text(
                    remember(fit, c) { modelText(fit.name, fit.provider, fit.effort, c) },
                    style = FooterStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            if (hasRight) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clickable(enabled = s.hasSession, onClickLabel = stringResource(R.string.session_usage_open), onClick = onUsage)
                        .testTag("usage")
                        .padding(horizontal = 12.dp),
                ) {
                    cell.ring?.let { UsageRing(it, Modifier.size(14.dp)) }
                    val text = choices.getOrNull(fit.right)
                    if (text != null && text.isNotEmpty()) {
                        if (cell.ring != null) Spacer(Modifier.width(6.dp))
                        Text(text, color = c.dim, style = FooterStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** 左边的字：模型名（正文色、中等粗细），后面暗一点跟着「· 供应商 · 思考程度」。量字宽和显示用同一份。 */
private fun modelText(name: String, provider: String?, effort: String?, c: LmColors): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.Medium)) { append(name) }
    val extra = listOfNotNull(provider, effort)
    if (extra.isNotEmpty()) withStyle(SpanStyle(color = c.dim)) { append(SEP + extra.joinToString(SEP)) }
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
                    if (k > 0) append(SEP)
                    if (p == state) withStyle(SpanStyle(color = c.error)) { append(p) } else append(p)
                }
            }
        }.filter { it.isNotEmpty() }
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
