package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.StepLines
import kotlin.math.ceil

/**
 * 窥视下一拍要几个字（帮手一百一十一，docs/02 第八节第 1 条）：原来每一拍要末尾 160 个字、排一遍，放不下的左边那一大半是裁掉看不见的。
 * 这里照那一格的宽要：够填满它再多两个字宽（切的地方在格子左边两个字宽以外，看不见），按最窄的字（0.2 个字号宽：i、l、标点、空格
 * 约 0.22～0.28）估，所以平常的字都够；万一排出来不够宽、前面又还有字，下一拍加倍（最多 [StepLines.PEEK_CHARS]，同原来）。
 * 格子的宽变了（转屏、字体、这一行别的字变长）时照新的宽重估。
 */
object PeekFit {
    /** 最窄的字大约几个字号宽。 */
    const val MIN_ADVANCE = 0.2f

    /**
     * [chars] 是这一拍要的个数，[max] 是这一格最多多宽、[lastMax] 是上一次的（第一次是 -1），[width] 是这一拍的字排出来多宽，
     * [cut] 是前面还有没要的字，[em] 是字号（像素）。交回下一拍要几个。
     */
    fun next(chars: Int, max: Int, lastMax: Int, width: Int, cut: Boolean, em: Float): Int {
        if (max <= 0 || em <= 0f) return chars
        val need = max + em * 2
        if (max != lastMax) return estimate(need, em)
        if (cut && width < need && chars < StepLines.PEEK_CHARS) return (chars * 2).coerceAtMost(StepLines.PEEK_CHARS)
        return chars
    }

    /** 宽 [need] 像素至少要几个字。 */
    fun estimate(need: Float, em: Float): Int = (ceil(need / (em * MIN_ADVANCE)).toInt() + 1).coerceIn(1, StepLines.PEEK_CHARS)
}
