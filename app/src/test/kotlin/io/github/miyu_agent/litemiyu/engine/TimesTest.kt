package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 核心给的时刻（会话列表的 updatedAt）。 */
class TimesTest {
    @Test
    fun readsWhatTheCoreWrites() {
        assertEquals(1796233347000L, Times.parse("2026-12-02T17:42:27Z"))
        assertEquals(1796233347000L, Times.parse("2026-12-02T17:42:27.21Z"))
        assertEquals(1796233347000L, Times.parse("2026-12-03T01:42:27.123456+08:00"))
        assertEquals(1796233347000L, Times.parse("2026-12-02T12:42:27-05:00"))
    }

    @Test
    fun badTextIsNull() {
        assertNull(Times.parse(null))
        assertNull(Times.parse(""))
        assertNull(Times.parse("2026-12-02 17:42:27Z"))
        assertNull(Times.parse("2026-13-02T17:42:27Z"))
        assertNull(Times.parse("2026-12-02T17:42:27"))
        assertNull(Times.parse("2026-12-02T17:42:27+8"))
    }
}
