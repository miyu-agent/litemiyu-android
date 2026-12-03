package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 一轮的用量（带 `turn` 的 usage_update）归到哪一轮：核心 42127e6 起它在 session/prompt 的回答之后到，归到刚拿到回答的那一轮；
 * 排着队的下一轮这时可能已经开始了（B-6）。
 */
class TranscriptUsageTest {
    private var now = 0L
    private val t = Transcript { now }

    private fun usage(parts: List<String>) = TurnUsage(parts, null, "fake/m1", null, null, null, null, null, null)

    private fun footers() = t.snapshot().filterIsInstance<ChatItem.Footer>()

    @Test
    fun theUsageAfterTheAnswerGoesToTheTurnThatJustEnded() {
        t.userMessage("一", live = true)
        t.messageChunk("好")
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        t.turnUsage(usage(listOf("12:48", "fake/m1", "3.1s")))
        assertEquals(listOf("12:48", "fake/m1", "3.1s"), footers().single().usage!!.parts)
    }

    @Test
    fun evenWhenTheNextQueuedTurnHasAlreadyStarted() {
        t.userMessage("一", live = true)
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        // 排着的下一句先发出去了，上一轮的用量才到。
        t.userMessage("二", live = true)
        t.turnUsage(usage(listOf("第一轮")))
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        t.turnUsage(usage(listOf("第二轮")))
        assertEquals(listOf(listOf("第一轮"), listOf("第二轮")), footers().map { it.usage!!.parts })
    }

    @Test
    fun anOlderCoreThatSendsItBeforeTheEndStillWorks() {
        t.userMessage("一", live = true)
        t.turnUsage(usage(listOf("早到的")))
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        assertEquals(listOf("早到的"), footers().single().usage!!.parts)
        // 这一轮已经有了用量：下一轮开始以后再来的一条算下一轮的（先记着，结束时放进去），不覆盖上一轮。
        t.userMessage("二", live = true)
        t.turnUsage(usage(listOf("第二轮")))
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        assertEquals(listOf(listOf("早到的"), listOf("第二轮")), footers().map { it.usage!!.parts })
    }
}
