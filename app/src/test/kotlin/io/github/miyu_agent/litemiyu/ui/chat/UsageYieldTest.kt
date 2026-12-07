package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageYieldTest {
    @Test
    fun theLineShrinksAsItYields() {
        // 用量那一行 96 像素（32dp@480）：没让时整高，让一半剩一半，让尽了是 0
        assertEquals(96, YieldHeight.of(96, 0f))
        assertEquals(48, YieldHeight.of(96, 0.5f))
        assertEquals(0, YieldHeight.of(96, 1f))
    }

    @Test
    fun aValueOutsideTheRangeIsClamped() {
        assertEquals(96, YieldHeight.of(96, -0.3f))
        assertEquals(0, YieldHeight.of(96, 1.7f))
        assertEquals(0, YieldHeight.of(0, 0.4f))
    }
}
