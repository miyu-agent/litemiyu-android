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
    fun grandchildrenHangUnderTheirParentByParent() {
        // 核心 jobs = 2：子代理 j1 派了 j1.1（子代理）、j1.2（后台命令）；j1.1 又派了 j1.1.1（后台命令）
        val tree = SideTasks.tree(
            "主会话🙂",
            list(
                job("j1", JobState.RUNNING, JobKind.AGENT),
                job("j1.1", JobState.RUNNING, JobKind.AGENT).copy(parent = "j1"),
                job("j1.1.1", JobState.RUNNING).copy(parent = "j1.1"),
                job("j1.2", JobState.DONE).copy(parent = "j1"),
                job("j2", JobState.RUNNING),
            ),
        )
        assertEquals(listOf("j2", "j1"), tree.map { it.job.job })
        val j1 = tree[1]
        // 每一层在跑的在前、结束的在后
        assertEquals(listOf("j1.1", "j1.2"), j1.kids.map { it.job.job })
        assertEquals(listOf("j1.1.1"), j1.kids[0].kids.map { it.job.job })
        // 停孙辈也照主会话停（方法的 sessionId 是父会话的）
        assertEquals("主会话🙂:j1.1.1", j1.kids[0].kids[0].key)
        // 连孙辈在跑的几个：j1、j1.1、j1.1.1、j2
        assertEquals(4, SideTasks.runningOf(tree))
        val rows = SideTasks.rows(tree).map { it as SideTasks.Row.Task }
        assertEquals(listOf("j2", "j1", "j1.1", "j1.1.1", "j1.2"), rows.map { it.node.job.job })
        assertEquals(listOf(0, 0, 1, 2, 1), rows.map { it.depth })
        // j1.1 后面还有弟弟 j1.2：j1.1.1 那一行第 1 层那一列穿竖线
        assertEquals(listOf(false, true), rows[3].guides)
        assertEquals(listOf(false, true), rows.map { it.last }.let { listOf(it[2], it[4]) })
        // 全部停止停 j2、j1（j1 下面的跟着停）
        assertEquals(listOf("j2", "j1"), SideTasks.stoppable(tree).map { it.job.job })
    }

    @Test
    fun aDoneAgentWithARunningGrandchildStaysOnTopAndOrphansAreNotLost() {
        val tree = SideTasks.tree(
            "s",
            list(job("j1", JobState.DONE, JobKind.AGENT), job("j1.1", JobState.RUNNING).copy(parent = "j1"), job("j3.1", JobState.DONE).copy(parent = "j3")),
        )
        // j1 做完了、它起的 j1.1 还在跑：不收进「已完成」（miyu-web settled）；j3.1 的上一级不在列表里，挂在最上面
        val rows = SideTasks.rows(tree)
        assertEquals("j1", (rows[0] as SideTasks.Row.Task).node.job.job)
        assertEquals("j1.1", (rows[1] as SideTasks.Row.Task).node.job.job)
        assertEquals(SideTasks.Row.Done(1, open = false), rows[2])
        // 旧的核心（没有 parent）：一层
        val old = SideTasks.tree("s", list(job("j1", JobState.RUNNING, JobKind.AGENT), job("j2", JobState.RUNNING)))
        assertTrue(old.all { it.kids.isEmpty() })
        assertEquals(2, SideTasks.runningOf(old))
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
