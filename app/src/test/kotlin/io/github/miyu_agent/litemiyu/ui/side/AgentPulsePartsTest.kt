package io.github.miyu_agent.litemiyu.ui.side

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun unreadAloneHasNoLeadingDot() {
        val p = AgentPulseParts.of(null, "1 条消息没读到")
        assertNull(p.label)
        assertEquals("1 条消息没读到", p.rest)
    }
}
