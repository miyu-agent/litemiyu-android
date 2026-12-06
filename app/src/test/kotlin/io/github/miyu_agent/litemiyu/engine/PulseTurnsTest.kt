package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 运行状态行每一轮的记忆：切回来、页面重建接着用同一份（帮手一百 多会话来回切换实测：原来每次切回来词都换、等过的忘了）。 */
class PulseTurnsTest {
    private val words = PulseWords(longArrayOf(1000, 1000), 500, longArrayOf(60_000, 60_000), listOf(0L to listOf("思考中", "斟酌中", "抽丝剥茧 🧵")))

    @Test
    fun sameTurnSameMemory() {
        val turns = PulseTurns()
        var seeds = 0
        val a = turns.of(1_000L) { seeds++; 7L }
        val word = a.pulse.wordAfter(1_000L, 0, 0, 1_000L, words)
        // 切到别的会话、再切回来：这一行重新组合，照同一个开始的时刻拿到的是同一份，词还是那个
        val b = turns.of(1_000L) { seeds++; 99L }
        assertSame(a, b)
        assertEquals(1, seeds)
        assertEquals(word, b.pulse.wordAfter(1_000L, 300, 0, 1_300L, words))
    }

    @Test
    fun anotherTurnIsFresh() {
        val turns = PulseTurns()
        assertNotSame(turns.of(1_000L) { 1L }, turns.of(2_000L) { 2L })
    }

    @Test
    fun waitingIsRememberedAcrossComposing() {
        val turns = PulseTurns()
        val t = turns.of(5_000L) { 3L }
        t.startWaiting(6_000L)
        // 切走以后回来时还在等：开始等的时刻不改
        turns.of(5_000L) { 4L }.startWaiting(9_000L)
        t.stopWaiting(10_000L)
        assertEquals(4_000L, t.waited)
        assertNull(t.waitingSince)
        // 没在等时再收一次不改
        t.stopWaiting(11_000L)
        assertEquals(4_000L, t.waited)
    }

    @Test
    fun keepsOnlyTheRecentlyUsed() {
        val turns = PulseTurns(keep = 2)
        val a = turns.of(1L) { 1L }
        turns.of(2L) { 2L }
        turns.of(1L) { 9L } // 用过 1：2 最久没用
        turns.of(3L) { 3L }
        assertSame(a, turns.of(1L) { 9L })
        var fresh = false
        turns.of(2L) { fresh = true; 9L }
        assertEquals(true, fresh)
    }
}
