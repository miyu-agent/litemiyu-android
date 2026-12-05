package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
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
}
