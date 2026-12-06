package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 点开、收起时钉到过渡走完（[PinHold]，docs/02 第十一节第 4 条）。时刻取自帮手一百在模拟器上量到的那一遍（h100 logs/trace-tl-b2-open-2）：
 * 点在 9393806 ms，展开的过渡第一帧在 9394268（卡了 460 ms），原来钉到 9394386 就完了，过渡还要走到约 9394650。
 */
class PinHoldTest {
    private val ms = 1_000_000L
    private val tail = 200 * ms

    @Test
    fun `点完卡了一下、过渡比点的那一刻晚开始：过渡还在走就接着钉`() {
        val until = 9393806 * ms + 580 * ms
        // 过了原来的时限、过渡还在走：挪到这一刻再加 200 ms
        assertEquals(9394406 * ms + tail, PinHold.until(9394406 * ms, until, until + 3000 * ms, moving = true, wasMoving = true, tail = tail))
    }

    @Test
    fun `过渡走完的那一帧还排着最后一截：上一次还在走的这一次也钉`() {
        val until = 9394500 * ms
        assertEquals(9394650 * ms + tail, PinHold.until(9394650 * ms, until, 9399000 * ms, moving = false, wasMoving = true, tail = tail))
    }

    @Test
    fun `过渡早走完了：不往后挪，到原来的时限为止`() {
        val until = 9394386 * ms
        assertEquals(until, PinHold.until(9394300 * ms, until, 9399000 * ms, moving = false, wasMoving = false, tail = tail))
    }

    @Test
    fun `过渡一直不走完（那一块离开了组合）：到兜底的时刻为止不再挪`() {
        val until = 9396000 * ms
        assertEquals(until, PinHold.until(9397000 * ms, until, 9396900 * ms, moving = true, wasMoving = true, tail = tail))
    }
}
