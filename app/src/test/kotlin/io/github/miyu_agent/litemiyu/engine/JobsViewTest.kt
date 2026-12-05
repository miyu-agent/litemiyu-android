package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.JobState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 后台任务的界面要的几样（[JobsView]）：入口的字、一行的名字和结束时的那一句、用时、「全部停止」露不露。 */
class JobsViewTest {
    private fun job(
        id: String,
        state: JobState,
        start: Long,
        end: Long? = null,
        kind: JobKind = JobKind.COMMAND,
        command: String? = "sleep 30; echo 完成🎉",
        label: String = "",
        reason: String? = null,
    ) = Job(id, kind, "睡三十秒😴", command, state, reason, null, null, start, end, 0, label)

    @Test
    fun theEntryCountsCommandsAloneOrEverythingOnceASubagentRuns() {
        assertNull(JobsView.badge(JobList.EMPTY))
        assertEquals(JobsView.Badge(2, tasks = false), JobsView.badge(JobList(2, 0, emptyList(), 0)))
        assertEquals(JobsView.Badge(3, tasks = true), JobsView.badge(JobList(2, 1, emptyList(), 0)))
        assertEquals(JobsView.Badge(1, tasks = true), JobsView.badge(JobList(0, 1, emptyList(), 0)))
    }

    @Test
    fun headlineIsTheCommandsFirstLineOrTheTitle() {
        assertEquals("sleep 30; echo 完成🎉", JobsView.headline(job("j1", JobState.RUNNING, 0)))
        assertEquals("cd /很长的路径📁 && make …", JobsView.headline(job("j1", JobState.RUNNING, 0, command = "cd /很长的路径📁 && make\nmake install")))
        assertEquals("睡三十秒😴", JobsView.headline(job("j1", JobState.RUNNING, 0, command = null)))
        val fork = job("j2", JobState.RUNNING, 0, kind = JobKind.AGENT).copy(fork = true, title = "查测试🧪")
        assertEquals("⑂ 查测试🧪", JobsView.headline(fork))
    }

    @Test
    fun statusDropsTheTerminalParenthesesAndElapsedIsOneSource() {
        assertEquals("失败 · 退出码 3", JobsView.endedLabel(job("j1", JobState.FAILED, 0, label = "（失败 · 退出码 3）")))
        assertEquals("stopped: time limit", JobsView.endedLabel(job("j1", JobState.STOPPED, 0, label = " (stopped: time limit)")))
        assertEquals("5s", JobsView.clock(5_400))
        assertEquals("2m 05s", JobsView.clock(125_000))
        assertEquals("1h 02m 05s", JobsView.clock(3_725_000))
        // 用时：在跑的照开始的时刻走（子代理的状态行、侧边栏卡里那一行同一个数），结束的照核心算好的 tookMs，没有的照起止时刻
        assertEquals(2_000, JobsView.elapsedMs(job("j1", JobState.RUNNING, 1_000), 3_000))
        assertEquals(0, JobsView.elapsedMs(job("j1", JobState.RUNNING, 5_000), 3_000))
        assertEquals(700, JobsView.elapsedMs(job("j1", JobState.DONE, 100, 800).copy(tookMs = 700), 9_000))
        assertEquals(700, JobsView.elapsedMs(job("j1", JobState.DONE, 100, 800).copy(tookMs = null), 9_000))
    }

    @Test
    fun stopAllShowsWithTwoAliveCountingTheTurn() {
        val one = JobList(1, 0, emptyList(), 0)
        assertFalse(JobsView.stopAllShown(false, one))
        assertTrue(JobsView.stopAllShown(true, one))
        assertTrue(JobsView.stopAllShown(false, JobList(1, 1, emptyList(), 0)))
        assertFalse(JobsView.stopAllShown(true, JobList.EMPTY))
    }

    @Test
    fun aTruncatedTailDropsItsHalfFirstLine() {
        assertEquals("第3行🙂\n", JobsView.tail("行🙂\n第3行🙂\n", truncated = true))
        assertEquals("开始🚀\n", JobsView.tail("开始🚀\n", truncated = false))
    }
}
