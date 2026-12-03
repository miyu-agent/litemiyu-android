package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 运行状态行的词（照核心 pulse.rs 的测试，虚拟时间）：一阵事件忙完再换、没停够等停够、没有事件到点也换、按跑了多久分档、新的一轮从头挑。 */
class PulseTest {
    /** 范围的两头一样：测试里停多久是定的。 */
    private val w = PulseWords(longArrayOf(12_000, 12_000), 2000, longArrayOf(30_000, 30_000),
        listOf(0L to listOf("甲", "乙", "丙🙂"), 60L to listOf("久一", "久二")))

    private fun Pulse.at(t0: Long, ms: Long, beat: Int) = wordAfter(t0, ms, beat, t0 + ms, w)

    @Test
    fun aBurstChangesTheWordOnceItIsQuietAndTheWordHasStayed() {
        val p = Pulse(7)
        val first = p.at(0, 0, 0)
        for ((ms, beat) in listOf(300L to 1, 900L to 2, 1500L to 3, 3000L to 4)) assertEquals("事件还在来，不换", first, p.at(0, ms, beat))
        // 安静了 2 秒，这一阵完了；但这个词才停了 5 秒，没停够 12 秒：等。
        assertEquals(first, p.at(0, 5000, 4))
        val next = p.at(0, 12_000, 4)
        assertNotEquals("停够了，换，而且不是刚才那个", first, next)
        assertEquals("没有新事件、没到 30 秒：不换", next, p.at(0, 25_000, 4))
        assertEquals(12_000L, p.shown)
    }

    @Test
    fun withoutEventsTheWordChangesWhenIdleLongEnough() {
        val p = Pulse(3)
        val first = p.at(0, 0, 0)
        assertEquals(first, p.at(0, 29_000, 0))
        assertNotEquals(first, p.at(0, 30_000, 0))
    }

    @Test
    fun theTierFollowsHowLongTheTurnHasRun() {
        val p = Pulse(11)
        assertTrue(p.at(0, 0, 0) in listOf("甲", "乙", "丙🙂"))
        // 跑过 60 秒、停够了：换到后一档。
        assertTrue(p.at(0, 61_000, 0) in listOf("久一", "久二"))
    }

    @Test
    fun aNewTurnStartsOverAndNeverRepeatsBackToBack() {
        val p = Pulse(5)
        var last = p.at(0, 0, 0)
        var t = 0L
        repeat(20) {
            t += 30_000
            val now = p.wordAfter(0, t % 50_000, 0, t, w)
            assertNotEquals(last, now)
            last = now
        }
        // 新的一轮：开始的时刻变了，当场重挑（换上的时刻是现在）。
        p.wordAfter(1_000_000, 0, 0, 1_000_000, w)
        assertEquals(1_000_000L, p.shown)
    }

    @Test
    fun theSameSeedPicksTheSameWords() {
        val a = Pulse(42)
        val b = Pulse(42)
        for (ms in listOf(0L, 30_000L, 60_000L, 90_000L)) assertEquals(a.at(0, ms, 0), b.at(0, ms, 0))
    }

    @Test
    fun theWordFileFromTheCoreParses() {
        val json = File("src/main/res/raw/pulse.json").readText()
        val zh = PulseWords.parse(json, "zh")
        assertEquals(listOf(0L, 30L, 90L), zh.tiers.map { it.first })
        assertTrue("思考中" in zh.pool(0))
        assertTrue("抽丝剥茧" in zh.pool(31_000))
        assertEquals(listOf(12_000L, 20_000L), zh.dwellMs.toList())
        assertTrue("Thinking" in PulseWords.parse(json, "fr").pool(0))
    }

    @Test
    fun onlyStepBoundariesCountAsEvents() {
        val t = Transcript { 0L }
        t.userMessage("一", live = true)
        t.thoughtChunk("想")
        val b0 = Pulse.beatOf(t.snapshot())
        t.thoughtChunk("，接着想")
        assertEquals("接着写字不算", b0, Pulse.beatOf(t.snapshot()))
        t.toolCall(Step("1/a", StepKind.COMMAND, "shell", "", "ls", null, null, StepStatus.RUNNING, "", emptyList(), null, 0, null))
        assertTrue(Pulse.beatOf(t.snapshot()) > b0)
    }
}
