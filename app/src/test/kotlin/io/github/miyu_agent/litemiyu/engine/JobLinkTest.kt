package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.JobState
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 时间线上放到后台的那一步配列表里的哪个任务（[JobLink]），和列表的解析（形状照真核心 3da0d17 的收发）。 */
class JobLinkTest {
    private val cmd = "echo 开始🚀; for i in 1 2 3; do echo 第\${i}行🙂; done; sleep 30; echo 完成🎉"

    private fun step(id: String, tool: String, at: Long, command: String? = null, description: String? = null) =
        Step(id, StepKind.COMMAND, tool, "", command, description, null, StepStatus.DONE, "", emptyList(), null, at - 5, at, background = true)

    private fun job(id: String, kind: JobKind, at: Long, command: String? = cmd, title: String = "睡三十秒😴") =
        Job(id, kind, title, if (kind == JobKind.COMMAND) command else null, JobState.RUNNING, null, null, null, at, null, 0, "（运行中 0s）")

    @Test
    fun theSameCommandSentThreeTimesPairsByTime() {
        val steps = listOf(step("2/call_s30", "shell", 1_000, cmd), step("18/call_s30", "shell", 42_000, cmd), step("35/call_s30", "shell", 55_000, cmd))
        val jobs = listOf(job("j1", JobKind.COMMAND, 1_000), job("j3", JobKind.COMMAND, 42_001), job("j5", JobKind.COMMAND, 55_002))
        assertEquals(mapOf("2/call_s30" to "j1", "18/call_s30" to "j3", "35/call_s30" to "j5"), JobLink.of(steps, jobs))
    }

    @Test
    fun subagentsPairByNameAndCommandsNeverPairWithAgents() {
        val steps = listOf(step("10/call_sub", "subagent", 2_000, description = "查测试🧪"), step("2/call", "shell", 2_000, "ls"))
        val jobs = listOf(job("j2", JobKind.AGENT, 2_000, title = "查测试🧪"), job("j9", JobKind.COMMAND, 2_000, command = "pwd"))
        assertEquals(mapOf("10/call_sub" to "j2"), JobLink.of(steps, jobs))
        assertNull(JobLink.jobOf("2/call", steps, jobs))
    }

    @Test
    fun aListFromTheCoreParsesEveryField() {
        val l = JobList.parse(
            json(
                """{"jobs":[{"command":"$cmd","endedAt":1796346668206,"exitCode":null,"job":"j1","kind":"command","label":"（超时已停止）",
                "reason":"timed_out","signal":9,"startedAt":1796346665054,"state":"stopped","title":"睡三十秒😴","tookMs":3152},
                {"activity":{"tools":["shell","read"],"working":true},"command":null,"endedAt":null,"exitCode":null,"fork":true,"job":"j2",
                "kind":"agent","label":"（运行中 0s）","reason":null,"session":"s-子","signal":null,"startedAt":1796346686033,"state":"running",
                "title":"查测试🧪","tookMs":0}],"omitted":3,"running":{"agents":1,"commands":0},"sessionId":"s"}""",
            ),
        )
        assertEquals(1, l.running)
        assertEquals(3, l.omitted)
        val (a, b) = l.jobs
        assertEquals(JobState.STOPPED, a.state)
        assertTrue(a.warned)
        assertEquals(9, a.signal)
        assertEquals(3152L, a.tookMs)
        assertEquals(JobKind.AGENT, b.kind)
        assertTrue(b.fork && b.working && b.running)
        assertEquals(listOf("shell", "read"), b.tools)
        assertFalse(b.warned)
    }
}
