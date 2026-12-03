package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 察觉在后台被系统冻住过（[FreezeWatch]），用虚拟时间；再接到 Engine 上看心跳只在一轮在跑时走、同一个会话只提示一次。 */
class FreezeWatchTest {
    @Test
    fun steadyBeatsAreNotAFreeze() {
        val w = FreezeWatch()
        w.start(0, foreground = false)
        for (t in 1..60) assertNull(w.beat(t * 1000L, foreground = false))
    }

    @Test
    fun aSixteenSecondGapInTheBackgroundIsAFreeze() {
        val w = FreezeWatch()
        w.start(0, foreground = true)
        assertNull(w.beat(1000, foreground = false))
        // 冻住了 16 秒；解冻时人已经回到前台：这一段是在后台开始的，算。
        assertEquals(15_000L, w.beat(17_000, foreground = true))
        assertNull(w.beat(18_000, foreground = true))
        // 刚好 15 秒不算（要超过）。
        assertNull(w.beat(33_000, foreground = false))
    }

    @Test
    fun aLongGapWhileOnScreenIsNotAFreeze() {
        val w = FreezeWatch()
        w.start(0, foreground = true)
        assertNull(w.beat(600_000, foreground = true))
    }

    @Test
    fun noBeatsAfterTheTurnEnds() {
        val w = FreezeWatch()
        w.start(0, foreground = false)
        w.stop()
        assertNull(w.beat(100_000, foreground = false))
        assertEquals(false, w.running)
    }

    @Test
    fun theEngineBeatsOnlyWhileATurnRunsAndNotesEachSessionOnce() {
        val clock = AtomicLong(1_000_000)
        val front = AtomicBoolean(false)
        EngineHarness(realtime = { clock.get() }, foreground = { front.get() }).use { h ->
            with(h) {
                val peer = open()
                engine.send("慢慢做")
                val prompt = peer.expect("session/prompt")
                awaitOpen("running") { it.running }
                // 应用在后台被冻住了 10 分钟：开机以来的时钟一下子往前走。
                clock.addAndGet(600_000)
                val note = await("noted", read = { engine.freeze.value }) { it != null }!!
                assertEquals(EngineHarness.SID, note.sessionId)
                assertTrue(note.lengthMs in 590_000..600_000)
                peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
                awaitOpen("done") { !it.running }
                assertTrue(!engine.freezeWatch.running)
                engine.dismissFreeze()
                await("dismissed", read = { engine.freeze.value }) { it == null }
                // 一轮结束了：心跳不走，时钟再跳也不算。
                clock.addAndGet(600_000)
                Thread.sleep(1500)
                assertNull(engine.freeze.value)
                // 同一个会话只提示一次：下一轮再被冻住也不提示。
                engine.send("再来")
                val second = peer.expect("session/prompt")
                awaitOpen("running again") { it.running }
                clock.addAndGet(600_000)
                Thread.sleep(1500)
                assertNull(engine.freeze.value)
                peer.result(second.get("id"), json("""{"stopReason":"end_turn"}"""))
            }
        }
    }
}
