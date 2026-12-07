package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatQueueTest {
    @Test
    fun runsAtOnceWhenTheClockIsStill() {
        val q = BeatQueue()
        val seen = mutableListOf<String>()
        q.post("a") { seen += "思考中🤔" }
        assertEquals(listOf("思考中🤔"), seen)
    }

    @Test
    fun waitsForTheBeatAndKeepsOnlyTheLatestPerOwner() {
        val q = BeatQueue()
        val seen = mutableListOf<String>()
        q.start()
        q.post("peek") { seen += "第 1 段" }
        q.post("time") { seen += "1s" }
        q.post("peek") { seen += "第 2 段🙂" }
        assertEquals(emptyList<String>(), seen)
        q.beat()
        // 同一个主人只做最后一件；先后照第一次交来的先后
        assertEquals(listOf("第 2 段🙂", "1s"), seen)
        q.beat()
        assertEquals(2, seen.size)
    }

    @Test
    fun stoppingRunsWhatIsLeftAndThenRunsAtOnce() {
        val q = BeatQueue()
        val seen = mutableListOf<String>()
        q.start()
        q.post("a") { seen += "留着的" }
        q.stop()
        assertEquals(listOf("留着的"), seen)
        q.post("a") { seen += "马上" }
        assertEquals(listOf("留着的", "马上"), seen)
    }

    /** 照 [AnimClock.run] 的走法：睡到「该走的那一拍前 EARLY_MS」，再等下一帧；数 10 秒走了几拍、两拍最短隔多久。 */
    private fun beatsIn10s(hz: Double): Pair<Int, Double> {
        val vsync = 1000.0 / hz
        var due = -1L
        var t = 0.0
        var n = 0
        var last = -1.0
        var minGap = Double.MAX_VALUE
        while (t < 10_000) {
            val frame = t.toLong()
            if (BeatQueue.isDue(frame, due)) {
                n++
                if (last >= 0) minGap = minOf(minGap, t - last)
                last = t
                due = BeatQueue.nextDue(frame, due)
            }
            // 醒来的时刻以后的第一帧
            val wake = maxOf(t + 0.5, (due - BeatQueue.EARLY_MS).toDouble())
            t = Math.ceil(wake / vsync) * vsync
        }
        return n to minGap
    }

    @Test
    fun twentyBeatsASecondOnAnyRefreshRate() {
        for (hz in listOf(60.0, 90.0, 120.0, 144.0)) {
            val (n, gap) = beatsIn10s(hz)
            assertEquals("$hz Hz 十秒走了 $n 拍", 200.0, n.toDouble(), 2.0)
            assertTrue("$hz Hz 两拍最短隔 $gap 毫秒", gap >= BeatQueue.PERIOD_MS - 1000.0 / hz)
        }
    }

    @Test
    fun startsOverAfterFallingBehind() {
        // 卡了 300 毫秒：从那一帧重新数，不连着补拍
        assertEquals(1350L, BeatQueue.nextDue(1300L, 1000L))
        assertEquals(1050L, BeatQueue.nextDue(1001L, 1000L))
        assertTrue(BeatQueue.isDue(996L, 1000L))
        assertTrue(!BeatQueue.isDue(995L, 1000L))
    }
}
