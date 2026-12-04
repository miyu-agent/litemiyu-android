package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 子代理的状态行列哪几个、窗口画哪一段、右边那一格（[AgentRows]）。列法照终端 `jobs.rs` 的 `listed`，窗口照 `ui/agents/window.rs`
 * 的测试一条对一条；列表项照帮手六十存下的真核心的通知（`h60/walk/transcript-a.txt` 第 28 行）。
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
    fun windowMatchesTheTerminal() {
        // 放得下：全画，不写提示
        assertEquals(AgentRows.Window(0, 3, false, 0), AgentRows.window(3, 0))
        // 多于五个、在最上面：画满五个，下面「还有 N 个」
        assertEquals(AgentRows.Window(0, 5, false, 16), AgentRows.window(21, 0))
        // 滚到最底：画满五个，上面「上面还有 16 个」
        assertEquals(AgentRows.Window(16, 21, true, 0), AgentRows.window(21, 99))
        // 在中间：两行提示都写，少画一个
        assertEquals(AgentRows.Window(3, 7, true, 14), AgentRows.window(21, 3))
        // 点「还有 N 个」往下翻一页、点「上面还有」往上翻
        assertEquals(5, AgentRows.page(21, 0, down = true))
        assertEquals(0, AgentRows.page(21, 3, down = false))
        // 正在看的那一个不在窗口里：翻到看得见它
        val w = AgentRows.reveal(21, 0, aim = 12)
        assertEquals(true, 12 in w.start until w.end)
        assertEquals(AgentRows.Window(0, 5, false, 16), AgentRows.reveal(21, 0, aim = 2))
        val last = AgentRows.reveal(21, 0, aim = 20)
        assertEquals(20, last.end - 1)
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
