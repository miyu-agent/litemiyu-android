package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.DiffKind
import io.github.miyu_agent.litemiyu.engine.DiffLine
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 状态面板、右侧边栏的几样纯逻辑（docs/02 第十八、二十节）：数的写法照终端 meter.rs，状态面板几段的取法照终端 sidebar 目录下的几个文件，
 * 文件修改那张卡露几个照 miyu-web 仪表盘。后台任务那张卡在 [SideTasksTest]。
 */
class SideTest {
    @Test
    fun percentTenthsLikeTheTerminal() {
        // meter.rs 的测试：2.4k/128k 是 1.9%；对半的往偶数进
        assertEquals("1.9", SideNumbers.percentTenths(2_400, 128_000))
        assertEquals("50", SideNumbers.percentTenths(64_000, 128_000))
        assertEquals("0.2", SideNumbers.percentTenths(25, 10_000)) // 0.25 → 0.2（偶数）
        assertEquals("0.4", SideNumbers.percentTenths(35, 10_000)) // 0.35 → 0.4
        assertEquals("0", SideNumbers.percentTenths(5, 0))
    }

    @Test
    fun hitRateRoundsAndKeepsATenthNearTheTop() {
        assertEquals("80", SideNumbers.hitRate(21_700, 27_100)) // 核心例子 C80%
        assertEquals("68", SideNumbers.hitRate(9_450, 13_900))
        assertEquals("99.5", SideNumbers.hitRate(995, 1_000))
        assertEquals("100", SideNumbers.hitRate(1_000, 1_000))
        assertEquals("98", SideNumbers.hitRate(984, 1_000)) // 98.4 → 98
        assertEquals("0", SideNumbers.hitRate(0, 0))
    }

    @Test
    fun shortIdIsTheLastEight() {
        assertEquals("f991af35", SideNumbers.shortId("019ae7b2-1c3d-7e88-9a10-4c1ef991af35"))
    }

    private fun user(k: String, text: String) = ChatItem.User(k, text, 0)
    private fun edit(id: String, path: String, add: Int, del: Int, status: StepStatus = StepStatus.DONE) =
        Step(id, StepKind.EDIT, "edit", "编辑 $path", null, null, path, status, "", listOf(FileDiff(path, listOf(DiffLine(DiffKind.ADDED, "x")), add, del)), null, 0L, 1L)

    @Test
    fun saidTakesTheFirstNonBlankLineWithItsPlace() {
        val items = listOf(
            user("u1", "\n\n  看看这个目录 📁  \n第二行"),
            ChatItem.Steps("s", emptyList(), live = false),
            user("u2", "Rewrite the build 🦀"),
        )
        val said = SideFacts.said(items)
        assertEquals(listOf("看看这个目录 📁", "Rewrite the build 🦀"), said.map { it.line })
        assertEquals(listOf(0, 2), said.map { it.at })
    }

    @Test
    fun changedSumsEachFileInFirstEditOrderAndSkipsFailures() {
        val p = "/storage/emulated/0/LiteMiyu/笔记🙂/notes.md"
        val items = listOf(
            ChatItem.Steps("a", listOf(edit("1", p, 3, 1), edit("2", "/w/b.kt", 2, 0)), live = false),
            ChatItem.Steps("b", listOf(edit("3", p, 1, 1), edit("4", "/w/c.kt", 9, 9, StepStatus.FAILED)), live = false),
        )
        assertEquals(listOf(SideFacts.Changed(p, 4, 2), SideFacts.Changed("/w/b.kt", 2, 0)), SideFacts.changed(items))
    }

    @Test
    fun aFileFirstWrittenWithNothingRemovedCountsAsCreated() {
        // 同时间线差异卡片「新建」的认法：头一次碰它是写入、没有删的行；之后再改照旧算新建的
        fun write(id: String, path: String, add: Int, del: Int) = edit(id, path, add, del).copy(tool = "write")
        val items = listOf(
            ChatItem.Steps("a", listOf(write("1", "/w/新文件✨.md", 5, 0), edit("2", "/w/旧.kt", 1, 1), write("3", "/w/盖掉.kt", 4, 2)), live = false),
            ChatItem.Steps("b", listOf(edit("4", "/w/新文件✨.md", 1, 1)), live = false),
        )
        val got = SideFacts.changed(items).associateBy { it.path }
        assertTrue(got.getValue("/w/新文件✨.md").created)
        assertEquals(6 to 1, got.getValue("/w/新文件✨.md").let { it.added to it.removed })
        assertFalse(got.getValue("/w/旧.kt").created)
        assertFalse(got.getValue("/w/盖掉.kt").created)
    }

    @Test
    fun currentSaidIsTheLastAtTheBottomOrTheOneAboveTheTop() {
        val said = listOf(SideFacts.Said("a", "一", 0), SideFacts.Said("b", "二", 5), SideFacts.Said("c", "三", 9))
        assertEquals("c", SideLists.current(said, null))
        assertEquals("b", SideLists.current(said, 7))
        assertEquals("b", SideLists.current(said, 5))
        assertEquals("a", SideLists.current(said, 4))
        assertNull(SideLists.current(emptyList(), null))
    }

    @Test
    fun jumpsKeepTheLatestEight() {
        val n = (1..30).toList()
        assertEquals((23..30).toList() to 22, SideLists.tail(n, all = false))
        assertEquals(n to 0, SideLists.tail(n, all = true))
    }

    @Test
    fun filesShowRowsMinusOneThenFoldLikeTheDashboard() {
        // miyu-web 仪表盘：出厂 10 行露 9 个，多的收成「(N)」；展开了全露、最后一行「收起」
        val n = (1..30).toList()
        assertEquals(Triple((1..9).toList(), 21, false), shownFiles(n, open = false))
        assertEquals(Triple(n, 0, true), shownFiles(n, open = true))
        assertEquals(Triple((1..9).toList(), 0, false), shownFiles((1..9).toList(), open = false))
        assertEquals(Triple((1..9).toList(), 0, false), shownFiles((1..9).toList(), open = true))
        assertEquals(Triple((1..9).toList(), 1, false), shownFiles((1..10).toList(), open = false))
    }

    @Test
    fun pathsBreakAfterSlashesAndSplitIntoDirAndName() {
        assertEquals("/\u200Bs\u2060t/\u200B项\u2060目\u2060🙂/\u200Ba\u2060.\u2060k\u2060t", SideLists.breakable("/st/项目🙂/a.kt"))
        assertEquals("/\u200Bw/", SideLists.breakable("/w/"))
        // 表情、带变体的字不拆开
        assertEquals("a\u2060👍🏽", SideLists.breakable("a👍🏽"))
        assertEquals("src/ui/" to "侧边栏.kt", SideLists.split("src/ui/侧边栏.kt"))
        assertEquals("" to "a.kt", SideLists.split("a.kt"))
    }

    @Test
    fun releaseSettlesLikeTheDrawer() {
        assertTrue(SideSwipe.settle(0.2f, 900f, 400f)) // 快速往开的方向甩
        assertFalse(SideSwipe.settle(0.9f, -900f, 400f)) // 快速往收的方向甩
        assertTrue(SideSwipe.settle(0.5f, 0f, 400f))
        assertFalse(SideSwipe.settle(0.49f, 100f, 400f))
    }

    @Test
    fun topRowIsTheHighestRowStillOnScreen() {
        // 视口 1000 高；列表上面多排的那一截不算：下沿在视口上面（≤ 0）的不要
        val rows = listOf(
            SideLists.Row(at = 9, offset = 0, size = 300), // 最底下：下沿 1000
            SideLists.Row(at = 8, offset = 300, size = 600), // 下沿 700，上沿 100
            SideLists.Row(at = 7, offset = 900, size = 400), // 下沿 100，上沿 -300：露着一截，它最高
            SideLists.Row(at = 6, offset = 1300, size = 500), // 下沿 -300：在上面多排的那一截里，看不见
        )
        assertEquals(7, SideLists.topRow(rows, 1000, 0f))
        // 列表往下挪了 150：第 6 项的下沿是 -150，还是看不见；挪 400 以后露出来
        assertEquals(7, SideLists.topRow(rows, 1000, 150f))
        assertEquals(6, SideLists.topRow(rows, 1000, 400f))
        assertNull(SideLists.topRow(emptyList(), 1000, 0f))
    }
}
