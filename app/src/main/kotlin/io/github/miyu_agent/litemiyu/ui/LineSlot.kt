package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.isSpecified
import kotlin.math.roundToInt

/**
 * 只有一行的字的格子（docs/02 第四节「一行的字不跟着字的内容上下动」）：高 [height] 像素，基线在格子顶上往下 [baseline] 像素。
 *
 * 为什么要它：Android 排一行字时，这一行的上下伸量（ascent、descent）照这一行里实际用到的所有字体取大的（Compose 开着
 * 「用回退字体的行距」），行高定死时基线在行里的位置照这一行的伸量按比例摆。一行里出现一个要换字体才画得出的字（λ⁴、∝、表情、
 * 全角字母……），这一行的伸量变了，基线跟着挪，主字体的字就上下跳（真机上一跳 4 像素，帮手九十一）；照基线对齐的一排里一段的基线
 * 一挪，整排跟着挪。这里的做法：基线的位置不看这一段实际有什么字，照这一行的样式拿系统正文字体（拉丁字母和汉字，[REFERENCE]）
 * 量一次定下来，每一段字排好以后挪到让它自己的基线落在这个位置上；格子的高度也定死。
 */
@Immutable
class LineSlot(val height: Int, val baseline: Int) {
    /** 一段字自己的基线在 [childBaseline]、高 [childHeight]，放进高 [boxHeight] 的格子里时往下挪多少（格子比定的高时字竖着居中）。 */
    fun offset(childBaseline: Int, boxHeight: Int = height): Int = (boxHeight - height) / 2 + baseline - childBaseline

    override fun equals(other: Any?) = other is LineSlot && other.height == height && other.baseline == baseline
    override fun hashCode() = height * 31 + baseline

    companion object {
        /** 定基线用的字：拉丁字母（带上伸、下伸的 A、g）和一个汉字，系统正文字体的两半都在里面。 */
        const val REFERENCE = "Ag中"

        /** 参照的字自然的高 [natural]、基线 [naturalBaseline]，样式写的行高 [lineHeight]（没写是 0）定出来的格子。 */
        fun of(natural: Int, naturalBaseline: Int, lineHeight: Int): LineSlot {
            if (lineHeight <= natural || natural <= 0) return LineSlot(natural, naturalBaseline)
            val above = ((lineHeight - natural).toLong() * naturalBaseline / natural).toInt()
            return LineSlot(lineHeight, naturalBaseline + above)
        }
    }
}

/**
 * [style] 这一行的格子：照 [LineSlot.REFERENCE] 量一次（样式、密度、字体缩放变了重量）。高是「样式写的行高」和「参照的字自然的高」
 * 里大的那个（汉字放得下，也不比原来设计的行矮）；比自然的高多出来的那截照参照的字上下伸量的比例分到上下（同 Compose 默认的
 * `LineHeightStyle.Alignment.Proportional`），基线跟着往下挪上面分到的那截。
 */
@Composable
fun rememberLineSlot(style: TextStyle): LineSlot {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    return remember(style, density.density, density.fontScale, dir) {
        val r = measurer.measure(LineSlot.REFERENCE, style, maxLines = 1, softWrap = false, density = density, layoutDirection = dir)
        val lineHeight = if (style.lineHeight.isSpecified) with(density) { style.lineHeight.toPx() }.roundToInt() else 0
        LineSlot.of(r.size.height, r.firstBaseline.roundToInt(), lineHeight)
    }
}

/**
 * 把一段只有一行的字放进 [slot]：这一段的高度定死成格子的高，它自己的基线落在格子的基线上（不管这一段里有没有回退字体的字）；
 * 对外报的基线（[FirstBaseline]、[LastBaseline]）也是格子的，照基线对齐的一排里各段对得齐、不跟着字变。宽照这一段自己的。
 */
fun Modifier.onLine(slot: LineSlot): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val own = p[FirstBaseline]
    val h = slot.height.coerceIn(c.minHeight, c.maxHeight)
    val dy = if (own == AlignmentLine.Unspecified) (h - p.height) / 2 else slot.offset(own, h)
    val line = (h - slot.height) / 2 + slot.baseline
    layout(p.width, h, mapOf(FirstBaseline to line, LastBaseline to line)) { p.placeRelative(0, dy) }
}
