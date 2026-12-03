package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** 抽屉里列哪些会话：没说过话的不列、不算数；只有图的第一句（核心没有标题）照应用知道的列。 */
class ListedTest {
    private val said = SessionInfo("a", "/w", "看看工作目录里有什么🙂", null)
    private val empty = SessionInfo("b", "/w", null, null)
    private val leftover = SessionInfo("c", "/w", null, null)

    @Test
    fun sessionsNeverSpokenInAreNotListed() {
        assertEquals(listOf("a"), Listed.visible(listOf(empty, said, leftover), current = "b", currentSpoke = false, busy = emptySet()).map { it.sessionId })
    }

    @Test
    fun theCurrentSessionIsListedOnceSpokenInEvenWithoutATitle() {
        assertEquals(listOf("b", "a"), Listed.visible(listOf(empty, said), current = "b", currentSpoke = true, busy = emptySet()).map { it.sessionId })
    }

    @Test
    fun aRunningSessionWithoutATitleIsListed() {
        assertEquals(listOf("a", "c"), Listed.visible(listOf(said, leftover), current = "b", currentSpoke = false, busy = setOf("c")).map { it.sessionId })
    }

    @Test
    fun startGoesBackToTheLastSessionOnlyWhileItIsListed() {
        assertEquals("a", StartPick.back(listOf(empty, said), "a")?.sessionId)
        assertEquals(null, StartPick.back(listOf(empty, said), "gone"))
        assertEquals(null, StartPick.back(listOf(said), null))
        // 列表取不到：照编号试一次
        assertEquals("a", StartPick.back(null, "a")?.sessionId)
        assertEquals("b", StartPick.empty(listOf(said, empty, leftover), "/w")?.sessionId)
        assertEquals(null, StartPick.empty(listOf(said, empty), "/other"))
    }
}
