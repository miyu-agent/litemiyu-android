package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 进行中的一段收着时那一行写哪一步（[headStep]，docs/02 第八节第 1 条，项目主人 2026-12-05 定）：还没做完的里最晚开始的；
 * 都做完了留着最晚做完的那一步（两步之间的空当不闪成空的）。
 */
class HeadStepTest {
    private var n = 0
    private fun step(kind: StepKind, tool: String?, status: StepStatus = StepStatus.DONE, start: Long = 0, end: Long? = 1000, text: String = "") =
        Step("s${n++}", kind, tool, "", null, null, null, status, text, emptyList(), null, start, end)

    @Test
    fun noStepsIsNothing() {
        assertEquals(-1, headStep(emptyList()))
    }

    @Test
    fun theThoughtBeingWrittenIsTheHead() {
        val steps = listOf(step(StepKind.COMMAND, "shell"), step(StepKind.THOUGHT, null, StepStatus.RUNNING, end = null, text = "想一想🤔"))
        assertEquals(1, headStep(steps))
    }

    @Test
    fun parallelToolsShowTheLatestStartedThatIsStillRunning() {
        val a = step(StepKind.COMMAND, "shell", StepStatus.RUNNING, start = 10, end = null)
        val b = step(StepKind.OTHER, "subagent", StepStatus.RUNNING, start = 20, end = null)
        val c = step(StepKind.OTHER, "subagent", StepStatus.RUNNING, start = 30, end = null)
        assertEquals(2, headStep(listOf(a, b, c)))
        // 最晚的做完了、别的还在跑：换成还在跑的里最晚开始的
        assertEquals(1, headStep(listOf(a, b, c.copy(status = StepStatus.DONE, endedAt = 40))))
        // 等确认的（PENDING）也算没做完
        assertEquals(0, headStep(listOf(a.copy(status = StepStatus.PENDING), b.copy(status = StepStatus.DONE, endedAt = 41), c.copy(status = StepStatus.DONE, endedAt = 40))))
    }

    @Test
    fun betweenStepsKeepsTheOneThatFinishedLast() {
        // 顺序做的：上一步做完、下一步还没来，留着上一步
        val read = step(StepKind.READ, "read", start = 0, end = 100)
        val run = step(StepKind.COMMAND, "shell", StepStatus.FAILED, start = 100, end = 900)
        assertEquals(1, headStep(listOf(read, run)))
        // 并行的：先开始的那一步最后才做完，留着它（屏幕上最后写的就是它）
        val a = step(StepKind.COMMAND, "shell", start = 10, end = 500)
        val b = step(StepKind.OTHER, "subagent", start = 20, end = 300)
        assertEquals(0, headStep(listOf(a, b)))
        // 同一刻做完的取后开始的
        assertEquals(1, headStep(listOf(a, b.copy(endedAt = 500))))
    }

    @Test
    fun aStepStillBeingPreparedCountsAsRunning() {
        val done = step(StepKind.THOUGHT, null, start = 0, end = 50, text = "先看看")
        val prep = step(StepKind.EDIT, "write", StepStatus.PENDING, start = 60, end = null).copy(preparing = true)
        assertEquals(1, headStep(listOf(done, prep)))
    }
}
