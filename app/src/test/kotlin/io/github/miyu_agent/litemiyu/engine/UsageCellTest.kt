package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.ContextUsage
import io.github.miyu_agent.litemiyu.acp.Cost
import io.github.miyu_agent.litemiyu.acp.SessionUsage
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 输入框下面那一格：圆环的颜色、放不下时先收哪一段；一轮的用量放进哪一行脚注。 */
class UsageCellTest {
    private fun session(used: Long, window: Long? = 100_000, line: Int? = 85, state: ContextState? = null,
                        parts: List<String> = listOf("Σ29.7k(C80%)", "$0.00212")) =
        OpenSession(sessionUsage = SessionUsage(parts, ContextUsage(used, window, line, state), null, null, null, null, null, null))

    @Test
    fun withoutAWindowTheRingIsNotDrawnButTheRestIs() {
        val cell = UsageCell.of(session(10_000, window = null))
        assertNull(cell.ring)
        assertEquals("29.7k", cell.total)
        assertEquals("80", cell.hit)
        assertEquals(listOf("$0.00212"), cell.spent)
        assertNull(UsageCell.of(session(10_000, window = 0)).ring)
    }

    /** 核心 7c76e0a 不知道窗口时真实发的样子（docs/01：`size` 给 0，`context.window`、`compactionLine` 给 null）。 */
    @Test
    fun theCoresUsageUpdateWithoutAWindowDrawsNoRing() {
        val u = io.github.miyu_agent.litemiyu.acp.SessionUpdate.parse(
            org.json.JSONObject(
                """{"_meta":{"litemiyu":{"session":{"cacheRead":0,"cacheWrite":0,"context":{"compactionLine":null,"state":null,"used":3542,
                "window":null},"input":2300,"output":230,"parts":["Σ2.5k(C0%)"],"total":2530}}},"sessionUpdate":"usage_update","size":0,"used":3542}""",
            ),
        ) as io.github.miyu_agent.litemiyu.acp.SessionUpdate.UsageUpdate
        val s = OpenSession(usage = Usage(u.used, u.size, u.cost), sessionUsage = u.meta?.session)
        val cell = UsageCell.of(s)
        assertNull(cell.ring)
        assertNull(cell.state)
        assertEquals("2.5k", cell.total)
        assertEquals("0", cell.hit)
        assertTrue(cell.spent.isEmpty())
    }

    @Test
    fun theRingFollowsTheContextAndTheCompactionLine() {
        assertNull(UsageCell.of(session(0)).ring)
        assertEquals(UsageCell.Level.NORMAL, UsageCell.of(session(10_000)).ring!!.level)
        assertEquals(0.1f, UsageCell.of(session(10_000)).ring!!.ratio, 1e-6f)
        // 离压缩线（85%）不到 10 个百分点：警告色。
        assertEquals(UsageCell.Level.NORMAL, UsageCell.of(session(74_000)).ring!!.level)
        assertEquals(UsageCell.Level.WARN, UsageCell.of(session(75_000)).ring!!.level)
        for (st in listOf(ContextState.COMPACTING, ContextState.OVER, ContextState.FAILED)) {
            val cell = UsageCell.of(session(50_000, state = st))
            assertEquals(UsageCell.Level.ERROR, cell.ring!!.level)
            assertEquals(st, cell.state)
        }
    }

    @Test
    fun theCoresTotalIsSplitIntoTokensAndHitRate() {
        // 放不下时先省哪一格在界面上（UsageFitTest）；这里把核心写好的「Σ29.7k(C80%)」拆成累计和命中率（数照核心写的，不重算），花费照原样。
        val cell = UsageCell.of(session(10_000))
        assertEquals("29.7k" to "80", cell.total to cell.hit)
        assertEquals(listOf("$0.00212"), cell.spent)
        val noHit = UsageCell.of(session(10_000, parts = listOf("Σ12k")))
        assertEquals("12k" to null, noHit.total to noHit.hit)
        assertTrue(noHit.spent.isEmpty())
        // 累计还是 0 时核心只给花费：没有累计，花费照写
        val onlySpent = UsageCell.of(session(10_000, parts = listOf("$0.00")))
        assertNull(onlySpent.total)
        assertEquals(listOf("$0.00"), onlySpent.spent)
        // 命中率带一位小数（99 以上，终端 hit_rate）
        assertEquals("99.4", UsageCell.of(session(10_000, parts = listOf("Σ120M(C99.4%)"))).hit)
    }

    @Test
    fun withoutTheCostSegmentNothingIsLeftToDangle() {
        // 核心在花费是 0 时不给那一段（或者给空的）：每一种都只有累计这一段，界面拼的时候不会多出一个分隔点。
        for (parts in listOf(listOf("Σ126.2k(C88%)"), listOf("Σ126.2k(C88%)", ""), listOf("Σ126.2k(C88%)", "  "))) {
            val cell = UsageCell.of(session(10_000, parts = parts))
            assertEquals("126.2k", cell.total)
            assertTrue(cell.spent.isEmpty())
        }
    }

    @Test
    fun anOldCoreShowsWhatUsageUpdateHas() {
        val old = OpenSession(usage = Usage(64_000, 128_000, Cost(0.01, "USD")))
        val cell = UsageCell.of(old)
        assertEquals(0.5f, cell.ring!!.ratio, 1e-6f)
        assertNull(cell.total)
        assertTrue(cell.spent.isEmpty())
        assertEquals(Cost(0.01, "USD"), cell.legacyCost)
        assertEquals(ContextState.COMPACTING, UsageCell.of(old.copy(compacting = Compacting(manual = true))).state)
        assertEquals(ContextState.OVER, UsageCell.of(OpenSession(usage = Usage(130_000, 128_000, null))).state)
        assertTrue(UsageCell.of(OpenSession()).isEmpty)
        // 是 0 的段不显示。
        assertNull(UsageCell.of(OpenSession(usage = Usage(100, 128_000, Cost(0.0, "USD")))).legacyCost)
    }

    private val turn = TurnUsage(listOf("19:46", "fake/m1", "1.0s", "1.2k(C50%)"), null, "fake/m1", 1.0, 1200, 30, 600, 0, null)

    @Test
    fun theTurnUsageGoesIntoThatTurnsFooter() {
        var now = 0L
        val t = Transcript { now }
        t.userMessage("一", live = true)
        t.messageChunk("答")
        now = 1000
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        val user = t.snapshot().first()
        t.turnUsage(turn)
        val footer = t.snapshot().last() as ChatItem.Footer
        assertEquals(turn, footer.usage)
        assertEquals("答", footer.answer)
        assertSame(user, t.snapshot().first())
    }

    @Test
    fun aTurnUsageBeforeTheTurnEndsWaitsForTheFooter() {
        val t = Transcript { 0L }
        t.userMessage("一", live = true)
        t.messageChunk("答一")
        t.toolCall(Step("1/a", StepKind.COMMAND, "shell", "Run ls", "ls", null, null, StepStatus.DONE, "", emptyList(), null, 0, 0))
        t.messageChunk("答二")
        t.turnUsage(turn)
        assertTrue(t.snapshot().none { it is ChatItem.Footer })
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        val footer = t.snapshot().last() as ChatItem.Footer
        assertEquals(turn, footer.usage)
        assertEquals("答一\n\n答二", footer.answer)
    }

    @Test
    fun replayedTurnsGetAFooterFromTheCore() {
        val t = Transcript { 0L }
        t.userMessage("旧的一句")
        t.messageChunk("旧的回答")
        t.turnUsage(turn)
        t.userMessage("第二句")
        val items = t.snapshot()
        val footer = items.filterIsInstance<ChatItem.Footer>().single()
        assertEquals(turn.parts, footer.usage!!.parts)
        assertNull(footer.endedAt)
        assertEquals("旧的回答", footer.answer)
        assertTrue(items.last() is ChatItem.User)
        // 没有旧的核心的用量时，载入的历史照旧没有脚注。
        val old = Transcript { 0L }
        old.userMessage("旧的一句")
        old.messageChunk("旧的回答")
        old.finishTurn(TurnOutcome.Done, null)
        assertTrue(old.snapshot().none { it is ChatItem.Footer })
    }
}
