package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    /** 孙辈（核心 `jobs = 2`）：照 `parent` 挂上去，`j1.2.1` 这样的编号。 */
    private fun kid(id: String, parent: String?, state: String = "running") = job(id, state, title = "子代理$id🌰").copy(parent = parent)

    @Test
    fun theParentIsReadAndOldCoresHaveNone() {
        val grand = Job.parse(json(
            """{"job":"j1.2.1","kind":"command","title":"孙的后台🌰","command":"sleep 10; echo 孙完成🌰","state":"running","label":"（运行中 2s）","startedAt":1,"parent":"j1.2"}""",
        ))!!
        assertEquals("j1.2", grand.parent)
        val top = Job.parse(json("""{"job":"j1","kind":"agent","title":"队长","state":"running","label":"","parent":null}"""))!!
        assertEquals(null, top.parent)
        // 旧的核心（jobs = 1）没有这一格
        assertEquals(null, job("j1").parent)
    }

    @Test
    fun atTheMainSessionOnlyTheFirstLayerWithFoldedCounts() {
        // 终端 TR-2 的示意：团建队长派了调研场地（再派查交通）、订餐；另一个子代理派了一个。停在主会话：只列第一层，名字后面（+N）
        val list = JobList(0, 2, listOf(
            kid("j1", null), kid("j1.1", "j1"), kid("j1.1.1", "j1.1"), kid("j1.2", "j1"), kid("j2", null), kid("j2.1", "j2"), cmd.copy(parent = "j1"),
        ), 0)
        val rows = AgentRows.listed(list, null)
        assertEquals(listOf("j1", "j2"), rows.map { it.job.job })
        // N 只数它直接派的、在跑的子代理（不算后台命令、不往下数孙辈）
        assertEquals(listOf(2, 1), rows.map { it.folded })
        assertEquals(listOf(1, 1), rows.map { it.depth })
        assertTrue(rows.none { it.onPath })
    }

    @Test
    fun theWayToTheViewedOneIsOpenAndOtherBranchesStayFolded() {
        val list = JobList(0, 2, listOf(
            kid("j1", null), kid("j1.1", "j1"), kid("j1.1.1", "j1.1"), kid("j1.2", "j1"), kid("j2", null), kid("j2.1", "j2"),
        ), 0)
        // 切进查交通（j1.1.1）：团建队长、调研场地展开，各自的孩子列着；订餐、另一个子代理收着
        val rows = AgentRows.listed(list, "j1.1.1")
        assertEquals(listOf("j1", "j1.1", "j1.1.1", "j1.2", "j2"), rows.map { it.job.job })
        assertEquals(listOf(1, 2, 3, 2, 1), rows.map { it.depth })
        assertEquals(listOf(false, false, true, true, true), rows.map { it.last })
        assertEquals(listOf(0, 0, 0, 0, 1), rows.map { it.folded })
        assertEquals(listOf(true, true, true, false, false), rows.map { it.onPath })
        assertEquals(listOf(false, false, true, false, false), rows.map { it.viewing })
        // 查交通前面那一格：调研场地后面还有弟弟（订餐），往下画 │
        assertEquals(listOf(true), rows[2].guides)
        // 连线（branch_lead）：第 1 层没有；调研场地 ├；查交通 │ └；订餐 └
        val cap = 3
        assertEquals(AgentRows.Lead(emptyList(), elbow = false, last = false, level = null), AgentRows.lead(rows[0], cap))
        assertEquals(AgentRows.Lead(emptyList(), elbow = true, last = false, level = null), AgentRows.lead(rows[1], cap))
        assertEquals(AgentRows.Lead(listOf(true), elbow = true, last = true, level = null), AgentRows.lead(rows[2], cap))
        assertEquals(AgentRows.Lead(emptyList(), elbow = true, last = true, level = null), AgentRows.lead(rows[3], cap))
        // 切进调研场地（j1.1）：它自己展开、孩子列着，它的（+N）不写
        val mid = AgentRows.listed(list, "j1.1")
        assertEquals(listOf("j1", "j1.1", "j1.1.1", "j1.2", "j2"), mid.map { it.job.job })
        assertEquals(0, mid[1].folded)
    }

    @Test
    fun linesAreDrawnOnlyDownToTheLastDrawnChild() {
        val list = JobList(0, 2, listOf(
            kid("j1", null), kid("j1.1", "j1"), kid("j1.1.1", "j1.1"), kid("j1.2", "j1"), kid("j2", null), kid("j2.1", "j2"),
        ), 0)
        // 切进查交通：画团建队长、调研场地、查交通三行；订餐（调研场地的弟弟）、j2 没画。调研场地是画出来的孩子里最后一个（└），
        // 查交通前面那一格（调研场地那一列）不再往下画 │
        val leaf = AgentRows.shown(AgentRows.listed(list, "j1.1.1"))
        assertEquals(listOf("j1", "j1.1", "j1.1.1"), leaf.rows.map { it.job.job })
        assertEquals(2, leaf.more)
        assertEquals(listOf(true, true, true), leaf.rows.map { it.last })
        assertEquals(listOf(false), leaf.rows[2].guides)
        assertEquals(AgentRows.Lead(emptyList(), elbow = true, last = true, level = null), AgentRows.lead(leaf.rows[1], 3))
        assertEquals(AgentRows.Lead(listOf(false), elbow = true, last = true, level = null), AgentRows.lead(leaf.rows[2], 3))
        // 切进调研场地：路上两行，调研场地也是唯一画出来的孩子
        val mid = AgentRows.shown(AgentRows.listed(list, "j1.1"))
        assertEquals(listOf("j1", "j1.1"), mid.rows.map { it.job.job })
        assertTrue(mid.rows[1].last)
        // 切进团建队长：路上一行，余下一行补第一个孩子（调研场地），订餐没画，所以调研场地是 └
        val cap = AgentRows.shown(AgentRows.listed(list, "j1"))
        assertEquals(listOf("j1", "j1.1"), cap.rows.map { it.job.job })
        assertTrue(cap.rows[1].last)
        // 弟弟也画出来的照旧：团建队长后面还有 j2（├）；它的两个孩子，第一个 ├、第二个 └
        val both = AgentRows.shown(AgentRows.listed(list, "j1.2"), most = 4)
        assertEquals(listOf("j1", "j1.1", "j1.2", "j2"), both.rows.map { it.job.job })
        assertEquals(listOf(false, false, true, true), both.rows.map { it.last })
    }

    @Test
    fun endedOnesStayOnlyOnTheViewedPathOrAboveARunningKid() {
        // j1 做完了但它派的 j1.1 还在跑：j1 留着、写（+1）；j2 做完了、下面也都完了：不列
        val list = JobList(0, 1, listOf(kid("j1", null, "done"), kid("j1.1", "j1"), kid("j2", null, "done"), kid("j2.1", "j2", "done")), 0)
        val main = AgentRows.listed(list, null)
        assertEquals(listOf("j1"), main.map { it.job.job })
        assertEquals(1, main[0].folded)
        // 切进做完的孙辈 j2.1：它和它往上的各辈都留着；j1 不在这一路上，照旧收着
        assertEquals(listOf("j1", "j2", "j2.1"), AgentRows.listed(list, "j2.1").map { it.job.job })
        // 上一级不在列表里（被核心挤出了）的挂到最上面一层，不丢
        val orphan = JobList(0, 1, listOf(kid("j3.1", "j3")), 0)
        assertEquals(listOf(1), AgentRows.listed(orphan, null).map { it.depth })
    }

    @Test
    fun deeperThanTheCapWritesTheLevel() {
        // 一层层派到第五层（主会话派的是第 1 层），切进最深的那一个：一路展开；缩进最多 3 层，第 5 层圆前面写「5›」
        val chain = listOf("j1", "j1.1", "j1.1.1", "j1.1.1.1", "j1.1.1.1.1")
        val list = JobList(0, 1, chain.mapIndexed { i, id -> kid(id, chain.getOrNull(i - 1)) }, 0)
        assertEquals(listOf(1), AgentRows.listed(list, null).map { it.folded })
        val rows = AgentRows.listed(list, chain.last())
        assertEquals(listOf(1, 2, 3, 4, 5), rows.map { it.depth })
        val leads = rows.map { AgentRows.lead(it, 3) }
        assertEquals(listOf(0, 1, 2, 3, 3), leads.map { it.units })
        assertEquals(listOf(null, null, null, null, 5), leads.map { it.level })
        // 每一层都是独子：前面的格子都不画 │
        assertTrue(leads.all { l -> l.guides.none { it } })
        // 窄的（缩进只给 2 层）：第 4 层起写层数
        assertEquals(listOf(null, null, null, 4, 5), rows.map { AgentRows.lead(it, 2).level })
        // 缩进上限：每 12 列一层，1～3 层
        assertEquals(1, AgentRows.indentCap(5))
        assertEquals(2, AgentRows.indentCap(28))
        assertEquals(3, AgentRows.indentCap(36))
        assertEquals(3, AgentRows.indentCap(200))
        // 这一路上的五行都画（超过两行），没有「还有 N 个」
        val s = AgentRows.shown(rows)
        assertEquals(chain, s.rows.map { it.job.job })
        assertEquals(0, s.more)
    }

    @Test
    fun thePathIsAlwaysDrawnAndOthersFillTheRoomLeft() {
        val list = JobList(0, 3, listOf(kid("j1", null), kid("j1.1", "j1"), kid("j1.2", "j1"), kid("j2", null), kid("j3", null)), 0)
        // 主会话：三个第一层，画前两个，还有 1 个；（+N）的孩子不算进「还有 N 个」
        val main = AgentRows.shown(AgentRows.listed(list, null))
        assertEquals(listOf("j1", "j2"), main.rows.map { it.job.job })
        assertEquals(1, main.more)
        // 切进 j1.2：这一路是 j1、j1.2，正好两行；j1.1、j2、j3 没画，还有 3 个
        val deep = AgentRows.shown(AgentRows.listed(list, "j1.2"))
        assertEquals(listOf("j1", "j1.2"), deep.rows.map { it.job.job })
        assertEquals(3, deep.more)
        // 切进 j3（第一层）：路只有它，余下一行照树的先后补 j1
        val third = AgentRows.shown(AgentRows.listed(list, "j3"))
        assertEquals(listOf("j1", "j3"), third.rows.map { it.job.job })
        assertEquals(1, third.more)
        // 没画出来的里面做完的（只因有在跑的孩子才列着的）不算
        val ended = JobList(0, 1, listOf(kid("j1", null), kid("j2", null, "done"), kid("j2.1", "j2"), kid("j3", null)), 0)
        val e = AgentRows.shown(AgentRows.listed(ended, null))
        assertEquals(listOf("j1", "j2"), e.rows.map { it.job.job })
        assertEquals(1, e.more)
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
