package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 时间线上用时的写法（照 miyu-web lib/format.js）。 */
class TlTimeTest {
    @Test
    fun toolDurations() {
        assertEquals("1 ms", TlTime.tool(0))
        assertEquals("534 ms", TlTime.tool(534))
        assertEquals("1.5 s", TlTime.tool(1_450))
        assertEquals("12 s", TlTime.tool(12_400))
    }

    @Test
    fun runningClocks() {
        assertEquals("0s", TlTime.secs(999))
        assertEquals("12s", TlTime.secs(12_900))
        assertEquals("59s", TlTime.job(59_999))
        assertEquals("3m 05s", TlTime.job(185_000))
        assertEquals("1h 02m", TlTime.job(3_720_000))
        assertEquals("2.3s", TlTime.thought(2_300))
    }
}
