package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.StepLines
import org.junit.Assert.assertEquals
import org.junit.Test

/** 窥视下一拍要几个字（[PeekFit]）：照格子的宽估、不够时加倍、宽变了重估。 */
class PeekFitTest {
    private val em = 39f // 13sp、密度 3

    @Test
    fun theFirstMeasureEstimatesFromTheWidth() {
        // 600 像素的格子：要 600 + 两个字宽 = 678 像素，按 0.2 个字号宽一个字，约 88 个
        val n = PeekFit.next(StepLines.PEEK_CHARS, 600, -1, 5000, cut = true, em = em)
        assertEquals(PeekFit.estimate(678f, em), n)
        assertEquals(88, n)
    }

    @Test
    fun tooNarrowDoublesUpToTheOldLimit() {
        // 排出来只有 500 像素宽、前面还有字（一串很窄的字）：下一拍加倍
        assertEquals(176.coerceAtMost(StepLines.PEEK_CHARS), PeekFit.next(88, 600, 600, 500, cut = true, em = em))
        // 到顶了不再加
        assertEquals(StepLines.PEEK_CHARS, PeekFit.next(StepLines.PEEK_CHARS, 600, 600, 500, cut = true, em = em))
        // 整段本来就短（前面没有了）：不加
        assertEquals(88, PeekFit.next(88, 600, 600, 300, cut = false, em = em))
        // 够宽：不变（汉字多、宽出很多也不变，免得下一拍不够）
        assertEquals(88, PeekFit.next(88, 600, 600, 3400, cut = true, em = em))
    }

    @Test
    fun aNewWidthIsEstimatedAgain() {
        // 转屏：格子变宽，照新的宽估
        assertEquals(PeekFit.estimate(1500f + 78f, em), PeekFit.next(88, 1500, 600, 3400, cut = true, em = em))
        // 很宽的屏：封顶 160，同原来
        assertEquals(StepLines.PEEK_CHARS, PeekFit.next(88, 5000, 600, 3400, cut = true, em = em))
        // 还没量出宽：不动
        assertEquals(88, PeekFit.next(88, 0, -1, 0, cut = true, em = em))
    }
}
