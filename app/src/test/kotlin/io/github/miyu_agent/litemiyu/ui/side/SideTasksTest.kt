package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.JobState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 右侧边栏「后台任务」那张卡（[SideTasks]）：照 miyu-web 仪表盘 `model.js` 的 `taskTree`、`rowsOf`、`badgeOf`、`stoppable` 和 `lib/jobs.js`。 */
class SideTasksTest {
    private fun job(id: String, state: JobState, kind: JobKind = JobKind.COMMAND, title: String = "睡三十秒😴 $id") =
        Job(id, kind, title, "sleep 30; echo 完成🎉", state, null, null, null, 1_000, null, 0, "")

    private fun list(vararg jobs: Job) = JobList(jobs.count { it.running && it.kind == JobKind.COMMAND }, jobs.count { it.running && it.kind == JobKind.AGENT }, jobs.toList(), 0)

    @Test
    fun runningFirstThenEndedEachNewestFirst() {
        val tree = SideTasks.tree(
            "主会话🙂",
            list(job("j1", JobState.DONE), job("j2", JobState.RUNNING), job("j10", JobState.RUNNING, JobKind.AGENT), job("j9", JobState.FAILED), job("j3", JobState.STOPPED)),
        )
        assertEquals(listOf("j10", "j2", "j9", "j3", "j1"), tree.map { it.job.job })
        assertEquals("主会话🙂:j10", tree.first().key)
    }

    @Test
    fun jobIdsCompareByTheirParts() {
        assertTrue(SideTasks.compareJobs("j2", "j10") < 0)
        assertTrue(SideTasks.compareJobs("j2", "j2.1") < 0)
        assertTrue(SideTasks.compareJobs("j2.9", "j10") < 0)
        assertEquals(0, SideTasks.compareJobs("j3", "j3"))
        // 不是 j 数.数 的（场所会话的支线编号）照字比
        assertTrue(SideTasks.compareJobs("abc", "abd") < 0)
    }

    @Test
    fun endedTopLevelFoldIntoDoneAndOpenOnDemand() {
        val tree = SideTasks.tree("s", list(job("j1", JobState.DONE), job("j2", JobState.RUNNING), job("j3", JobState.FAILED)))
        val folded = SideTasks.rows(tree)
        assertEquals(2, folded.size)
        assertEquals("j2", (folded[0] as SideTasks.Row.Task).node.job.job)
        assertEquals(SideTasks.Row.Done(2, open = false), folded[1])
        val open = SideTasks.rows(tree, doneOpen = true)
        assertEquals(SideTasks.Row.Done(2, open = true), open[1])
        assertEquals(listOf("j3", "j1"), open.drop(2).map { (it as SideTasks.Row.Task).node.job.job })
        // 全都在跑：没有「已完成」那一行
        assertTrue(SideTasks.rows(SideTasks.tree("s", list(job("j1", JobState.RUNNING)))).none { it is SideTasks.Row.Done })
    }

    @Test
    fun anAgentWithALiveChildStaysOnTopAndManySiblingsFold() {
        // 核心现在不给孙辈；照 miyu-web 的规矩造一棵：做完的子代理下面还有在跑的命令，不收进「已完成」；兄弟多于 3 个只露 2 个
        val kids = (1..5).map { SideTasks.Node(job("j1.$it", if (it == 4) JobState.RUNNING else JobState.DONE), "子会话") }
        val agent = SideTasks.Node(job("j1", JobState.DONE, JobKind.AGENT, "查测试🧪"), "主", kids)
        assertFalse(SideTasks.settled(agent))
        val rows = SideTasks.rows(listOf(agent))
        assertEquals(4, rows.size)
        val top = rows[0] as SideTasks.Row.Task
        assertTrue(top.hasKids && top.open)
        assertEquals(1, (rows[1] as SideTasks.Row.Task).depth)
        val more = rows[3] as SideTasks.Row.More
        assertEquals(3, more.count)
        assertTrue(more.running)
        // 展开了全露、最后「收起」；人收起了那一行的子任务不露
        val all = SideTasks.rows(listOf(agent), expanded = setOf(agent.key))
        assertEquals(7, all.size)
        assertTrue(all.last() is SideTasks.Row.Less)
        assertEquals(1, SideTasks.rows(listOf(agent), collapsed = setOf(agent.key)).size)
        // 全部停止：停子代理连它派的一起停，在跑的孩子在做完的子代理下面的单停
        assertEquals(listOf("j1.4"), SideTasks.stoppable(listOf(agent)).map { it.job.job })
    }

    @Test
    fun theToggleSpinsOnlyWhenClosedWithSomethingRunning() {
        assertEquals(SideTasks.Badge.RUNNING, SideTasks.badge(2, open = false))
        assertNull(SideTasks.badge(2, open = true))
        assertNull(SideTasks.badge(0, open = false))
    }
}
