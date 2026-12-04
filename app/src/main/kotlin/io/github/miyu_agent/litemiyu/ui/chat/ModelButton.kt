package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.engine.EffortOrder
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.sheets.effortName
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框第二行中间的模型（docs/02 第二十节）：模型编号的最后一段（正文色），后面暗一点「 · 思考程度」（有可选的思考程度、不是默认那一档时
 * 才写，[effort] 是那一档的名字），末尾一个朝下的小箭头；供应商名不写。点了开换模型的面板（思考程度也在那里）。放不下时照 [modelChip]：
 * 先省思考程度，再从末尾截。没有模型这一项（没配模型、还没开会话）时什么都不画。触摸范围至少 48dp 高。
 */
@Composable
fun ModelButton(option: SelectOption?, effort: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (option == null) return
    val c = LocalLm.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val label = stringResource(R.string.choose_model)
    BoxWithConstraints(modifier) {
        // 字能用的宽：减掉左右的内边距和箭头
        val room = constraints.maxWidth - with(density) { (PAD * 2 + ARROW + 2.dp).roundToPx() }
        val dot = rememberDotStyle(ChipStyle)
        // 量的时候整段照模型名的粗细量（宁宽勿窄），「·」照 [dot] 收窄，和画的一样
        val chip = remember(option.name, effort, room, measurer, dot) {
            modelChip(option.name, effort, room) { measurer.measure(dotted(it, dot), ChipStyle.copy(fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false).size.width }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = label, onClick = onClick)
                .testTag("model")
                .padding(horizontal = PAD),
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = c.text, fontWeight = FontWeight.Medium)) { append(chip.name) }
                    chip.effort?.let { withStyle(SpanStyle(color = c.dim)) { appendDotted(SEP + it, dot) } }
                },
                style = ChipStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            Icon(LmIcons.ChevronDown, null, tint = c.dim, modifier = Modifier.padding(start = 2.dp).size(ARROW))
        }
    }
}

/**
 * 模型那一格后面写的思考程度：这个模型有可选的思考程度、并且不是默认（「继承默认设置」）那一档时是那一档的名字（叫法同换模型面板里的
 * [effortName]），别的是 null。
 */
@Composable
internal fun effortLabel(s: OpenSession): String? {
    val e = s.effort ?: return null
    val o = e.options.firstOrNull { it.value == e.currentValue } ?: return null
    return if (o.value == EffortOrder.DEFAULT) null else effortName(o.value, o.name)
}

/** 模型那一格的字：比正文小一号（第二行是次要的信息），比下面那一行用量大。 */
private val ChipStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
private val PAD = 8.dp
private val ARROW = 16.dp
