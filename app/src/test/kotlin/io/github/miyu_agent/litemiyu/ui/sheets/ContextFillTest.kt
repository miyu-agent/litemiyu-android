package io.github.miyu_agent.litemiyu.ui.sheets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 上下文进度条的比例（[ContextFill]）。 */
class ContextFillTest {
    @Test
    fun fillIsUsedOverWindowClamped() {
        assertEquals(0.25f, ContextFill.of(32_000, 128_000), 1e-6f)
        assertEquals(1f, ContextFill.of(200_000, 128_000), 0f)
        assertEquals(0f, ContextFill.of(5_000, 0), 0f)
    }

    @Test
    fun compactionLineIsAFraction() {
        assertEquals(0.8f, ContextFill.line(80)!!, 1e-6f)
        assertNull(ContextFill.line(null))
        assertNull(ContextFill.line(0))
    }
}
