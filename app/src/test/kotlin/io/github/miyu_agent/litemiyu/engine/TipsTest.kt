package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TipsTest {
    private val none = TipFacts(attach = false, model = false, usage = false, drawerSwipe = false, commands = emptyList())

    @Test
    fun onlyTipsForFeaturesThatExistAreOffered() {
        assertEquals(listOf(Tip.QUEUE, Tip.TIMELINE, Tip.COPY), Tips.available(none))
        val all = TipFacts(attach = true, model = true, usage = true, drawerSwipe = true, commands = listOf("compact", "clear", "undo", "restore"))
        assertEquals(Tip.entries.toList(), Tips.available(all))
        // 核心报告了命令才有「/ 打开命令列表」；/undo 那条要 undo 和 restore 两个都在
        val compactOnly = none.copy(commands = listOf("compact", "clear"))
        assertTrue(Tip.COMMANDS in Tips.available(compactOnly))
        assertTrue(Tip.UNDO !in Tips.available(compactOnly))
        assertTrue(Tip.UNDO !in Tips.available(none.copy(commands = listOf("undo"))))
    }

    @Test
    fun aNewTipEachTimeTheBoxEmptiesAndNeverTheSameTwice() {
        val tips = Tips.available(TipFacts(attach = true, model = true, usage = true, drawerSwipe = false, commands = listOf("compact")))
        val p = TipPicker(7)
        val first = p.see(true, tips)
        assertTrue(first in tips)
        assertEquals("一直空着：不换", first, p.see(true, tips))
        var last = first
        val seen = HashSet<Tip?>()
        repeat(60) {
            assertEquals("打字（「你好 🙂」）时不换", last, p.see(false, tips))
            val now = p.see(true, tips)
            assertNotEquals("变空了换一条，不重复", last, now)
            seen += now
            last = now
        }
        assertTrue("挑得到别的几条：$seen", seen.size >= tips.size - 1)
    }

    @Test
    fun sameSeedSameSequenceAndOneTipStaysPut() {
        val tips = Tips.available(none)
        fun run(seed: Long) = TipPicker(seed).let { p -> (0 until 10).map { p.see(it % 2 == 0, tips) } }
        assertEquals(run(42), run(42))
        val one = TipPicker(3)
        val only = listOf(Tip.QUEUE)
        assertEquals(Tip.QUEUE, one.see(true, only))
        one.see(false, only)
        assertEquals("只有一条就一直是它", Tip.QUEUE, one.see(true, only))
        assertNull("没有候选", TipPicker(1).see(true, emptyList()))
    }

    @Test
    fun theTipStaysWhenTheListGrowsAndMovesOnWhenItsFeatureGoes() {
        val p = TipPicker(11)
        val small = Tips.available(none)
        val first = p.see(true, small)
        val grown = Tips.available(none.copy(commands = listOf("compact")))
        assertEquals("核心报告了命令：原来那条留着", first, p.see(true, grown))
        // 原来那条不在候选里了：照新的列表挑
        val other = listOf(Tip.COMMANDS)
        assertEquals(Tip.COMMANDS, p.see(true, other))
    }
}
