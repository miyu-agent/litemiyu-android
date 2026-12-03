package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringTest {
    private fun run(from: Float, to: (Int) -> Float, frames: Int, dt: Float = 16.7f, tau: Float = 120f): List<Float> {
        var pos = from
        var vel = 0f
        val out = ArrayList<Float>()
        for (k in 0 until frames) {
            val at = Spring.step(pos, vel, to(k), dt, tau)
            pos = at.pos
            vel = at.vel
            out += pos
        }
        return out
    }

    @Test
    fun reachesTargetWithoutOvershoot() {
        val xs = run(300f, { 0f }, 120)
        for (i in 1 until xs.size) assertTrue("frame $i went back: ${xs[i - 1]} -> ${xs[i]}", xs[i] <= xs[i - 1])
        assertTrue(xs.all { it >= 0f })
        assertEquals(0f, xs.last(), 0f)
    }

    @Test
    fun startsGently() {
        // 从静止起步：第一帧走得很少（不猛地一动）
        val xs = run(300f, { 0f }, 2)
        assertTrue(300f - xs[0] < 10f)
    }

    @Test
    fun movingTargetStaysMonotonic() {
        // 目标一阵一阵地往上加（来了一行又一行）：跟出来的位置只往一个方向走
        val xs = run(0f, { k -> (k / 6) * 40f }, 200)
        for (i in 1 until xs.size) assertTrue("frame $i went back", xs[i] >= xs[i - 1] - 0.001f)
    }

    @Test
    fun frameRateDoesNotChangeWhereItIs() {
        val a = run(200f, { 0f }, 12, dt = 16f)
        val b = run(200f, { 0f }, 24, dt = 8f)
        assertEquals(a.last(), b.last(), 0.5f)
    }

    @Test
    fun zeroTauSnaps() {
        assertEquals(Spring.At(5f, 0f), Spring.step(100f, 3f, 5f, 16f, 0f))
    }
}
