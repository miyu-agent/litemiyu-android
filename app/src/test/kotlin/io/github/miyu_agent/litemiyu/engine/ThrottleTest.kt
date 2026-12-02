package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 节流用虚拟时间测：第一次马上交，之后最多每 50 毫秒一次，结束时马上交。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThrottleTest {
    @Test
    fun firstIsImmediateThenAtMostEvery50ms() = runTest {
        val flushed = mutableListOf<Long>()
        val th = Throttle(this, 50, { testScheduler.currentTime }) { flushed += testScheduler.currentTime }
        th.poke()
        assertEquals(listOf(0L), flushed)
        // 0～49 毫秒里来的都并到 50 毫秒那一次。
        repeat(10) {
            advanceTimeBy(4)
            th.poke()
        }
        runCurrent()
        assertEquals(listOf(0L), flushed)
        advanceTimeBy(11)
        runCurrent()
        assertEquals(listOf(0L, 50L), flushed)
        // 一直有字来：每 50 毫秒一次，不多不少。
        repeat(100) {
            advanceTimeBy(3)
            th.poke()
        }
        advanceUntilIdle()
        val gaps = flushed.zipWithNext { a, b -> b - a }
        assertEquals(gaps.size, gaps.count { it >= 50 })
        assertEquals((0..8).map { it * 50L }, flushed)
    }

    @Test
    fun quietThenImmediateAgain() = runTest {
        val flushed = mutableListOf<Long>()
        val th = Throttle(this, 50, { testScheduler.currentTime }) { flushed += testScheduler.currentTime }
        th.poke()
        advanceTimeBy(500)
        th.poke()
        assertEquals(listOf(0L, 500L), flushed)
    }

    @Test
    fun flushNowCancelsThePendingOne() = runTest {
        val flushed = mutableListOf<Long>()
        val th = Throttle(this, 50, { testScheduler.currentTime }) { flushed += testScheduler.currentTime }
        th.poke()
        advanceTimeBy(10)
        th.poke()
        advanceTimeBy(10)
        th.flushNow()
        advanceUntilIdle()
        assertEquals(listOf(0L, 20L), flushed)
        // flushNow 也算一次：紧接着的 poke 要等满 50 毫秒。
        th.poke()
        advanceUntilIdle()
        assertEquals(listOf(0L, 20L, 70L), flushed)
    }
}
