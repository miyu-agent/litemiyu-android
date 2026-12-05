package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 子代理的状态行列哪几个、画哪几个、右边那一格（[AgentRows]）。列法照终端 `jobs.rs` 的 `listed`，画哪几个照项目主人 2026-12-06 定的
 * 最多两个（终端 `ui/agents/window.rs` 从头画起、正在看的总在里面）；列表项照帮手六十存下的真核心的通知（`h60/walk/transcript-a.txt` 第 28 行）。
 */
class AgentRowsTest {
    private fun job(id: String, state: String = "running", tokens: Int = 1220, title: String = "长任务🐢") = Job.parse(json(
        """{"activity":{"doing":"tool","tokens":$tokens,"tool":{"name":"shell","subject":"sleep 3; echo 子任务完成✅"},"tools":["shell"],"working":true},
           "command":null,"endedAt":${if (state == "running") "null" else "1796375615000"},"exitCode":null,"fork":false,"job":"$id","kind":"agent",
           "label":"（运行中 5s）","reason":null,"session":"01a24054-6594-73be-9d7b-349fbe42803a","signal":null,"startedAt":1796375602586,"state":"$state",
           "status":"执行命令 · sleep 3; echo 子任务完成✅","title":"$title","tookMs":5010}""",
    ))!!

    private val cmd = Job.parse(json("""{"job":"j9","kind":"command","title":"睡三十秒😴","command":"sleep 30","state":"running","label":"（运行中 2s）","startedAt":1}"""))!!

    @Test
    fun theCoreStatusAndTokensAreRead() {
        val j = job("j1")
        assertEquals("执行命令 · sleep 3; echo 子任务完成✅", j.status)
        assertEquals(1220L, j.tokens)
        assertEquals(true, j.working)
    }

    @Test
    fun runningAgentsAndTheViewedOneAreListed() {
        val list = JobList(1, 2, listOf(cmd, job("j1"), job("j2", "done"), job("j3")), 0)
        // 后台命令不列；做完的没在看就不列（终端当场不列）
        assertEquals(listOf("j1", "j3"), AgentRows.listed(list, null).map { it.job.job })
        // 正在看做完的那一个：留着，写它怎么结束的
        val viewing = AgentRows.listed(list, "j2")
        assertEquals(listOf("j1", "j2", "j3"), viewing.map { it.job.job })
        assertEquals(listOf(false, true, false), viewing.map { it.viewing })
    }

    @Test
    fun atMostTwoAreDrawnTheFirstOnes() {
        val rows = AgentRows.listed(JobList(1, 7, listOf(cmd) + (1..7).map { job("j$it", title = "子代理$it🐢") }, 0), null)
        // 放得下：全画，不写「还有 N 个」
        assertEquals(AgentRows.Shown(rows.take(2), 0), AgentRows.shown(rows.take(2)))
        assertEquals(AgentRows.Shown(rows.take(1), 0), AgentRows.shown(rows.take(1)))
        assertEquals(AgentRows.Shown(emptyList(), 0), AgentRows.shown(emptyList()))
        // 多于两个：照开始的先后留最前面的两个（终端的窗口从头画起），下面「还有 N 个」
        val seven = AgentRows.shown(rows)
        assertEquals(listOf("j1", "j2"), seven.rows.map { it.job.job })
        assertEquals(5, seven.more)
        assertEquals(1, AgentRows.shown(rows.take(3)).more)
        // 最前面的那一个做完了（不再列）：后面的顶上来，数少一个
        val later = AgentRows.shown(rows.drop(1))
        assertEquals(listOf("j2", "j3"), later.rows.map { it.job.job })
        assertEquals(4, later.more)
    }

    @Test
    fun theViewedOneIsAlwaysDrawn() {
        val list = JobList(0, 4, (1..5).map { job("j$it", if (it == 4) "done" else "running") }, 0)
        // 正在看第二个：就在前两个里，照旧
        val second = AgentRows.shown(AgentRows.listed(list, "j2"))
        assertEquals(listOf("j1", "j2"), second.rows.map { it.job.job })
        assertEquals(2, second.more)
        // 正在看的是第四个（做完了也列，从右侧边栏点进去的）：顶掉第二个，照列着的先后排在后面；没画的照旧数
        val fourth = AgentRows.shown(AgentRows.listed(list, "j4"))
        assertEquals(listOf("j1", "j4"), fourth.rows.map { it.job.job })
        assertEquals(listOf(false, true), fourth.rows.map { it.viewing })
        assertEquals(3, fourth.more)
    }

    @Test
    fun theRightCellIsTokensAndTime() {
        val clock = { ms: Long -> "${ms / 1000}s" }
        val short = { n: Long -> "${n / 1000.0}k" }
        // 在跑的照开始的时刻走
        assertEquals("1.22k · 4s", AgentRows.stats(job("j1"), 1796375602586 + 4200, short, clock))
        // 0 个 token 的不写（终端）
        assertEquals("4s", AgentRows.stats(job("j1", tokens = 0), 1796375602586 + 4200, short, clock))
        // 结束的照核心算好的一共多久
        assertEquals("1.22k · 5s", AgentRows.stats(job("j1", "done"), 9999999999999, short, clock))
    }
}
