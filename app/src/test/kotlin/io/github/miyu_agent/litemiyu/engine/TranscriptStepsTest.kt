package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 时间线的容器：这一轮在跑时展开（turnRunning），这一轮结束时只换这一轮的时间线，别的行是同一个实例。 */
class TranscriptStepsTest {
    private var now = 0L
    private val t = Transcript { now }

    private fun tool(id: String) = Step(id, StepKind.COMMAND, "shell", "Run ls", "ls", null, null, StepStatus.RUNNING, "", emptyList(),
        null, now, null)

    @Test
    fun replayedStepsAreUntimedAndLiveOnesAreTimed() {
        // 载入时重放的一轮（live = false）：核心不带每一步的用时，思考和工具都标成没有用时；界面发起的一轮照常记。
        t.userMessage("载入的那一句 📎")
        t.thoughtChunk("先想想……")
        t.toolCall(tool("1/a"))
        t.toolUpdate("1/a", { it.copy(status = StepStatus.DONE, endedAt = now) }, { tool("1/a") })
        t.finishTurn(TurnOutcome.Done, null)
        val replayed = t.snapshot().filterIsInstance<ChatItem.Steps>().single().steps
        assertEquals(2, replayed.size)
        assertTrue(replayed.none { it.timed })
        t.userMessage("新的一句", live = true)
        t.thoughtChunk("想")
        t.toolCall(tool("2/b"))
        val live = t.snapshot().filterIsInstance<ChatItem.Steps>().last().steps
        assertTrue(live.all { it.timed })
    }

    @Test
    fun segmentsOfTheRunningTurnStayOpenUntilTheTurnEnds() {
        t.userMessage("一", live = true)
        t.toolCall(tool("1/a"))
        now += 100
        t.messageChunk("我先看看。")
        t.toolCall(tool("2/b"))
        val running = t.snapshot().filterIsInstance<ChatItem.Steps>()
        assertEquals(2, running.size)
        assertTrue(running.all { it.turnRunning })
        val answer = t.snapshot().filterIsInstance<ChatItem.Answer>().single()
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        val done = t.snapshot()
        assertTrue(done.filterIsInstance<ChatItem.Steps>().none { it.turnRunning })
        assertSame(answer, done.filterIsInstance<ChatItem.Answer>().single())
        // 下一轮的不受影响；上一轮的那几行不再变。
        val before = t.snapshot().filterIsInstance<ChatItem.Steps>()
        t.userMessage("二", live = true)
        t.toolCall(tool("3/c"))
        val after = t.snapshot().filterIsInstance<ChatItem.Steps>()
        assertSame(before[0], after[0])
        assertSame(before[1], after[1])
        assertTrue(after[2].turnRunning)
    }

    @Test
    fun replayedHistoryIsNeverRunning() {
        t.userMessage("旧的一句")
        t.toolCall(tool("1/a"))
        t.finishTurn(TurnOutcome.Done, null)
        assertTrue(t.snapshot().filterIsInstance<ChatItem.Steps>().none { it.turnRunning })
    }
}
