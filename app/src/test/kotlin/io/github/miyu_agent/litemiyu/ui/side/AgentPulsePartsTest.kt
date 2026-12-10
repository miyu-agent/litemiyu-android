package io.github.miyu_agent.litemiyu.ui.side

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 右侧边栏子代理那一行下面那一行小字（帮手一百四十一）：位置一直留着、只有一行，放不下时只截「在等模型回答」那几个字，用时和几条没读到
 * 写全。这里守分段：哪一段能截、哪一段不截。
 */
class AgentPulsePartsTest {
    @Test
    fun nothingToSayLeavesTheLineEmpty() {
        val p = AgentPulseParts.of(null, null)
        assertNull(p.label)
        assertEquals("", p.rest)
    }

    @Test
    fun theTimeAndTheUnreadCountAreNeverInTheCuttablePart() {
        val p = AgentPulseParts.of("在等模型回答" to "1m 23s", "2 条消息没读到📨")
        assertEquals("在等模型回答", p.label)
        assertEquals(" · 1m 23s · 2 条消息没读到📨", p.rest)
        val only = AgentPulseParts.of("Waiting for the model" to "9s", null)
        assertEquals("Waiting for the model", only.label)
        assertEquals(" · 9s", only.rest)
    }

    /** 量宽：一个字算一格（表情也算一格），够不够只看格数。 */
    private val width: (String) -> Int = { it.codePointCount(0, it.length) }

    @Test
    fun theWholeLineIsKeptWhenItFits() {
        val full = AgentPulseParts.of("在等模型回答" to "7s", "1 条消息没读到📨")
        val short = AgentPulseParts.of("在等模型" to "7s", "1 条未读📨")
        assertEquals(full, AgentPulseParts.pick(full, short, room = width(full.whole), measure = width))
    }

    /** 帮手一百四十一报的：英文、字体 1.3 两样都有时「Waiting for the model」被截成「Wai…」。放不下整句就两样一起换短的。 */
    @Test
    fun bothPartsTurnShortWhenTheWholeLineDoesNotFit() {
        val full = AgentPulseParts.of("Waiting for the model" to "7s", "1 unread message")
        val short = AgentPulseParts.of("Waiting" to "7s", "1 unread")
        val room = width("Wai… · 7s · 1 unread message")
        val got = AgentPulseParts.pick(full, short, room, width)
        assertEquals("Waiting", got.label)
        assertEquals(" · 7s · 1 unread", got.rest)
        assertTrue(width(got.whole) <= room)
        // 还放不下的照旧只截打头那几个字（rest 不变）
        assertEquals(" · 7s · 1 unread", AgentPulseParts.pick(full, short, 5, width).rest)
    }

    @Test
    fun anEmptyLineStaysEmpty() {
        val none = AgentPulseParts.of(null, null)
        assertEquals(none, AgentPulseParts.pick(none, none, 0, width))
    }

    @Test
    fun unreadAloneHasNoLeadingDot() {
        val p = AgentPulseParts.of(null, "1 条消息没读到")
        assertNull(p.label)
        assertEquals("1 条消息没读到", p.rest)
    }
}
